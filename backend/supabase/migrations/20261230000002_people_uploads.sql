-- Owner's tasks 45, 46 and 47 (28 Dec 2026): stickers from people are kept apart from ours, a person can send in a picture
-- that stickers are made from, and somebody who misuses sending in can be stopped.
--
-- Additive. reserve_sticker, pending_creator_uploads and finish_creator_upload keep their arguments, answers and errors,
-- so installed apps and the factory go on working. Pictures are off until settings.people_uploads.pictures is true.
-- To undo: restore the two views from 20261227000001, reserve_sticker from 20261220000001, the two intake functions from
-- 20261220000004 and my_submissions from 20261223000005; drop the new functions, triggers and creator_blocks.

-- ---------------------------------------------------------------- settings
-- pictures: may people send in pictures to make stickers from. per_day: stickers and pictures together, for each person.
-- rules: the version of the upload rules a person must have accepted; 0 = not asked for stickers. Raise it only when the
-- app that shows the rules is out: an older app can't accept them. A picture always needs at least version 1.
insert into public.settings(key, value) values ('people_uploads', '{"pictures": false, "per_day": 5, "rules": 0}')
  on conflict (key) do nothing;

create function public.people_upload_setting(p_name text, p_default int) returns int
language sql stable security definer set search_path = '' as $$
  select coalesce((select case jsonb_typeof(value->p_name)
      when 'number' then least(greatest(floor((value->>p_name)::numeric), 0), 1000)::int
      when 'boolean' then (value->>p_name)::boolean::int end
    from public.settings where key = 'people_uploads'), p_default)
$$;
revoke all on function public.people_upload_setting(text, int) from public, anon, authenticated;

-- ---------------------------------------------------------------- where a sticker comes from
alter table public.stickers add column origin text not null default 'collected'
  check (origin in ('ours', 'collected', 'person'));
comment on column public.stickers.origin is
  'person: somebody sent in the sticker or its picture. ours: we drew it or the owner uploaded it. collected: made from a picture found on the web. Set by a trigger.';

create function public.sticker_origin(p_source uuid) returns text
language sql stable security definer set search_path = '' as $$
  select case
    when p_source is null then 'ours'
    when exists (select 1 from public.sticker_submissions u join public.creator_profiles c on c.id = u.creator_id
                  where u.source_id = p_source and c.pseudonym <> 'StickerDock (editorial)') then 'person'
    when exists (select 1 from public.sticker_submissions u where u.source_id = p_source) then 'ours'
    when exists (select 1 from public.source_images i where i.id = p_source
                  and lower(i.collector) in ('owner', 'worker-art')) then 'ours'
    else 'collected' end
$$;
revoke all on function public.sticker_origin(uuid) from public, anon, authenticated;

create function public.set_sticker_origin() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  new.origin := public.sticker_origin(new.source_id);
  return new;
end $$;
revoke all on function public.set_sticker_origin() from public, anon, authenticated;
create trigger stickers_origin before insert or update of source_id, origin on public.stickers
  for each row execute function public.set_sticker_origin();

-- The stickers from before. Their "last change" stays what it was.
alter table public.stickers disable trigger stickers_touch;
update public.stickers set origin = 'collected' where public.sticker_origin(source_id) <> 'collected';
alter table public.stickers enable trigger stickers_touch;

-- The columns of 20261227000001 in their order, origin at the end. security_invoker stays off, no security_barrier.
create or replace view public.discover_stickers as
  select id, kind, rating, category, caption, tags, emojis, file_path, sha256, credit, ai_generated, published_at,
         (coalesce(rank, 15)
          + least(10, greatest(0, 10 - floor(extract(epoch from (now() - coalesce(published_at, now()))) / 86400)))
          + least(20, floor(4 * log(2, 1 + uses_7d))))::int
           as feed_score,
         uses_7d,
         film, dialogue, song, occasion, reaction, situation,
         sound_path, sound_sha256, sound_ms, sound_format,
         origin
  from public.stickers where status = 'published';

create or replace view public.discover_packs as
  select p.id, p.title, p.description, p.kind, p.rating, p.category, p.version, p.sticker_count,
         (select s.file_path from public.stickers s where s.id = p.cover_sticker_id and s.status = 'published') as cover_path,
         p.updated_at,
         p.film,
         (select count(*) from public.pack_items i
            join public.stickers s on s.id = i.sticker_id
            where i.pack_id = p.id and s.status = 'published' and s.sound_path is not null)::int as sound_count,
         -- A person's own pack; ours when we made every sticker in it; otherwise collected.
         case when exists (select 1 from public.creator_profiles c
                            where c.id = p.creator_id and c.pseudonym <> 'StickerDock (editorial)') then 'person'
              when exists (select 1 from public.pack_items i join public.stickers s on s.id = i.sticker_id
                            where i.pack_id = p.id and s.status = 'published' and s.origin <> 'ours') then 'collected'
              else 'ours' end as origin
  from public.packs p where p.status = 'published' and p.sticker_count >= 3;

alter view public.discover_stickers set (security_invoker = off);
alter view public.discover_packs set (security_invoker = off);
revoke all on public.discover_stickers, public.discover_packs from public, anon, authenticated;
grant select on public.discover_stickers, public.discover_packs to anon, authenticated;

-- ---------------------------------------------------------------- stopping one person
-- Its own table: a person may read their own profile, and should not find an admin's note there.
create table public.creator_blocks (
  creator_id uuid primary key references public.creator_profiles(id) on delete cascade,
  blocked_at timestamptz not null default now(),
  note text check (char_length(note) <= 500)
);
alter table public.creator_blocks enable row level security;
revoke all on public.creator_blocks from public, anon, authenticated;

create function public.refuse_blocked_creator() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  if exists (select 1 from public.creator_blocks where creator_id = new.creator_id) then
    raise exception 'sending in is stopped';
  end if;
  return new;
end $$;
revoke all on function public.refuse_blocked_creator() from public, anon, authenticated;
create trigger submissions_not_blocked before insert on public.sticker_submissions
  for each row execute function public.refuse_blocked_creator();
create trigger proposals_not_blocked before insert on public.creator_pack_proposals
  for each row execute function public.refuse_blocked_creator();

-- An admin starts from a sticker, not from a person: the answer is the made-up name, never an account. p_on null only asks.
create function public.block_sender(p_sticker uuid, p_on boolean, p_note text default null)
returns table(pseudonym text, blocked boolean)
language plpgsql security definer set search_path = '' as $$
#variable_conflict use_column
declare
  sender public.creator_profiles;
begin
  if not public.is_admin() then raise exception 'admin only'; end if;
  select c.* into sender from public.stickers s
    join public.sticker_submissions u on u.source_id = s.source_id
    join public.creator_profiles c on c.id = u.creator_id
   where s.id = p_sticker;
  if not found or sender.pseudonym = 'StickerDock (editorial)' then raise exception 'nobody sent this in'; end if;
  if p_on then
    insert into public.creator_blocks(creator_id, note) values (sender.id, left(nullif(btrim(p_note), ''), 500))
      on conflict (creator_id) do update set note = coalesce(excluded.note, public.creator_blocks.note);
  elsif not p_on then
    delete from public.creator_blocks b where b.creator_id = sender.id;
  end if;
  return query select sender.pseudonym, exists (select 1 from public.creator_blocks b where b.creator_id = sender.id);
end $$;
revoke all on function public.block_sender(uuid, boolean, text) from public, anon;
grant execute on function public.block_sender(uuid, boolean, text) to authenticated;

-- ---------------------------------------------------------------- rules before the first upload
alter table public.creator_profiles
  add column rules_version int not null default 0,
  add column rules_accepted_at timestamptz;

create function public.accept_upload_rules(p_version int) returns void
language plpgsql security definer set search_path = '' as $$
begin
  if p_version is null or p_version not between 1 and 1000 then raise exception 'unknown rules'; end if;
  update public.creator_profiles set rules_version = p_version, rules_accepted_at = now()
   where user_id = auth.uid() and rules_version < p_version;
  if not found and not exists (select 1 from public.creator_profiles where user_id = auth.uid()) then
    raise exception 'creator account required';
  end if;
end $$;
revoke all on function public.accept_upload_rules(int) from public, anon;
grant execute on function public.accept_upload_rules(int) to authenticated;

-- ---------------------------------------------------------------- sending in a sticker or a picture
alter table public.sticker_submissions add column kind text not null default 'sticker'
  check (kind in ('sticker', 'picture'));
comment on column public.sticker_submissions.kind is
  'sticker: published as it is, or not at all. picture: stickers are made from it.';

create function public.reserve_upload(p_kind text, p_source_url text, p_ai_generated boolean) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
  creator public.creator_profiles;
  needed int := public.people_upload_setting('rules', 0);
  reservation uuid;
begin
  if p_kind is null or p_kind not in ('sticker', 'picture') then raise exception 'unknown kind of upload'; end if;
  select * into creator from public.creator_profiles where user_id = auth.uid() for update;
  if creator.id is null or public.is_admin() then raise exception 'creator account required'; end if;
  if p_kind = 'picture' then
    if public.people_upload_setting('pictures', 0) = 0 then raise exception 'pictures are off'; end if;
    needed := greatest(needed, 1);
  end if;
  if creator.rules_version < needed then raise exception 'accept the upload rules'; end if;
  if (select count(*) from public.sticker_submissions where creator_id = creator.id
      and submitted_at > now() - interval '24 hours') >= public.people_upload_setting('per_day', 5) then
    raise exception 'daily submission limit';
  end if;
  insert into public.sticker_submissions(creator_id, source_url, ai_generated, kind)
    values (creator.id, p_source_url, p_ai_generated, p_kind) returning id into reservation;
  return reservation;
end $$;
revoke all on function public.reserve_upload(text, text, boolean) from public, anon;
grant execute on function public.reserve_upload(text, text, boolean) to authenticated;

create or replace function public.reserve_sticker(p_source_url text, p_ai_generated boolean) returns uuid
language sql security definer set search_path = '' as $$
  select public.reserve_upload('sticker', p_source_url, p_ai_generated)
$$;

-- What the app needs before it opens the screen, so it can say "2 left today" instead of failing.
create function public.upload_state() returns jsonb
language sql stable security definer set search_path = '' as $$
  select jsonb_build_object(
    'pictures', public.people_upload_setting('pictures', 0) > 0,
    'rules', greatest(1, public.people_upload_setting('rules', 0)),
    'rules_accepted', coalesce((select c.rules_version from public.creator_profiles c where c.user_id = auth.uid()), 0),
    'stopped', exists (select 1 from public.creator_blocks b join public.creator_profiles c on c.id = b.creator_id
                        where c.user_id = auth.uid()),
    'left_today', greatest(0, public.people_upload_setting('per_day', 5) - (
      select count(*) from public.sticker_submissions u join public.creator_profiles c on c.id = u.creator_id
       where c.user_id = auth.uid() and u.submitted_at > now() - interval '24 hours')))
$$;
revoke all on function public.upload_state() from public, anon;
grant execute on function public.upload_state() to authenticated;

-- One more column (kind), so the function is made again; an app reads the columns it knows.
drop function public.my_submissions();
create function public.my_submissions()
returns table(id uuid, submitted_at timestamptz, state text, sticker_id uuid, caption text, kind text)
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
         live.id, live.caption, u.kind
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

-- ---------------------------------------------------------------- the factory takes them in
-- A factory that knows only stickers must never see a picture: it would refuse it for its size.
create or replace function public.pending_creator_uploads(p_limit integer)
returns table(id uuid, source_url text)
language sql stable security definer set search_path = '' as $$
  select s.id, s.source_url from public.sticker_submissions s
  join storage.objects o on o.bucket_id = 'submissions' and o.name = s.id::text || '.webp'
  where s.source_id is null and not s.rejected and s.kind = 'sticker'
  order by s.submitted_at, s.id limit least(50, greatest(0, p_limit))
$$;

create function public.pending_people_pictures(p_limit integer)
returns table(id uuid, source_url text)
language sql stable security definer set search_path = '' as $$
  select s.id, s.source_url from public.sticker_submissions s
  join storage.objects o on o.bucket_id = 'submissions' and o.name = s.id::text || '.webp'
  where s.source_id is null and not s.rejected and s.kind = 'picture'
  order by s.submitted_at, s.id limit least(50, greatest(0, p_limit))
$$;
revoke all on function public.pending_people_pictures(integer) from public, anon, authenticated;
grant execute on function public.pending_people_pictures(integer) to service_role;

-- finish_creator_upload of 20261220000004 for both kinds. Same checks, in the same order.
create function public.finish_people_upload(p_kind text, p_id uuid, p_original text, p_sha text, p_phash text,
                                            p_bytes int, p_width int, p_height int)
returns text language plpgsql security definer set search_path = '' as $$
declare
  sub public.sticker_submissions;
  path text := 'creators/' || p_id::text || '/' || p_sha || '.webp';
  byline text;
  fresh uuid;
begin
  select * into sub from public.sticker_submissions where id = p_id for update;
  if not found or sub.kind <> p_kind or sub.rejected or sub.source_id is not null then return 'skipped'; end if;
  select pseudonym into byline from public.creator_profiles c
   where c.id = sub.creator_id and c.user_id is not null
     and not exists (select 1 from public.admins where user_id = c.user_id)
     and not exists (select 1 from public.creator_blocks b where b.creator_id = c.id);
  if byline is not null and p_bytes between 1 and (case p_kind when 'sticker' then 100000 else 500000 end)
     and p_width between 1 and 2048 and p_height between 1 and 2048 and p_original ~ '^[a-f0-9]{64}$'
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
        values (p_sha,path,'image/webp',p_width,p_height,p_bytes,'community',sub.source_url,
                case when sub.source_url is null then byline end,
                case p_kind when 'sticker' then 'creator' else 'person-picture' end,'new')
        on conflict (sha256) do nothing returning id into fresh;
    end if;
  end if;
  update public.sticker_submissions set rejected = fresh is null, source_id = fresh where id = p_id;
  return case when fresh is null then 'rejected' else 'queued' end;
end $$;
revoke all on function public.finish_people_upload(text,uuid,text,text,text,int,int,int) from public, anon, authenticated;
grant execute on function public.finish_people_upload(text,uuid,text,text,text,int,int,int) to service_role;

create or replace function public.finish_creator_upload(p_id uuid, p_original text, p_sha text, p_phash text, p_bytes int)
returns text language sql security definer set search_path = '' as $$
  select public.finish_people_upload('sticker', p_id, p_original, p_sha, p_phash, p_bytes, 512, 512)
$$;

-- ---------------------------------------------------------------- how long a picture is kept
-- The factory deletes these files; the rows stay. The file as it was sent goes as soon as it was taken in, because it may
-- still say where the photo was made. Our clean copy goes at once when it was refused at the door, otherwise 30 days after
-- it was sent, unless a sticker of it is public or it still waits. Only pictures: a sticker somebody made is kept as before.
create function public.people_pictures_to_delete(p_limit integer)
returns table(bucket text, name text)
language sql stable security definer set search_path = '' as $$
  select o.bucket_id, o.name
    from public.sticker_submissions u
    left join public.source_images i on i.id = u.source_id
    join storage.objects o on (o.bucket_id = 'submissions' and o.name = u.id::text || '.webp')
      or (o.bucket_id = 'sources' and o.name like 'creators/' || u.id::text || '/%'
          and (u.rejected or (u.submitted_at < now() - interval '30 days'
            and i.status in ('used', 'rejected', 'failed', 'taken_down')
            and not exists (select 1 from public.stickers s where s.source_id = i.id and s.status = 'published'))))
   where u.kind = 'picture' and (u.source_id is not null or u.rejected)
   order by u.submitted_at, o.bucket_id limit least(100, greatest(0, p_limit))
$$;
revoke all on function public.people_pictures_to_delete(integer) from public, anon, authenticated;
grant execute on function public.people_pictures_to_delete(integer) to service_role;
