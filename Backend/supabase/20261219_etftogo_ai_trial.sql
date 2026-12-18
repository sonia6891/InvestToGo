-- 存股獸 前 7 天的 AI 試用：10 次 (擁有者 2026-12-19：「七天免費期間送十次試用」)
--
-- During an account's 7 open days (etftogo.member_open_starts, 20261212_etftogo_member_open.sql) the AI tools answer
-- without a 會員＋AI purchase, 10 times in all, whatever the kind. After the 10th, or once the 7 days are over, the Edge
-- Function etftogo-ai answers as before (member_required). A 會員＋AI subscriber is never counted here: the Edge
-- Function only comes this way when there is no valid purchase and the account is not on the developer list.
--
-- Counted per account, under the same keyed hash as the account's 7-day start (etftogo.member_open_hash), so the
-- table holds no account id. A row is dropped 30 days after its last use. Only the Edge Function can take or give
-- back a use: both need a proof signed with ETFTOGO_AI_KEY (etftogo.ai_proof), which no app ever sees.
--
-- Same rules as the other etftogo files: schema `etftogo` is not exposed, the table grants nothing to anon or
-- authenticated, and the functions answer for auth.uid() alone. Adds only; touches nothing of the other apps in this
-- shared project. Safe to run again.

create table if not exists etftogo.ai_trial (
    key        text primary key check (key ~ '^[0-9a-f]{64}$'),
    used       integer not null default 0 check (used >= 0),
    backs      integer not null default 0 check (backs >= 0),
    updated_at timestamptz not null default now()
);
alter table etftogo.ai_trial enable row level security;
revoke all on etftogo.ai_trial from public, anon, authenticated;

-- How many answers the 7 days give, and how long they are (the app's MemberOpenInfo.days).
create or replace function etftogo.ai_trial_cap()
returns integer
language sql
immutable
set search_path = ''
as $$ select 10; $$;
revoke all on function etftogo.ai_trial_cap() from public, anon, authenticated;

-- The account's trial as it stands: {"open": true, "used": 3, "cap": 10, "ends_at": "<timestamptz>"}. open is false
-- when the account has no 7-day start on record or the 7 days are over. Reads only.
create or replace function public.etftogo_ai_trial()
returns jsonb
language plpgsql
security definer
set search_path = ''
stable
as $$
declare
    uid uuid := auth.uid();
    account_key text;
    started timestamptz;
    count_now integer;
begin
    if uid is null then
        raise exception 'not signed in' using errcode = '28000';
    end if;
    account_key := etftogo.member_open_hash('account:' || uid::text);
    if account_key is null then
        return jsonb_build_object('open', false, 'used', 0, 'cap', etftogo.ai_trial_cap());
    end if;
    select m.started_at into started from etftogo.member_open_starts m where m.key = account_key;
    select t.used into count_now from etftogo.ai_trial t where t.key = account_key;
    return jsonb_build_object(
        'open', started is not null and now() < started + interval '7 days',
        'used', least(coalesce(count_now, 0), etftogo.ai_trial_cap()),
        'cap', etftogo.ai_trial_cap(),
        'ends_at', started + interval '7 days');
end;
$$;
revoke all on function public.etftogo_ai_trial() from public, anon;
grant execute on function public.etftogo_ai_trial() to authenticated;

-- Takes one of the 10. Returns {"used", "cap"}, or {"error": "no_trial"} (no 7-day start, or they are over),
-- {"error": "limit", "used", "cap"} (the 10 are spent) or {"error": "bad_proof"}. One atomic step: a row at its cap is
-- left as it is.
create or replace function public.etftogo_ai_trial_take(p_proof text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    uid uuid := auth.uid();
    cap integer := etftogo.ai_trial_cap();
    account_key text;
    started timestamptz;
    count_now integer;
begin
    if uid is null then
        raise exception 'not signed in' using errcode = '28000';
    end if;
    -- Only the Edge Function, after finding no purchase, can make this.
    if p_proof is null or p_proof is distinct from etftogo.ai_proof(uid, 'trial') then
        return jsonb_build_object('error', 'bad_proof');
    end if;
    account_key := etftogo.member_open_hash('account:' || uid::text);
    if account_key is null then
        return jsonb_build_object('error', 'no_trial');
    end if;
    select m.started_at into started from etftogo.member_open_starts m where m.key = account_key;
    if started is null or now() >= started + interval '7 days' then
        return jsonb_build_object('error', 'no_trial');
    end if;

    -- Housekeeping: a trial not used for 30 days is long over.
    delete from etftogo.ai_trial t where t.updated_at < now() - interval '30 days';

    insert into etftogo.ai_trial as t (key, used, updated_at)
    values (account_key, 1, now())
    on conflict (key) do update
        set used = t.used + 1, updated_at = now()
        where t.used < cap
    returning t.used into count_now;
    if count_now is null then
        return jsonb_build_object('error', 'limit', 'used', cap, 'cap', cap);
    end if;
    return jsonb_build_object('used', count_now, 'cap', cap);
end;
$$;
revoke all on function public.etftogo_ai_trial_take(text) from public, anon;
grant execute on function public.etftogo_ai_trial_take(text) to authenticated;

-- Gives one back when the reply failed. p_billed false: Anthropic billed nothing, so it simply goes back. p_billed
-- true: the model was paid for a useless answer; given back at most 5 times, so such failures cannot be free without
-- end. Needs its own proof, so the app cannot call it to refill the 10.
create or replace function public.etftogo_ai_trial_back(p_proof text, p_billed boolean default true)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    uid uuid := auth.uid();
    account_key text;
begin
    if uid is null then
        raise exception 'not signed in' using errcode = '28000';
    end if;
    if p_proof is null or p_proof is distinct from etftogo.ai_proof(uid, 'trial-back') then
        return;
    end if;
    account_key := etftogo.member_open_hash('account:' || uid::text);
    update etftogo.ai_trial t
    set used = t.used - 1,
        backs = t.backs + (case when coalesce(p_billed, true) then 1 else 0 end),
        updated_at = now()
    where t.key = account_key and t.used > 0 and (not coalesce(p_billed, true) or t.backs < 5);
end;
$$;
revoke all on function public.etftogo_ai_trial_back(text, boolean) from public, anon;
grant execute on function public.etftogo_ai_trial_back(text, boolean) to authenticated;
