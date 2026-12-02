-- Harvest settings (the worker's own collector, backend/worker/stickerworker/pipeline/harvest.py). Additive: one
-- settings row, inserted only when missing, so an owner's edits are never overwritten.
--
-- The worker collects from sources it may use (Imgflip templates, Openverse and Wikimedia Commons with CC0 /
-- public-domain / CC BY / CC BY-SA licences), ranks candidates before downloading, and learns which searches turn
-- into stickers. `topics` are the owner's own searches, tried before the built-in themes. Set enabled=false to stop it.
insert into public.settings(key, value) values
  ('harvest', '{"enabled": true, "daily_images": 30, "per_run": 6,
                "sources": ["imgflip", "openverse", "wikimedia"], "topics": []}')
on conflict (key) do nothing;
