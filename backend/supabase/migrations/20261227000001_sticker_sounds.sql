-- A published sticker can carry one sound, which WhatsApp plays when the sticker is tapped (its packs take sounds since
-- 10 Dec 2026). The factory makes the sound (backend/worker stickerworker.sounds), uploads it to the public "sounds"
-- bucket, and fills these columns when it publishes the sticker. The app and the website read them through the
-- catalogue views and send the sound to WhatsApp with the pack.
--
-- Additive only: existing stickers have no sound, so every new column is null; an app that does not know the columns is
-- not affected. No existing migration is touched.
-- To undo: drop the four view columns (recreate the two views without them), drop the five sticker columns, drop the
-- "sounds" bucket and its policies.

-- ---------------------------------------------------------------- the sound of a sticker
-- A file in the "sounds" bucket, its hash, how long it is and how big. Format is opus (ours) or m4a (a kept recording).
alter table public.stickers
  add column if not exists sound_path text check (sound_path is null or char_length(sound_path) between 1 and 200),
  add column if not exists sound_sha256 text check (sound_sha256 is null or sound_sha256 ~ '^[0-9a-f]{64}$'),
  add column if not exists sound_ms int check (sound_ms is null or (sound_ms > 0 and sound_ms <= 10000)),
  add column if not exists sound_bytes int check (sound_bytes is null or (sound_bytes > 0 and sound_bytes <= 262144)),
  add column if not exists sound_format text check (sound_format is null or sound_format in ('opus', 'm4a'));

-- A sound is all there, or not at all: the path, hash, length and format go together.
do $$ begin
  if not exists (select 1 from pg_constraint where conname = 'stickers_sound_all_or_none') then
    alter table public.stickers add constraint stickers_sound_all_or_none check (
      (sound_path is null and sound_sha256 is null and sound_ms is null and sound_bytes is null and sound_format is null)
      or (sound_path is not null and sound_sha256 is not null and sound_ms is not null and sound_format is not null));
  end if;
end $$;

-- ---------------------------------------------------------------- storage
-- Sounds are small and public, like the pictures. Up to 256 KB each; opus, or m4a for a kept recording.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('sounds', 'sounds', true, 262144, array['audio/ogg', 'audio/opus', 'audio/mp4', 'audio/aac'])
on conflict (id) do nothing;

-- The public reads through the public endpoint without a policy. Only an admin writes; the server key bypasses this.
create policy "admins write sounds" on storage.objects for insert to authenticated
  with check (bucket_id = 'sounds' and public.is_admin());
create policy "admins update sounds" on storage.objects for update to authenticated
  using (bucket_id = 'sounds' and public.is_admin());
create policy "admins delete sounds" on storage.objects for delete to authenticated
  using (bucket_id = 'sounds' and public.is_admin());

-- ---------------------------------------------------------------- public views
-- The columns of 20261224000005 in their order, the four sound columns at the end, so an installed app that does not
-- know them is not affected. The catalogue views keep their owner's rights (20261225000002): security_invoker stays off,
-- the public gets select only. Never put security_invoker on, and never the security_barrier that made search slow.
create or replace view public.discover_stickers as
  select id, kind, rating, category, caption, tags, emojis, file_path, sha256, credit, ai_generated, published_at,
         (coalesce(rank, 15)
          + least(10, greatest(0, 10 - floor(extract(epoch from (now() - coalesce(published_at, now()))) / 86400)))
          + least(20, floor(4 * log(2, 1 + uses_7d))))::int
           as feed_score,
         uses_7d,
         film, dialogue, song, occasion, reaction, situation,
         sound_path, sound_sha256, sound_ms, sound_format
  from public.stickers where status = 'published';

create or replace view public.discover_packs as
  select p.id, p.title, p.description, p.kind, p.rating, p.category, p.version, p.sticker_count,
         (select s.file_path from public.stickers s where s.id = p.cover_sticker_id and s.status = 'published') as cover_path,
         p.updated_at,
         p.film,
         (select count(*) from public.pack_items i
            join public.stickers s on s.id = i.sticker_id
            where i.pack_id = p.id and s.status = 'published' and s.sound_path is not null)::int as sound_count
  from public.packs p where p.status = 'published' and p.sticker_count >= 3;

alter view public.discover_stickers set (security_invoker = off);
alter view public.discover_packs set (security_invoker = off);
revoke all on public.discover_stickers, public.discover_packs from public, anon, authenticated;
grant select on public.discover_stickers, public.discover_packs to anon, authenticated;
