-- 存股獸 前 3 天起算日：帳號列與裝置列互相對齊到較早的那天 (補強 20261212_etftogo_member_open.sql)
--
-- The hole it closes: account B opens on phone D (with the device key) and gets D's earlier date, but B's own account
-- row kept "today". Later B opens on an iPhone, which sends no device key: only B's account row is read, so B got 3
-- new days. Now, after both rows are written, each is moved to the earlier date of the two. Only ever earlier, never
-- later. So once an account has met a device (or a device an account), both carry the earliest date either had.
--
-- Replaces public.etftogo_member_open(text, text) only. Same signature, grants and answer as before. Needs
-- 20261212_etftogo_member_open.sql first. Adds only; touches nothing else. Safe to run again.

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

    -- Both rows take the earlier date: an account that met an older device keeps that date on every phone, and the
    -- device keeps the account's older date for every account after it. Only moves a date earlier.
    update etftogo.member_open_starts m
    set started_at = earliest
    where (m.key = account_key or (device_key is not null and m.key = device_key))
      and m.started_at > earliest;

    return jsonb_build_object('started_at', earliest, 'server_now', now());
end;
$$;
revoke all on function public.etftogo_member_open(text, text) from public, anon;
grant execute on function public.etftogo_member_open(text, text) to authenticated;
