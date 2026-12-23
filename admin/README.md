# StickerDock admin

Web panel for the StickerDock v2 backend (Supabase): browse every collected picture and every sticker the worker made,
edit and take down stickers, build packs, act on reports, steer collection and trends, and tune the worker. Vite +
React 19 + TypeScript + React Router 8 + `@supabase/supabase-js`, plain CSS. It is a static SPA: no server of its own,
every permission is enforced by Postgres RLS (`public.is_admin()` / `public.admins`) and storage policies.

There are no review rounds (owner decision, 9 Dec 2026). The worker publishes every sticker that passes its fixed
content rules. A published sticker or pack is hidden automatically once 3 different people (the default) have reported
it; an admin then restores it or takes it down.

## Quick start (demo mode, no backend)

```bash
cd admin
npm install
npm run dev          # http://localhost:5173
```

Without `VITE_SUPABASE_URL` / `VITE_SUPABASE_ANON_KEY` (or with a placeholder value containing `<`, `your-` or `your_`)
the panel runs on generated in-memory fixtures under a lime **Demo data** banner: Hinglish stickers, sources, packs,
reports, trends, AI usage, worker runs and protected people, with every setting at its default. Some older draft and
held stickers are included; three of the held ones are drawn blurry, tiny or with an unreadable caption to match their
reasons. The packs include a series pack still filling up, drafts of other types, and an archived, a taken-down and a
hidden pack. Edits work but reset on reload. On a first visit the demo is signed in as `owner@stickerdock.demo`, an admin;
any other address shows the "Not authorised" screen. `VITE_DEMO=true` forces demo mode even when the env is set.

| script | does |
| --- | --- |
| `npm run dev` | dev server (demo mode unless `.env.local` is filled in) |
| `npm run build` | `tsc -b` type-check, then the production bundle in `dist/` |
| `npm run typecheck` | `tsc -b` only |
| `npm test` | vitest, no network: the demo API layer; request shapes through the real supabase-js client with an in-memory `fetch` (source actions, take-downs, pack status, restoring hidden items, Start fresh deletes, publishing older held stickers and private clips); the helpers in `src/lib` (sticker, pack, settings and collect rules, quality and block reason labels, pack tabs and building labels, bulk selection, publishing and take downs, Start fresh, yield, emoji limit, SHA-256, intake function helpers) |
| `npm run test:watch` | vitest in watch mode |
| `npm run lint` | oxlint; any warning fails |
| `npm run preview` | serve `dist/` locally |

## Connect to Supabase

1. Copy `.env.example` to `.env.local` (git-ignored) and set
   - `VITE_SUPABASE_URL=https://<project-ref>.supabase.co`
   - `VITE_SUPABASE_ANON_KEY=<anon key, or the newer sb_publishable_… key>`

   Both are public by design. **Never** put the service-role/secret key in any `VITE_*` variable: Vite ships those
   to the browser.
2. Apply `backend/supabase/migrations` to the project (schema, RLS, buckets `sources` (private) and `stickers` (public)).
   The panel selects the quality gate columns, so `20261105000003_quality_gate.sql` must be applied before this
   version is deployed; without it every sticker query fails. **Restore** calls `restore_hidden()` from
   `20261204000001_community_moderation.sql`. Publishing an older private clip uploads a copy to
   `stickers/reviewed-clip/`, which `20261202000001_clip_review.sql` allows.
3. Authentication → URL configuration: set **Site URL** to the deployed admin URL and add redirect URLs for
   `http://localhost:5173/**` and `https://<admin-domain>/**`. The magic link returns to the page origin plus the
   base path (`VITE_BASE`, default `/`).
4. Authentication → Email templates → Magic link: optionally add `{{ .Token }}` so the email also carries a
   6-digit code. The sign-in screen accepts it, which helps when the link is opened on another device.
5. Supabase's built-in mailer is rate-limited and only delivers to members of your Supabase organisation. That
   is enough for the owner; configure custom SMTP before adding anyone else.

### Sign-in and the first admin

Sign-in is a one-time email link (`signInWithOtp`, implicit flow so the link also works when opened in a
different browser) or the 6-digit code. The session is stored in `localStorage` and refreshed automatically, so
each device signs in once; "Sign out" ends only that device's session.

Admin = a Supabase Auth user listed in `public.admins`. The panel can't grant that itself (by design):

1. Open the panel and sign in once with the owner's email. This creates the `auth.users` row; you will see
   **Not authorised**, with your user id and a ready-made SQL statement.
2. In the Supabase dashboard → SQL editor run:
   ```sql
   insert into public.admins (user_id, email)
   select id, email from auth.users where email = 'owner@example.com';
   ```
3. Click **Check again**.
4. Optional hardening: Authentication → Sign In / Providers → turn off "Allow new users to sign up" once the
   admins exist. Strangers then can't create auth users at all (they could never read anything anyway).

## Deploy (static SPA; owner approval needed)

`npm run build` outputs `dist/`. Any static host works if unknown paths fall back to `index.html`.

- **Vercel**: import the repo, Root Directory `admin`, framework preset Vite (build `npm run build`, output
  `dist`), set the two `VITE_*` variables. `vercel.json` adds the SPA rewrite and security headers. Keep
  "Include files outside the root directory in the Build Step" on (the default): the build imports
  `backend/supabase/functions/intake/lib.ts`.
- **Cloudflare Pages**: root directory `admin`, build `npm run build`, output `dist`, env vars plus
  `NODE_VERSION=24`. Pages serves `index.html` for unknown paths because there is no `404.html`;
  `public/_headers` sets the security headers.
- **GitHub Pages**: `.github/workflows/pages.yml` builds the panel with `VITE_BASE=/stickerlyv2/admin/` and publishes
  it at `/stickerlyv2/admin/`, next to the storefront at the site root. The site's `404.html` sends a deep admin link
  back to the admin home.

`VITE_BASE` sets the base path at build time (default `/`); the router and the sign-in redirect follow it. Afterwards
add the deployed URL to Supabase's redirect URLs (step 3 above). The headers in `vercel.json` and `public/_headers`
include `X-Frame-Options: DENY` (one-click takedowns must not be clickjackable) and `X-Robots-Tag: noindex, nofollow`.
`pages.yml` sets no headers.

**Open admin (closed 9 Dec 2026).** The no-sign-in demo admin is gone: `backend/supabase/demo/close_admin.sql` was
applied to live and the panel no longer reads `VITE_OPEN_ADMIN`, so every build (Pages and Vercel) needs a signed-in
account listed in `public.admins`. `backend/supabase/demo/open_admin.sql` stays only as a record of what was undone.

## Pages

| page | what it does |
| --- | --- |
| Overview | counts for today (IST day): new and analyzed sources, stickers made and published, packs published (and how many are live); the number of open reports; each count links to its list. AI calls today against `settings.budgets`, the source pipeline by status, the last 12 `worker_runs` |
| Sources | every collected picture, 48 per page, with signed-URL thumbnails. Filters (status, site, kind, collector), sort (newest, sticker score, recently analyzed), search over `search_text`. A rejected source shows its reason in plain words. Drawer: the original (explicit images stay blurred until clicked), provenance, ranking signals, AI fields, raw `analysis`/`prescreen` JSON, the stickers made from it, file details. The one action is **Analyze again** (status back to `screened`, attempts reset), for one source or a selection; taken-down sources and sources under a live worker lease are skipped. Upload by button or by dropping files on the page: PNG, JPEG, WebP, GIF, MP4 or WebM up to 10 MB, SHA-256 in the browser, magic-byte check, takedown and duplicate checks before upload, row with `site=upload`, `collector=admin`, status `new` |
| Stickers | every sticker the worker made, with filters, bulk actions and an editor (see *Stickers* below) |
| Packs | **Active packs**, **Building packs**, **Archived and down** and the pack editor (see *Packs* below) |
| Collect | the harvest and HandNavigate settings and the yield per source (see *Collect* below) |
| Reports | reports grouped per item, with take down, restore and dismiss (see *Reports and auto-hide* below) |
| Trends | topics per IST day, active ones first, each with an on/off switch; add an owner topic for today (`source = 'owner'`) with keywords, category, score (0 to 1000, higher is picked sooner) and notes for the worker |
| Settings | the settings rows the worker and the database read, and the protected people list (see *Settings* below) |

The Reports entry in the menu shows the number of open reports.

### No review rounds

Since 9 Dec 2026 nothing waits for a person. The worker publishes each sticker that passes its fixed content rules
(the worker's `policy.py`). A sticker those rules block stays `rejected`, and the panel shows the reason in plain words.
The quality score is still recorded and shown, and it never holds a sticker back.

Rows from before that decision can still be `draft` or `held`. Stickers lists them as **Draft (old)** and
**Held (old)**.

- **Publish** in the drawer, or **Publish N** for a selection, makes them public under the publish rules below. Rows
  that break a rule are skipped and listed under "Not published". Publishing more than 25 at once asks to confirm.
- Held rows change only while they are still `held` (50 ids per request), so a sticker changed elsewhere is reported
  and left as it is.
- Rows stamped `review_note = 'bulk-archived-2026-12-03'` (also as one token of a comma-joined note) are never
  bulk-published.
- An older private clip (a `draft` whose file is in `sources/clip-review/`) is published on its own from the drawer,
  once its animation has loaded and any edits are saved. The panel checks the private bytes against the sticker's
  SHA-256, copies them to `stickers/reviewed-clip/<uuid>.webp` and publishes the row only if it has not changed in the
  meantime. Bulk publishing skips private clips.

### Stickers

Every sticker the worker made, 60 per page. Filters: status (Published, Hidden by reports, Rejected, Taken down,
Draft (old), Held (old)), rating, kind, recipe and category; search over captions, tags and emojis. Sort: newest,
recently published, quality, lowest score first, file size. Tiles show status, caption, recipe, date, rating and kind,
and the block reason of a rejected sticker. **Start fresh…** sits above the list (see below).

Select with the tick on a tile (shift-click for a range) or **Select page**. With the whole page selected,
**Select all N matching** takes every sticker the filters match, up to 2,000. The selection bar offers:

- **Publish N** for older draft and held rows (see *No review rounds*).
- **Restore N** for stickers hidden by reports, through `restore_hidden()`, which also dismisses their open reports.
- **Take down N** once a reason is picked (copyright, person, hate, sexual, minor, other). Each sticker goes through
  the `take_down` RPC with `admin:<reason>`, which records its fingerprints. Stickers already taken down are skipped
  and counted (a second call would record their fingerprints again and overwrite the note), so N counts only the ones
  that will be sent. More than 25 at once asks to confirm. Failed ones are listed, and only they stay selected (on any
  page, with the reason), so a retry sends nothing else.

The drawer shows the sticker with its status, rating, WhatsApp size badge, AI label, recipe, quality out of 10 and
quality score, its size and dates, and the packs that hold it. It edits the caption (up to 140 characters), 1 to 3
emojis, tags, category, rating, the AI-generated label (IT Rules) and the note. Published and older rows list the
publish checks. **Quality score** shows the score with its reasons in plain words, the vision judge's verdict, a link
to the sticker a near-duplicate repeats and the raw `quality_signals` (collapsed). **Credit** shows site, link, author
and license, and links to the source picture. **Take down** records a chosen reason (`admin:<reason>`). **File** shows
the path, SHA-256 and render pHash. A hidden sticker gets **Restore**; a taken-down one can't be edited.

### Packs

Three tabs, 50 packs per page, each with a title search and a type filter (daily, series, situation, trend, manual):

- **Active packs**: published packs, with their number of published stickers.
- **Building packs**: drafts. A `series` draft is marked Building and shows its progress against
  `settings.packs.publish_at`, for example "9 of 12". A draft of any other type is marked Draft, shows its sticker
  count and reads "Publish it yourself: the worker only publishes series packs".
- **Archived and down**: packs that are `archived`, `taken_down` or `hidden`, each marked with its status. Open an
  archived pack to restore it to draft. A hidden pack reads "Hidden by reports: restore it from Reports". A taken-down
  pack is read-only.

There are no bulk actions on packs.

The worker sorts published stickers into building packs. Only a building pack of type `series` goes public by itself:
once `publish_at` of its stickers are published. It takes stickers up to `max_size`. With **Weekly release** on, the
first compose run of each IST week also publishes every such pack that has at least `weekly_min` stickers. A `series`
draft that never went public follows the worker's themes: under one of today's themes it loses the stickers whose
theme is different, and under a series the worker used before 9 Dec (a `mood:` or `topic:` key) it is emptied and
archived. Those packs are on **Archived and down**; one restored to draft is archived again on the next compose run
unless its series key is changed. A series key typed in the editor (for example `office-pain`) is never touched. See
`backend/worker/stickerworker/pipeline/packs.py`.

**Create pack** opens a blank `manual` pack. The editor:

- edits title, description, type, category, series key, volume, kind and rating;
- holds an ordered list of 3 to 30 stickers (drag, ↑/↓, ★ cover, remove). **Add stickers** searches published
  stickers of the pack's kind and rating, best quality first; "include drafts" adds draft stickers, never private clips;
- runs the pack checks while editing, and "as if publishing" shows the publish checks;
- offers "Publish N of M draft stickers" for drafts in the pack that pass the publish rules;
- saves with a version bump. **Publish**, **Unpublish**, **Archive** and **Restore to draft** appear by status; the
  last three are disabled while there are unsaved changes;
- asks before leaving with unsaved changes. A taken-down pack is read-only.

### Upload packs

Finished stickers, published exactly as uploaded: `.wastickers` and `.zip` packs, folders, WebP files, and PNG or JPG
pictures (converted in the browser). Each archive or folder becomes a pack; still and moving stickers are split, and more
than 30 become volumes. Everything about a file that WhatsApp would refuse is listed before sending. The files wait in the
private `sources` bucket until the worker (`owner-intake`) has read them against the content rules. Needs migration
`20261224000004` and `settings.owner_packs.enabled` (off by default). Nothing records which admin uploaded a pack.

### Collect

Two settings cards and a yield table. A card refuses values outside the worker's ranges and won't save over a change
made elsewhere since the page loaded.

- **Harvest** (`settings.harvest`): the worker's own collector (Imgflip templates, Openverse, Wikimedia Commons). On
  or off, images per day (0 to 200, per IST day), images per run (1 to 30), providers, and your searches, tried before
  the built-in themes.
- **HandNavigate plan** (`settings.collect`): queues daily collection jobs for HandNavigate on the owner's PC. On or
  off, images per day (0 to 500), images per job (1 to 100), topics per job (1 to 10), up to 8 sites by short name,
  and your topics, queued before the generated ones.
- Searches and topics are trimmed and de-duplicated on save: at least 3 characters each, at most 40 of them.
- **Yield per source** covers the newest 1,000 sources, by site and collector and by search topic (top 12):
  collected, waiting, made, dropped, and yield = made / (made + dropped).

**Harvested sources** and **HandNavigate sources** open Sources filtered by collector.

### Reports and auto-hide

People report a sticker or pack in the app. The `reports_auto_hide` trigger hides a published sticker or pack once
enough different people have open reports on it. The number comes from `public.moderation_threshold()`, which reads
`settings.moderation.auto_hide_reports`: default 3 (`20261209000001_three_reports_hide.sql`), clamped to 0 to 1000,
and 0 turns hiding off. Each report without a reporter identity counts on its own. Hiding unpublishes the item;
nothing is deleted.

The Reports page groups reports per item, in three views: **Open** (oldest first), **Taken down** and **Dismissed**
(newest first), at most 200 reports per view. Each item shows a preview, its status, and every report's reason and
details. On Open, the waiting time turns to a warning at 6 hours and to danger at 24, and reports about a child or
sexual content are marked urgent. An item the reports hid carries an "auto-hidden" pill with its number of reporters.
Actions on open reports:

- **Take down**: the `take_down` RPC with `report:<reason>` and the first report's details, then every open report on
  the item is closed as taken down. For a sticker this records the fingerprints of the sticker and its source, so it
  can't be collected again; for a pack it only marks the pack taken down, and the pack's stickers stay as they are.
  The page's intro and its message after a take down say which ("Taken down · fingerprint recorded" for a sticker,
  "Pack taken down · its stickers stay as they are" for a pack).
- **Already down · close**: closes the reports when the item is already taken down.
- **Restore** (auto-hidden items): `restore_hidden()` publishes the item again and dismisses its open reports.
- **Dismiss** (other items).

Stickers lists hidden stickers under **Hidden by reports**, where they can be restored or taken down as well.

### Settings

Each card loads its `settings` row merged over `DEFAULT_SETTINGS` (`src/api/types.ts`), shows when it was last saved
(or "Default values"), and has **Save** and **Undo changes**. Stored fields the panel does not edit are saved back
unchanged. **Animated recipes** and **Themed packs** refuse to save over a change made elsewhere; the other cards
overwrite their row. The worker picks up a change on its next run; the Reports number counts from the next report.

- **Publishing** (`publish_policy`): the 18+ lane on or off (adult humour, clothed art, age-gated in the app), and
  **Publish** or **Never** for celebrities who are not on the protected list and for politics. A stored "review"
  reads as Publish.
- **Reports** (`moderation`): hide after N reports from different people; 0 to 1000, default 3, 0 turns hiding off.
- **Packs** (`packs`): the size that makes a pack public (3 to 30, default 12), the most stickers in a pack (3 to 30,
  default 15, not below the first), **Weekly release** (off by default) and the smallest weekly pack (default 6, from
  3 up to the public size).
- **Quality score** (`quality_gate`): the quality check switch (when off, scores are still recorded and the vision
  judge never runs), the low score line (0 to 100, default 60), the vision judge for borderline stickers (it spends
  the daily Groq vision budget) and the judge band (0 to 100, default 20; 0 means the judge never runs). The card
  shows the score range the band covers.
- **Daily budgets** (`budgets`): vision calls, text calls and new
  stickers per day, whole numbers from 0. They reset at midnight IST, and Overview compares today's use against them.
- **Films, songs and famous lines** (`film`, needs migration `20261224000005`): keep the details, check titles on Wikidata,
  make packs of one film, and how sure the reader must be.
- **Drawn stickers** (`art`): redraw collected pictures, draw trends, and the two daily limits. Both kinds are off by default.
- **Categories** (`categories` = `{"enabled": [...]}`): a checklist of trending, reactions, funny, hinglish, movies,
  old_movies, songs, memes, dark, relationship, office, festivals, baby, adult, animals, plus custom ones. Saving
  writes the checked ones in catalog order, custom ones last. At least one must stay checked. With animals off, plain
  animal pictures are rejected at creation; `DEFAULT_SETTINGS` has animals off.
- **Animated recipes** (`recipes`): video stickers from GIF, MP4 and WebM sources (`clip`, on by default) and
  still-image effects, pop, shake and zoom (`motion`, off by default). Other stored keys, such as the retired
  `clip_review`, are kept as stored.
- **Themed packs** (`pack_themes`): a theme has a title, a description, a category (any enabled one except adult) and
  an ordered choice of published general stickers of that category (not the `motion` recipe), static or animated
  clips. The worker builds at most one static and one animated pack per theme from them, in the order shown, capped
  at `max_size`.
- **Protected people** (`protected_people` table): people with Indian court orders against unauthorised use of their
  persona. Add a name with a note; removing one asks to confirm. Stickers that depict or name them can't be published
  from the panel, and the worker skips them.

Neither Categories nor Animated recipes can weaken the content-safety hard rules, which live in the worker's
`policy.py`. The card helpers are in `src/lib/generationScope.ts`, `src/lib/settingsRules.ts` and `src/lib/quality.ts`.

### Start fresh (wipe the catalogue)

**Stickers → Start fresh…** deletes the sticker catalogue on purpose, once. It is a control for the owner, who presses it;
nothing runs on its own. The logic is in `src/lib/startFresh.ts` (tested); the panel is `src/components/StartFresh.tsx`.

- **Counts first, read live.** It reads every sticker (up to 20,000 per run) and shows the exact number by status: published,
  draft, held, hidden by reports, archived (a draft or held row stamped `review_note = 'bulk-archived-2026-12-03'`), rejected,
  taken down. If the list changes while it is being read it says so and asks for a recount. It asks to pause collecting first:
  stickers made during the run are not in the count.
- **Said plainly:** "This permanently deletes the stickers and their image files. It cannot be undone."
- **One typed confirmation**, tied to the number on screen: `delete <N> stickers` (for example `delete 10 stickers`; case and spacing
  are forgiving). The button stays disabled until it matches. One confirmation covers the whole run, not one per row.
- **Scope.** Default: everything. Two checkboxes keep **rejected** and **taken-down** stickers (the record of what was refused and
  what was reported; deleting them loses that audit trail, and a rejected sticker can be collected again). Keeping them is
  recommended. The statuses to delete are sent with every delete (`stickers.purge(ids, statuses)`), so a row that changed to a kept
  status in the meantime is skipped.
- **Files go too.** After each batch of rows the stored files are removed (`stickers` bucket; private `clip-review/` clips live in
  `sources`). The first batch is a single sticker. If a batch's files cannot be removed at all the run stops there instead of leaving
  hundreds of orphans, and the paths left behind are listed.
- **Packs.** Packs left with no stickers are deleted; a published pack that holds only non-live stickers goes back to draft; taken-down
  packs are kept as a record.
- **Never deleted:** the `takedowns` fingerprint table (nothing in the flow touches it), `source_images`, reports, settings.
- **Honest report.** Batches of 100 with progress and a Stop button. The result says deleted X of Y, files removed X of Y, packs
  removed, stickers left in the library, and on a failed batch which one and what state it left; it is never "done" unless
  every planned row, file and empty pack is handled.

> **Storage permission.** Migration `20261202000001_clip_review.sql` lets an admin delete only unreferenced `reviewed-clip/` objects.
> Deleting the other sticker files (`stickers` bucket) and private clips (`sources/clip-review/`) from the admin needs delete
> policies on `storage.objects` (plus a matching select policy, as the existing clip policies do). Until they exist, Start fresh
> deletes the first sticker, finds its file cannot be removed, stops, and lists the file. Nothing else is touched.

### Rules the panel enforces

- **Publishing a sticker** (older rows from the drawer or in bulk, and draft stickers from the pack editor) is blocked
  when the source is flagged sexually explicit, when a sticker showing a child is rated 18+, when it depicts or names
  someone on `protected_people`, when its emojis are missing, more than 3, repeated or not single emojis, when it is
  over WhatsApp's size limit (static 100 KB, animated 500 KB; KB = 1024 bytes), when it is a private clip (published
  from its own drawer), or when it was taken down. Children in general stickers, real people in 18+ stickers and
  suggestive sources rated general raise warnings. The drawer of a published sticker shows the same checks.
- **Rating**: a new rating can't be saved while the sticker is in a pack of the other rating.
- **Packs** hold 3 to 30 stickers: more than 30 always blocks saving, fewer than 3 blocks publishing (and saving a
  published pack). Packs never mix static with animated (a WhatsApp rule) nor 18+ with general, every sticker matches
  the pack's kind and rating, no sticker appears twice, and the title has 1 to 128 characters. Saving is blocked while
  any of these errors exists, and saving a published pack applies the publish checks. Publishing is also blocked by
  draft stickers and by stickers that break a publish rule (the editor offers to publish its draft stickers). A held
  sticker in a pack warns on save and blocks publishing until it is published from Stickers or removed. Rejected and
  taken-down stickers always block.

## Code layout

```
src/api/            one module per table, each exporting an interface plus supabaseX(sb) and demoX(db)
  sources, stickers, packs (+pack_items), reports, takedowns (RPC take_down), trends, settings,
  protectedPeople, aiCalls, workerRuns, auth
  compose.ts        builds the Api from either implementation;  index.ts  picks one at start-up
  demo/             in-memory tables, fixtures and generated SVG art (loaded only in demo mode)
src/lib/            rules and helpers (sticker, pack, settings and collect rules, quality and block reason labels,
                    pack tabs, bulk selection, publishing of older rows and take downs, Start fresh, yield, emoji,
                    sha256, media, formatting)
src/pages/, src/components/
```

`src/lib/media.ts` re-exports `backend/supabase/functions/intake/lib.ts`, so browser uploads and the intake
Edge Function share one implementation of magic-byte sniffing, dimension probing and the
`<yyyy>/<mm>/<sha256>.<ext>` storage path (`storage_path` is the path inside the `sources` bucket).

## Schema notes (for the backend owner)

- Counts and versions are kept by the schema: `pack_items_changed()` recounts on item changes, migration 000002's
  `stickers_status_recount` recounts and bumps every pack holding a sticker whose status changes, `take_down()`
  bumps the packs itself, and `packs_meta_version` bumps on title/description/cover/kind/rating/status edits. So
  status changes, take-downs and pack publish/unpublish write nothing extra (an extra `pack_items` re-touch only
  added a second or third version bump). The one re-touch left is `stickers.update`: caption/tag/emoji edits
  change what phones show but no trigger covers them.
- Pack metadata saves set `packs.version + 1` themselves (the trigger then skips its own bump).
- Publishing an older held sticker (`stickers.reviewHeld`) does not re-touch `pack_items`: migration 000002's
  `stickers_status_recount` trigger recounts any pack that holds one. `published_at` is set by the `stickers_search`
  trigger on first publish, as for drafts.
- Quality reason labels follow `backend/worker/README.md` (stage 3) and the worker's `imaging/quality.py`. An unknown
  reason code still shows, humanized. Block reasons (`stickers.review_note`, `source_images.last_error`) are put in
  plain words by `src/lib/reasons.ts`; unknown text shows as it is.
