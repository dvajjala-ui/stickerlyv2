# One repository per service

The owner wants each part of StickerDock in a repository of its own, so that work on one does not need the rest, and one main repository for work on
all of them at once.

**State, 25 Dec 2026:** all repositories exist and pass their tests alone. **`stickerlyv2` is still the live one.** The new ones publish nothing until their
variable `LIVE` is `on` (the factory: `WORKER_SCHEDULE`).

**Until a service has switched over, change it in `stickerlyv2` only,** then bring the new repositories up to date with [the tool](#the-tool). Two places to edit the
same code would drift apart. The collector is different: its code was always in `handNavigation`, so its documents are there too.

## The repositories
All are at `https://github.com/dvajjala-ui/<name>`, and side by side on the PC in `D:\5. GitUploaded\stickerdock\`.

| Repository | Its job | May use | Must never have |
|---|---|---|---|
| `stickerdock-app` | Library, WhatsApp, maker, Discover | Public catalogue; the person's own likes, backup and uploads | How stickers are made, AI keys, server keys |
| `stickerdock-site` | Show packs, legal pages | Public catalogue, read only | Everything else |
| `stickerdock-admin` | Look, hide, take down, owner's uploads | Admin actions, as a signed-in admin | Server keys, AI keys |
| `stickerdock-database` | Tables, access rules, sign-in codes | Everything: it is the only doorway | AI keys, collector logins |
| `stickerdock-backend` | Take in a collected picture | The queue of pictures, the private picture store, the takedown list | People's data, AI keys |
| `stickerdock-factory` | Check, make and pack stickers; the GPT editor | Its queue, stickers, packs, its AI keys | People's accounts, likes, backups; collector logins |
| `handNavigation` | Find pictures (the collector) | Read its jobs, add pictures with their source | Stickers, packs, people, settings |
| `stickerdock-main` | Shared documents, and one command for all seven | The seven folders beside it | Keys, code of a service |

The factory stays one service: its steps and the GPT editor share the same safety code, and two copies of a safety rule would drift apart.

**What each repository knows:** its rules (`AGENTS.md`), how it is built (`STRUCTURE.md`), its own documents, its contracts and the shared content rules. Nothing in it
describes the inside of another service.

## Crossing a border
`contracts/` holds everything that crosses one, with sample data, and each side tests against it. A change goes in this order: the contract, then its owner (database or
backend), then the services that use it.

Two copies remain on purpose: the factory has the database changes, because its tests compare against them, and the admin has the backend's file checks
(`intake/lib.ts`). The main repository's `node tools/all.mjs share` brings copies up to date.

## Steps
| No. | Step | State |
|---|---|---|
| 1 | The public key reads the catalogue and nothing behind it | Built. Waits for the owner's yes ([WORK_QUEUE.md](WORK_QUEUE.md) item 18) |
| 2 | Contracts and sample data | Done |
| 3 | One guide per service | Done |
| 4 | One key per service | Begun: the plan is in [KEYS.md](KEYS.md) |
| 5 | The admin through named actions only, one page at a time: publish, hide and delete first | Open |
| 6 | Separate repositories | Made. Not switched over |

- **Step 1:** phones that sync sign in without a name, and to the database they look like any signed-in person. So a rule must say "is an admin", never "is signed in".
- **Step 4:** limited roles have to be proven on a test project first, file storage above all. If they don't work well, each service gets a small function with its own
  token, as `intake` does.

## How to switch a service over
Order: database, backend, app, website, admin, factory last. Which keys and settings each needs is in [KEYS.md](KEYS.md). Then:

| Repository | On the day |
|---|---|
| `stickerdock-database` | Apply database changes from here only |
| `stickerdock-backend` | Put functions live from here only |
| `stickerdock-app` | Raise `app/version-base.txt` to the old repository's number of commits, because a phone refuses a lower version. Then `LIVE` on. Releases from the old one stop. `APK_URL` in the website changes |
| `stickerdock-site` | `LIVE` on. The old page stays and sends people on, because shared links point to it |
| `stickerdock-admin` | `LIVE` on. Its new address goes into Supabase's sign-in settings |
| `stickerdock-factory` | `WORKER_SCHEDULE` off in the old repository **first**, then on here. Otherwise both make stickers |

Without the signing key, the new app repository signs its preview builds with another test key, and people with the preview app have to install it again once.

## Public or private
- The owner wants all repositories public for now (25 Dec). Then building is free without a limit, Mac builds included, and so are GitHub's web pages.
- Private ones share 2,000 free minutes a month, and Mac minutes count ten times. The factory alone needs about 1,900.
- Going private later hides the code from then on. Copies made before stay out there. So: no key, no private data in any repository, ever.

## The tool
`tools/split/split.py` in `stickerlyv2` writes each repository's files: code, documents, guide, structure page, contracts and builds. It sends nothing to
GitHub; an update only asks it for new commits. It needs Python; the factory's own does: `backend\worker\.venv\Scripts\python.exe`.

| Command | Does |
|---|---|
| `split.py "D:\5. GitUploaded\stickerdock" --update` | Brings every repository there to today's state, where that loses nothing. A file that exists only there is kept. Look at the result, run the tests and commit there |
| `split.py <folder> --update --only app --replace FILE` | Takes the version from here for a file that was changed there. Repeat `--replace` for more files. It never deletes one |
| `split.py <new folder>` | Makes all of them from nothing, each with one first commit. With `--env` each gets a `.env` with only its own settings |

It also names every link that leads nowhere and every file that no repository gets.

**An update never undoes newer work.** It changes nothing in a repository that has open changes, is behind its GitHub copy, or holds work of its own, and it says
which files and commits those are. Then bring that work into `stickerlyv2` first, or leave that repository out and work in it. The tool knows its own writing from
`.split-record.json`, which it puts in each repository: commit it with the result and never edit it. A repository made before there was a record is compared with its
first commit, so its first update may also name files that an earlier update changed. Compare those and name each with `--replace`.

## What the split does not change
- **The content rules apply in every service** ([CONTENT_POLICY.md](CONTENT_POLICY.md)): nothing explicit, no sexualised real people, children never near adult content, source credit,
  working takedowns. Each guide states the ones it has to carry out, and says plainly that the catalogue holds collected as well as made stickers.
- **Collecting from Pinterest** stays the owner's accepted risk, whichever repository holds the code.
