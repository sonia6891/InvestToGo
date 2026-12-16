// Runs the 前 7 天 migrations on PGlite (Postgres in WebAssembly), with stand-ins for what Supabase provides:
// auth.uid(), Vault (vault.create_secret / vault.decrypted_secrets) and pgcrypto's hmac / gen_random_bytes (a sha256
// stand-in: the tests check which rows hold which dates, not the hash itself).
//   deno test -A Backend/supabase/tests/member_open_sql_test.ts

import { PGlite } from "npm:@electric-sql/pglite@0.3.14";

const here = new URL("..", import.meta.url);
const files = ["20261212_etftogo_member_open.sql", "20261212b_etftogo_member_open_earliest.sql"];

function assertEquals(actual: unknown, expected: unknown, label: string) {
  const a = JSON.stringify(actual), e = JSON.stringify(expected);
  if (a !== e) throw new Error(`${label}: expected ${e}, got ${a}`);
}

async function database(upTo = files.length) {
  const db = new PGlite();
  await db.exec(`
    create role anon; create role authenticated;
    create schema extensions; create schema auth; create schema vault;
    create function extensions.hmac(d text, k text, t text) returns bytea language sql immutable
      as $$ select sha256(convert_to(k || '|' || d, 'UTF8')) $$;
    create function extensions.gen_random_bytes(n int) returns bytea language sql volatile
      as $$ select decode(md5(random()::text) || md5(random()::text), 'hex') $$;
    create table auth.cur(uid uuid); insert into auth.cur values (null);
    create function auth.uid() returns uuid language sql stable as $$ select uid from auth.cur $$;
    create table vault.secrets(id serial, name text unique, secret text, description text);
    create view vault.decrypted_secrets as select id, name, secret as decrypted_secret from vault.secrets;
    create function vault.create_secret(s text, n text, d text) returns int language sql
      as $$ insert into vault.secrets(name, secret, description) values (n, s, d) returning id $$;
  `);
  for (const name of files.slice(0, upTo)) {
    const sql = (await Deno.readTextFile(new URL(name, here)))
      .replace("create extension if not exists supabase_vault with schema vault;", "")
      .replace("create extension if not exists pgcrypto with schema extensions;", "");
    await db.exec(sql);
    await db.exec(sql); // safe to run again
  }
  const as = (uid: string | null) => db.exec(uid ? `update auth.cur set uid = '${uid}'` : "update auth.cur set uid = null");
  // Named arguments, as PostgREST calls it: v1 of etftogo-member sends p_platform and p_device only.
  const open = async (platform: string, device: string | null, since?: string) => {
    const rows = since === undefined
      ? await db.query<{ r: { started_at: string } }>(
        "select public.etftogo_member_open(p_platform => $1, p_device => $2) r", [platform, device])
      : await db.query<{ r: { started_at: string } }>(
        "select public.etftogo_member_open(p_platform => $1, p_device => $2, p_since => $3::timestamptz) r",
        [platform, device, since]);
    return Date.parse(rows.rows[0].r.started_at);
  };
  const ago = (days: number, kind: string) =>
    db.exec(`update etftogo.member_open_starts set started_at = now() - interval '${days} days' where kind = '${kind}'`);
  return { db, as, open, ago };
}

const A = "11111111-1111-1111-1111-111111111111";
const B = "22222222-2222-2222-2222-222222222222";
const C = "33333333-3333-3333-3333-333333333333";
const D = "d".repeat(64), E = "e".repeat(64);
const DAY = 86_400_000;
const close = (a: number, b: number) => Math.abs(a - b) < 60_000;

Deno.test("the key is made once in Vault and kept when the file runs again", async () => {
  const { db } = await database();
  const rows = await db.query<{ n: number; len: number }>("select count(*)::int n, length(max(secret)) len from vault.secrets");
  assertEquals(rows.rows[0], { n: 1, len: 64 }, "one 64-hex key");
});

Deno.test("needs a signed-in account and a known platform and device form", async () => {
  const { as, open } = await database();
  for (const [uid, platform, device, label] of [
    [null, "android", null, "no account"],
    [A, "web", null, "bad platform"],
    [A, "android", "XYZ", "bad device"],
  ] as const) {
    await as(uid);
    let refused = false;
    try { await open(platform, device); } catch { refused = true; }
    assertEquals(refused, true, label);
  }
});

Deno.test("another account on the same phone gets the phone's earlier date", async () => {
  const { as, open, ago } = await database();
  await as(A); await open("android", D);
  await ago(2, "device");
  await as(B);
  assertEquals(close(await open("android", D), Date.now() - 2 * DAY), true, "B on D");
});

Deno.test("that account then on an iPhone (no device) keeps the earlier date (20261212b)", async () => {
  const { as, open, ago } = await database();
  await as(A); await open("android", D);
  await ago(2, "device");
  await as(B);
  const onD = await open("android", D);
  assertEquals(await open("ios", null), onD, "B on iPhone");
});

Deno.test("before 20261212b the iPhone answer was today (the hole)", async () => {
  const { as, open, ago } = await database(1);
  await as(A); await open("android", D);
  await ago(2, "device");
  await as(B);
  await open("android", D);
  assertEquals(close(await open("ios", null), Date.now()), true, "B on iPhone, old function");
});

Deno.test("an older account takes its date to a new phone; dates only ever move earlier", async () => {
  const { db, as, open } = await database();
  await as(C);
  await open("ios", null);
  await db.exec("update etftogo.member_open_starts set started_at = now() - interval '10 days' where kind = 'account'");
  assertEquals(close(await open("android", E), Date.now() - 10 * DAY), true, "C on new phone E");
  // A new account on E now gets C's date; C's date never moves to a later one.
  await as(A);
  assertEquals(close(await open("android", E), Date.now() - 10 * DAY), true, "A on E");
  await as(C);
  assertEquals(close(await open("android", D), Date.now() - 10 * DAY), true, "C on a newer phone D stays 10 days ago");
  const d = await db.query<{ days: number }>("select round(extract(epoch from now() - started_at) / 86400)::int days from etftogo.member_open_starts where kind = 'device' order by days");
  assertEquals(d.rows.map((r) => r.days), [10, 10], "D and E both carry C's date");
});

Deno.test("deleting the account removes only that account's row", async () => {
  const { db, as, open } = await database();
  await as(A); await open("android", D);
  await as(B); await open("android", D);
  await db.exec("select public.etftogo_member_open_forget()");
  const rows = await db.query<{ kind: string }>("select kind from etftogo.member_open_starts order by kind");
  assertEquals(rows.rows.map((r) => r.kind), ["account", "device"], "A's account row and D's device row stay");
});

// --- p_since (20261212b) --------------------------------------------------------------------------------------------

const iso = (msAgo: number) => new Date(Date.now() - msAgo).toISOString();

Deno.test("since moves both rows earlier the first time the server sees them", async () => {
  const { db, as, open } = await database();
  await as(A);
  const since = iso(5 * DAY);
  assertEquals(await open("android", D, since), Date.parse(since), "answer");
  const days = await db.query<{ days: number }>("select round(extract(epoch from now() - started_at) / 86400)::int days from etftogo.member_open_starts order by kind");
  assertEquals(days.rows.map((r) => r.days), [5, 5], "account and device rows");
  // The same account on an iPhone, no device: still 5 days ago.
  assertEquals(await open("ios", null), Date.parse(since), "iPhone");
});

Deno.test("since only ever moves dates earlier", async () => {
  const { as, open } = await database();
  await as(A);
  const first = await open("ios", null, iso(5 * DAY));
  assertEquals(await open("ios", null, iso(1 * DAY)), first, "a later since changes nothing");
});

Deno.test("since in the future or before 2026-11-01 (Taipei) is ignored, never an error", async () => {
  const { as, open } = await database();
  await as(A);
  assertEquals(close(await open("ios", null, iso(-3 * DAY)), Date.now()), true, "future");
  assertEquals(close(await open("ios", null, "2026-10-31T15:59:59Z"), Date.now()), true, "before 2026-11-01 00:00 +08");
  await as(B);
  assertEquals(await open("ios", null, "2026-10-31T16:00:00Z"), Date.parse("2026-10-31T16:00:00Z"), "2026-11-01 00:00 +08 itself counts");
});

Deno.test("the old two-argument call (etftogo-member v1) still works after 20261212b", async () => {
  const { db, as, open } = await database();
  await as(A);
  assertEquals(close(await open("android", D), Date.now()), true, "named p_platform, p_device");
  const fns = await db.query<{ n: number }>("select count(*)::int n from pg_proc where proname = 'etftogo_member_open'");
  assertEquals(fns.rows[0].n, 1, "one function, so PostgREST never has two to choose from");
});

Deno.test("before 20261212b a call with p_since fails (etftogo-member then calls again without it)", async () => {
  const { as, open } = await database(1);
  await as(A);
  let failed = false;
  try { await open("ios", null, iso(5 * DAY)); } catch { failed = true; }
  assertEquals(failed, true, "no such argument");
});
