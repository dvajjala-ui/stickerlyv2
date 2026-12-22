-- Review and promotion of creator pack proposals (TODO: accounts and uploads). Additive.
--
-- A proposal (20261220000005) stays immutable. An admin's decision lands in creator_pack_reviews, one per proposal.
-- Approving re-checks every member exactly as propose_creator_pack did (published, within the WhatsApp size limit,
-- the creator's own, not rejected, not taken down) at review time, takes a title the admin has read, and creates a
-- DRAFT manual pack attributed to the creator profile. Nothing goes public here: the admin publishes the draft with
-- the existing pack tools, after which the usual pack rating guard and moderation apply.

alter table public.packs add column if not exists creator_id uuid references public.creator_profiles(id);

create table public.creator_pack_reviews (
  proposal_id uuid primary key references public.creator_pack_proposals(id),
  decision text not null check (decision in ('approved','rejected')),
  title text check (title is null or (char_length(title) between 1 and 128 and title ~ '[^[:space:]]'
                                      and title !~ '[[:cntrl:]]')),
  note text check (note is null or char_length(note) <= 500),
  pack_id uuid references public.packs(id) on delete set null,
  reviewed_by uuid references auth.users(id) on delete set null,
  reviewed_at timestamptz not null default now(),
  check (decision = 'rejected' or (title is not null))
);
alter table public.creator_pack_reviews enable row level security;
revoke all on public.creator_pack_reviews from public, anon, authenticated;
grant select on public.creator_pack_reviews to authenticated, service_role;
create policy "admins read reviews" on public.creator_pack_reviews for select to authenticated
  using (public.is_admin());
-- A creator sees the decision on their own proposals (never who reviewed it: the admin app reads reviewed_by).
create policy "creators read own reviews" on public.creator_pack_reviews for select to authenticated
  using (proposal_id in (select p.id from public.creator_pack_proposals p
                         join public.creator_profiles c on c.id = p.creator_id where c.user_id = auth.uid()));

-- Admins read every proposal (creators keep reading only their own, 20261220000005).
create policy "admins read proposals" on public.creator_pack_proposals for select to authenticated
  using (public.is_admin());

create function public.review_creator_pack(p_proposal uuid, p_decision text, p_title text default null,
                                           p_note text default null) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
  prop public.creator_pack_proposals;
  clean_title text := nullif(btrim(coalesce(p_title, '')), '');
  matched integer;
  new_pack uuid;
  sid uuid;
  pos integer := 0;
begin
  if not public.is_admin() then raise exception 'admin required'; end if;
  if p_decision not in ('approved','rejected') then raise exception 'decision must be approved or rejected'; end if;
  select * into prop from public.creator_pack_proposals where id = p_proposal for update;
  if prop.id is null then raise exception 'no such proposal'; end if;
  if exists (select 1 from public.creator_pack_reviews where proposal_id = p_proposal) then
    raise exception 'proposal already reviewed';
  end if;

  if p_decision = 'rejected' then
    insert into public.creator_pack_reviews(proposal_id, decision, note, reviewed_by)
      values (p_proposal, 'rejected', nullif(btrim(coalesce(p_note, '')), ''), auth.uid());
    return null;
  end if;

  -- The creator's title is only a suggestion: the admin must type the title the pack will carry.
  if clean_title is null then raise exception 'a reviewed title is required'; end if;

  select count(*) into matched
    from public.stickers s
    join public.sticker_submissions u on u.source_id = s.source_id
    join public.source_images src on src.id = s.source_id
   where s.id = any(prop.sticker_ids) and s.status = 'published'
     and s.kind = prop.kind and s.rating = prop.rating
     and s.bytes <= case s.kind when 'static' then 100000 else 500000 end
     and u.creator_id = prop.creator_id and not u.rejected and src.status <> 'taken_down'
     and not exists (select 1 from public.takedowns t
                      where t.sha256 in (s.sha256, src.sha256) or t.source_url = src.source_url);
  if matched <> cardinality(prop.sticker_ids) then
    raise exception 'pack members changed since the proposal; reject it or ask for a new one';
  end if;

  insert into public.packs(title, kind, rating, pack_type, series, status, creator_id, cover_sticker_id)
    values (clean_title, prop.kind, prop.rating, 'manual', 'creator:' || prop.id::text, 'draft', prop.creator_id,
            prop.sticker_ids[1])
    returning id into new_pack;
  foreach sid in array prop.sticker_ids loop
    insert into public.pack_items(pack_id, sticker_id, position) values (new_pack, sid, pos);
    pos := pos + 1;
  end loop;

  insert into public.creator_pack_reviews(proposal_id, decision, title, note, pack_id, reviewed_by)
    values (p_proposal, 'approved', clean_title, nullif(btrim(coalesce(p_note, '')), ''), new_pack, auth.uid());
  return new_pack;
end $$;
revoke all on function public.review_creator_pack(uuid, text, text, text) from public, anon;
grant execute on function public.review_creator_pack(uuid, text, text, text) to authenticated;
