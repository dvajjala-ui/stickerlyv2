# When something stops

Nothing sends a message yet when a part stops. Discover then simply stops changing. Look once a week.

| Part | Is it running? | If not |
|---|---|---|
| Factory | [Its runs on GitHub](https://github.com/dvajjala-ui/stickerlyv2/actions/workflows/worker.yml), or Overview in the admin: a run every day | `WORKER_SCHEDULE` must be `on`. GitHub starts it only 1 to 4 times a day, so 12 quiet hours are normal. Open the red run and read its last lines |
| Collector | Newest picture in Sources in the admin: not older than 36 hours | Oracle console, Compute, Instances: is the server running? Oracle stops a free server that sits idle for 7 days; press Start. Still nothing: Pinterest wants somebody to sign in again ([ORACLE_VM.md](ORACLE_VM.md)) |
| GPT editor | Trends from today in the admin | The ChatGPT plan's limit is used up (it tries again by itself), or the login ran out: sign in on the server ([GPT_EDITOR.md](GPT_EDITOR.md)) |
| New stickers in Discover | Newest sticker not older than two days | Pictures waiting for the free AI limits are normal. Nothing at all: look at the factory |
| Sign-in emails | A code arrives in a minute | The owner's Gmail allows about 100 a day ([GMAIL_SENDER.md](GMAIL_SENDER.md)) |
| Storage and traffic | Supabase, usage page | Free: 1 GB of files, 5 GB of traffic a month. Files are over the limit since December ([status/database.md](status/database.md)) |

`python -m stickerworker status` in `backend/worker` shows the queue, the content and the AI use of today.

## What can never be brought back
- **The Android signing key.** Keep a copy in a second place ([KEYS.md](KEYS.md)).
- **The live database.** `python tools/db-backup/db_backup.py save <new folder>` copies every row and changes nothing; `check <folder>` tests the
  files. The folder holds personal data: an encrypted disk, never Git. Not run on the live project yet. To rebuild in a new project: set
  `RESTORE_DB_*`, then `prepare <folder>`, `restore <folder>` and `migrate.py`. Storage files, sign-in accounts, Vault and timers are not in it.

## Still to build
- One line in the admin's Overview, in plain words: "Collecting: fine, 2 hours ago" or "Stopped for 2 days: sign in on the server". Green or amber, and the one thing to do.
- Warn when no picture came for 36 hours, no pack for 48 hours, or a run failed.
- Seasonal packs leave the top of Discover after their date but stay searchable. No topic may flood Discover.
- A regular check that nothing taken down has come back.
