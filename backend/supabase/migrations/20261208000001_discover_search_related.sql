-- Discover: search v2 (filters, paging, one-typo tolerance), pack search, related packs/stickers, pack-card previews.
-- Read-only and additive: five new functions and two indexes. No table, column, row, policy or existing function
-- changes, and the file is safe to run twice (create or replace / if not exists).
--
-- What every function guarantees, by itself (they are security invoker, so RLS applies on top):
--   * only status = 'published' stickers and packs are read or returned (never draft, held, hidden, rejected,
--     archived or taken_down); packs come back through discover_packs, so they also need 3+ published stickers;
--   * a caller that does not pass include_adult = true never receives an adult-rated row, and an adult pack or
--     sticker cannot be used as the seed of related_* or pack_previews by such a caller;
--   * a pack only ever shows stickers of its own rating (the W2 guard of discover_pack_stickers).
--
-- Typo tolerance: pg_trgm strict word similarity (`<<%`) compares the query with whole words of the text.
-- 0.35 lets a dropped or extra letter through in queries of four or more letters ("drma" -> "drama" 0.375,
-- "ofice" -> "office" 0.63, "queeen" -> "queen" 0.86) and keeps most look-alikes out ("cat"/"car" 0.33,
-- "boss"/"bass" 0.25, "love"/"live" 0.25). A wrong or swapped letter is only caught in longer words or at the end
-- of one ("salery" -> "salary" 0.40, "mood" ~ "moon" 0.43); in the middle of a short word it is NOT ("drema",
-- "chia" -> "chai", "monady" -> "monday"). The threshold is pinned per function, so the operator form stays
-- index-capable. Near matches always rank after direct ones.

-- ---------------------------------------------------------------- indexes
-- Pack-title search and tag overlap. Like stickers_search_fts / stickers_search_trgm they serve callers that
-- bypass RLS (service role, admin tools, a later security-definer variant). For the phones' roles Postgres may
-- not use a text / array operator as an index condition under the "published ... are public" policies (the
-- operators are not leakproof), so an anon search filters the published rows one by one: linear in the number of
-- published stickers, exactly as search_stickers does today.
create index if not exists packs_title_trgm on public.packs using gin (title gin_trgm_ops);
create index if not exists stickers_tags on public.stickers using gin (tags);

-- ---------------------------------------------------------------- search_stickers_v2
-- search_stickers plus category / kind filters, an offset and the typo arm. Rows the old function finds keep its
-- ranking (best of trigram similarity and ts_rank, newest first); near matches follow, closest first.
-- A blank query or one over 80 characters returns nothing, as in search_stickers.
create or replace function public.search_stickers_v2(
  q text, include_adult boolean default false, p_category text default null, p_kind text default null,
  max_rows int default 60, p_offset int default 0)
returns setof public.discover_stickers
language sql stable security invoker
set search_path = public, pg_temp
set pg_trgm.strict_word_similarity_threshold = 0.35
as $$
  select d.*
  from (
    select s.id, s.published_at,
           (to_tsvector('simple', coalesce(s.search_text, '')) @@ plainto_tsquery('simple', a.term)
              or s.search_text % a.term
              or (a.plain <> '' and s.search_text ilike '%' || a.plain || '%')) as direct,
           (char_length(a.term) >= 4 and a.term <<% s.search_text) as near,
           greatest(similarity(coalesce(s.search_text, ''), a.term),
                    ts_rank(to_tsvector('simple', coalesce(s.search_text, '')), plainto_tsquery('simple', a.term))) as score,
           strict_word_similarity(a.term, coalesce(s.search_text, '')) as near_score
    from (select btrim(q) as term,
                 -- LIKE wildcards and its escape character are dropped, never interpreted
                 btrim(replace(replace(replace(btrim(q), E'\\', ''), '%', ''), '_', '')) as plain) a
    join public.stickers s on s.status = 'published' and (include_adult is true or s.rating = 'general')
    where char_length(a.term) between 1 and 80
      and (nullif(btrim(p_category), '') is null or s.category = lower(btrim(p_category)))
      and (nullif(btrim(p_kind), '') is null or s.kind = lower(btrim(p_kind)))
  ) h
  join public.discover_stickers d on d.id = h.id
  where h.direct or h.near
  order by (h.direct is true) desc,
           case when h.direct is true then h.score else h.near_score end desc,
           h.published_at desc nulls last, h.id
  limit least(greatest(coalesce(max_rows, 60), 1), 200)
  offset least(greatest(coalesce(p_offset, 0), 0), 2000);
$$;

-- ---------------------------------------------------------------- search_packs
-- Published packs whose title or description matches, or that contain a sticker search_stickers_v2 would find
-- (only stickers of the pack's own rating count). Order: title matches, near title matches (similar / one typo),
-- description matches, then packs found through their stickers (most matching stickers first).
-- The matching stickers are read once (materialized), so the text predicates never run once per pack.
create or replace function public.search_packs(
  q text, include_adult boolean default false, p_category text default null, p_kind text default null,
  max_rows int default 40)
returns setof public.discover_packs
language sql stable security invoker
set search_path = public, pg_temp
set pg_trgm.strict_word_similarity_threshold = 0.35
as $$
  with sticker_hits as materialized (
    select s.id, s.rating
    from (select btrim(q) as term,
                 btrim(replace(replace(replace(btrim(q), E'\\', ''), '%', ''), '_', '')) as plain) a
    join public.stickers s on s.status = 'published' and (include_adult is true or s.rating = 'general')
    where char_length(a.term) between 1 and 80
      and (to_tsvector('simple', coalesce(s.search_text, '')) @@ plainto_tsquery('simple', a.term)
           or s.search_text % a.term
           or (a.plain <> '' and s.search_text ilike '%' || a.plain || '%')
           or (char_length(a.term) >= 4 and a.term <<% s.search_text))
  ),
  member_hits as materialized (
    select i.pack_id, h.rating, count(*) as n
    from sticker_hits h
    join public.pack_items i on i.sticker_id = h.id
    group by i.pack_id, h.rating
  )
  select d.*
  from (
    select p.id, p.updated_at,
           (to_tsvector('simple', p.title) @@ plainto_tsquery('simple', a.term)
              or (a.plain <> '' and p.title ilike '%' || a.plain || '%')) as title_hit,
           (p.title % a.term or (char_length(a.term) >= 4 and a.term <<% p.title)) as title_near,
           (to_tsvector('simple', coalesce(p.description, '')) @@ plainto_tsquery('simple', a.term)
              or (a.plain <> '' and coalesce(p.description, '') ilike '%' || a.plain || '%')) as text_hit,
           similarity(p.title, a.term) as title_score,
           coalesce(m.n, 0) as members
    from (select btrim(q) as term,
                 btrim(replace(replace(replace(btrim(q), E'\\', ''), '%', ''), '_', '')) as plain) a
    join public.packs p on p.status = 'published' and (include_adult is true or p.rating = 'general')
    left join member_hits m on m.pack_id = p.id and m.rating = p.rating
    where char_length(a.term) between 1 and 80
      and (nullif(btrim(p_category), '') is null or p.category = lower(btrim(p_category)))
      and (nullif(btrim(p_kind), '') is null or p.kind = lower(btrim(p_kind)))
  ) h
  join public.discover_packs d on d.id = h.id
  where h.title_hit or h.title_near or h.text_hit or h.members > 0
  order by case when h.title_hit then 0 when h.title_near then 1 when h.text_hit then 2 else 3 end,
           h.title_score desc, h.members desc, h.updated_at desc, h.id
  limit least(greatest(coalesce(max_rows, 40), 1), 200);
$$;

-- ---------------------------------------------------------------- related_packs
-- Other published packs like p_pack: the same series (its topic: other volumes, the moving twin) first, then the
-- same category, then the number of distinct sticker tags they share; newest change and id settle ties. A pack
-- with none of the three is not related. Nothing is returned when the caller cannot see p_pack itself.
create or replace function public.related_packs(p_pack uuid, include_adult boolean default false, max_rows int default 12)
returns setof public.discover_packs
language sql stable security invoker set search_path = public, pg_temp as $$
  with base as materialized (
    select p.id, p.category, p.series, p.rating
    from public.packs p
    where p.id = p_pack and p.status = 'published' and (include_adult is true or p.rating = 'general')
  ),
  base_tags as materialized (
    select array_agg(distinct t.tag) as tags
    from base b
    join public.pack_items i on i.pack_id = b.id
    join public.stickers s on s.id = i.sticker_id and s.status = 'published' and s.rating = b.rating
    cross join lateral unnest(s.tags) as t(tag)
  ),
  -- per pack and sticker rating: how many of those tags its stickers carry (read once)
  shared as materialized (
    select i.pack_id, s.rating, count(distinct t.tag) as n
    from base_tags bt
    join public.stickers s on s.status = 'published' and s.tags && bt.tags
    join public.pack_items i on i.sticker_id = s.id
    cross join lateral unnest(s.tags) as t(tag)
    where t.tag = any(bt.tags)
    group by i.pack_id, s.rating
  )
  select d.*
  from base b
  join public.packs c on c.id <> b.id and c.status = 'published' and (include_adult is true or c.rating = 'general')
  join public.discover_packs d on d.id = c.id
  left join shared sh on sh.pack_id = c.id and sh.rating = c.rating
  where c.series = b.series or c.category = b.category or sh.n > 0
  order by (c.series = b.series) is true desc, (c.category = b.category) is true desc,
           coalesce(sh.n, 0) desc, c.updated_at desc, c.id
  limit least(greatest(coalesce(max_rows, 12), 1), 200);
$$;

-- ---------------------------------------------------------------- related_stickers
-- Other published stickers like p_sticker: most shared tags first, the same category next, then stickers made
-- from the same source image or sitting in a published pack with it; newest and id settle ties. Nothing is
-- returned when the caller cannot see p_sticker itself.
create or replace function public.related_stickers(p_sticker uuid, include_adult boolean default false, max_rows int default 24)
returns setof public.discover_stickers
language sql stable security invoker set search_path = public, pg_temp as $$
  with base as materialized (
    select s.id, s.tags, s.category, s.source_id, s.rating
    from public.stickers s
    where s.id = p_sticker and s.status = 'published' and (include_adult is true or s.rating = 'general')
  ),
  -- pack mates as a pack shows them: a published pack of the sticker's own rating (and mates of that rating)
  mates as materialized (
    select distinct o.sticker_id
    from base b
    join public.pack_items i on i.sticker_id = b.id
    join public.packs p on p.id = i.pack_id and p.status = 'published' and p.rating = b.rating
    join public.pack_items o on o.pack_id = i.pack_id
  )
  select d.*
  from (
    select s.id, s.published_at,
           (select count(distinct t.tag) from unnest(s.tags) as t(tag) where t.tag = any(b.tags)) as shared_tags,
           (s.category = b.category) as same_category,
           (s.source_id = b.source_id or m.sticker_id is not null) is true as linked
    from base b
    join public.stickers s on s.id <> b.id and s.status = 'published' and (include_adult is true or s.rating = 'general')
    left join mates m on m.sticker_id = s.id and s.rating = b.rating
    where s.tags && b.tags or s.category = b.category or s.source_id = b.source_id or m.sticker_id is not null
  ) h
  join public.discover_stickers d on d.id = h.id
  order by h.shared_tags desc, h.same_category desc, h.linked desc, h.published_at desc nulls last, h.id
  limit least(greatest(coalesce(max_rows, 24), 1), 200);
$$;

-- ---------------------------------------------------------------- pack_previews
-- The first per_pack (1..8) stickers of each given pack (the first 60 ids of the array), in pack order, for pack
-- cards. Same decision as discover_pack_stickers: the pack is published and the sticker is published and of the
-- pack's rating. On top of that an adult pack is skipped unless include_adult is true: a card feed must not hand
-- 18+ files to a general caller that merely knows a pack id. `position` is pack_items.position (it can have gaps).
-- Rows come back in the order the ids were given, then by position.
create or replace function public.pack_previews(p_packs uuid[], per_pack int default 5, include_adult boolean default false)
returns table(pack_id uuid, file_path text, "position" int)
language sql stable security invoker set search_path = public, pg_temp as $$
  with want as materialized (
    select u.id, min(u.ord) as ord
    from unnest(p_packs) with ordinality as u(id, ord)
    where u.ord <= 60
    group by u.id
  ),
  -- the items of the packs asked for, read through the pack (never by scanning stickers)
  items as materialized (
    select p.id as pack_id, p.rating, w.ord, i.sticker_id, i.position, i.added_at
    from want w
    join public.packs p on p.id = w.id and p.status = 'published' and (include_adult is true or p.rating = 'general')
    join public.pack_items i on i.pack_id = p.id
  )
  select x.pack_id, x.file_path, x.position
  from (
    select t.pack_id, t.ord, t.position, s.file_path,
           row_number() over (partition by t.pack_id order by t.position, t.added_at, t.sticker_id) as place
    from items t
    join public.stickers s on s.id = t.sticker_id and s.status = 'published' and s.rating = t.rating
  ) x
  where x.place <= least(greatest(coalesce(per_pack, 5), 1), 8)
  order by x.ord, x.place;
$$;

-- ---------------------------------------------------------------- grants (as the other public Discover functions)
grant execute on function public.search_stickers_v2(text, boolean, text, text, int, int) to anon, authenticated;
grant execute on function public.search_packs(text, boolean, text, text, int) to anon, authenticated;
grant execute on function public.related_packs(uuid, boolean, int) to anon, authenticated;
grant execute on function public.related_stickers(uuid, boolean, int) to anon, authenticated;
grant execute on function public.pack_previews(uuid[], int, boolean) to anon, authenticated;
