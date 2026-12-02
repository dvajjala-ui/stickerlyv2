-- Library backlog drain (review P12). Additive: a read-only view over HandNavigate's collected_images that excludes
-- rows already imported into source_images and rows from a switched-off collection topic. The worker's library stage
-- selects from it so already-queued and disabled rows never eat the per-run window and a backlog larger than one run
-- actually drains. HandNavigate owns collected_images / collection_topics; on a project without them this migration is
-- a no-op and the worker falls back to reading collected_images directly (client-side de-duplication still applies).
-- security_invoker keeps the underlying RLS in force; only the service role (the worker) is granted access, so phones
-- and anon never see this private library.

do $$
begin
  if exists (select 1 from information_schema.tables
             where table_schema = 'public' and table_name = 'collected_images')
     and exists (select 1 from information_schema.tables
                 where table_schema = 'public' and table_name = 'collection_topics') then
    execute $view$
      create or replace view public.library_pending with (security_invoker = on) as
        select c.id, c.source, c.topic_key, c.source_page_url, c.source_image_url, c.storage_path, c.sha256,
               c.mime_type, c.rights_status, c.collected_at
        from public.collected_images c
        where not exists (select 1 from public.source_images s where s.sha256 = c.sha256)
          and not exists (select 1 from public.collection_topics t where t.key = c.topic_key and t.enabled = false)
    $view$;
    grant select on public.library_pending to service_role;
  end if;
end $$;