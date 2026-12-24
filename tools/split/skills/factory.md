---
name: database
description: The database and storage around the factory, in short. Use for a task about the queue, saving results, settings or what the app is promised.
---
# The database, as far as the factory needs it

**Stack:** a hosted Supabase project: Postgres and file storage. The factory reaches it through `stickerworker/store/`
only. The tests use a local store, so nothing here needs the live project.

- **In:** pictures wait in `source_images` with the fields of `contracts/intake.json`. Claim them with a lease, and give back what isn't finished.
- **Out:** rows in `stickers`, `packs` and `pack_items`, and files in the public `stickers` bucket. What readers see of them is in
  `contracts/catalogue.json`; a published row must fill every field marked `always`.
- **Settings** are rows in `settings`, written in the admin. Read them each run, fall back to `settings.py`, clamp what is out of range.
- **Hidden or taken down** is decided by people and by the database. Never publish such a sticker again, and look again right before publishing.
- The database's shape is changed in the database's own repository. `backend/supabase/migrations` is a copy to test against.
