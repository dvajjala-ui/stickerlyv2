# The database: what works, what is open

The newest fact wins: correct a line instead of adding one below it. What is set on the live project, and how to undo it: [LIVE_DATA.md](../LIVE_DATA.md).

## Works
- **2 Jan 2027, live from `stickerdock-database`, with the owner's yes:** `20261230000002_people_uploads.sql` and `20261230000003_old_report_needs_a_target.sql`. The same files are here since today, so the tests know them.
  `20261231000001` to `3` below don't clash with them: the only function both change is `report_content`, and the later version keeps the earlier fix.
- **27 Dec: every change up to `20261225000003` is on the live project.** The public key reads only the catalogue: the tables behind it answer
  "permission denied". An admin still reads all stickers. `python tools/discover_smoke.py` passes.
- 27 Dec, live: a search in Hindi letters works. "प्यार" finds as many stickers as "pyaar". The live server first refused this change, because it wants
  pg_trgm loaded before its setting; the file now does that. The local test database does not show this difference. How to undo it is written at the top of the file.
- 25 Dec, with the public key: the queue, the sources, the settings and the AI ledger give nothing.
- 23 Dec: two people on one phone each see only their own uploads.
- Three reports hide a sticker or pack; a takedown keeps its fingerprints, so it can't come back.
- 23 Dec: sign-in codes go out through the owner's Gmail.
- 29 Dec, local: 94 database tests and 3 migration runner tests passed.
- **30 Dec, live: taking one sticker out of a public pack, and StickerDock channels** (`20261229000001` to `3`, #49, #46). Rehearsed on the live database and undone, then
  applied: no row changed. A removal is for good in that pack, there is no button to undo it; the sticker stays public elsewhere. A pack left with fewer than 3 becomes a
  draft. The factory cannot put a removed sticker back: the database leaves it out. See `pack-removal.test.mjs` and `editorial-channels.test.mjs`.
- 31 Dec, local: 120 database tests, 0 failing (`backend/supabase/test`). `tools/gmail-sender/setup.py connect` uses the right migration file (`test_setup.py`).
- 31 Dec, local: a backup script, `tools/db-backup/db_backup.py`, gives back identical rows on invented data (`test_db_backup.py`). Never run on live.

## Ready, waits for the owner's yes
- **`20261231000001_graver_report.sql`**: today a second, worse report ("sexual", "involves a child") is dropped and the item stays public. This raises the reason and hides it (`graver-report.test.mjs`).
- **`20261231000002_public_gaps.sql`**: stops three free accounts on one address from hiding the whole catalogue (now 5 items a day per address), and hides the reviewing admin's id from creators (`public-gaps.test.mjs`).
- **`20261231000003_removed_files.sql`**: other stickers of a taken-down picture are hidden, and their files can be deleted (`removed-files.test.mjs`). First run the count query at its top.
- `python backend/supabase/migrate.py` applies all pending migrations. Check the list with `--dry-run` before any approved live run.

## Open
- **One crore stickers (#44).** `node catalogue-scale.mjs 250000` from `backend/supabase/test` measured the actual catalogue queries
  on generated rows. On this PC the feed took about 1 ms and common or Hindi search about 1 second. A hosted Postgres test with
  realistic captions, concurrent callers and more rows is open. Media capacity and cost are separate from search.
- **Guest and signed-in test (#51).** `persona-sticker-flow.test.mjs` passes for separate uploads, age-filtered search and distinct
  reports. The phone, live mailbox and 24-hour ticket flow are open.
- **One key per service.** The factory, the GPT editor and the collector all use the server key, which opens everything. Limited roles have to be
  proven on a free test project first, file storage above all. If they don't work well, a small function with its own token per service
  does it, as `intake` does. After that the old server key is replaced.
- **Signing in with a code from an email** has never been done to the end. The code is sent; nobody has typed one in.
- **People's accounts** ([research/anonymous-accounts.md](../research/anonymous-accounts.md)): deleting an account with everything in it, blocking a person,
  limits per account, a CAPTCHA against junk accounts, and how long registration data is kept.
- **A takedown or a hide leaves the sticker's file in the public `stickers` bucket**, so its old web address still opens the picture; `take_down`
  changes rows only. The takedown is not complete until the file is gone too. (Important.)
- Files of a deleted sync account stay in the `backups` bucket, and originals of people's uploads stay in `submissions`: no job deletes either, and how
  long they are kept is not decided. Both matter once cloud backup and uploads are on.
- 26 Dec, `test_migrate.py` checks that the Gmail setup tool uses the database repo's connection settings and can insert or update Vault entries. A real mailbox sign-in still needs a check.
- If the Gmail hook is ever switched off, Supabase's own "Confirm sign up" and "Magic Link" emails must contain `{{ .Token }}`, or the app's code
  screen can't be used.
- **Storage is over the free 1 GB** (1.07 GB on 25 Dec). 1,471 collected pictures are stored twice, 322 MB. The factory's `tools/collector_copies.py --apply`
  deletes the second copies; the collector's server needs its update first.
- Are there backups of the live database, and has anybody restored one? Not checked. Storage files and sign-in accounts are in no backup.
- No test project: every change is tried on a local database, then on the live one.
