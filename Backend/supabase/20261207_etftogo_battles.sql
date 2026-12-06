-- 存股獸 卡牌對戰 (docs/superpowers/specs/2026-12-04-card-battle-and-rebrand-design.md §5.1–5.2; the interface is
-- docs/superpowers/plans/2026-12-06-battle-training-daily-contract.md §B, and its table and function names, tokens and
-- JSON shapes are copied from there word for word).
--
-- Applies after 20261204_etftogo_cloud_sync.sql: it reads etftogo.user_data (the cloud copy the server checks a deck
-- against) and replaces public.etftogo_delete_account() so that deleting the account also deletes the nickname and
-- every battle. Safe to run again: tables and indexes are `if not exists`, functions `create or replace`, policies are
-- dropped and made again, and the nickname words are inserted with `on conflict do nothing`.
--
-- Same rules as the cloud-sync file:
--   * everything sits in the schema `etftogo`, which the API does not expose and which grants nothing to anon or
--     authenticated; row level security is on with read-only policies as a second lock;
--   * the app reaches it only through the `public.etftogo_battle_*` functions below (called by the Edge Function
--     `etftogo-battle` as the signed-in user), each answering for auth.uid() alone;
--   * seeds and challenge codes are made here, with pgcrypto's gen_random_bytes, so no phone can pick them;
--   * a battle object never carries an account id, an e-mail address or anything from the records.
--
-- Errors: `raise exception '<token>'` with only the token as the message (the Edge Function turns it into Chinese).
-- Two outcomes are RETURNED as {"error": "<token>"} instead of raised, because they must keep a write that an
-- exception would roll back: code_not_found after recording the try in etftogo.code_tries (the 20-an-hour limit), and
-- code_expired after marking the battle expired. The Edge Function treats both forms the same way.
--
-- NOT APPLIED YET：使用者同意後才能套用（會改動共用的正式專案）。Order and commands: Backend/supabase/PRODUCTION_CHECKLIST.md.

create schema if not exists etftogo;
revoke all on schema etftogo from public, anon, authenticated;
-- Supabase keeps pgcrypto in `extensions`; this is a no-op there.
create extension if not exists pgcrypto with schema extensions;

-- ---------------------------------------------------------------------------------------------------------------------
-- Tables (contract §B.2)
-- ---------------------------------------------------------------------------------------------------------------------

create table if not exists etftogo.players (
    user_id    uuid primary key references auth.users (id) on delete cascade,
    nickname   text not null check (char_length(nickname) between 2 and 10),
    updated_at timestamptz not null default now()
);

create table if not exists etftogo.battles (
    id              uuid primary key default gen_random_uuid(),
    code            text not null check (code ~ '^[0-9]{6}$'),
    challenger      uuid not null references auth.users (id) on delete cascade,
    opponent        uuid references auth.users (id) on delete cascade,
    challenger_name text not null,
    opponent_name   text,
    -- {"a":[5 張]}，應戰後 {"a":[…],"b":[…]}，都是 §A.17 的標準形。
    decks           jsonb not null,
    seed            text check (seed is null or seed ~ '^[0-9a-f]{16}$'),
    status          text not null default 'waiting' check (status in ('waiting', 'done', 'expired')),
    created_at      timestamptz not null default now(),
    expires_at      timestamptz not null default now() + interval '7 days',
    accepted_at     timestamptz,
    constraint decks_size check (pg_column_size(decks) <= 8000),
    constraint done_is_complete check (status <> 'done' or (opponent is not null and opponent_name is not null
        and seed is not null and accepted_at is not null and decks ? 'b'))
);
-- A code is unique only among the challenges still waiting: once accepted or expired it may come round again.
create unique index if not exists battles_waiting_code on etftogo.battles (code) where status = 'waiting';
create index if not exists battles_challenger on etftogo.battles (challenger);
create index if not exists battles_opponent on etftogo.battles (opponent);
create index if not exists battles_waiting_expiry on etftogo.battles (expires_at) where status = 'waiting';

-- 查不到的挑戰碼，每個帳號一小時最多 20 次。
create table if not exists etftogo.code_tries (
    user_id  uuid not null references auth.users (id) on delete cascade,
    tried_at timestamptz not null default now()
);
create index if not exists code_tries_user on etftogo.code_tries (user_id, tried_at);

-- 暱稱過濾字詞；字已經是 nickname_key 的形式（§C.2）。
create table if not exists etftogo.nickname_words (
    word  text primary key,
    exact boolean not null default false
);

alter table etftogo.players enable row level security;
alter table etftogo.battles enable row level security;
alter table etftogo.code_tries enable row level security;
alter table etftogo.nickname_words enable row level security;
revoke all on etftogo.players, etftogo.battles, etftogo.code_tries, etftogo.nickname_words from public, anon, authenticated;

-- Read-only policies as a second lock (the schema is not exposed, so nothing reaches them today): the two players of a
-- battle, and the player's own nickname. Nothing may insert, update or delete except the functions below.
drop policy if exists battles_read_own on etftogo.battles;
create policy battles_read_own on etftogo.battles for select to authenticated
    using ((select auth.uid()) in (challenger, opponent));
drop policy if exists players_read_own on etftogo.players;
create policy players_read_own on etftogo.players for select to authenticated
    using (user_id = (select auth.uid()));

-- The first word list, contract §C.2 as written (81 contains + 7 exact). The app's own copy,
-- App/Battle/nickname-blocklist.json (read by NicknameRules), holds the same words: a change to one is made to both.
-- The Edge Function keeps no copy; this table is the only server-side list.
-- contains: blocked anywhere in the key; exact: blocked only as the whole key.
insert into etftogo.nickname_words (word, exact) values
    ('幹你', false), ('幹妳', false), ('幹他', false), ('幹她', false), ('幹林', false), ('幹拎', false), ('幹恁', false),
    ('靠北', false), ('靠杯', false), ('靠背', false), ('靠夭', false), ('機掰', false), ('雞掰', false), ('機八', false),
    ('雞八', false), ('雞巴', false), ('機巴', false), ('懶叫', false), ('卵叫', false), ('王八', false), ('白癡', false),
    ('白痴', false), ('智障', false), ('腦殘', false), ('低能', false), ('他媽', false), ('你媽', false), ('妳媽', false),
    ('媽的', false), ('三小', false), ('操你', false), ('肏', false), ('屌', false), ('賤人', false), ('賤貨', false),
    ('婊', false), ('妓女', false), ('去死', false), ('屁眼', false), ('屄', false), ('北七', false), ('垃圾', false),
    ('廢物', false), ('畜生', false), ('畜牲', false), ('死全家', false), ('傻逼', false), ('草泥馬', false), ('尼瑪', false),
    ('你娘', false), ('恁娘', false), ('支那', false), ('官方', false), ('客服', false), ('管理員', false),
    ('admin', false), ('official', false), ('moderator', false), ('fuck', false), ('fuk', false), ('fck', false),
    ('shit', false), ('bitch', false), ('cunt', false), ('dick', false), ('pussy', false), ('asshole', false),
    ('bastard', false), ('nigger', false), ('nigga', false), ('faggot', false), ('retard', false), ('whore', false),
    ('slut', false), ('porn', false), ('rape', false), ('nazi', false), ('hitler', false), ('wtf', false), ('stfu', false),
    ('kys', false),
    ('幹', true), ('靠', true), ('操', true), ('87', true), ('存股獸', true), ('系統', true), ('system', true)
on conflict do nothing;

-- ---------------------------------------------------------------------------------------------------------------------
-- Helpers in `etftogo` (contract §B.3): no search path, every name in full, callable only by their owner (the public
-- functions below run as that owner).
-- ---------------------------------------------------------------------------------------------------------------------

-- §C.2 正規化, code point by code point: U+3000, U+00A0 and U+2000–U+200A become a space; U+FF01–U+FF5E become their
-- half-width ASCII (minus 0xFEE0); then spaces (U+0020 only) are trimmed at both ends and runs of them become one.
-- Nothing else changes (no NFC).
create or replace function etftogo.nickname_fold(raw text)
returns text
language plpgsql
immutable
set search_path = ''
as $$
declare
    mapped text := '';
    ch text;
    cp integer;
begin
    if raw is null then
        return null;
    end if;
    for i in 1 .. char_length(raw) loop
        ch := substr(raw, i, 1);
        cp := ascii(ch);
        if cp = 12288 or cp = 160 or cp between 8192 and 8202 then
            ch := ' ';
        elsif cp between 65281 and 65374 then
            ch := chr(cp - 65248);
        end if;
        mapped := mapped || ch;
    end loop;
    return regexp_replace(btrim(mapped, ' '), ' {2,}', ' ', 'g');
end;
$$;

-- §C.2 比對鍵: only A–Z lowered (never by locale); the other printable ASCII that is not a letter or a digit
-- (U+0020–002F, 003A–0040, 005B–0060, 007B–007E) and U+00B7 removed. chr(92) is the backslash.
create or replace function etftogo.nickname_key(folded text)
returns text
language sql
immutable
set search_path = ''
as $$
    select translate(
        translate(folded, 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz'),
        ' !"#$%&''()*+,-./:;<=>?@[' || chr(92) || ']^_`{|}~' || chr(183),
        '');
$$;

-- What is wrong with a nickname once folded, in §C.2's order: a character that may not be used, then the length (2–10
-- code points, as char_length counts and as the app's unicodeScalars.count), then the word list. Null when it is fine.
create or replace function etftogo.nickname_problem(raw text)
returns text
language plpgsql
stable
set search_path = ''
as $$
declare
    folded text := etftogo.nickname_fold(raw);
    folded_key text;
    cp integer;
begin
    if folded is null then
        return 'nickname_length';
    end if;
    for i in 1 .. char_length(folded) loop
        cp := ascii(substr(folded, i, 1));
        -- U+0000–001F, U+007F–009F, U+00AD, U+200B–200F, U+2028–202F, U+205F–206F, U+FEFF, U+FFF0–FFFF
        if cp <= 31 or cp between 127 and 159 or cp = 173 or cp between 8203 and 8207 or cp between 8232 and 8239
           or cp between 8287 and 8303 or cp = 65279 or cp between 65520 and 65535 then
            return 'nickname_chars';
        end if;
    end loop;
    if char_length(folded) not between 2 and 10 then
        return 'nickname_length';
    end if;
    folded_key := etftogo.nickname_key(folded);
    if exists (
        select 1 from etftogo.nickname_words w
        where (not w.exact and strpos(folded_key, w.word) > 0) or (w.exact and folded_key = w.word)
    ) then
        return 'nickname_blocked';
    end if;
    return null;
end;
$$;

-- What training a card up to `level` costs in all: 5 × L × (L − 1) / 2 (Training.totalCost, 225 at level 10).
create or replace function etftogo.deck_cost(level integer)
returns integer
language sql
immutable
set search_path = ''
as $$
    select 5 * level * (level - 1) / 2;
$$;

-- §B.5: a deck's shape, then the player's own cloud copy (payload.records.game): every card collected, no level above
-- the card's trained level there, and the deck's training cost within the points earned. Raises the first problem;
-- returns the deck in its standard form (sorted by order, alloc with its four keys, lv10 only when set).
create or replace function etftogo.check_deck(uid uuid, deck jsonb)
returns jsonb
language plpgsql
stable
set search_path = ''
as $$
declare
    card jsonb;
    alloc jsonb;
    lv10 jsonb;
    card_level integer;
    game jsonb;
    cloud_level numeric;
    earned numeric;
    cost integer := 0;
begin
    -- 1. Shape. jsonb_typeof and the patterns come before any cast, so a cast never fails on what a phone sent.
    if deck is null or jsonb_typeof(deck) is distinct from 'array' or jsonb_array_length(deck) <> 5 then
        raise exception 'deck_shape';
    end if;
    for card in select e.value from jsonb_array_elements(deck) as e loop
        if jsonb_typeof(card) is distinct from 'object' then
            raise exception 'deck_shape';
        end if;
        if exists (
            select 1 from jsonb_object_keys(card) as k(key_name)
            where k.key_name not in ('code', 'order', 'series', 'level', 'alloc', 'lv10')
        ) then
            raise exception 'deck_shape';
        end if;
        if jsonb_typeof(card -> 'code') is distinct from 'string'
           or not coalesce((card ->> 'code') ~ '^[0-9]{4,6}[A-Z]?$', false) then
            raise exception 'deck_shape';
        end if;
        if jsonb_typeof(card -> 'order') is distinct from 'number'
           or not coalesce((card ->> 'order') ~ '^[1-5]$', false) then
            raise exception 'deck_shape';
        end if;
        if jsonb_typeof(card -> 'series') is distinct from 'string'
           or not coalesce((card ->> 'series') in ('marketCap', 'highDividend', 'bond', 'theme'), false) then
            raise exception 'deck_shape';
        end if;
        if jsonb_typeof(card -> 'level') is distinct from 'number'
           or not coalesce((card ->> 'level') ~ '^([1-9]|10)$', false) then
            raise exception 'deck_shape';
        end if;
        card_level := (card ->> 'level')::integer;

        alloc := card -> 'alloc';
        if jsonb_typeof(alloc) is distinct from 'object' then
            raise exception 'deck_shape';
        end if;
        if (select array_agg(k.key_name order by k.key_name collate "C") from jsonb_object_keys(alloc) as k(key_name))
           is distinct from array['atk', 'def', 'hp', 'spd'] then
            raise exception 'deck_shape';
        end if;
        if exists (
            select 1 from jsonb_each(alloc) as s(stat_name, stat_value)
            where jsonb_typeof(s.stat_value) is distinct from 'number'
               or not coalesce((s.stat_value #>> '{}') ~ '^[0-9]$', false)
        ) then
            raise exception 'deck_shape';
        end if;
        if (alloc ->> 'atk')::integer + (alloc ->> 'def')::integer + (alloc ->> 'hp')::integer
           + (alloc ->> 'spd')::integer > card_level - 1 then
            raise exception 'deck_shape';
        end if;

        lv10 := card -> 'lv10';
        if lv10 is not null and jsonb_typeof(lv10) <> 'null' then
            if jsonb_typeof(lv10) <> 'string' or (lv10 #>> '{}') not in ('move', 'boost') or card_level <> 10 then
                raise exception 'deck_shape';
            end if;
        end if;
    end loop;
    -- Five different codes, and five different orders (each 1–5, so exactly 1…5).
    if (select count(distinct e.value ->> 'code') from jsonb_array_elements(deck) as e) <> 5
       or (select count(distinct e.value ->> 'order') from jsonb_array_elements(deck) as e) <> 5 then
        raise exception 'deck_shape';
    end if;

    -- 2. The player's own cloud copy, as the app last synced it.
    select d.payload -> 'records' -> 'game' into game from etftogo.user_data d where d.user_id = uid;
    if game is null or jsonb_typeof(game) <> 'object' then
        raise exception 'no_cloud_copy';
    end if;
    for card in select e.value from jsonb_array_elements(deck) as e order by (e.value ->> 'order')::integer loop
        if not coalesce((game -> 'collected') ? (card ->> 'code'), false) then
            raise exception 'card_not_collected';
        end if;
    end loop;
    for card in select e.value from jsonb_array_elements(deck) as e order by (e.value ->> 'order')::integer loop
        -- The card's level in the cloud; a card never trained has none and is level 1.
        cloud_level := case
            when jsonb_typeof(game -> 'cardTraining' -> (card ->> 'code') -> 'level') = 'number'
                then (game -> 'cardTraining' -> (card ->> 'code') ->> 'level')::numeric
            else 1
        end;
        if (card ->> 'level')::integer > cloud_level then
            raise exception 'level_too_high';
        end if;
        cost := cost + etftogo.deck_cost((card ->> 'level')::integer);
    end loop;
    select coalesce(sum((l.entry_points #>> '{}')::numeric), 0) into earned
    from jsonb_each(case when jsonb_typeof(game -> 'trainingLedger') = 'object' then game -> 'trainingLedger' else '{}'::jsonb end)
        as l(entry_key, entry_points)
    where jsonb_typeof(l.entry_points) = 'number';
    if cost > earned then
        raise exception 'not_enough_points';
    end if;

    -- 3. The standard form (§A.17).
    return (
        select jsonb_agg(
            jsonb_build_object(
                'code', e.value ->> 'code',
                'order', (e.value ->> 'order')::integer,
                'series', e.value ->> 'series',
                'level', (e.value ->> 'level')::integer,
                'alloc', jsonb_build_object(
                    'atk', (e.value -> 'alloc' ->> 'atk')::integer,
                    'def', (e.value -> 'alloc' ->> 'def')::integer,
                    'hp', (e.value -> 'alloc' ->> 'hp')::integer,
                    'spd', (e.value -> 'alloc' ->> 'spd')::integer))
            || case when jsonb_typeof(e.value -> 'lv10') = 'string'
                    then jsonb_build_object('lv10', e.value ->> 'lv10') else '{}'::jsonb end
            order by (e.value ->> 'order')::integer)
        from jsonb_array_elements(deck) as e
    );
end;
$$;

-- 2026-12-06T04:00:00Z: what the app's JSONDecoder (.iso8601) reads.
create or replace function etftogo.iso(ts timestamptz)
returns text
language sql
stable
set search_path = ''
as $$
    select to_char(ts at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"');
$$;

-- §B.6: a battle as `viewer` sees it. Until it is done, the opponent, deck b, the seed and accepted_at are JSON null.
-- Never an account id, an e-mail address or anything from the records.
create or replace function etftogo.battle_json(b etftogo.battles, viewer uuid)
returns jsonb
language sql
stable
set search_path = ''
as $$
    select jsonb_build_object(
        'id', b.id::text,
        'code', b.code,
        'status', b.status,
        'side', case when b.challenger = viewer then 'a' else 'b' end,
        'challenger', b.challenger_name,
        'opponent', case when b.status = 'done' then b.opponent_name end,
        'deck_a', b.decks -> 'a',
        'deck_b', case when b.status = 'done' then b.decks -> 'b' end,
        'seed', case when b.status = 'done' then b.seed end,
        'created_at', etftogo.iso(b.created_at),
        'expires_at', etftogo.iso(b.expires_at),
        'accepted_at', case when b.status = 'done' then etftogo.iso(b.accepted_at) end
    );
$$;

-- §B.7: waiting challenges past their 7 days become expired; expired ones go 30 days after that, every battle a year
-- after it was made, and the code tries after a day.
create or replace function etftogo.cleanup_battles()
returns void
language plpgsql
set search_path = ''
as $$
begin
    update etftogo.battles set status = 'expired' where status = 'waiting' and expires_at <= now();
    delete from etftogo.battles where status = 'expired' and expires_at < now() - interval '30 days';
    delete from etftogo.battles where created_at < now() - interval '365 days';
    delete from etftogo.code_tries where tried_at < now() - interval '1 day';
end;
$$;

-- The codes this account looked up and did not find in the last hour (peek and accept stop at 20).
create or replace function etftogo.recent_tries(uid uuid)
returns integer
language sql
stable
set search_path = ''
as $$
    select count(*)::integer from etftogo.code_tries t where t.user_id = uid and t.tried_at > now() - interval '1 hour';
$$;

-- No waiting challenge has this code (peek and accept, step 3): used within 30 days, expired within 30 days, or
-- not found at all, which is counted against the hourly limit. Returns the token; the caller returns it as
-- {"error": …} so the counted try is kept.
create or replace function etftogo.code_miss(uid uuid, battle_code text)
returns text
language plpgsql
set search_path = ''
as $$
begin
    if exists (
        select 1 from etftogo.battles t
        where t.code = battle_code and t.status = 'done' and coalesce(t.accepted_at, t.created_at) > now() - interval '30 days'
    ) then
        return 'code_used';
    end if;
    if exists (
        select 1 from etftogo.battles t
        where t.code = battle_code and t.status = 'expired' and t.expires_at > now() - interval '30 days'
    ) then
        return 'code_expired';
    end if;
    insert into etftogo.code_tries (user_id) values (uid);
    return 'code_not_found';
end;
$$;

revoke all on function etftogo.nickname_fold(text) from public, anon, authenticated;
revoke all on function etftogo.nickname_key(text) from public, anon, authenticated;
revoke all on function etftogo.nickname_problem(text) from public, anon, authenticated;
revoke all on function etftogo.deck_cost(integer) from public, anon, authenticated;
revoke all on function etftogo.check_deck(uuid, jsonb) from public, anon, authenticated;
revoke all on function etftogo.iso(timestamptz) from public, anon, authenticated;
revoke all on function etftogo.battle_json(etftogo.battles, uuid) from public, anon, authenticated;
revoke all on function etftogo.cleanup_battles() from public, anon, authenticated;
revoke all on function etftogo.recent_tries(uuid) from public, anon, authenticated;
revoke all on function etftogo.code_miss(uuid, text) from public, anon, authenticated;

-- ---------------------------------------------------------------------------------------------------------------------
-- The functions the Edge Function calls (contract §B.4): security definer, no search path, the signed-in user only.
-- ---------------------------------------------------------------------------------------------------------------------

-- null: the player's nickname (or null). A text: folded, checked (§C.2), saved, and written onto the player's
-- challenges still waiting; returns the nickname as saved.
create or replace function public.etftogo_battle_nickname(new_nickname text default null)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    uid uuid := auth.uid();
    folded text;
    problem text;
    saved_name text;
begin
    if uid is null then
        raise exception 'not_signed_in' using errcode = '28000';
    end if;
    if new_nickname is not null then
        -- The Edge Function sends at most 40 characters; a direct call with a long text stops here before folding.
        if char_length(new_nickname) > 200 then
            raise exception 'nickname_length';
        end if;
        folded := etftogo.nickname_fold(new_nickname);
        problem := etftogo.nickname_problem(folded);
        if problem is not null then
            raise exception '%', problem;
        end if;
        insert into etftogo.players (user_id, nickname, updated_at)
        values (uid, folded, now())
        on conflict (user_id) do update set nickname = excluded.nickname, updated_at = excluded.updated_at;
        update etftogo.battles t set challenger_name = folded where t.challenger = uid and t.status = 'waiting';
    end if;
    select p.nickname into saved_name from etftogo.players p where p.user_id = uid;
    return jsonb_build_object('nickname', saved_name);
end;
$$;

-- 發出挑戰: the deck is checked against the player's cloud copy, then saved under a new 6-digit code (unique among
-- the waiting challenges) that is good for 7 days. At most 10 waiting at once.
create or replace function public.etftogo_battle_issue(deck jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    uid uuid := auth.uid();
    my_name text;
    checked jsonb;
    waiting_count integer;
    random_bytes bytea;
    new_code text;
    created etftogo.battles;
begin
    if uid is null then
        raise exception 'not_signed_in' using errcode = '28000';
    end if;
    perform etftogo.cleanup_battles();
    select p.nickname into my_name from etftogo.players p where p.user_id = uid;
    if my_name is null then
        raise exception 'nickname_required';
    end if;
    checked := etftogo.check_deck(uid, deck);
    select count(*) into waiting_count from etftogo.battles t where t.challenger = uid and t.status = 'waiting';
    if waiting_count >= 10 then
        raise exception 'too_many_waiting';
    end if;
    for attempt in 1 .. 20 loop
        -- Three random bytes (0…16,777,215), the last six digits; the shifts are bracketed because Postgres gives
        -- << and | the same precedence.
        random_bytes := extensions.gen_random_bytes(3);
        new_code := lpad(
            (((get_byte(random_bytes, 0) << 16) | (get_byte(random_bytes, 1) << 8) | get_byte(random_bytes, 2)) % 1000000)::text,
            6, '0');
        insert into etftogo.battles (code, challenger, challenger_name, decks)
        values (new_code, uid, my_name, jsonb_build_object('a', checked))
        on conflict (code) where status = 'waiting' do nothing
        returning * into created;
        exit when found;
    end loop;
    if created.id is null then
        -- Twenty codes in a row already waiting: not a token the app knows, so the Edge Function says 502.
        raise exception 'no_free_code';
    end if;
    return etftogo.battle_json(created, uid);
end;
$$;

-- 輸入挑戰碼: who challenges and the five cards (code and series only, sorted by code, so neither the order nor the
-- levels show) of a waiting, unexpired challenge. A code can only be looked at or accepted, never listed.
create or replace function public.etftogo_battle_peek(battle_code text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    uid uuid := auth.uid();
    waiting etftogo.battles;
begin
    if uid is null then
        raise exception 'not_signed_in' using errcode = '28000';
    end if;
    if battle_code is null or battle_code !~ '^[0-9]{6}$' then
        raise exception 'bad_request';
    end if;
    if etftogo.recent_tries(uid) >= 20 then
        raise exception 'too_many_tries';
    end if;
    select * into waiting from etftogo.battles t where t.code = battle_code and t.status = 'waiting';
    if not found then
        return jsonb_build_object('error', etftogo.code_miss(uid, battle_code));
    end if;
    if waiting.expires_at <= now() then
        update etftogo.battles t set status = 'expired' where t.id = waiting.id;
        return jsonb_build_object('error', 'code_expired');
    end if;
    if waiting.challenger = uid then
        raise exception 'own_challenge';
    end if;
    return jsonb_build_object(
        'code', waiting.code,
        'challenger', waiting.challenger_name,
        'cards', coalesce((
            select jsonb_agg(jsonb_build_object('code', e.value ->> 'code', 'series', e.value ->> 'series')
                             order by (e.value ->> 'code') collate "C")
            from jsonb_array_elements(waiting.decks -> 'a') as e
        ), '[]'::jsonb),
        'expires_at', etftogo.iso(waiting.expires_at)
    );
end;
$$;

-- 應戰: the player's deck is checked like the challenger's, then the battle is done with a seed made here at this
-- moment (neither side can choose it). Both phones replay it from the two decks and the seed.
create or replace function public.etftogo_battle_accept(battle_code text, deck jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    uid uuid := auth.uid();
    my_name text;
    waiting etftogo.battles;
    checked jsonb;
    the_seed text;
begin
    if uid is null then
        raise exception 'not_signed_in' using errcode = '28000';
    end if;
    if battle_code is null or battle_code !~ '^[0-9]{6}$' then
        raise exception 'bad_request';
    end if;
    select p.nickname into my_name from etftogo.players p where p.user_id = uid;
    if my_name is null then
        raise exception 'nickname_required';
    end if;
    if etftogo.recent_tries(uid) >= 20 then
        raise exception 'too_many_tries';
    end if;
    -- Locked, so two players accepting the same code at once cannot both win it: the second finds it done.
    select * into waiting from etftogo.battles t where t.code = battle_code and t.status = 'waiting' for update;
    if not found then
        return jsonb_build_object('error', etftogo.code_miss(uid, battle_code));
    end if;
    if waiting.expires_at <= now() then
        update etftogo.battles t set status = 'expired' where t.id = waiting.id;
        return jsonb_build_object('error', 'code_expired');
    end if;
    if waiting.challenger = uid then
        raise exception 'own_challenge';
    end if;
    checked := etftogo.check_deck(uid, deck);
    the_seed := encode(extensions.gen_random_bytes(8), 'hex');
    update etftogo.battles t
    set opponent = uid,
        opponent_name = my_name,
        decks = t.decks || jsonb_build_object('b', checked),
        seed = the_seed,
        status = 'done',
        accepted_at = now()
    where t.id = waiting.id
    returning * into waiting;
    return etftogo.battle_json(waiting, uid);
end;
$$;

-- The player's battles (sent or accepted), newest first, at most 50; [] when there are none.
create or replace function public.etftogo_battle_list()
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    uid uuid := auth.uid();
begin
    if uid is null then
        raise exception 'not_signed_in' using errcode = '28000';
    end if;
    perform etftogo.cleanup_battles();
    return coalesce((
        select jsonb_agg(mine.battle order by mine.sort_at desc)
        from (
            select etftogo.battle_json(t, uid) as battle, coalesce(t.accepted_at, t.created_at) as sort_at
            from etftogo.battles t
            where uid in (t.challenger, t.opponent)
            order by coalesce(t.accepted_at, t.created_at) desc
            limit 50
        ) as mine
    ), '[]'::jsonb);
end;
$$;

-- One battle of the player's; battle_not_found otherwise (whether it does not exist or is someone else's).
create or replace function public.etftogo_battle_get(battle_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    uid uuid := auth.uid();
    found_battle etftogo.battles;
begin
    if uid is null then
        raise exception 'not_signed_in' using errcode = '28000';
    end if;
    select * into found_battle from etftogo.battles t where t.id = battle_id and uid in (t.challenger, t.opponent);
    if not found then
        raise exception 'battle_not_found';
    end if;
    return etftogo.battle_json(found_battle, uid);
end;
$$;

-- 刪除帳號 (contract §B.8): what 20261204_etftogo_cloud_sync.sql deletes, and now the player's nickname, every battle
-- they sent or accepted, and their code tries. A battle the other player already replayed stays on that player's
-- phone (it is their record); the server copy goes. The auth.users row is still NOT deleted: the login accounts of
-- this project are shared with the studio's other apps (see the cloud-sync file). Same signature, rights and 28000
-- check as before. etftogo.ai_subscription_usage (20261210_etftogo_ai_usage.sql) is deliberately NOT deleted, here as
-- in the other two versions: it holds no account id, and keeping it is what stops a deleted and re-made account from
-- starting the month's AI uses over.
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
    delete from etftogo.battles where challenger = uid or opponent = uid;
    delete from etftogo.players where user_id = uid;
    delete from etftogo.code_tries where user_id = uid;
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

revoke all on function public.etftogo_battle_nickname(text) from public, anon;
revoke all on function public.etftogo_battle_issue(jsonb) from public, anon;
revoke all on function public.etftogo_battle_peek(text) from public, anon;
revoke all on function public.etftogo_battle_accept(text, jsonb) from public, anon;
revoke all on function public.etftogo_battle_list() from public, anon;
revoke all on function public.etftogo_battle_get(uuid) from public, anon;
revoke all on function public.etftogo_delete_account() from public, anon;
grant execute on function public.etftogo_battle_nickname(text) to authenticated;
grant execute on function public.etftogo_battle_issue(jsonb) to authenticated;
grant execute on function public.etftogo_battle_peek(text) to authenticated;
grant execute on function public.etftogo_battle_accept(text, jsonb) to authenticated;
grant execute on function public.etftogo_battle_list() to authenticated;
grant execute on function public.etftogo_battle_get(uuid) to authenticated;
grant execute on function public.etftogo_delete_account() to authenticated;

-- Daily clean-up without anyone opening the app (needs the pg_cron extension; the user decides whether to turn it on):
-- select cron.schedule('etftogo-battles-cleanup', '17 3 * * *', $$select etftogo.cleanup_battles()$$);
