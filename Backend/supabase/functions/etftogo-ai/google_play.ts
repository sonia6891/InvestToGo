// The Google Play entitlement check for etftogo-ai: the Android app's counterpart of entitlement.ts (App Store).
// In its own file so google_play_test.ts can run it against a fake Google without a network or a real purchase.
//
// The Android app sends {"googlePlay": {"purchaseToken": "<token>", "productId": "<id>"}} for its current 會員＋AI
// purchase (Play Billing Library 9, Purchase.getPurchaseToken()). Nothing from the phone is trusted: the function asks
// Google itself, as Google's own guide says (developer.android.com/google/play/billing/security):
//   GET https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{packageName}/purchases/subscriptionsv2/tokens/{token}
//   with an OAuth access token for the scope https://www.googleapis.com/auth/androidpublisher, got with a service
//   account (developers.google.com/identity/protocols/oauth2/service-account#httprest): an RS256 JWT with iss = the
//   account's e-mail, scope, aud = https://oauth2.googleapis.com/token, iat and exp (at most an hour), POSTed to that
//   address as grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer.
// The service account's JSON key lives in the secret ETFTOGO_GOOGLE_PLAY_SERVICE_ACCOUNT; the account needs "View
// financial data" on this app in Play Console. Without the secret every Google purchase is simply not a member (402),
// the same as a missing App Store entitlement.
//
// A purchase counts when Google answers with a subscriptionState of ACTIVE, IN_GRACE_PERIOD or CANCELED (canceled =
// renewal turned off, still paid up until it ends), with a line item whose productId is one of the AI products and
// whose expiryTime is still ahead. PENDING, PAUSED, ON_HOLD, EXPIRED and anything else do not. A test purchase (the
// `testPurchase` field, licence testers) counts only while test purchases are allowed (ETFTOGO_AI_SANDBOX not "off"),
// the same switch as Apple's Sandbox.
//
// The subscription comes back as HMAC-SHA256(rules.subscriptionKey, "google-<environment>:<purchaseToken>"), the same
// kind of name entitlement.ts makes from Apple's originalTransactionId, so SQL counts uses per subscription without
// ever holding the token. Google calls the token globally unique and fit to be a primary key; a change between the
// monthly and yearly plan makes a new token (linkedPurchaseToken points back), so the subscription's own count starts
// again then, while the account's count, which shares the cap, carries on. Nothing here logs or stores the token.

export interface GooglePlayRules {
  packageName: string;
  /** The products that count (會員＋AI by the month or by the year; the same ids as the App Store). */
  productIds: readonly string[];
  allowTest: boolean;
  /** Milliseconds since 1970; the subscription must end after this. */
  now: number;
  /** The 256-bit key the subscription's name is made with: 64 lowercase hex characters (secret ETFTOGO_AI_KEY). */
  subscriptionKey: string;
}

/** The fields of a service account's JSON key this needs. */
export interface ServiceAccount {
  client_email: string;
  private_key: string;
}

export type Fetch = (input: string, init?: RequestInit) => Promise<Response>;

const SCOPE = "https://www.googleapis.com/auth/androidpublisher";
const TOKEN_URL = "https://oauth2.googleapis.com/token";
const ENTITLED = new Set(["ACTIVE", "IN_GRACE_PERIOD", "CANCELED"]);

const hex = (buffer: ArrayBuffer) => [...new Uint8Array(buffer)].map((b) => b.toString(16).padStart(2, "0")).join("");

async function hmacHex(keyHex: string, text: string): Promise<string> {
  const raw = new Uint8Array(keyHex.length / 2);
  for (let i = 0; i < raw.length; i++) raw[i] = parseInt(keyHex.slice(2 * i, 2 * i + 2), 16);
  const key = await crypto.subtle.importKey("raw", raw, { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return hex(await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(text)));
}

const base64url = (bytes: Uint8Array) =>
  btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const encodeJson = (value: unknown) => base64url(new TextEncoder().encode(JSON.stringify(value)));

/** The service account key: this app's own secret ETFTOGO_GOOGLE_PLAY_SERVICE_ACCOUNT, or, while that is not set, the
 * studio's existing MM_GOOGLE_PLAY_SERVICE_ACCOUNT_JSON (the same Play developer account; the owner chose on 2026-12-13
 * to share it, with "View financial data" granted on this app too). Read only, never changed here. */
export function playServiceAccountJson(env: { get(name: string): string | undefined } = Deno.env): string | undefined {
  const own = (env.get("ETFTOGO_GOOGLE_PLAY_SERVICE_ACCOUNT") ?? "").trim();
  if (own) return own;
  const shared = (env.get("MM_GOOGLE_PLAY_SERVICE_ACCOUNT_JSON") ?? "").trim();
  return shared || undefined;
}

/** The service account from the secret's JSON, or null when it is missing or not one. */
export function serviceAccount(json: string | undefined): ServiceAccount | null {
  if (!json) return null;
  try {
    const value = JSON.parse(json) as Record<string, unknown>;
    if (typeof value.client_email !== "string" || typeof value.private_key !== "string") return null;
    if (!value.private_key.includes("PRIVATE KEY")) return null;
    return { client_email: value.client_email, private_key: value.private_key };
  } catch {
    return null;
  }
}

function pkcs8(pem: string): Uint8Array<ArrayBuffer> {
  const body = pem.replace(/-----(BEGIN|END) PRIVATE KEY-----/g, "").replace(/\s+/g, "");
  const raw = atob(body);
  const out = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i++) out[i] = raw.charCodeAt(i);
  return out;
}

/** The RS256 JWT a service account trades for an access token. */
export async function signedAssertion(account: ServiceAccount, nowSeconds: number): Promise<string> {
  const header = encodeJson({ alg: "RS256", typ: "JWT" });
  const claims = encodeJson({ iss: account.client_email, scope: SCOPE, aud: TOKEN_URL, iat: nowSeconds, exp: nowSeconds + 3600 });
  const key = await crypto.subtle.importKey(
    "pkcs8",
    pkcs8(account.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(`${header}.${claims}`));
  return `${header}.${claims}.${base64url(new Uint8Array(signature))}`;
}

let cached: { email: string; token: string; until: number } | null = null;

/** An access token for the Android Publisher API, kept until a minute before it runs out. Null on any failure. */
export async function accessToken(account: ServiceAccount, now: number, fetchFn: Fetch = fetch): Promise<string | null> {
  if (cached && cached.email === account.client_email && cached.until > now) return cached.token;
  try {
    const assertion = await signedAssertion(account, Math.floor(now / 1000));
    const response = await fetchFn(TOKEN_URL, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion }).toString(),
    });
    if (!response.ok) return null;
    const body = (await response.json()) as { access_token?: unknown; expires_in?: unknown };
    if (typeof body.access_token !== "string") return null;
    const seconds = typeof body.expires_in === "number" ? body.expires_in : 3600;
    cached = { email: account.client_email, token: body.access_token, until: now + Math.max(0, seconds - 60) * 1000 };
    return body.access_token;
  } catch {
    return null;
  }
}

/** Forgets the cached access token (tests). */
export function forgetAccessToken() {
  cached = null;
}

/** Google's states come as SUBSCRIPTION_STATE_ACTIVE; the short form is accepted too. */
const state = (value: unknown) => (typeof value === "string" ? value.replace(/^SUBSCRIPTION_STATE_/, "") : "");

/** What etftogo-member's renewal answer needs from Google: the line item of one of the app's products. */
export interface SubscriptionStatus {
  productId: string;
  /** ACTIVE, IN_GRACE_PERIOD, CANCELED, ON_HOLD, PAUSED, EXPIRED, PENDING… (without the SUBSCRIPTION_STATE_ prefix). */
  state: string;
  /** ISO 8601; for an auto-renewing plan this is when it renews (Google has no separate "next renewal" field). */
  expiryTime: string;
  /** autoRenewingPlan.autoRenewEnabled; false once the person cancels, and for a prepaid plan. */
  autoRenewEnabled: boolean;
  test: boolean;
}

/** Why `subscriptionStatus` has no answer: not set up, Google does not know the token, or Google could not be asked. */
export type StatusFailure = "not_configured" | "bad_request" | "not_found" | "upstream";

/**
 * Google's own word on a purchase token (subscriptionsv2.get): the line item whose productId is one of
 * `productIds`. Unlike verifyGooglePlay it answers for any state, so the app can tell a renewing yearly plan from a
 * canceled one. Never throws; never logs or keeps the token.
 */
export async function subscriptionStatus(
  purchaseToken: unknown,
  packageName: string,
  productIds: readonly string[],
  account: ServiceAccount | null,
  now: number,
  fetchFn: Fetch = fetch,
): Promise<SubscriptionStatus | StatusFailure> {
  if (!account) return "not_configured";
  const token = purchaseToken;
  if (typeof token !== "string" || token.length < 10 || token.length > 4000 || !/^[A-Za-z0-9._\-]+$/.test(token)) {
    return "bad_request";
  }
  try {
    const bearer = await accessToken(account, now, fetchFn);
    if (!bearer) return "upstream";
    const url = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/` +
      `${encodeURIComponent(packageName)}/purchases/subscriptionsv2/tokens/${encodeURIComponent(token)}`;
    const response = await fetchFn(url, { headers: { Authorization: `Bearer ${bearer}` } });
    if (response.status === 404 || response.status === 410 || response.status === 400) return "not_found";
    if (!response.ok) return "upstream";
    const body = (await response.json()) as Record<string, unknown>;
    const items = Array.isArray(body.lineItems) ? body.lineItems : [];
    for (const item of items) {
      if (typeof item !== "object" || item === null) continue;
      const { productId, expiryTime, autoRenewingPlan } = item as Record<string, unknown>;
      if (typeof productId !== "string" || !productIds.includes(productId)) continue;
      if (typeof expiryTime !== "string" || !Number.isFinite(Date.parse(expiryTime))) continue;
      const plan = typeof autoRenewingPlan === "object" && autoRenewingPlan !== null
        ? autoRenewingPlan as Record<string, unknown>
        : null;
      return {
        productId,
        state: state(body.subscriptionState),
        expiryTime: new Date(Date.parse(expiryTime)).toISOString(),
        autoRenewEnabled: plan?.autoRenewEnabled === true,
        test: body.testPurchase !== undefined && body.testPurchase !== null,
      };
    }
    return "not_found";
  } catch {
    return "upstream";
  }
}

/**
 * The HMAC-SHA256 under `rules.subscriptionKey` of "google-<environment>:<purchaseToken>" when `purchase` is a live
 * Google Play subscription to one of `rules.productIds`, otherwise null. Never throws.
 */
export async function verifyGooglePlay(
  purchase: unknown,
  rules: GooglePlayRules,
  account: ServiceAccount | null,
  fetchFn: Fetch = fetch,
): Promise<string | null> {
  if (!account || typeof purchase !== "object" || purchase === null) return null;
  const token = (purchase as Record<string, unknown>).purchaseToken;
  if (typeof token !== "string" || token.length < 10 || token.length > 4000 || !/^[A-Za-z0-9._\-]+$/.test(token)) return null;
  if (!/^[0-9a-f]{64}$/.test(rules.subscriptionKey)) return null;
  try {
    const bearer = await accessToken(account, rules.now, fetchFn);
    if (!bearer) return null;
    const url = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/` +
      `${encodeURIComponent(rules.packageName)}/purchases/subscriptionsv2/tokens/${encodeURIComponent(token)}`;
    const response = await fetchFn(url, { headers: { Authorization: `Bearer ${bearer}` } });
    if (!response.ok) return null;
    const body = (await response.json()) as Record<string, unknown>;
    if (!ENTITLED.has(state(body.subscriptionState))) return null;
    const test = body.testPurchase !== undefined && body.testPurchase !== null;
    if (test && !rules.allowTest) return null;
    const items = Array.isArray(body.lineItems) ? body.lineItems : [];
    const live = items.some((item) => {
      if (typeof item !== "object" || item === null) return false;
      const { productId, expiryTime } = item as Record<string, unknown>;
      if (typeof productId !== "string" || !rules.productIds.includes(productId)) return false;
      const ends = typeof expiryTime === "string" ? Date.parse(expiryTime) : NaN;
      return Number.isFinite(ends) && ends > rules.now;
    });
    if (!live) return null;
    return await hmacHex(rules.subscriptionKey, `google-${test ? "Test" : "Production"}:${token}`);
  } catch {
    return null;
  }
}
