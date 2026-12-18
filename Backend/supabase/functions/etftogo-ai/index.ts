// 存股獸 AI 助手（會員＋AI 方案）。
//
// The app (App/AI/AIClient.swift) talks only to this function:
//   POST https://bpovoxjdqdwhhlfwgpep.supabase.co/functions/v1/etftogo-ai
//   Content-Type: application/json, apikey: <anon>, Authorization: Bearer <the signed-in account's access token>
//
//   {"kind":"usage"}                                                → {"kind":"usage","usage":{"month","kinds":{…}}}
//   {"kind":"<kind>","entitlement":"<StoreKit 2 JWS>","input":{…}} → {"kind","output":{…},"usage":{"month","used","cap"}}
//   {"kind":"<kind>","googlePlay":{"purchaseToken":"…","productId":"…"},"input":{…}}  (Android; google_play.ts)
//   Any failure                                                     → {"error":"<token>","message":"<中文>", …}
//
// Kinds and their input / output shapes are written next to each plan in plans.ts (and in the I1 report's
// public_apis): ask, checkup, explain_dividend, narrative, prospectus, pdf_holdings, voice_entry. plans.ts also holds
// how much each kind may send the model (BUDGET, LIMITS), so no request comes near the 100,000-token line above which
// the model bills the whole request at 5 times the price.
//
// Order of checks, so a use is only counted when the model is actually asked:
//   method → token present → body size and JSON → kind → ETFTOGO_ANTHROPIC_API_KEY and ETFTOGO_AI_KEY set → who is asking
//   (/auth/v1/user) → App Store entitlement (entitlement.ts), or else the developer list → input shape and size → take one use (SQL, as the user,
//   signed with ETFTOGO_AI_KEY; counted against the account and against the subscription, which share one cap) → ask
//   the model → on a failure ask SQL to give the use back. When Anthropic answered with an error status (overloaded,
//   rate limited, a server error, our key or credit) nothing was billed, and the use always goes back. When the model
//   answered and was billed but the answer is no use (cut off, unreadable, refused, empty), it goes back at most 5
//   times a month per kind (per account and per subscription); after that such a failure counts.
//
// Membership: the app sends the JWS of its current StoreKit 2 entitlement for 會員＋AI, tw.sonia.etftogo.member.ai.monthly
// or (使用者 2026-12-07, 年繳) tw.sonia.etftogo.member.ai.yearly (Transaction.currentEntitlements). Both are in the same
// subscription group, so a change from one to the other keeps its originalTransactionId and its count of uses. entitlement.ts checks it like Apple's own App Store Server Library does: ES256,
// the x5c chain leaf → intermediate → root verified at the JWS's signedDate, the root pinned by its SHA-256
// fingerprint (Apple Root CA - G3), Apple's marker extensions on the leaf and the intermediate, then bundleId,
// productId, expiresDate still in the future and no revocationDate. X.509 parsing and chain checks use
// @peculiar/x509 (npm, pinned 1.12.3); the JWS signature itself is checked with WebCrypto. The JWS is never stored or
// logged: only a keyed hash of its originalTransactionId (below) goes to SQL, to stop one subscription being shared by
// many accounts and to count the subscription's uses. Deploy the folder as a whole (index.ts imports entitlement.ts,
// google_play.ts and plans.ts; the *_test.ts files stay). Android purchases: google_play.ts, secret
// ETFTOGO_GOOGLE_PLAY_SERVICE_ACCOUNT (a service account JSON key with financial-data access to this app in Play Console).
//
// ETFTOGO_AI_KEY is the same 256-bit key SQL keeps in etftogo.ai_key (copied from there once). With it the function
// names a subscription by HMAC-SHA256(key, "<environment>:<originalTransactionId>") instead of a plain hash anyone with
// the transaction id could work out, and signs each etftogo_ai_take call for this account and subscription
// (p_proof = HMAC-SHA256(key, "take:<user id>:<subscription>")). SQL checks that signature, so etftogo_ai_take, though
// any signed-in user can reach it through the API, cannot be called for a subscription the Edge Function did not
// verify: nobody can use up or lock someone else's subscription, or fill the tables with made-up ones.
//
// Uses are counted in SQL (Backend/supabase/20261210_etftogo_ai_usage.sql) by calling public.etftogo_ai_* AS THE
// USER with the user's own token. The service role is never used.
//
// Secrets: ETFTOGO_ANTHROPIC_API_KEY (this app's own Anthropic key, from a workspace of its own with a monthly spend
// limit; a shared ANTHROPIC_API_KEY is deliberately ignored) and ETFTOGO_AI_KEY. Both are required; without either,
// every call answers 503 before counting anything.
// Optional: ETFTOGO_AI_BUNDLE_ID (default com.sonia.etftogo), ETFTOGO_AI_SANDBOX=off to refuse sandbox purchases
// (on by default because App Review and TestFlight buy in the sandbox).
// SUPABASE_URL and SUPABASE_ANON_KEY (or SUPABASE_PUBLISHABLE_KEYS) come from the platform.
//
// Privacy: nothing the user sends and nothing the model writes is logged or stored. The log has the kind, the HTTP
// status and, for a model error, its status code. Never a body, a question, a reply, a token or a JWS.

import Anthropic from "npm:@anthropic-ai/sdk@1.8.0";

import { APPLE_ROOT_G3_SHA256, type EntitlementRules, hmacHex, isKey, verifyEntitlement } from "./entitlement.ts";
import { type GooglePlayRules, playServiceAccountJson, serviceAccount, verifyGooglePlay } from "./google_play.ts";
import { BUDGET, isObject, type Json, type Kind, KINDS, num, type Plan, PLANS, sentChars } from "./plans.ts";

// ETFTOGO_AI_MODEL swaps the model without a code change (a retired id, say); the replacement must take adaptive
// thinking, `effort` and JSON-schema output like this one.
const MODEL = Deno.env.get("ETFTOGO_AI_MODEL") || "claude-haiku-5-5";

/** The key shared with SQL (etftogo.ai_key), or null when ETFTOGO_AI_KEY is missing or not 64 lowercase hex. */
function aiKey(): string | null {
  const key = (Deno.env.get("ETFTOGO_AI_KEY") ?? "").trim();
  return isKey(key) ? key : null;
}

/** 會員＋AI by the month and by the year (App/Membership/MemberView.swift, MembershipProducts.ai). */
const AI_PRODUCTS = ["tw.sonia.etftogo.member.ai.monthly", "tw.sonia.etftogo.member.ai.yearly"] as const;

/** What counts as the AI subscription (entitlement.ts does the checking). */
function entitlementRules(key: string): EntitlementRules {
  return {
    bundleId: Deno.env.get("ETFTOGO_AI_BUNDLE_ID") ?? "com.sonia.etftogo",
    productIds: AI_PRODUCTS,
    allowSandbox: Deno.env.get("ETFTOGO_AI_SANDBOX") !== "off",
    rootSha256: APPLE_ROOT_G3_SHA256,
    now: Date.now(),
    subscriptionKey: key,
  };
}

/** The same products bought on Google Play (google_play.ts asks Google itself; the Android app sends the token). */
function googlePlayRules(key: string): GooglePlayRules {
  return {
    packageName: Deno.env.get("ETFTOGO_AI_PACKAGE_NAME") ?? "com.sonia.etftogo",
    productIds: AI_PRODUCTS,
    allowTest: Deno.env.get("ETFTOGO_AI_SANDBOX") !== "off",
    now: Date.now(),
    subscriptionKey: key,
  };
}

const MAX_BODY_BYTES = 400_000;

/** Token → HTTP status and the sentence the app may show when it has none of its own. */
const ERRORS: Record<string, [number, string]> = {
  method: [405, "只接受 POST。"],
  not_signed_in: [401, "請先登入。"],
  bad_request: [400, "資料格式不對，請更新 App 後再試。"],
  too_large: [413, "內容太長了，請縮短一點再試。"],
  member_required: [402, "這是會員＋AI 的功能。"],
  // 前 7 天的 10 次試用用完了 (20261219_etftogo_ai_trial.sql). 402 like member_required, so an app that does not know
  // the token still offers the plan.
  trial_over: [402, "免費試用的 10 次用完了，訂會員＋AI 就能繼續用。"],
  shared: [403, "這個訂閱這個月已在太多帳號使用。"],
  limit: [429, "這個月的次數用完了，下個月 1 號會重新計算。"],
  refused: [422, "這個問題 AI 不方便回答，換個問法試試。"],
  // Says nothing about the count: a failure the model billed is given back only 5 times a month per kind
  // (etftogo_ai_give_back).
  ai_failed: [502, "AI 暫時沒有回應，請稍後再試。"],
  ai_not_configured: [503, "AI 服務還沒開放。"],
  not_ready: [503, "AI 服務還沒開放。"],
};

class Failure {
  constructor(readonly token: string, readonly extra: Json = {}) {}
}

const respond = (status: number, body: Json) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json; charset=utf-8" } });

function failure(kind: string, f: Failure): Response {
  const [status, message] = ERRORS[f.token] ?? [502, ERRORS.ai_failed[1]];
  console.log(JSON.stringify({ kind, status }));
  return respond(status, { error: f.token, message, ...f.extra });
}

function publicKey(): string {
  const legacy = Deno.env.get("SUPABASE_ANON_KEY");
  if (legacy) return legacy;
  const keys = JSON.parse(Deno.env.get("SUPABASE_PUBLISHABLE_KEYS") ?? "{}") as Record<string, string>;
  return keys.default ?? Object.values(keys)[0] ?? "";
}

/**
 * This app's own Anthropic key, or null. Only ETFTOGO_ANTHROPIC_API_KEY: the Supabase project is shared with other
 * apps, and the owner decided (2026-12-07) that 存股獸 bills to a workspace of its own with its own monthly spend limit.
 * A shared ANTHROPIC_API_KEY in the project is never used, so forgetting this secret means 「AI 服務還沒開放」 (nothing
 * counted, nothing billed), not a bill on another app's key.
 */
export function anthropicKey(env: { get(name: string): string | undefined } = Deno.env): string | null {
  const key = (env.get("ETFTOGO_ANTHROPIC_API_KEY") ?? "").trim();
  return key || null;
}

let anthropic: Anthropic | null = null;
function claude(): Anthropic | null {
  const key = anthropicKey();
  if (!key) return null;
  return (anthropic ??= new Anthropic({ apiKey: key }));
}

// ---------------------------------------------------------------------------------------------------------------------
// Usage (SQL as the user)
// ---------------------------------------------------------------------------------------------------------------------

interface Taken {
  ticket: string;
  month: string;
  used: number;
  cap: number;
}

async function rpc(name: string, params: Json, authorization: string): Promise<unknown> {
  const response = await fetch(`${Deno.env.get("SUPABASE_URL")}/rest/v1/rpc/${name}`, {
    method: "POST",
    headers: { apikey: publicKey(), Authorization: authorization, "Content-Type": "application/json" },
    body: JSON.stringify(params),
  });
  if (response.status === 401 || response.status === 403) throw new Failure("not_signed_in");
  // 404: the SQL has not been applied yet. Anything else: the database is not answering.
  if (!response.ok) throw new Failure("not_ready");
  const text = await response.text();
  return text ? JSON.parse(text) : null;
}

async function take(kind: Kind, subscription: string, proof: string, authorization: string): Promise<Taken> {
  const params = { p_kind: kind, p_subscription: subscription, p_proof: proof };
  const result = await rpc("etftogo_ai_take", params, authorization);
  if (!isObject(result)) throw new Failure("not_ready");
  if (typeof result.error === "string") {
    if (result.error === "limit") {
      // The account and the subscription have the same cap, so the figures fit either way. scope "subscription":
      // another account of this subscription used it, or this account was deleted and made again this month.
      const scope = result.scope === "subscription" ? { scope: "subscription" } : {};
      throw new Failure("limit", { month: result.month, used: result.used, cap: result.cap, ...scope });
    }
    if (result.error === "shared") throw new Failure("shared");
    // ETFTOGO_AI_KEY is not the key in etftogo.ai_key: the service is not set up yet, nothing was counted.
    if (result.error === "bad_proof") throw new Failure("not_ready");
    throw new Failure("bad_request");
  }
  if (typeof result.ticket !== "string") throw new Failure("not_ready");
  return { ticket: result.ticket, month: String(result.month), used: num(result.used), cap: num(result.cap) };
}

/**
 * Asks SQL to give back a failed use. `billed` false (Anthropic answered with an error status, nothing billed): it
 * always goes back. `billed` true: SQL gives it back at most 5 times a month per kind, per account and per subscription.
 */
async function giveBack(ticket: string, billed: boolean, authorization: string): Promise<void> {
  try {
    await rpc("etftogo_ai_give_back", { p_ticket: ticket, p_billed: billed }, authorization);
  } catch {
    // A use that cannot be given back is not worth failing the answer over.
  }
}

/**
 * Whether the model was paid for the failed call. Not when Anthropic answered with an error status (an
 * Anthropic.APIError with a numeric status: 400, 401, 402, 403, 404, 408, 409, 413, 422, 429, 500, 529, …): such a
 * request is refused before it is billed (the SDK's own retries of 408/409/429/5xx included). Everything else counts
 * as billed: a Failure or an unreadable answer comes after a response that was billed, and a connection error or a
 * timeout (no status) may have been cut off after the model had done, and billed, the work.
 */
export function billed(error: unknown): boolean {
  return !(error instanceof Anthropic.APIError && typeof error.status === "number");
}

async function ask(ai: Anthropic, plan: Plan): Promise<Json> {
  const response = await ai.messages.create({
    model: MODEL,
    max_tokens: plan.maxTokens,
    system: plan.system,
    messages: plan.messages,
    output_config: plan.schema
      ? { effort: plan.effort, format: { type: "json_schema", schema: plan.schema } }
      : { effort: plan.effort },
  });
  if (response.stop_reason === "refusal") throw new Failure("refused");
  // Thinking counts against max_tokens too. A cut-off JSON answer cannot be read; a cut-off chat reply still can.
  if (response.stop_reason === "max_tokens" && plan.schema) throw new Failure("ai_failed");
  const text = response.content
    .filter((block): block is Anthropic.TextBlock => block.type === "text")
    .map((block) => block.text)
    .join("")
    .trim();
  if (!text) throw new Failure("ai_failed");
  return plan.shape(plan.schema ? JSON.parse(text) : text);
}

/**
 * The account is on etftogo.developers (asked through etftogo_is_developer() as the user, the same question the app's
 * DeveloperAccess asks). False on any failure: a developer who cannot be confirmed is treated like anyone else.
 */
// 前 7 天的 AI 試用 (owner 2026-12-19: 10 answers during the account's 7 open days, without a purchase;
// Backend/supabase/20261219_etftogo_ai_trial.sql). Taken and given back in SQL as the user, each with its own proof
// signed with ETFTOGO_AI_KEY, so only this function can do either.
interface Trial {
  used: number;
  cap: number;
}

async function takeTrial(proof: string, authorization: string): Promise<Trial> {
  const result = await rpc("etftogo_ai_trial_take", { p_proof: proof }, authorization);
  if (!isObject(result)) throw new Failure("not_ready");
  if (typeof result.error === "string") {
    if (result.error === "limit") throw new Failure("trial_over", { trial: true, used: result.used, cap: result.cap });
    if (result.error === "bad_proof") throw new Failure("not_ready");
    // No 7-day start on record, or the 7 days are over: as before the trial existed.
    throw new Failure("member_required");
  }
  return { used: num(result.used), cap: num(result.cap) };
}

async function giveBackTrial(proof: string, billed: boolean, authorization: string): Promise<void> {
  try {
    await rpc("etftogo_ai_trial_back", { p_proof: proof, p_billed: billed }, authorization);
  } catch {
    // A use that cannot be given back is not worth failing the answer over.
  }
}

async function isDeveloper(authorization: string): Promise<boolean> {
  try {
    return (await rpc("etftogo_is_developer", {}, authorization)) === true;
  } catch {
    return false;
  }
}

/**
 * 開發者帳號 (owner 2026-12-09: 「我要做測試」): an account on the developer list uses the AI tools without a
 * 會員＋AI purchase, so it can test them. It is counted like a subscription of its own, named
 * HMAC-SHA256(key, "developer:<user id>") so it can never be the name of a real subscription, with the same monthly
 * cap; only asked when there is no valid purchase, so a developer who did buy is counted on the purchase.
 */
export async function developerSubscription(key: string, uid: string, developer: () => Promise<boolean>): Promise<string | null> {
  if (!uid || !(await developer())) return null;
  return await hmacHex(key, `developer:${uid}`);
}

// ---------------------------------------------------------------------------------------------------------------------
// Entry
// ---------------------------------------------------------------------------------------------------------------------

Deno.serve(async (request) => {
  let kind = "?";
  if (request.method !== "POST") return failure(kind, new Failure("method"));
  const authorization = request.headers.get("Authorization") ?? "";
  if (!authorization.startsWith("Bearer ")) return failure(kind, new Failure("not_signed_in"));

  const declared = Number(request.headers.get("Content-Length") ?? "0");
  if (declared > MAX_BODY_BYTES) return failure(kind, new Failure("too_large"));
  let body: Json;
  try {
    const text = await request.text();
    if (new TextEncoder().encode(text).length > MAX_BODY_BYTES) return failure(kind, new Failure("too_large"));
    const parsed = JSON.parse(text);
    if (!isObject(parsed)) return failure(kind, new Failure("bad_request"));
    body = parsed;
  } catch {
    return failure(kind, new Failure("bad_request"));
  }
  if (body.kind !== "usage" && !KINDS.includes(body.kind as Kind)) return failure(kind, new Failure("bad_request"));
  kind = String(body.kind);

  // Not configured yet: answer before counting anything.
  const ai = claude();
  const key = aiKey();
  if (!ai || !key) return failure(kind, new Failure("ai_not_configured"));

  // Who is asking: the token's own account (never an id from the body). Its id is what auth.uid() is in SQL.
  const user = await fetch(`${Deno.env.get("SUPABASE_URL")}/auth/v1/user`, {
    headers: { apikey: publicKey(), Authorization: authorization },
  });
  const who: unknown = user.ok ? await user.json().catch(() => null) : null;
  const uid = isObject(who) && typeof who.id === "string" ? who.id.toLowerCase() : "";
  if (!uid) return failure(kind, new Failure("not_signed_in"));

  if (kind === "usage") {
    try {
      const usage = await rpc("etftogo_ai_usage", {}, authorization);
      // The 7 days' trial beside the month's counts; left out when its SQL is not there yet.
      const trial = await rpc("etftogo_ai_trial", {}, authorization).catch(() => null);
      console.log(JSON.stringify({ kind, status: 200 }));
      return respond(200, { kind, usage: isObject(usage) ? { ...usage, ...(isObject(trial) ? { trial } : {}) } : {} });
    } catch (error) {
      return failure(kind, error instanceof Failure ? error : new Failure("not_ready"));
    }
  }

  const subscription = await verifyEntitlement(body.entitlement, entitlementRules(key)) ??
    await verifyGooglePlay(body.googlePlay, googlePlayRules(key), serviceAccount(playServiceAccountJson())) ??
    await developerSubscription(key, uid, () => isDeveloper(authorization));
  const plan = isObject(body.input) ? PLANS[kind as Kind](body.input) : null;
  if (!subscription) {
    // No purchase and not a developer: one of the 7 days' 10 answers, if the account still has any.
    if (!plan) return failure(kind, new Failure("bad_request"));
    if (sentChars(plan) > BUDGET[kind as Kind]) return failure(kind, new Failure("too_large"));
    let trial: Trial;
    try {
      trial = await takeTrial(await hmacHex(key, `take:${uid}:trial`), authorization);
    } catch (error) {
      // Anything but 「the 10 are spent」 (the SQL not applied yet, the database not answering) reads as it did before
      // the trial existed: this is a 會員＋AI tool.
      return failure(kind, error instanceof Failure && error.token === "trial_over" ? error : new Failure("member_required"));
    }
    const back = await hmacHex(key, `take:${uid}:trial-back`);
    try {
      const output = await ask(ai, plan);
      if (request.signal.aborted) {
        await giveBackTrial(back, true, authorization);
        console.log(JSON.stringify({ kind, status: 499, trial: true }));
        return failure(kind, new Failure("ai_failed"));
      }
      console.log(JSON.stringify({ kind, status: 200, trial: true }));
      return respond(200, { kind, output, usage: { month: "trial", used: trial.used, cap: trial.cap } });
    } catch (error) {
      await giveBackTrial(back, billed(error), authorization);
      if (error instanceof Failure) return failure(kind, error);
      console.log(JSON.stringify({ kind, model_error: error instanceof Anthropic.APIError ? error.status : (error as Error)?.name }));
      return failure(kind, new Failure("ai_failed"));
    }
  }

  if (!plan) return failure(kind, new Failure("bad_request"));
  // Cannot happen while every input is cut to LIMITS (plans_test.ts builds each kind at its largest); kept so a later
  // change to a prompt or a limit refuses before counting a use instead of sending an oversized request.
  if (sentChars(plan) > BUDGET[kind as Kind]) return failure(kind, new Failure("too_large"));

  let taken: Taken;
  try {
    taken = await take(kind as Kind, subscription, await hmacHex(key, `take:${uid}:${subscription}`), authorization);
  } catch (error) {
    return failure(kind, error instanceof Failure ? error : new Failure("not_ready"));
  }

  try {
    const output = await ask(ai, plan);
    // The app gave up waiting (its 90-second timeout, or the phone left the app and the connection went) while the
    // model was still working: the answer can never reach it, so the use goes back, as a billed failure (at most 5 a
    // month per kind, so walking away cannot make answers free). Checked before the response is returned: Deno's
    // legacy abort also fires once a request has finished normally, which is only after this point.
    if (request.signal.aborted) {
      await giveBack(taken.ticket, true, authorization);
      console.log(JSON.stringify({ kind, status: 499 }));
      return failure(kind, new Failure("ai_failed"));
    }
    console.log(JSON.stringify({ kind, status: 200 }));
    return respond(200, { kind, output, usage: { month: taken.month, used: taken.used, cap: taken.cap } });
  } catch (error) {
    await giveBack(taken.ticket, billed(error), authorization);
    if (error instanceof Failure) return failure(kind, error);
    // Only the model's status code or the error's name: never the request or the reply.
    console.log(JSON.stringify({ kind, model_error: error instanceof Anthropic.APIError ? error.status : (error as Error)?.name }));
    return failure(kind, new Failure("ai_failed"));
  }
});
