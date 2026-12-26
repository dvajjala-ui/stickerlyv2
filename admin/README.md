# StickerDock admin

The owner's web panel: look at collected pictures and finished stickers, edit them and take them down, build and upload packs, answer
reports, steer collecting, change settings. What works and what is open: [docs/status/admin.md](../docs/status/admin.md).

Vite, React 19, TypeScript, React Router 8, `@supabase/supabase-js`, plain CSS. It is a static page without a server of its own. The
database decides who is an admin (`public.is_admin()`, table `public.admins`), never this code.

There are no review rounds (owner, 9 Dec 2026). The factory, the program that makes the stickers, publishes every one that passes the fixed
content rules ([contracts/RULES.md](../contracts/RULES.md)). Once 3 different people (the default) report an item, it is hidden by itself;
an admin then restores it or takes it down.

## Try it with made-up data

```bash
cd admin
npm ci
npm run dev          # http://localhost:5173
```

Without `VITE_SUPABASE_URL` and `VITE_SUPABASE_ANON_KEY`, or with a placeholder in them (`<`, `your-` or `your_`), the panel runs on made-up
data under a lime **Demo data** banner. Edits work and are gone after a reload. The first visit is signed in as the demo's admin; any other
address shows "Not authorised". `VITE_DEMO=true` forces this mode.

| Script | Does |
| --- | --- |
| `npm run dev` | Starts the panel here, with made-up data unless `.env.local` is filled in |
| `npm run build` | Checks the types, then builds into `dist/` |
| `npm run typecheck` | Checks the types only |
| `npm test` | Runs the tests, without network. `npm run test:watch` runs them again after every change |
| `npm run lint` | Checks the style; any warning fails |
| `npm run preview` | Shows `dist/` here |

## Connect to Supabase

1. Copy `.env.example` to `.env.local` (Git ignores it) and fill in `VITE_SUPABASE_URL` and `VITE_SUPABASE_ANON_KEY`: the anon key, or the
   newer one that starts with `sb_publishable_`. Both are public. **Never put the server key in a `VITE_` variable:** the browser gets it.
2. The database must have its newest changes. Without them some pages fail.
3. Supabase → Authentication → URL configuration: **Site URL** is the admin's address, and `http://localhost:5173/**` and
   `https://<admin-domain>/**` are redirect URLs. They count for emails with a link, which Supabase's own mailer sends.
4. The codes come from the owner's Gmail script ([GMAIL_SENDER.md](../docs/GMAIL_SENDER.md)), because Supabase's own mailer sends only 2
   emails an hour (Dec 2026).

### Sign-in and the first admin

Type your email, press **Email me a sign-in code** and type the code (6 to 10 digits). **Send again** works after 60 seconds. The browser
keeps you signed in on this device; **Sign out** ends it on this device only.

An admin is an account listed in `public.admins`. The panel can't add one, on purpose:

1. Sign in once with the new admin's email. That makes the account, and the page says **Not authorised** with the SQL that is needed.
2. Press **Copy SQL** and run it in Supabase → SQL editor.
3. Press **Check again**.

Keep Supabase's "Allow new users to sign up" on. The app needs it: a phone gets an account without a name to sync and to send stickers in.

## Put it online (needs the owner's yes)

`npm run build` makes `dist/`. Any host for static files will do if an unknown path shows `index.html`. `VITE_BASE` is the folder it is
served from (default `/`). Afterwards allow the new address in Supabase (step 3 above).

- **GitHub Pages:** `.github/workflows/pages.yml` builds and publishes it. Pages can't send the headers below.
- **Vercel:** root directory `admin`, preset Vite, the two `VITE_` values; `vercel.json` has the rest. Keep "Include files outside the root
  directory in the Build Step" on: the build uses `backend/supabase/functions/intake/lib.ts`.
- **Cloudflare Pages:** root directory `admin`, build `npm run build`, output `dist`, the two `VITE_` values and `NODE_VERSION=24`.
  `public/_headers` has the headers. Unknown paths show `index.html` because there is no `404.html`.

The headers forbid showing the panel inside another page (`X-Frame-Options: DENY`), because a take down is one click, and keep it out of
search engines. There is no open demo of the live data.

## Pages

### Overview

- One line says whether everything works. Green: the last runs were fine. Amber: no run was ever recorded. Red: no run for 24 hours, or the
  newest finished run of a step failed.
- **Needs you now**, the most urgent first: open reports, packs people proposed, draft packs only you can publish, pictures that failed,
  stickers to grade.
- Six numbers that open their list: Pictures waiting, New user uploads, Published today, Open reports, Packs to review, Packs live. A day
  starts at midnight Indian time.
- AI use today against the daily limits, where the collected pictures are, and the last 12 runs, folded away.

### Pictures

Every collected picture, 48 per page. **User uploads** shows only what people sent in. **Quick views** are ready-made filters, and **Save
this view** keeps your own.

- Filters: status, kind, safety rating. Under **More filters**: topic, reaction, subject, film (name, year, Wikidata id, check), site,
  category, format, language, region, content label, text on the picture, possible child, collected by. Sort: newest, sticker score,
  recently read.
- An open picture shows the original (an explicit one only after a click), where it came from, how it arrived, what the AI read, the raw
  data and the stickers made from it. A refused one shows the reason in plain words.
- **Analyze again** is the only action, for one picture or a selection: status back to `screened`, tries back to 0. Taken-down pictures and
  ones being worked on are skipped.
- **Upload** by button or by dropping files on the page: PNG, JPEG, WebP, GIF, MP4 or WebM, up to 10 MB. The browser reads the real type
  from the file and looks for takedowns and copies before it sends. The row gets `site=upload`, `collector=admin`, status `new`.

### Stickers

Every sticker the factory made, 60 per page. Search looks in the caption, description, tags, emojis, category, and film and search details.

- Filters: status (Published, Hidden, Rejected, Taken down, Draft (old), Held (old)), rating, still or moving, whose words are on it. Under
  **More filters**: recipe, who wrote the caption, category, film, decade, line, song, reaction, occasion, when to send it, words on the
  picture.
- Sort: newest, recently published, Discover rank, quality, lowest score first, file size.
- Select with the tick (shift for a range) or **Select page**. With the whole page selected, **Select all N matching** takes up to 2,000.
- **Restore N** makes hidden stickers public again and dismisses their open reports.
- **Take down N**, once a reason is picked (copyright, person, hate, sexual, minor, other). More than 25 at once asks first. Ones already
  down are skipped. The ones that failed are listed and stay selected, so a second try sends nothing else.
- An open sticker lets you edit the caption (up to 140 characters), 1 to 3 emojis, tags, category, rating, film and search details, the AI
  label (Indian IT Rules) and the note. It shows the publish checks, your grade, the quality score with its reasons, the Discover rank (up
  to 30), the credit with a link to the source picture, and the file.
- **Take down** in an open sticker works at once with the reason shown. A taken-down sticker can't be edited.
- The quality score is only recorded. It never holds a sticker back.

**Old rows.** Rows from before 9 Dec 2026 can still be `draft` or `held`. **Publish**, or **Publish N** for a selection, makes them public
under the rules below; blocked ones are listed under "Not published", and more than 25 at once asks first.

- A held row changes only while it is still `held`. Rows with the note `bulk-archived-2026-12-03` are never published in bulk.
- A private clip (`sources/clip-review/`) is published only from its own page, once its animation has loaded. The panel checks its SHA-256,
  copies it to `stickers/reviewed-clip/` and publishes it only if nothing changed meanwhile.

### Packs

50 per page, with a title search and a type filter. **Creator pack proposals** stands on top while there are any: approve one under a title
you type, which makes a draft pack, or reject it with a reason if you like.

- **Active packs** are public.
- **Building packs** are drafts. Only a `series` pack goes public by itself, once it holds enough public stickers ("9 of 12"); with **Weekly
  release** on, also once a week from the smaller size. Any other type waits for you.
- **Archived and down:** open an archived pack to make it a draft again. A hidden pack is restored from Reports. A taken-down one is
  read-only. A pack is taken down only from Reports.

A `series` draft that was never public belongs to the factory if it has one of the factory's own series keys: stickers of another theme
leave it, and under an old `mood:` or `topic:` key it is emptied and archived. A key typed in the editor (`office-pain`) is never touched.

**The editor:** title, description, type, category, series key, volume, kind, rating, and 3 to 30 stickers in order (drag or arrows, star
for the cover). **Add stickers** searches public stickers of the same kind and rating, best first; "include drafts" adds drafts. "As if
publishing" shows the publish checks. Saving raises the version, so phones fetch the pack again. It asks before you leave with unsaved
changes.

### Upload packs

Finished stickers, published exactly as uploaded: `.wastickers` and `.zip` packs, folders, WebP files, and PNG or JPG pictures, which the
browser converts. At most 1,000 files at a time, 10 MB each; an archive may have 100 MB.

- Each archive or folder becomes a pack. Still and moving stickers are split, and more than 30 become volumes. Hidden details in a file (the
  maker's name, camera data) are removed. What WhatsApp would refuse is listed before sending.
- Per pack: title, General or 18+, category, where the stickers come from (the credit; empty means own work), "Made with AI".
- **Check and publish uploaded packs** (`owner_packs`, off by default) and the number checked per day (default 20). Until a file is checked
  against the content rules it waits in the private bucket. The pack goes public when all are checked and at least 3 passed. With fewer
  there is no pack, and the ones that passed are public on their own.
- Nothing records which admin uploaded a pack.

### Reports

People report a sticker or pack in the app or on the website. How reports hide an item:
[COMMUNITY_MODERATION.md](../docs/COMMUNITY_MODERATION.md).

- **Open** (oldest first), **Taken down** and **Dismissed**, at most 200 reports each. Waiting turns amber after 6 hours and red after 24.
  Reports about a child or sexual content are marked urgent. The menu shows the number of open reports.
- **Take down** is one click, because Indian IT Rules expect fast action. For a sticker it records the fingerprints of the sticker and its
  source, so it can't be collected again. A pack is only marked; its stickers stay.
- **Restore** (hidden items) publishes it again and dismisses its reports. **Dismiss** is for the other items. **Already down · close**
  closes reports on something that is already gone.

### Grade

One public sticker at a time: would you send it to a friend? **Good**, **Bad** or **Skip**, by button, by key (G or →, B or ←, S; U or
Backspace takes the last one back) or by swiping on a phone (right is good). 20 of each are needed. They teach the sticker judge and change
nothing that is live.

### Collect

A card refuses a number outside its limits, and won't save over a change made elsewhere.

- **Harvest** (`harvest`), the factory's own search on Imgflip, Openverse and Wikimedia Commons: 0 to 200 pictures a day, 1 to 30 per run,
  which sites, and your own searches, tried first.
- **HandNavigate plan** (`collect`): 0 to 500 pictures a day, 1 to 100 per job, 1 to 10 topics per job, up to 8 sites, and your own topics.
  These orders wait in the database and nothing fetches them yet; the collector runs two fixed jobs a day
  ([LIVE_DATA.md](../docs/LIVE_DATA.md)).
- A search or topic has at least 3 characters; a list holds at most 40.
- **Yield per source**, over the newest 1,000 pictures, by site and by topic: yield = made / (made + dropped).

### Trends

The topics of a day (Indian time), each with a switch. Add your own for today with keywords, category, a score (0 to 1000, higher is picked
sooner) and notes for the sticker maker.

### Settings

A card shows when it was last saved, or "Default values". A change counts from the next automatic run, the Reports number from the next
report. No switch here can weaken the fixed content rules. But a name you remove from Protected people is no longer protected; removing asks you to confirm.

| Card | Row | What it sets |
| --- | --- | --- |
| Publishing | `publish_policy` | 18+ on or off; swear words in our own 18+ captions (masked, short forms, none); celebrities and politics: Publish or Never |
| Reports | `moderation` | How many different people hide an item: default 3, up to 1000, 0 turns it off |
| Packs | `packs` | Public at (default 12), most stickers (15), weekly release (off) and its smallest pack (6) |
| Quality score | `quality_gate` | Check (off), low score line (60), vision judge (off; it uses the daily Groq budget for reading pictures) and how near the line it looks (20; 0 means the judge never runs) |
| Collection filters | `screening` | Which pictures are dropped before the AI reads them: copies, too small or blank, clips that don't move |
| What makes a good sticker | `sticker_fit` | Lowest score (5; 8 for stock photos), most words (12), smallest letters (5) |
| Films, songs and famous lines | `film` | Keep the details, check titles on Wikidata, packs of one film, how sure the reader must be (80 %) |
| Drawn stickers | `art` | Redraw pictures, draw trends (both off), pictures a day (10), Cloudflare neurons a day (5,000 of 10,000 free ones) |
| Daily budgets | `budgets` | Pictures read, texts written and new stickers per day |
| Categories | `categories` | What may be made. At least one stays on; animals are off by default |
| Focused sticker creation | `create_focus` | Make only one topic or format for a while, or fill gaps in the themed packs first |
| Sticker recipes | `recipes` | Video stickers (on), effects on still pictures (off), cut-outs with a white outline (off) |
| Themed packs | `pack_themes` | Title, category and chosen stickers, or a list of reactions to fill. Still and moving become separate packs |
| Protected people | table `protected_people` | People with an Indian court order. Stickers that show or name them can't be published |

The cards with a list or many fields (What makes a good sticker, Films, Drawn stickers, Focused creation, Recipes, Themed packs) refuse to
save over a change made elsewhere. The others overwrite their row. Stored fields a card does not show are kept.

### Start fresh

Below the sticker list. It deletes the whole sticker catalogue, and only when the owner presses it.

- It counts what is there (up to 20,000 per run) and asks you to type `delete <N> stickers`. Two boxes keep the rejected and taken-down
  ones, the record of what was refused and reported. Keeping them is recommended. Pause collecting first.
- It deletes one sticker first, then 100 at a time, with a Stop button. Files go too, and packs without stickers. Fingerprints of takedowns,
  collected pictures, reports and settings stay. The result says what is left.
- **It can't finish today.** The database lets an admin delete only unused files in `reviewed-clip/` (migration `20261202000001`). So it
  deletes one sticker, sees that its file stays, stops and names the file.

## What the panel refuses

- **Publishing a sticker** when its source is sexually explicit, when it shows a child and is 18+, when it shows or names a protected
  person, when it has no emoji, more than 3 or the same one twice, when it is over WhatsApp's limit (still 100 KB, moving 500 KB; KB = 1024
  bytes), and when it was taken down. It only warns about a child in a general sticker, a real person in an 18+ one, and a suggestive source
  rated general.
- **A new rating** while the sticker is in a pack of the other rating.
- **Saving a pack** with more than 30 stickers, with still and moving or 18+ and general mixed, with the same sticker twice, with a rejected
  or taken-down sticker, or with a title that is empty or over 128 characters.
- **Publishing a pack,** or saving a public one, also with fewer than 3 stickers or with a draft, held or blocked one.

## Where the code is

```
src/api/          one file per kind of data: an interface, supabaseX(sb) for the live data, demoX(db) for made-up data
  compose.ts      puts them together; index.ts picks one of the two at the start
  demo/           the made-up data, loaded only in that mode
src/lib/          rules without a screen, with their tests beside them
src/components/   parts used by several pages
src/pages/        one file per page
```

- `src/lib/media.ts` uses `backend/supabase/functions/intake/lib.ts`, so an upload here and one through `intake` are checked by the same
  code.
- **The rules for a phone on its side stay last in `src/styles.css`.** They change rules that stand above them.
- **A field's title must not wrap a group of buttons:** a click on the title would press the first one. `Field` in `src/components/ui.tsx`
  takes care of the inputs listed in `MANY_BUTTONS`; add a new one there.
- The reasons in `review_note` and `last_error` are put into plain words by `src/lib/reasons.ts`. An unknown one is shown as it is.

## What the database does by itself

- It counts a pack's stickers and raises its version when a sticker is added, removed or changes status, and when the pack's title,
  description, cover, kind, rating or status changes. A save in the pack editor raises the version itself, and the database then adds
  nothing.
- Edits to a caption, tags or emojis are the exception: `stickers.update` touches the packs that hold the sticker, so phones fetch them
  again.
- It sets `published_at` when something is published for the first time.
