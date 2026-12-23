-- Rankings: top stickers and top packs of the last 7 and 30 days (owner, 23 Dec 2026).
--
-- The numbers are the ones already collected: anonymous daily uses (sticker_uses, 20261209000003) plus likes
-- (sticker_likes, 20261224000001). Nothing new is counted, and count_sticker_use with its limits (one use per caller,
-- sticker, kind and day; at most 1000 uses a sticker a day) is not touched. A sticker's points in a window are the
-- people who used it, added up day by day, plus its likes; likes get the same ceiling of 1000 a sticker a day.
--
-- "Number 1" has to mean something, so a sticker is ranked only with 5 points or more AND a sign of two different
-- people: two callers on one day, or two accounts that liked it. (Uses carry a hash that changes every day, so one
-- person returning on five days looks like five; the second rule is what keeps one fan from making a number 1.)
-- A pack is ranked by the average of ln(1 + points) over all its stickers, so neither its size nor one hit decides;
-- it needs 5 points in total, two stickers that were used, and the same sign of two people. Fresher wins a tie.
--
-- refresh_sticker_uses(), which the worker already calls on every run, now also rewrites sticker_popularity. Phones
-- only call top_stickers and top_packs. Those return published rows only, never the points or who used what, and an
-- 18+ row only when include_adult is true, as every other Discover function does.

do $$ begin
  if to_regclass('public.sticker_likes') is null then
    raise exception 'apply 20261224000001 (sticker_likes) before the rankings';
  end if;
end $$;

create table if not exists public.sticker_popularity (
  sticker_id uuid primary key references public.stickers(id) on delete cascade,
  points_7d integer not null default 0 check (points_7d >= 0),
  people_7d integer not null default 0 check (people_7d >= 0),   -- people we can be sure are different
  points_30d integer not null default 0 check (points_30d >= 0),
  people_30d integer not null default 0 check (people_30d >= 0),
  refreshed_at timestamptz not null default now()
);
alter table public.sticker_popularity enable row level security;
-- No policies and no grants for phones: small counts stay private, only the functions below read it.
revoke all on public.sticker_popularity from public, anon, authenticated;

-- Same name, result and callers as in 20261209000003; the ranking is written after the counts.
create or replace function public.refresh_sticker_uses()
returns integer
language plpgsql security definer set search_path = public, pg_temp as $$
declare
  changed integer;
begin
  delete from public.sticker_uses where day < current_date - 30;
  with counts as (
    select s.id, coalesce(c.n, 0) as n
    from public.stickers s
    left join (select u.sticker_id, count(distinct u.who)::int as n
               from public.sticker_uses u
               where u.day > current_date - 7
               group by u.sticker_id) c on c.sticker_id = s.id
    where s.status = 'published' or s.uses_7d <> 0
  )
  update public.stickers s
  set uses_7d = counts.n
  from counts
  where counts.id = s.id and s.uses_7d is distinct from counts.n;
  get diagnostics changed = row_count;

  -- Rewritten whole, in this function's transaction: readers see the old ranking until the new one is there. The
  -- condition is always true; Supabase's API refuses a delete that has none (safeupdate).
  delete from public.sticker_popularity where sticker_id is not null;
  insert into public.sticker_popularity (sticker_id, points_7d, people_7d, points_30d, people_30d)
  with uses as (
    select u.sticker_id, u.day, count(distinct u.who)::int as n
    from public.sticker_uses u
    where u.day > current_date - 30
    group by u.sticker_id, u.day
  ),
  likes as (
    select l.sticker_id, l.created_at::date as day, count(distinct l.account_id)::int as n
    from public.sticker_likes l
    where l.created_at::date > current_date - 30
    group by l.sticker_id, l.created_at::date
  ),
  likers as (
    select l.sticker_id,
           count(distinct l.account_id) filter (where l.created_at::date > current_date - 7)::int as n7,
           count(distinct l.account_id)::int as n30
    from public.sticker_likes l
    where l.created_at::date > current_date - 30
    group by l.sticker_id
  ),
  days as (
    select sticker_id, day, n as points, n as people from uses
    union all
    select sticker_id, day, least(n, 1000), 0 from likes
  ),
  sums as (
    select d.sticker_id,
           coalesce(sum(d.points) filter (where d.day > current_date - 7), 0)::int as points_7d,
           coalesce(max(d.people) filter (where d.day > current_date - 7), 0) as people_7d,
           sum(d.points)::int as points_30d,
           max(d.people) as people_30d
    from days d
    group by d.sticker_id
  )
  select m.sticker_id, m.points_7d, greatest(m.people_7d, coalesce(k.n7, 0)), m.points_30d, greatest(m.people_30d, coalesce(k.n30, 0))
  from sums m
  left join likers k on k.sticker_id = m.sticker_id;
  return changed;
end $$;
revoke all on function public.refresh_sticker_uses() from public, anon, authenticated;
grant execute on function public.refresh_sticker_uses() to service_role;

-- The most used and liked stickers, number 1 first. p_days is 7, or 30 for 30 and more. Fewer rows than asked for, or
-- none, means too little happened to rank.
create or replace function public.top_stickers(
  p_days int default 7, include_adult boolean default false, p_kind text default null, max_rows int default 20)
returns setof public.discover_stickers
language sql stable security definer set search_path = '' as $$
  select d.*
  from public.sticker_popularity u
  join public.discover_stickers d on d.id = u.sticker_id   -- the view holds published stickers only
  cross join lateral (select case when p_days >= 30 then u.points_30d else u.points_7d end as points,
                             case when p_days >= 30 then u.people_30d else u.people_7d end as people) w
  where (include_adult is true or d.rating = 'general')
    and (nullif(btrim(p_kind), '') is null or d.kind = lower(btrim(p_kind)))
    and w.points >= 5 and w.people >= 2
  order by w.points desc, d.published_at desc nulls last, d.id
  limit least(greatest(coalesce(max_rows, 20), 1), 50);
$$;

-- The packs whose stickers are used and liked most on average, number 1 first. Only published stickers of the pack's
-- own rating count, as the pack itself shows them.
create or replace function public.top_packs(
  p_days int default 7, include_adult boolean default false, p_kind text default null, max_rows int default 20)
returns setof public.discover_packs
language sql stable security definer set search_path = '' as $$
  with members as (
    select i.pack_id, sum(w.points) as points, max(w.people) as people,
           count(*) filter (where w.points > 0) as used, avg(ln(1 + w.points)) as score
    from public.packs p
    join public.pack_items i on i.pack_id = p.id
    join public.stickers s on s.id = i.sticker_id and s.status = 'published' and s.rating = p.rating
    left join public.sticker_popularity u on u.sticker_id = s.id
    cross join lateral (select coalesce(case when p_days >= 30 then u.points_30d else u.points_7d end, 0) as points,
                               coalesce(case when p_days >= 30 then u.people_30d else u.people_7d end, 0) as people) w
    where p.status = 'published' and (include_adult is true or p.rating = 'general')
    group by i.pack_id
  )
  select d.*
  from members m
  join public.discover_packs d on d.id = m.pack_id
  where m.points >= 5 and m.people >= 2 and m.used >= 2
    and (nullif(btrim(p_kind), '') is null or d.kind = lower(btrim(p_kind)))
  order by m.score desc, d.updated_at desc, d.id
  limit least(greatest(coalesce(max_rows, 20), 1), 50);
$$;

revoke all on function public.top_stickers(int, boolean, text, int) from public, anon, authenticated;
revoke all on function public.top_packs(int, boolean, text, int) from public, anon, authenticated;
grant execute on function public.top_stickers(int, boolean, text, int) to anon, authenticated, service_role;
grant execute on function public.top_packs(int, boolean, text, int) to anon, authenticated, service_role;
