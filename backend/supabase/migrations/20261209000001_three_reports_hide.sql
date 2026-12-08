-- Owner decision 2026-12-09 (docs/TODO.md, point 3): no review rounds; a sticker or pack is hidden once 3 distinct
-- people have reported it (was 5, 20261204000001_community_moderation.sql).
--
-- 1. The fallback for a missing or unreadable setting becomes 3.
-- 2. The stored setting moves from 5 to 3 only while it still holds the old default, so a number an admin chose on
--    purpose (0 = off, 2, 4, ...) is kept.
-- 3. Content that already has enough open reports under the setting now in force is hidden, as the next report
--    would have done. Hidden means unpublished, never deleted; an admin can restore it (public.restore_hidden).

create or replace function public.moderation_threshold() returns int
language sql stable security definer set search_path = public, pg_temp as $$
  select coalesce(
    (select case when jsonb_typeof(value->'auto_hide_reports') = 'number'
                 then least(greatest(floor((value->>'auto_hide_reports')::numeric), 0), 1000)::int end
       from public.settings where key = 'moderation'),
    3);
$$;
revoke all on function public.moderation_threshold() from public, anon;
grant execute on function public.moderation_threshold() to authenticated, service_role;

update public.settings
   set value = jsonb_set(value, '{auto_hide_reports}', '3'::jsonb), updated_at = now()
 where key = 'moderation' and value->'auto_hide_reports' = '5'::jsonb;

insert into public.settings(key, value) values ('moderation', '{"auto_hide_reports": 3}')
  on conflict (key) do nothing;

-- Counted like public.reports_auto_hide(): distinct reporters, plus each report with no reporter identity.
with counted as (
  select target_id, count(distinct reporter) + count(*) filter (where reporter is null) as reporters
    from public.reports
   where target_type = 'sticker' and status = 'open'
   group by target_id
)
update public.stickers s
   set status = 'hidden', hidden_reason = 'reports', hidden_at = now()
  from counted c
 where s.id = c.target_id and s.status = 'published'
   and public.moderation_threshold() >= 1 and c.reporters >= public.moderation_threshold();

with counted as (
  select target_id, count(distinct reporter) + count(*) filter (where reporter is null) as reporters
    from public.reports
   where target_type = 'pack' and status = 'open'
   group by target_id
)
update public.packs p
   set status = 'hidden', hidden_reason = 'reports', hidden_at = now()
  from counted c
 where p.id = c.target_id and p.status = 'published'
   and public.moderation_threshold() >= 1 and c.reporters >= public.moderation_threshold();
