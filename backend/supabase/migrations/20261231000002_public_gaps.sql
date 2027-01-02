-- Two things somebody with only the public key could do (found 31 Dec 2026).
--
-- 1. Empty the catalogue. Three different people hide a sticker, and an account without a name counts as a person but
--    costs nothing: three of them on one phone hid every sticker they reported. Now three reporters on fewer than three addresses
--    share the daily limit that urgent and unanswered reports already have (settings.report_clock.per_person, 5 a day
--    for one address). What is over it waits for an admin. Three people on three addresses hide anything, as before.
-- 2. See which admin decided about their pack. Creators may read the decision and the note; the row also held the
--    admin's id. It is still recorded, and only the server key reads it.
--
-- To undo: run reports_auto_hide of 20261204000001 again; grant select on public.creator_pack_reviews to authenticated.

create or replace function public.reports_auto_hide() returns trigger
language plpgsql security definer set search_path = public, pg_temp as $$
declare
  threshold int := public.moderation_threshold();
  reporters int;
  addresses int;
begin
  if new.status <> 'open' or threshold < 1 then
    return null;
  end if;
  -- Serialise reports on one target so two at once can't both count 4 and miss the 5th.
  perform pg_advisory_xact_lock(hashtextextended('report:' || new.target_id::text, 0));
  select count(distinct r.reporter) + count(*) filter (where r.reporter is null),
         count(distinct r.reporter_day) + count(*) filter (where r.reporter_day is null)
    into reporters, addresses
    from public.reports r
   where r.target_type = new.target_type and r.target_id = new.target_id and r.status = 'open';
  if reporters < threshold then
    return null;
  end if;
  if addresses < threshold then
    perform public.report_takes_down(new.id, 'reports');
  elsif new.target_type = 'sticker' then
    update public.stickers set status = 'hidden', hidden_reason = 'reports', hidden_at = now()
     where id = new.target_id and status = 'published';
  elsif new.target_type = 'pack' then
    update public.packs set status = 'hidden', hidden_reason = 'reports', hidden_at = now()
     where id = new.target_id and status = 'published';
  end if;
  return null;
end $$;

-- The admin's pages ask for these columns and not for reviewed_by.
revoke select on public.creator_pack_reviews from authenticated;
grant select (proposal_id, decision, title, note, pack_id, reviewed_at) on public.creator_pack_reviews to authenticated;
