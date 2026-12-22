-- A creator's own uploads and what became of them (TODO 16). Read only, the caller's rows only. It answers with one
-- of five plain states and never with the reason, the source row or a file path: a reason would help someone probing
-- the filters, and a sticker that is not public stays private.
create function public.my_submissions()
returns table(id uuid, submitted_at timestamptz, state text, sticker_id uuid, caption text)
language sql stable security definer set search_path = '' as $$
  select u.id, u.submitted_at,
         case
           when live.id is not null then 'published'
           when u.rejected or src.status in ('rejected', 'failed') then 'not_accepted'
           when src.status = 'taken_down' or made.gone then 'removed'
           when made.refused then 'not_accepted'
           when u.source_id is not null then 'checking'
           else 'waiting'
         end,
         live.id, live.caption
    from public.sticker_submissions u
    join public.creator_profiles c on c.id = u.creator_id and c.user_id = auth.uid()
    left join public.source_images src on src.id = u.source_id
    left join lateral (
      select s.id, s.caption from public.stickers s
       where s.source_id = u.source_id and s.status = 'published' order by s.published_at desc nulls last, s.id limit 1
    ) live on true
    left join lateral (
      select coalesce(bool_or(s.status in ('hidden', 'taken_down')), false) as gone,
             coalesce(bool_or(s.status = 'rejected'), false) as refused
        from public.stickers s where s.source_id = u.source_id
    ) made on true
   -- A reservation whose file never arrived is not an upload.
   where u.source_id is not null or u.rejected
      or exists (select 1 from storage.objects o where o.bucket_id = 'submissions' and o.name = u.id::text || '.webp')
   order by u.submitted_at desc, u.id
   limit 50
$$;
revoke all on function public.my_submissions() from public, anon;
grant execute on function public.my_submissions() to authenticated;
