# Structure of the backend

One function on Supabase Edge Functions (TypeScript on Deno), not on the live system yet. A second one would get its own folder and secret, and
be deployed separately.

## Where things are
| Path | What it does |
|---|---|
| `backend/supabase/functions/intake/` | Takes one collected picture, hands out collecting jobs |
| … `index.ts` | The thin part that needs Deno: reads secrets, talks to the database and storage |
| … `lib.ts` | The rules, without Deno, so the tests can run them |
| … `README.md` | Requests, answers, set-up and examples |
| `backend/supabase/functions/test/` | Tests under Node, with stand-ins for everything outside |
| `backend/supabase/config.toml` | `intake` checks its own token, so Supabase's check is off |
| `contracts/intake.json` | What a caller of `intake` is told |
| `docs/status/backend.md` | What works and what is open |

## How `intake` works
Token → size → JSON → decode → type from the file's first bytes → fingerprint → taken down? 409 → known already? 200 → store the file privately → add the row → 201.

A body with an `action` is a job call: `claim` gives the next collecting job, `report` says how it goes.

## Settings
Kept in Supabase → Edge Functions → Secrets, never in Git: `INTAKE_TOKEN`. Supabase itself adds its address and keys.
`SUPABASE_ACCESS_TOKEN` in `.env` is only for deploying from this computer.

## Builds on GitHub
`functions.yml` runs the tests on every change to the code. Nothing is deployed from GitHub. To deploy, with the owner's yes, from `backend/`:
`supabase functions deploy intake --no-verify-jwt --project-ref <project>`.
