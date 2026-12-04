-- Community moderation (owner decision 2026-12-04): Discover publishes without an approval step and the community
-- removes bad items. See docs/COMMUNITY_MODERATION.md. Additive: one more sticker/pack status, nullable columns, a
-- settings row, a private salt table, a trigger and two functions. No row is deleted and no old migration is edited.
--
--  1. `hidden` = unpublished by reports, waiting for an admin. Like `held`/`draft` it is never public: the RLS read
--     policies, discover_stickers, discover_packs, discover_pack_stickers and search_stickers all filter on
--     status = 'published', and packs.sticker_count counts published stickers only. `hidden_reason` says why
--     ('reports') and `hidden_at` when.
--  2. reports.reporter = an opaque per-target hash of who reported (the signed-in user id, otherwise the client IP
--     the API gateway forwards), salted with a secret only the database can read. The raw IP or id is never stored.
--     Reports filed with no identity (older rows, direct inserts) have reporter = null and count once each.
--  3. A trigger on reports: once open reports on a published sticker/pack come from
--     settings.moderation.auto_hide_reports distinct reporters (default 5; 0 switches auto-hide off), it is hidden.
--  4. restore_hidden() (admins / service role) republishes it and dismisses the open reports that hid it, so the
--     count starts again from zero. take_down() still works on a hidden item.

-- ---------------------------------------------------------------- 1. hidden status
alter table public.stickers drop constraint stickers_status_check;
alter table public.stickers add constraint stickers_status_check
  check (status in ('draft','published','held','hidden','rejected','taken_down'));
alter table public.packs drop constraint packs_status_check;
alter table public.packs add constraint packs_status_check
  check (status in ('draft','published','archived','hidden','taken_down'));

alter table public.stickers
  add column if not exists hidden_reason text check (hidden_reason is null or char_length(hidden_reason) <= 64),
  add column if not exists hidden_at timestamptz;
alter table public.packs
  add column if not exists hidden_reason text check (hidden_reason is null or char_length(hidden_reason) <= 64),
  add column if not exists hidden_at timestamptz;

comment on column public.stickers.hidden_reason is
  'Why the sticker is hidden (status = hidden): ''reports'' = auto-hidden after settings.moderation.auto_hide_reports distinct reporters.';
comment on column public.packs.hidden_reason is
  'Why the pack is hidden (status = hidden): ''reports'' = auto-hidden after settings.moderation.auto_hide_reports distinct reporters.';

create index if not exists stickers_hidden on public.stickers(hidden_at desc) where status = 'hidden';
create index if not exists packs_hidden on public.packs(hidden_at desc) where status = 'hidden';

-- Leaving `hidden` by any path (restore, an admin's bulk status change, a takedown) clears the marks.
create or replace function public.clear_hidden_marks() returns trigger
language plpgsql as $$
begin
  if new.status <> 'hidden' and (new.hidden_reason is not null or new.hidden_at is not null) then
    new.hidden_reason := null;
    new.hidden_at := null;
  end if;
  return new;
end $$;
create trigger stickers_clear_hidden before update of status on public.stickers
  for each row execute function public.clear_hidden_marks();
create trigger packs_clear_hidden before update of status on public.packs
  for each row execute function public.clear_hidden_marks();

-- Republishing a hidden item by any path (restore_hidden, the admin's bulk publish, the pack editor) dismisses the
-- open reports about it, so the count starts again from zero instead of re-hiding it on the next report.
create or replace function public.hidden_republished() returns trigger
language plpgsql security definer set search_path = public, pg_temp as $$
begin
  if old.status = 'hidden' and new.status = 'published' then
    update public.reports set status = 'dismissed', resolved_at = now()
     where target_type = tg_argv[0] and target_id = new.id and status = 'open';
  end if;
  return null;
end $$;
revoke all on function public.hidden_republished() from public, anon, authenticated;
create trigger stickers_hidden_republished after update of status on public.stickers
  for each row execute function public.hidden_republished('sticker');
create trigger packs_hidden_republished after update of status on public.packs
  for each row execute function public.hidden_republished('pack');

-- ---------------------------------------------------------------- 2. reporter identity (hashed)
alter table public.reports add column if not exists reporter text
  check (reporter is null or reporter ~ '^[0-9a-f]{64}$');
comment on column public.reports.reporter is
  'sha256(secret salt | target id | uid:<user> or ip:<client ip>). Counts distinct reporters per target; never reversible to an IP or user, and not linkable across targets.';
create index if not exists reports_target_open on public.reports(target_type, target_id) where status = 'open';

-- One secret, readable only by security-definer functions (RLS on, no policies, no grants).
create table if not exists public.moderation_secret (
  id boolean primary key default true check (id),
  salt text not null
);
alter table public.moderation_secret enable row level security;
revoke all on public.moderation_secret from public, anon, authenticated;
insert into public.moderation_secret (id, salt)
  values (true, encode(sha256(convert_to(gen_random_uuid()::text || gen_random_uuid()::text || clock_timestamp()::text, 'UTF8')), 'hex'))
  on conflict (id) do nothing;

create or replace function public.reporter_key(p_target uuid) returns text
language plpgsql stable security definer set search_path = public, pg_temp as $$
declare
  headers json;
  who text;
begin
  if auth.uid() is not null then
    who := 'uid:' || auth.uid()::text;
  else
    begin
      headers := nullif(current_setting('request.headers', true), '')::json;
    exception when others then
      headers := null;
    end;
    -- Supabase's gateway forwards the caller's address; take the first hop of x-forwarded-for.
    who := coalesce(nullif(trim(headers->>'cf-connecting-ip'), ''),
                    nullif(trim(split_part(headers->>'x-forwarded-for', ',', 1)), ''),
                    nullif(trim(headers->>'x-real-ip'), ''));
    if who is not null then who := 'ip:' || lower(who); end if;
  end if;
  if who is null then
    return null;
  end if;
  return encode(sha256(convert_to(
    (select s.salt from public.moderation_secret s where s.id) || '|' || p_target::text || '|' || who, 'UTF8')), 'hex');
end $$;
revoke all on function public.reporter_key(uuid) from public, anon, authenticated;

-- Same signature as the core migration (the app calls it with the anon key); now records the reporter.
-- `create or replace` keeps the existing anon/authenticated execute grants.
create or replace function public.report_content(target_type text, target_id uuid, reason text, details text default '')
returns void
language plpgsql security definer set search_path = public, pg_temp as $$
begin
  if target_type not in ('sticker','pack') then raise exception 'bad target'; end if;
  if (select count(*) from public.reports r where r.target_id = report_content.target_id and r.created_at > now() - interval '1 hour') > 50 then
    return; -- flood guard
  end if;
  insert into public.reports(target_type, target_id, reason, details, reporter)
  values (report_content.target_type, report_content.target_id, report_content.reason,
          nullif(left(coalesce(details, ''), 500), ''), public.reporter_key(report_content.target_id));
end $$;

-- ---------------------------------------------------------------- 3. auto-hide on report
insert into public.settings(key, value) values ('moderation', '{"auto_hide_reports": 5}')
  on conflict (key) do nothing;

create or replace function public.moderation_threshold() returns int
language sql stable security definer set search_path = public, pg_temp as $$
  select coalesce(
    (select case when jsonb_typeof(value->'auto_hide_reports') = 'number'
                 then least(greatest(floor((value->>'auto_hide_reports')::numeric), 0), 1000)::int end
       from public.settings where key = 'moderation'),
    5);
$$;
revoke all on function public.moderation_threshold() from public, anon;
grant execute on function public.moderation_threshold() to authenticated, service_role;

create or replace function public.reports_auto_hide() returns trigger
language plpgsql security definer set search_path = public, pg_temp as $$
declare
  threshold int := public.moderation_threshold();
  reporters int;
begin
  if new.status <> 'open' or threshold < 1 then
    return null;
  end if;
  -- Serialise reports on one target so two at once can't both count 4 and miss the 5th.
  perform pg_advisory_xact_lock(hashtextextended('report:' || new.target_id::text, 0));
  select count(distinct r.reporter) + count(*) filter (where r.reporter is null)
    into reporters
    from public.reports r
   where r.target_type = new.target_type and r.target_id = new.target_id and r.status = 'open';
  if reporters < threshold then
    return null;
  end if;
  if new.target_type = 'sticker' then
    update public.stickers set status = 'hidden', hidden_reason = 'reports', hidden_at = now()
     where id = new.target_id and status = 'published';
  elsif new.target_type = 'pack' then
    update public.packs set status = 'hidden', hidden_reason = 'reports', hidden_at = now()
     where id = new.target_id and status = 'published';
  end if;
  return null;
end $$;
revoke all on function public.reports_auto_hide() from public, anon, authenticated;
create trigger reports_auto_hide after insert on public.reports
  for each row execute function public.reports_auto_hide();

-- ---------------------------------------------------------------- 4. admin restore
-- Republishes a hidden sticker/pack; hidden_republished dismisses the open reports about it. Returns false when it
-- was not hidden (already restored, taken down, or gone), so nothing changes.
create or replace function public.restore_hidden(p_type text, p_id uuid) returns boolean
language plpgsql security definer set search_path = public, pg_temp as $$
begin
  if not (public.is_admin() or auth.role() = 'service_role') then raise exception 'not allowed'; end if;
  if p_type = 'sticker' then
    update public.stickers set status = 'published' where id = p_id and status = 'hidden';
  elsif p_type = 'pack' then
    update public.packs set status = 'published' where id = p_id and status = 'hidden';
  else
    raise exception 'bad target';
  end if;
  return found;
end $$;
revoke all on function public.restore_hidden(text, uuid) from public, anon;
grant execute on function public.restore_hidden(text, uuid) to authenticated, service_role;
