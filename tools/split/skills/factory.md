---
name: database
description: The database and storage around the factory, in short. Use for a task about the queue, saving results, settings or what the app is promised.
---
# The database, as far as the factory needs it

**Stack:** a hosted Supabase project: Postgres and file storage. The factory reaches it through `stickerworker/store/`
only. The tests use a local store, so nothing here needs the live project.

- **In:** pictures wait in `source_images`; `contracts/intake.json` says what a collector sends. Claim them with a lease, and give back what isn't finished.
- **Out:** rows in `stickers`, `packs` and `pack_items`, and files in the public `stickers` bucket. What readers see of them is in
  `contracts/catalogue.json`; a published row must fill every field marked `always`.
- **Settings** are rows in `settings` that the owner changes. Read them each run, fall back to `settings.py`, clamp what is out of range.
- **Hidden** (by reports, or by the factory itself) or **taken down** (by an admin, for good): never publish it again. Look once more right before publishing.
- The database's shape is changed in the database's own repository. `backend/supabase/migrations` is a copy to test against.
