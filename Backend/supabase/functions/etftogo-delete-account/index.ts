// ETF 袋著走 刪除帳號與雲端資料 (docs/superpowers/specs/2026-12-04-account-login-and-cloud-sync-design.md §3, §6).
//
// Called by the app with the signed-in account's access token (the gateway verifies it: deploy with verify_jwt on).
//   1. An Apple account sends a fresh authorization code from Sign in with Apple: it is exchanged for a token and that
//      token is revoked at Apple, as App Store guideline 5.1.1(v) asks.
//   2. `etftogo_delete_account()` deletes the account's cloud copy, called as the account itself (RLS-safe: it answers
//      for auth.uid() only).
// The auth.users row is NOT deleted: this project's accounts are shared with other apps (see the migration).
//
// Secrets (supabase secrets set …):
//   APPLE_TEAM_ID       the developer team id
//   APPLE_KEY_ID        a Sign in with Apple key's id (Certificates, Identifiers & Profiles › Keys)
//   APPLE_PRIVATE_KEY   that key's .p8 contents (PKCS#8 PEM)
//   APPLE_CLIENT_ID     the app's bundle id (the audience of its id tokens)
// SUPABASE_URL and SUPABASE_ANON_KEY are provided by the platform.

import { importPKCS8, SignJWT } from "npm:jose@5.9.6";

const json = (status: number, body: Record<string, unknown>) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });

async function appleClientSecret(): Promise<string> {
  const team = Deno.env.get("APPLE_TEAM_ID");
  const keyId = Deno.env.get("APPLE_KEY_ID");
  const pem = Deno.env.get("APPLE_PRIVATE_KEY");
  const client = Deno.env.get("APPLE_CLIENT_ID");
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
  const client = Deno.env.get("APPLE_CLIENT_ID")!;
  const secret = await appleClientSecret();
  const exchanged = await fetch("https://appleid.apple.com/auth/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ client_id: client, client_secret: secret, code, grant_type: "authorization_code" }),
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
      client_secret: secret,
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
  const apple = app_metadata?.provider === "apple" || (app_metadata?.providers ?? []).includes("apple");

  let body: { apple_code?: string } = {};
  try { body = await request.json(); } catch { /* an empty body is fine for Google accounts */ }

  if (apple) {
    if (!body.apple_code) return json(400, { error: "需要重新用 Apple 確認一次" });
    try { await revokeApple(body.apple_code); } catch (error) { return json(502, { error: String((error as Error).message) }); }
  }

  const deleted = await fetch(`${url}/rest/v1/rpc/etftogo_delete_account`, {
    method: "POST",
    headers: { apikey: anon, Authorization: authorization, "Content-Type": "application/json" },
    body: "{}",
  });
  if (!deleted.ok) return json(502, { error: `雲端資料刪除失敗（${deleted.status}）` });
  return json(200, { ok: true });
});
