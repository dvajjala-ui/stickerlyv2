# Plan: split StickerDock into independent services

Written 24 Dec 2026 at the owner's request. The owner wants **one repository per service**, so that work on one does not need the whole
project. **Status, 25 Dec: there are seven services, each with a repository of its own: app, website, admin, database, backend, factory (six new
ones, private) and the collector, HandNavigate (it had one already). Each passes its tests alone. This repository is still the live one.** The new ones publish nothing until their variable `LIVE` is `on` (the factory: `WORKER_SCHEDULE`). The database change
of step 1 waits for the owner.

**Until a service has switched over, change it here only**, then make its repository again or carry the change over as a patch. Two places
to edit the same code would drift apart.

**What each repository knows:** its rules (`AGENTS.md`), what it does and how it is built (`STRUCTURE.md`, from `tools/split/structure/`), its own
contracts and the shared content rules. App, website, admin and factory also have one short skill about what lies behind the contract, read only when a
task needs it (`tools/split/skills/`). Nothing describes another service. `split.py` reports any mention of a file the repository
does not have. Two copies remain: the factory has the database changes, because its tests
compare against them, and the admin has the backend's file checks (`intake/lib.ts`).

**Goal:** change one service without touching, breaking or needing to understand the others. The app and website should not
know how stickers are collected or made. A leaked key should open one service, not everything.

## What ties the services together today (checked 24 Dec)

1. **The public can read how stickers are made.** The app asks for a clean list (`discover_stickers`), but the table behind it is
   open too. With the website's public key, a published sticker's `recipe`, `source_id`, `quality_signals`, `review_note` and
   `embedding` can be read. The collection tables, `source_images`, `settings` and `ai_calls` gave nothing.
2. **One master key does several jobs.** The sticker factory uses the Supabase server key, which skips every access rule. The
   GPT editor takes its keys from the collector's `.env` on the same server, so whoever gets into that server gets both.
3. **The database is the meeting point.** The admin reads and writes about 18 tables directly, so a renamed column can break it.
4. **Both repositories are public**, `stickerlyv2` and `handNavigation`. Anyone can read the collection and creation code and docs.
5. **One set of instructions covers everything.** Work on a button starts by reading about collectors, models and the VPS.

What is already good: the app, admin and worker have separate builds that run only when their own folder changes, the app and the
website hold only the public key, and the collector is already its own repository.

## The services, and what each may touch

| Service | Its job | May use | Must never have |
|---|---|---|---|
| **App** (`app/`) | Library, WhatsApp, maker, Discover | Public catalogue; the person's own likes, backup and submissions | Recipes, sources, AI keys, server keys, admin functions |
| **Website** (`site/`) | Show packs, legal pages | Public catalogue, read only | Everything else |
| **Admin** (`admin/`) | Review, takedown, owner uploads | Admin functions, as a signed-in admin | Server keys, AI keys |
| **Database** (`backend/supabase/`) | Tables, access rules, sign-in codes | Everything: it is the only doorway | AI keys, collector logins |
| **Backend** (`backend/supabase/functions/`) | Two functions: take in a collected picture, read a Telegram pack | The queue of pictures, the private picture store, the takedown list | People's data, AI keys |
| **Factory** (`backend/worker/`) | Check, make and pack stickers | Its queue, stickers, packs, its AI keys | People's accounts, likes, backups; collector logins |
| **GPT editor** (part of the factory's code, on the VPS) | Captions, trends, daily review | Caption mailbox, trends, review notes | Publishing, deleting, the collector's `.env` |
| **Collector** (`handNavigation`) | Find pictures | Read its jobs, add pictures with their source | Stickers, packs, people, settings |

The factory stays one service. Its steps and the GPT editor share the same safety and analysis code, and two copies of a
safety rule would drift apart.

## How they talk: the contracts

`contracts/` holds what crosses a border, with sample data. Everything else is private to its service. `contracts/README.md` lists them:
the catalogue, a person's own account data (found to be a border of its own while building), intake, and the admin's actions.

Each side gets a test against the same sample data, so a breaking change fails in the service that caused it.

## Steps, in order

Each step is useful alone, can be undone, and leaves the live app working.

| # | Step | Done when |
|---|---|---|
| 1 (built) | **Close the public gap.** Public views list only allowed columns and stop relying on table access; the public and ordinary signed-in users lose direct access to `stickers`, `packs` and `pack_items`; the search and related functions are adapted | The public key gets "permission denied" for `recipe`; app, website and admin still work; old app versions too, as the names stay |
| 2 (built) | **Contracts and sample data** in `contracts/`, checked by each service's tests | The app, website and admin run on sample data without the live system |
| 3 (built) | **One guide per service**: `app/AGENTS.md`, `site/`, `admin/`, `backend/supabase/`, `backend/supabase/functions/`, `backend/worker/`. Each says its job, its contract, its tests and the content rules that apply to it. The root file keeps only shared rules | A session opened in one folder can work without the other folders' docs |
| 4 (begun) | **One key per service.** Collector, editor and factory each get their own limited access; the editor gets its own `.env` (the code reads it, the file is not on the server yet) and Linux user | Each key is refused outside its row in the table above; then the old server key is replaced |
| 5 | **Admin through named actions**, one page at a time, starting with publish, hide and delete | No table writes left in `admin/src/api` |
| 6 (made, not switched over) | **Separate repositories**, wanted by the owner. Steps 4 and 5 can follow afterwards, inside the new repositories | Each builds and releases alone |

Things to know:
- **Step 1:** phones that sync sign in without a name, and to the database they look like any signed-in user. So the rule must be "is an
  admin", not "is signed in". `tools/discover_smoke.py` reads the tables directly and must change with it.
- **Step 4:** limited database roles have to be proven on a test project first, file storage above all. If they don't work well, each service
  gets its own small function with its own token, as `intake` does.
- **Step 6, cost:** private repositories get limited free GitHub time (2,000 minutes a month on the free plan; Mac minutes count
  ten times; check the current terms). At the last 13 days' pace a month is about 1,890 minutes for the factory, 1,440 for releases and 730
  for iPhone. So keep the **app and website public**, make the **factory and collector private**, and run the factory a little less
  often. Free GitHub Pages also needs a public repository, so a private admin would need another host.
- **Step 6, history:** old commits stay readable in any copy already made. Going private hides the code from then on, not before.

## Working on one service at a time

Open a session in that service's folder. It reads that folder's guide and `contracts/`, runs that folder's tests, and changes
nothing outside. A change that crosses a border goes contract first, then its owner (database or backend), then the services that use it.

## What the split does not change

- **The content rules apply in every service** (CONTENT_POLICY.md): nothing explicit, no sexualised real people, children never near adult
  content, source credit, working takedowns. Each service's guide states the ones it has to carry out.
- **It is not a way around limits.** An assistant working on the app needs less detail, but the guide still says plainly that the
  catalogue holds collected as well as made stickers. What a service may do depends on what it does, not on who was told.
- **It does not settle the sourcing risk.** Collecting from Pinterest stays the owner's accepted risk, whichever repository holds it.

## One repository per service: how to switch

`python tools/split/split.py <folder>` makes `stickerdock-app`, `-site`, `-admin`, `-database`, `-backend` and `-factory` on this computer, each
with its guide, structure file, contracts, builds and one first commit. `--env` also gives each a git-ignored `.env` with only its own settings.
The collector already has its own repository. The tool uploads nothing.
Made and pushed on 25 Dec: https://github.com/dvajjala-ui/stickerdock-app and so on, all private for now.
`--shared` later copies changed contracts into them.

What each needs on GitHub before it takes over:

| Repository | Public or private | Secrets and variables | Then |
|---|---|---|---|
| `stickerdock-database` | Private | None | Apply database changes from here only |
| `stickerdock-backend` | Private | None (its secrets stay in Supabase) | Deploy the functions from here only |
| `stickerdock-app` | Public (free Mac builds) | The four `ANDROID_…` signing secrets if set today; variables `SUPABASE_URL`, `SUPABASE_PUBLISHABLE_KEY` | Its first release appears; `APK_URL` in the website changes to it |
| `stickerdock-site` | Public (free Pages) | None | Shared pack links and the present download point to `stickerlyv2`, so that page must stay and send people on |
| `stickerdock-admin` | Private needs Vercel or a paid GitHub plan; public works with Pages | Variables `SUPABASE_URL`, `SUPABASE_PUBLISHABLE_KEY` | Its address changes, so it must be allowed in Supabase's sign-in settings |
| `stickerdock-factory` | Private | All the worker's present secrets and variables | Switch `WORKER_SCHEDULE` off in the old repository **before** switching it on here, or both make stickers |

Order: database, backend, app, website, admin, factory last. The old repository keeps working until each has taken over.

Two things to watch:
- **App version.** The version is counted from commits, and a phone refuses a lower one. The split writes the present count into
  `app/version-base.txt`, so the new repository continues from there. **On the day of the switch, raise it to the old repository's count of that day.** Releases from
  the old one must stop at that point.
- **Preview signing.** Without the signing secrets, preview builds use a key kept in the old repository's build cache. A new
  repository makes another one, and people with the preview app have to reinstall once.

## For the owner to decide

1. Apply the database change of step 1 to the live project?
2. Which repositories become public? All six new ones are private now. The app and website need it for free Mac builds and free Pages.
3. Before step 4: may a free Supabase test project be created?
