// 存股獸 會員 helper: two small answers the app needs from the server (擁有者 2026-12-12「OK，全做。」).
//
//   POST /functions/v1/etftogo-member
//   Headers: Content-Type: application/json, apikey: <anon>, Authorization: Bearer <the signed-in account's access token>
//   Deploy with verify_jwt on: both kinds need a signed-in account; the account is the token's own, never one from the
//   body.
//
// kind "open": when the first 3 days started (前 3 天全開, then only the plan page).
//   Request  {"kind":"open","platform":"android"|"ios","device":"<64 lowercase hex>"?,"since":"<ISO 8601>"?}
//            device is optional. Android sends SHA-256(ANDROID_ID + ":" + packageName) in hex; iPhone 1.0.1 leaves it
//            out (the account key alone).
//            since is optional: the start the phone itself has kept (iPhone: its Keychain date; Android: its record),
//            e.g. "2026-11-22T06:30:00.000Z". It can only move the server's dates earlier; the database ignores one
//            before 2026-11-01 (Taipei) or in the future. One that is not an ISO 8601 date-time with a zone is ignored
//            here (never an error). Until the database has 20261212b_etftogo_member_open_earliest.sql it is ignored
//            too: the call is made again without it.
//   Response 200 {"kind":"open","startedAt":"<ISO 8601>","serverNow":"<ISO 8601>"}
//            startedAt is the earliest date the server has for this account or this device (today if neither had
//            one). The app keeps the earlier of this and its own record, and judges "3 days over?" against
//            serverNow, not the phone's clock.
//   The work is in SQL (public.etftogo_member_open, 20261212_etftogo_member_open.sql): the hashing key is made and kept
//   in Supabase Vault and never leaves the database.
//
// kind "renewal": Google's own word on an Android purchase, for the yearly plan's 7-day reminder (年繳續訂前 7 天提醒).
//   Request  {"kind":"renewal","productId":"<id>","purchaseToken":"<Play purchase token>"}
//   Response 200 {"kind":"renewal","productId":"…","state":"ACTIVE"|"CANCELED"|…,"expiryTime":"<ISO 8601>",
//                 "autoRenewEnabled":true|false,"test":true|false}
//   Asks purchases.subscriptionsv2.get with the same service account as etftogo-ai (secret
//   ETFTOGO_GOOGLE_PLAY_SERVICE_ACCOUNT). Nothing is stored; the token is never logged.
//
// Errors: {"error":"<token>","message":"<中文>"} with
//   400 bad_request      body, platform, device, productId or token not acceptable
//   401 not_signed_in    no token, or the token is not a signed-in account
//   404 not_found        renewal: Google does not know the token, or it is not one of this app's member products
//   405 method           not POST
//   502 upstream         the database or Google did not answer; try again later
//   503 not_configured   renewal: the service account secret is not set yet; open: the migration is not applied yet

import { type Fetch, serviceAccount, subscriptionStatus } from "../etftogo-ai/google_play.ts";

export const MEMBER_PRODUCTS = [
  "tw.sonia.etftogo.member.pocket.monthly",
  "tw.sonia.etftogo.member.pocket.yearly",
  "tw.sonia.etftogo.member.ai.monthly",
  "tw.sonia.etftogo.member.ai.yearly",
] as const;

const MAX_BODY_BYTES = 8 * 1024;

const ERRORS: Record<string, [number, string]> = {
  bad_request: [400, "要求的內容不對"],
  not_signed_in: [401, "請先登入"],
  not_found: [404, "查不到這筆訂閱"],
  method: [405, "只接受 POST"],
  upstream: [502, "伺服器暫時沒有回應，請稍後再試"],
  not_configured: [503, "伺服器還沒設定好"],
};

export interface Env {
  supabaseUrl: string;
  publicKey: string;
  packageName: string;
  serviceAccountJson: string | undefined;
}

export function envFromDeno(): Env {
  const legacy = Deno.env.get("SUPABASE_ANON_KEY");
  let publicKey = legacy ?? "";
  if (!publicKey) {
    const keys = JSON.parse(Deno.env.get("SUPABASE_PUBLISHABLE_KEYS") ?? "{}") as Record<string, string>;
    publicKey = keys.default ?? Object.values(keys)[0] ?? "";
  }
  return {
    supabaseUrl: Deno.env.get("SUPABASE_URL") ?? "",
    publicKey,
    packageName: Deno.env.get("ETFTOGO_AI_PACKAGE_NAME") ?? "com.sonia.etftogo",
    serviceAccountJson: Deno.env.get("ETFTOGO_GOOGLE_PLAY_SERVICE_ACCOUNT"),
  };
}

const respond = (status: number, body: Record<string, unknown>) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json; charset=utf-8" } });

function failure(kind: string, token: keyof typeof ERRORS | string): Response {
  const [status, message] = ERRORS[token] ?? ERRORS.upstream;
  console.log(JSON.stringify({ kind, status }));
  return respond(status, { error: token in ERRORS ? token : "upstream", message });
}

/** The phone's own start: an ISO 8601 date-time with a zone (Z or ±hh:mm), else null (ignored, never an error). */
export function sinceOf(value: unknown): string | null {
  if (typeof value !== "string" || value.length > 40) return null;
  if (!/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{1,9})?(Z|[+-]\d{2}:\d{2})$/.test(value)) return null;
  const at = Date.parse(value);
  return Number.isFinite(at) ? new Date(at).toISOString() : null;
}

const isObject = (value: unknown): value is Record<string, unknown> =>
  typeof value === "object" && value !== null && !Array.isArray(value);

export async function handle(request: Request, env: Env, fetchFn: Fetch = fetch, now = Date.now()): Promise<Response> {
  let kind = "?";
  if (request.method !== "POST") return failure(kind, "method");
  const authorization = request.headers.get("Authorization") ?? "";
  if (!authorization.startsWith("Bearer ")) return failure(kind, "not_signed_in");

  let body: Record<string, unknown>;
  try {
    const text = await request.text();
    if (new TextEncoder().encode(text).length > MAX_BODY_BYTES) return failure(kind, "bad_request");
    const parsed = JSON.parse(text);
    if (!isObject(parsed)) return failure(kind, "bad_request");
    body = parsed;
  } catch {
    return failure(kind, "bad_request");
  }
  if (body.kind !== "open" && body.kind !== "renewal") return failure(kind, "bad_request");
  kind = body.kind;

  if (kind === "open") {
    const platform = body.platform;
    const device = body.device ?? null;
    if (platform !== "android" && platform !== "ios") return failure(kind, "bad_request");
    if (device !== null && (typeof device !== "string" || !/^[0-9a-f]{64}$/.test(device))) return failure(kind, "bad_request");
    const since = sinceOf(body.since);
    const call = (withSince: boolean) =>
      fetchFn(`${env.supabaseUrl}/rest/v1/rpc/etftogo_member_open`, {
        method: "POST",
        headers: { apikey: env.publicKey, Authorization: authorization, "Content-Type": "application/json" },
        body: JSON.stringify(withSince ? { p_platform: platform, p_device: device, p_since: since } : { p_platform: platform, p_device: device }),
      });
    let response: Response;
    try {
      response = await call(since !== null);
      // A database without p_since yet (20261212b not applied): the same call without it.
      if (response.status === 404 && since !== null) response = await call(false);
    } catch {
      return failure(kind, "upstream");
    }
    if (response.status === 401 || response.status === 403) return failure(kind, "not_signed_in");
    if (response.status === 404) return failure(kind, "not_configured");
    if (response.status === 400) return failure(kind, "bad_request");
    if (!response.ok) return failure(kind, "upstream");
    const answer: unknown = await response.json().catch(() => null);
    if (!isObject(answer)) return failure(kind, "upstream");
    const started = Date.parse(String(answer.started_at));
    const serverNow = Date.parse(String(answer.server_now));
    if (!Number.isFinite(started) || !Number.isFinite(serverNow)) return failure(kind, "upstream");
    console.log(JSON.stringify({ kind, status: 200 }));
    return respond(200, {
      kind,
      startedAt: new Date(started).toISOString(),
      serverNow: new Date(serverNow).toISOString(),
    });
  }

  // renewal: only a signed-in account may spend the Play API's quota.
  let who: unknown = null;
  try {
    const user = await fetchFn(`${env.supabaseUrl}/auth/v1/user`, {
      headers: { apikey: env.publicKey, Authorization: authorization },
    });
    who = user.ok ? await user.json().catch(() => null) : null;
  } catch {
    return failure(kind, "upstream");
  }
  if (!isObject(who) || typeof who.id !== "string" || !who.id) return failure(kind, "not_signed_in");

  const productId = body.productId;
  if (typeof productId !== "string" || !(MEMBER_PRODUCTS as readonly string[]).includes(productId)) {
    return failure(kind, "bad_request");
  }
  const status = await subscriptionStatus(
    body.purchaseToken,
    env.packageName,
    [productId],
    serviceAccount(env.serviceAccountJson),
    now,
    fetchFn,
  );
  if (typeof status === "string") return failure(kind, status);
  console.log(JSON.stringify({ kind, status: 200 }));
  return respond(200, { kind, ...status });
}
