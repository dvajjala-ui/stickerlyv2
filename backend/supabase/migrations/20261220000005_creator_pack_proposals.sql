-- Private, immutable proposals. Existing pack tools may publish drafts directly,
-- so never put unmoderated titles in packs. Any future promotion must review
-- the title and revalidate membership, attribution and rating at that time.
create table public.creator_pack_proposals (
  id uuid primary key default gen_random_uuid(),
  creator_id uuid not null references public.creator_profiles(id),
  submitted_at timestamptz not null default now(),
  title text not null check (char_length(title) between 1 and 128 and title ~ '[^[:space:]]'
                              and title !~ '[[:cntrl:]]'),
  kind text not null check (kind in ('static','animated')),
  rating text not null check (rating in ('general','adult')),
  sticker_ids uuid[] not null check (array_ndims(sticker_ids) = 1 and cardinality(sticker_ids) between 3 and 30)
);
create index proposals_by_creator on public.creator_pack_proposals(creator_id, submitted_at);
alter table public.creator_pack_proposals enable row level security;
revoke all on public.creator_pack_proposals from public, anon, authenticated;
grant select on public.creator_pack_proposals to authenticated, service_role;
create policy "read own proposals" on public.creator_pack_proposals for select to authenticated
  using (creator_id in (select id from public.creator_profiles where user_id = auth.uid()));

create function public.propose_creator_pack(p_title text, p_sticker_ids uuid[]) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
  creator uuid;
  proposal uuid;
  pack_kind text;
  pack_rating text;
  matched integer;
begin
  select id into creator from public.creator_profiles where user_id = auth.uid() for update;
  if creator is null or public.is_admin() then raise exception 'creator account required'; end if;
  if p_sticker_ids is null or cardinality(p_sticker_ids) not between 3 and 30
     or array_ndims(p_sticker_ids) <> 1 then raise exception 'invalid pack size'; end if;
  if (select count(*) from public.creator_pack_proposals where creator_id = creator
      and submitted_at > now() - interval '24 hours') >= 5 then
    raise exception 'daily proposal limit';
  end if;

  -- Each unique sticker matches at most once. Missing, repeated, null, foreign,
  -- hidden or mixed members all fail the same comparison. Keep input order on disk.
  select kind, rating, count(*) into pack_kind, pack_rating, matched
    from (
      select s.kind, s.rating
        from public.stickers s
        join public.sticker_submissions u on u.source_id = s.source_id
        join public.source_images src on src.id = s.source_id
       where s.id = any(p_sticker_ids) and s.status = 'published'
         and s.bytes <= case s.kind when 'static' then 100000 else 500000 end
         and u.creator_id = creator and not u.rejected and src.status <> 'taken_down'
         and not exists (select 1 from public.takedowns t
                          where t.sha256 in (s.sha256, src.sha256) or t.source_url = src.source_url)
       order by s.id for share of s, u, src
    ) eligible
   group by kind, rating
   having count(*) = cardinality(p_sticker_ids);
  if matched is null then raise exception 'invalid pack members'; end if;

  insert into public.creator_pack_proposals(creator_id,title,kind,rating,sticker_ids)
    values (creator,btrim(p_title),pack_kind,pack_rating,p_sticker_ids) returning id into proposal;
  return proposal;
end $$;
revoke all on function public.propose_creator_pack(text,uuid[]) from public, anon;
grant execute on function public.propose_creator_pack(text,uuid[]) to authenticated;
