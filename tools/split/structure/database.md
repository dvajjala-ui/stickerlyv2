# Structure of the database

One hosted Supabase project (Postgres), described by the files here. The collector has five tables of its own in it (`AGENTS.md` names them).

## Where things are
| Path | What it does |
|---|---|
| `backend/supabase/migrations/` | The database, one file per change, applied in name order. The first, `…_core.sql`, holds the main tables |
| `backend/supabase/migrate.py` | Applies what is missing, each file once, and stops if an applied file was changed |
| `backend/supabase/test/` | Every migration on a local Postgres (`project.mjs`), and what each kind of visitor can and cannot do |
| `contracts/` | What others are promised. Owned here |
| `tools/gmail-sender/` | Sends the sign-in codes: a Google script (`Code.gs`) and its set-up (`setup.py`) |
| `tools/discover_smoke.py` | Reads the live catalogue like a phone, changes nothing |
| `backend/supabase/demo/` | How the old open demo was opened and closed. A record only |
| `docs/status/database.md` | What works and what is open |
| `docs/LIVE_DATA.md` | What is set on the live project, what was changed there by hand, how to undo it |
| `docs/` | Content policy, reports and hiding, the email sender, research on accounts without a name |

## What is in it
| Area | Tables |
|---|---|
| Catalogue | `stickers`, `packs`, `pack_items`, `sticker_uses`, `sticker_popularity`, `sticker_embeddings`, `title_checks` |
| Pictures waiting | `source_images`, `source_intake_records`, `source_collections`, `collection_queue` |
| Reports and safety | `reports`, `takedowns`, `protected_people`, `moderation_secret` |
| People | `creator_profiles`, `sticker_submissions`, `creator_pack_proposals`, `creator_pack_reviews`, `sticker_likes`, `sticker_unlikes`, `sync_accounts`, `sync_phones`, `sync_tries`, `cloud_backups`, `backup_files` |
| Owner | `admins`, `settings`, `sticker_grades`, `owner_packs`, `owner_pack_items`, `trends` |
| Records and limits | `worker_runs`, `ai_calls`, `auth_email_sends` |

**Views:** `discover_stickers`, `discover_packs` and `discover_creators` are public; `library_pending` is not.
**File storage:** `stickers` is public. `sources`, `submissions` and `backups` are private.

## How a change is made
1. A new file in `migrations/`, dated after the last one. It only adds.
2. A test that shows who can and who cannot use it.
3. If others notice it: the contract, in the same commit.
4. `migrate.py --dry-run`, the owner's yes, `migrate.py`, then `discover_smoke.py`.

## Settings
In `.env`: `SUPABASE_DB_HOST`, `_PORT`, `_USER`, `_PASSWORD`, `_NAME` for `migrate.py`; `SUPABASE_URL` and `SUPABASE_PUBLISHABLE_KEY` for the live check.
GitHub needs none: `schema.yml` tests every code change on a local Postgres and never touches the live project.
