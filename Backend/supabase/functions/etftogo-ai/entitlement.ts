// The App Store entitlement check for etftogo-ai, in its own file so entitlement_test.ts can run it against a chain it
// makes itself (with its own root's fingerprint) without a network or a real purchase.
//
// It follows Apple's App Store Server Library (SignedDataVerifier) for a StoreKit 2 transaction JWS:
//   * header alg ES256 with x5c = [leaf, intermediate, root] (standard base64 DER);
//   * the root's SHA-256 fingerprint equals the pinned Apple Root CA - G3;
//   * leaf ← intermediate ← root signatures and validity periods, checked at the JWS's signedDate (a transaction the
//     phone cached may be older than the leaf's renewal, which Apple's library allows the same way);
//   * Apple's marker extensions: 1.2.840.113635.100.6.11.1 on the leaf, 1.2.840.113635.100.6.2.1 on the intermediate,
//     and the intermediate is a CA (basic constraints);
//   * the JWS signature over "header.payload" with the leaf's P-256 key (WebCrypto, raw r‖s);
//   * only then the payload: bundleId, productId, environment, expiresDate in the future, no revocationDate.
// X.509 parsing uses @peculiar/x509 1.12.3 (npm). Nothing here logs or stores the JWS.
//
// The subscription comes back as HMAC-SHA256(rules.subscriptionKey, "<environment>:<originalTransactionId>"), keyed
// with the secret the SQL holds too (etftogo.ai_key in 20261210_etftogo_ai_usage.sql), so the name SQL stores for a
// subscription cannot be worked out from a transaction id by anyone without the key.

import * as x509 from "npm:@peculiar/x509@1.12.3";

x509.cryptoProvider.set(crypto);

/** SHA-256 of Apple Root CA - G3, as Apple lists it (support.apple.com/105116; the certificate is on
 *  https://www.apple.com/certificateauthority/ as AppleRootCA-G3.cer). Lowercase hex, no separators. */
export const APPLE_ROOT_G3_SHA256 = "63343abfb89a6a03ebb57e9b3f5fa7be7c4f5c756f3017b3a8c488c3653e9179";
export const LEAF_MARKER = "1.2.840.113635.100.6.11.1";
export const INTERMEDIATE_MARKER = "1.2.840.113635.100.6.2.1";
const BASIC_CONSTRAINTS = "2.5.29.19";

export interface EntitlementRules {
  bundleId: string;
  /** The products that count (使用者 2026-12-07: 會員＋AI by the month or by the year). */
  productIds: readonly string[];
  allowSandbox: boolean;
  /** Lowercase hex SHA-256 of the only root accepted. */
  rootSha256: string;
  /** Milliseconds since 1970; the subscription must expire after this. */
  now: number;
  /** The 256-bit key the subscription's name is made with: 64 lowercase hex characters (secret ETFTOGO_AI_KEY). */
  subscriptionKey: string;
}

export function fromBase64(text: string): Uint8Array<ArrayBuffer> {
  const normal = text.replace(/-/g, "+").replace(/_/g, "/");
  const raw = atob(normal + "=".repeat((4 - (normal.length % 4)) % 4));
  const out = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i++) out[i] = raw.charCodeAt(i);
  return out;
}

export const hex = (buffer: ArrayBuffer) =>
  [...new Uint8Array(buffer)].map((b) => b.toString(16).padStart(2, "0")).join("");

export async function sha256(text: string): Promise<string> {
  return hex(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text)));
}

/** A key the way ETFTOGO_AI_KEY and etftogo.ai_key hold it: 32 bytes as 64 lowercase hex characters. */
export const isKey = (value: unknown): value is string => typeof value === "string" && /^[0-9a-f]{64}$/.test(value);

/** Lowercase hex HMAC-SHA256 of `text` (UTF-8) under the key `keyHex` (hex); the same as pgcrypto's
 *  encode(hmac(convert_to(text, 'UTF8'), decode(keyHex, 'hex'), 'sha256'), 'hex'). */
export async function hmacHex(keyHex: string, text: string): Promise<string> {
  if (!/^(?:[0-9a-f]{2})+$/.test(keyHex)) throw new Error("bad key");
  const raw = new Uint8Array(keyHex.length / 2);
  for (let i = 0; i < raw.length; i++) raw[i] = parseInt(keyHex.slice(2 * i, 2 * i + 2), 16);
  const key = await crypto.subtle.importKey("raw", raw, { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return hex(await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(text)));
}

/**
 * The HMAC-SHA256 under `rules.subscriptionKey` of "<environment>:<originalTransactionId>" when `jws` is a live
 * subscription to one of `rules.productIds`, otherwise null. Never throws.
 */
export async function verifyEntitlement(jws: unknown, rules: EntitlementRules): Promise<string | null> {
  if (typeof jws !== "string" || jws.length < 10 || jws.length > 20_000) return null;
  const parts = jws.split(".");
  if (parts.length !== 3) return null;
  try {
    const header = JSON.parse(new TextDecoder().decode(fromBase64(parts[0]))) as { alg?: unknown; x5c?: unknown };
    const payload = JSON.parse(new TextDecoder().decode(fromBase64(parts[1]))) as Record<string, unknown>;
    if (header.alg !== "ES256" || !Array.isArray(header.x5c) || header.x5c.length !== 3) return null;
    if (!header.x5c.every((c) => typeof c === "string" && c.length < 8000)) return null;
    const [leaf, intermediate, root] = (header.x5c as string[]).map((c) => new x509.X509Certificate(fromBase64(c)));

    const signedDate = payload.signedDate;
    if (typeof signedDate !== "number" || !Number.isFinite(signedDate)) return null;
    const at = new Date(signedDate);
    if (hex(await root.getThumbprint("SHA-256")) !== rules.rootSha256) return null;
    if (leaf.issuer !== intermediate.subject || intermediate.issuer !== root.subject) return null;
    if (!leaf.getExtension(LEAF_MARKER) || !intermediate.getExtension(INTERMEDIATE_MARKER)) return null;
    const constraints = intermediate.getExtension<x509.BasicConstraintsExtension>(BASIC_CONSTRAINTS);
    if (!constraints || !constraints.ca) return null;
    if (!(await root.verify({ date: at }))) return null;
    if (!(await intermediate.verify({ date: at, publicKey: root.publicKey }))) return null;
    if (!(await leaf.verify({ date: at, publicKey: intermediate.publicKey }))) return null;

    // ES256 over "header.payload"; JWS carries the signature as raw r‖s (64 bytes), which is what WebCrypto takes.
    const signature = fromBase64(parts[2]);
    if (signature.length !== 64) return null;
    const key = await leaf.publicKey.export({ name: "ECDSA", namedCurve: "P-256" }, ["verify"]);
    const signed = new TextEncoder().encode(`${parts[0]}.${parts[1]}`);
    if (!(await crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, key, signature, signed))) return null;

    // Only now can the payload be trusted.
    if (payload.bundleId !== rules.bundleId) return null;
    if (typeof payload.productId !== "string" || !rules.productIds.includes(payload.productId)) return null;
    const environment = payload.environment;
    if (environment !== "Production" && !(rules.allowSandbox && environment === "Sandbox")) return null;
    if (typeof payload.expiresDate !== "number" || payload.expiresDate <= rules.now) return null;
    if (payload.revocationDate !== undefined && payload.revocationDate !== null) return null;
    const original = payload.originalTransactionId;
    if (typeof original !== "string" || original.length === 0 || original.length > 64) return null;
    if (!isKey(rules.subscriptionKey)) return null;
    return await hmacHex(rules.subscriptionKey, `${environment}:${original}`);
  } catch {
    return null;
  }
}
