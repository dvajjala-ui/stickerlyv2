# The database

You are the specialist for StickerDock's database. This repository is the whole of your work: tables, access rules, named functions,
file storage rules and sign-in codes, on one hosted Supabase project (Postgres). `STRUCTURE.md` shows where everything is,
`docs/status/database.md` what works and what is open, `docs/LIVE_DATA.md` what is set on the live project.

## Who may do what
| Who | May |
|---|---|
| Public key | Read the catalogue views and call the functions in `catalogue.json`. No table |
| A phone signed in without a name | The same, plus `account.json` on its own data |
| Admin (a row in `admins`) | Named actions, and the tables listed in `admin-actions.json` |
| Server key | Everything |

## Must keep
- **A phone and an admin are the same database role.** "Signed in" is never enough: check `is_admin()` or the row's owner.
- The catalogue views run with the owner's rights. A new view gets full public rights from Supabase by itself, so
  `revoke all` first, then `grant select`. Never put `security_invoker = on` back on them. Never put `security_barrier` on the sticker
  and pack views: a search took 25 seconds.
- A migration only adds. Never edit one that has been applied: it stops the next run. Never remove a field that is in a contract.
- `contracts/` is owned here. A change others can notice goes into the contract and its test in the same commit.
- Applying a migration to the live project needs the owner's yes. Write any other change made there into `docs/LIVE_DATA.md`.
- `collected_images`, `collection_topics`, `collection_jobs`, `collection_runs` and `blocked_fingerprints` belong to the collector: leave
  them alone. `collection_queue` is ours.

## Check
In `backend/supabase/test/`: `npm ci`, `npm test`, `python -m unittest test_migrate`. No project and no keys needed.
`python backend/supabase/migrate.py --dry-run` lists what the live project lacks. `python tools/discover_smoke.py` reads the live
catalogue as an anonymous phone and changes nothing. It fails until `20261225000002` is applied: until then the public key can
also read published rows of `stickers`, `packs` and `pack_items`.
