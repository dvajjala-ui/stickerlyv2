-- A worker-rendered clip stays in the private sources bucket until it is reviewed.
alter table public.stickers add constraint stickers_private_clip_not_published
  check (status <> 'published' or file_path not like 'clip-review/%');

-- The admin may promote a reviewed copy to a dedicated path. Normal sticker
-- uploads remain service-role only. SELECT accompanies DELETE for failed promotions.
create policy "admins upload reviewed clips" on storage.objects for insert to authenticated
  with check (bucket_id = 'stickers' and public.is_admin()
              and name ~ '^reviewed-clip/[0-9a-f-]{36}\.webp$');
create policy "admins read reviewed clip objects" on storage.objects for select to authenticated
  using (bucket_id = 'stickers' and public.is_admin()
         and name ~ '^reviewed-clip/[0-9a-f-]{36}\.webp$');
create policy "admins remove unreferenced reviewed clips" on storage.objects for delete to authenticated
  using (bucket_id = 'stickers' and public.is_admin()
         and name ~ '^reviewed-clip/[0-9a-f-]{36}\.webp$'
         and not exists (select 1 from public.stickers s where s.file_path = name));
