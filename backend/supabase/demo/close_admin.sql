-- Reverses demo/open_admin.sql: the publishable key goes back to reading the public catalogue only.
-- Run it before the app or the storefront is given to anyone outside the demo. After it, the admin panel needs a real
-- sign-in (an account listed in public.admins) and the Pages build must set VITE_OPEN_ADMIN to '' (pages.yml).
-- Safe to run twice. Check afterwards with: python tools/discover_smoke.py  (every "closed" line must pass).
begin;

do $$
declare t text;
begin
  foreach t in array array[
    'settings','protected_people','source_images','trends','stickers','packs','pack_items','reports','takedowns'
  ] loop
    execute format('drop policy if exists "demo open admin" on public.%I', t);
    execute format('revoke all on public.%I from anon', t);
  end loop;
  foreach t in array array['ai_calls','worker_runs'] loop
    execute format('drop policy if exists "demo open admin read" on public.%I', t);
    execute format('revoke all on public.%I from anon', t);
  end loop;
end $$;

drop policy if exists "demo open admin sources" on storage.objects;

commit;
