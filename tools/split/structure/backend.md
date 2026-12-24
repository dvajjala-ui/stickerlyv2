# Structure of the backend

Two functions on Supabase Edge Functions (TypeScript on Deno). Each is on its own: own folder, own secret, deployed separately.

## Where things are
| Path | What it does |
|---|---|
| `backend/supabase/functions/intake/` | Takes one collected picture, or answers a question about the queue |
| `backend/supabase/functions/telegram-pack/` | Lists a Telegram pack and hands over its files, one by one |
| … `index.ts` | The thin part that needs Deno: reads secrets, talks to the database and storage |
| … `lib.ts` | The rules, without Deno, so the tests can run them |
| … `README.md` | Requests, answers, set-up and examples |
| `backend/supabase/functions/test/` | Tests under Node, with stand-ins for everything outside |
| `backend/supabase/config.toml` | Both functions check their own key, so Supabase's check is off |
| `contracts/intake.json` | What a caller of `intake` is told |

## How `intake` works
Token → size → JSON → decode → type from the file's first bytes → fingerprint → taken down? 409 → known already? 200 → store the file privately → add the row → 201.

## How `telegram-pack` works
App key → pack name → hourly limit → ask Telegram with the bot → list without Telegram's own file ids → on the second call, one file of at most 1 MB.
Nothing is stored. It is switched off until `TELEGRAM_BOT_TOKEN` exists.

## Settings
Kept in Supabase → Edge Functions → Secrets, never in Git: `INTAKE_TOKEN` and `TELEGRAM_BOT_TOKEN`. Supabase itself adds its address and keys.
`SUPABASE_ACCESS_TOKEN` in `.env` is only for deploying from this computer.

## Builds on GitHub
`functions.yml` runs the tests on every change to the code. Nothing is deployed from GitHub. To deploy, with the owner's yes, from `backend/`:
`supabase functions deploy intake --no-verify-jwt --project-ref <project>`, and the same for `telegram-pack`.
