# StickerDock, all services at once

This repository holds what the services share: the product, the plan, the owner's decisions, and one command for all repositories. The code of a service is in its own
repository, in a folder beside this file. Git ignores those folders here: a change in `stickerdock-app/` is committed in `stickerdock-app/`.

Read `docs/PRODUCT.md`, `docs/ARCHITECTURE.md`, `docs/CONTENT_POLICY.md` and the top of `docs/WORKLOG.md` before changing anything. Every document is listed in
`docs/INDEX.md`.

The database is the shared runtime service. This repository is the workspace for people and assistants working across services. Start here for system-wide questions or work that needs more than one repository. Open a service repository directly for work confined to that service and its contracts.

## Services
| Folder | Service | What works, what is open |
|---|---|---|
| `stickerdock-app/` | App for Android and iPhone | `docs/status/app.md` |
| `stickerdock-site/` | Website | `docs/status/site.md` |
| `stickerdock-admin/` | Admin panel | `docs/status/admin.md` |
| `stickerdock-database/` | Database. Owns the contracts, the shared rules and the content policy | `docs/status/database.md` |
| `stickerdock-backend/` | Takes in collected pictures. Owns `contracts/intake.json` | `docs/status/backend.md` |
| `stickerdock-factory/` | Makes stickers and packs; the GPT editor | `docs/status/factory.md` |
| `handNavigation/` | Collector, and the server | `docs/status/collector.md` |

## Working across services
1. **Until a service has switched over, its code is changed in `stickerlyv2`, not here** (`docs/SERVICE_SPLIT_PLAN.md`).
2. Start with `node tools/all.mjs status`: is everything here, clean and up to date?
3. Before you change anything in a service's folder, read its `AGENTS.md`. Its rules count there. Run its commands from its own folder.
4. A change that crosses a border goes in this order: the contract, its owner, then the services that use it. `node tools/all.mjs share` copies the contract to everybody who
   holds a copy.
5. Run the tests of every service you touched. Commit in every repository you touched, with the same first line. Sending to GitHub needs the owner's yes, because a service
   that has switched over publishes with it.

