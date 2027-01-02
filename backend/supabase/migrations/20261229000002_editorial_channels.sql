-- TODO 46. Named StickerDock channels are editorial labels. They have no login or private creator data.
create table public.editorial_channels (
  id uuid primary key default gen_random_uuid(),
  name text not null check (
    char_length(name) between 2 and 40 and name = btrim(name) and name ~ '[^[:space:]]'
    and name !~ '[[:cntrl:]@]' and name !~* '^stickerdock'
  )
);
create unique index editorial_channels_name on public.editorial_channels (lower(name));
alter table public.editorial_channels enable row level security;
revoke all on public.editorial_channels from public, anon, authenticated, service_role;

alter table public.owner_packs add column editorial_channel_id uuid references public.editorial_channels(id);

create function public.create_editorial_channel(p_name text) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
  channel_id uuid;
begin
  if not public.is_admin() then raise exception 'admin required'; end if;
  insert into public.editorial_channels(name) values (regexp_replace(btrim(p_name), '[ ]+', ' ', 'g'))
    returning id into channel_id;
  return channel_id;
end $$;

create function public.list_editorial_channels() returns table(id uuid, name text)
language plpgsql stable security definer set search_path = '' as $$
begin
  if not public.is_admin() then raise exception 'admin required'; end if;
  return query select c.id, c.name from public.editorial_channels c order by lower(c.name), c.id;
end $$;

-- Keep the existing owner upload RPC. Register the new pack and its channel together before any file can arrive.
create function public.create_channel_owner_pack(
  p_channel uuid, p_title text, p_volume int, p_kind text, p_rating text, p_category text,
  p_source_url text, p_ai_generated boolean, p_items jsonb
) returns table(item_id uuid, item_sha256 text)
language plpgsql security definer set search_path = '' as $$
declare
  item_ids uuid[];
  item_hashes text[];
begin
  if not public.is_admin() then raise exception 'admin required'; end if;
  if not exists (select 1 from public.editorial_channels c where c.id = p_channel) then
    raise exception 'channel not found';
  end if;
  select array_agg(i.item_id order by i.item_id), array_agg(i.item_sha256 order by i.item_id)
    into item_ids, item_hashes
    from public.create_owner_pack(p_title, p_volume, p_kind, p_rating, p_category, p_source_url, p_ai_generated, p_items) i;
  update public.owner_packs
    set editorial_channel_id = p_channel
    where id = (select owner_pack_id from public.owner_pack_items where id = item_ids[1]);
  return query select i.id, i.sha from unnest(item_ids, item_hashes) as i(id, sha);
end $$;

revoke all on function public.create_editorial_channel(text), public.list_editorial_channels(),
  public.create_channel_owner_pack(uuid, text, int, text, text, text, text, boolean, jsonb) from public, anon, authenticated;
grant execute on function public.create_editorial_channel(text), public.list_editorial_channels(),
  public.create_channel_owner_pack(uuid, text, int, text, text, text, text, boolean, jsonb) to authenticated;

-- Add the editorial label after the worker links the approved sticker. Keep the source fields as they arrived.
create function public.label_editorial_channel_sticker() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  update public.stickers s
     set credit = coalesce(s.credit, '{}'::jsonb) || jsonb_build_object('editorial_channel', 'StickerDock · ' || c.name)
    from public.owner_packs p join public.editorial_channels c on c.id = p.editorial_channel_id
   where s.id = new.sticker_id and p.id = new.owner_pack_id;
  return new;
end $$;
revoke all on function public.label_editorial_channel_sticker() from public, anon, authenticated;
create trigger owner_item_editorial_channel after update of sticker_id on public.owner_pack_items
  for each row when (new.sticker_id is not null and new.sticker_id is distinct from old.sticker_id)
  execute function public.label_editorial_channel_sticker();

-- Keep the public creator view in agreement with the credit payload.
create or replace view public.discover_creators with (security_barrier = true) as
  select s.id as sticker_id, c.pseudonym
    from public.stickers s
    join public.sticker_submissions u on u.source_id = s.source_id
    join public.creator_profiles c on c.id = u.creator_id
   where s.status = 'published'
  union all
  select s.id, coalesce('StickerDock · ' || ch.name, c.pseudonym)
    from public.owner_pack_items i
    join public.owner_packs p on p.id = i.owner_pack_id
    join public.stickers s on s.id = i.sticker_id
    left join public.editorial_channels ch on ch.id = p.editorial_channel_id
    left join public.creator_profiles c on ch.id is null and c.pseudonym = 'StickerDock (editorial)'
      and not exists (select 1 from public.admins a where a.user_id = c.user_id)
   where s.status = 'published' and (ch.id is not null or c.id is not null);
