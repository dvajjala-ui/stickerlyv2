# Status

What works and what is open stands on one page per service. Only claims backed by a test, a build, or a look at a phone or the live system.

[App](status/app.md) · [Website](status/site.md) · [Admin](status/admin.md) · [Database](status/database.md) · [Backend](status/backend.md) ·
[Factory](status/factory.md) · [Collector and server](status/collector.md)

What to do next, and what waits for the owner: [WORK_QUEUE.md](WORK_QUEUE.md). Older entries, up to 25 Dec 2026: `git show db2e7af:docs/STATUS.md`.

## Deployment changes on 26 Dec 2026

- The split website and admin now have live Vercel builds. The existing GitHub Pages addresses still respond. See the service status pages above for the checks.
- The split factory passed its [first live run](https://github.com/dvajjala-ui/stickerdock-factory/actions/runs/51987572537) and took over the schedule. The old schedule is off.

## Live snapshot on 25 Dec 2026
| Part | State |
|---|---|
| Where it runs from | The repository `stickerlyv2`. The service repositories publish nothing yet ([SERVICE_SPLIT_PLAN.md](SERVICE_SPLIT_PLAN.md)) |
| App | Preview builds on the [`latest` release](https://github.com/dvajjala-ui/stickerlyv2/releases/tag/latest): Android of 25 Dec, iPhone of 24 Dec (unsigned, for side-loading). Not in a store |
| Website and admin | On GitHub Pages; both answer. The admin asks for a sign-in |
| Catalogue | 444 public stickers, 21 public packs, 1,172 pictures waiting to be read or made |
| Factory | Runs by itself on GitHub several times a day; about 46 pictures a day is the most its free picture reader allows |
| Collector | Last run 25 Dec, 05:15 UTC; 40 pictures a day from Pinterest |
| GPT editor | On the owner's server: news topics, captions, a daily review |
| Database | Public pack removal and editorial channels went live on 30 Dec. The local 31 Dec migrations and two earlier changes still need approval. See [database status](status/database.md). |

## Tests on this PC, 25 Dec 2026, 0 failed
| App | Admin | Database | Backend | Factory | Website |
|---|---|---|---|---|---|
| 397 shared, 57 Android | 312 | 91, and 3 for `migrate.py` | 23 | 1,406 (24 Dec) | `smoke.py` passes |
