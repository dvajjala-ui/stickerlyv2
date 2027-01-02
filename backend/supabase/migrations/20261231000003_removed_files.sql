-- "What is taken down goes away everywhere" (contracts/RULES.md): three things a takedown or a deletion still left behind.
--
-- 1. Other stickers made from the same picture stayed public, although the picture itself was marked as taken down. They
--    are hidden now, with the reason safety:taken_down, and an admin decides. Hidden can be undone; nothing is deleted.
-- 2. The small picture of a pack (trays/<pack id>.png in the public bucket) shows its cover. It stayed when the cover or
--    the pack was taken down. The next factory run makes a new one for a pack that goes on.
-- 3. When an admin deletes a sticker row ("Start fresh", deleting drafts), nothing knew its file any more: it could not be
--    found, and no storage rule let the admin delete it. The database now remembers such a file.
--
-- As before, this deletes no file. taken_down_files lists them, and the admin deletes them through the storage API. A file
-- that a sticker still uses is never listed. Pictures taken down before today are not touched: count them first with
--   select count(*) from public.stickers k join public.source_images s on s.id = k.source_id
--    where k.status = 'published' and s.status = 'taken_down';
-- To undo: drop the three triggers and their functions, run taken_down_file and taken_down_files of 20261230000001 again
-- and set the two storage rules back to ('stickers', 'sounds'). Keep the table: it is the only record of those files.

-- ---------------------------------------------------------------- 1. the same picture
create function public.source_taken_down() returns trigger
language plpgsql security definer set search_path = public, pg_temp as $$
begin
  update public.stickers set status = 'hidden', hidden_reason = 'safety:taken_down', hidden_at = now()
   where source_id = new.id and status = 'published';
  return null;
end $$;
revoke all on function public.source_taken_down() from public, anon, authenticated;
create trigger source_images_taken_down after update of status on public.source_images
  for each row when (new.status = 'taken_down' and old.status is distinct from new.status)
  execute function public.source_taken_down();

-- ---------------------------------------------------------------- 3. files whose row is gone
create table public.removed_files (
  bucket text not null,
  name text not null,
  removed_at timestamptz not null default now(),
  primary key (bucket, name)
);
alter table public.removed_files enable row level security;
revoke all on public.removed_files from public, anon, authenticated;

create function public.remember_sticker_files() returns trigger
language plpgsql security definer set search_path = public, pg_temp as $$
begin
  insert into public.removed_files(bucket, name)
    select f.bucket, f.name from (values
      (case when old.file_path like 'clip-review/%' then 'sources' else 'stickers' end, old.file_path),
      ('sounds', old.sound_path)) f(bucket, name)
     where f.name is not null
    on conflict do nothing;
  return null;
end $$;
revoke all on function public.remember_sticker_files() from public, anon, authenticated;
create trigger stickers_remember_files after delete on public.stickers
  for each row execute function public.remember_sticker_files();

create function public.remember_pack_file() returns trigger
language plpgsql security definer set search_path = public, pg_temp as $$
begin
  insert into public.removed_files(bucket, name) values ('stickers', 'trays/' || old.id || '.png') on conflict do nothing;
  return null;
end $$;
revoke all on function public.remember_pack_file() from public, anon, authenticated;
create trigger packs_remember_file after delete on public.packs
  for each row execute function public.remember_pack_file();

-- ---------------------------------------------------------------- which files may go
create or replace function public.taken_down_file(p_bucket text, p_name text) returns boolean
language sql stable security definer set search_path = public, pg_temp as $$
  select case
    when p_bucket = 'stickers' and p_name like 'trays/%' then
      exists (select 1 from public.removed_files where bucket = p_bucket and name = p_name)
      or exists (select 1 from public.packs p left join public.stickers c on c.id = p.cover_sticker_id
                  where p.id = case when p_name ~ '^trays/[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\.png$' then substr(p_name, 7, 36)::uuid end
                    and (p.status = 'taken_down' or c.status = 'taken_down'))
    when p_bucket = 'sounds' then
      not exists (select 1 from public.stickers where sound_path = p_name and status <> 'taken_down')
      and (exists (select 1 from public.stickers where sound_path = p_name)
           or exists (select 1 from public.removed_files where bucket = p_bucket and name = p_name))
    when p_bucket = 'stickers' or (p_bucket = 'sources' and p_name like 'clip-review/%') then
      not exists (select 1 from public.stickers where file_path = p_name and status <> 'taken_down')
      and (exists (select 1 from public.stickers where file_path = p_name)
           or exists (select 1 from public.removed_files where bucket = p_bucket and name = p_name))
    else false end;
$$;

create or replace function public.taken_down_files(p_limit int default 100) returns table (bucket text, name text)
language plpgsql stable security definer set search_path = public, pg_temp as $$
begin
  if not (public.is_admin() or auth.role() = 'service_role') then raise exception 'not allowed'; end if;
  return query
    with gone(bucket, name) as (
      select case when s.file_path like 'clip-review/%' then 'sources' else 'stickers' end, s.file_path
        from public.stickers s where s.status = 'taken_down'
      union select 'sounds', s.sound_path from public.stickers s where s.status = 'taken_down' and s.sound_path is not null
      union select 'stickers', 'trays/' || p.id || '.png' from public.packs p where p.status = 'taken_down'
      union select 'stickers', 'trays/' || p.id || '.png'
        from public.stickers s join public.packs p on p.cover_sticker_id = s.id where s.status = 'taken_down'
      union select f.bucket, f.name from public.removed_files f
    )
    select o.bucket_id, o.name from gone g join storage.objects o on o.bucket_id = g.bucket and o.name = g.name
     where public.taken_down_file(o.bucket_id, o.name)
     order by 1, 2 limit least(greatest(coalesce(p_limit, 100), 1), 1000);
end $$;

alter policy "admins read taken down files" on storage.objects
  using (bucket_id in ('stickers', 'sounds', 'sources') and public.is_admin() and public.taken_down_file(bucket_id, name));
alter policy "admins delete taken down files" on storage.objects
  using (bucket_id in ('stickers', 'sounds', 'sources') and public.is_admin() and public.taken_down_file(bucket_id, name));
