# The database: what works, what is open

The newest fact wins: correct a line instead of adding one below it. What is set on the live project, and how to undo it: [LIVE_DATA.md](../LIVE_DATA.md).

## Works
- 25 Dec: 91 tests and 3 for `migrate.py`, 0 failed. All changes up to `20261224000005` are on the live project.
- 25 Dec, with the public key: the queue, the sources, the settings and the AI ledger give nothing.
- 23 Dec: two people on one phone each see only their own uploads.
- Three reports hide a sticker or pack; a takedown keeps its fingerprints, so it can't come back.
- 23 Dec: sign-in codes go out through the owner's Gmail.

## Ready, waits for the owner's yes
- **`20261225000002_catalogue_only.sql`** closes a gap: until it is applied, anybody with the public key can read how a published sticker was made
  (`recipe`, `source_id`, `quality_signals`, `review_note`). Checked again on 25 Dec: still open.
- **`20261225000003_hindi_search.sql`**: a search typed in Hindi letters finds the Hinglish stickers. On a copy of the live stickers "प्यार" finds 53 and "गुस्सा"
  64; today both find none. How to undo it is written at the top of the file.
- `python backend/supabase/migrate.py` applies both at once; it can't leave one out. `python tools/discover_smoke.py` fails before and passes after.

## Open
- **One key per service.** The factory, the GPT editor and the collector all use the server key, which opens everything. Limited roles have to be
  proven on a free test project first, file storage above all. If they don't work well, a small function with its own token per service
  does it, as `intake` does. After that the old server key is replaced.
- **Signing in with a code from an email** has never been done to the end. The code is sent; nobody has typed one in.
- **People's accounts** ([research/anonymous-accounts.md](../research/anonymous-accounts.md)): deleting an account with everything in it, blocking a person,
  limits per account, a CAPTCHA against junk accounts, and how long registration data is kept.
- **A takedown or a hide leaves the sticker's file in the public `stickers` bucket**, so its old web address still opens the picture; `take_down`
  changes rows only. The takedown is not complete until the file is gone too. (Important.)
- `contracts/admin-actions.json` says `take_down` removes a sticker, pack or source for good and blocks its return; the function knows only sticker and
  pack, does nothing for a source, and blocks nothing for a pack.
- Files of a deleted sync account stay in the `backups` bucket, and originals of people's uploads stay in `submissions`: no job deletes either, and how
  long they are kept is not decided. Both matter once cloud backup and uploads are on.
- `tools/gmail-sender/setup.py connect` stops before it saves the address and key in Vault: it imports `stickerworker.migrate`, now
  `backend/supabase/migrate.py`. Until it is repaired, do step 4 of [GMAIL_SENDER.md](../GMAIL_SENDER.md) by hand.
- If the Gmail hook is ever switched off, Supabase's own "Confirm sign up" and "Magic Link" emails must contain `{{ .Token }}`, or the app's code
  screen can't be used.
- "Start fresh" in the admin can't delete the files of stickers and sources: no storage rule allows it.
- **Storage is over the free 1 GB** (1.07 GB on 25 Dec). 1,471 collected pictures are stored twice, 322 MB. The factory's `tools/collector_copies.py --apply`
  deletes the second copies; the collector's server needs its update first.
- Are there backups of the live database, and has anybody restored one? Not checked.
- No test project: every change is tried on a local database, then on the live one.
