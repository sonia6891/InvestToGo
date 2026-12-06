-- 存股獸 AI 助手（會員＋AI 方案）的每月用量。
--
-- The Edge Function `etftogo-ai` calls these functions AS THE SIGNED-IN USER (it forwards the user's own access token,
-- never the service role), the same way `etftogo-battle` does. Each function answers for auth.uid() alone.
--
-- Applies after 20261204_etftogo_cloud_sync.sql and 20261207_etftogo_battles.sql (it replaces
-- public.etftogo_delete_account() with a version that also forgets the AI counts; every optional table is guarded with
-- to_regclass, so the order of the three files does not break the function, but the LAST one applied decides what it
-- deletes). Safe to run again: tables and indexes are `if not exists`, functions `create or replace`, policies are
-- dropped and made again.
--
-- What is stored, and why:
--   * etftogo.ai_usage: how many times this month the account used each AI kind (a count, never the question, the
--     reply or any record). Only this month and the previous one are kept; older rows are deleted on the next use.
--   * etftogo.ai_tickets: one row per use, so a failed reply can be given back exactly once (the Edge Function never
--     shows the ticket to the app, so the app cannot give back a use that succeeded). Deleted after a day.
--   * etftogo.ai_subscribers: the SHA-256 of the App Store original transaction id and the accounts that used it this
--     month, so one subscription cannot be shared by more than 3 accounts. The raw id is never stored.
-- Nothing here holds the content sent to the AI model.
--
-- Monthly caps per kind live in etftogo.ai_cap(); change them there (and in PRODUCTION_CHECKLIST.md) only.
--
-- NOT APPLIED YET：使用者同意後才能套用（會改動共用的正式專案）。Order and commands: Backend/supabase/PRODUCTION_CHECKLIST.md.

create schema if not exists etftogo;
revoke all on schema etftogo from public, anon, authenticated;

-- ---------------------------------------------------------------------------------------------------------------------
-- Tables
-- ---------------------------------------------------------------------------------------------------------------------

create table if not exists etftogo.ai_usage (
    user_id    uuid not null references auth.users (id) on delete cascade,
    month      text not null check (month ~ '^[0-9]{4}-(0[1-9]|1[0-2])$'),
    kind       text not null check (kind in ('ask', 'checkup', 'explain_dividend', 'narrative', 'prospectus',
                                             'pdf_holdings', 'voice_entry')),
    used       integer not null default 0 check (used >= 0),
    updated_at timestamptz not null default now(),
    primary key (user_id, month, kind)
);

create table if not exists etftogo.ai_tickets (
    id       uuid primary key default gen_random_uuid(),
    user_id  uuid not null references auth.users (id) on delete cascade,
    month    text not null,
    kind     text not null,
    taken_at timestamptz not null default now()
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

alter table etftogo.ai_usage enable row level security;
alter table etftogo.ai_tickets enable row level security;
alter table etftogo.ai_subscribers enable row level security;
revoke all on etftogo.ai_usage, etftogo.ai_tickets, etftogo.ai_subscribers from public, anon, authenticated;

-- A read-only policy as a second lock (the schema is not exposed, so nothing reaches it today): one's own counts.
-- Tickets and subscribers have no policy at all: nobody but the functions below may see them.
drop policy if exists ai_usage_read_own on etftogo.ai_usage;
create policy ai_usage_read_own on etftogo.ai_usage for select to authenticated
    using (user_id = (select auth.uid()));

-- ---------------------------------------------------------------------------------------------------------------------
-- Helpers in `etftogo`: callable only by their owner (the public functions below run as that owner).
-- ---------------------------------------------------------------------------------------------------------------------

-- Monthly uses per kind. 0 means "not a kind". The price of one use is a fraction of a cent on the model the Edge
-- Function uses; the caps stop a runaway loop, not normal use.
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

revoke all on function etftogo.ai_cap(text) from public, anon, authenticated;
revoke all on function etftogo.ai_month(integer) from public, anon, authenticated;

-- ---------------------------------------------------------------------------------------------------------------------
-- Functions the Edge Function calls as the user
-- ---------------------------------------------------------------------------------------------------------------------

-- Takes one use of p_kind this month. p_subscription is the lowercase hex SHA-256 of the verified App Store original
-- transaction id. Returns {"ticket", "month", "used", "cap"}, or {"error": "bad_kind" | "bad_subscription" | "shared"}
-- or {"error": "limit", "month", "used", "cap"}. Errors are returned, not raised, so the housekeeping deletes stay.
create or replace function public.etftogo_ai_take(p_kind text, p_subscription text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    uid uuid := auth.uid();
    this_month text := etftogo.ai_month(0);
    last_month text := etftogo.ai_month(1);
    cap integer := etftogo.ai_cap(p_kind);
    sharers integer;
    count_now integer;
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

    -- Housekeeping: only this month and the previous one are kept; tickets only for a day.
    delete from etftogo.ai_usage where user_id = uid and month < last_month;
    delete from etftogo.ai_subscribers where month < last_month;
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

    -- One atomic step: a row at the cap is left as it is and nothing comes back.
    insert into etftogo.ai_usage as u (user_id, month, kind, used, updated_at)
    values (uid, this_month, p_kind, 1, now())
    on conflict (user_id, month, kind) do update
        set used = u.used + 1, updated_at = now()
        where u.used < cap
    returning u.used into count_now;
    if count_now is null then
        return jsonb_build_object('error', 'limit', 'month', this_month, 'used', cap, 'cap', cap);
    end if;

    insert into etftogo.ai_tickets (user_id, month, kind) values (uid, this_month, p_kind) returning id into ticket;
    return jsonb_build_object('ticket', ticket, 'month', this_month, 'used', count_now, 'cap', cap);
end;
$$;

-- Gives back the use behind p_ticket when the reply failed. Only once (the ticket is deleted), only one's own ticket,
-- and only within 10 minutes of taking it. Anything else is quietly ignored.
create or replace function public.etftogo_ai_give_back(p_ticket uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    uid uuid := auth.uid();
    gone_month text;
    gone_kind text;
begin
    if uid is null then
        raise exception 'not signed in' using errcode = '28000';
    end if;
    delete from etftogo.ai_tickets t
    where t.id = p_ticket and t.user_id = uid and t.taken_at > now() - interval '10 minutes'
    returning t.month, t.kind into gone_month, gone_kind;
    if gone_month is null then
        return;
    end if;
    update etftogo.ai_usage u
    set used = greatest(u.used - 1, 0), updated_at = now()
    where u.user_id = uid and u.month = gone_month and u.kind = gone_kind;
end;
$$;

-- This month's counts for every kind: {"month": "2026-12", "kinds": {"ask": {"used": 3, "cap": 200}, …}}.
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
        select jsonb_object_agg(k.kind_name, jsonb_build_object('used', coalesce(u.used, 0),
                                                                'cap', etftogo.ai_cap(k.kind_name)))
        from unnest(array['ask', 'checkup', 'explain_dividend', 'narrative', 'prospectus', 'pdf_holdings',
                          'voice_entry']) as k(kind_name)
        left join etftogo.ai_usage u on u.user_id = uid and u.month = this_month and u.kind = k.kind_name
    ));
end;
$$;

-- Deleting the account also forgets the AI counts. Same signature, rights and 28000 check as before; every table that
-- another file creates is guarded, so this works whichever of the three files ran first.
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

revoke all on function public.etftogo_ai_take(text, text) from public, anon;
revoke all on function public.etftogo_ai_give_back(uuid) from public, anon;
revoke all on function public.etftogo_ai_usage() from public, anon;
revoke all on function public.etftogo_delete_account() from public, anon;
grant execute on function public.etftogo_ai_take(text, text) to authenticated;
grant execute on function public.etftogo_ai_give_back(uuid) to authenticated;
grant execute on function public.etftogo_ai_usage() to authenticated;
grant execute on function public.etftogo_delete_account() to authenticated;
