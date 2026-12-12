-- 存股獸 前 3 天全開：起算日記在伺服器 (擁有者 2026-12-12：「不可以重新再拿到三天」)
--
-- The first 3 days are fully open without a card; after that only the plan page. Until now the start date lived only
-- on the phone (iPhone: a Keychain item; Android: Block Store + a no-backup file), so deleting the app on Android with
-- Google backup off, erasing an iPhone, or a new phone gave 3 new days. Now the app also asks the server, which keeps
-- the first date it saw for two keys and answers with the earlier one:
--   * the account: HMAC-SHA256(key, 'account:' || auth.uid())
--   * the device (optional; Android sends it, iPhone 1.0.1 does not yet):
--     HMAC-SHA256(key, 'device:' || <64 hex chars the app sends>)
--     Android sends SHA-256(ANDROID_ID || ':' || packageName) in hex, never ANDROID_ID itself. ANDROID_ID (8.0+) is
--     one value per app-signing key, user and device; it survives reinstalling and changes on a factory reset
--     (developer.android.com/reference/android/provider/Settings.Secure#ANDROID_ID).
-- The key is a random 256-bit value made here in Supabase Vault (vault.create_secret) the first time this file runs;
-- nobody pastes it and no app or Edge Function ever sees it: the hashing happens in this SQL. Running the file again
-- keeps the same key (a new key would make every date start over).
--
-- Deleting the account (etftogo-delete-account calls public.etftogo_member_open_forget()) removes the account row,
-- which is derived from the account id. The device row stays on purpose (owner decision 2026-12-12): it cannot be
-- turned back into the device or the person, and it is what stops "delete the account, sign up again" from giving 3
-- new days. The privacy policy and Play's Data safety form say so (裝置識別碼（雜湊），用於防止濫用免費期).
--
-- Same rules as the other etftogo files: schema `etftogo` is not exposed, the table grants nothing to anon or
-- authenticated, and the functions answer for auth.uid() alone. Adds only; touches nothing of the other apps in this
-- shared project. Safe to run again. NOT APPLIED until the owner approves (production).

create schema if not exists etftogo;
revoke all on schema etftogo from public, anon, authenticated;
create extension if not exists pgcrypto with schema extensions;
create extension if not exists supabase_vault with schema vault;

-- ---------------------------------------------------------------------------------------------------------------------
-- The key (Vault)
-- ---------------------------------------------------------------------------------------------------------------------

do $$
begin
    if not exists (select 1 from vault.secrets where name = 'etftogo_member_open_hmac') then
        perform vault.create_secret(
            encode(extensions.gen_random_bytes(32), 'hex'),
            'etftogo_member_open_hmac',
            '存股獸：前 3 天起算日的雜湊金鑰（只在 SQL 裡用，不給任何 App）'
        );
    end if;
end;
$$;

-- ---------------------------------------------------------------------------------------------------------------------
-- The table
-- ---------------------------------------------------------------------------------------------------------------------

create table if not exists etftogo.member_open_starts (
    key        text primary key check (key ~ '^[0-9a-f]{64}$'),
    kind       text not null check (kind in ('account', 'device')),
    platform   text not null check (platform in ('android', 'ios')),
    started_at timestamptz not null default now()
);
alter table etftogo.member_open_starts enable row level security;
revoke all on etftogo.member_open_starts from public, anon, authenticated;

-- The keyed hash of `p_text`; only the two functions below call it.
create or replace function etftogo.member_open_hash(p_text text)
returns text
language sql
security definer
set search_path = ''
stable
as $$
    select encode(extensions.hmac(p_text, s.decrypted_secret, 'sha256'), 'hex')
    from vault.decrypted_secrets s
    where s.name = 'etftogo_member_open_hmac';
$$;
revoke all on function etftogo.member_open_hash(text) from public, anon, authenticated;

-- ---------------------------------------------------------------------------------------------------------------------
-- What the app calls (through the Edge Function etftogo-member, with the account's own token)
-- ---------------------------------------------------------------------------------------------------------------------

-- Records today for the account (and the device, when given) unless a date is already there, and answers the earliest
-- date of the two plus the server's clock, so a phone's own clock never decides when the 3 days end.
--   p_platform  'android' or 'ios'
--   p_device    null, or 64 lowercase hex characters (Android: SHA-256 of ANDROID_ID:packageName)
-- Returns {"started_at": "<timestamptz>", "server_now": "<timestamptz>"}.
create or replace function public.etftogo_member_open(p_platform text, p_device text default null)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    uid uuid := auth.uid();
    account_key text;
    device_key text;
    earliest timestamptz;
begin
    if uid is null then
        raise exception 'not signed in' using errcode = '28000';
    end if;
    if p_platform is null or p_platform not in ('android', 'ios') then
        raise exception 'bad platform' using errcode = '22023';
    end if;
    if p_device is not null and p_device !~ '^[0-9a-f]{64}$' then
        raise exception 'bad device' using errcode = '22023';
    end if;

    account_key := etftogo.member_open_hash('account:' || uid::text);
    if account_key is null then
        raise exception 'key missing' using errcode = '55000';
    end if;
    insert into etftogo.member_open_starts (key, kind, platform) values (account_key, 'account', p_platform)
    on conflict (key) do nothing;

    if p_device is not null then
        device_key := etftogo.member_open_hash('device:' || p_device);
        insert into etftogo.member_open_starts (key, kind, platform) values (device_key, 'device', p_platform)
        on conflict (key) do nothing;
    end if;

    select min(m.started_at) into earliest
    from etftogo.member_open_starts m
    where m.key = account_key or (device_key is not null and m.key = device_key);

    return jsonb_build_object('started_at', earliest, 'server_now', now());
end;
$$;
revoke all on function public.etftogo_member_open(text, text) from public, anon;
grant execute on function public.etftogo_member_open(text, text) to authenticated;

-- Deleting the account: removes the account's row only (see the top of this file for why the device row stays).
create or replace function public.etftogo_member_open_forget()
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    uid uuid := auth.uid();
begin
    if uid is null then
        raise exception 'not signed in' using errcode = '28000';
    end if;
    delete from etftogo.member_open_starts where key = etftogo.member_open_hash('account:' || uid::text);
end;
$$;
revoke all on function public.etftogo_member_open_forget() from public, anon;
grant execute on function public.etftogo_member_open_forget() to authenticated;
