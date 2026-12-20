-- Service-only. Unfilled reservations never block the queue. Storage names are
-- immutable to submitters. Concurrent workers may stage the same private copy,
-- but only the transaction locking the pending row can create and link a source.
create function public.pending_creator_uploads(p_limit integer)
returns table(id uuid, source_url text)
language sql stable security definer set search_path = '' as $$
  select s.id, s.source_url from public.sticker_submissions s
  join storage.objects o on o.bucket_id = 'submissions' and o.name = s.id::text || '.webp'
  where s.source_id is null and not s.rejected
  order by s.submitted_at, s.id limit least(50, greatest(0, p_limit))
$$;
revoke all on function public.pending_creator_uploads(integer) from public, anon, authenticated;
grant execute on function public.pending_creator_uploads(integer) to service_role;

create function public.finish_creator_upload(p_id uuid, p_original text, p_sha text, p_phash text, p_bytes int)
returns text language plpgsql security definer set search_path = '' as $$
declare
  sub public.sticker_submissions;
  path text := 'creators/' || p_id::text || '/' || p_sha || '.webp';
  byline text;
  fresh uuid;
begin
  select * into sub from public.sticker_submissions where id = p_id for update;
  if not found or sub.rejected or sub.source_id is not null then return 'skipped'; end if;
  select pseudonym into byline from public.creator_profiles c
   where c.id = sub.creator_id and c.user_id is not null
     and not exists (select 1 from public.admins where user_id = c.user_id);
  if byline is not null and p_bytes between 1 and 100000 and p_original ~ '^[a-f0-9]{64}$'
     and p_sha ~ '^[a-f0-9]{64}$' and p_phash ~ '^[a-f0-9]{16}$' then
    if not exists (select 1 from storage.objects where bucket_id='sources' and name=path)
       or not exists (select 1 from storage.objects where bucket_id='submissions' and name=p_id::text || '.webp')
    then raise exception 'missing private upload'; end if;
    if sub.source_url is not null then
      perform pg_advisory_xact_lock(hashtextextended('creator:' || sub.source_url, 0));
    end if;
    if not exists (
      select 1 from public.takedowns t where t.sha256 in (p_original,p_sha) or t.source_url=sub.source_url
      or case when t.phash ~ '^[a-f0-9]{16}$'
        then bit_count(('x'||t.phash)::bit(64) # ('x'||p_phash)::bit(64)) <= 8 else false end
    ) and not exists (
      select 1 from public.source_images where sha256 in (p_original,p_sha) or source_url=sub.source_url
    ) and not exists (
      select 1 from public.stickers where sha256 in (p_original,p_sha)
    ) then
      -- Explicitly enter 'new'. No client-supplied classification or publication status.
      insert into public.source_images(sha256,storage_path,mime,width,height,bytes,site,source_url,author,collector,status)
        values (p_sha,path,'image/webp',512,512,p_bytes,'community',sub.source_url,
                case when sub.source_url is null then byline end,'creator','new')
        on conflict (sha256) do nothing returning id into fresh;
    end if;
  end if;
  update public.sticker_submissions set rejected = fresh is null, source_id = fresh where id = p_id;
  return case when fresh is null then 'rejected' else 'queued' end;
end $$;
revoke all on function public.finish_creator_upload(uuid,text,text,text,int) from public, anon, authenticated;
grant execute on function public.finish_creator_upload(uuid,text,text,text,int) to service_role;

-- Even the direct recipe, which ordinarily sets ai_generated=false, must carry
-- creator-declared AI provenance. A report restore must not undo a takedown.
create function public.creator_sticker_provenance() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
  declared boolean;
begin
  select ai_generated into declared from public.sticker_submissions where source_id = new.source_id;
  if found then
    new.ai_generated := declared or new.ai_generated;
    if new.status = 'published' and exists (
      select 1 from public.source_images s where s.id = new.source_id and
        (s.status='taken_down' or exists (select 1 from public.takedowns t
           where t.sha256 in (s.sha256,new.sha256) or t.source_url=s.source_url))
    ) then raise exception 'creator source taken down'; end if;
  end if;
  return new;
end $$;
revoke all on function public.creator_sticker_provenance() from public, anon, authenticated;
create trigger creator_sticker_provenance before insert or update of source_id, ai_generated, status on public.stickers
  for each row when (new.source_id is not null) execute function public.creator_sticker_provenance();
