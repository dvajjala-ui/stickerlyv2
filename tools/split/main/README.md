# StickerDock, all services at once

The main repository. It holds what the seven services share: the plan, the owner's decisions, and one command for all of them. The code is in the services' own
repositories, which stand in this folder side by side.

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
Needs Git and Node.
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
| `node tools/all.mjs pull` | Brings all of them up to date |
| `node tools/all.mjs share` | After a change to a contract or a shared rule: copies it to everybody who holds a copy |

To work on one service, open its folder: it has its own guide. To work on several at once, open this one.

## Documents
[What comes next](docs/WORK_QUEUE.md) · [What works](docs/STATUS.md) · [All documents](docs/INDEX.md) · [Rules for working here](AGENTS.md)
