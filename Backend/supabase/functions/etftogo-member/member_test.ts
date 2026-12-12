// Runs member.ts against a fake Supabase and a fake Google:  deno test member_test.ts
// A real run needs the migration applied and the function deployed (then a signed-in account and, for renewal, a Play
// licence tester's purchase).

import { type Env, handle } from "./member.ts";
import { forgetAccessToken } from "../etftogo-ai/google_play.ts";
import type { Fetch } from "../etftogo-ai/google_play.ts";

function assertEquals(actual: unknown, expected: unknown, label: string) {
  const a = JSON.stringify(actual), e = JSON.stringify(expected);
  if (a !== e) throw new Error(`${label}: expected ${e}, got ${a}`);
}

const pair = await crypto.subtle.generateKey(
  { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
  true,
  ["sign", "verify"],
) as CryptoKeyPair;
const der = new Uint8Array(await crypto.subtle.exportKey("pkcs8", pair.privateKey));
const pem = `-----BEGIN PRIVATE KEY-----\n${btoa(String.fromCharCode(...der))}\n-----END PRIVATE KEY-----\n`;
const ACCOUNT = JSON.stringify({ client_email: "play@test.iam.gserviceaccount.com", private_key: pem });

const env = (over: Partial<Env> = {}): Env => ({
  supabaseUrl: "https://example.supabase.co",
  publicKey: "anon",
  packageName: "com.sonia.etftogo",
  serviceAccountJson: ACCOUNT,
  ...over,
});
const NOW = Date.UTC(2026, 11, 12);
const TOKEN = "abcdefghijklmnop.AO-J1Oxyz_123";
const DEVICE = "a".repeat(64);
const YEARLY = "tw.sonia.etftogo.member.pocket.yearly";

const post = (body: unknown, auth = "Bearer user-token") =>
  new Request("https://x/functions/v1/etftogo-member", {
    method: "POST",
    headers: auth ? { Authorization: auth, "Content-Type": "application/json" } : { "Content-Type": "application/json" },
    body: typeof body === "string" ? body : JSON.stringify(body),
  });

async function answer(response: Response) {
  return { status: response.status, body: await response.json() };
}

// --- open --------------------------------------------------------------------------------------------------------------

function supabase(rpc: (body: Record<string, unknown>, auth: string) => Response, seen: string[] = []): Fetch {
  return async (url, init) => {
    seen.push(url);
    assertEquals(url, "https://example.supabase.co/rest/v1/rpc/etftogo_member_open", "rpc url");
    const headers = init?.headers as Record<string, string>;
    assertEquals(headers.apikey, "anon", "apikey");
    return rpc(JSON.parse(String(init?.body)), headers.Authorization);
  };
}

Deno.test("open: passes the account's own token and the device, answers the server's dates", async () => {
  const fake = supabase((body, auth) => {
    assertEquals(auth, "Bearer user-token", "the account's own token");
    assertEquals(body, { p_platform: "android", p_device: DEVICE }, "rpc body");
    return new Response(JSON.stringify({ started_at: "2026-12-10T01:02:03.456+00:00", server_now: "2026-12-12T00:00:00+00:00" }));
  });
  const got = await answer(await handle(post({ kind: "open", platform: "android", device: DEVICE }), env(), fake));
  assertEquals(got, {
    status: 200,
    body: { kind: "open", startedAt: "2026-12-10T01:02:03.456Z", serverNow: "2026-12-12T00:00:00.000Z" },
  }, "open answer");
});

Deno.test("open: the device may be left out (iPhone 1.0.1)", async () => {
  const fake = supabase((body) => {
    assertEquals(body, { p_platform: "ios", p_device: null }, "no device");
    return new Response(JSON.stringify({ started_at: "2026-12-12T00:00:00Z", server_now: "2026-12-12T00:00:00Z" }));
  });
  assertEquals((await handle(post({ kind: "open", platform: "ios" }), env(), fake)).status, 200, "status");
});

Deno.test("open: refuses a bad platform or device without asking the database", async () => {
  const seen: string[] = [];
  const fake = supabase(() => new Response("{}"), seen);
  for (const body of [
    { kind: "open", platform: "web" },
    { kind: "open", platform: "android", device: "A".repeat(64) },
    { kind: "open", platform: "android", device: "abc" },
    { kind: "open", platform: "android", device: 12 },
  ]) {
    assertEquals((await answer(await handle(post(body), env(), fake))).body.error, "bad_request", JSON.stringify(body));
  }
  assertEquals(seen.length, 0, "database not asked");
});

Deno.test("open: database answers map to errors", async () => {
  const cases: [number, string][] = [[401, "not_signed_in"], [403, "not_signed_in"], [404, "not_configured"], [400, "bad_request"], [500, "upstream"]];
  for (const [status, error] of cases) {
    const fake = supabase(() => new Response("{}", { status }));
    const got = await answer(await handle(post({ kind: "open", platform: "android" }), env(), fake));
    assertEquals(got.body.error, error, `database ${status}`);
    assertEquals(typeof got.body.message, "string", "message");
  }
});

// --- shared ------------------------------------------------------------------------------------------------------------

Deno.test("needs POST, a token and a known kind", async () => {
  const none: Fetch = () => { throw new Error("no call expected"); };
  assertEquals((await handle(new Request("https://x", { method: "GET" }), env(), none)).status, 405, "GET");
  assertEquals((await answer(await handle(post({ kind: "open", platform: "ios" }, ""), env(), none))).body.error, "not_signed_in", "no token");
  assertEquals((await handle(post({ kind: "usage" }), env(), none)).status, 400, "unknown kind");
  assertEquals((await handle(post("not json"), env(), none)).status, 400, "not json");
  assertEquals((await handle(post("x".repeat(9000)), env(), none)).status, 400, "too large");
});

// --- renewal -----------------------------------------------------------------------------------------------------------

function world(purchase: Response | (() => Response), signedIn = true, seen: string[] = []): Fetch {
  return async (url, init) => {
    seen.push(url);
    if (url === "https://example.supabase.co/auth/v1/user") {
      assertEquals((init?.headers as Record<string, string>).Authorization, "Bearer user-token", "user token");
      return signedIn ? new Response(JSON.stringify({ id: "11111111-2222-3333-4444-555555555555" })) : new Response("{}", { status: 401 });
    }
    if (url === "https://oauth2.googleapis.com/token") {
      return new Response(JSON.stringify({ access_token: "ya29.test", expires_in: 3599 }));
    }
    assertEquals(
      url,
      `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/com.sonia.etftogo/purchases/subscriptionsv2/tokens/${TOKEN}`,
      "purchase URL",
    );
    return typeof purchase === "function" ? purchase() : purchase.clone();
  };
}

const google = (over: Record<string, unknown> = {}, item: Record<string, unknown> = {}) =>
  new Response(JSON.stringify({
    subscriptionState: "SUBSCRIPTION_STATE_ACTIVE",
    lineItems: [{ productId: YEARLY, expiryTime: "2027-12-12T03:04:05.678Z", autoRenewingPlan: { autoRenewEnabled: true }, ...item }],
    ...over,
  }));

Deno.test("renewal: a renewing yearly plan", async () => {
  forgetAccessToken();
  const got = await answer(await handle(post({ kind: "renewal", productId: YEARLY, purchaseToken: TOKEN }), env(), world(google()), NOW));
  assertEquals(got, {
    status: 200,
    body: { kind: "renewal", productId: YEARLY, state: "ACTIVE", expiryTime: "2027-12-12T03:04:05.678Z", autoRenewEnabled: true, test: false },
  }, "renewal answer");
});

Deno.test("renewal: canceled, test purchase", async () => {
  forgetAccessToken();
  const got = await answer(await handle(
    post({ kind: "renewal", productId: YEARLY, purchaseToken: TOKEN }),
    env(),
    world(google({ subscriptionState: "SUBSCRIPTION_STATE_CANCELED", testPurchase: {} }, { autoRenewingPlan: { autoRenewEnabled: false } })),
    NOW,
  ));
  assertEquals([got.body.state, got.body.autoRenewEnabled, got.body.test], ["CANCELED", false, true], "canceled test");
});

Deno.test("renewal: a prepaid plan has no auto-renew", async () => {
  forgetAccessToken();
  const got = await answer(await handle(
    post({ kind: "renewal", productId: YEARLY, purchaseToken: TOKEN }),
    env(),
    world(google({}, { autoRenewingPlan: undefined, prepaidPlan: {} })),
    NOW,
  ));
  assertEquals(got.body.autoRenewEnabled, false, "prepaid");
});

Deno.test("renewal: needs a signed-in account before asking Google", async () => {
  forgetAccessToken();
  const seen: string[] = [];
  const got = await answer(await handle(post({ kind: "renewal", productId: YEARLY, purchaseToken: TOKEN }), env(), world(google(), false, seen), NOW));
  assertEquals(got.body.error, "not_signed_in", "error");
  assertEquals(seen, ["https://example.supabase.co/auth/v1/user"], "only the user check");
});

Deno.test("renewal: other app's product, bad token, no secret, Google failures", async () => {
  forgetAccessToken();
  const ask = async (body: Record<string, unknown>, fake: Fetch, e = env()) => (await answer(await handle(post(body), e, fake, NOW))).body.error;
  assertEquals(await ask({ kind: "renewal", productId: "com.other.app", purchaseToken: TOKEN }, world(google())), "bad_request", "other product");
  assertEquals(await ask({ kind: "renewal", productId: YEARLY, purchaseToken: "x" }, world(google())), "bad_request", "short token");
  assertEquals(await ask({ kind: "renewal", productId: YEARLY, purchaseToken: TOKEN }, world(google()), env({ serviceAccountJson: undefined })), "not_configured", "no secret");
  assertEquals(await ask({ kind: "renewal", productId: YEARLY, purchaseToken: TOKEN }, world(new Response("{}", { status: 410 }))), "not_found", "gone");
  assertEquals(await ask({ kind: "renewal", productId: YEARLY, purchaseToken: TOKEN }, world(new Response("{}", { status: 500 }))), "upstream", "Google 500");
  assertEquals(
    await ask({ kind: "renewal", productId: YEARLY, purchaseToken: TOKEN }, world(google({}, { productId: "tw.sonia.etftogo.member.ai.yearly" }))),
    "not_found",
    "token is for another of our products",
  );
});

// --- open: since (20261212b) -------------------------------------------------------------------------------------------

Deno.test("open: a valid since is passed on as p_since", async () => {
  const fake = supabase((body) => {
    assertEquals(body, { p_platform: "ios", p_device: null, p_since: "2026-11-22T06:30:00.000Z" }, "rpc body");
    return new Response(JSON.stringify({ started_at: "2026-11-22T06:30:00Z", server_now: "2026-12-12T00:00:00Z" }));
  });
  const got = await answer(await handle(post({ kind: "open", platform: "ios", since: "2026-11-22T14:30:00.000+08:00" }), env(), fake));
  assertEquals([got.status, got.body.startedAt], [200, "2026-11-22T06:30:00.000Z"], "answer");
});

Deno.test("open: a since that is not an ISO 8601 date-time with a zone is ignored, never an error", async () => {
  for (const since of ["2026-11-22", "yesterday", 12345, "2026-11-22T06:30:00", "2026-13-45T99:00:00Z", "x".repeat(50)]) {
    const fake = supabase((body) => {
      assertEquals(body, { p_platform: "ios", p_device: null }, `no p_since for ${since}`);
      return new Response(JSON.stringify({ started_at: "2026-12-12T00:00:00Z", server_now: "2026-12-12T00:00:00Z" }));
    });
    assertEquals((await handle(post({ kind: "open", platform: "ios", since }), env(), fake)).status, 200, String(since));
  }
});

Deno.test("open: a database without p_since yet answers as before (the call is made again without it)", async () => {
  const bodies: Record<string, unknown>[] = [];
  const fake = supabase((body) => {
    bodies.push(body);
    if ("p_since" in body) return new Response(JSON.stringify({ code: "PGRST202" }), { status: 404 });
    return new Response(JSON.stringify({ started_at: "2026-12-12T00:00:00Z", server_now: "2026-12-12T00:00:00Z" }));
  });
  const got = await handle(post({ kind: "open", platform: "ios", since: "2026-11-22T06:30:00.000Z" }), env(), fake);
  assertEquals(got.status, 200, "status");
  assertEquals(bodies.map((b) => "p_since" in b), [true, false], "with, then without");
});

Deno.test("open: the function already deployed (v1, 5706a8b) ignores since without an error", async () => {
  // v1 builds the database call from platform and device only, so an iPhone sending since before this version is
  // deployed gets the same answer as without it.
  const git = new Deno.Command("git", { args: ["show", "5706a8b:Backend/supabase/functions/etftogo-member/member.ts"], stdout: "piped" });
  const out = await git.output();
  if (!out.success) throw new Error("git show failed");
  const file = new URL("./.member_v1_test_copy.ts", import.meta.url);
  await Deno.writeTextFile(file, new TextDecoder().decode(out.stdout));
  try {
    const v1 = await import(file.href);
    const fake = supabase((body) => {
      assertEquals(body, { p_platform: "ios", p_device: null }, "v1 never sends since");
      return new Response(JSON.stringify({ started_at: "2026-12-12T00:00:00Z", server_now: "2026-12-12T00:00:00Z" }));
    });
    const got = await v1.handle(post({ kind: "open", platform: "ios", since: "2026-11-22T06:30:00.000Z" }), env(), fake);
    assertEquals(got.status, 200, "v1 status");
  } finally {
    await Deno.remove(file);
  }
});
