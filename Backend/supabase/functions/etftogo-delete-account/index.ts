// 存股獸 刪除帳號與雲端資料 (docs/superpowers/specs/2026-12-04-account-login-and-cloud-sync-design.md §3, §6).
//
// Called by the app with the signed-in account's access token (the gateway verifies it: deploy with verify_jwt on).
//   1. An Apple account sends a fresh authorization code from Sign in with Apple: it is exchanged for a token and that
//      token is revoked at Apple, as App Store guideline 5.1.1(v) asks.
//   2. `etftogo_delete_account()` deletes everything this app keeps for the account (the cloud copy, its battles, its
//      battle nickname, its failed-code count and its 會員＋AI monthly counts), called as the account itself (RLS-safe:
//      it answers for auth.uid()).
//   3. `etftogo_member_open_forget()` deletes the account's 前 7 天 start date (20261212_etftogo_member_open.sql). The
//      device's hashed row is kept on purpose (owner 2026-12-12), so deleting the account does not give 7 new days.
//   4. `etftogo_delete_login()` (20261217_etftogo_delete_login.sql) deletes the login record itself (auth.users: the
//      account id, email, and the name and picture Google sends), as Apple's "delete the entire account record" asks,
//      unless another app sharing this Supabase project (Meowmoir, 產品工作站) still has data under it: then only the
//      login stays (owner 2026-12-17, replacing the 2026-12-04 decision to always keep it).
//
// An account linked to both Apple and Google that signed in with Google this time has no Apple code to send (the app
// asks Apple only when the session itself came from Apple). Its data is still deleted, and the skipped revocation is
// logged (no ids); an Apple-only account always needs the code.
//
// Secrets (supabase secrets set …). This Supabase project is shared with other apps, whose functions may already use
// these names for another app: each is read as ETFTOGO_<name> first, then <name> (PRODUCTION_CHECKLIST.md step 4).
//   APPLE_TEAM_ID       the developer team id
//   APPLE_KEY_ID        a Sign in with Apple key's id (Certificates, Identifiers & Profiles › Keys)
//   APPLE_PRIVATE_KEY   that key's .p8 contents (PKCS#8 PEM)
//   APPLE_CLIENT_ID     the app's bundle id (the audience of its id tokens)
// SUPABASE_URL and SUPABASE_ANON_KEY are provided by the platform.

import { importPKCS8, SignJWT } from "npm:jose@5.9.6";

const json = (status: number, body: Record<string, unknown>) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });

/** This app's own secret when it has one (ETFTOGO_APPLE_…), else the plain name. */
const secret = (name: string) => Deno.env.get(`ETFTOGO_${name}`) ?? Deno.env.get(name);

async function appleClientSecret(): Promise<string> {
  const team = secret("APPLE_TEAM_ID");
  const keyId = secret("APPLE_KEY_ID");
  const pem = secret("APPLE_PRIVATE_KEY");
  const client = secret("APPLE_CLIENT_ID");
  if (!team || !keyId || !pem || !client) throw new Error("Apple 金鑰尚未設定");
  const key = await importPKCS8(pem.replace(/\\n/g, "\n"), "ES256");
  return await new SignJWT({})
    .setProtectedHeader({ alg: "ES256", kid: keyId })
    .setIssuer(team)
    .setIssuedAt()
    .setExpirationTime("5m")
    .setAudience("https://appleid.apple.com")
    .setSubject(client)
    .sign(key);
}

/** Exchanges the one-time code for a refresh token and revokes it: the app no longer has the person's authorisation. */
async function revokeApple(code: string): Promise<void> {
  const client = secret("APPLE_CLIENT_ID")!;
  const clientSecret = await appleClientSecret();
  const exchanged = await fetch("https://appleid.apple.com/auth/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ client_id: client, client_secret: clientSecret, code, grant_type: "authorization_code" }),
  });
  if (!exchanged.ok) throw new Error(`Apple 授權碼無效（${exchanged.status}）`);
  const tokens = await exchanged.json() as { refresh_token?: string; access_token?: string };
  const token = tokens.refresh_token ?? tokens.access_token;
  if (!token) throw new Error("Apple 沒有回傳可撤銷的授權");
  const revoked = await fetch("https://appleid.apple.com/auth/revoke", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      client_id: client,
      client_secret: clientSecret,
      token,
      token_type_hint: tokens.refresh_token ? "refresh_token" : "access_token",
    }),
  });
  if (!revoked.ok) throw new Error(`Apple 撤銷授權失敗（${revoked.status}）`);
}

Deno.serve(async (request) => {
  if (request.method !== "POST") return json(405, { error: "只接受 POST" });
  const authorization = request.headers.get("Authorization") ?? "";
  if (!authorization.startsWith("Bearer ")) return json(401, { error: "需要登入" });
  const url = Deno.env.get("SUPABASE_URL")!;
  const anon = Deno.env.get("SUPABASE_ANON_KEY")!;

  // Who is asking: the token's own account (never a user id from the body).
  const user = await fetch(`${url}/auth/v1/user`, { headers: { apikey: anon, Authorization: authorization } });
  if (!user.ok) return json(401, { error: "登入已過期" });
  const { app_metadata } = await user.json() as { app_metadata?: { provider?: string; providers?: string[] } };
  const providers = new Set([...(app_metadata?.providers ?? []), ...(app_metadata?.provider ? [app_metadata.provider] : [])]);
  const apple = providers.has("apple");
  const appleOnly = apple && [...providers].every((provider) => provider === "apple");

  let body: { apple_code?: unknown } = {};
  try { body = await request.json(); } catch { /* an empty body is fine for Google accounts */ }
  const appleCode = typeof body?.apple_code === "string" && body.apple_code.length > 0 && body.apple_code.length <= 4096
    ? body.apple_code
    : null;

  if (apple) {
    if (appleCode) {
      try { await revokeApple(appleCode); } catch (error) { return json(502, { error: String((error as Error).message) }); }
    } else if (appleOnly) {
      return json(400, { error: "需要重新用 Apple 確認一次" });
    } else {
      console.warn("delete-account: Apple revocation skipped (signed in with another linked provider)");
    }
  }

  const deleted = await fetch(`${url}/rest/v1/rpc/etftogo_delete_account`, {
    method: "POST",
    headers: { apikey: anon, Authorization: authorization, "Content-Type": "application/json" },
    body: "{}",
  });
  if (!deleted.ok) return json(502, { error: `雲端資料刪除失敗（${deleted.status}）` });

  // 前 7 天起算日 (20261212_etftogo_member_open.sql): the account's row goes; the hashed device row stays on purpose.
  // 404 = that migration is not applied yet, so there is nothing to delete.
  const forgot = await fetch(`${url}/rest/v1/rpc/etftogo_member_open_forget`, {
    method: "POST",
    headers: { apikey: anon, Authorization: authorization, "Content-Type": "application/json" },
    body: "{}",
  });
  if (!forgot.ok && forgot.status !== 404) return json(502, { error: `雲端資料刪除失敗（${forgot.status}）` });

  // The login itself, last (it ends this token's account). 404 = that migration is not applied yet: the login stays, as
  // before. Any other failure is logged without ids and the answer is still ok: all of 存股獸's data is already gone,
  // and the person can delete again later to retry the login.
  const login = await fetch(`${url}/rest/v1/rpc/etftogo_delete_login`, {
    method: "POST",
    headers: { apikey: anon, Authorization: authorization, "Content-Type": "application/json" },
    body: "{}",
  });
  let loginResult = "kept";
  if (login.ok) {
    try { loginResult = String(await login.json()); } catch { console.warn("delete-account: login answer unreadable"); }
  } else if (login.status !== 404) {
    console.warn(`delete-account: login deletion failed (${login.status})`);
  }
  return json(200, { ok: true, login: loginResult });
});
