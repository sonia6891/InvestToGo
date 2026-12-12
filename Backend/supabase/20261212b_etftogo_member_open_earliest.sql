-- 存股獸 前 3 天起算日：補強 (20261212_etftogo_member_open.sql 之後)
--
-- 1. The account row and the device row take the earlier date of the two. The hole it closes: account B opens on
--    phone D (with the device key) and gets D's earlier date, but B's own account row kept "today"; later B opens on an
--    iPhone, which sends no device key, reads only B's account row and gets 3 new days.
-- 2. `p_since`: the start the phone itself has kept (iPhone 1.0.1: its Keychain date; Android: its own record). It can
--    only move the dates earlier, so that someone who started before the server knew them is recorded with their real
--    start the first time the server sees them, and a new phone does not give them 3 new days. An earlier date only
--    ever takes days away from the person sending it, so there is nothing to gain by faking it. Values before
--    2026-11-01 (Taipei) or after now() are ignored.
-- Dates only ever move earlier, never later.
--
-- The function now takes (p_platform, p_device, p_since). The old two-argument version is dropped in the same
-- transaction: with both kept, PostgREST could not choose between them for a call naming only p_platform and p_device.
-- That call (the etftogo-member v1 already deployed) still works: p_since has a default. Grants are given for the new
-- signature. Needs 20261212_etftogo_member_open.sql first. Touches nothing else. Safe to run again.

drop function if exists public.etftogo_member_open(text, text);

create or replace function public.etftogo_member_open(
    p_platform text,
    p_device text default null,
    p_since timestamptz default null
)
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
    since timestamptz := p_since;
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
    -- Not a believable start: ignored, never an error.
    if since is not null and (since < timestamptz '2026-11-01 00:00:00+08' or since > now()) then
        since := null;
    end if;

    account_key := etftogo.member_open_hash('account:' || uid::text);
    if account_key is null then
        raise exception 'key missing' using errcode = '55000';
    end if;
    insert into etftogo.member_open_starts (key, kind, platform, started_at)
    values (account_key, 'account', p_platform, coalesce(since, now()))
    on conflict (key) do nothing;

    if p_device is not null then
        device_key := etftogo.member_open_hash('device:' || p_device);
        insert into etftogo.member_open_starts (key, kind, platform, started_at)
        values (device_key, 'device', p_platform, coalesce(since, now()))
        on conflict (key) do nothing;
    end if;

    select min(m.started_at) into earliest
    from etftogo.member_open_starts m
    where m.key = account_key or (device_key is not null and m.key = device_key);
    if since is not null and since < earliest then
        earliest := since;
    end if;

    -- Both rows take the earliest date: an account that met an older device (or an older phone record) keeps that
    -- date on every phone, and the device keeps it for every account after. Only moves a date earlier.
    update etftogo.member_open_starts m
    set started_at = earliest
    where (m.key = account_key or (device_key is not null and m.key = device_key))
      and m.started_at > earliest;

    return jsonb_build_object('started_at', earliest, 'server_now', now());
end;
$$;
revoke all on function public.etftogo_member_open(text, text, timestamptz) from public, anon;
grant execute on function public.etftogo_member_open(text, text, timestamptz) to authenticated;
