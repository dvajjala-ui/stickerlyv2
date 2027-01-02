-- An admin's removal is permanent for this pack's public membership. The sticker can stay
-- public on its own and in other packs. Keep the IDs even if a pack or sticker is later
-- deleted, since a phone can be offline when the removal happens.
create table public.pack_item_removals (
  pack_id uuid not null,
  sticker_id uuid not null,
  sha256 text not null,
  removed_at timestamptz not null default now(),
  primary key (pack_id, sticker_id)
);
alter table public.pack_item_removals enable row level security;
revoke all on public.pack_item_removals from public, anon, authenticated, service_role;
grant select on public.pack_item_removals to service_role;

create function public.discover_pack_removals(p_pack uuid)
returns table(sticker_id uuid, sha256 text)
language sql stable security definer set search_path = public, pg_temp as $$
  select r.sticker_id, r.sha256 from public.pack_item_removals r where r.pack_id = p_pack
  order by r.sticker_id;
$$;
revoke all on function public.discover_pack_removals(uuid) from public, anon, authenticated;
grant execute on function public.discover_pack_removals(uuid) to anon, authenticated;

-- Serialize writes that may reintroduce a member with the removal action. The compose job
-- reads removals before choosing candidates, but an already-running job can still be stale.
create function public.keep_pack_item_removal() returns trigger
language plpgsql security definer set search_path = public, pg_temp as $$
begin
  if tg_op = 'UPDATE' then
    if (new.pack_id, new.sticker_id) = (old.pack_id, old.sticker_id) then
      return new;
    end if;
  end if;
  perform 1 from public.packs where id = new.pack_id for update;
  if exists (
    select 1 from public.pack_item_removals where pack_id = new.pack_id and sticker_id = new.sticker_id
  ) then
    if public.is_admin() then
      raise exception 'This sticker was removed from this public pack';
    end if;
    return null;
  end if;
  return new;
end $$;
revoke all on function public.keep_pack_item_removal() from public, anon, authenticated;
create trigger keep_pack_item_removal before insert or update of pack_id, sticker_id on public.pack_items
  for each row execute function public.keep_pack_item_removal();

-- Reconcile metadata in the pack's usual update during a removal, and guard against an
-- in-flight compose run writing its old cover, status, or version back after a removal.
create function public.protect_moderated_pack_metadata() returns trigger
language plpgsql security definer set search_path = public, pg_temp as $$
begin
  if not exists (select 1 from public.pack_item_removals where pack_id = new.id) then
    return new;
  end if;
  if exists (select 1 from public.pack_item_removals where pack_id = new.id and sticker_id = new.cover_sticker_id) then
    select s.id into new.cover_sticker_id
    from public.pack_items i join public.stickers s on s.id = i.sticker_id
    where i.pack_id = new.id and s.status = 'published' and s.rating = new.rating and s.kind = new.kind
    order by i.position, s.id limit 1;
  end if;
  if new.status = 'published' and (
    select count(*) from public.pack_items i join public.stickers s on s.id = i.sticker_id
    where i.pack_id = new.id and s.status = 'published' and s.rating = new.rating and s.kind = new.kind
  ) < 3 then
    new.status := 'draft';
  end if;
  new.version := greatest(new.version, old.version);
  return new;
end $$;
revoke all on function public.protect_moderated_pack_metadata() from public, anon, authenticated;
-- Its name sorts before packs_meta_version so that trigger sees the repaired fields.
create trigger pack_guard_moderation before update on public.packs
  for each row execute function public.protect_moderated_pack_metadata();

create function public.remove_public_pack_sticker(p_pack uuid, p_sticker uuid)
returns text
language plpgsql security definer set search_path = public, pg_temp as $$
declare
  current_status text;
  first_published timestamptz;
begin
  if not public.is_admin() then
    raise exception 'admin required';
  end if;
  select status, published_at into current_status, first_published from public.packs where id = p_pack for update;
  if exists (select 1 from public.pack_item_removals where pack_id = p_pack and sticker_id = p_sticker) then
    return 'already_removed';
  end if;
  if current_status is distinct from 'published'
     and not coalesce(current_status = 'hidden' and first_published is not null, false) then
    raise exception 'This pack is not public or hidden by reports';
  end if;
  if not exists (select 1 from public.pack_items where pack_id = p_pack and sticker_id = p_sticker) then
    raise exception 'This sticker is no longer in the pack';
  end if;
  insert into public.pack_item_removals (pack_id, sticker_id, sha256)
  select p_pack, id, sha256 from public.stickers where id = p_sticker;
  delete from public.pack_items where pack_id = p_pack and sticker_id = p_sticker;
  if not found then
    raise exception 'This sticker is no longer in the pack';
  end if;
  if (select status from public.packs where id = p_pack) = 'draft' then
    return 'unpublished';
  end if;
  return 'removed';
end $$;
revoke all on function public.remove_public_pack_sticker(uuid, uuid) from public, anon, authenticated;
grant execute on function public.remove_public_pack_sticker(uuid, uuid) to authenticated;
