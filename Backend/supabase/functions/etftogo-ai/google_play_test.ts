// Runs google_play.ts against a fake Google (its own service account key, a fetch that answers here), so the checks
// can be tried without a network or a purchase:  deno test google_play_test.ts
// A real purchase can only be tried after deploying, with a Play licence tester.

import { type Fetch, forgetAccessToken, type GooglePlayRules, playServiceAccountJson, serviceAccount, verifyGooglePlay } from "./google_play.ts";

function assertEquals(actual: unknown, expected: unknown, label: string) {
  if (actual !== expected) throw new Error(`${label}: expected ${expected}, got ${actual}`);
}

const pair = await crypto.subtle.generateKey(
  { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
  true,
  ["sign", "verify"],
) as CryptoKeyPair;
const der = new Uint8Array(await crypto.subtle.exportKey("pkcs8", pair.privateKey));
const pem = `-----BEGIN PRIVATE KEY-----\n${btoa(String.fromCharCode(...der))}\n-----END PRIVATE KEY-----\n`;
const account = serviceAccount(JSON.stringify({ type: "service_account", client_email: "play@test.iam.gserviceaccount.com", private_key: pem }))!;

const NOW = Date.UTC(2026, 11, 11);
const TOKEN = "abcdefghijklmnop.AO-J1Oxyz_123";
const rules = (over: Partial<GooglePlayRules> = {}): GooglePlayRules => ({
  packageName: "com.sonia.etftogo",
  productIds: ["tw.sonia.etftogo.member.ai.monthly", "tw.sonia.etftogo.member.ai.yearly"],
  allowTest: true,
  now: NOW,
  subscriptionKey: "b".repeat(64),
  ...over,
});
const later = new Date(NOW + 86_400_000).toISOString();
const earlier = new Date(NOW - 86_400_000).toISOString();

/** A fake Google: checks the token request's JWT and the purchase request's bearer, then answers `purchase`. */
function google(purchase: Record<string, unknown>, seen: string[] = []): Fetch {
  return async (url, init) => {
    seen.push(url);
    if (url === "https://oauth2.googleapis.com/token") {
      const form = new URLSearchParams(String(init?.body));
      assertEquals(form.get("grant_type"), "urn:ietf:params:oauth:grant-type:jwt-bearer", "grant type");
      const [h, c, s] = form.get("assertion")!.split(".");
      const decode = (part: string) => JSON.parse(atob(part.replace(/-/g, "+").replace(/_/g, "/")));
      assertEquals(decode(h).alg, "RS256", "alg");
      const claims = decode(c);
      assertEquals(claims.iss, "play@test.iam.gserviceaccount.com", "iss");
      assertEquals(claims.scope, "https://www.googleapis.com/auth/androidpublisher", "scope");
      assertEquals(claims.aud, "https://oauth2.googleapis.com/token", "aud");
      assertEquals(claims.exp - claims.iat, 3600, "an hour");
      const raw = atob(s.replace(/-/g, "+").replace(/_/g, "/"));
      const signature = Uint8Array.from(raw, (ch) => ch.charCodeAt(0));
      const ok = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", pair.publicKey, signature, new TextEncoder().encode(`${h}.${c}`));
      assertEquals(ok, true, "JWT signed with the account's key");
      return new Response(JSON.stringify({ access_token: "ya29.test", expires_in: 3599 }));
    }
    assertEquals(
      url,
      `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/com.sonia.etftogo/purchases/subscriptionsv2/tokens/${TOKEN}`,
      "purchase URL",
    );
    assertEquals((init?.headers as Record<string, string>).Authorization, "Bearer ya29.test", "bearer");
    return new Response(JSON.stringify(purchase));
  };
}

const active = (over: Record<string, unknown> = {}) => ({
  subscriptionState: "SUBSCRIPTION_STATE_ACTIVE",
  lineItems: [{ productId: "tw.sonia.etftogo.member.ai.monthly", expiryTime: later }],
  ...over,
});

Deno.test("a live 會員＋AI subscription gets a 64-hex name; the same token always the same name", async () => {
  forgetAccessToken();
  const a = await verifyGooglePlay({ purchaseToken: TOKEN }, rules(), account, google(active()));
  assertEquals(typeof a === "string" && /^[0-9a-f]{64}$/.test(a), true, "64 hex");
  const b = await verifyGooglePlay({ purchaseToken: TOKEN }, rules(), account, google(active()));
  assertEquals(a, b, "stable");
});

Deno.test("grace period and canceled-but-paid-up still count", async () => {
  for (const s of ["SUBSCRIPTION_STATE_IN_GRACE_PERIOD", "SUBSCRIPTION_STATE_CANCELED", "ACTIVE"]) {
    const name = await verifyGooglePlay({ purchaseToken: TOKEN }, rules(), account, google(active({ subscriptionState: s })));
    assertEquals(name !== null, true, s);
  }
});

Deno.test("pending, paused, on hold, expired and unknown states do not", async () => {
  for (const s of ["SUBSCRIPTION_STATE_PENDING", "SUBSCRIPTION_STATE_PAUSED", "SUBSCRIPTION_STATE_ON_HOLD", "SUBSCRIPTION_STATE_EXPIRED",
    "SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED", "SUBSCRIPTION_STATE_UNSPECIFIED", undefined]) {
    const name = await verifyGooglePlay({ purchaseToken: TOKEN }, rules(), account, google(active({ subscriptionState: s })));
    assertEquals(name, null, String(s));
  }
});

Deno.test("怪獸會員 alone, a past expiry, or no line items is not 會員＋AI", async () => {
  const cases: [string, Record<string, unknown>][] = [
    ["member only", active({ lineItems: [{ productId: "tw.sonia.etftogo.member.pocket.monthly", expiryTime: later }] })],
    ["expired line", active({ lineItems: [{ productId: "tw.sonia.etftogo.member.ai.yearly", expiryTime: earlier }] })],
    ["no lines", active({ lineItems: [] })],
    ["bad time", active({ lineItems: [{ productId: "tw.sonia.etftogo.member.ai.yearly", expiryTime: "soon" }] })],
  ];
  for (const [label, body] of cases) {
    assertEquals(await verifyGooglePlay({ purchaseToken: TOKEN }, rules(), account, google(body)), null, label);
  }
});

Deno.test("test purchases count only while allowed, and are named apart from real ones", async () => {
  const test = active({ testPurchase: {} });
  const allowed = await verifyGooglePlay({ purchaseToken: TOKEN }, rules(), account, google(test));
  const real = await verifyGooglePlay({ purchaseToken: TOKEN }, rules(), account, google(active()));
  assertEquals(allowed !== null && allowed !== real, true, "test name differs");
  assertEquals(await verifyGooglePlay({ purchaseToken: TOKEN }, rules({ allowTest: false }), account, google(test)), null, "off");
});

Deno.test("no service account, a bad token, a bad key or Google refusing gives null without throwing", async () => {
  assertEquals(await verifyGooglePlay({ purchaseToken: TOKEN }, rules(), null, google(active())), null, "no account");
  for (const token of [undefined, 42, "short", "has space in it!!", "x".repeat(5000)]) {
    assertEquals(await verifyGooglePlay({ purchaseToken: token }, rules(), account, google(active())), null, String(token));
  }
  assertEquals(await verifyGooglePlay("text", rules(), account, google(active())), null, "not an object");
  assertEquals(await verifyGooglePlay({ purchaseToken: TOKEN }, rules({ subscriptionKey: "zz" }), account, google(active())), null, "key");
  const refusing: Fetch = (url) =>
    Promise.resolve(url.includes("oauth2") ? new Response(JSON.stringify({ access_token: "t" })) : new Response("{}", { status: 410 }));
  forgetAccessToken();
  assertEquals(await verifyGooglePlay({ purchaseToken: TOKEN }, rules(), account, refusing), null, "410");
  forgetAccessToken();
});

Deno.test("the access token is reused, not fetched for every request", async () => {
  forgetAccessToken();
  const seen: string[] = [];
  await verifyGooglePlay({ purchaseToken: TOKEN }, rules(), account, google(active(), seen));
  await verifyGooglePlay({ purchaseToken: TOKEN }, rules(), account, google(active(), seen));
  assertEquals(seen.filter((u) => u.includes("oauth2")).length, 1, "one token request");
  forgetAccessToken();
});

Deno.test("serviceAccount reads only a real key file", () => {
  assertEquals(serviceAccount(undefined), null, "missing");
  assertEquals(serviceAccount("not json"), null, "bad json");
  assertEquals(serviceAccount(JSON.stringify({ client_email: "a" })), null, "no key");
  assertEquals(serviceAccount(JSON.stringify({ client_email: "a", private_key: "x" })), null, "not a PEM");
});

Deno.test("playServiceAccountJson: own secret first, then the shared one", () => {
  const env = (m: Record<string, string>) => ({ get: (k: string) => m[k] });
  assertEquals(playServiceAccountJson(env({ ETFTOGO_GOOGLE_PLAY_SERVICE_ACCOUNT: "own", MM_GOOGLE_PLAY_SERVICE_ACCOUNT_JSON: "mm" })), "own", "own first");
  assertEquals(playServiceAccountJson(env({ MM_GOOGLE_PLAY_SERVICE_ACCOUNT_JSON: "mm" })), "mm", "shared");
  assertEquals(playServiceAccountJson(env({ ETFTOGO_GOOGLE_PLAY_SERVICE_ACCOUNT: "  ", MM_GOOGLE_PLAY_SERVICE_ACCOUNT_JSON: "mm" })), "mm", "blank own");
  assertEquals(playServiceAccountJson(env({})), undefined, "none");
});
