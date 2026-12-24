# The platform (database, sign-in, functions)

**Job:** keep the data, decide who may see and do what, and be the only door between the other services.
**It owns `contracts/`.** A change others can notice goes into the contract and its test in the same commit.

- `migrations/`: the database, one file per change, applied in name order. `functions/intake`: collectors deliver here.
  `functions/telegram-pack`: reads a Telegram pack for the app. `tools/gmail-sender`: sends the sign-in codes.
- `test/`: every migration on a local Postgres, with what the public key, a phone, an admin and the server key can each do.

## Who may do what
| Who | May |
|---|---|
| Public key (app, website) | Read the catalogue views and call the functions in `catalogue.json`. No table |
| A phone signed in without a name | The same, plus `account.json` on its own data |
| Admin (a row in `admins`) | Named actions, and the tables listed in `admin-actions.json` |
| Collector | The intake function with its token |
| Factory (server key) | Everything today. Its own limited key is step 4 of the split plan |

## Must keep
- **A phone and an admin are the same database role.** "Signed in" is never enough: check `is_admin()` or the row's owner.
- The catalogue views run with the owner's rights. A new view gets full public rights from Supabase by itself, so
  `revoke all` first, then `grant select`. Never put `security_invoker = on` back on them.
- A migration only adds. Never edit one that has been applied: it stops the next run. Never remove a field phones still read.
- Applying a migration to the live project needs the owner's yes. The project is shared with the collector: leave its tables alone.

## Check
In `backend/supabase/test/`: `npm ci`, `npm test`, `python -m unittest test_migrate`.
`python backend/supabase/migrate.py --dry-run` lists what the live project lacks. `python tools/discover_smoke.py` reads the live catalogue as
an anonymous phone and changes nothing.
