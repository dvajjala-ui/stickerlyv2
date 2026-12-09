-- Trending (screen review 9 Dec 2026, TODO 15). Discover ranked by the worker's stored rank and freshness only,
-- because nothing counted what people actually use. Now phones count saves, WhatsApp adds and shares of public
-- stickers, without knowing who: a use keeps only a key hashed from the moderation secret, the sticker, the caller's
-- address and the day (reporter_key, then the day). So one person counts once per sticker per day, and nothing links
-- their uses across stickers or days. No account, device id or address is stored, and rows older than 30 days are
-- deleted whenever the counts are refreshed.
--
-- Phones call count_sticker_use(sticker, kind) with the anonymous key. The worker calls refresh_sticker_uses() on
-- each run (service role), which stores each published sticker's uses over the last 7 days in stickers.uses_7d.
-- discover_stickers adds a popularity bonus to feed_score: 4 points per doubling of uses_7d, at most 20 (1 use 4,
-- 3 uses 8, 7 uses 12, 31 or more 20), and shows uses_7d itself.

create table if not exists public.sticker_uses (
  sticker_id uuid not null references public.stickers(id) on delete cascade,
  day date not null default current_date,
  kind text not null check (kind in ('save', 'whatsapp', 'share')),
  who text not null,
  primary key (sticker_id, day, kind, who)
);
alter table public.sticker_uses enable row level security;
-- No policies and no grants: only the functions below read or write it.
revoke all on public.sticker_uses from anon, authenticated;

alter table public.stickers add column if not exists uses_7d integer not null default 0 check (uses_7d >= 0);

create or replace function public.count_sticker_use(p_sticker uuid, p_kind text)
returns void
language plpgsql security definer set search_path = public, pg_temp as $$
declare
  key text;
begin
  if p_kind not in ('save', 'whatsapp', 'share') then
    raise exception 'bad kind';
  end if;
  if not exists (select 1 from public.stickers s where s.id = p_sticker and s.status = 'published') then
    return; -- drafts, hidden and taken-down stickers are never counted
  end if;
  if (select count(*) from public.sticker_uses u where u.sticker_id = p_sticker and u.day = current_date) >= 1000 then
    return; -- flood guard: no sticker gains more than 1000 uses a day
  end if;
  key := public.reporter_key(p_sticker);
  if key is null then
    return; -- no address to tell callers apart: not counted
  end if;
  insert into public.sticker_uses (sticker_id, day, kind, who)
  values (p_sticker, current_date, p_kind, encode(sha256(convert_to(key || '|' || current_date::text, 'UTF8')), 'hex'))
  on conflict do nothing;
end $$;
revoke all on function public.count_sticker_use(uuid, text) from public;
grant execute on function public.count_sticker_use(uuid, text) to anon, authenticated, service_role;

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
  return changed;
end $$;
revoke all on function public.refresh_sticker_uses() from public, anon, authenticated;
grant execute on function public.refresh_sticker_uses() to service_role;

-- Same columns as 20261209000002, uses_7d appended; feed_score gains the popularity bonus.
create or replace view public.discover_stickers with (security_invoker = on) as
  select id, kind, rating, category, caption, tags, emojis, file_path, sha256, credit, ai_generated, published_at,
         (coalesce(rank, 15)
          + least(10, greatest(0, 10 - floor(extract(epoch from (now() - coalesce(published_at, now()))) / 86400)))
          + least(20, floor(4 * log(2, 1 + uses_7d))))::int
           as feed_score,
         uses_7d
  from public.stickers where status = 'published';
