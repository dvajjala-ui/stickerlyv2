-- Owner decisions 2026-12-03 (two settings changes, both additive and idempotent):
--  1. Video stickers must ship. Clips whose whole length was safety-checked (a filmstrip, analyze.frames_analyzed)
--     may auto-publish, so the `recipes` row gains `clip_review: "auto"` ("always" keeps every clip in review).
--  2. No animal stickers. "animals" leaves the enabled categories; while it is off, create rejects plain animal
--     sources (policy.screen_source -> animal_content_off). "animals" stays a valid category an owner can re-add.
-- Also revives any GIF/video sources parked `animated_paused` while clips were off, so they re-enter analyze.
-- 20261203000001 only mentioned that revive in a comment; this migration performs it (idempotent: no rows match
-- once they are screened).

-- 1. recipes: set clip on, motion off, clip_review auto (owner-edited rows are overwritten to the new contract).
insert into public.settings(key, value) values
  ('recipes', '{"motion": false, "clip": true, "clip_review": "auto"}')
  on conflict (key) do update set value = excluded.value, updated_at = now();

-- 2. categories: drop "animals" in place, keeping the order of the rest (seed the row for a fresh database).
insert into public.settings(key, value) values
  ('categories', '{"enabled": ["reactions","funny","hinglish","movies","old_movies","songs","memes","dark","relationship","office","festivals","baby","trending","adult"]}')
  on conflict (key) do update
  set value = jsonb_set(settings.value, '{enabled}', coalesce(
        (select jsonb_agg(c.value order by c.ordinality)
           from jsonb_array_elements(settings.value->'enabled') with ordinality as c(value, ordinality)
          where c.value <> '"animals"'::jsonb),
        '[]'::jsonb)),
      updated_at = now();

-- 3. Revive sources parked while clips were paused so analyze sees them again.
update public.source_images
   set status = 'screened', last_error = null, attempts = 0, locked_until = null
 where status = 'rejected' and last_error = 'animated_paused';
