-- Owner's tasks 48 and 49 (28 Dec 2026): a report gets a number and an answer within 24 hours, what nobody looked at in
-- that time goes down by itself, and an admin can remove one sticker for everybody, its file included.
--
-- Additive. report_content keeps its arguments and its empty answer, so installed apps go on working; their reports get
-- a number and a clock too. Reports from before this change get a number but no clock, so nothing old goes down by itself.
-- To undo: select cron.unschedule('report-clock'); drop the new functions, the two triggers and the table report_mails;
-- restore take_down from 20261105000001 and reports_auto_hide from 20261204000001. The columns may stay.

-- ---------------------------------------------------------------- settings
-- hours: how long an admin has. per_person: how many items one person's reports can take down for each day they report
-- (the rest wait for an admin). urgent: "sexual" and "minor" hide at once. mail: only after the Gmail script that knows
-- report mails is deployed (docs/GMAIL_SENDER.md); until then mails wait in the queue for at most three days.
insert into public.settings(key, value)
  values ('report_clock', '{"on": true, "hours": 24, "per_person": 5, "urgent": true, "mail": false}')
  on conflict (key) do nothing;

create function public.report_clock_setting(p_name text, p_default int) returns int
language sql stable security definer set search_path = public, pg_temp as $$
  select coalesce((select case jsonb_typeof(value->p_name)
      when 'number' then least(greatest(floor((value->>p_name)::numeric), 0), 1000)::int
      when 'boolean' then (value->>p_name)::boolean::int end
    from public.settings where key = 'report_clock'), p_default);
$$;
revoke all on function public.report_clock_setting(text, int) from public, anon, authenticated;

-- ---------------------------------------------------------------- the report
alter table public.reports
  add column ticket text,
  add column contact_email text check (contact_email is null or
    (char_length(contact_email) <= 254 and contact_email ~ '^[^\s@,;<>"]+@[^\s@,;<>"]+\.[^\s@,;<>"]+$')),
  add column first_seen_at timestamptz,
  add column answered_at timestamptz,
  add column due_at timestamptz,
  add column took_down_at timestamptz,
  add column reporter_day text check (reporter_day is null or reporter_day ~ '^[0-9a-f]{64}$');
comment on column public.reports.ticket is 'The number the person sees, such as SD-7K3QX. Random, so it does not say how many there are.';
comment on column public.reports.contact_email is 'Only if they want the answer by mail. Admins only; emptied 30 days after the report is closed.';
comment on column public.reports.took_down_at is 'When this one report hid its item by itself: urgent, or nobody looked in time.';
comment on column public.reports.reporter_day is
  'sha256(secret salt | day | caller). Links one person''s reports of one day, for the daily limit, and nothing beyond that day. Emptied a week later, once the report is closed.';

-- 31 letters and digits that cannot be mistaken for each other: 28 million numbers.
create function public.new_report_ticket() returns text
language plpgsql volatile security definer set search_path = public, pg_temp as $$
declare
  letters constant text := 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
  noise bytea;
  made text;
begin
  loop
    noise := uuid_send(gen_random_uuid());
    made := 'SD-';
    for i in 0..4 loop made := made || substr(letters, get_byte(noise, i) % 31 + 1, 1); end loop;
    exit when not exists (select 1 from public.reports where ticket = made);
  end loop;
  return made;
end $$;
revoke all on function public.new_report_ticket() from public, anon, authenticated;

do $$ declare r record; begin
  for r in select id from public.reports where ticket is null loop
    update public.reports set ticket = public.new_report_ticket() where id = r.id;
  end loop;
end $$;
alter table public.reports alter column ticket set not null;
create unique index reports_ticket on public.reports(ticket);
create index reports_due on public.reports(due_at) where status = 'open' and first_seen_at is null and answered_at is null;
create index reports_reporter_day on public.reports(reporter_day) where took_down_at is not null;

-- The address comes first here, unlike in reporter_key: a new account costs nothing, a new address does. People behind one
-- address share the limit, and then an admin decides, which is the safe side.
create function public.reporter_day_key() returns text
language plpgsql stable security definer set search_path = public, pg_temp as $$
declare
  headers json;
  who text;
begin
  begin
    headers := nullif(current_setting('request.headers', true), '')::json;
  exception when others then
    headers := null;
  end;
  who := coalesce(nullif(trim(headers->>'cf-connecting-ip'), ''),
                  nullif(trim(split_part(headers->>'x-forwarded-for', ',', 1)), ''),
                  nullif(trim(headers->>'x-real-ip'), ''), auth.uid()::text, 'unknown');
  return encode(sha256(convert_to((select s.salt from public.moderation_secret s where s.id) || '|'
    || (now() at time zone 'utc')::date::text || '|' || lower(who), 'UTF8')), 'hex');
end $$;
revoke all on function public.reporter_day_key() from public, anon, authenticated;

-- Every new report, whichever function wrote it, gets its number and its time.
create function public.report_started() returns trigger
language plpgsql security definer set search_path = public, pg_temp as $$
begin
  new.ticket := public.new_report_ticket();
  new.reporter_day := coalesce(new.reporter_day, public.reporter_day_key());
  new.due_at := coalesce(new.due_at, now() + make_interval(hours => greatest(public.report_clock_setting('hours', 24), 1)));
  return new;
end $$;
revoke all on function public.report_started() from public, anon, authenticated;
create trigger reports_started before insert on public.reports for each row execute function public.report_started();

-- ---------------------------------------------------------------- hiding by itself
-- Hides what a report is about, unless this person's reports of that day have already taken down their share.
create function public.report_takes_down(p_report uuid, p_reason text) returns boolean
language plpgsql security definer set search_path = public, pg_temp as $$
declare r public.reports;
begin
  select * into r from public.reports where id = p_report;
  if not found then return false; end if;
  perform pg_advisory_xact_lock(hashtextextended('reporter_day:' || r.reporter_day, 0));
  if (select count(distinct (target_type, target_id)) from public.reports
       where reporter_day = r.reporter_day and took_down_at is not null)
     >= public.report_clock_setting('per_person', 5) then
    return false;
  end if;
  if r.target_type = 'sticker' then
    update public.stickers set status = 'hidden', hidden_reason = p_reason, hidden_at = now()
     where id = r.target_id and status = 'published';
  else
    update public.packs set status = 'hidden', hidden_reason = p_reason, hidden_at = now()
     where id = r.target_id and status = 'published';
  end if;
  if not found then return false; end if;
  update public.reports set took_down_at = now() where id = p_report;
  return true;
end $$;
revoke all on function public.report_takes_down(uuid, text) from public, anon, authenticated;

create function public.report_urgent() returns trigger
language plpgsql security definer set search_path = public, pg_temp as $$
begin
  if new.status = 'open' and new.reason in ('sexual', 'minor')
     and public.report_clock_setting('on', 1) = 1 and public.report_clock_setting('urgent', 1) = 1 then
    perform public.report_takes_down(new.id, 'report_urgent');
  end if;
  return null;
end $$;
revoke all on function public.report_urgent() from public, anon, authenticated;
create trigger reports_urgent after insert on public.reports for each row execute function public.report_urgent();

-- ---------------------------------------------------------------- mails
-- What is to be sent. The address stays on the report, so emptying it there is enough.
create table public.report_mails (
  id bigint generated always as identity primary key,
  report_id uuid not null references public.reports(id) on delete cascade,
  kind text not null check (kind in ('received', 'answer', 'down')),
  body text not null check (char_length(body) between 1 and 1500),
  created_at timestamptz not null default now(),
  sent_at timestamptz,
  request_id bigint
);
create index report_mails_waiting on public.report_mails(created_at) where sent_at is null;
alter table public.report_mails enable row level security;
revoke all on public.report_mails from public, anon, authenticated;
grant select on public.report_mails to authenticated;
create policy "admins read report mails" on public.report_mails for select to authenticated using (public.is_admin());

-- Sent through the same Gmail script as the sign-in codes. Those come first: report mails stop at 50 of the 90 a day and
-- 15 of the 30 an hour. One address gets at most 3 a day, so nobody can flood a stranger's mailbox through a report.
create function public.send_report_mails() returns int
language plpgsql security definer set search_path = pg_catalog, extensions, public, pg_temp as $$
declare
  m record;
  target text;
  secret text;
  payload text;
  request bigint;
  sent int := 0;
begin
  if public.report_clock_setting('mail', 0) <> 1 then return 0; end if;
  select decrypted_secret into target from vault.decrypted_secrets where name = 'gmail_sender_url';
  select decrypted_secret into secret from vault.decrypted_secrets where name = 'gmail_sender_secret';
  if target is null or target !~ '^https://script\.google\.com/macros/s/[A-Za-z0-9_-]+/exec$'
     or secret is null or length(secret) < 32 then return 0; end if;
  perform pg_advisory_xact_lock(hashtextextended('auth_email_sends', 0));
  for m in select q.id, q.kind, q.body, r.ticket, r.contact_email
             from public.report_mails q join public.reports r on r.id = q.report_id
            where q.sent_at is null and r.contact_email is not null and q.created_at > now() - interval '3 days'
            order by q.kind = 'received', q.created_at limit 15 for update of q loop
    exit when (select count(*) from public.auth_email_sends where sent_at > now() - interval '1 hour') >= 15
           or (select count(*) from public.auth_email_sends where sent_at > now() - interval '24 hours') >= 50;
    continue when (select count(*) from public.report_mails q2 join public.reports r2 on r2.id = q2.report_id
                    where lower(r2.contact_email) = lower(m.contact_email) and q2.sent_at > now() - interval '24 hours') >= 3;
    payload := jsonb_build_object('to', m.contact_email, 'report', m.kind, 'ticket', m.ticket, 'text', m.body,
                                  'at', floor(extract(epoch from clock_timestamp())), 'id', gen_random_uuid())::text;
    select net.http_post(url := target, body := jsonb_build_object('payload', payload,
        'sig', encode(hmac(convert_to(payload, 'UTF8'), convert_to(secret, 'UTF8'), 'sha256'), 'hex')),
      timeout_milliseconds := 20000) into request;
    insert into public.auth_email_sends(request_id) values (request);
    update public.report_mails set sent_at = now(), request_id = request where id = m.id;
    sent := sent + 1;
  end loop;
  return sent;
end $$;
revoke all on function public.send_report_mails() from public, anon, authenticated;

-- ---------------------------------------------------------------- the person who reports
-- Like report_content, and says the number and until when they get an answer. The same person reporting the same thing
-- again gets the number they already have.
create function public.submit_report(target_type text, target_id uuid, reason text, details text default '', contact_email text default null)
returns table (ticket text, due_at timestamptz)
language plpgsql security definer set search_path = public, pg_temp as $$
#variable_conflict use_column
declare
  mail text := nullif(trim(submit_report.contact_email), '');
  who text := public.reporter_key(submit_report.target_id);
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
    if mail is not null and r.contact_email is null then
      update public.reports x set contact_email = mail where x.id = r.id;
      insert into public.report_mails(report_id, kind, body) values (r.id, 'received', public.report_received_text(r.due_at));
    end if;
    return query select r.ticket, r.due_at;
    return;
  end if;
  if (select count(*) from public.reports x where x.target_id = submit_report.target_id and x.created_at > now() - interval '1 hour') > 50 then
    raise exception 'too many reports, try again later';
  end if;
  insert into public.reports as x (target_type, target_id, reason, details, reporter, contact_email)
  values (submit_report.target_type, submit_report.target_id, submit_report.reason,
          nullif(left(coalesce(submit_report.details, ''), 500), ''), who, mail)
  returning * into r;
  if mail is not null then
    insert into public.report_mails(report_id, kind, body) values (r.id, 'received', public.report_received_text(r.due_at));
  end if;
  return query select r.ticket, r.due_at;
end $$;

create function public.report_received_text(p_due timestamptz) returns text
language sql stable set search_path = public, pg_temp as $$
  select 'Thank you, your report has arrived. '
    || case when p_due is null then 'We will look at it.'
       else 'You get an answer by ' || to_char(p_due at time zone 'Asia/Kolkata', 'DD Mon YYYY, HH24:MI') || ' (India time).' end;
$$;
revoke all on function public.report_received_text(timestamptz) from public, anon, authenticated;

-- What became of a report, for whoever has its number. Says nothing about what was reported or by whom.
create function public.report_status(p_ticket text) returns table (ticket text, state text, due_at timestamptz)
language sql stable security definer set search_path = public, pg_temp as $$
  select r.ticket,
         case when r.status = 'actioned' then 'removed' when r.status = 'dismissed' then 'kept'
              when r.took_down_at is not null then 'down_for_now' else 'open' end,
         r.due_at
    from public.reports r where r.ticket = upper(trim(p_ticket));
$$;
revoke all on function public.submit_report(text, uuid, text, text, text), public.report_status(text) from public;
grant execute on function public.submit_report(text, uuid, text, text, text), public.report_status(text) to anon, authenticated;

-- ---------------------------------------------------------------- the clock
-- Every 10 minutes: hides what nobody looked at or answered in time, sends waiting mails, forgets who reported once it is over.
create function public.run_report_clock() returns int
language plpgsql security definer set search_path = public, pg_temp as $$
declare
  r record;
  hidden int := 0;
begin
  if public.report_clock_setting('on', 1) = 1 then
    for r in select id, contact_email from public.reports
              where status = 'open' and first_seen_at is null and answered_at is null and took_down_at is null and due_at <= now()
              order by due_at, id limit 500 loop
      if public.report_takes_down(r.id, 'report_24h') then
        hidden := hidden + 1;
        if r.contact_email is not null then
          insert into public.report_mails(report_id, kind, body) values (r.id, 'down',
            'Nobody has checked your report yet, so what you reported is no longer shown. We will still look at it and write to you.');
        end if;
      end if;
    end loop;
  end if;
  update public.reports set contact_email = null
   where contact_email is not null and status <> 'open' and resolved_at < now() - interval '30 days';
  -- Only the daily limit needs to know which reports came from one person. Open ones keep it: the limit still counts them.
  update public.reports set reporter_day = null
   where reporter_day is not null and status <> 'open' and created_at < now() - interval '7 days';
  -- A mail that cannot go out must not undo the hiding.
  begin
    perform public.send_report_mails();
  exception when others then
    raise warning 'report mails: %', sqlerrm;
  end;
  return hidden;
end $$;
revoke all on function public.run_report_clock() from public, anon, authenticated;
grant execute on function public.run_report_clock() to service_role;

do $$ begin
  if exists (select 1 from pg_available_extensions where name = 'pg_cron') then
    create extension if not exists pg_cron;
    perform cron.schedule('report-clock', '*/10 * * * *', 'select public.run_report_clock()');
  end if;
end $$;

-- ---------------------------------------------------------------- the admin
-- Stops the clock. The admin presses a button for it; opening the page is not enough.
create function public.mark_report_seen(p_report uuid) returns boolean
language plpgsql security definer set search_path = public, pg_temp as $$
begin
  if not (public.is_admin() or auth.role() = 'service_role') then raise exception 'not allowed'; end if;
  update public.reports set first_seen_at = now() where id = p_report and status = 'open' and first_seen_at is null;
  return found;
end $$;

-- p_action: take_down = the reported sticker or pack for good; remove_sticker = only p_sticker, out of the reported pack
-- and everywhere else; keep_down = leave it hidden; keep = the report was wrong, show it again if it was hidden;
-- answer = only write to the person, the report stays open. All but the last close every open report about the item.
-- p_message goes to everybody whose report it closes and who left an address. Returns how many mails are waiting to go.
create function public.answer_report(p_report uuid, p_action text, p_message text default '', p_sticker uuid default null) returns int
language plpgsql security definer set search_path = public, pg_temp as $$
declare
  r public.reports;
  message text := nullif(trim(p_message), '');
  closing uuid[];
  mails int := 0;
begin
  if not (public.is_admin() or auth.role() = 'service_role') then raise exception 'not allowed'; end if;
  select * into r from public.reports where id = p_report;
  if not found then raise exception 'no such report'; end if;
  perform pg_advisory_xact_lock(hashtextextended('report:' || r.target_id::text, 0));
  select * into r from public.reports where id = p_report for update;
  if r.status <> 'open' then raise exception 'this report is closed already'; end if;
  if p_action = 'answer' then
    if message is null then raise exception 'write an answer first'; end if;
    closing := array[p_report];
  else
    select array_agg(id) into closing from public.reports
     where target_type = r.target_type and target_id = r.target_id and status = 'open';
  end if;

  if p_action = 'take_down' then
    perform public.take_down(r.target_type, r.target_id, r.reason, p_report);
  elsif p_action = 'remove_sticker' then
    if r.target_type <> 'pack' or not exists (select 1 from public.pack_items where pack_id = r.target_id and sticker_id = p_sticker) then
      raise exception 'that sticker is not in the reported pack';
    end if;
    perform public.take_down('sticker', p_sticker, r.reason, p_report);
    -- The rest of the pack was not the problem.
    update public.packs set status = 'published'
     where id = r.target_id and status = 'hidden' and hidden_reason is distinct from 'too_few' and sticker_count >= 3;
  elsif p_action = 'keep' then
    perform public.restore_hidden(r.target_type, r.target_id);
  elsif p_action = 'keep_down' then
    if not exists (select 1 from public.stickers where r.target_type = 'sticker' and id = r.target_id and status = 'hidden'
                   union all select 1 from public.packs where r.target_type = 'pack' and id = r.target_id and status = 'hidden') then
      raise exception 'it is not hidden';
    end if;
  elsif p_action <> 'answer' or p_action is null then
    raise exception 'unknown action';
  end if;

  if p_action = 'answer' then
    update public.reports set answered_at = now(), first_seen_at = coalesce(first_seen_at, now()) where id = p_report;
  else
    update public.reports set status = case when p_action = 'keep' then 'dismissed' else 'actioned' end, resolved_at = now(),
           answered_at = now(), first_seen_at = coalesce(first_seen_at, now())
     where id = any(closing);
  end if;
  if message is not null then
    insert into public.report_mails(report_id, kind, body)
      select id, 'answer', left(message, 1500) from public.reports where id = any(closing) and contact_email is not null;
    get diagnostics mails = row_count;
  end if;
  return mails;
end $$;

-- As before, plus: a public pack that falls under the three stickers WhatsApp asks for is hidden until an admin fills it,
-- and packs count one version up, not two (stickers_status_recount already does it).
create or replace function public.take_down(p_type text, p_id uuid, p_reason text, p_report uuid default null)
returns void
language plpgsql security definer set search_path = public, pg_temp as $$
declare s record;
begin
  if not (public.is_admin() or auth.role() = 'service_role') then raise exception 'not allowed'; end if;
  if p_type = 'sticker' then
    update public.stickers set status = 'taken_down', review_note = p_reason where id = p_id returning * into s;
    if found then
      insert into public.takedowns(sha256, phash, reason, report_id) values (s.sha256, s.phash, p_reason, p_report);
      if s.source_id is not null then
        update public.source_images set status = 'taken_down' where id = s.source_id;
        insert into public.takedowns(sha256, source_url, reason, report_id)
          select sha256, source_url, p_reason, p_report from public.source_images where id = s.source_id;
      end if;
      update public.packs set status = 'hidden', hidden_reason = 'too_few', hidden_at = now()
       where status = 'published' and sticker_count < 3
         and id in (select pack_id from public.pack_items where sticker_id = p_id);
    end if;
  elsif p_type = 'pack' then
    update public.packs set status = 'taken_down' where id = p_id;
  end if;
  if p_report is not null then update public.reports set status = 'actioned', resolved_at = now() where id = p_report; end if;
end $$;

-- ---------------------------------------------------------------- the files of what was taken down
-- Rows of storage.objects must not be deleted here: the file itself would stay. The admin asks for this list after a
-- takedown and deletes the files through the storage API. A file another sticker still uses is never listed.
create function public.taken_down_file(p_bucket text, p_name text) returns boolean
language sql stable security definer set search_path = public, pg_temp as $$
  select case p_bucket
    when 'stickers' then exists (select 1 from public.stickers where file_path = p_name and status = 'taken_down')
                     and not exists (select 1 from public.stickers where file_path = p_name and status <> 'taken_down')
    when 'sounds' then exists (select 1 from public.stickers where sound_path = p_name and status = 'taken_down')
                   and not exists (select 1 from public.stickers where sound_path = p_name and status <> 'taken_down')
    else false end;
$$;

create function public.taken_down_files(p_limit int default 100) returns table (bucket text, name text)
language plpgsql stable security definer set search_path = public, pg_temp as $$
begin
  if not (public.is_admin() or auth.role() = 'service_role') then raise exception 'not allowed'; end if;
  return query
    select o.bucket_id, o.name from public.stickers s
      join storage.objects o on (o.bucket_id = 'stickers' and o.name = s.file_path) or (o.bucket_id = 'sounds' and o.name = s.sound_path)
     where s.status = 'taken_down' and public.taken_down_file(o.bucket_id, o.name)
     group by 1, 2 order by 1, 2 limit least(greatest(coalesce(p_limit, 100), 1), 1000);
end $$;

create policy "admins read taken down files" on storage.objects for select to authenticated
  using (bucket_id in ('stickers', 'sounds') and public.is_admin() and public.taken_down_file(bucket_id, name));
create policy "admins delete taken down files" on storage.objects for delete to authenticated
  using (bucket_id in ('stickers', 'sounds') and public.is_admin() and public.taken_down_file(bucket_id, name));

revoke all on function public.mark_report_seen(uuid), public.answer_report(uuid, text, text, uuid),
  public.taken_down_files(int), public.taken_down_file(text, text) from public, anon;
grant execute on function public.mark_report_seen(uuid), public.answer_report(uuid, text, text, uuid),
  public.taken_down_files(int) to authenticated, service_role;
-- The storage rules above run as the caller, so a signed-in caller must be able to run it. It answers yes or no about a
-- file name the caller already knows.
grant execute on function public.taken_down_file(text, text) to authenticated, service_role;
