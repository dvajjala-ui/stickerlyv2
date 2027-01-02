-- The old way to report took the id of anything, so a report about something that does not exist stayed open for ever and
-- an admin could do nothing with it. It is dropped quietly now: installed apps go on hearing "done", as with the flood guard.
--
-- Changes no table and no row. It needs neither 20261230000001 nor 20261230000002.
-- To undo: run report_content from 20261204000001 again.
create or replace function public.report_content(target_type text, target_id uuid, reason text, details text default '')
returns void
language plpgsql security definer set search_path = public, pg_temp as $$
begin
  if report_content.target_type not in ('sticker', 'pack') then raise exception 'bad target'; end if;
  if (report_content.target_type = 'sticker' and not exists (select 1 from public.stickers s where s.id = report_content.target_id))
     or (report_content.target_type = 'pack' and not exists (select 1 from public.packs p where p.id = report_content.target_id)) then
    return;
  end if;
  if (select count(*) from public.reports r where r.target_id = report_content.target_id and r.created_at > now() - interval '1 hour') > 50 then
    return; -- flood guard
  end if;
  insert into public.reports(target_type, target_id, reason, details, reporter)
  values (report_content.target_type, report_content.target_id, report_content.reason,
          nullif(left(coalesce(report_content.details, ''), 500), ''), public.reporter_key(report_content.target_id));
end $$;
