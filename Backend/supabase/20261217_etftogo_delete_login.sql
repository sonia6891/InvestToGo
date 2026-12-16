-- 存股獸：刪除帳號時，連登入紀錄（auth.users）一起刪，除非這個登入也被其他 App 用著。
-- NOT APPLIED until the user approves (production). Applied after 20261204 / 20261207 / 20261212.
--
-- Why (2026-12-17, the owner chose「沒用其他 App 才刪」): App Store guideline 5.1.1(v) and Apple's "Offering account
-- deletion in your app" ask apps to "delete the entire account record". Until now etftogo-delete-account deleted all of
-- 存股獸's data but always kept the login (user decision 2026-12-04), because this Supabase project's logins are shared
-- with Meowmoir and 產品工作站. Now the login goes too, unless another app still has something under it.
--
-- "Used by another app" is read from the database itself, so a table another app adds later is covered without editing
-- this file: any row, outside the etftogo schema, in
--   * a column with a foreign key to auth.users, or
--   * a uuid, text, varchar or char column whose name looks like a user id (user / owner / account / member / uid /
--     author / creator / created_by / profile / player), for tables that keep the id without a foreign key (e.g.
--     public.ks_payment_events.user_id); text ids are compared case-insensitively (an app may write it in capitals), or
--   * storage.objects (Supabase refuses to delete a login that owns files).
-- Any hit keeps the login; the person's 存股獸 data is already gone by then (etftogo_delete_account runs first).
-- A login with nothing elsewhere is deleted; Apple and Google sign-in make a new one the next time, so no other app
-- loses anything. Deleting from auth.users directly is supported ("You may delete users directly",
-- https://supabase.com/docs/guides/auth/managing-user-data#deleting-users); the etftogo tables' foreign keys cascade.
--
-- Returns 'deleted' or 'kept'. Called by etftogo-delete-account as the account itself (it answers for auth.uid()).

create or replace function public.etftogo_delete_login()
returns text
language plpgsql
security definer
set search_path = ''
as $$
declare
    uid uuid := auth.uid();
    col record;
    used boolean;
    probe text;
begin
    if uid is null then
        raise exception 'not signed in' using errcode = '28000';
    end if;
    if exists (select 1 from storage.objects o where o.owner = uid or o.owner_id = uid::text) then
        return 'kept';
    end if;
    for col in
        select n.nspname as sch, c.relname as tbl, a.attname as att, a.atttypid = 'uuid'::regtype as is_uuid
        from pg_catalog.pg_attribute a
        join pg_catalog.pg_class c on c.oid = a.attrelid
        join pg_catalog.pg_namespace n on n.oid = c.relnamespace
        where c.relkind in ('r', 'p')
          and a.attnum > 0
          and not a.attisdropped
          and n.nspname not in ('etftogo', 'auth', 'storage', 'realtime', 'cron', 'net', 'vault', 'supabase_migrations',
                                'pg_catalog', 'information_schema', 'extensions', 'pgsodium', 'graphql', 'graphql_public')
          and n.nspname not like 'pg\_%'
          and (
              exists (select 1 from pg_catalog.pg_constraint k
                      where k.conrelid = c.oid and k.contype = 'f'
                        and k.confrelid = 'auth.users'::regclass and a.attnum = any (k.conkey))
              or (a.atttypid in ('uuid'::regtype, 'text'::regtype, 'character varying'::regtype, 'bpchar'::regtype)
                  and a.attname ~* '(user|owner|account|member|uid|author|creator|created_by|profile|player)')
          )
    loop
        -- A uuid column is compared as a uuid (its index can answer); a text one case-insensitively.
        if col.is_uuid then
            probe := format('select exists (select 1 from %I.%I where %I = $1)', col.sch, col.tbl, col.att);
        else
            probe := format('select exists (select 1 from %I.%I where lower(btrim(%I::text)) = $2)', col.sch, col.tbl, col.att);
        end if;
        execute probe into used using uid, lower(uid::text);
        if used then
            return 'kept';
        end if;
    end loop;
    delete from auth.users where id = uid;
    return 'deleted';
end;
$$;

revoke all on function public.etftogo_delete_login() from public, anon;
grant execute on function public.etftogo_delete_login() to authenticated;

-- Check after applying (as the owner, in the SQL editor; reads only):
--   select count(*) filter (where kept) as kept, count(*) filter (where not kept) as would_delete from (… ) — see
--   PRODUCTION_CHECKLIST.md「刪帳號連登入紀錄（2026-12-17）」.
