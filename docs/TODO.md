# What the owner asked for, by number

Code comments and database changes point to these numbers ("TODO 14"), so a number never changes its meaning. What to do next is in [WORK_QUEUE.md](WORK_QUEUE.md)
and on the page of each service: [STATUS.md](STATUS.md).

The full text with the owner's own words and every step, up to 25 Dec 2026: `git show db2e7af:docs/TODO.md`.

## Current work by service

- [Mobile app](https://github.com/dvajjala-ui/stickerdock-app/blob/main/docs/NEXT.md)
- [Storefront](https://github.com/dvajjala-ui/stickerdock-site/blob/main/docs/NEXT.md)
- [Admin](https://github.com/dvajjala-ui/stickerdock-admin/blob/main/docs/NEXT.md)
- [Database](https://github.com/dvajjala-ui/stickerdock-database/blob/main/docs/NEXT.md)
- [Intake backend](https://github.com/dvajjala-ui/stickerdock-backend/blob/main/docs/NEXT.md)
- [Sticker factory](https://github.com/dvajjala-ui/stickerdock-factory/blob/main/docs/NEXT.md)
- [Collector](https://github.com/dvajjala-ui/handNavigation/blob/stickerdock-docs/docs/NEXT.md)

## Numbered requests

| No. | Asked for | State |
|---|---|---|
| 0 | Runs by itself, admin closed, keys safe | Done. Open: one key per service, nobody fetches the factory's orders ([status/database.md](status/database.md), [status/collector.md](status/collector.md)) |
| 1 | Packs by theme, public when 12 to 15 fit together | Done. Weekly release of smaller packs is off (owner) |
| 2 | 18+ topics are collected | Done |
| 3 | No review rounds; three reports hide an item | Done. A photo of a stranger's child is kept back, also when it is a funny reaction picture (owner: keep it so?) |
| 4 | Import a pack by its Sticker.ly share link | Waits for the owner: is that fine with their terms? |
| 5 | Pick several stickers or packs, merge packs | Done |
| 6 | Remove packs from WhatsApp | Done: the app shows the steps. No app may remove a pack itself |
| 7 | Moving stickers | Done, also from GIF and video pins |
| 8 | Tap opens a sticker, hold shares it | Done. In "Mine" a hold picks several; in Discover it opens a preview with Send first |
| 9 | Better captions: setup and punchline, no lines that fit any picture | Done. 18+ lines are still tame |
| 10 | Admin pages for every source, sticker and pack | Done |
| 11 | More of Sticker.ly's ways | Done, also pack history by month |
| 12 | Plain words in the app, no long dashes | Done, guarded by a test |
| 13 | Logo, first run, 18+ switch, weekly summary, "For you" | Done. Open: new packs on a fixed day |
| 14 | Second WhatsApp without a computer | Built, never run on a phone, paused (owner) |
| 15 | Home: stickers first, cards can be closed | Done |
| 16 | Accounts without a name; uploads | Done and live. Open: CAPTCHA, signing in with an email code |
| 17 | Sticker.ly as a private reference | Researched ([research/stickerly-reference-pull.md](research/stickerly-reference-pull.md)). Needs the phone and the owner |
| 18 | Usage summary, rankings, film and song details, trend stickers | Rankings, twins, film details built. Open: monthly and yearly summary, songs, trend stickers (off) |
| 19 | The owner's prompts of 9 Dec, word for word | In the full text, see above |
| 20 | Stickers, not memes | The check is on. Open: cut-outs by default, the judge's key, 20 good and 20 bad grades ([status/factory.md](status/factory.md)) |
| 21 | Owners never upload | Replaced on 23 Dec: the owner uploads packs in the admin (AGENTS.md) |
| 22 | GPT does more of the making | Partly. List at the end of [GPT_EDITOR.md](GPT_EDITOR.md) |
| 23 | An old laptop as a second server | Researched, nothing done ([research/home-server-old-laptop.md](research/home-server-old-laptop.md)) |
| 24 | Free AI services: Gemini, Cloudflare, NVIDIA | Gemini and Cloudflare live. AI drawing is built, off. NVIDIA for tests only |
| 25 | Like stickers, liked ones on the profile | Done, also counts and several phones |
| 26 | A profile page in place of the WhatsApp tab | Done |
| 27 | A related sticker or pack opens at its top | Done |
| 28 | The reply finder is easy to find | Done |
| 29 | Which screen opens first: Discover or Home | Open, the owner picks. [app](https://github.com/dvajjala-ui/stickerdock-app/blob/main/docs/OWNER_TASKS.md) |
| 30 | A new name and logo | Open, research first. [database](https://github.com/dvajjala-ui/stickerdock-database/blob/main/docs/OWNER_TASKS.md) |
| 31 | Home made simple; a better place for the reply finder | Open, the owner picks. [app](https://github.com/dvajjala-ui/stickerdock-app/blob/main/docs/OWNER_TASKS.md) |
| 32 | Discover behaves the way people know from Instagram | Open. [app](https://github.com/dvajjala-ui/stickerdock-app/blob/main/docs/OWNER_TASKS.md) |
| 33 | Packs and single stickers look different | Partly there. [app](https://github.com/dvajjala-ui/stickerdock-app/blob/main/docs/OWNER_TASKS.md) |
| 34 | Space and borders in the grid, tried in Figma | Open, the owner picks. [app](https://github.com/dvajjala-ui/stickerdock-app/blob/main/docs/OWNER_TASKS.md) |
| 35 | New colours, tried in Figma | Open, the owner picks. [app](https://github.com/dvajjala-ui/stickerdock-app/blob/main/docs/OWNER_TASKS.md) |
| 36 | Hide what is not ready | Entry points hidden in code. Phone check open. [app](https://github.com/dvajjala-ui/stickerdock-app/blob/main/docs/OWNER_TASKS.md) |
| 37 | A profile picture from the start, a tighter profile | Default drawings and a smaller header built. Phone check open. [app](https://github.com/dvajjala-ui/stickerdock-app/blob/main/docs/OWNER_TASKS.md) |
| 38 | Voice stickers: seen in Discover, marked, quick to make | 16 are live, but far down in the feed. [app](https://github.com/dvajjala-ui/stickerdock-app/blob/main/docs/OWNER_TASKS.md), [factory](https://github.com/dvajjala-ui/stickerdock-factory/blob/main/docs/OWNER_TASKS.md), [website](https://github.com/dvajjala-ui/stickerdock-site/blob/main/docs/OWNER_TASKS.md) |
| 39 | Templates and more editing, free | Photo frames, crops, and undo and redo for the current photo or text sticker are built. Saved projects and phone checks are open. [app](https://github.com/dvajjala-ui/stickerdock-app/blob/main/docs/OWNER_TASKS.md) |
| 40 | Mine shows what is yours and what is from the app | Stickers show their source. The layout choice is open. [app](https://github.com/dvajjala-ui/stickerdock-app/blob/main/docs/OWNER_TASKS.md) |
| 41 | Liked as a pack; packs that are in WhatsApp | Local pack bookmarks and an Android list for confirmed packs built. Phone check open. [app](https://github.com/dvajjala-ui/stickerdock-app/blob/main/docs/OWNER_TASKS.md) |
| 42 | Clear the library with a backup, then bring stickers in again | Verified local backup and 30-day restore built. The vault stays separate. Phone check open. [app](https://github.com/dvajjala-ui/stickerdock-app/blob/main/docs/OWNER_TASKS.md) |
| 43 | A new opening screen | A tour is built, not in the released app. [app](https://github.com/dvajjala-ui/stickerdock-app/blob/main/docs/OWNER_TASKS.md) |
| 44 | Room for 1 crore stickers | 250,000 generated rows tested locally. Hosted load test and provider choice open. [database status](status/database.md) |
| 45 | Lighter checks for people's uploads; their packs kept apart | Still uploads keep the safety checks and skip optional editorial checks. Admin has a Community filter. Moving and sound upload support is open. [factory status](status/factory.md) |
| 46 | Named publishing profiles for StickerDock | Admin can choose a named StickerDock channel for an upload. Local database check passed. Channel names and automatic factory routing are open. [admin status](status/admin.md), [database status](status/database.md) |
| 47 | People can send in reference pictures | Open. [backend](https://github.com/dvajjala-ui/stickerdock-backend/blob/main/docs/OWNER_TASKS.md), [app](https://github.com/dvajjala-ui/stickerdock-app/blob/main/docs/OWNER_TASKS.md), [database](https://github.com/dvajjala-ui/stickerdock-database/blob/main/docs/OWNER_TASKS.md) |
| 48 | Reports with a number, a mail and a 24 hour limit | The report clock is live. The app gives a number and lists "My reports" (released 31 Dec). Waiting: the fix for a second, worse report ([WORK_QUEUE.md](WORK_QUEUE.md) item 18). Phone check open. |
| 49 | Take one sticker out of a pack for everybody | Admin action, public pack update and linked copy refresh built. New exports follow the updated pack. Device and live checks are open. [admin status](status/admin.md), [database status](status/database.md) |
| 50 | A wider mix: couples, baby, moving, 18+ | Open. [factory](https://github.com/dvajjala-ui/stickerdock-factory/blob/main/docs/OWNER_TASKS.md) |
| 51 | Test guest and signed-in profiles, sticker types and reports | Local account and report checks added. App, 24-hour tickets and live checks are open. See [test cases](TEST_MATRIX.md#accounts-sticker-types-and-moderation-todo-51). [database](https://github.com/dvajjala-ui/stickerdock-database/blob/main/docs/OWNER_TASKS.md), [app](https://github.com/dvajjala-ui/stickerdock-app/blob/main/docs/OWNER_TASKS.md) |
| 52 | More stickers a day | Bad inputs no longer waste available reading slots. The provider limit and live output still need measuring. [factory status](status/factory.md), [collector status](status/collector.md) |
