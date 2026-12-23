-- Whole sticker packs uploaded by the owner in the admin (owner, 23 Dec 2026). Additive.
--
-- An admin registers a pack and its files (create_owner_pack), then the browser sends each file once to the private
-- `sources` bucket as owner/<item id>.webp. "Sent" is read from storage, never from the browser, so a closed tab loses
-- nothing: registered files that did not arrive can be added again (check_owner_files finds them by hash).
-- The worker (stickerworker/owner_intake.py, service role) reads every sent file, applies the same hard rules as for
-- any other picture and calls finish_owner_item: published exactly as uploaded, or refused with a reason. When no file
-- is left to check, finish_owner_pack makes the pack public with the stickers that passed (at least 3).
-- Uploads are credited to the editorial creator profile when it exists. Who uploaded is not stored anywhere.
-- The worker does nothing until settings.owner_packs.enabled is true (the switch on the admin's Upload packs page).

create table public.owner_packs (
  id uuid primary key default gen_random_uuid(),
  title text not null check (char_length(title) between 1 and 128 and title ~ '[^[:space:]]' and title !~ '[[:cntrl:]]'),
  volume int not null default 1 check (volume between 1 and 99),
  kind text not null check (kind in ('static','animated')),
  rating text not null check (rating in ('general','adult')),
  category text not null check (category ~ '^[a-z0-9_-]{1,40}$'),
  source_url text check (length(source_url) <= 2048 and source_url ~ '^https://[^[:space:]]+$'),
  ai_generated boolean not null,
  state text not null default 'open' check (state in ('open','public','refused')),
  note text check (note is null or char_length(note) <= 200),   -- why it waits for the owner, or was refused
  pack_id uuid references public.packs(id) on delete set null,
  created_at timestamptz not null default now(),
  finished_at timestamptz,
  check (category <> 'adult' or rating = 'adult')
);
create index owner_packs_new on public.owner_packs(created_at desc);

create table public.owner_pack_items (
  id uuid primary key default gen_random_uuid(),
  owner_pack_id uuid not null references public.owner_packs(id) on delete cascade,
  position int not null check (position between 0 and 29),
  label text not null default '' check (char_length(label) <= 120),   -- file name, shown to admins only
  sha256 text not null check (sha256 ~ '^[0-9a-f]{64}$'),
  bytes int not null check (bytes between 1 and 500000),
  state text not null default 'pending' check (state in ('pending','public','refused')),
  reason text check (reason is null or char_length(reason) <= 200),
  sticker_id uuid references public.stickers(id) on delete set null,
  attempts int not null default 0,
  locked_until timestamptz,
  read_at timestamptz,       -- when the vision model read it: counted against settings.owner_packs.reads_per_day
  decided_at timestamptz,
  unique (owner_pack_id, position),
  check ((state = 'refused') = (reason is not null))
);
-- One row per file, whatever pack it is in. A file that could not be read or arrived damaged may be added again.
create unique index owner_items_sha on public.owner_pack_items(sha256)
  where reason is null or reason not in ('not_read','damaged');
create index owner_items_pending on public.owner_pack_items(owner_pack_id, position) where state = 'pending';
create index owner_items_sticker on public.owner_pack_items(sticker_id);

alter table public.owner_packs enable row level security;
alter table public.owner_pack_items enable row level security;
revoke all on public.owner_packs, public.owner_pack_items from public, anon, authenticated, service_role;
grant select on public.owner_packs, public.owner_pack_items to authenticated, service_role;
create policy "admins read owner packs" on public.owner_packs for select to authenticated using (public.is_admin());
create policy "admins read owner pack items" on public.owner_pack_items for select to authenticated using (public.is_admin());

insert into public.settings(key, value) values ('owner_packs', '{"enabled": false, "reads_per_day": 20}')
  on conflict (key) do nothing;

-- ---------------------------------------------------------------- admin side
create function public.owner_item_sent(p_item uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (select 1 from storage.objects o where o.bucket_id = 'sources' and o.name = 'owner/' || p_item::text || '.webp');
$$;
revoke all on function public.owner_item_sent(uuid) from public, anon, authenticated;

-- What is already known about these files. A file that is new gets no row.
create function public.check_owner_files(p_sha text[])
returns table(sha256 text, state text, item_id uuid, reason text)
language plpgsql stable security definer set search_path = '' as $$
begin
  if not public.is_admin() then raise exception 'admin required'; end if;
  if cardinality(p_sha) > 1000 then raise exception 'check at most 1000 files at once'; end if;
  return query
    select w.sha,
           case when i.state = 'refused' then 'refused'
                when i.state = 'pending' and not public.owner_item_sent(i.id) then 'resume'
                when i.id is not null then 'sent'
                when exists (select 1 from public.takedowns t where t.sha256 = w.sha) then 'taken_down'
                else 'known' end,
           i.id, i.reason
      from (select distinct unnest(p_sha) as sha) w
      left join public.owner_pack_items i on i.sha256 = w.sha
        and (i.reason is null or i.reason not in ('not_read','damaged'))
     where i.id is not null
        or exists (select 1 from public.takedowns t where t.sha256 = w.sha)
        or exists (select 1 from public.stickers s where s.sha256 = w.sha)
        or exists (select 1 from public.source_images s where s.sha256 = w.sha);
end $$;
revoke all on function public.check_owner_files(text[]) from public, anon;
grant execute on function public.check_owner_files(text[]) to authenticated;

-- One pack and all its files, or nothing. p_items: [{"sha256", "bytes", "label"}] in pack order.
create function public.create_owner_pack(p_title text, p_volume int, p_kind text, p_rating text, p_category text,
                                         p_source_url text, p_ai_generated boolean, p_items jsonb)
returns table(item_id uuid, item_sha256 text)
language plpgsql security definer set search_path = '' as $$
declare
  fresh uuid;
  hashes text[];
begin
  if not public.is_admin() then raise exception 'admin required'; end if;
  if jsonb_typeof(p_items) is distinct from 'array' or jsonb_array_length(p_items) not between 3 and 30 then
    raise exception 'a pack holds 3 to 30 stickers';
  end if;
  if exists (select 1 from jsonb_array_elements(p_items) e
              where (e->>'bytes')::int > case p_kind when 'static' then 100000 else 500000 end) then
    raise exception 'a file is over the WhatsApp size limit';
  end if;
  select array_agg(e->>'sha256') into hashes from jsonb_array_elements(p_items) e;
  if exists (select 1 from public.check_owner_files(hashes)) then
    raise exception 'some of these files are already here; add them again to refresh the list';
  end if;
  insert into public.owner_packs(title, volume, kind, rating, category, source_url, ai_generated)
    values (btrim(p_title), p_volume, p_kind, p_rating, p_category, nullif(btrim(p_source_url), ''), p_ai_generated)
    returning id into fresh;
  return query
    insert into public.owner_pack_items(owner_pack_id, position, label, sha256, bytes)
      select fresh, (e.at - 1)::int, left(coalesce(e.item->>'label', ''), 120), e.item->>'sha256', (e.item->>'bytes')::int
        from jsonb_array_elements(p_items) with ordinality as e(item, at)
      returning id, owner_pack_items.sha256;
end $$;
revoke all on function public.create_owner_pack(text, int, text, text, text, text, boolean, jsonb) from public, anon;
grant execute on function public.create_owner_pack(text, int, text, text, text, text, boolean, jsonb) to authenticated;

-- Go on without the files that never arrived. A pack none of whose files arrived disappears. Returns how many left.
create function public.drop_unsent_owner_items(p_pack uuid) returns integer
language plpgsql security definer set search_path = '' as $$
declare
  dropped integer;
begin
  if not public.is_admin() then raise exception 'admin required'; end if;
  delete from public.owner_pack_items i
   where i.owner_pack_id = p_pack and i.state = 'pending' and not public.owner_item_sent(i.id);
  get diagnostics dropped = row_count;
  delete from public.owner_packs p where p.id = p_pack and p.state = 'open'
     and not exists (select 1 from public.owner_pack_items i where i.owner_pack_id = p.id);
  return dropped;
end $$;
revoke all on function public.drop_unsent_owner_items(uuid) from public, anon;
grant execute on function public.drop_unsent_owner_items(uuid) to authenticated;

-- A pack held back for its title goes on with the next worker run once it has another one.
create function public.rename_owner_pack(p_pack uuid, p_title text) returns void
language plpgsql security definer set search_path = '' as $$
begin
  if not public.is_admin() then raise exception 'admin required'; end if;
  update public.owner_packs set title = btrim(p_title), note = null where id = p_pack and state = 'open';
  if not found then raise exception 'this pack is finished; rename it on the Packs page'; end if;
end $$;
revoke all on function public.rename_owner_pack(uuid, text) from public, anon;
grant execute on function public.rename_owner_pack(uuid, text) to authenticated;

create function public.list_owner_packs(p_limit int default 60) returns jsonb
language plpgsql stable security definer set search_path = '' as $$
begin
  if not public.is_admin() then raise exception 'admin required'; end if;
  return jsonb_build_object(
    'waiting', (select count(*) from public.owner_pack_items i where i.state = 'pending' and public.owner_item_sent(i.id)),
    'read_today', (select count(*) from public.owner_pack_items i
                    where i.read_at >= date_trunc('day', now() at time zone 'Asia/Kolkata') at time zone 'Asia/Kolkata'),
    'packs', coalesce((
      select jsonb_agg(to_jsonb(p) || jsonb_build_object('items', (
               select coalesce(jsonb_agg(jsonb_build_object(
                        'id', i.id, 'label', i.label, 'state', i.state, 'reason', i.reason, 'sha256', i.sha256,
                        'sent', i.state <> 'pending' or public.owner_item_sent(i.id),
                        'file_path', s.file_path) order by i.position), '[]'::jsonb)
                 from public.owner_pack_items i left join public.stickers s on s.id = i.sticker_id and s.status = 'published'
                where i.owner_pack_id = p.id)) order by p.created_at desc, p.volume)
        from (select * from public.owner_packs order by created_at desc limit least(greatest(p_limit, 1), 200)) p), '[]'::jsonb));
end $$;
revoke all on function public.list_owner_packs(int) from public, anon;
grant execute on function public.list_owner_packs(int) to authenticated;

-- ---------------------------------------------------------------- worker side (service role only)
-- The editorial profile, unless somebody made it an admin account: a byline must never point at an operator.
create function public.editorial_profile() returns uuid
language sql stable security definer set search_path = '' as $$
  select c.id from public.creator_profiles c
   where c.pseudonym = 'StickerDock (editorial)'
     and not exists (select 1 from public.admins a where a.user_id = c.user_id);
$$;
revoke all on function public.editorial_profile() from public, anon, authenticated;

create function public.claim_owner_items(p_limit int, p_lease_seconds int default 900)
returns table(id uuid, sha256 text, bytes int, attempts int, kind text, rating text, category text, source_url text)
language plpgsql security definer set search_path = '' as $$
#variable_conflict use_column
begin
  return query
  with next as (
    select i.id from public.owner_pack_items i join public.owner_packs p on p.id = i.owner_pack_id
     where i.state = 'pending' and (i.locked_until is null or i.locked_until < now()) and public.owner_item_sent(i.id)
     order by p.created_at, p.volume, i.position
     limit least(greatest(p_limit, 0), 100)
     for update of i skip locked
  )
  update public.owner_pack_items i
     set attempts = i.attempts + 1, locked_until = now() + make_interval(secs => p_lease_seconds)
    from next, public.owner_packs p
   where i.id = next.id and p.id = i.owner_pack_id
  returning i.id, i.sha256, i.bytes, i.attempts, p.kind, p.rating, p.category, p.source_url;
end $$;
revoke all on function public.claim_owner_items(int, int) from public, anon, authenticated;
grant execute on function public.claim_owner_items(int, int) to service_role;

-- Not decided this time. p_minutes 0: not this file's fault (no budget left), its attempt is handed back.
create function public.release_owner_item(p_item uuid, p_minutes int default 0) returns void
language sql security definer set search_path = '' as $$
  update public.owner_pack_items
     set locked_until = case when p_minutes > 0 then now() + make_interval(mins => p_minutes) end,
         attempts = case when p_minutes > 0 then attempts else greatest(0, attempts - 1) end
   where id = p_item and state = 'pending';
$$;
revoke all on function public.release_owner_item(uuid, int) from public, anon, authenticated;
grant execute on function public.release_owner_item(uuid, int) to service_role;

-- Decide one file. p_reason null = publish. p_source carries what the reading found (source_images columns), p_sticker
-- what goes public (stickers columns). Kind, lane, category, credit and the AI label always come from the pack row.
-- Takedowns and duplicates are checked again here, in the transaction that publishes.
create function public.finish_owner_item(p_item uuid, p_reason text, p_source jsonb, p_sticker jsonb) returns text
language plpgsql security definer set search_path = '' as $$
declare
  it public.owner_pack_items;
  pk public.owner_packs;
  src public.source_images;
  st public.stickers;
  why text := nullif(btrim(coalesce(p_reason, '')), '');
  byline text;
  new_source uuid;
  new_sticker uuid;
begin
  select * into it from public.owner_pack_items where id = p_item for update;
  if not found or it.state <> 'pending' then return 'skipped'; end if;
  select * into pk from public.owner_packs where id = it.owner_pack_id;
  src := jsonb_populate_record(null::public.source_images, coalesce(p_source, '{}'::jsonb));
  st := jsonb_populate_record(null::public.stickers, coalesce(p_sticker, '{}'::jsonb));

  if why is null then
    if p_source is null or p_sticker is null or src.analysis is null then raise exception 'publishing needs a reading'; end if;
    if exists (select 1 from public.takedowns t where t.sha256 = it.sha256 or t.source_url = pk.source_url
                 or case when t.phash ~ '^[a-f0-9]{16}$' and src.phash ~ '^[a-f0-9]{16}$'
                      then bit_count(('x' || t.phash)::bit(64) # ('x' || src.phash)::bit(64)) <= 8 else false end) then
      why := 'taken_down';
    elsif exists (select 1 from public.stickers s where s.sha256 = it.sha256) then
      why := 'duplicate';
    elsif not exists (select 1 from storage.objects o where o.bucket_id = 'stickers' and o.name = st.file_path) then
      raise exception 'missing sticker file';
    end if;
  end if;

  if p_source is not null and (why is null or why not in ('taken_down','duplicate')) then
    select c.pseudonym into byline from public.creator_profiles c where c.id = public.editorial_profile();
    -- The pack's credit goes in page_url: a takedown records source_url, and one sticker taken down must not block
    -- everything else that carries the same credit.
    insert into public.source_images(sha256, phash, storage_path, mime, width, height, bytes, frames, duration_ms, site,
        page_url, author, collector, status, last_error, ocr_text, analysis, kind, has_text, language, category, mood,
        tags, emojis, description, nsfw, minors, real_person, public_figure, sticker_score, analyzed_at)
      values (it.sha256, src.phash, 'owner/' || it.id::text || '.webp', 'image/webp', 512, 512, it.bytes,
        coalesce(src.frames, 1), coalesce(src.duration_ms, 0), 'stickerdock', pk.source_url,
        case when pk.source_url is null then byline end, 'owner',
        case when why is null then 'used' else 'rejected' end, why, src.ocr_text, src.analysis, src.kind, src.has_text,
        src.language, src.category, coalesce(src.mood, '{}'), coalesce(src.tags, '{}'), coalesce(src.emojis, '{}'),
        src.description, src.nsfw, src.minors, src.real_person, src.public_figure, src.sticker_score, now())
      on conflict (sha256) do nothing returning id into new_source;
    if new_source is null then why := coalesce(why, 'duplicate'); end if;
  end if;

  if why is null then
    insert into public.stickers(source_id, recipe, kind, rating, category, caption, language, tags, emojis, description,
        topic, file_path, sha256, phash, bytes, ai_generated, credit, quality, rank, status, quality_score,
        quality_reasons, quality_signals, render_phash)
      values (new_source, 'upload', pk.kind, pk.rating, pk.category, st.caption, st.language, coalesce(st.tags, '{}'),
        coalesce(st.emojis, '{}'), st.description, st.topic, st.file_path, it.sha256, src.phash, it.bytes,
        pk.ai_generated, jsonb_strip_nulls(jsonb_build_object(
          'site', coalesce(substring(pk.source_url from '^https://(?:www\.)?([^/?#:]+)'), 'StickerDock'), 'url', pk.source_url,
          'author', case when pk.source_url is null then byline end)),
        st.quality, coalesce(st.rank, 0), 'published', st.quality_score, coalesce(st.quality_reasons, '{}'),
        st.quality_signals, st.render_phash)
      returning id into new_sticker;
  end if;

  update public.owner_pack_items
     set state = case when why is null then 'public' else 'refused' end, reason = left(why, 200), sticker_id = new_sticker,
         locked_until = null, decided_at = now(), read_at = case when src.analysis is not null then now() end
   where id = p_item;
  return case when why is null then 'public' else 'refused' end;
end $$;
revoke all on function public.finish_owner_item(uuid, text, jsonb, jsonb) from public, anon, authenticated;
grant execute on function public.finish_owner_item(uuid, text, jsonb, jsonb) to service_role;

-- Packs whose files are all decided and whose title is not waiting for the owner.
create function public.ready_owner_packs() returns table(id uuid, title text, volume int, rating text)
language sql stable security definer set search_path = '' as $$
  select p.id, p.title, p.volume, p.rating from public.owner_packs p
   where p.state = 'open' and p.note is null
     and not exists (select 1 from public.owner_pack_items i where i.owner_pack_id = p.id and i.state = 'pending')
   order by p.created_at, p.volume limit 50;
$$;
revoke all on function public.ready_owner_packs() from public, anon, authenticated;
grant execute on function public.ready_owner_packs() to service_role;

-- p_note: hold the pack for the owner instead (its title breaks a rule). Returns the public pack, or null.
create function public.finish_owner_pack(p_pack uuid, p_note text default null) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
  pk public.owner_packs;
  members uuid[];
  fresh uuid;
begin
  select * into pk from public.owner_packs where id = p_pack for update;
  if not found or pk.state <> 'open' then return null; end if;
  if exists (select 1 from public.owner_pack_items i where i.owner_pack_id = p_pack and i.state = 'pending') then
    raise exception 'files are still waiting';
  end if;
  if nullif(btrim(coalesce(p_note, '')), '') is not null then
    update public.owner_packs set note = left(btrim(p_note), 200) where id = p_pack;
    return null;
  end if;
  -- Only what is public right now: a sticker reported or taken down since it passed is left out.
  select array_agg(s.id order by i.position) into members
    from public.owner_pack_items i join public.stickers s on s.id = i.sticker_id
   where i.owner_pack_id = p_pack and s.status = 'published' and s.kind = pk.kind and s.rating = pk.rating;
  if coalesce(cardinality(members), 0) < 3 then
    update public.owner_packs set state = 'refused', note = 'too_few', finished_at = now() where id = p_pack;
    return null;
  end if;
  insert into public.packs(title, kind, rating, category, pack_type, series, volume, status, published_at, creator_id,
                           cover_sticker_id)
    values (left(pk.title || case when pk.volume > 1 then ' Vol ' || pk.volume else '' end, 128), pk.kind, pk.rating,
            pk.category, 'manual', 'owner:' || pk.id::text, pk.volume, 'published', now(), public.editorial_profile(), members[1])
    returning id into fresh;
  insert into public.pack_items(pack_id, sticker_id, position)
    select fresh, m.id, (m.at - 1)::int from unnest(members) with ordinality as m(id, at);
  update public.owner_packs set state = 'public', pack_id = fresh, finished_at = now() where id = p_pack;
  return fresh;
end $$;
revoke all on function public.finish_owner_pack(uuid, text) from public, anon, authenticated;
grant execute on function public.finish_owner_pack(uuid, text) to service_role;

-- ---------------------------------------------------------------- byline
-- Same columns as before (20261220000001), with the owner's uploads under the editorial pseudonym.
create or replace view public.discover_creators with (security_barrier = true) as
  select s.id as sticker_id, c.pseudonym
    from public.stickers s
    join public.sticker_submissions u on u.source_id = s.source_id
    join public.creator_profiles c on c.id = u.creator_id
   where s.status = 'published'
  union all
  select s.id, c.pseudonym
    from public.owner_pack_items i
    join public.stickers s on s.id = i.sticker_id
    -- The editorial_profile() rule, written out: a view runs its functions as the reader, who may not call it.
    join public.creator_profiles c on c.pseudonym = 'StickerDock (editorial)'
     and not exists (select 1 from public.admins a where a.user_id = c.user_id)
   where s.status = 'published';
