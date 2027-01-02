# StickerDock, all services at once

Open this repository for the full architecture or for work that touches several services. It holds the product decisions and the tools to clone and update all seven repositories in one folder. Supabase, owned by `stickerdock-database`, is the shared runtime service.

Open a service repository on its own for work on that service. Each has its own setup, tests and interface contracts.

[Full architecture](docs/ARCHITECTURE.md) · [Product](docs/PRODUCT.md) · [Cross-service working rules](AGENTS.md)

| Folder | What it is |
|---|---|
| [`stickerdock-app`](https://github.com/dvajjala-ui/stickerdock-app) | The app for Android and iPhone |
| [`stickerdock-site`](https://github.com/dvajjala-ui/stickerdock-site) | The website |
| [`stickerdock-admin`](https://github.com/dvajjala-ui/stickerdock-admin) | The admin panel |
| [`stickerdock-database`](https://github.com/dvajjala-ui/stickerdock-database) | The database, and the contracts between the services |
| [`stickerdock-backend`](https://github.com/dvajjala-ui/stickerdock-backend) | Takes in collected pictures |
| [`stickerdock-factory`](https://github.com/dvajjala-ui/stickerdock-factory) | Makes the stickers and packs |
| [`handNavigation`](https://github.com/dvajjala-ui/handNavigation) | Collects the pictures |

**Until a service has switched over, [`stickerlyv2`](https://github.com/dvajjala-ui/stickerlyv2) is the live one, and changes are made there.** Where that stands:
[docs/SERVICE_SPLIT_PLAN.md](docs/SERVICE_SPLIT_PLAN.md).

## On a new computer
Needs Git, Node and GitHub access to the service repositories.
```
git clone https://github.com/dvajjala-ui/stickerdock-main stickerdock
cd stickerdock
node tools/all.mjs get
```
Then each service's `.env`: [docs/KEYS.md](docs/KEYS.md) says who needs what.

## Every day
| Command | Does |
|---|---|
| `node tools/all.mjs status` | Shows for every repository: open changes, commits to send, commits to fetch |
| `node tools/all.mjs pull` | Fast-forwards this repository and each service checkout from its own upstream |
| `node tools/all.mjs share` | After a change to a contract or a shared rule: copies it to everybody who holds a copy |

## Documents
[What comes next](docs/WORK_QUEUE.md) · [What works](docs/STATUS.md) · [All documents](docs/INDEX.md) · [Rules for working here](AGENTS.md)
