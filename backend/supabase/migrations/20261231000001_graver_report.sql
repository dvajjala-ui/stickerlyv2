-- A second report that is worse than the first (found 31 Dec 2026). submit_report gave a person who reported the same thing
-- again the number they already had and dropped the rest. So "Something else" followed by "Involves a child" left the
-- item public, and the admin never saw "minor". People behind one address count as one person here, so a second
-- person at home was dropped as well.
--
-- Now a graver reason replaces the milder one and hides the item exactly as a first report would: the same switches and
-- the same daily limit. "minor" is above "sexual", and both are above the rest. A milder repeat lowers nothing. What they
-- wrote, and the reason that was replaced, stay readable in details. The number stays the same.
--
-- The guard against floods made the same mistake: fifty harmless reports in an hour kept out a grave one. It now counts
-- only reports that are at least as grave. And report_content no longer keeps a report about something that does not exist.
--
-- Functions and one trigger only: no table, row, name, argument or answer changes.
-- To undo: drop trigger reports_urgent_again, run submit_report of 20261230000001 and report_content of 20261204000001
-- again, then drop report_rank.

create function public.report_rank(p_reason text) returns int
language sql immutable parallel safe set search_path = public, pg_temp as $$
  select case p_reason when 'minor' then 2 when 'sexual' then 1 else 0 end;
$$;
revoke all on function public.report_rank(text) from public, anon, authenticated;

-- The rule for a first report (report_urgent, 20261230000001), also when the reason changes later.
create trigger reports_urgent_again after update of reason on public.reports
  for each row when (new.reason is distinct from old.reason) execute function public.report_urgent();

create or replace function public.submit_report(target_type text, target_id uuid, reason text, details text default '', contact_email text default null)
returns table (ticket text, due_at timestamptz)
language plpgsql security definer set search_path = public, pg_temp as $$
#variable_conflict use_column
declare
  mail text := nullif(trim(submit_report.contact_email), '');
  said text := nullif(trim(left(coalesce(submit_report.details, ''), 500)), '');
  who text := public.reporter_key(submit_report.target_id);
  hours int := greatest(public.report_clock_setting('hours', 24), 1);
  r public.reports;
begin
  if not ((submit_report.target_type = 'sticker' and exists (select 1 from public.stickers s where s.id = submit_report.target_id))
       or (submit_report.target_type = 'pack' and exists (select 1 from public.packs p where p.id = submit_report.target_id))) then
    raise exception 'nothing to report';
  end if;
  perform pg_advisory_xact_lock(hashtextextended('report:' || submit_report.target_id::text, 0));
  select * into r from public.reports x
   where x.target_type = submit_report.target_type and x.target_id = submit_report.target_id and x.status = 'open'
     and x.reporter = who and (mail is null or x.contact_email is null or lower(x.contact_email) = lower(mail))
   order by x.created_at limit 1;
  if found then
    if public.report_rank(submit_report.reason) > public.report_rank(r.reason) then
      -- An admin who had looked, looked at something milder: the hours start again. A clock that still runs is not set back.
      -- A report that has hidden something stays on the day it did so, or raising it would make room for more.
      update public.reports x set
             reason = submit_report.reason,
             details = left(concat_ws(' ', left(said, 420), '(before: ' || r.reason || coalesce(': ' || r.details, '') || ')'), 500),
             due_at = case when r.first_seen_at is null and r.answered_at is null and r.due_at is not null then r.due_at
                           else now() + make_interval(hours => hours) end,
             first_seen_at = null,
             answered_at = null,
             reporter_day = case when r.took_down_at is null then public.reporter_day_key() else r.reporter_day end
       where x.id = r.id returning * into r;
    else
      if submit_report.reason is distinct from r.reason then
        said := '(also ' || submit_report.reason || coalesce(': ' || said, '') || ')';
      end if;
      if position(said in coalesce(r.details, '')) = 0 then
        update public.reports x set details = left(concat_ws(' ', r.details, said), 500) where x.id = r.id;
      end if;
    end if;
    if mail is not null and r.contact_email is null then
      update public.reports x set contact_email = mail where x.id = r.id;
      insert into public.report_mails(report_id, kind, body) values (r.id, 'received', public.report_received_text(r.due_at));
    end if;
    return query select r.ticket, r.due_at;
    return;
  end if;
  if (select count(*) from public.reports x where x.target_id = submit_report.target_id and x.created_at > now() - interval '1 hour'
        and public.report_rank(x.reason) >= public.report_rank(submit_report.reason)) > 50 then
    raise exception 'too many reports, try again later';
  end if;
  insert into public.reports as x (target_type, target_id, reason, details, reporter, contact_email)
  values (submit_report.target_type, submit_report.target_id, submit_report.reason, said, who, mail)
  returning * into r;
  if mail is not null then
    insert into public.report_mails(report_id, kind, body) values (r.id, 'received', public.report_received_text(r.due_at));
  end if;
  return query select r.ticket, r.due_at;
end $$;

-- For apps from before the numbers. It answers nothing, so what it leaves out it leaves out silently, as before.
create or replace function public.report_content(target_type text, target_id uuid, reason text, details text default '')
returns void
language plpgsql security definer set search_path = public, pg_temp as $$
begin
  if target_type not in ('sticker','pack') then raise exception 'bad target'; end if;
  if not (exists (select 1 from public.stickers s where report_content.target_type = 'sticker' and s.id = report_content.target_id)
       or exists (select 1 from public.packs p where report_content.target_type = 'pack' and p.id = report_content.target_id)) then
    return;
  end if;
  if (select count(*) from public.reports r where r.target_id = report_content.target_id and r.created_at > now() - interval '1 hour'
        and public.report_rank(r.reason) >= public.report_rank(report_content.reason)) > 50 then
    return; -- flood guard
  end if;
  insert into public.reports(target_type, target_id, reason, details, reporter)
  values (report_content.target_type, report_content.target_id, report_content.reason,
          nullif(left(coalesce(details, ''), 500), ''), public.reporter_key(report_content.target_id));
end $$;
