// 存股獸 對戰 (docs/superpowers/plans/2026-12-06-battle-training-daily-contract.md §B.9).
//
// The app (package C, BattleBackend.swift) talks only to this function:
//   POST https://bpovoxjdqdwhhlfwgpep.supabase.co/functions/v1/etftogo-battle
//   Content-Type: application/json, apikey: <anon>, Authorization: Bearer <the signed-in account's access token>
//
//   {"action":"nickname"}                                   → {"ok":true,"nickname":"小存" | null}
//   {"action":"nickname","nickname":"小存"}                  → {"ok":true,"nickname":"小存"}   (stored folded)
//   {"action":"issue","deck":[5 cards]}                     → {"ok":true,"battle":{…}}
//   {"action":"peek","code":"123456"}                       → {"ok":true,"challenge":{…}}
//   {"action":"accept","code":"123456","deck":[5 cards]}    → {"ok":true,"battle":{…}}
//   {"action":"list"}                                       → {"ok":true,"battles":[…]}
//   {"action":"get","id":"<uuid>"}                          → {"ok":true,"battle":{…}}
//   Any failure                                             → {"error":"<中文>"} with the §B.9 HTTP status.
//
// It checks who is asking (the gateway verifies the token too: deploy with verify_jwt on), checks each request's
// shape, then calls the public.etftogo_battle_* RPC AS THAT ACCOUNT, so RLS and auth.uid() decide what it can see.
// The service role is never used and no secrets are needed: SUPABASE_URL and SUPABASE_ANON_KEY come from the platform.
//
// The SQL (Backend/supabase/20261207_etftogo_battles.sql) has the final say on every rule. Some outcomes come back
// as a 200 `{"error":"<token>"}` instead of a raised error, because PostgREST rolls back the whole call on a raise
// and those outcomes must keep a write (the failed-code count behind too_many_tries, a challenge marked expired).
// Both forms map through the same table here.
//
// Privacy: the log has the action and the status code only. Never the body, a nickname, a code or a token.

/** §B.9: token → HTTP status and the message the app shows as is. */
const ERRORS: Record<string, [number, string]> = {
  not_signed_in: [401, "登入已過期，請重新登入。"],
  bad_request: [400, "資料格式不對，請更新 App 後再試。"],
  nickname_required: [400, "先取一個暱稱才能對戰。"],
  nickname_length: [400, "暱稱要 2–10 個字。"],
  nickname_chars: [400, "暱稱裡有不能用的符號。"],
  nickname_blocked: [400, "這個暱稱不能用，換一個吧。"],
  deck_shape: [400, "牌組要剛好 5 張不同的卡，排好 1 到 5 的順序。"],
  card_not_collected: [400, "牌組裡有還沒收集的卡。"],
  level_too_high: [400, "訓練等級跟雲端備份對不上，請稍等同步完成再試。"],
  not_enough_points: [400, "牌組的訓練等級超過賺到的訓練點。"],
  no_cloud_copy: [400, "找不到雲端備份，請稍等同步完成再試。"],
  too_many_waiting: [429, "同時最多 10 個等待應戰的挑戰。"],
  code_not_found: [404, "找不到這個挑戰碼，可能打錯或已經失效。"],
  code_expired: [410, "這個挑戰碼已經過期了（7 天有效）。"],
  code_used: [409, "這個挑戰已經有人應戰了。"],
  own_challenge: [400, "這是你自己發出的挑戰，傳給朋友吧！"],
  too_many_tries: [429, "試太多次了，請一小時後再試。"],
  battle_not_found: [404, "找不到這場對戰。"],
};

const MAX_BODY_BYTES = 16384;
const CODE = /^[0-9]{6}$/;
const UUID = /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;
const CARD_CODE = /^[0-9]{4,6}[A-Z]?$/;
const CARD_KEYS = new Set(["code", "order", "series", "level", "alloc", "lv10"]);
const SERIES = new Set(["marketCap", "highDividend", "bond", "theme"]);
const ALLOC_KEYS = ["atk", "def", "hp", "spd"] as const;
/** A UTF-16 half without its partner: Postgres text cannot hold it, so it must never reach the RPC. */
const LONE_SURROGATE = /[\uD800-\uDBFF](?![\uDC00-\uDFFF])|(?<![\uD800-\uDBFF])[\uDC00-\uDFFF]/;

type Json = Record<string, unknown>;
type Action = "nickname" | "issue" | "peek" | "accept" | "list" | "get";

/** What one action sends to which RPC, and the key its result goes under. */
interface Call {
  action: Action;
  rpc: string;
  params: Json;
  key: "nickname" | "battle" | "challenge" | "battles";
}

class Failure {
  constructor(readonly token: string, readonly upstream = 0) {}
}

const respond = (status: number, body: Json) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json; charset=utf-8" } });

function failure(action: string, f: Failure): Response {
  const known = ERRORS[f.token];
  const [status, message] = known ?? [502, `對戰伺服器暫時無法使用（${f.upstream}），請稍後再試。`];
  console.log(JSON.stringify({ action, status, ...(known ? {} : { upstream: f.upstream }) }));
  return respond(status, { error: message });
}

const isObject = (value: unknown): value is Json =>
  typeof value === "object" && value !== null && !Array.isArray(value);

const isInt = (value: unknown, low: number, high: number): value is number =>
  typeof value === "number" && Number.isInteger(value) && value >= low && value <= high;

/** §B.5-1, the same rules the SQL checks again (the SQL wins). Anything off is a bad request here. */
export function validDeck(deck: unknown): deck is Json[] {
  if (!Array.isArray(deck) || deck.length !== 5) return false;
  const codes = new Set<string>();
  const orders = new Set<number>();
  for (const card of deck) {
    if (!isObject(card)) return false;
    if (Object.keys(card).some((key) => !CARD_KEYS.has(key))) return false;
    const { code, order, series, level, alloc, lv10 } = card;
    if (typeof code !== "string" || !CARD_CODE.test(code)) return false;
    if (!isInt(order, 1, 5) || !isInt(level, 1, 10)) return false;
    if (typeof series !== "string" || !SERIES.has(series)) return false;
    if (!isObject(alloc) || Object.keys(alloc).sort().join(",") !== ALLOC_KEYS.join(",")) return false;
    let spent = 0;
    for (const key of ALLOC_KEYS) {
      const points = alloc[key];
      if (!isInt(points, 0, 9)) return false;
      spent += points;
    }
    if (spent > level - 1) return false;
    if (lv10 !== undefined && lv10 !== null && lv10 !== "move" && lv10 !== "boost") return false;
    if (lv10 !== undefined && lv10 !== null && level !== 10) return false;
    codes.add(code);
    orders.add(order);
  }
  return codes.size === 5 && orders.size === 5;
}

/** Turns a request body into its RPC call, or the token to answer with. Unknown keys are ignored, never forwarded. */
export function parseCall(body: unknown): Call | Failure {
  if (!isObject(body) || typeof body.action !== "string") return new Failure("bad_request");
  switch (body.action) {
    case "nickname": {
      const nickname = body.nickname;
      if (nickname === undefined || nickname === null) return { action: "nickname", rpc: "etftogo_battle_nickname", params: {}, key: "nickname" };
      if (typeof nickname !== "string" || [...nickname].length > 40) return new Failure("bad_request");
      // NUL and lone surrogates are characters the rules forbid anyway (§C.2), and Postgres text cannot carry them.
      if (nickname.includes("\u0000") || LONE_SURROGATE.test(nickname)) return new Failure("nickname_chars");
      return { action: "nickname", rpc: "etftogo_battle_nickname", params: { new_nickname: nickname }, key: "nickname" };
    }
    case "issue":
      if (!validDeck(body.deck)) return new Failure("bad_request");
      return { action: "issue", rpc: "etftogo_battle_issue", params: { deck: body.deck }, key: "battle" };
    case "peek":
      if (typeof body.code !== "string" || !CODE.test(body.code)) return new Failure("bad_request");
      return { action: "peek", rpc: "etftogo_battle_peek", params: { battle_code: body.code }, key: "challenge" };
    case "accept":
      if (typeof body.code !== "string" || !CODE.test(body.code) || !validDeck(body.deck)) return new Failure("bad_request");
      return { action: "accept", rpc: "etftogo_battle_accept", params: { battle_code: body.code, deck: body.deck }, key: "battle" };
    case "list":
      return { action: "list", rpc: "etftogo_battle_list", params: {}, key: "battles" };
    case "get":
      if (typeof body.id !== "string" || !UUID.test(body.id)) return new Failure("bad_request");
      return { action: "get", rpc: "etftogo_battle_get", params: { battle_id: body.id.toLowerCase() }, key: "battle" };
    default:
      return new Failure("bad_request");
  }
}

/** A PostgREST error body or a returned `{"error": token}` → the token, when it is one of ours. */
export function tokenOf(body: unknown): string | null {
  if (!isObject(body)) return null;
  if (body.code === "28000") return "not_signed_in";
  const token = typeof body.message === "string" ? body.message : typeof body.error === "string" ? body.error : null;
  return token !== null && token in ERRORS ? token : null;
}

/** The RPC's 200 result checked against what each action promises, so the app never decodes a surprise. */
function resultFits(call: Call, result: unknown): boolean {
  switch (call.key) {
    case "nickname": return isObject(result) && (result.nickname === null || typeof result.nickname === "string");
    case "battles": return Array.isArray(result) && result.every(isObject);
    case "battle": return isObject(result) && typeof result.id === "string";
    case "challenge": return isObject(result) && typeof result.code === "string" && Array.isArray(result.cards);
  }
}

async function readBody(request: Request): Promise<unknown> {
  const declared = Number(request.headers.get("Content-Length") ?? "0");
  if (declared > MAX_BODY_BYTES) throw new Failure("bad_request");
  const bytes = new Uint8Array(await request.arrayBuffer());
  if (bytes.byteLength > MAX_BODY_BYTES) throw new Failure("bad_request");
  try {
    return JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(bytes));
  } catch {
    throw new Failure("bad_request");
  }
}

export async function handle(request: Request): Promise<Response> {
  if (request.method !== "POST") return respond(405, { error: "只接受 POST。" });
  let action = "-";
  try {
    const authorization = request.headers.get("Authorization") ?? "";
    if (!authorization.startsWith("Bearer ")) return failure(action, new Failure("not_signed_in"));
    const url = Deno.env.get("SUPABASE_URL") ?? "";
    const anon = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
    if (!url || !anon) return failure(action, new Failure("unknown", 500));

    // Who is asking: the token's own account. The RPCs read auth.uid() from the same token; no id comes from the body.
    const user = await fetch(`${url}/auth/v1/user`, { headers: { apikey: anon, Authorization: authorization } });
    await user.body?.cancel();
    if (user.status !== 200) return failure(action, new Failure("not_signed_in"));

    const call = parseCall(await readBody(request));
    if (call instanceof Failure) return failure(action, call);
    action = call.action;

    const answer = await fetch(`${url}/rest/v1/rpc/${call.rpc}`, {
      method: "POST",
      headers: { apikey: anon, Authorization: authorization, "Content-Type": "application/json" },
      body: JSON.stringify(call.params),
    });
    let result: unknown = null;
    try { result = await answer.json(); } catch { /* an empty or broken body is an unknown failure below */ }
    const token = tokenOf(result);
    if (!answer.ok || token !== null) return failure(action, new Failure(token ?? "unknown", answer.status));
    if (!resultFits(call, result)) return failure(action, new Failure("unknown", answer.status));

    const value = call.key === "nickname" ? (result as Json).nickname : result;
    console.log(JSON.stringify({ action, status: 200 }));
    return respond(200, { ok: true, [call.key]: value });
  } catch (error) {
    if (error instanceof Failure) return failure(action, error);
    // The auth or database endpoint could not be reached at all.
    return failure(action, new Failure("unknown", 503));
  }
}

Deno.serve((request) => handle(request));
