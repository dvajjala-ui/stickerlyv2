-- Likes across phones, and like counts (owner, 23 Dec 2026).
--
-- A person's phones share one sync account: an opaque id with no name, email, device id or address. Each phone signs in
-- to Supabase anonymously, and only after its owner turns sync on. The first phone makes the account; another phone
-- joins it with the sync code. A sync account is separate from a creator account, so likes never point at uploads.
--
--  1. sync_accounts / sync_phones. The account goes with its last phone, and everything it holds goes with the account.
--  2. The sync code: 25 random characters (125 bits), made here, returned once and stored only as a hash. It can be
--     renewed (the old one stops at once) or turned off. Ten tries an hour per signed-in phone.
--  3. sticker_likes: one like per account per published sticker. No role can read it: a phone gets its own list from
--     my_likes(), and everyone gets totals from sticker_like_counts(ids). sticker_unlikes remembers what was unliked,
--     so an older like from a phone that was offline does not bring it back.
--
-- Phones send how long ago a change happened, not the time, so a wrong clock cannot win or date a like in the future.

create table public.sync_accounts (
  id uuid primary key default gen_random_uuid(),
  code_hash text unique check (code_hash ~ '^[0-9a-f]{64}$'),
  code_made_at timestamptz,
  like_day date not null default current_date,
  like_changes int not null default 0,          -- changes sent on like_day, for the daily limit
  created_at timestamptz not null default now(),
  check ((code_hash is null) = (code_made_at is null))
);

create table public.sync_phones (
  user_id uuid primary key references auth.users(id) on delete cascade,
  account_id uuid not null references public.sync_accounts(id) on delete cascade,
  joined_at timestamptz not null default now()
);
create index sync_phones_account on public.sync_phones(account_id);

create table public.sync_tries (
  user_id uuid primary key references auth.users(id) on delete cascade,
  since timestamptz not null default now(),
  tries int not null default 0
);

create table public.sticker_likes (
  sticker_id uuid not null references public.stickers(id) on delete cascade,
  account_id uuid not null references public.sync_accounts(id) on delete cascade,
  created_at timestamptz not null default now(),   -- when it was last liked
  primary key (sticker_id, account_id)
);
create index sticker_likes_account on public.sticker_likes(account_id);

create table public.sticker_unlikes (
  account_id uuid not null references public.sync_accounts(id) on delete cascade,
  sticker_id uuid not null references public.stickers(id) on delete cascade,
  changed_at timestamptz not null,
  primary key (account_id, sticker_id)
);
create index sticker_unlikes_sticker on public.sticker_unlikes(sticker_id);

alter table public.sync_accounts enable row level security;
alter table public.sync_phones enable row level security;
alter table public.sync_tries enable row level security;
alter table public.sticker_likes enable row level security;
alter table public.sticker_unlikes enable row level security;
-- No policies and no grants: only the functions below read or write these.
revoke all on public.sync_accounts, public.sync_phones, public.sync_tries, public.sticker_likes, public.sticker_unlikes
  from public, anon, authenticated, service_role;

-- ---------------------------------------------------------------- the account
create function public.sync_account() returns uuid
language sql stable security definer set search_path = '' as $$
  select account_id from public.sync_phones where user_id = auth.uid()
$$;
revoke all on function public.sync_account() from public, anon, authenticated, service_role;

create function public.sync_phone_left() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  delete from public.sync_accounts a where a.id = old.account_id
    and not exists (select 1 from public.sync_phones p where p.account_id = a.id);
  return null;
end $$;
revoke all on function public.sync_phone_left() from public, anon, authenticated, service_role;
create trigger sync_phones_left after delete on public.sync_phones
  for each row execute function public.sync_phone_left();

-- What a phone needs to know. {"on": false} when it is in no account (its data was deleted from another phone).
create function public.sync_state() returns jsonb
language sql stable security definer set search_path = '' as $$
  select coalesce((
    select jsonb_build_object('on', true, 'account', a.id, 'code_made_at', a.code_made_at,
      'phones', (select count(*) from public.sync_phones p where p.account_id = a.id))
    from public.sync_accounts a where a.id = public.sync_account()), jsonb_build_object('on', false))
$$;

create function public.start_sync() returns void
language plpgsql security definer set search_path = '' as $$
declare
  acc uuid;
begin
  if auth.uid() is null or public.is_admin() then raise exception 'sync account required'; end if;
  perform pg_advisory_xact_lock(hashtextextended(auth.uid()::text, 1));   -- a repeated tap makes one account
  if public.sync_account() is not null then return; end if;
  insert into public.sync_accounts default values returning id into acc;
  insert into public.sync_phones(user_id, account_id) values (auth.uid(), acc);
end $$;

-- ---------------------------------------------------------------- the sync code
-- Returns the code this once. The alphabet has no I, L, O or U, so it can be read aloud and typed.
create function public.renew_sync_code() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  acc uuid := public.sync_account();
  alphabet constant text := '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
  -- gen_random_uuid() is Postgres' strong random source: 122 random bits each.
  noise bytea := sha256(convert_to(gen_random_uuid()::text || gen_random_uuid()::text, 'UTF8'));
  code text := '';
  made timestamptz;
begin
  if acc is null then raise exception 'sync is off'; end if;
  for i in 0..24 loop
    code := code || substr(alphabet, get_byte(noise, i) % 32 + 1, 1);
  end loop;
  update public.sync_accounts set code_hash = encode(sha256(convert_to(code, 'UTF8')), 'hex'), code_made_at = clock_timestamp()
   where id = acc returning code_made_at into made;
  return jsonb_build_object('code', code, 'code_made_at', made);
end $$;

create function public.stop_sync_code() returns void
language sql security definer set search_path = '' as $$
  update public.sync_accounts set code_hash = null, code_made_at = null where id = public.sync_account()
$$;

-- 'joined', 'wrong', 'wait' (ten tries this hour), 'full' (ten phones) or 'already' (in another account: leave first).
-- An answer, not an exception, because an exception would also undo the count of tries.
create function public.join_sync(p_code text) returns text
language plpgsql security definer set search_path = '' as $$
declare
  acc uuid;
  current_acc uuid;
  used int;
begin
  if auth.uid() is null or public.is_admin() then raise exception 'sync account required'; end if;
  insert into public.sync_tries as t (user_id, tries) values (auth.uid(), 1)
    on conflict (user_id) do update set
      tries = case when t.since < now() - interval '1 hour' then 1 else t.tries + 1 end,
      since = case when t.since < now() - interval '1 hour' then now() else t.since end
    returning tries into used;
  if used > 10 then return 'wait'; end if;
  if p_code is null or p_code !~ '^[0-9A-HJKMNP-TV-Z]{25}$' then return 'wrong'; end if;
  select id into acc from public.sync_accounts
   where code_hash = encode(sha256(convert_to(p_code, 'UTF8')), 'hex') for update;
  if acc is null then return 'wrong'; end if;
  current_acc := public.sync_account();
  if current_acc = acc then return 'joined'; end if;   -- the answer to an earlier try got lost
  if current_acc is not null then return 'already'; end if;
  if (select count(*) from public.sync_phones where account_id = acc) >= 10 then return 'full'; end if;
  insert into public.sync_phones(user_id, account_id) values (auth.uid(), acc);
  return 'joined';
end $$;

-- This phone stops; the account goes with its last phone.
create function public.leave_sync() returns void
language plpgsql security definer set search_path = '' as $$
begin
  -- One at a time, so that two phones leaving together do not each see the other and keep the account.
  perform 1 from public.sync_accounts where id = public.sync_account() for update;
  delete from public.sync_phones where user_id = auth.uid();
end $$;

create function public.delete_synced_data() returns void
language sql security definer set search_path = '' as $$
  delete from public.sync_accounts where id = public.sync_account()
$$;

-- ---------------------------------------------------------------- likes
-- [{"id": sticker, "liked": true, "age": milliseconds since the change}], at most 200 a call and 5,000 a day.
-- The last change wins, whichever phone sends first. p_first is a phone's first merge: its likes are kept even where
-- the account unliked the sticker later, so joining never loses a like.
create function public.set_sticker_likes(p_changes jsonb, p_first boolean default false) returns void
language plpgsql security definer set search_path = '' as $$
declare
  acc uuid := public.sync_account();
  c record;
  sent int;
begin
  if acc is null then raise exception 'sync is off'; end if;
  if jsonb_typeof(p_changes) is distinct from 'array' or jsonb_array_length(p_changes) > 200 then
    raise exception 'bad likes';
  end if;
  -- Also the lock that keeps one account's phones in turn.
  update public.sync_accounts set
    like_changes = case when like_day = current_date then like_changes else 0 end + jsonb_array_length(p_changes),
    like_day = current_date
   where id = acc returning like_changes into sent;
  if sent > 5000 then raise exception 'daily like limit'; end if;

  for c in
    select s.id, s.status = 'published' as live, (x.e->>'liked')::boolean as liked,
           now() - make_interval(secs => least(greatest(coalesce((x.e->>'age')::double precision, 0), 0), 3e11) / 1000) as at
      from jsonb_array_elements(p_changes) with ordinality x(e, n)
      join public.stickers s on s.id = (x.e->>'id')::uuid
     order by x.n
  loop
    if c.liked then
      if c.live and (p_first or not exists (select 1 from public.sticker_unlikes u
          where u.account_id = acc and u.sticker_id = c.id and u.changed_at > c.at)) then
        insert into public.sticker_likes as l (sticker_id, account_id, created_at) values (c.id, acc, c.at)
          on conflict (sticker_id, account_id) do update set created_at = greatest(l.created_at, excluded.created_at);
        delete from public.sticker_unlikes where account_id = acc and sticker_id = c.id;
      end if;
    elsif not exists (select 1 from public.sticker_likes l
        where l.account_id = acc and l.sticker_id = c.id and l.created_at > c.at) then
      delete from public.sticker_likes where account_id = acc and sticker_id = c.id;
      insert into public.sticker_unlikes as u (account_id, sticker_id, changed_at) values (acc, c.id, c.at)
        on conflict (account_id, sticker_id) do update set changed_at = greatest(u.changed_at, excluded.changed_at);
    end if;
  end loop;
  delete from public.sticker_unlikes where account_id = acc and changed_at < now() - interval '1 year';
end $$;

-- The caller's own list, as one value because the API cuts a table result at 1,000 rows. A sticker missing from both
-- lists was not unliked: it may only be unpublished for now.
create function public.my_likes() returns jsonb
language sql stable security definer set search_path = '' as $$
  select jsonb_build_object(
    'liked', coalesce((
      select jsonb_agg(jsonb_build_object('id', s.id, 'sha256', s.sha256, 'rating', s.rating,
               'age', floor(extract(epoch from (now() - l.created_at)) * 1000)::bigint) order by l.created_at desc)
        from public.sticker_likes l join public.stickers s on s.id = l.sticker_id
       where l.account_id = public.sync_account() and s.status = 'published'), '[]'::jsonb),
    'unliked', coalesce((
      select jsonb_agg(jsonb_build_object('id', s.id, 'sha256', s.sha256, 'rating', s.rating))
        from public.sticker_unlikes u join public.stickers s on s.id = u.sticker_id
       where u.account_id = public.sync_account()), '[]'::jsonb))
$$;

-- Totals for everyone, published stickers only, at most 200 ids a call. A sticker nobody liked has no row.
create function public.sticker_like_counts(ids uuid[]) returns table(sticker_id uuid, likes int)
language sql stable security definer set search_path = '' as $$
  select l.sticker_id, count(*)::int
    from public.sticker_likes l
    join public.stickers s on s.id = l.sticker_id and s.status = 'published'
   where l.sticker_id = any (ids[1:200])
   group by l.sticker_id
$$;

-- A takedown is final, so who liked the sticker is forgotten. (A deleted sticker's likes go with its row.)
create function public.forget_likes_of_taken_down() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  delete from public.sticker_likes where sticker_id = new.id;
  delete from public.sticker_unlikes where sticker_id = new.id;
  return null;
end $$;
revoke all on function public.forget_likes_of_taken_down() from public, anon, authenticated, service_role;
create trigger stickers_forget_likes after update of status on public.stickers
  for each row when (new.status = 'taken_down' and old.status is distinct from new.status)
  execute function public.forget_likes_of_taken_down();

revoke all on function public.sync_state(), public.start_sync(), public.renew_sync_code(), public.stop_sync_code(),
  public.join_sync(text), public.leave_sync(), public.delete_synced_data(), public.set_sticker_likes(jsonb, boolean),
  public.my_likes(), public.sticker_like_counts(uuid[]) from public, anon, authenticated, service_role;
grant execute on function public.sync_state(), public.start_sync(), public.renew_sync_code(), public.stop_sync_code(),
  public.join_sync(text), public.leave_sync(), public.delete_synced_data(), public.set_sticker_likes(jsonb, boolean),
  public.my_likes() to authenticated;
grant execute on function public.sticker_like_counts(uuid[]) to anon, authenticated, service_role;
