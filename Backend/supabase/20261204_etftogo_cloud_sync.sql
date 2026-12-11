-- 存股獸 雲端同步 (docs/superpowers/specs/2026-12-04-account-login-and-cloud-sync-design.md §6)
--
-- Lives in the shared Supabase project that also holds the workstation's usage statistics (使用者 2026-12-04 決定).
-- Kept apart from it:
--   * the data sits in its own schema `etftogo`, which is NOT added to the API's exposed schemas and grants nothing
--     to anon or authenticated: no REST route can read or write the table directly;
--   * the app reaches it only through the three functions below, each answering for `auth.uid()` alone, so a signed-in
--     user can only ever see and change their own row, and the anon key (the one the usage statistics use) gets
--     nothing back.
-- NOT APPLIED YET: run only after the user approves (it changes the shared production project). Order and commands:
-- Backend/supabase/PRODUCTION_CHECKLIST.md. 20261207_etftogo_battles.sql comes after this file.

create schema if not exists etftogo;
revoke all on schema etftogo from public, anon, authenticated;

create table if not exists etftogo.user_data (
    user_id    uuid primary key references auth.users (id) on delete cascade,
    version    integer not null default 1 check (version >= 1),
    payload    jsonb   not null,
    schema     integer not null default 1,
    device     text,
    updated_at timestamptz not null default now(),
    -- The app refuses anything over 5 MB; the database refuses it too.
    constraint payload_size check (pg_column_size(payload) <= 5000000),
    constraint device_length check (device is null or char_length(device) <= 80)
);
alter table etftogo.user_data enable row level security;
revoke all on etftogo.user_data from public, anon, authenticated;

-- The signed-in user's cloud copy: version, schema, payload and when it was written; no row when there is none yet.
create or replace function public.etftogo_sync_get()
returns table (version integer, schema integer, payload jsonb, updated_at timestamptz)
language sql
security definer
set search_path = ''
stable
as $$
    select d.version, d.schema, d.payload, d.updated_at
    from etftogo.user_data d
    where d.user_id = auth.uid();
$$;

-- Saves the signed-in user's copy if the cloud is still at `base_version` (0: there is no copy yet).
-- Returns the new version, or the cloud's current version with `saved = false` when another phone wrote first:
-- the app then downloads, merges and tries again (SyncState.Step.mergeThenUpload).
create or replace function public.etftogo_sync_put(base_version integer, new_payload jsonb, new_schema integer, device_name text)
returns table (saved boolean, version integer)
language plpgsql
security definer
set search_path = ''
as $$
declare
    uid uuid := auth.uid();
    current_version integer;
begin
    if uid is null then
        raise exception 'not signed in' using errcode = '28000';
    end if;
    select d.version into current_version from etftogo.user_data d where d.user_id = uid for update;
    if current_version is null then
        if base_version <> 0 then
            -- The copy this phone knew was deleted (account reset elsewhere): start again from 1.
            null;
        end if;
        insert into etftogo.user_data (user_id, version, payload, schema, device)
        values (uid, 1, new_payload, new_schema, left(device_name, 80));
        return query select true, 1;
    elsif current_version = base_version then
        update etftogo.user_data d
        set version = d.version + 1, payload = new_payload, schema = new_schema, device = left(device_name, 80), updated_at = now()
        where d.user_id = uid;
        return query select true, current_version + 1;
    else
        return query select false, current_version;
    end if;
end;
$$;

-- 刪除帳號: everything 存股獸 keeps for the signed-in user. It does NOT delete the row in auth.users (the login record:
-- account id, e-mail address, and for Google the name and picture Google sends): this project's accounts are shared
-- with other apps (Meowmoir's mm_* tables, the workstation's members; checked 2026-12-04: 9 Google and 1 email
-- accounts already there), and one Google account may be the same person in both. Deleting it here would delete
-- their account in the other apps too (使用者決定 2026-12-04, kept 2026-12-06; the privacy policy says so plainly).
-- Revoking Sign in with Apple is done by the `etftogo-delete-account` Edge Function before it calls this (Apple
-- requires it; it needs the Apple key).
-- 20261207_etftogo_battles.sql replaces this function with one that also deletes the nickname and the battles. The
-- same deletes are here too, run only when those tables exist, so running this file again after that one never
-- brings back a delete that leaves them behind. etftogo.ai_subscription_usage (20261210_etftogo_ai_usage.sql) is
-- deliberately NOT deleted, here as in the other two versions: it holds no account id, and keeping it is what stops a
-- deleted and re-made account from starting the month's AI uses over.
create or replace function public.etftogo_delete_account()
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
    delete from etftogo.user_data where user_id = uid;
    if to_regclass('etftogo.battles') is not null then
        execute 'delete from etftogo.battles where challenger = $1 or opponent = $1' using uid;
    end if;
    if to_regclass('etftogo.players') is not null then
        execute 'delete from etftogo.players where user_id = $1' using uid;
    end if;
    if to_regclass('etftogo.code_tries') is not null then
        execute 'delete from etftogo.code_tries where user_id = $1' using uid;
    end if;
    -- 會員＋AI's counts (20261210_etftogo_ai_usage.sql), so applying this file after that one keeps deleting them.
    if to_regclass('etftogo.ai_usage') is not null then
        execute 'delete from etftogo.ai_usage where user_id = $1' using uid;
    end if;
    if to_regclass('etftogo.ai_tickets') is not null then
        execute 'delete from etftogo.ai_tickets where user_id = $1' using uid;
    end if;
    if to_regclass('etftogo.ai_subscribers') is not null then
        execute 'delete from etftogo.ai_subscribers where user_id = $1' using uid;
    end if;
end;
$$;

revoke all on function public.etftogo_sync_get() from public, anon;
revoke all on function public.etftogo_sync_put(integer, jsonb, integer, text) from public, anon;
revoke all on function public.etftogo_delete_account() from public, anon;
grant execute on function public.etftogo_sync_get() to authenticated;
grant execute on function public.etftogo_sync_put(integer, jsonb, integer, text) to authenticated;
grant execute on function public.etftogo_delete_account() to authenticated;
