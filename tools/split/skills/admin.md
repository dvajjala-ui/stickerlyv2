---
name: backend
description: What lies behind the admin, in short. Use for a task about data, settings, uploads, take downs or a page that fails.
---
# The backend, as far as the admin needs it

**Stack:** a hosted Supabase project: Postgres with row rules, sign-in codes by email, file storage and named functions. The panel uses
`@supabase/supabase-js` in the browser, as the signed-in person. Every permission is decided by the database, never by this code.

**What it may ask** is in `contracts/admin-actions.json`. `tables_used_directly` is the old way and only gets shorter.

## How things happen
- **Pictures** arrive in `source_images` with a status, and a separate program checks them on a schedule and makes
  stickers and packs. The panel never runs it. It writes rows in `settings`, and the next run reads them.
- **Owner uploads** wait in the private `sources` bucket until a run has checked them against the content rules, a limited number a day.
- **Reports:** the database hides an item by itself after enough reports from different people. Restore and take down are named actions.
- **Take down** is final. A sticker's fingerprints are kept, so it can't come back. A pack taken down leaves its stickers public.
- **Pack counts and versions** are kept by the database.

## When a page fails
- "permission denied" or an unknown column: the database lacks a change, or the table isn't in the contract. Fix it there.
- Nothing happens after a setting was changed: the next run hasn't come yet. Overview shows the last runs.

## If the admin needs something new
Add a named action to the contract. It is built there first.
