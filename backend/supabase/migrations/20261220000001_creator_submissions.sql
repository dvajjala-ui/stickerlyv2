-- Opt-in profiles. Never copy Auth email, metadata or uid into public attribution.
-- A service operator can create ONE separate, non-admin editorial profile by
-- inserting (user_id, pseudonym) = (<Auth id>, 'StickerDock (editorial)').
create table public.creator_profiles (
  id uuid primary key default gen_random_uuid(),
  user_id uuid unique references auth.users(id) on delete set null,
  pseudonym text not null unique default ('maker_' || left(replace(gen_random_uuid()::text, '-', ''), 12))
    check (pseudonym ~ '^maker_[a-f0-9]{12}$' or pseudonym = 'StickerDock (editorial)')
);
alter table public.creator_profiles enable row level security;
revoke all on public.creator_profiles from public, anon, authenticated;
grant select on public.creator_profiles to authenticated;
grant select, insert on public.creator_profiles to service_role;
create policy "read own profile" on public.creator_profiles for select to authenticated
  using (user_id = auth.uid());

create function public.join_creators() returns text
language plpgsql security definer set search_path = '' as $$
begin
  if auth.uid() is null or public.is_admin() then raise exception 'creator account required'; end if;
  insert into public.creator_profiles(user_id) values (auth.uid()) on conflict (user_id) do nothing;
  return (select pseudonym from public.creator_profiles where user_id = auth.uid());
end $$;
revoke all on function public.join_creators() from public, anon;
grant execute on function public.join_creators() to authenticated;

-- Only a trusted processor may reject or attach a fresh source. Before linking,
-- verify the bytes, strip metadata, validate credit and AI provenance, check
-- takedowns and duplicates, and stage a private sources copy. Never attribute an
-- existing source to a duplicate submitter. Run normal worker safety checks.
create table public.sticker_submissions (
  id uuid primary key default gen_random_uuid(),
  creator_id uuid not null references public.creator_profiles(id),
  submitted_at timestamptz not null default now(),
  source_url text check (length(source_url) <= 2048 and source_url ~ '^https://[^[:space:]]+$'),
  ai_generated boolean not null,
  rejected boolean not null default false,
  source_id uuid unique references public.source_images(id),
  check (not rejected or source_id is null)
);
create index submissions_by_creator on public.sticker_submissions(creator_id, submitted_at);
alter table public.sticker_submissions enable row level security;
revoke all on public.sticker_submissions from public, anon, authenticated;
grant select on public.sticker_submissions to authenticated;
grant select, update(source_id, rejected) on public.sticker_submissions to service_role;
create policy "read own submissions" on public.sticker_submissions for select to authenticated
  using (creator_id in (select id from public.creator_profiles where user_id = auth.uid()));

-- Null URL declares original work. Upload once to submissions/<returned uuid>.webp.
create function public.reserve_sticker(p_source_url text, p_ai_generated boolean) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
  creator uuid;
  reservation uuid;
begin
  select id into creator from public.creator_profiles where user_id = auth.uid() for update;
  if creator is null or public.is_admin() then raise exception 'creator account required'; end if;
  if (select count(*) from public.sticker_submissions where creator_id = creator
      and submitted_at > now() - interval '24 hours') >= 5 then
    raise exception 'daily submission limit';
  end if;
  insert into public.sticker_submissions(creator_id, source_url, ai_generated)
    values (creator, p_source_url, p_ai_generated) returning id into reservation;
  return reservation;
end $$;
revoke all on function public.reserve_sticker(text, boolean) from public, anon;
grant execute on function public.reserve_sticker(text, boolean) to authenticated;

insert into storage.buckets(id, name, public, file_size_limit, allowed_mime_types)
  values ('submissions', 'submissions', false, 500000, array['image/webp']);
create policy "upload reserved sticker" on storage.objects for insert to authenticated
  with check (bucket_id = 'submissions' and not public.is_admin() and exists (
    select 1 from public.sticker_submissions s
    join public.creator_profiles c on c.id = s.creator_id
     where c.user_id = auth.uid() and storage.objects.name = s.id::text || '.webp'
       and s.source_id is null and not s.rejected and s.submitted_at > now() - interval '1 hour'
  ));

-- Deliberately owner-executed projection. No grants to private rows are needed.
create view public.discover_creators with (security_barrier = true) as
  select s.id as sticker_id, c.pseudonym
    from public.stickers s
    join public.sticker_submissions u on u.source_id = s.source_id
    join public.creator_profiles c on c.id = u.creator_id
   where s.status = 'published';
revoke all on public.discover_creators from public, anon, authenticated;
grant select on public.discover_creators to anon, authenticated;
