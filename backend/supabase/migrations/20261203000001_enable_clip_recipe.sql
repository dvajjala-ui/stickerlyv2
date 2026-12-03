-- Owner decision 2026-12-03: real video stickers. Turn the `clip` recipe ON (genuine GIF/MP4/WebM motion) while
-- the old `motion` zoom-on-a-still stays OFF (the owner dislikes the fake "growing image" effect).
--
-- Additive and idempotent: it only flips the `clip` key of an existing `recipes` row and seeds the row for a fresh
-- database. `motion` is left untouched (false). To revive GIF/video sources parked while clips were paused:
--   update public.source_images set status = 'screened', last_error = null where last_error = 'animated_paused';
-- To turn clips back off: update public.settings set value = jsonb_set(value, '{clip}', 'false'::jsonb) where key='recipes';
update public.settings
   set value = jsonb_set(value, '{clip}', 'true'::jsonb), updated_at = now()
 where key = 'recipes';

insert into public.settings(key, value) values
  ('recipes', '{"motion": false, "clip": true}')
  on conflict (key) do nothing;
