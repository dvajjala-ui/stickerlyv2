-- What a sticker knows about its picture (owner, 23 Dec 2026: "movie, song and dialogue details, then movie-based
-- packs"). Until now the app searched a sticker's caption, description, tags, emoji and category only.
--
-- New on stickers, all empty until the worker fills them from analysis it already stored (no AI call):
--   film, film_confidence   a film's or show's title read off the picture, and how sure the reader was (0 to 1);
--                           an admin who types a film leaves the confidence empty, which counts as certain
--   dialogue, song, era     a short famous line, a song's name (never its lyrics), a decade ("1990s")
--   occasion, reaction, situation, picture_text   when to send it, and the words printed on the picture
--   details_at              when the worker last filled these; null = look at it again
-- The actor is in none of them: Indian courts protect an actor's name and catchphrases, not a film's title
-- (docs/research/image-metadata-movies-and-songs.md). The worker drops names before it writes.
--
-- Additive: nullable columns, one new table, new columns at the end of the two public views. Nothing is renamed,
-- dropped or re-rated, and no pack changes until settings.film.packs is switched on.

alter table public.stickers
  add column if not exists film text check (film is null or char_length(film) between 1 and 60),
  add column if not exists film_confidence real check (film_confidence is null or film_confidence between 0 and 1),
  add column if not exists dialogue text check (dialogue is null or char_length(dialogue) between 1 and 100),
  add column if not exists song text check (song is null or char_length(song) between 1 and 60),
  add column if not exists era text check (era is null or era ~ '^(19[1-9]|20[0-2])0s$'),
  add column if not exists occasion text check (occasion is null or char_length(occasion) between 1 and 40),
  add column if not exists reaction text check (reaction is null or char_length(reaction) between 1 and 40),
  add column if not exists situation text check (situation is null or char_length(situation) between 1 and 160),
  add column if not exists picture_text text check (picture_text is null or char_length(picture_text) between 1 and 240),
  add column if not exists details_at timestamptz;
create index if not exists stickers_film on public.stickers(film) where film is not null;

-- A film pack (series "film:<title>") carries its film; every other pack has none.
alter table public.packs
  add column if not exists film text check (film is null or char_length(film) between 1 and 60);

-- ---------------------------------------------------------------- search
-- The new words join the search text, so search_stickers, search_stickers_v2 and search_packs find them.
create or replace function public.sticker_search_text() returns trigger
language plpgsql as $$
begin
  new.search_text := concat_ws(' ', new.caption, new.description, array_to_string(new.tags, ' '),
    array_to_string(new.emojis, ' '), new.category, new.film, new.song, new.dialogue, new.era, new.reaction,
    new.occasion, new.situation, new.picture_text);
  if new.status = 'published' and new.published_at is null then new.published_at := now(); end if;
  return new;
end $$;

-- The admin catalog finds a picture by its film, line, song and decade too (20261220000006, four fields added).
-- Existing rows have none of the four, so nothing needs reindexing.
create or replace function public.source_search_text() returns trigger
language plpgsql as $$
begin
  new.search_text := concat_ws(' ', new.description, array_to_string(new.tags, ' '), array_to_string(new.mood, ' '),
    new.category, new.kind, new.ocr_text, new.topic_hint, new.site, new.public_figure,
    new.author, new.license, new.collector, new.language,
    left(new.analysis->>'topic', 300), left(new.analysis->>'template', 300),
    left(new.analysis->>'reply_context', 500), left(new.analysis->>'text', 500),
    left(new.analysis#>>'{metadata,occasion}', 300), left(new.analysis#>>'{metadata,situation}', 500),
    left(new.analysis#>>'{metadata,template}', 300), left(new.analysis#>>'{metadata,search_words}', 1500),
    left(new.analysis#>>'{metadata,reaction}', 60), left(new.analysis#>>'{metadata,region}', 40),
    left(new.analysis#>>'{metadata,subject}', 300), left(new.analysis#>>'{metadata,content_labels}', 300),
    left(new.analysis#>>'{metadata,film}', 60), left(new.analysis#>>'{metadata,song}', 60),
    left(new.analysis#>>'{metadata,dialogue}', 100), left(new.analysis#>>'{metadata,era}', 10));
  return new;
end $$;

-- ---------------------------------------------------------------- public views
-- The columns of 20261209000003 and 20261105000001 in their order, new ones at the end, so an installed app that does
-- not know them is not affected. security_invoker stays on: the tables' own read rules still decide.
create or replace view public.discover_stickers with (security_invoker = on) as
  select id, kind, rating, category, caption, tags, emojis, file_path, sha256, credit, ai_generated, published_at,
         (coalesce(rank, 15)
          + least(10, greatest(0, 10 - floor(extract(epoch from (now() - coalesce(published_at, now()))) / 86400)))
          + least(20, floor(4 * log(2, 1 + uses_7d))))::int
           as feed_score,
         uses_7d,
         film, dialogue, song, occasion, reaction, situation
  from public.stickers where status = 'published';

create or replace view public.discover_packs with (security_invoker = on) as
  select p.id, p.title, p.description, p.kind, p.rating, p.category, p.version, p.sticker_count,
         (select s.file_path from public.stickers s where s.id = p.cover_sticker_id and s.status = 'published') as cover_path,
         p.updated_at,
         p.film
  from public.packs p where p.status = 'published' and p.sticker_count >= 3;

-- ---------------------------------------------------------------- Wikidata answers (worker only)
-- One row per name the worker looked up, so a name is asked about once in 90 days. Facts from Wikidata (CC0).
create table if not exists public.title_checks (
  kind text not null check (kind in ('film', 'song')),
  name text not null check (char_length(name) between 1 and 80),
  candidates jsonb not null default '[]' check (jsonb_typeof(candidates) = 'array'),   -- [{id, title, year}]
  checked_at timestamptz not null default now(),
  primary key (kind, name)
);
alter table public.title_checks enable row level security;
revoke all on public.title_checks from public, anon, authenticated, service_role;
grant select, insert, update on public.title_checks to service_role;

-- ---------------------------------------------------------------- the switches
-- fields: the worker fills the new columns (they exist from here on). wikidata and packs stay off until the owner
-- turns them on. min_confidence: how sure the reader must be before a film, line, song or decade counts.
insert into public.settings(key, value)
  values ('film', '{"fields": true, "wikidata": false, "packs": false, "min_confidence": 0.8}')
  on conflict (key) do nothing;
