-- Discover's order (screen review 9 Dec 2026, TODO 15). Newest first put whatever the last worker run made on top:
-- on 9 Dec, 11 uncaptioned photos the AI had skipped filled Discover's first three rows. Nothing is counted to rank
-- by (no adds or shares are recorded), so the worker now stores a rank on each sticker and the public view adds a
-- freshness bonus. The app sorts by feed_score, then by date and id.
--
-- rank (0 to 30) = 10 when the sticker carries words (our caption, or text already in the picture)
--                + 10 when the AI chose the picture (its recipe was not "skip" and its sticker score is 3 or more)
--                + the AI's sticker score (0 to 10).
-- The worker computes it for new stickers (stickerworker/pipeline/rank.py); the backfill below mirrors that formula
-- for stickers made before it. A sticker without a rank counts as 15.
-- feed_score = rank + a freshness bonus of 10 on the day a sticker is published, one less each day after, so a fresh
-- sticker beats an equal older one, and words or the AI's pick beat a fresh picture used as found.

alter table public.stickers add column if not exists rank smallint check (rank is null or rank between 0 and 100);

with scored as (
  select s.id,
         least(10, greatest(0, round((src.analysis ->> 'sticker_score')::numeric)))::int as score,
         coalesce(btrim(s.caption), '') <> '' or src.analysis -> 'has_text' = 'true'::jsonb as words,
         (src.analysis ->> 'best_recipe') is not distinct from 'skip' as skipped
  from public.stickers s
  join public.source_images src on src.id = s.source_id
  where s.rank is null and jsonb_typeof(src.analysis -> 'sticker_score') = 'number'
)
update public.stickers s
set rank = (case when scored.words then 10 else 0 end)
         + (case when scored.skipped or scored.score < 3 then 0 else 10 end)
         + scored.score
from scored
where scored.id = s.id;

-- Same columns as before, feed_score appended (a view can only gain columns at the end). security_invoker stays on,
-- so the stickers table's own read rules still decide what each caller sees.
create or replace view public.discover_stickers with (security_invoker = on) as
  select id, kind, rating, category, caption, tags, emojis, file_path, sha256, credit, ai_generated, published_at,
         (coalesce(rank, 15)
          + least(10, greatest(0, 10 - floor(extract(epoch from (now() - coalesce(published_at, now()))) / 86400))))::int
           as feed_score
  from public.stickers where status = 'published';
