-- 存股獸 AI 助手（會員＋AI 方案）的每月用量。
--
-- The Edge Function `etftogo-ai` calls these functions AS THE SIGNED-IN USER (it forwards the user's own access token,
-- never the service role), the same way `etftogo-battle` does. Each function answers for auth.uid() alone.
--
-- Applies after 20261204_etftogo_cloud_sync.sql and 20261207_etftogo_battles.sql (it replaces
-- public.etftogo_delete_account() with a version that also forgets the AI counts; every optional table is guarded with
-- to_regclass, so the order of the three files does not break the function, but the LAST one applied decides what it
-- deletes). Safe to run again: tables and indexes are `if not exists`, functions `create or replace`, policies are
-- dropped and made again, and the key below is made only once.
--
-- What is stored, and why:
--   * etftogo.ai_key: one random 256-bit key, made here the first time this file runs and never shown to an app. The
--     Edge Function holds the same key (secret ETFTOGO_AI_KEY, copied from this table). With it the function names a
--     subscription by HMAC-SHA256(key, "<environment>:<originalTransactionId>"), so the stored name cannot be worked
--     out from a transaction id, and it signs every etftogo_ai_take call (p_proof), so nobody can call that function
--     straight through the API with a subscription of their choosing: not to use up or lock someone else's
--     subscription, and not to fill these tables with made-up ones.
--   * etftogo.ai_usage: how many times this month the account used each AI kind (a count, never the question, the
--     reply or any record), and how many failed uses were given back (`returned`, at most 5 per kind and month).
--     Only this month and the previous one are kept; older rows are deleted on the next use.
--   * etftogo.ai_tickets: one row per use, so a failed reply can be given back exactly once (the Edge Function never
--     shows the ticket to the app, so the app cannot give back a use that succeeded). It remembers the subscription,
--     so both counts are given back. Deleted after a day.
--   * etftogo.ai_subscribers: the subscription's keyed hash (above) and the accounts that used it this month, so one
--     subscription cannot be shared by more than 3 accounts. The raw id is never stored.
--   * etftogo.ai_subscription_usage: the same counts per subscription (the same keyed hash), month and kind, with its
--     own `returned`. The subscription is what was paid for, so ITS count is the one that binds: the accounts that
--     share it share one monthly cap (the same number as an account's), and give-backs stop at 5 for it too. It holds
--     no account id and is NOT deleted with an account, so deleting the account and signing in again does not start
--     the month over. Only this month and the previous one are kept.
-- Nothing here holds the content sent to the AI model.
--
-- Monthly caps per kind live in etftogo.ai_cap(); change them there (and in PRODUCTION_CHECKLIST.md) only. They bind
-- each account and each subscription alike. A failed use is given back in one of two ways (the Edge Function says
-- which, p_billed):
--   * the model answered and was paid for it, but the answer is no use (cut off, unreadable, refused, empty): given
--     back at most 5 times per kind and month, for the account and for the subscription; after that it counts like an
--     answered one, so failures the model bills cannot be free without end;
--   * Anthropic answered with an error status (overloaded, rate limited, a server error, our own key or credit) and
--     billed nothing: always given back, and not counted toward the 5.
--
-- The `returned` columns, ai_tickets.subscription, ai_subscription_usage and ai_key are in the create statements
-- below: this file has never been applied anywhere, so no earlier copy of the tables needs a column added.
--
-- NOT APPLIED YET：使用者同意後才能套用（會改動共用的正式專案）。Order and commands: Backend/supabase/PRODUCTION_CHECKLIST.md.

create schema if not exists etftogo;
revoke all on schema etftogo from public, anon, authenticated;

-- Supabase keeps pgcrypto in `extensions` (20261207_etftogo_battles.sql uses it too); this is a no-op there.
create extension if not exists pgcrypto with schema extensions;

-- Earlier drafts of this file had these signatures; none was ever applied, but if one had been, its take (which needs
-- no proof) must not stay callable beside the new one.
drop function if exists public.etftogo_ai_take(text, text);
drop function if exists public.etftogo_ai_give_back(uuid);

-- ---------------------------------------------------------------------------------------------------------------------
-- Tables
-- ---------------------------------------------------------------------------------------------------------------------

-- One row. Made here once; running the file again keeps it (a new key would rename every subscription, so their
-- month would start over).
create table if not exists etftogo.ai_key (
    only_row boolean primary key default true check (only_row),
    key      text not null check (key ~ '^[0-9a-f]{64}$')
);
insert into etftogo.ai_key (key) values (encode(extensions.gen_random_bytes(32), 'hex'))
on conflict (only_row) do nothing;

create table if not exists etftogo.ai_usage (
    user_id    uuid not null references auth.users (id) on delete cascade,
    month      text not null check (month ~ '^[0-9]{4}-(0[1-9]|1[0-2])$'),
    kind       text not null check (kind in ('ask', 'checkup', 'explain_dividend', 'narrative', 'prospectus',
                                             'pdf_holdings', 'voice_entry')),
    used       integer not null default 0 check (used >= 0),
    -- Billed failed uses given back this month (etftogo_ai_give_back stops at 5).
    returned   integer not null default 0 check (returned >= 0),
    updated_at timestamptz not null default now(),
    primary key (user_id, month, kind)
);

create table if not exists etftogo.ai_tickets (
    id           uuid primary key default gen_random_uuid(),
    user_id      uuid not null references auth.users (id) on delete cascade,
    subscription text not null check (subscription ~ '^[0-9a-f]{64}$'),
    month        text not null,
    kind         text not null,
    taken_at     timestamptz not null default now()
);
create index if not exists ai_tickets_user on etftogo.ai_tickets (user_id);
create index if not exists ai_tickets_taken on etftogo.ai_tickets (taken_at);

create table if not exists etftogo.ai_subscribers (
    subscription text not null check (subscription ~ '^[0-9a-f]{64}$'),
    month        text not null check (month ~ '^[0-9]{4}-(0[1-9]|1[0-2])$'),
    user_id      uuid not null references auth.users (id) on delete cascade,
    primary key (subscription, month, user_id)
);
create index if not exists ai_subscribers_user on etftogo.ai_subscribers (user_id);
create index if not exists ai_subscribers_month on etftogo.ai_subscribers (month);

-- Per subscription, not per account: no user_id and no reference to auth.users, so etftogo_delete_account (in all
-- three SQL files) leaves it alone.
create table if not exists etftogo.ai_subscription_usage (
    subscription text not null check (subscription ~ '^[0-9a-f]{64}$'),
    month        text not null check (month ~ '^[0-9]{4}-(0[1-9]|1[0-2])$'),
    kind         text not null check (kind in ('ask', 'checkup', 'explain_dividend', 'narrative', 'prospectus',
                                               'pdf_holdings', 'voice_entry')),
    used         integer not null default 0 check (used >= 0),
    -- Billed failed uses given back this month (etftogo_ai_give_back stops at 5).
    returned     integer not null default 0 check (returned >= 0),
    updated_at   timestamptz not null default now(),
    primary key (subscription, month, kind)
);
create index if not exists ai_subscription_usage_month on etftogo.ai_subscription_usage (month);

alter table etftogo.ai_key enable row level security;
alter table etftogo.ai_usage enable row level security;
alter table etftogo.ai_tickets enable row level security;
alter table etftogo.ai_subscribers enable row level security;
alter table etftogo.ai_subscription_usage enable row level security;
revoke all on etftogo.ai_key, etftogo.ai_usage, etftogo.ai_tickets, etftogo.ai_subscribers,
    etftogo.ai_subscription_usage from public, anon, authenticated;

-- A read-only policy as a second lock (the schema is not exposed, so nothing reaches it today): one's own counts.
-- The key, tickets, subscribers and the subscription counts have no policy at all: nobody but the functions below may
-- see them.
drop policy if exists ai_usage_read_own on etftogo.ai_usage;
create policy ai_usage_read_own on etftogo.ai_usage for select to authenticated
    using (user_id = (select auth.uid()));

-- ---------------------------------------------------------------------------------------------------------------------
-- Helpers in `etftogo`: callable only by their owner (the public functions below run as that owner).
-- ---------------------------------------------------------------------------------------------------------------------

-- Monthly uses per kind, for an account and for a subscription alike. 0 means "not a kind". The price of one use is
-- a fraction of a cent on the model the Edge Function uses; the caps stop a runaway loop, not normal use.
create or replace function etftogo.ai_cap(p_kind text)
returns integer
language sql
immutable
set search_path = ''
as $$
    select case p_kind
        when 'ask' then 200
        when 'checkup' then 20
        when 'explain_dividend' then 60
        when 'narrative' then 20
        when 'prospectus' then 30
        when 'pdf_holdings' then 20
        when 'voice_entry' then 150
        else 0
    end;
$$;

-- The month in Taiwan time ("2026-12"), the same month the app shows (YearMonth in GameRules.taipei).
create or replace function etftogo.ai_month(p_months_back integer)
returns text
language sql
stable
set search_path = ''
as $$
    select to_char(date_trunc('month', now() at time zone 'Asia/Taipei') - make_interval(months => p_months_back),
                   'YYYY-MM');
$$;

-- What the Edge Function sends as p_proof for this account and subscription: lowercase hex
-- HMAC-SHA256(key, "take:<user id>:<subscription>"), the user id as Postgres writes a uuid (lowercase, with hyphens).
-- Null when there is no key, which no proof matches.
create or replace function etftogo.ai_proof(p_user uuid, p_subscription text)
returns text
language sql
stable
set search_path = ''
as $$
    select encode(extensions.hmac(convert_to('take:' || p_user::text || ':' || p_subscription, 'UTF8'),
                                  decode(k.key, 'hex'), 'sha256'), 'hex')
    from etftogo.ai_key k;
$$;

revoke all on function etftogo.ai_cap(text) from public, anon, authenticated;
revoke all on function etftogo.ai_month(integer) from public, anon, authenticated;
revoke all on function etftogo.ai_proof(uuid, text) from public, anon, authenticated;

-- ---------------------------------------------------------------------------------------------------------------------
-- Functions the Edge Function calls as the user
-- ---------------------------------------------------------------------------------------------------------------------

-- Takes one use of p_kind this month, from the account and from the subscription together. p_subscription is the
-- Edge Function's keyed hash of the verified App Store subscription (see etftogo.ai_key) and p_proof its signature
-- for this account (etftogo.ai_proof). Returns {"ticket", "month", "used", "cap"}, where used is the higher of the
-- account's and the subscription's counts (both have the same cap, so that is how close the next use is to being
-- refused); or {"error": "bad_kind" | "bad_subscription" | "bad_proof" | "shared"}; or {"error": "limit", "month",
-- "used", "cap"} when the account's cap is reached, with "scope": "subscription" added when the subscription's is
-- (another of its accounts used it, or this account was deleted and made again). Errors are returned, not raised, so
-- the housekeeping deletes stay; a refused use leaves both counts as they were.
create or replace function public.etftogo_ai_take(p_kind text, p_subscription text, p_proof text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    uid uuid := auth.uid();
    this_month text := etftogo.ai_month(0);
    last_month text := etftogo.ai_month(1);
    -- The same cap for the account and for the subscription: the accounts sharing a subscription share its uses, and
    -- the subscription's count is not tied to an account, so deleting the account and signing in again gives
    -- nothing back.
    cap integer := etftogo.ai_cap(p_kind);
    sharers integer;
    count_now integer;
    subscription_now integer;
    ticket uuid;
begin
    if uid is null then
        raise exception 'not signed in' using errcode = '28000';
    end if;
    if cap <= 0 then
        return jsonb_build_object('error', 'bad_kind');
    end if;
    if p_subscription is null or p_subscription !~ '^[0-9a-f]{64}$' then
        return jsonb_build_object('error', 'bad_subscription');
    end if;
    -- Only the Edge Function, after checking Apple's signature, can make this. A call straight through the API with a
    -- subscription of the caller's choosing stops here, before anything is written.
    if p_proof is null or p_proof is distinct from etftogo.ai_proof(uid, p_subscription) then
        return jsonb_build_object('error', 'bad_proof');
    end if;

    -- Housekeeping: only this month and the previous one are kept; tickets only for a day.
    delete from etftogo.ai_usage where user_id = uid and month < last_month;
    delete from etftogo.ai_subscribers where month < last_month;
    delete from etftogo.ai_subscription_usage where month < last_month;
    delete from etftogo.ai_tickets where taken_at < now() - interval '1 day';

    -- One subscription serves at most 3 accounts a month (a new phone or a second login, not a shared login).
    -- The transaction lock keeps two first uses at the same moment from both slipping in as the fourth.
    perform pg_advisory_xact_lock(hashtext('etftogo-ai:' || p_subscription));
    if not exists (
        select 1 from etftogo.ai_subscribers s
        where s.subscription = p_subscription and s.month = this_month and s.user_id = uid
    ) then
        select count(*) into sharers from etftogo.ai_subscribers s
        where s.subscription = p_subscription and s.month = this_month;
        if sharers >= 3 then
            return jsonb_build_object('error', 'shared');
        end if;
        insert into etftogo.ai_subscribers (subscription, month, user_id)
        values (p_subscription, this_month, uid)
        on conflict do nothing;
    end if;

    -- One atomic step for each count, in this one transaction: a row at its cap is left as it is and nothing comes
    -- back. The account's row stays locked by the first insert until the end, so taking its use back below is exact.
    insert into etftogo.ai_usage as u (user_id, month, kind, used, updated_at)
    values (uid, this_month, p_kind, 1, now())
    on conflict (user_id, month, kind) do update
        set used = u.used + 1, updated_at = now()
        where u.used < cap
    returning u.used into count_now;
    if count_now is null then
        return jsonb_build_object('error', 'limit', 'month', this_month, 'used', cap, 'cap', cap);
    end if;

    insert into etftogo.ai_subscription_usage as s (subscription, month, kind, used, updated_at)
    values (p_subscription, this_month, p_kind, 1, now())
    on conflict (subscription, month, kind) do update
        set used = s.used + 1, updated_at = now()
        where s.used < cap
    returning s.used into subscription_now;
    if subscription_now is null then
        update etftogo.ai_usage u
        set used = u.used - 1, updated_at = now()
        where u.user_id = uid and u.month = this_month and u.kind = p_kind;
        return jsonb_build_object('error', 'limit', 'scope', 'subscription', 'month', this_month,
                                  'used', cap, 'cap', cap);
    end if;

    insert into etftogo.ai_tickets (user_id, subscription, month, kind)
    values (uid, p_subscription, this_month, p_kind)
    returning id into ticket;
    return jsonb_build_object('ticket', ticket, 'month', this_month, 'used', greatest(count_now, subscription_now),
                              'cap', cap);
end;
$$;

-- Gives back the use behind p_ticket when the reply failed, to the account and to the subscription together. Only
-- once (the ticket is deleted), only one's own ticket and only within 10 minutes of taking it. Tickets come only from
-- etftogo_ai_take, which only the Edge Function can call, and the function never shows one to the app.
--   * p_billed false: Anthropic answered with an error status and billed nothing, so the use simply goes back and
--     does not count toward the limit below.
--   * p_billed true (the default): the model was paid for a useless answer. Given back only while this month's
--     give-backs of that kind are under 5 for the account and under 5 for the subscription; otherwise the use stays
--     counted, so failures the model bills cannot be free without end.
-- Anything else is quietly ignored.
create or replace function public.etftogo_ai_give_back(p_ticket uuid, p_billed boolean default true)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    uid uuid := auth.uid();
    give_backs constant integer := 5;
    gone_month text;
    gone_kind text;
    gone_subscription text;
begin
    if uid is null then
        raise exception 'not signed in' using errcode = '28000';
    end if;
    delete from etftogo.ai_tickets t
    where t.id = p_ticket and t.user_id = uid and t.taken_at > now() - interval '10 minutes'
    returning t.month, t.kind, t.subscription into gone_month, gone_kind, gone_subscription;
    if gone_month is null then
        return;
    end if;

    -- The subscription's lock (the one etftogo_ai_take holds), so two accounts' give-backs cannot both pass the check.
    perform pg_advisory_xact_lock(hashtext('etftogo-ai:' || gone_subscription));
    if p_billed is false then
        update etftogo.ai_usage u
        set used = greatest(u.used - 1, 0), updated_at = now()
        where u.user_id = uid and u.month = gone_month and u.kind = gone_kind;
        update etftogo.ai_subscription_usage s
        set used = greatest(s.used - 1, 0), updated_at = now()
        where s.subscription = gone_subscription and s.month = gone_month and s.kind = gone_kind;
        return;
    end if;

    if exists (
        select 1 from etftogo.ai_subscription_usage s
        where s.subscription = gone_subscription and s.month = gone_month and s.kind = gone_kind
          and s.returned >= give_backs
    ) then
        return;
    end if;
    update etftogo.ai_usage u
    set used = greatest(u.used - 1, 0), returned = u.returned + 1, updated_at = now()
    where u.user_id = uid and u.month = gone_month and u.kind = gone_kind and u.returned < give_backs;
    if not found then
        return;
    end if;
    update etftogo.ai_subscription_usage s
    set used = greatest(s.used - 1, 0), returned = s.returned + 1, updated_at = now()
    where s.subscription = gone_subscription and s.month = gone_month and s.kind = gone_kind;
end;
$$;

-- This month's counts for every kind: {"month": "2026-12", "kinds": {"ask": {"used": 3, "cap": 200}, …}}. `used` is
-- the higher of the account's count and the count of each subscription it used this month (they share one cap), so
-- the screen does not show uses left that the subscription no longer has. Right after the account was deleted and
-- made again, it has used no subscription yet this month, so only its own count shows until its first use (or
-- refused use) of any kind links it again.
create or replace function public.etftogo_ai_usage()
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
    uid uuid := auth.uid();
    this_month text := etftogo.ai_month(0);
begin
    if uid is null then
        raise exception 'not signed in' using errcode = '28000';
    end if;
    return jsonb_build_object('month', this_month, 'kinds', (
        select jsonb_object_agg(k.kind_name, jsonb_build_object(
            'used', least(etftogo.ai_cap(k.kind_name), greatest(coalesce(u.used, 0), coalesce((
                select max(s.used)
                from etftogo.ai_subscribers m
                join etftogo.ai_subscription_usage s
                  on s.subscription = m.subscription and s.month = m.month and s.kind = k.kind_name
                where m.user_id = uid and m.month = this_month
            ), 0))),
            'cap', etftogo.ai_cap(k.kind_name)))
        from unnest(array['ask', 'checkup', 'explain_dividend', 'narrative', 'prospectus', 'pdf_holdings',
                          'voice_entry']) as k(kind_name)
        left join etftogo.ai_usage u on u.user_id = uid and u.month = this_month and u.kind = k.kind_name
    ));
end;
$$;

-- Deleting the account also forgets the AI counts. Same signature, rights and 28000 check as before; every table that
-- another file creates is guarded, so this works whichever of the three files ran first. etftogo.ai_subscription_usage
-- is kept on purpose (here and in the other two files' versions): it holds no account id, only the subscription's
-- keyed hash, and it is what stops deleting the account and signing in again from starting the month's uses over.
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
    if to_regclass('etftogo.user_data') is not null then
        execute 'delete from etftogo.user_data where user_id = $1' using uid;
    end if;
    if to_regclass('etftogo.battles') is not null then
        execute 'delete from etftogo.battles where challenger = $1 or opponent = $1' using uid;
    end if;
    if to_regclass('etftogo.players') is not null then
        execute 'delete from etftogo.players where user_id = $1' using uid;
    end if;
    if to_regclass('etftogo.code_tries') is not null then
        execute 'delete from etftogo.code_tries where user_id = $1' using uid;
    end if;
    delete from etftogo.ai_usage where user_id = uid;
    delete from etftogo.ai_tickets where user_id = uid;
    delete from etftogo.ai_subscribers where user_id = uid;
end;
$$;

revoke all on function public.etftogo_ai_take(text, text, text) from public, anon;
revoke all on function public.etftogo_ai_give_back(uuid, boolean) from public, anon;
revoke all on function public.etftogo_ai_usage() from public, anon;
revoke all on function public.etftogo_delete_account() from public, anon;
grant execute on function public.etftogo_ai_take(text, text, text) to authenticated;
grant execute on function public.etftogo_ai_give_back(uuid, boolean) to authenticated;
grant execute on function public.etftogo_ai_usage() to authenticated;
grant execute on function public.etftogo_delete_account() to authenticated;
