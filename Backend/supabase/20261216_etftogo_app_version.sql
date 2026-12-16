-- 存股獸 新版本提醒 (owner 2026-12-16: 「OTA 線上更新…這一次重新送審順便接進去」)
--
-- A native app may not download code that changes what it does (App Review Guideline 2.5.2), so this is not an
-- over-the-air update: it only tells the app which version is the newest in the store and which is the oldest still
-- allowed, and the app sends the person to the App Store / Google Play (App: AppVersionCheck; Android: AppVersionCheck).
--   * `latest`  newer than the running app → a 「有新版本」 note the person can close (once per version).
--   * `minimum` newer than the running app → 「請更新」 covers the app until it is updated (only for a version that no
--     longer works, e.g. a server change it cannot follow). Keep it at '0' otherwise.
-- No sign-in is needed (the check runs before the sign-in screen), so the one function is granted to anon; it reads
-- one public row and writes nothing. Same rules as the other etftogo files: schema `etftogo` is not exposed and the
-- table grants nothing to anon or authenticated. Adds only. NOT APPLIED until the user approves (production).
--
-- Raising the versions after a release is live in the store (run by hand in the SQL editor):
--   update etftogo.app_versions set latest = '2.0.1', updated_at = now() where platform = 'ios';
--   update etftogo.app_versions set minimum = '2.0.1', note = '舊版無法同步雲端，請更新。', updated_at = now()
--    where platform = 'ios';

create table if not exists etftogo.app_versions (
    platform   text primary key check (platform in ('ios', 'android')),
    latest     text not null default '0' check (latest ~ '^[0-9]+(\.[0-9]+){0,3}$'),
    minimum    text not null default '0' check (minimum ~ '^[0-9]+(\.[0-9]+){0,3}$'),
    -- Shown under the title when set (at most 200 characters); the app has its own words otherwise.
    note       text check (note is null or char_length(note) <= 200),
    updated_at timestamptz not null default now()
);
alter table etftogo.app_versions enable row level security;
revoke all on etftogo.app_versions from public, anon, authenticated;

-- Both rows start at '0': nothing is ever asked until a version is set by hand.
insert into etftogo.app_versions (platform) values ('ios'), ('android') on conflict (platform) do nothing;

-- {"latest": "2.0.1", "minimum": "0", "note": null} for the platform; null for any other platform.
create or replace function public.etftogo_app_version(p_platform text)
returns jsonb
language sql
security definer
set search_path = ''
stable
as $$
    select jsonb_build_object('latest', v.latest, 'minimum', v.minimum, 'note', v.note)
    from etftogo.app_versions v
    where v.platform = p_platform;
$$;
revoke all on function public.etftogo_app_version(text) from public;
grant execute on function public.etftogo_app_version(text) to anon, authenticated;
