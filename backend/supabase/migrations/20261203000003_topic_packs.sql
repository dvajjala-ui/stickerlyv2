-- Owner decision 2026-12-03: topic-specific packs, not generic category bundles. Two additive changes:
--  1. Stickers carry a `topic` (the specific situation/occasion analyze read, e.g. "monday office"). Compose
--     groups on it first (pipeline/grouping.group_key), falling back to the reaction buckets, so a pack is a
--     situation rather than a whole category. Nullable, so existing stickers (no topic) keep working.
--  2. A `packs` settings row exposes `series_min` (how many stickers a series pack needs before it publishes).
--     Default 8 keeps the owner's 2026-11-11 choice; it is now a knob the admin can lower to surface packs
--     sooner at low volume (WhatsApp allows 3-30 per pack).

alter table public.stickers add column if not exists topic text;

insert into public.settings(key, value) values ('packs', '{"series_min": 8}')
  on conflict (key) do nothing;
