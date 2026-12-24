-- The public key reads the catalogue and nothing behind it (docs/SERVICE_SPLIT_PLAN.md, step 1).
--
-- Until now the public views ran with the reader's rights, so the reader also needed the tables behind them. With the
-- key that ships in the app and the website, anyone could read a published sticker's recipe, source_id,
-- quality_signals, review_note and embedding straight from `stickers`. Hiding columns per role is not enough: phones
-- that sync or submit are signed in anonymously, so to Postgres they are the same role (`authenticated`) as an admin.
--
-- Now the views and the search functions read the tables themselves and hand out only their own columns, and the tables
-- are for admins (their "admins manage ..." policies stay) and the server key. Names, columns and arguments do not
-- change, so every app version already out keeps working.
--
-- A later migration that replaces one of these views must not write `security_invoker = on` again, or the app's feed
-- stops with "permission denied". test/public-access.test.mjs fails if it does.

-- 1. Supabase grants ALL on every new view, and both views can be written through. That was harmless while they ran as
--    the reader. Take it away before they run as the owner, or anybody could change or delete a sticker.
revoke all on public.discover_stickers, public.discover_packs from public, anon, authenticated;
grant select on public.discover_stickers, public.discover_packs to anon, authenticated;

-- 2. The views read the tables with their owner's rights. No security_barrier here: it stops Postgres from using the
--    text indexes, and a search over 2,100 stickers went from 0.05 to 25 seconds. Readers can only send the API's own
--    filters, never a function of their own, so there is nothing for it to stop.
alter view public.discover_stickers set (security_invoker = off);
alter view public.discover_packs set (security_invoker = off);

-- 3. So do the read functions. Each one filters on status = 'published' itself (test/discover.test.mjs runs them as
--    the owner too) and returns view columns, or a pack id with a file path and a position. top_stickers, top_packs and
--    sticker_like_counts already work this way.
alter function public.search_stickers(text, boolean, int) security definer;
alter function public.search_stickers_v2(text, boolean, text, text, int, int) security definer;
alter function public.search_packs(text, boolean, text, text, int) security definer;
alter function public.discover_pack_stickers(uuid) security definer;
alter function public.related_stickers(uuid, boolean, int) security definer;
alter function public.related_packs(uuid, boolean, int) security definer;
alter function public.pack_previews(uuid[], int, boolean) security definer;

-- 4. Nobody but an admin reads the tables directly.
drop policy if exists "published stickers are public" on public.stickers;
drop policy if exists "published packs are public" on public.packs;
drop policy if exists "published pack items are public" on public.pack_items;

-- 5. Someone who is not signed in has no business in any working table. Row rules already returned nothing here; now
--    the answer is "permission denied", so a mistake in a rule cannot open one.
revoke all on
  public.stickers, public.packs, public.pack_items, public.admins, public.ai_calls, public.collection_queue,
  public.protected_people, public.reports, public.settings, public.source_collections, public.source_images,
  public.source_intake_records, public.sticker_embeddings, public.takedowns, public.trends, public.worker_runs
from public, anon;
