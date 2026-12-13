-- 存股獸 開發者帳號 (使用者 2026-12-08:「把我…列為開發者帳號，不然你這樣把我鎖住，我沒有辦法做測試」)
--
-- After the 3 days the app is behind the paywall. An account on this list sees it as a member does (App:
-- DeveloperAccess, MembershipStore.developer) while its own switch in 帳號與雲端備份 is on. The list is on the server so
-- that no email or account id is written into the app; the app asks only "am I on it?" with the account's own token.
-- The AI tools are not opened by it: etftogo-ai still asks for the 會員＋AI purchase (free in TestFlight's sandbox).
--
-- Same rules as 20261204_etftogo_cloud_sync.sql: schema `etftogo` is not exposed, the table grants nothing to anon or
-- authenticated, and the one function answers for `auth.uid()` alone. Adds only; touches nothing else in the shared
-- project. NOT APPLIED until the user approves (production).
--
-- Adding an account (run by hand in the SQL editor, never committed with a real id):
--   insert into etftogo.developers (user_id, note)
--   select id, '開發者' from auth.users where lower(email) = lower('<the account email>')
--   on conflict (user_id) do nothing;
-- An Apple account that hides its email signs in with a relay address: look its id up in auth.users instead.

create table if not exists etftogo.developers (
    user_id    uuid primary key references auth.users (id) on delete cascade,
    note       text,
    created_at timestamptz not null default now()
);
alter table etftogo.developers enable row level security;
revoke all on etftogo.developers from public, anon, authenticated;

-- Whether the signed-in account is on the list; false for anyone else and for no sign-in.
create or replace function public.etftogo_is_developer()
returns boolean
language sql
security definer
set search_path = ''
stable
as $$
    select exists (select 1 from etftogo.developers d where d.user_id = auth.uid());
$$;
revoke all on function public.etftogo_is_developer() from public, anon;
grant execute on function public.etftogo_is_developer() to authenticated;
