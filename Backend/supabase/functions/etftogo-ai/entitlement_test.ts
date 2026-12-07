// Runs entitlement.ts against a chain made here (its own root, pinned by its own fingerprint), so the checks can be
// tried without a network or a purchase:  deno test Backend/supabase/functions/etftogo-ai/entitlement_test.ts
// A real Apple JWS can only be tried after deploying (PRODUCTION_CHECKLIST.md, AI section).

import * as x509 from "npm:@peculiar/x509@1.12.3";

import { type EntitlementRules, hex, hmacHex, INTERMEDIATE_MARKER, LEAF_MARKER, verifyEntitlement } from "./entitlement.ts";

const EC = { name: "ECDSA", namedCurve: "P-256" } as const;
const SIGN = { name: "ECDSA", hash: "SHA-256" } as const;
const NULL_DER = new Uint8Array([5, 0]);

const b64 = (bytes: ArrayBuffer | Uint8Array) => btoa(String.fromCharCode(...new Uint8Array(bytes)));
const b64url = (bytes: ArrayBuffer | Uint8Array) => b64(bytes).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const encode = (value: unknown) => b64url(new TextEncoder().encode(JSON.stringify(value)));

interface Chain {
  root: x509.X509Certificate;
  intermediate: x509.X509Certificate;
  leaf: x509.X509Certificate;
  leafKeys: CryptoKeyPair;
}

const keys = () => crypto.subtle.generateKey(EC, true, ["sign", "verify"]) as Promise<CryptoKeyPair>;

async function makeChain(leafMarker = true): Promise<Chain> {
  const notBefore = new Date(Date.UTC(2020, 0, 1));
  const notAfter = new Date(Date.UTC(2040, 0, 1));
  const rootKeys = await keys();
  const root = await x509.X509CertificateGenerator.createSelfSigned({
    name: "CN=Test Root",
    keys: rootKeys,
    notBefore,
    notAfter,
    signingAlgorithm: SIGN,
    extensions: [new x509.BasicConstraintsExtension(true, undefined, true)],
  });
  const intermediateKeys = await keys();
  const intermediate = await x509.X509CertificateGenerator.create({
    subject: "CN=Test Intermediate",
    issuer: root.subject,
    publicKey: intermediateKeys.publicKey,
    signingKey: rootKeys.privateKey,
    notBefore,
    notAfter,
    signingAlgorithm: SIGN,
    extensions: [
      new x509.BasicConstraintsExtension(true, 0, true),
      new x509.Extension(INTERMEDIATE_MARKER, false, NULL_DER),
    ],
  });
  const leafKeys = await keys();
  const leaf = await x509.X509CertificateGenerator.create({
    subject: "CN=Test Leaf",
    issuer: intermediate.subject,
    publicKey: leafKeys.publicKey,
    signingKey: intermediateKeys.privateKey,
    notBefore,
    notAfter,
    signingAlgorithm: SIGN,
    extensions: leafMarker ? [new x509.Extension(LEAF_MARKER, false, NULL_DER)] : [],
  });
  return { root, intermediate, leaf, leafKeys };
}

async function makeJws(chain: Chain, payload: Record<string, unknown>): Promise<string> {
  const header = encode({ alg: "ES256", x5c: [chain.leaf, chain.intermediate, chain.root].map((c) => b64(c.rawData)) });
  const body = encode(payload);
  const signature = await crypto.subtle.sign(SIGN, chain.leafKeys.privateKey, new TextEncoder().encode(`${header}.${body}`));
  return `${header}.${body}.${b64url(signature)}`;
}

const NOW = Date.UTC(2026, 11, 6);

function payload(extra: Record<string, unknown> = {}): Record<string, unknown> {
  return {
    bundleId: "com.sonia.etftogo",
    productId: "tw.sonia.etftogo.member.ai.monthly",
    environment: "Sandbox",
    originalTransactionId: "2000000123456789",
    signedDate: NOW - 60_000,
    expiresDate: NOW + 86_400_000,
    ...extra,
  };
}

async function rules(chain: Chain, extra: Partial<EntitlementRules> = {}): Promise<EntitlementRules> {
  return {
    bundleId: "com.sonia.etftogo",
    productIds: ["tw.sonia.etftogo.member.ai.monthly", "tw.sonia.etftogo.member.ai.yearly"],
    allowSandbox: true,
    rootSha256: hex(await chain.root.getThumbprint("SHA-256")),
    now: NOW,
    subscriptionKey: KEY,
    ...extra,
  };
}

/** Any 64-hex key: what ETFTOGO_AI_KEY and etftogo.ai_key hold. */
const KEY = "0123456789abcdef".repeat(4);

function assertEquals(actual: unknown, expected: unknown, label: string) {
  if (actual !== expected) throw new Error(`${label}: expected ${expected}, got ${actual}`);
}

Deno.test("a live subscription signed by the pinned chain is accepted", async () => {
  const chain = await makeChain();
  const result = await verifyEntitlement(await makeJws(chain, payload()), await rules(chain));
  assertEquals(result, await hmacHex(KEY, "Sandbox:2000000123456789"), "keyed hash");
  // Another key names the same subscription differently: without the key, a transaction id gives nothing away.
  const other = await verifyEntitlement(await makeJws(chain, payload()), await rules(chain, { subscriptionKey: "f".repeat(64) }));
  if (other === null || other === result) throw new Error(`another key: ${other}`);
});

Deno.test("會員＋AI by the year counts too, and names the same subscription as by the month", async () => {
  const chain = await makeChain();
  const yearly = await verifyEntitlement(await makeJws(chain, payload({ productId: "tw.sonia.etftogo.member.ai.yearly" })),
    await rules(chain));
  // A change from 月繳 to 年繳 keeps the originalTransactionId, so the uses counted so far stay with it.
  assertEquals(yearly, await hmacHex(KEY, "Sandbox:2000000123456789"), "yearly");
  // Only the products the rules name: the monthly alone refuses the yearly.
  const monthlyOnly = await rules(chain, { productIds: ["tw.sonia.etftogo.member.ai.monthly"] });
  assertEquals(await verifyEntitlement(await makeJws(chain, payload({ productId: "tw.sonia.etftogo.member.ai.yearly" })),
    monthlyOnly), null, "not named");
});

Deno.test("hmacHex is HMAC-SHA256 (RFC 4231 test case 2), and a bad key refuses the subscription", async () => {
  // Key "Jefe", data "what do ya want for nothing?".
  assertEquals(await hmacHex("4a656665", "what do ya want for nothing?"),
    "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843", "RFC 4231 #2");
  const chain = await makeChain();
  for (const key of ["", "ABCDEF".repeat(10) + "abcd", "00".repeat(31)]) {
    assertEquals(await verifyEntitlement(await makeJws(chain, payload()), await rules(chain, { subscriptionKey: key })), null,
      `key ${JSON.stringify(key)}`);
  }
});

Deno.test("anything that is not exactly that is refused", async () => {
  const chain = await makeChain();
  const good = await rules(chain);
  const cases: [string, Promise<string | null>][] = [
    ["other product", verifyEntitlement(await makeJws(chain, payload({ productId: "tw.sonia.etftogo.member.pocket.monthly" })), good)],
    ["口袋會員 yearly", verifyEntitlement(await makeJws(chain, payload({ productId: "tw.sonia.etftogo.member.pocket.yearly" })), good)],
    ["no product", verifyEntitlement(await makeJws(chain, payload({ productId: undefined })), good)],
    ["other bundle", verifyEntitlement(await makeJws(chain, payload({ bundleId: "com.example.other" })), good)],
    ["expired", verifyEntitlement(await makeJws(chain, payload({ expiresDate: NOW - 1 })), good)],
    ["revoked", verifyEntitlement(await makeJws(chain, payload({ revocationDate: NOW - 1000 })), good)],
    ["sandbox refused", verifyEntitlement(await makeJws(chain, payload()), { ...good, allowSandbox: false })],
    ["xcode environment", verifyEntitlement(await makeJws(chain, payload({ environment: "Xcode" })), good)],
    ["other root", verifyEntitlement(await makeJws(chain, payload()), { ...good, rootSha256: "00".repeat(32) })],
    ["no signedDate", verifyEntitlement(await makeJws(chain, payload({ signedDate: undefined })), good)],
    ["garbage", verifyEntitlement("a.b.c", good)],
    ["not a string", verifyEntitlement(42, good)],
  ];
  for (const [label, result] of cases) assertEquals(await result, null, label);
});

Deno.test("a changed payload or a leaf without Apple's marker is refused", async () => {
  const chain = await makeChain();
  const jws = await makeJws(chain, payload());
  const [header, , signature] = jws.split(".");
  const tampered = `${header}.${encode(payload({ productId: "tw.sonia.etftogo.member.ai.monthly", expiresDate: NOW + 9e12 }))}.${signature}`;
  assertEquals(await verifyEntitlement(tampered, await rules(chain)), null, "tampered");

  const unmarked = await makeChain(false);
  assertEquals(await verifyEntitlement(await makeJws(unmarked, payload()), await rules(unmarked)), null, "no marker");
});
