# Status — what is verified (newest first)

Only claims backed by a test run, build or device check appear here.

## 2026-12-25 (morning): the factory holds back less (code tested, a day of live runs still to come)

- **Tested:** whole worker suite on this PC after each change, and again in the factory repository for the changed files. A picture that is
  read again keeps its metadata and its stricter safety answers; one Groq model's limit does not stop another; requests wait past the reset.
- **Read from the live project, nothing changed:** the caption check was skipped in 5 of 11 runs on 24 Dec although Groq refused none
  of its calls; 1,471 of HandNavigate's pictures have the same size and checksum in both buckets (322 MB twice, 1.07 GB of files in all).
- **`theme-gaps` on the live catalogue with the Playful Reactions pilot:** 3 of 24 slots covered (still: Laugh, Confused; moving: Laugh), and
  nothing already analysed could fill another. The pilot pack cannot be made yet.
- **Unproven:** more pictures a day from the new waiting time; the iPhone build with the second Java source, until a Mac is free.

## 2026-12-24 (20:00): services tested against contracts, and each in a repository of its own (nothing live)

- **Each service was copied into a repository of its own with `tools/split/split.py` and tested there, on this PC:** platform 99 of 99
  database tests and 3 of 3 for `migrate.py`, factory 1,406 passed and 6 skipped, admin 325 of 325 with lint and types, website
  `smoke.py` in Edge without errors. **The app's build and tests in its own repository were not finished.** `ContractTest` passed here.
- **Not live:** migration `20261225000002_catalogue_only.sql`. Until it is applied, the public key can still read the tables behind
  published stickers. No GitHub repository was made for any service.
- Search over 2,100 stickers with the migration: 66 ms on the test database.

## 2026-12-24 (15:30): every screen size, and what each phone is asked and told (no phone)

- **Admin:** 13 pages opened at 13 sizes (320x568 to 1440x900, upright and sideways) in demo mode: nothing runs off the side or
  collapses. Also looked at: menu, details panel, picking many, pack editor, sign-in. 322 tests, type check, lint and build pass.
- **Website:** `site/smoke.py` passes in Edge, now also at five sizes and as an iPhone. New finds:
  "Get the app" in a pack was cream on cream, and the header was 3 px too wide at 320. Both fixed.
- **App:** `CreatorScreensTest` opens the sticker maker at six sizes and `everyTabFitsPhonesAndTablets` the tabs and Settings at
  four; the pictures were looked at. Shared suite 409 run, 0 failed; Android 57, 0 failed; the iPhone code compiles.
- **Unproven:** all of it on a real phone or tablet; Android's own create screens sideways (they share the tested layout, but were only
  compiled); saving to the gallery on Android 9; the iPhone notch and home bar. Nothing is live until it is pushed.

## 2026-12-24 (14:30): the iPhone sticker maker does not freeze (no phone)

- **The "possible creator-screen freeze" of 23 Dec was the test, not the app.** The test stops the clock and then used
  `performScrollTo`, which waits for a scroll that needs that clock, for ever. It scrolls by itself now and is switched on.
- `CreatorScreensTest`, 5 of 5: cut out a photo, touch it up, undo, caption and save; a text sticker; trim, preview and save a
  clip; the messages for a missing encoder and an unreadable clip. The saved files pass WhatsApp's limits. Whole shared suite: 407 run, 0 failed,
  none skipped (5 were before). Only this test changed, so the Android tests and the iPhone compile were not repeated.
- These run the shared screens on the PC with the PC's cut-out stand-in. **Unproven:** Apple's cut-out, and an iPhone.
- **GitHub on eaee2df:** Android passed. Both iPhone jobs (`ios.yml` and the release) never started: no free Mac runner in 15
  minutes. So the iPhone submit screen and `CreatorMemoryTest` have not run there yet.

## 2026-12-24 (13:15): "Submit a sticker" on iPhone too (no phone)

- One dialog for both phones now. `CreatorPanelTest` goes through it against a stand-in server: new anonymous creator, a wrong
  file, a right one, sending in, and the same creator after a restart. All tests: shared 407 (5 skipped), Android 57,
  0 failed.
- The iPhone parts (file picker, remembering the creator) compile. **Unproven:** the picker on an iPhone, and a real submission
  from one. The Android picker and storage are the same code as before, moved; not tried again on a phone.

## 2026-12-24 (12:30): review fixes, and the newest import and Discover work on iPhone (no phone)

- **App tests:** `:shared:jvmTest` 406 (5 skipped, 0 failed); Android unit tests 57, 0 failed. Fewer than before (64): the archive tests moved to shared.
  In the run before, with the iPhone and Android builds beside it, `DiscoverFlowTest.aRelatedPackOpens…` ran into its 60 s
  limit; it then passed three times without them. Alone it needs 30 to 39 s, so a slow machine can fail it.
- **iPhone:** `ios.yml` run 51533732577 passed on commit 39e8e6e: the Swift app builds and the simulator tests pass. **Unproven:**
  everything on a real iPhone.
- **Moving stickers on iPhone:** the player and the `.tgs` / `.was` drawing run in `MovingPictureTest` with the PC's Skia.
- **Worker:** the whole suite passed on GitHub (run 51533732443, commit 39e8e6e). Here it had run with stand-ins only.

## 2026-12-24 (03:17): the owner's uploads go public by themselves

- The scheduled worker read the first 8 stickers of "Kitty Love" and published all 8, general lane; 242 of 250 wait (40 a day).

## 2026-12-24 (02:50): the new Home and Discover, on the S24 with the live catalogue (build 20261233)

- **Tests on the merged code:** `:shared:jvmTest` 391 (5 skipped), Android unit tests 64, 0 failed; SQLDelight migrations verified.
- **Discover, seen on the phone:** the wall from edge to edge, "For you" and pack strips between its bands. Two pictures 0.4 s
  apart changed only inside the big tiles: big stickers play, small moving ones stand still and none was blank. A hold opens
  the quick look with Send, Save, Like, More like this and Report; Back closes it. No crash in the log.
- **Home, seen on the phone:** moods with the person's own stickers, "Ready to send", Reply, the grid, packs with Add/Added.
- **Frames while scrolling both:** 880 drawn, 9.6% late, 90th percentile 16 ms, 99th 117 ms.
- **Not checked:** Send from the big row and the quick look (it leaves the app), dark mode and sideways on the phone, iPhone.

## 2026-12-24: Telegram ZIPs in their original format, and see-through videos (checked on the S24)

- **ZIP import:** `.webm` and `.tgs` files now come in beside the pictures, still and moving apart, 30 to a pack. `ArchivePlanTest`
  and `LibraryTest` cover naming, opening the same ZIP again, an import cut short and the pack an older version made.
- **See-through videos:** `WebmVideoTest` covers pairing, limits and damaged files. On a real pack of 99 video stickers all
  99 are read; the transparency of its 20 see-through ones equals ffmpeg's, byte for byte.
- **On the S24 (build 20261232, 24 Dec 02:35):** an original Telegram ZIP of 34 (22 `.webm`, 8 `.tgs`, 4 WebP) came in whole,
  0 lost, about two seconds a sticker, with clean see-through edges. Stopped, then killed half-way: opened again it went on
  by itself and nothing came in twice.
- **Found there and fixed in the next build:** held sideways, the "Add stickers" sheet did not scroll, so its last rows could
  not be reached; a stopped ZIP import showed an older import's result, and its button said Pause though it cannot resume.
- **Unproven:** memory use with a ZIP near the 300 MB limit.

## 2026-12-24: Telegram packs by link, tested against stand-ins only

- **Server:** `telegram-pack.test.mjs` (9 tests) runs the function against a fake Telegram and the hourly limit on PGlite.
- **App:** `TelegramTest.kt` and a flow in `DiscoverFlowTest` cover links, import, splitting at 30, the same link again,
  lost connections and "not switched on". Full `:shared:jvmTest`: 359 tests, 5 skipped, 0 failed. Android unit tests
  pass, the qa APK builds, and the iPhone Kotlin compiles.
- **Unproven:** anything against Telegram itself, the function on Supabase, and the Android converters for `.tgs` and
  WebM, which need a phone. See-through WebM stickers: see above.

## 2026-12-23 (evening) — iPhone parity and new features: built and compiling, NO device check yet

Ten features were written in parallel (owner: "no testing still through just keep update it code wise"). Everything
below is **compiled only**. Nothing has run on a phone, no Swift has been compiled (needs a Mac / the `ios.yml` run),
no migration was applied and nothing was pushed when this was written. (24 Dec: migrations 20261224000001-5 are applied
and the code is on main. The phone check is still open.) Off-by-default switches stay off.

- **Combined build passes.** `:shared:compileKotlinJvm`, `:androidApp:compileDebugKotlin` and
  `:shared:compileKotlinIosArm64` all BUILD SUCCESSFUL on the merged tree (one shared checkout, all ten agents' edits
  in). The iPhone Kotlin host, sticker maker, keyboard and share extension are included.
- **Worker suite still green after the content edits.** The full worker test suite ran **1276 passed, 6 skipped, 0
  failed** after the masked-gaali stripping was added to captions, tags, pack names, film fields and owner intake; ruff
  clean. (The later one-line `is_submitted` fix for owner uploads was checked by parse + ruff only, not a re-run.)
- **iPhone, written + Kotlin-compiles (not device-checked):** make a sticker from a photo (cut-out, brush, outline,
  captions), text, or a ≤3 s video/GIF; JPG/PNG/HEIC/GIF import; send and save; the sticker keyboard; profile photo;
  reply finder; search by words on stickers; vault-aware backup and restore; app icon; sideways layout; Android
  wording removed. **Unproven until a real iPhone:** whether WhatsApp pastes a keyboard sticker as a sticker or a
  photo, moving-sticker paste, Vision cut-out quality, and a possible creator-screen freeze (one JVM screen test was
  `@Ignore`d rather than fixed; on 24 Dec it proved to be the test's own fault, see above).
- **New features, written + compile (not run):** sticker/pack rankings and "Top this week"; on-phone "For you" and
  sticker twins; like sync across phones and Discover like counts; cloud backup (off) and pack history by month; movie
  / song / dialogue details and film packs; AI restyle (off) and trending AI stickers (off); smoother long animated
  stickers (partial-frame WebP, with a one-line switch back to whole frames).
- **Privacy, confirmed by reading the code and SQL:** the private vault is left out of sync, backup, history and
  suggestions; "For you" and twins are computed on the phone (no taste words sent); likes use an anonymous account with
  no name/email; rankings and like tables are readable only through functions that never expose who-liked-what.
- **Phone-database upgrade read, not run:** SQLDelight `6.sqm` (v7) only adds tables (`like_change`, `pack_history`);
  it copies current packs into history and deletes nothing. The migration check (`verifySqlDelightMigration`) has not
  been run on it here.
- **CI risk for a push:** `app.yml` runs `:shared:jvmTest`, which includes two never-run creator tests
  (`StickerMakingTest`, `StickerMathTest`) and one `@Ignore`d screen test; `schema.yml`/`admin.yml`/`worker.yml` run
  the PGlite, admin and worker suites. These have not been run locally since the owner's no-local-test instruction, so
  a push is the first time they run together.

## 2026-12-23 (early morning) — new Home and Discover, better stickers

- **App on the S24** (qa `20261225`, live feed): Home shows the reply button, reactions and nine own stickers on the first
  screen; a reaction filters them; Back in "All packs" stays in Discover; Discover opens on a fresh pack, then a wall of stickers and packs. Both test
  creators' stickers appear in it. `:shared:jvmTest` and `:androidApp:testDebugUnitTest` pass.
- **Creator remembered.** `maker_1428b5707694` was offered again after a force-stop and Continue entered the same creator
  ([test](../app/shared/src/jvmTest/kotlin/app/stickerdock/CreatorClientTest.kt)).
- **Creators see what became of their uploads.** `my_submissions()` is live and, read as each of the five live creators,
  gave the right state (two published, two not accepted, one with none); only the caller's own rows
  ([test](../backend/supabase/test/my-submissions.test.mjs)). The app's list builds and its reader is tested; it
  opened on the S24 for a creator with no uploads ("Nothing submitted yet."), not yet with some.
- **A pack download survives leaving the page.** It used to stop without a word when another page opened, leaving loose
  stickers. Now it runs on, saves nothing until everything has arrived, and says when stickers are missing; those are
  tried again ([test](../app/shared/src/jvmTest/kotlin/app/stickerdock/DiscoverSaverTest.kt)). On the S24 (qa
  `20261227`) "Save only", then Back while it said Saving: the list kept its spinner and ended on Added.
- **Sideways layout.** On a phone held sideways the tabs stand at the left and nothing lies under Android's buttons
  (test `sidewaysTheTabsStandAtTheLeft`, which also checks upright; seen on the S24, qa `20261228`, all four tabs).
- **Unreadable text rule**, tried on 146 published stickers with Windows' text reader standing in for tesseract: it holds
  11 of 51 the GPT review scored 4 or less, and 1 of 41 it scored 7 or more. Those 11 are hidden
  (`not_a_sticker:small_text`) and can be restored. Not yet seen in a live worker run.
- Not checked on the phone: adding a pack from the new screens, the 18+ blur in the wall, offline, TalkBack.

## 2026-12-23 (before dawn) — published stickers rechecked; admin easier to use

- **Recheck of all 403 published stickers with today's rules.** 13 failed "sexualises a real person"; 10 of them were
  judged real breaches by eye and hidden, as were a slur (`429a1486`) and a double-meaning caption on a child
  (`042f9edb`). `8a4bad53` (masked strong gaali) left its general pack and is now 18+. The three left public
  (`6628fee1`, `e6dfa9c8`, `8b05fffa`) are not sexual. Everything hidden can be restored in the admin.
- **The gap is closed.** The metadata stage hides a public sticker when its stricter reading breaks a safety rule
  ([test](../backend/worker/tests/test_metadata.py)). On its first live runs it hid `0ae96d61`, a racial slur in
  Devanagari that the word list missed; the list now has it ([test](../backend/worker/tests/test_policy.py)).
- **Admin.** Overview, Sources, Stickers and the new Grade page: 304 admin tests; looked at in the demo admin at 1280
  and 375 px. Not checked signed in to the live project.

## 2026-12-23 (night) — anonymous creators upload from the phone, live

- **Two users, one phone (S24, qa build `20261223`, live project).** Submit a sticker → Continue made an anonymous
  creator with no email (`maker_97bfa82ac3cb`); New creator made a second (`maker_a6c9ab60b8d5`). Each uploaded one
  512 px test card; both files are in the private `submissions` bucket at their exact sizes.
- **Kept apart.** Read as each user in a read-only transaction: each sees only its own upload and profile, no private
  files, and no rows in sources, settings, grades, admins, proposals or reports; `is_admin()` is false.
- **Intake.** `creator-intake` queued 2 of 2, credited to each creator name, with intake records. Both were then set to
  `rejected` (test cards).
- **All the way to Discover.** Two more anonymous users uploaded real stickers from the S24 ("Chai first, problems
  later", `maker_b50366fd54d7`; "Bas 5 minute aur sone do", `maker_347bfe05fca0`). Both went ahead of 226 waiting
  pictures, scored 9 and were published with the bytes the intake stored, the right creator credit and the AI mark.
  The public search returns each one. The stages were run by hand from the PC, not by the schedule; not looked at in
  the app's own Discover screen.
- [Client tests](../app/shared/src/jvmTest/kotlin/app/stickerdock/CreatorClientTest.kt) cover sign-up, setting off, and
  throttling. Email sign-in codes now go out
  through the owner's Gmail script ([GMAIL_SENDER.md](GMAIL_SENDER.md)): Supabase accepted the request and the script
  answered `{"ok":true}` for each live send. Not checked: reading the email and signing in with its code.
- **Scheduled:** `worker.yml` runs `creator-intake --limit 10` before the stages of every full run.

## 2026-12-23 (later) — sticker grades, cut-out switch, Sent tile, new build on the phone

- **Owner grades (TODO 20 F).** [Migration](../backend/supabase/migrations/20261223000003_sticker_grades.sql) adds
  `sticker_grades` (one good or bad per sticker, admin-only, gone with the sticker). The admin sticker drawer has
  **Your grade** and today's good share against 60%. [Database test](../backend/supabase/test/grades.test.mjs),
  [admin test](../admin/src/api/grades.test.ts); clicked through in the demo admin (Good → "Today 1 of 1 good").
  Applied live (below).
- **Cut-out by default, as a switch (TODO 20 B), off.** `recipes.cutout_default` makes a reaction, cartoon, animal or
  baby picture a cut-out when cut-out is available ([worker test](../backend/worker/tests/test_recipes.py)). The
  settings seed is unchanged, so the switch is read as off until the owner turns it on.
- **Sent tile (TODO 11).** Profile has a fourth tile, **Sent**, and Mine a **Sent** chip: stickers sent from
  StickerDock, newest first, without a sort menu. [UI test](../app/shared/src/jvmTest/kotlin/app/stickerdock/UiSnapshotTest.kt)
  `profileSentTileShowsOnlySentStickers`; full `:shared:jvmTest` and `:androidApp:testDebugUnitTest` pass.
- **Phone (S24, 23 Dec, read and our own app only).** qa build `20261223` installed over `20261220`, data kept: the
  library (52 packs, 758 stickers) opens, Discover loads the live packs, Profile shows Packs / Liked / Sent / Vault and
  Sent opens Mine's empty "Nothing sent yet". A local build without `-PdiscoverUrl`/`-PdiscoverAnonKey` shows an
  empty Discover; the installed one has them.
- **Applied live (23 Dec, owner: "Apply them").** `stickerworker migrate` applied `20261223000001`–`3`; `--dry-run`
  now lists none. On live, `source_intake_records` holds 1,556 rows, one per source (backfill), and the new tables are
  empty. The anon key reads nothing from them (`creator_pack_reviews` and `sticker_grades` answer 401).
- **Dual Messenger self-setup (13 Dec) committed** with its passing `DualSetupTest`; not run on the phone (paused).

## 2026-12-23 — exact facets, intake records, saved views, gap-first making, creator pack review

Nothing here is applied to the live project yet: the two migrations below need `stickerworker migrate`, and the
worker and admin changes need a deploy.

- **Exact facet filters.** The admin Sources page filters on **Region**, **Content label**, **Reaction** and
  **Subject** exactly, against `analysis.metadata`, not as a text search. A word in a description no longer matches.
  The innuendo, romantic and strong-language collections now use the exact label.
  [Admin catalog tests](../admin/src/api/sources.test.ts) check the PostgREST filters sent and the demo twin.
  [Database test](../backend/supabase/test/catalog-records.test.mjs) checks the same expressions in Postgres.
- **Intake record for every source.** [Migration](../backend/supabase/migrations/20261223000001_source_catalog_records.sql)
  adds `source_intake_records`. A trigger fills it, so every intake path writes one without code of its own:
  HandNavigate, harvest, folder intake, admin upload and creator intake. Each record holds the collector, site, URLs,
  author, licence, topic and the private `sources/<path>` reference. Existing sources are backfilled. A record is never
  rewritten, and it survives a deleted source with its content hash. Only admins can read it, and nobody can edit it.
  The Sources detail drawer shows it. [Database tests](../backend/supabase/test/catalog-records.test.mjs) cover the
  backfill, the trigger through an admin API insert, edit and delete survival, and anon/stranger/admin access.
- **Saved virtual collections.** The same migration adds `source_collections` (admin-only; names unique ignoring
  case). Sources has **Save this view** for the current filters, and each saved view shows as a chip that can be
  removed. A saved view is a set of filter params, never a copy of any picture.
  [Admin tests](../admin/src/lib/sourceCatalog.test.ts) cover saving only owned params and matching a saved view, and
  [database tests](../backend/supabase/test/catalog-records.test.mjs) cover access and unique names.
- **Content labels out of generation.** The caption writer, the GPT editor's request, the rank and the judge never
  receive a content label, even one that reached a picture's tags or mood (`ai/prompts._picture`). A metadata
  `subject` naming a child marks the picture as one that may show a minor before captions are written
  (`create.generation_analysis`): stricter only, never looser.
  [Worker tests](../backend/worker/tests/test_generation_inputs.py) (4).
- **Catalog-first reaction packs.** `stickerworker theme-gaps` is a read-only preview. It shows which reaction slots
  of each curated theme the published catalog covers, which are missing, and which analysed sources could fill them.
  `--themes FILE` previews a pilot theme that isn't in settings yet. The new **Fill missing theme reactions first**
  switch (Settings, `create_focus.gaps`, off by default) makes those matching sources before the usual queue: general
  lane, the theme's category, nothing suggestive, nothing from an 18+ topic, one source per gap. Every picked source
  still passes every check. [Worker tests](../backend/worker/tests/test_theme_gaps.py) (6) cover coverage per format,
  lane rules, one source per gap, leasing and no double claim, the off-by-default switch, and that the command writes
  nothing. The run against the real catalog and the adult reviewers' scoring are still to do.
- **Creator pack review and promotion.** [Migration](../backend/supabase/migrations/20261223000002_creator_pack_review.sql)
  adds `creator_pack_reviews`, `packs.creator_id` and `review_creator_pack()` (admins only, one decision per
  proposal). Approval needs a title the admin typed. It re-checks every member as the proposal did and creates a
  **draft** manual pack attributed to the creator. Publishing it is a separate step in the pack editor. Rejection
  keeps an optional note the creator can read. The Packs page lists waiting proposals with their stickers.
  [Database test](../backend/supabase/test/creator-packs.test.mjs) and [admin tests](../admin/src/api/creatorPacks.test.ts).
- **Checks run:** worker 872 passed / 3 skipped, ruff clean (this also fixed two lint errors left by `854b505`).
  Admin: 289 vitest tests, `tsc -b`, oxlint and the production build. Supabase: all 44
  tests passed. In demo mode in the browser, the Sources filters, the Packs page and the Settings switch rendered with no
  console errors.

## 2026-12-20 — collection-filter switches (admin "Collection filters")

- The admin Settings page has a **Collection filters** card (settings key `screening`): a master **Scan collected
  images** switch plus toggles for **near-duplicate**, **low-quality** (too small / extreme aspect / blank) and
  **no-motion clip** rejects. Each defaults on, so prescreen behaves exactly as before until a switch is flipped;
  the master off skips all three gates at once. The card states that takedowns and the content hard rules (nudity,
  minors, slurs, protected people) are never switched off here.
- Prescreen reads these switches: a gate turned off lets those pictures through to `screened` instead of rejecting
  them; a takedown match still blocks even with scanning off, and the content hard rules run later in `policy.py`
  regardless. [Worker prescreen tests](../backend/worker/tests/test_prescreen.py) cover the defaults, the quality and
  master switches letting a tiny picture through, takedowns still blocking with scanning off, and the duplicate
  switch keeping a near-duplicate as the same template; the full worker suite passed.
- The admin wiring (type, defaults, demo twin and the card) is covered by a
  [round-trip test](../admin/src/api/demo.test.ts); admin typecheck, lint, 281 vitest tests and the production build
  all passed. No migration is needed: the worker and the admin both fall back to the all-on defaults when the
  `screening` row is absent.

## 2026-12-20 — catalog collections, descriptive facets and content labels

- The admin Sources page has **virtual collections**: named preset views over the same records (wholesome baby
  photos, moving clips, SRK/film, reactions, couples, animated, Hinglish, 18+ candidates, and content-label views
  innuendo/romantic/strong-language). Each is only a set of filter params, so a collection stays a live view and
  round-trips with the filter bar. [Collection tests](../admin/src/lib/sourceCatalog.test.ts) (6) cover unique ids,
  the three owner-named views, known-keys-only, a clean reset on apply, the param round-trip, and custom/empty views.
- The metadata stage now reads four descriptive facets — **reaction, subject, region** and **content_labels**
  (innuendo, romantic, flirty, profanity, savage, dark) — into `analysis.metadata`. Content labels are tone only and
  never change eligibility; they stay out of the tags copied onto a published sticker.
  [Worker metadata tests](../backend/worker/tests/test_metadata.py) cover parsing, bounding to the allowed sets, and
  the no-leak merge; the full worker suite passed.
- A [migration](../backend/supabase/migrations/20261220000006_source_facets_search.sql) indexes the four facets in
  `source_search_text()` and reindexes existing rows, so the admin search and collections find them. The
  [migration test](../backend/supabase/test/migrations.test.mjs) seeds a row with the facets, confirms search finds
  reaction/subject/region/content labels, and that status (eligibility) is unchanged; anon still sees no sources.
  All 39 Supabase tests passed.
- The admin demo twin of the search text and the Sources detail view were updated to show the facets.
  [Admin catalog tests](../admin/src/api/sources.test.ts) cover both; 280 admin tests passed, with typecheck, lint
  and a production build.

## 2026-12-20 — portable packs, source collections and creator intake

- Android Gradle passed all four [archive layout tests](../app/androidApp/src/test/kotlin/app/stickerdock/android/imports/LooseArchiveLayoutTest.kt)
  for share MIME routing, named membership, tray handling, and loose ZIP grouping.
  Sticker.ly's original four-pack export remains unverified on a device.
- The admin Sources filters for topic, category and text presence passed the [catalog tests](../admin/src/api/sources.test.ts).
  The admin test suite passed 273 tests, with a successful production build and lint.
- All 38 Supabase tests passed, including [trusted intake](../backend/supabase/test/creator-intake.test.mjs)
  and [private pack proposal](../backend/supabase/test/creator-packs.test.mjs) coverage.
- Android debug Kotlin compilation and four [creator client tests](../app/shared/src/jvmTest/kotlin/app/stickerdock/CreatorClientTest.kt)
  passed for code sign-in, creator join, private upload requests and safe retries. Live email delivery, uploads
  and device behavior have yet to be verified.
- All 125 targeted worker tests passed across create, pack composition, Supabase store requests, caption
  rendering and creator intake. [Create tests](../backend/worker/tests/test_create.py) cover the format focus
  and 500 KB animation ceiling, and [pack tests](../backend/worker/tests/test_packs.py) cover size eligibility.

## 2026-12-20 — source catalog, focused creation and creator submission foundation

- The admin catalog filters format, language and moderation metadata. Settings saves an exact creation topic
  and preserves pack reaction slots. [Admin tests](../admin/src/api/sources.test.ts),
  [settings tests](../admin/src/api/demo.test.ts), build, lint and typecheck passed. 272 admin tests passed.
- The focused worker claim leaves unrelated topics alone and uses the same case-sensitive match in local,
  Supabase and dry runs. The targeted create, editor, store and pack suites passed, 120 tests in total.
  [Create test](../backend/worker/tests/test_create.py) and [store test](../backend/worker/tests/test_supabase_store.py).
- All 36 local Supabase tests passed. The catalog migration indexes existing analysis without exposing sources
  to anonymous readers or changing eligibility. The creator migration verifies ownership, private upload reservations,
  and the public pseudonym through publish, hide, restore and takedown.
  [Catalog migration tests](../backend/supabase/test/migrations.test.mjs) and
  [creator submission tests](../backend/supabase/test/creators.test.mjs).

## 2026-12-20 — catalog-first reaction pack test

- The [compose integration test](../backend/worker/tests/test_packs.py) builds a themed pack from distinct
  published catalog matches, excludes an adult, held and wrong-category candidate, reports the uncovered reaction,
  and checks that recomposing the same catalog leaves the pack version stable. All 43 pack tests passed.
- The [pilot](REACTION_PACK_PILOT.md) still awaits a real-catalog preview and human ratings.

## 2026-12-12 (Dual Messenger, on-device) — the second WhatsApp is Ready on Android 17

- **Cause of "1 of 2 ready":** on the S24 (Android 17, SDK 37) the qa companion was installed in the Dual Messenger
  user (95) but `INTERACT_ACROSS_USERS` was requested and never granted (`dumpsys package`: absent from the granted
  install permissions).
- **Fix on this phone (owner's OK):** `pm grant app.stickerdock.qa android.permission.INTERACT_ACROSS_USERS` and the
  same with `--user 95`; `dumpsys` then lists it `granted=true` (Secure Folder, user 150, stays ungranted; unused).
- **Device check:** Profile → WhatsApp reads **"All 2 ready"**; the WhatsApp page shows WhatsApp and **WhatsApp · Dual
  Messenger** both Ready and the second-WhatsApp card "Ready". So the cross-user path works on Android 17. **Not
  checked:** adding a pack into the Dual WhatsApp (WhatsApp's own confirm dialog; left to the owner).

## 2026-12-12 (dock avatar, on-device) — the profile photo is the Profile tab icon

- **Avatar as the dock's Profile icon (Sticker.ly):** `DockItem` carries an optional `avatarPath`; when set, the tab
  renders the photo as a 22dp circle instead of the person glyph. `HomeScreen` feeds the Profile tab the host's avatar
  flow, so the dock updates live when the photo changes or is removed; other tabs and the no-photo case keep their
  drawn icons. `:shared:jvmTest` passes.
- **On-device:** reinstalled the qa build (versionCode 20261214) on the S24 and confirmed by screenshot — the Profile
  tab shows the owner's photo as a circle in the dock, the other tabs unchanged. This completes the owner-listed
  Profile nice-to-haves (overhang, change/remove photo, dock avatar).

## 2026-12-12 (on-device) — the Profile redesign walked on the S24

Installed the qa build (versionCode 20261213, live Discover keys) on the S24 Ultra (RZCY81TH85J) over USB and
walked the Profile. Seen working with real data (screenshots in the session):

- **Avatar overhang** with the owner's real photo straddling the banner's bottom edge; name "Dwarkesh", subtitle and
  **Edit profile** centred below — the Sticker.ly header, confirmed on-device, not just in the desktop render.
- **Counts** 52 Packs · 657 Stickers · 0 Likes, and the **Packs · Liked · Vault** tiles with the padlock icon.
- **Vault** tile → the "Open private vault?" confirm ("Vault stickers can be explicit… stay on this phone…").
- **Edit profile** → the dialog shows the name, **Change photo** and **Remove photo** (the owner's photo is set, so
  Remove appears). Not tapped — it would delete the owner's real photo.
- **Live Discover** showing the real published feed; **Find a reply** screen (TODO 28) reached and showing stickers;
  liked stickers carry a green heart badge in Mine.
- **Not re-checked on-device** (the phone kept auto-rotating, which made further blind taps unreliable, and I would not
  wander outside our app): the prominent heart on an *open* sticker sheet, and the TODO 27 related-pack scroll. Both
  stay covered by `:shared:jvmTest`; the heart's like state is also visible via the green badges above.

## 2026-12-12 (edit profile + desktop render) — change/remove the photo, Profile seen on desktop

- **Edit profile = name + photo (Sticker.ly's Edit Profile):** the dialog now offers **Add / Change photo** (the
  picker) and, once one is set, **Remove photo**, which clears the avatar back to the name's initial. New
  `HostActions.removeAvatar` (default no-op), implemented in `AndroidHost` (deletes the file, clears the pref, nulls
  the flow).
- **Tests:** whole `:shared:jvmTest` passes; new `theProfilePhotoCanBeChosenAndRemoved` picks a photo from the avatar
  and removes it through Edit profile, asserting the host's avatar flow. `:androidApp:compileQaSources` is clean.
- **Avatar overhang (Sticker.ly header):** the cover is now a banner with a large avatar (92dp) overhanging its bottom
  edge and the name, subtitle and Edit-profile button centred below it — the signature Sticker.ly profile header,
  replacing the earlier left-aligned row.
- **Desktop render:** the gated snapshot tour now shots the Profile page (`04-profile`); rendered on this PC it shows
  the redesign correctly — the overhanging avatar and centred header, the **Packs · Liked · Vault** tiles (the new
  padlock icon included), the counts, and the **Reply to a chat** row. This confirms the layout off-device; the S24
  screenshot pass is still pending a reconnect.

## 2026-12-12 (likes + vault) — Profile tabs, a prominent like heart, vault surfaced

- **Profile icon tabs (Sticker.ly-style):** under the counts, a row of three tiles — **Packs · Liked · Vault** — each
  opening that face of the library. The counts now tap through to the matching view too (Packs → packs, Stickers →
  all stickers, Likes → Liked). New plumbing: a `MineView` the Profile passes to `LibraryScreen`, which drops Mine
  straight into stickers / packs / the Liked filter on arrival; the **Vault** tile shows the same "Open private
  vault?" confirm Settings uses, then opens the vault. The old single "My stickers" row is gone; WhatsApp and
  Settings rows stay.
- **A prominent like heart when a sticker is open:** the sticker sheet now carries a big heart toggle on the sticker
  itself (plus the existing Like action, sharing one state) — so liking is obvious, not a small icon among six. This
  sheet is shared by My stickers and the pack pages, so both gain it. `DockIcons.Lock` added for the Vault tile.
- **Tests:** whole `:shared:jvmTest` passes. A new `profileTabsOpenLikedAndTheVault` drives Profile → Liked (the
  favourited sticker shows, the plain one does not) and Profile → Vault (confirm → the vault opens).
- **Build:** the qa APK (with the live Discover feed) built and installed on the S24. **Not yet** walked on-device
  with screenshots — the phone disconnected from USB right after install; the behaviour is covered by the UI test
  above, but the on-device screenshot pass is still pending a reconnect.

## 2026-12-12 (later) — Mine and Profile split; Sticker.ly-shaped Profile; long-press select

- **Nav:** four tabs again — **Home · Discover · (+) · Mine · Profile** — with the **(+) centred** (`DockBar` splits
  the four evenly around it). Reverses the morning's fold. **Mine** is the library; **Profile** is a new identity page.
- **Profile (mirrors Sticker.ly):** a tinted cover band with a tappable **avatar that opens the photo picker**, an
  **editable display name**, an Edit-profile button, counts (Packs / Stickers / Likes) and rows into WhatsApp, My
  stickers and Settings. The **18+ switch and the Settings gear moved off every other page's top bar onto Profile
  only**. New plumbing: `AppModel.displayName` / `setName` (prefs), `HostActions.avatar` + `pickAvatar`, and
  `AndroidHost`'s `PickVisualMedia` avatar picker (copies the photo into app storage, Coil renders it).
- **Mine select:** a **long press starts multi-select** with that sticker picked (Sticker.ly style); the chip-row
  "Select" button is gone. Single-share is now tap → the sticker's sheet. Pack pages still hold-to-share.
- **Tests:** whole `:shared:jvmTest` passes (222 tests). `aTapOpensAStickerAHoldSelectsItInMineAndPackPagesShare`
  rewrites the gesture coverage for the new behaviour; `UiSnapshotTest` tours reach the library through Mine and the
  WhatsApp page and Settings through Profile.
- **Device check (S24 Ultra, qa build):** dock centres the (+) with Home · Discover left and Mine · Profile right;
  Home/Discover/Mine headers carry no 18+ or gear; Profile shows the cover, avatar (picker opened the system photo
  picker and a chosen photo rendered in the circle), name edited to "Dwarkesh" and persisted, the three counts, and
  the three rows; Mine's chip row has no Select button and a long press opened the selection bar with one sticker
  picked.
- **Discover wired to the live feed:** the qa build was rebuilt with `-PdiscoverUrl` / `-PdiscoverAnonKey` from local
  `.env` (publishable key, never committed). On the S24 the Discover tab now streams real packs from Supabase — "Full
  Pagalpan" (10), "Shocked Hai Dost" (15), "Office Ki Muskaan" (8) — with thumbnails, categories and + Add. A build
  without the two props still shows "Discover is warming up"; nothing about the feed is baked into source.

## 2026-12-12 — Profile tab (Mine folded in, WhatsApp moved to a pushed page)

- **Nav:** the WhatsApp tab became **Profile**, and Mine folded into it, so the dock is now Home · Discover · (+) ·
  Profile. `UiSnapshotTest` tours now reach the library and the WhatsApp page through Profile; the whole
  `:shared:jvmTest` suite passes (`DiscoverFlowTest`, `UiSnapshotTest`, `StickerLikesTest` and the rest).
- **Profile screen:** `ProfileScreen` puts a compact header (anonymous "You", counts of packs/stickers/likes, a
  WhatsApp pill and a Settings pill) over the whole of `LibraryScreen`, so My stickers, My packs and the Liked filter
  all stay where they were. The WhatsApp pill opens a pushed `WhatsAppRoute`, keeping every WhatsApp control one tap
  away with a working Back.
- **Device check (S24 Ultra, qa build):** dock shows Home · Discover · (+) · Profile; Profile header read
  "52 packs · 985 stickers · 0 likes" with **WhatsApp 1 of 2 ready** and **Settings** pills; the WhatsApp pill opened
  the WhatsApp page (keyboard card, Ready / Dual-Messenger Set up) and Back returned to Profile; Settings opened; the
  Liked filter showed the liked stickers and the "Add to WhatsApp" tray.

## 2026-12-11 — sticker navigation, reply shortcuts and local Likes

- **Navigation:** `DiscoverFlowTest.relatedStickersStartAtTheTopAndBackRestoresThePreviousScroll` covers the new
  page starting at the top, Back restoring the prior scroll, and the direct return to Discover.
- **Reply finder:** `UiSnapshotTest.replyIsAvailableFromHomeAndCreateEvenAfterClosingTheWhatsAppCard` covers the
  permanent Home and `+` entry points. `sharedChatTextOpensFromLaunchAndANewScreenshotReplacesIt` and the existing
  screenshot review test cover the shared-input path with a stand-in for on-device text recognition.
- **Likes:** `DiscoverFlowTest.likingADiscoverStickerShowsItInMineWithoutSavingIt` covers the heart, the Liked list
  and removing a like. `StickerLikesTest` covers persisted IDs, existing favorites, saved copies, the age gate and
  private vault isolation.
- **CI on `02c5a29`:** [App run 48799727631](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/48799727631)
  passed the shared and Android unit tests, SQLDelight migrations and the debug APK build. The
  [Android release build and publish jobs](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/48799727816) passed.
- **Pending on the S24 Ultra:** Android Sharesheet handoff and screenshot text recognition in a real app session.

## 2026-12-10 (19:00 IST) — Gemini metadata is LIVE and verified

- **Working on live.** Owner set GEMINI_API_KEY; `settings.metadata` = `{enabled:true, per_day:20, backfill:true}`.
  A dispatched `metadata` run enriched real pictures and re-tagged their live stickers. Examples (search_words read
  off the picture): a gyan/lecture meme → `podcast, interview, baba, gyan, bhashan, bol, sun`; a sad face whose text
  "Me after thinking my future 🥺" was read → `future, tension, soch, sad, pareshan`; a food reaction → `khaana,
  sandwich, bhai, bol, food, hungry`. Safety second opinion recorded (nsfw none on these).
- **Two bugs found and fixed on the way:** `gemini-2.5-flash-lite` 404s in this timeline — reverted to the rolling
  `gemini-flash-lite-latest` alias (fff43f3 / 9119368); and the stage called `update_sticker`, a LocalStore-only
  method, so tests passed but the Supabase run crashed — added `set_sticker_tags` to the Store protocol and both
  stores, plus a parity test that fails if SupabaseStore ever lacks a protocol method.
- **Throughput:** Gemini's free tier returns intermittent 503s; the stage stops cleanly on one and the next run
  continues, so backfill proceeds at up to 20 pictures a day. Verified via worker_runs (stage `metadata`, enriched
  counts) and ai_calls (provider `gemini`, ok=200s).

## 2026-12-10 (19:30 IST) — picture metadata via Gemini (built, off until the key is set)

- **Built:** `ai/metadata.py` (Gemini, OpenAI-compatible, JSON answer, strict error split), a `metadata` stage
  (runner, after analyze and before create), a `metadata` CLI command, `settings.metadata` (off by default), Env
  `GEMINI_*`, and `sources_missing_metadata`/`stickers_of_source` on both stores. The safety second opinion is merged
  stricter-only, so it can hold a picture but never clear a flag.
- **Verified:** `tests/test_metadata.py` 21 passed (parse, the client's 400-retry / bad-key / rate-limit / per-run
  cap, the stricter-only safety merge, the stage enriching a picture and tagging its sticker, dry-run writing
  nothing). Full worker suite **799 passed, 6 skipped**; ruff clean. The `metadata` stage is in the chain and is a
  no-op (`skipped: metadata_off`) until a `GEMINI_API_KEY` and `settings.metadata.enabled` are both set.
- **Not yet:** no live run (needs the owner's key); admin shows no metadata yet. Setup: docs/AI_SERVICES_SETUP.md.
- **Admin (live earlier today):** the GPT caption badge and "Caption by" filter deployed (`e498acd`, Pages success);
  the 11 GPT samples are marked `caption_by=gpt`.

## 2026-12-10 (17:30 IST) — GPT captions on live; a model per editor task

- **Owner:** "Yes, turn it on"; news on a cheaper model, the lowest effort.
- **On live, 17:30 IST:** settings row `editor` = `{"captions": "gpt", "wait_minutes": 120}` (read back and parsed:
  `gpt_captions` true). The next create stage asks the editor; the 15-minute timer answers.
- **Bench on the VPS (same job per model):** trends: Luna 14.5 s and 467 output tokens, Sol 22.6 s and 817, Terra
  15.0 s and 549, all about 32,000 input tokens (Codex's own instructions), similar topics. Captions for 3
  pictures: Sol 19.2 s, the sharpest lines, both 18+ lines on each 18+ picture; Luna close; Terra skipped the 18+
  lines on one. Effort "minimal" fails; "low" is the lowest.
- **Code:** `editor.models` per task (defaults: trends Luna, captions Sol, review Terra, all low); the caption
  sheets carry the day's top 12 trends. Tests: `test_editor.py::test_each_editor_task_has_its_own_model_and_effort`,
  the captions test checks the trends; worker 779 passed, 6 skipped; ruff clean.
- **Researched:** free AI services (docs/research/free-ai-providers.md, TODO 24).
- **Not verified yet:** the first live sticker with a GPT caption (needs a create run with pictures to caption).

## 2026-12-10 (to 16:30 IST) — the GPT editor on the VPS; strong gaali is 18+ only

- **Owner:** GPT through the CLI on the VPS for news trends, better captions and a daily review of the day's stickers
  as one picture (docs/GPT_EDITOR.md). Strong gaali stickers are 18+ content.
- **Gaali (worker):** madarchod, behenchod, bhosdike and their spellings, split forms ("madar chod", "bhosdi ke"),
  leetspeak and Devanagari read as `profanity`, not `explicit`. A sticker with them is published 18+, never general,
  never with a child; "madarchod lund" is still `explicit_caption`. Tests:
  `test_policy.py::test_strong_gaali_goes_to_the_18plus_lane_only`, `::test_nukta_spellings_read_the_same`.
- **The editor (worker package `editor/`):** the Codex runner with every tool off, contact sheets, trends from
  fetched headlines, the review, and the caption mailbox. The create stage's hand-off is behind `editor.captions`,
  which is off. Tests: `tests/test_editor.py` (15), including the hand-off: ask, wait, GPT lines published; no answer
  in time means the worker's own writer; GPT lines still meet the child rule. Worker 778 passed, 6 skipped, on
  the final code; ruff clean.
- **On the VPS (`ubuntu@130.210.17.187`):**
  - Lockdown: GPT, asked for a planted file and a fake key, answered "NO_TOOLS" and leaked nothing (two prompts,
    with and without search).
  - Trends, real run at 16:23 IST: 70 headlines in, 8 `gpt_news` topics out, 22 s. Read back: 8 `trends` rows with
    Google News links, one `worker_runs` row `editor_trends` ok, one `ai_calls` row from provider `codex` (33,559
    tokens in).
  - Review dry run: 16 live stickers on one sheet in 34 s; `2df2636c` flagged as being in the wrong lane.
  - Timers enabled: trends 07:00 and 16:00 IST, review 23:30 IST, captions every 15 minutes (no run row when nothing
    waits; checked once).
- **Not verified:** the first scheduled review that writes `editor_review`; GPT captions end to end on live (the
  setting is off); the collection plan turning a `gpt_news` row into a search on the next worker run.
- **Not done:** sticker `2df2636c` is still in the general lane on live; the owner moves it in the admin. The new
  lexicon reaches live only when this branch is merged.

## 2026-12-10 (12:27 IST) — the 70 live non-stickers are hidden

- **Owner:** "Yes, hide them" (the 70 live stickers the new check would have kept back).
- **Before (read-only):** still 177 published, no worker run since 05:34 IST; the check with the live settings
  picks 70 (62 `model_skip`, 5 `too_much_text`, 3 `stock_photo`; 56 used as found, 14 with our caption; 60 general,
  10 18+; 63 still, 7 moving; Openverse 25, Pinterest 20, Wikimedia 16, Imgflip 9). No public pack would drop
  under 3; no open reports.
- **Done on live, one transaction, 06:57:17 UTC:** `status = 'hidden'`, `hidden_reason = 'not_a_sticker:<why>'`,
  `hidden_at` on exactly those 70 (each had to be still published, or nothing would have changed).
- **Read back:** published 177 → 107, hidden 70; `discover_stickers` has 107 rows and none of the 70;
  `discover_packs` still has its 4 packs, now with 8, 6, 11 and 10 stickers (the database's own recount). No file
  and no row was deleted. Restore: `restore_hidden()`, the admin's Restore button.
- **Admin:** the Stickers filter reads "Hidden" and each hidden sticker shows why (by reports, or the quality
  reason) from `stickers.hidden_reason`: `reasons.test.ts` (6 passed); admin 266 tests passed, `tsc -b` and oxlint
  clean. The admin role can read the column and call `restore_hidden` on live (checked with
  `has_column_privilege` / `has_function_privilege`).
- **Not verified:** the admin page itself in a browser after the deploy; the next compose run pruning the 70 from
  their packs (23 draft packs lose stickers); the app on the S24 after the change.
- **Not done:** the 67 source pictures still read `used`, so the collector's yield still counts them as successes.

## 2026-12-10 (to 12:05 IST) — only stickers publish: the "is it a sticker?" check, the sticker judge, no stock stills

- **The check (worker, TODO 20):** a picture the AI says to skip, a text post, more than 12 words, a score under
  5, or a stock photo scored under 8 is kept with its analysis and not published (`pipeline/stickerfit.py`,
  `settings.sticker_fit`, on by default; the live table has no such row, so the defaults apply on the next run).
  Tests: `test_create.py::test_a_picture_the_model_says_to_skip_is_kept_and_not_published`,
  `::test_what_is_not_a_sticker_is_kept_with_its_reason` (5 cases), `::test_a_real_sticker_still_publishes` (3),
  `::test_with_the_sticker_check_off_a_doubtful_picture_is_published_as_found`. Read-only backtest on live: of 177
  published stickers it keeps back 70 (62 skip, 5 words, 3 stock), 41 of the 47 stock photos; of the newest 48, 19.
- **The sticker judge (worker):** any OpenAI-compatible vision model sees the finished sticker at chat size and
  answers send or keep (`ai/sticker_judge.py`, `imaging/chatsize.py`, `pipeline/gate.py`). 31 tests in
  `test_sticker_judge.py`, with a mock transport and a stand-in judge: a no is not published and the source is
  kept; a yes carries the verdict; while the judge cannot answer nothing publishes and every source waits with its
  attempt handed back; a wrong key switches it off and the run says so; no key, no judge; the key is in no log row
  and no repr.
- **Stock stills (worker):** harvest no longer searches Openverse and Wikimedia for stills unless `harvest.stock` is
  on: `test_harvest.py::test_stock_photo_libraries_are_not_searched_for_stills_unless_switched_on`.
- **Admin:** plain words for the new reasons (`reasons.test.ts`, 5 passed).
- **Whole worker suite:** 749 passed, 6 skipped; ruff clean.
- **HandNavigate:** migration 007 adds seven reaction-face and ready-cut sticker topics; applied to the live
  database (31 → 38 topics) and copied to the VM (HandNavigate `c690d1b`). The first signed-in batch verified all
  seven by 12:13 IST, 123 new pictures: bollywood_reactions 18, cartoon_reactions 20, funny_expressions 19,
  indian_meme_faces 14, reaction_faces 13, sticker_png 19, whatsapp_stickers 20; the collector service is active
  again. Looked at the first 71: nearly all are one face or character with one expression and no words (film
  stills, Shrek, Jerry, Mr Bean, SpongeBob). `funny_expressions` also brought children and a few animals; the child
  rules and the animals switch cover those.
- **CI on `63545cb`:** Sticker worker run 48487986060 and Admin web run 48487986008 passed.
- **Not verified:** the judge against a real model (there is no `JUDGE_API_KEY` yet), so its prompt, its taste on
  Hinglish stickers and the default model name are untested. The first live worker run with the check. Whether the
  new topics bring better pictures than the meme topics: nothing from them has been analysed yet.

## 2026-12-10 (02:18–02:50 IST) — a real Pinterest-shaped MP4 goes the whole way; why no cut-outs yet

- **Worker (pushed `c0c0a64`, TODO 7):** a new test makes an MP4 shaped like HandNavigate's video pins (portrait
  H.264 with an AAC sound track, 12 s, index at the end) and runs it through library, prescreen (moving, motion
  bonus, fitted to 288x512), analyze and create to a published, valid animated sticker:
  `test_library.py::test_a_real_pinterest_shaped_mp4_goes_from_the_library_to_a_moving_sticker`. It passed here
  with ffmpeg 9.0.1 (this PC has ffmpeg after all, from winget; TODO 7 said it had none). The CI test job now
  installs ffmpeg as the scheduled run does, so the real-clip tests also run on Linux; before they were skipped
  there. Worker 711 passed, 3 skipped (the live Pinterest calls); ruff clean. CI run 48403106641 passed with
  the new ffmpeg step (22 s).
- **Cut-outs (read on live):** none yet, and not a bug. The vision model asked for a cut-out on 61 of 391 analysed
  pictures, but only once since 8 Dec (78 analysed): HandNavigate's memes carry their own words, so it asks for
  direct. Before the model was installed (9 Dec, 11:22 IST) a cut-out pick became a captioned or plain sticker; no
  picture has been analysed since. 156 used sources have no sticker any more: the owner's Start fresh wipe (2-3
  Dec), not a quality call, so taste and yield still count them as successes.
- **Release builds run 46 (`b9fd98c`):** failed only because GitHub found no macOS runner for the iOS job ("not
  acquired by Runner of type hosted even after multiple attempts"; GitHub notes capacity limits on macOS arm64).
  The Android APK was built and published to `latest`. Nothing to change in the workflow.
- **Worker runs:** still none since 9 Dec 13:23 IST.

## 2026-12-10 (01:55–02:20 IST) — moving clips rank up the vision queue

- **Worker (pushed `b9fd98c`, TODO 7):** analysis takes 60 sources a day by `prescreen_score`, and HandNavigate's
  15 waiting GIFs sat at places 99 to 120 of 243: a clip seldom carries words, so it got no text bonus. Prescreen
  now adds `MOTION_BONUS` (1.5) for a clip that moves, after the 0-10 clamp like the HandNavigate bonus, and
  records it as `prescreen.motion_bonus`. Ranking only: `raw_prescreen` strips it, so publish quality never sees
  it. Tests: `test_prescreen.py::test_a_moving_clip_gets_the_motion_bonus_for_the_vision_queue_only`,
  `::test_old_rows_without_raw_score_take_every_ranking_bonus_back_out`; worker 710 passed, 3 skipped; ruff clean.
- **Live (02:15 IST):** the 15 GIFs screened before the change got the same bonus (dry run first; old scores
  9.72 to 11.58, now 11.22 to 13.08; subtracting `prescreen.motion_bonus` restores them). 12 of them now lead the
  queue (places 0 to 11); 3 sit behind the stills tied at 12.0 (places 113, 114, 132). The 33 MP4s and the 18+
  GIF topics' files get the bonus when the next run screens them.

## 2026-12-10 (01:33–01:55 IST) — why the 18+ lines are tame; the judge's 413 retry in a real call

- **18+ lines (TODO 2 and 9), read-only probe, not shipped:** a separate writer call for the two adult lines, with a
  line saying what the 18+ section is for, against today's single call, on 6 pictures not used before. The lines
  were no edgier, at one more call a picture. What the probe did show: 4 of the 6 pictures show real people, who
  get only savage and dark lines by the hard rule (never a sexual joke on a real person). Double meaning and spicy
  are possible only on cartoons and meme templates, and those were the edgier lines ("Yeh ball sirf dikhane ke
  liye nahi"). So the 18+ lane's edge depends on its pictures; the three 18+ meme topics and three 18+ GIF topics
  (verified on 9 Dec, not yet imported) are the lever, not the prompt.
- **Caption judge (`2f94766`), first real 413:** in that probe Groq answered one judge request 413; the retry with
  1000 tokens passed, and all 12 line sets were judged (12 calls at 200, 1 at 413). 24 writer and judge calls.
- **Worker runs:** still none since 9 Dec 13:23 IST. No sticker has been made since 9 Dec 09:16 IST, so no cut-out
  sticker exists yet (the AI must ask for a cut-out, and the model was installed at 11:22).

## 2026-12-10 (00:50–01:05 IST) — the tap-and-hold hint goes after the first hold

- **App (pushed `a40b2b7`, TODO 15, UX review P2):** "Tap a sticker to open it, hold to share it." shows only until
  the person has shared a sticker by holding it (stored as `held_to_share`). A hold on any sticker tile labelled
  Share, or on the big sticker of a sticker's page, records it; the Send buttons don't. Covers Discover's Stickers
  view, a Discover pack page, the pack sheet and a pack of your own. Tests:
  `DiscoverFlowTest.aTapOpensADiscoverStickerAndAHoldSharesItOnEveryDiscoverPage` (the hint goes after the first
  hold, stays gone on the Stickers view, and the flag is stored), `UiSnapshotTest` (a pack page after a hold shows
  Select and no hint). `:shared:jvmTest` 214 and `:androidApp:testDebugUnitTest` 62, 0 failures. Installed on the
  S24 at 01:00 (QA, with the Discover feed): Discover loads and shows the hint, since no hold is recorded there.
  Not done on the phone: a hold, which opens the share flow on the owner's phone.
- **Worker runs, corrected:** the 00:30 entry called the 10-hour gap unusual. GitHub's public run list says otherwise:
  103 scheduled runs since 17 Nov, 1 to 4 a day, with gaps of 11 to 12 hours (8 Dec 17:19 to 9 Dec 04:59 IST). The
  last was 9 Dec 13:23 IST, so the next is due. The browser pane is still signed out of GitHub.

## 2026-12-09/10 (23:47–00:30 IST) — the S24 on the latest app, a caption with *wink* dropped

- **Phone (S24, over USB):** the QA app (`app.stickerdock.qa`) built from `ae282be` (the app as of `8b337ed`) and
  installed over the 06:08 build at 00:13 IST, data kept. Home, Discover's packs and Discover's stickers all load
  from the live feed (screenshots, 00:04–00:14). The first install at 00:01 was built without `-PdiscoverUrl` and
  `-PdiscoverAnonKey` and showed "Discover is warming up"; the rebuild passes both from `.env`, as the release
  workflow does. Not seen: the welcome collage, which shows only on a fresh install (clearing the app's data is not
  done on the owner's phone), and the weekly recap, which needs a week of use.
- **Captions (pushed `1d48014`, TODO 12):** Discover on the phone showed a live 18+ sticker made by the caption
  writer that reads "Yeh baat samajh le, warna... *wink*" (1 of 109 captioned stickers). A line with an action between
  asterisks is now dropped as `stage_direction`; a lone asterisk, as in a censored swear, passes. The writer's prompt
  lists "no actions in asterisks". Found memes published as found keep their own text ("*sips tea*"). The live
  sticker stays as it is. Tests: `test_recipes.py::test_flagged_generic_lines_are_dropped`,
  `::test_short_send_as_reply_lines_pass_the_craft_gate`; worker 709 passed, 3 skipped; ruff clean.
- **Worker runs:** GitHub has fired no scheduled worker run since 08:23 UTC on 9 Dec (13:53 IST): over 10 hours,
  where it used to fire 2 to 4 times a day (corrected at 01:05: gaps of 11 to 12 hours are usual). The schedule
  (`7,37 * * * *`) is unchanged. So the 33 MP4s and the 18+
  GIF topics' 55 rows still wait in HandNavigate's library, and 243 sources (224 JPEG, 15 GIF, 4 PNG) wait for
  analysis while today's vision budget (60, reset at IST midnight) is unused. A run by hand needs the browser pane
  signed in to GitHub, which it no longer is.

## 2026-12-09 (13:20–14:10 IST) — a private child's clip or photo goes out only with our caption; 18+ clips

- **Worker (TODO 3 and 7; not yet on live):** checked by tests on a local store:
  - a private child's clip whose only text is a watermark is kept as `private_child_photo`, while a child's clip
    without text, a meme clip, a known template and a cartoon child still become clips
    ([recipe tests](../backend/worker/tests/test_recipes.py): `test_a_private_childs_clip_with_only_a_watermark_is_kept`,
    `test_other_clips_with_children_still_become_clips`);
  - a private child's clip gets only our general caption, never an 18+ one, and without a caption that fits makes
    no sticker; any other clip without a caption still goes out as it is
    ([create tests](../backend/worker/tests/test_create.py): `test_a_private_childs_clip_goes_out_only_with_our_caption`);
  - a private child's clip or photo with no caption that fits publishes nothing, waits as
    `private_child_without_caption` and after 3 tries is kept as `private_child_photo` with its analysis
    (`test_a_private_childs_picture_without_a_caption_is_kept_never_published_unchanged`, clip and still). Before,
    the still went out unchanged through the "works without text" fallback;
  - a clip and a still from the GIF form of an 18+ topic ("dirty jokes gifs") each publish one 18+ sticker, and the
    writer is asked for 18+ lines in the full style list
    (`test_stickers_from_an_18plus_topic_go_to_the_18plus_lane_as_clips_and_stills`;
    [taste tests](../backend/worker/tests/test_taste.py): `test_adult_queries_floor_their_sources_to_the_adult_lane_in_create`).
  All 8 new tests fail on the old code (run against a copy of the package at `ae751b8`). Worker `pytest`: **704
  passed, 5 skipped** (three live-Pinterest tests, two that need ffmpeg); ruff clean.
- **Not verified:** a live worker run. Pushed to `main` at 13:53 IST (CI test jobs passed), but by 18:38 IST
  GitHub had fired no scheduled worker run since 13:23 IST, and the day's vision budget was spent. A read-only query
  at 18:38 IST found no published sticker from a moving source flagged with a minor; the 33 MP4s are not imported.

## 2026-12-09 (12:38–12:55 IST) — the library stage imports HandNavigate's videos (not yet on live)

- **Worker (`6360f69`, committed, not pushed; TODO 7):** the library stage queues HandNavigate's MP4 rows; it
  passed pictures only and counted each MP4 `skipped_unsupported`. Checked by the
  [library tests](../backend/worker/tests/test_library.py), on a local store with HandNavigate-shaped rows:
  - an MP4 row is queued once as `video/mp4` at `pinterest/<sha[:2]>/<sha>.mp4`, the same bytes, with its site,
    topic, file URL, page URL and `reference_only` licence, and counts as an animated source
    (`test_a_video_pin_is_queued_as_an_mp4_with_its_provenance`);
  - a 10 MiB MP4, the largest HandNavigate keeps, is queued and one byte more is `skipped_too_large`
    (`test_a_video_over_the_sources_limit_is_still_skipped_as_too_large`);
  - a web page stored as a video and a PDF stored as a picture are both `skipped_unsupported`: the type comes from
    the bytes (`test_a_file_that_is_no_picture_or_video_is_still_skipped_as_unsupported`);
  - a video taken down by its file URL or its hash is not imported (`test_a_taken_down_video_is_not_imported`), and
    one from a switched-off topic waits until the topic is on again
    (`test_a_video_from_a_switched_off_topic_waits_until_it_is_back_on`);
  - WebM is queued as `video/webm` (`test_a_webm_is_queued_as_a_video_too`);
  - one run takes a queued MP4 row from the library through prescreen, analyze (a filmstrip of its frames) and
    create to published moving stickers that carry the source credit
    (`test_a_queued_video_pin_becomes_a_moving_sticker_with_its_source_credit`). The video decoder is replaced in
    that test with the frames of a moving GIF.
  Against the old filter five of the seven fail (the import, the size limit, WebM, the topic switch, the full
  run); the other two check what must stay as it was. Worker `pytest`: 693 passed, 5 skipped (three live-Pinterest
  tests, two that need ffmpeg); ruff clean.
- **Not verified:** decoding a real MP4. This PC has no ffmpeg and the worker's test job installs none, so the two
  real-ffmpeg tests in `test_render.py` were skipped; the worker run installs ffmpeg with apt. No live worker run was
  made and nothing on live was read or changed, so HandNavigate's MP4s (33 at 12:40 IST, WORKLOG) are not imported
  yet.

## 2026-12-09 (11:00–11:45 IST) — admin closed, ten sticker topics earned on the VM, cut-outs on the runner

- **Migrations (read-only check in the Supabase SQL editor):** all five new migrations were already live:
  `20261204000001_community_moderation` (`moderation_secret`, `report_content`, `reports.reporter`),
  `20261208000001_discover_search_related` (`search_stickers_v2`, `pack_previews`, both indexes),
  `20261209000001_three_reports_hide` (threshold function falls back to 3, setting `{"auto_hide_reports": 3}`),
  `20261209000002_discover_rank` (`stickers.rank`, `discover_stickers.feed_score`) and
  `20261209000003_discover_trending` (`sticker_uses`, `stickers.uses_7d`, `refresh_sticker_uses`). Nothing applied.
  The dashboard shows "No migrations" because they were applied in the SQL editor, not with the CLI.
- **Admin closed (owner approved):** the one Auth user (the owner, confirmed, signed in on 7 Nov) inserted into
  `public.admins`, then `close_admin.sql` run in one transaction: admins 1, "demo open admin" policies 0. Supabase
  Auth's Site URL was `http://localhost:3000` with no redirect URLs; now the Pages admin, with redirects for the Pages
  admin, the Vercel admin and `localhost:5173`. The admin no longer reads `VITE_OPEN_ADMIN` and `pages.yml` stops
  setting it (`abee419`; admin tests 264 pass, lint and build clean). After the deploy the Pages admin opens on
  "Sign in", and neither the Pages nor the Vercel bundle contains the open mode. `python tools/discover_smoke.py` with
  the app's key: all checks pass (the `pack_items` check now asks that only published packs' items show: 55 rows from
  4 published packs, as the core policy intends). An anonymous insert into `settings` is refused (401). Security
  Advisor rerun: 0 errors, the "RLS Policy Always True" warnings are gone; left: the five `search_path` helpers, two
  extensions in `public`, and SECURITY DEFINER functions the app is meant to call (two trigger functions are listed
  too; Postgres never runs a trigger function outside its trigger). Leaked-password protection needs the Pro plan.
- **Oracle VM (owner approved):** SSH from this PC with `~/.ssh/handnavigate_oracle_20261105`; the collector service
  had run since 5 Nov. `tools/earn-sticker-topics.sh` (the VM's own `earn-topics.sh` earns only the old photo topics)
  verified 10 of the 11 enabled, unverified topics and imported 191 pictures: adult_humor 20, dark_memes 19,
  dirty_jokes 20, boys_memes 19, bro_code 20, girls_memes 20, old_movie_memes 19, series_memes 20, funny_gifs 19,
  reaction_gifs 15. movie_gifs failed ("Downloaded content is not a valid bounded image", 1 picture) and stays
  unverified. The service was running again afterwards. All 211 files were JPEG, the GIF topics included; four
  probed funny_gifs pins have no GIF original (`originals/<hash>.gif` 403, `.jpg` 200).
- **Cut-outs (owner approved, `981f5a6`, `a2d2bf4`):** the worker job installs `.[ocr,cutout]` and loads
  isnet-general-use. Read-only run 170: the install step passed and printed "cut-out model ready" after a 179 MB
  download, but the cache step found no `~/.u2net` (rembg 2.0.90 uses `$XDG_DATA_HOME/rembg`). With
  `REMBG_HOME=~/.rembg`, read-only run 172 passed and the cache `rembg-isnet-general-use-v1` (160 MB) is saved. Push
  run 171 (worker tests) passed. Not yet seen: a live cut-out sticker (the next run that creates from a picture the AI
  asked to cut out).

## 2026-12-09 (10:00–10:25 IST) — the caption judge's room, three probes of the 18+ lines

- **Caption judge (pushed `2f94766`, replaces the 1000-token cap of `05811ef`):** a probe had the judge run out of
  tokens at 1000 on an adult line about leaving through a window, so that cap would have traded 413s for unjudged
  hard lines. A second probe showed Groq's rule: it answers 413 when its own estimate of a request passes the safety
  model's 2000 tokens a minute, and the estimate counts most of max_completion_tokens (413 for 1042 input tokens at
  1500, "Requested 2042"; 200 for 722, 882 and 1202 at 1500, and for 1042 at 1000). The judge asks for 1500 again
  (no live call ran out at 1500 in 127), and a 413, which consumes nothing, is sent once more with 1000. Per-model
  token pacing from `05811ef` stays. Tests (`test_groq_client.py`):
  `test_a_judge_request_groq_finds_too_large_is_sent_again_with_less_room`,
  `test_a_second_413_leaves_the_judge_unavailable`; worker 688 passed, 3 skipped; ruff clean.
- **18+ lines (TODO 2 and 9), tried and not shipped (read-only probes):**
  - The ranker told that an adult line fine in a family group is weak: it called both adult lines weak on 8 of 8
    pictures, so it can't tell an edgier line from a tame one; the pick changed on 1.
  - One example line per adult style in the writer's prompt: the writer copied their patterns ("salary jaisa" in 3
    of 12 lines, "EMI" in 2) and was no edgier. The judge allowed all 12 lines either way.
  - qwen/qwen3.8-27b, the only other text model on the account besides gpt-oss-20b, as the writer: it returned no
    lines on 3 of 3 pictures.
  The tame 18+ lines stay an open problem; on pictures of real people only savage and dark are allowed.
  64 Groq calls and 7 one-word calls for the 413 rule; none are in the worker's daily count.
- **Deployments:** the release build for `05811ef` passed; Vercel, the Pages site and the admin answer 200. No worker
  run since 09:16 (the day's vision budget is spent).

## 2026-12-09 (08:59–09:30 IST) — the first live run with ranked captions, the caption judge's 413s

- **Live run (TODO 9):** started worker run #165 by hand at 09:05 IST, after the VM's 09:00 batch (20 Pinterest
  pictures) landed. It imported the 20, screened 19, analyzed 16 (the rest of the day's 60 images), published 13
  stickers (9 memes as found, and 4 captioned from 2 pictures: a general line and an adult two-part joke each),
  made 2 packs and published 1, and the `uses` stage ran for the first time (nothing to change yet). All 4 captions
  came from a ranking; its log: "the ranker called 2 of 5 lines weak (top, two_part)" and "1 of 3 lines weak
  (bottom)".
- **Caption judge (fixed, pushed `05811ef`):** one of the run's two judge calls failed with HTTP 413, so that
  picture's two stickers went out on the hard rules alone (`caption_judged: false`). Cause, read from Groq's headers:
  the safety model allows 2000 tokens a minute on this account (the text, small text and vision models 8000), and
  Groq counts a request's input plus its max_completion_tokens. At 1500 a judge input over about 500 tokens could
  never fit (3 of 130 live judge calls). The judge now asks for at most 1000 (revised at 10:23 in `2f94766`: 1500,
  and a 413 retried with 1000), and the Groq client keeps remaining tokens per model, so one model's headers no longer
  pace another. Tests: `test_groq_client.py::test_token_pacing_is_kept_per_model`,
  `::test_the_judge_request_fits_the_safety_models_tokens_a_minute`; worker 687 passed, 3 skipped; ruff clean.
- **Caption form (pushed `b9c37fe`, `b4a7486`):** a captioned sticker records `quality_signals.caption_form`
  (bottom, top or two_part); one-line captions had no record of where they sit. The admin's sticker drawer says how
  the caption was written and picked ("the situation, on top · picked from a ranking of the picture's lines").
  Tests: `test_caption_forms.py::test_a_sticker_records_its_captions_form`, admin `lib/quality.test.ts`; admin 264
  passed, typecheck and lint clean.
- **Tried, not shipped (read-only probes):** two lines of each form (the writer then left out the two-part joke on
  5 of 6 pictures and wrote lines over 6 words); naming generic lines in the ranker's prompt (it still ranked "Good
  vibes only, yaar" first for SpongeBob's rainbow); telling the writer a tame line is not adult (its adult lines
  were no edgier and some made no sense). 32 Groq calls, plus 4 one-word calls to read each model's limits; none
  are in the worker's daily count.
- **CI:** `05811ef`: Sticker worker tests and the Android release build passed (iOS and publish still running at
  09:30). `b4a7486` (pushed with `b9c37fe`): worker tests, the admin and Pages builds and deploy, and the Android
  release passed; its iOS build was cancelled when `05811ef` started a newer release build.

## 2026-12-09 (07:50–08:26 IST) — a picture's caption lines ranked against each other, crutch words

- **Captions (TODO 9, pushed `b7b7d11`):** the writer's own fit score mostly followed the order it wrote its lines in
  (8, 7, 6), a weak way to pick the best line. After the safety judge, one call to the text model now orders a
  picture's lines against each other, best first (HUMOR, 2025: compare captions for the same picture), and names weak
  ones: lines that would fit almost any reaction picture, make no sense, read like a word-for-word translation, or
  describe the picture. Weak lines go while a line it did not call weak is left for the same rating, so a picture
  never loses its only line. The ranker's order replaces the fit score (worn endings still go last), and a source's
  leaning form wins when it is ranked right after the best line. If the ranker fails, the fit order stands. The call
  counts in the daily text budget (`ai_calls.purpose` "rank"); a sticker whose caption won a ranking carries
  `quality_signals.caption_ranked`, and the run log gives each picture's weak count and forms (no caption text). A
  read-only probe of the real writer, judge and ranker on six live pictures (nothing written; 18 Groq text calls the
  worker's daily count does not include): all six were ranked; it called 5 of 17 lines weak, among them both
  two-part jokes that made no sense ("Office ka deadline / SpongeBob se better lagta hai", "Mummy ki daant / Green
  scarf mein style"), and going by the writer's scores the fit rule would have picked another line on 3 of the 6,
  one of them that first joke. The picked general lines were 4 top, 1 bottom and 1 two-part. Tests:
  `tests/test_caption_rank.py` (10), `test_supabase_store.py`; worker 681 passed, 3 skipped; ruff clean. The
  worker README now also describes the three forms from `f2564a1`. Not yet seen on live: the next scheduled run.
- **Crutch words (TODO 9, pushed `be267fd`):** "bhai" was in 10 of the 41 live AI captions of 7 to 9 Dec, "boss" in
  6, and "kya" opened 7; worn endings were already avoided, single words were not. A word in 12% of the last two
  days' general captions (once 15 are known; glue words never count, nor "jab", the situation form's opener) now goes
  to the writer as overused, to use only where a line cannot do without it. The live list is bhai, kya, boss and bas.
  A read-only probe on the same six live pictures (6 writer calls, the judge and ranker stubbed out, nothing
  written): 1 of 22 lines used one of them, against 3 of 22 without the list in the ranker probe half an hour
  earlier; small samples. Tests: `tests/test_crutch_words.py` (3); worker 684 passed, 3 skipped; ruff clean.
- **CI:** the release build for `8b337ed` passed (finished 02:13 UTC, APK and IPA). For `b7b7d11` the Sticker worker
  run passed; its release build was queued.

## 2026-12-09 (07:00–07:50 IST) — captions in three forms, Commons clips by title, the collage's coral sticker

- **Captions (TODO 9, pushed `f2564a1`):** checked the first live runs with two-part jokes: all 10 captioned stickers
  made since `b65c71c` were one line at the bottom, and a read-only probe of the live writer (the stored analysis of
  six live pictures, nothing written) gave 18 of 18 lines that way, none with a setup. The prompt called one line "the
  default". The writer is now asked for three forms, one each: the reply at the bottom, the situation the picture
  reacts to as top text, and a two-part joke. Asked that way, the writer gave 8 bottom, 6 top and 4 two-part lines
  for the same six pictures, and with the final examples 8, 6 and 4 for six other pictures. The writer scores its top
  lines about a point under its best line, so a third of
  sources each lean to the best line, a top line or a two-part joke (by a hash of the source, so a rerun leans the
  same way), and the leaning form wins when it scores at most 1 below. The prompt's top-text example was 7 words, over
  the craft gate's 6; the examples are now "Jab plan cancel ho jaaye" and "Kal se gym pakka / Kal kabhi nahi aata",
  off the "salary" theme the writer kept reusing, and a line that repeats one of the prompt's good examples, whole or
  as one half, is dropped (a probe wrote "Salary aate hi / Ball se door bhago" for a picture of a ball). Moving
  stickers now put a top line above the clip; every one-line caption went under it before. Tests:
  `tests/test_caption_forms.py` (9), `test_two_part.py`; worker 671 passed, 3 skipped; ruff clean. The probes made 30
  text calls to Groq that the worker's daily AI count does not include. Not yet seen on live: the next scheduled
  worker run makes the first stickers this way.
- **Harvest (pushed `c6596a3`):** a Wikimedia Commons clip now needs every search word in its title. All six clips the
  video arm ever brought in (2 to 6 Dec) missed one ("mind blown" found grass and satellite dust "blown" by the wind;
  "cassette tape" a Walkman and a tape-art time-lapse), and the AI rated none of them usable. Test:
  `test_harvest.py::test_a_commons_clip_needs_every_search_word_in_its_title`.
- **App (pushed `8b337ed`):** the welcome collage's coral sticker ("chai pe chalein?") had white words at 2.8:1, under
  the 3:1 even large text needs; they are now dark ink, 6.6:1. Test:
  `ThemeTest.theWelcomeCollagesStickersCarryReadableWords`; jvmTest 214 and Android 62 pass, QA build assembled. Seen
  in the desktop render of the welcome screen (`paper-01-welcome-320dp`). Not on the S24: the welcome screen shows
  only on a first run, and the QA app's data stays as it is.
- **CI:** pushed together as `f2564a1`, `c6596a3` and `8b337ed`: Sticker worker, App and iOS app passed. The release
  build for `8b337ed` started at 01:55 UTC and was still running when this was written (it takes 14 to 19 minutes).

## 2026-12-09 (06:20–06:55 IST) — rank and uses in the admin, watermarks and junk clips, cut-outs never ran live

- **Admin (pushed `c98eac8`):** the sticker panel shows "rank N/30" and, when a sticker has uses, "N uses this
  week" beside the quality pills. Test: `quality.test.ts` "select Discover's rank and the week's uses everywhere
  stickers are loaded"; 261 pass, typecheck, lint and build clean. Seen in demo mode ("rank 29/30", "7 uses this
  week") and on the deployed admin with live data ("rank 29/30" on "Love ka warranty expired"); the Pages and
  Vercel bundles both carry the new pills. CI: Admin web and Pages passed. Then (pushed `1805cd3`) a "Discover rank"
  sort: the stored rank, best first, unranked last. Tests: `stickers.test.ts` "orders by the stored rank, best first
  and unranked last, then newest", `demo.test.ts` "sorts published stickers by Discover's rank, best first"; 263 pass.
- **Worker (pushed `86781d3`), live ranks corrected at 06:35:** text that is only a watermark (now also Flickr's
  "flickr" mark) no longer earns the rank's 10 points for words; a picture used as found counts its own text only
  when it is words (`policy.words_on_picture`). Tests: `test_rank.py::test_a_watermark_is_no_words`,
  `test_policy.py::test_a_watermark_is_no_words_on_the_picture` ("flickr"). On live, a dry run and then the update
  changed exactly 2 of 167 ranks, 14 to 4: an office photo whose only text is "flickr" (published) and the
  TUCIAL.COM baby photo (taken down this morning). A second dry run found nothing left.
- **Worker (pushed `6da8c8a`):** a clip the model scores below 3 is kept with its analysis, not published, like such
  a still (`low_sticker_score`, TODO 3). Until now clips were exempt, on the belief that the model had misjudged the
  four clips it scored 2. It had not: "cassette tape" and "mind blown" were the harvest's search words, and Wikimedia
  matched them to a graffiti time-lapse ("Tape Art"), satellite videos of Sahara dust "blown" over the sea and of
  Canadian smoke, and grass "blown" by the wind. Those four stay parked. Test:
  `test_recipes.py::test_a_clip_the_model_scores_below_three_is_kept_not_published`. `pytest` **661** passed,
  3 skipped; ruff clean.
- **CI:** `a78fc58` (Trending): App, Sticker worker, Supabase schema and iOS passed. Release builds: the last success
  before today was 23:33 UTC on 8 Dec, and each push since cancelled the one before it
  (`concurrency: release-latest`). `c98eac8`'s run passed at 01:03 UTC, so the `latest` release now carries the
  Trending app (APK at 00:44, iPhone build at 01:03).
- **Supabase Security Advisor (rerun 06:25):** 0 errors. The Trending migration adds only an info line (signed-in
  users may run `count_sticker_use`, as designed). The rest is as before: the open admin's always-true policies, 5
  helper functions without a fixed `search_path` (left on purpose, WORKLOG 9 Dec), two extensions in `public`, and
  leaked-password protection off (owner).
- **Found, cut-outs:** no live sticker is a cut-out (98 as found, 39 captioned). The live job installs only the
  `ocr` extra, so `cutout.available()` is false on the runner, and the 61 of 375 pictures the AI asked to cut out
  (all scored 6 to 9, 34 of them 9) became captioned pictures. Turning it on needs `rembg` and its
  isnet-general-use model (about 180 MB, Apache-2.0) on the runner: waiting on the owner (TODO 9).
- **Found, two-part jokes:** none on live yet. The runs since `b65c71c` made 80 stickers, 10 of them captioned,
  none with a setup. 18 of the 36 pictures analysed since then carry a template name, so caption examples have
  started.

## 2026-12-09 (05:55–06:20 IST) — Trending counts, the three small screen items

- **Database (applied to live at 06:00):** migration `20261209000003_discover_trending.sql`. Phones count saves,
  WhatsApp-tray adds and shares of Discover stickers through `count_sticker_use`. Only a hash is kept: the
  moderation secret, the sticker, the caller's address and the day, so one caller counts once per sticker a day and
  nothing links uses across stickers or days. `refresh_sticker_uses()` (service role only) stores each published
  sticker's callers of the last 7 days in `stickers.uses_7d` and deletes rows older than 30 days. `feed_score` adds
  4 points per doubling of `uses_7d`, at most 20. `npm test`: **34** pass, including `Trending counts each caller once
  per sticker a day, keeps no address, and lifts the sticker in Discover`. **Checked on live** with the app's
  publishable key: a save then a share from this PC gave 2 rows and 1 distinct caller, a 64-character hash each; a
  second save the same day added nothing; a wrong kind was refused (400); reading the table and running the refresh
  were refused (401, permission denied). The refresh raised that sticker's `uses_7d` to 1 and `feed_score` from 13 to
  17. The test rows are deleted (the table is empty again, `uses_7d` 0).
- **Worker (pushed `a78fc58`):** a `uses` stage after compose calls the refresh once per run (`pipeline/uses.py`; dry
  runs only record it, offline runs have nothing to count). `pytest`: **654** passed, 3 skipped; ruff clean. Test:
  `test_refresh_sticker_uses_is_one_rpc_that_returns_how_many_changed`, and the local end-to-end run lists the stage.
- **App (pushed `a78fc58`):** saving a Discover sticker new to the library counts `save`, Add to WhatsApp tray counts
  `whatsapp`, and a share that reached the share sheet counts `share` (`DiscoverClient.countUse`, best effort: a
  failure is never shown). What's new says Discover counts these without knowing who. Test:
  `DiscoverSearchTest.aUseIsOneAnonymousCountAndAFailedCountNeverReachesThePerson` (only the sticker and the kind
  are sent). `:shared:jvmTest` **213**, `:androidApp:testDebugUnitTest` **62**, 0 failures; `:androidApp:assembleQa`
  builds.
- **App (pushed `5f066d8`), the review's three P3 items:** a pack page shows its name once (the bar takes it over
  after the header scrolls away, as on Discover's pack page); the Private vault switch keeps one paragraph, the second
  behind "More about the vault"; "Weekly digest" is hidden until digests are sent, and Notifications says "None are
  sent yet". Tests: `SettingsDeepLinkWhatsNewTest`, `UiSnapshotTest` (the pack name shows once, no digest switch, the
  link opens the text without the vault dialog). Seen on the S24 at 06:00: the link and the text under it, the vault
  switch still off, Notifications with What's new only.

## 2026-12-09 (05:25–05:55 IST) — Discover sorted best first, two child stickers taken back, the CI flake fixed

- **Database (applied to live at 05:40):** migration `20261209000002_discover_rank.sql` adds `stickers.rank` and
  appends `feed_score` to `discover_stickers`: the rank plus a freshness bonus that falls from 10 to 0 over ten days.
  Its backfill ranked all 167 live stickers from their analyses. `npm test` in backend/supabase/test: **33** pass,
  including `Discover ranks stickers: words and the AI pick first, newer first among equals`. Read back from live
  through PostgREST: the first 12 general stickers by `feed_score` are all captioned (scores 38 and 39); the photos
  the AI skipped that went out as found now sit at places 101 to 120 of 132.
- **Worker (pushed `106a194`, `1f200a8`):** each new sticker gets its rank (`pipeline/rank.py`, 0 to 30: 10 for words
  on it, 10 when the AI chose the picture, plus the AI's 0 to 10 sticker score). A likely child under an
  adult-content label ("Parental Advisory: Explicit Content", "adults only", NSFW) is rejected as `minor_unsafe`, and
  in a caption as `minor_adult_caption`; a watermark (web address, @handle, ©, stock-photo name) no longer counts as
  words for the private-child rule. `pytest`: **653** passed, 3 skipped; ruff clean. Tests: `tests/test_rank.py`,
  `test_each_sticker_carries_its_discover_rank`, `test_a_child_is_never_shown_under_an_adult_content_label`,
  `test_the_same_label_on_an_adults_picture_is_left_alone`, `test_a_watermark_is_no_words_on_the_picture`,
  `test_a_watermark_does_not_make_a_child_photo_a_meme`.
- **App (pushed `106a194`, `10dcbd8`):** Discover's sticker feed sorts by `feed_score`, then date, then id
  (`STICKER_FEED_ORDER`; `DiscoverSearchTest.feedAndPacksSendStillOrMovingAsAKindFilter` checks it). The App
  workflow failed on `9d82180` in `FeedPagerTest.refreshReplacesItemsAndIgnoresAStalePage`: the test raced on a busy
  runner, and now waits until the old page is really being fetched. `:shared:jvmTest` **212**,
  `:androidApp:testDebugUnitTest` **62**, 0 failures; `:androidApp:assembleQa` builds. Seen on the S24 at 05:43:
  Discover → Stickers → All opens on captioned memes ("Love ka warranty expired", "Mummy ki warning, bhai",
  "Rainbow vibes, boss!") instead of uncaptioned photos.
- **Worker runs 23:29–23:54 UTC (the scheduled run and four it chained itself with `gh workflow run`):** 65 stickers,
  all published. The 4 queued child photos were parked as `private_child_photo`, and the draft packs no longer hold
  the five child stickers taken back at 04:50. Two more child stickers had gone out and are taken back (published →
  rejected; the `review_note` says how to undo it): `88dc6c06`, a likely minor under a "Parental Advisory" label, from
  the published pack "Shocked Hai Dost" (now version 19, 14 stickers), and `27983309`, a stranger's crying baby
  before and after retouching whose only text was a watermark, from a draft pack.

## 2026-12-09 (05:00–05:15 IST) — violet only for AI, Discover's All chip, the child rule on the live queue, Supabase advisors

- **App (pushed `32cd096`):** the Create screen's Video / GIF tile and My stickers' Tidy card no longer use the AI
  violet (neither uses AI): the tile takes the ink colour beside the volt Photo tile, the card is a plain surface
  card. **App (pushed `9d82180`):** Discover's first category chip says **All** instead of "Trending", since nothing
  is counted to rank by; `DiscoverFlowTest` checks the label and picks the Type menu's own All inside its popup.
  `:shared:jvmTest` **212**, `:androidApp:testDebugUnitTest` **62**, 0 failures; `:androidApp:assembleQa` builds.
  Seen on the S24 at 05:02: All leads the chip row, the Video / GIF tile is off-white with dark text in the dark
  theme, the Tidy card is a dark plain card, and the five child photos are gone from Discover.
- **Worker rule on the live queue (read-only):** the planner as pushed in `9b457f6`, run over the stored analyses
  of the 43 queued pictures, parks exactly 4 as `private_child_photo`: a toddler in sunglasses giving a thumbs up
  (Pinterest; the AI would have used it as it is), a vintage photo grid of a crying baby, two students the AI marks
  as possibly under 18, and a man with a child on his shoulder. The other 39 keep their recipes. GitHub "Sticker
  worker" passed on `9b457f6`.
- **Supabase advisors (dashboard, read only):** Security shows 0 errors and 28 warnings. 9 are the open-admin demo
  policies ("RLS Policy Always True" on settings, protected_people, source_images, trends, stickers, packs,
  pack_items, reports and takedowns), which is the open owner item at the top of TODO. 11 are SECURITY DEFINER
  functions the API roles may call; checked in the migrations: `report_content` is public on purpose, `take_down` and
  `restore_hidden` refuse anyone but an admin or the service role, `is_admin` is needed by the read policies, and
  the two trigger functions can only run as triggers. 5 helper functions have no fixed `search_path` (none is
  SECURITY DEFINER, and the API roles cannot create objects), 2 extensions sit in `public`, and leaked-password
  protection is off (an Auth setting: owner). Performance shows 0 errors and 6 warnings, all overlapping permissive
  policies on stickers, packs and pack_items, mostly from the same demo policies. Nothing changed.
- **Discover's first screen:** with the label fixed, the order still is newest first, so run 152's 11 uncaptioned
  photos fill the first three rows and the captioned stickers start on the fourth (S24 screenshot, 05:02).

## 2026-12-09 (04:25–05:00 IST) — Type chip, pack Select, worker run 152, strangers' children taken back

- **App (pushed `eb7dc75`):** Discover's still or moving filter is one **Type** chip beside Packs | Stickers, so the
  controls take one row less (TODO 15). Its menu lists All, Still and Moving and marks the current one; TalkBack
  reads "Sticker type: Moving". `DiscoverFlowTest` opens the menu and picks Moving. Seen on the S24 before the push.
- **App (pushed `14b1b26`):** the pack page has a visible **Select** next to its hint (picking was hold-only). With
  nothing picked the bar says "Tap stickers" and its actions wait; Cover and Remove end the selection.
  `UiSnapshotTest.aTapOpensAStickerAHoldSharesItAndSelectingStillWorks` covers it. `:shared:jvmTest` **212**,
  `:androidApp:testDebugUnitTest` **62**, 0 failures; `:androidApp:assembleQa` builds. Seen on the S24 before the
  push.
- **CI:** "App" passed on `1bdf3ef` (pushed together with `a311044`), `eb7dc75` and `14b1b26`; "iOS app" passed on
  `14b1b26`. The iOS and Release runs of `1bdf3ef`, `eb7dc75` and `14b1b26` were cancelled when the next push
  replaced them.
- **Worker run 152** (started by hand at 04:32 on `eb7dc75`): all seven stages finished. The harvest found nothing
  new (it stepped back to motion only). Create published 15 and turned 5 down (animals, which are switched off).
  Compose took 19 rejected stickers out of draft packs (the Modina sticker is in no pack now), made 17 drafts,
  updated 17 and published none. All 15 were pictures the AI had skipped, back in the queue since TODO 3 and
  published as found, so no captions came out of this run and two-part captions are still unseen on live.
- **Live, taken back (reversible):** 4 of the 15 showed strangers' children (two Openverse dance photos, an Openverse
  portrait, a Pinterest photo of a teenager), and an Openverse baby photo from an earlier run had gone out unchanged
  the same way. All 5 are set to rejected with a review note that says how to undo it. They sat only in draft packs,
  never public. The other 11 stay, as TODO 3 asks: 5 photos of private adults (two group selfies, a crowd, two
  portraits), 5 objects and scenes (two rangolis, two cassettes, a rock) and an edited photo of the Prime Minister.
- **Worker (pushed `9b457f6`):** a plain photo of a private child (a real person, likely a minor, not a public
  figure, no words, no known template) is never published unchanged, whether the AI said skip or direct. Create
  parks it as `private_child_photo` with its analysis kept. Drawings, memes, templates and captioned stickers are not
  affected (CONTENT_POLICY, Collected images). New tests in `test_recipes.py` and
  `test_create.py::test_a_plain_photo_of_a_private_child_is_kept_and_not_published`; **632 passed, 3 skipped**;
  ruff clean.
- **Queue:** 43 analysed pictures wait for create. 4 are plain photos of private children (parked from the next run
  by the rule above); 13 are plain photos of private adults from Openverse and Wikimedia, which go out as found
  unless the owner says otherwise (TODO 3).

## 2026-12-09 (03:55–04:40 IST) — phone checks, screen review fixes, politics field, editor drafts kept

- **Phone (S24, QA build):** TODO 5, 6 and 8 checked. A tap on a sticker opened it and a hold opened Android's share
  sheet (closed without picking an app); the WhatsApp tab's "Remove a pack from WhatsApp" opens with its three
  steps; Select in My stickers picked stickers, but the bar cut its count to "2 selec…" on the S24's 384 dp.
- **App (pushed `21224cd`):** the selection count is the tiles' check mark and the number; TalkBack says "2
  selected" and hears it change. `:shared:jvmTest` 210, `:androidApp:testDebugUnitTest` 62, 0 failures;
  `:androidApp:assembleQa` builds. GitHub "App" passed on `d5d5415`, which includes it.
- **App (pushed `a311044`):** screen review fixes (TODO 15): round icon badges for moving and saved stickers
  (`TileBadgesTest`), no grey boxes after a small pack's stickers, readable text on the violet and the 18+ chip in
  the 18+ magenta (`ThemeTest.violetAndMagentaCarryReadableTextInBothThemes`: 4.5:1 or more in both themes).
  `:shared:jvmTest` **212, 0 failures**, `:androidApp:testDebugUnitTest` **62, 0 failures**,
  `:androidApp:assembleQa` builds. Seen on the S24 at 04:22: the badges in My stickers, pack strips of 3 without
  empty boxes, the magenta 18+ chip, "Video / GIF" in dark violet, and the selection bar showing "2" in full.
- **Worker (pushed `d19b990`):** a series draft whose key an editor typed in the admin (for example `office-pain`)
  is never emptied or archived; only the worker's own keys are sorted again. New test
  `test_a_series_draft_an_editor_named_is_never_emptied_or_archived`; **620 passed, 3 skipped**; ruff clean; GitHub
  "Sticker worker" passed.
- **Worker (pushed `d5d5415`):** the analysis schema lists `politics`. Strict JSON output only returns listed fields,
  so the model's answer never arrived and every picture read as non-political; the "Never" politics setting gets it
  now. **620 passed, 3 skipped**; ruff clean; GitHub "Sticker worker" passed.
- **Admin (pushed `99b6783`):** only series drafts show "N of 12"; bulk take down skips stickers already down, asks
  first above 25 and keeps only the failed ones picked; a pack take down says its stickers stay; Packs has a third
  tab, Archived and down. `npm test` **260 pass** (26 files); typecheck and lint clean; GitHub "Admin web" and
  "Pages" passed on `d19b990`.
- **Live:** sticker `6f95c827` ("Modina Begam", a real politician edited into a hijab as the joke) is set to
  rejected under content policy rule 4 (religious abuse); its review note says how to undo it. Read back later: still
  rejected, and still in the never-public draft pack `3b8cf960` (savage) until the next compose run takes it out.
  Two political memes stay published, since the owner allows politics.
- **CI:** `b252e2c`: App, iOS app and worker passed. `d19b990`: Admin web, worker and Pages passed. `d5d5415`: App,
  iOS app, worker and Release builds passed.
- **Worker runs:** none on live since 21:02–21:09 UTC on 8 Dec (GitHub starts the half-hourly schedule only a few
  times a day), so themes, two-part captions, the score guard and the politics field have not run on live yet.

## 2026-12-09 (03:25–03:55 IST) — weekly recap on Home, two-part captions, template examples, scores 0 to 2 kept

- **App (pushed `e0a22da`):** Home shows "Your sticker week" once a week: stickers used and saved, and the four most
  used (tap opens, hold shares). `:shared:jvmTest` **210, 0 failures** (new: `WeeklyRecapTest` 7,
  `LibraryTest.aWeekCountsUsedAndSavedStickersAndListsTheMostUsed`,
  `UiSnapshotTest.homeShowsYourStickerWeekAndItsXClosesItUntilNextWeek`), `:androidApp:testDebugUnitTest` **62, 0
  failures**, `:androidApp:assembleQa` builds. Not looked at on the phone.
- **Worker (pushed `b65c71c`):** two-part jokes (setup at the top, punchline at the bottom, stored as "setup /
  punchline") and 3 to 5 caption examples from our own published stickers on the same meme template. Worker tests
  **617 passed, 3 skipped** (new: `tests/test_two_part.py` 28, `tests/test_references.py` 28); ruff clean; GitHub
  "Sticker worker" passed on `b65c71c`. Only tested with the fake AI: how the live model uses `setup` and the
  examples shows in the next runs (`quality_signals.caption_parts`).
- **Worker (pushed `b252e2c`):** a still the model scores 0 to 2 gets no recipe and is parked with
  `low_sticker_score`, its analysis kept, which is what TODO 3 already promised. **619 passed, 3 skipped**; ruff clean.
- **CI:** on `f29a3b2` App, iOS app and Release builds passed, so the iOS test fix works. Runs for `b252e2c` were
  queued at 03:49.

## 2026-12-09 (02:55–03:50 IST) — packs fill by theme, moving welcome collage, admin README

- **Packs (worker, pushed `9111773`):** each published sticker now has one theme, its situation, else one of ten
  feelings (shocked, savage, unimpressed, confused, chaos, sad, angry, happy, gyaan, nostalgia), else its category,
  and joins that theme's building pack. Worker tests **616 passed, 3 skipped** (`tests/test_packs.py` 41,
  `test_grouping.py` 20, `test_gaps.py` 8); ruff clean. New tests: free topic and mood words never open packs of
  their own; mood words fold into a few feelings; a situation beats a feeling; a template or a famous face no longer
  pulls a sticker out of its theme; old mood and topic drafts are archived and their stickers sorted again; drafts
  that never went public follow today's themes while a pack that was public once keeps its stickers.
- **Dry run on live** (read only, 03:40): the next compose run takes 18 rejected stickers out of packs, archives 40
  drafts filed under mood or topic words (empty, nothing deleted), sorts 49 stickers again and leaves 22 building
  packs: savage 11, office 7, shocked 7, then 4 or fewer. Before: 48 drafts, the largest 6. No pack is public yet;
  savage goes public at 12.
- **App (pushed `f6d1d28`):** the welcome collage sways; `:shared:jvmTest` **201, 0 failures**,
  `:androidApp:testDebugUnitTest` **62, 0 failures**, `:androidApp:assembleQa` builds. Not looked at on the phone.
- **Admin README** (pushed `4d4a948`) describes the panel as it is now (no review rounds, auto-hide at 3 reports,
  Collect, Building packs, every Settings card). Text only.

## 2026-12-09 (02:25–02:50 IST) — pushed, re-queue applied, one worker run, 18 non-stickers taken back out

- **Pushed** `0dbaffd` (worker, backend, app, docs). GitHub Actions on that commit: App, Sticker worker (tests),
  Supabase schema, Admin web, Pages and Storefront passed; Release builds and iOS were still queued.
- **Live re-queue** (`live_apply_no_review.py --apply`, 02:27): settings `moderation.auto_hide_reports` 3,
  `publish_policy.politics` "publish", `packs` publish at 12, max 15; 93 AI-skipped pictures back to `analyzed`, 167
  parked pictures back to `new`.
- **Worker run** #145 (dispatched with `chain` 4, 02:28 to 02:37) passed and started follow-up run #146 by itself, so
  the follow-up chain works. #145 published 19 stickers: 18 came from HandNavigate's test collections of 6 to 8 Nov
  (a Lonely Planet travel board, "food photography", "architecture photography"), scored 2 or 3 of 10 by the AI:
  travel-blog graphics with the blog's own branding ("AUTUMN IN HOKKAIDO, JAPAN TRAVEL DUDES", "DANFLYING.COM DAY
  TRIPS FROM GRAZ IN STYRIA"), food and building photos. #146 was cancelled at 02:40 before it published anything.
- **Taken back out (02:45)** with `live_repark.py --apply` (scratch script, dry run first): those 18 stickers are
  `rejected` with a `review_note` saying why (set them back to `published` to undo); 181 not-yet-used pictures from
  the six test collections (travel board; architecture, wildlife, nature, digital art and food photography) are
  parked again (`parked:generic_topic`), and 22 queued pictures the AI scored 0 to 2 ("not a sticker": a knitted
  cardigan, a line graph, a box camera) are back to `low_sticker_score`. Every picture stays stored. Live after:
  65 published stickers, 57 analysed pictures scored 3 or more still queued (they become plain stickers, as asked),
  48 building packs (5 now empty).
- **App tests (02:55):** `:shared:jvmTest` **201 tests, 0 failures** (was 194); `:androidApp:testDebugUnitTest` **62,
  0 failures**; `:androidApp:assembleQa` builds. New: `UiSnapshotTest.homeShowsEightStickersInItsFirstScreen` (Home's
  first screen shows 8 stickers, two rows of four, all on screen at 360 x 700 dp); `ForYouTest` (5: picked moods
  first, then words on at least 2 recently sent stickers, most often first and ties to the most recent; filler and
  number-only words left out; the row takes turns between words, skips stickers already saved or deleted, shows each
  once, 18+ only after opting in); `UiSnapshotTest.forYouShowsDiscoverStickersForThePickedMoodsAndSaysWhichWords`
  (with "chai" picked on the first-run page, Home asks Discover's search for "chai" and shows "For you", "Based on
  chai" and both stickers). Home's labels still fit at font scale 1.3 with the shorter words
  (`homeLabelsAreNotCutOffAtLargeFontSizes`). Not checked on the phone yet.

## 2026-12-09 (00:40–02:20 IST) — the owner's 15 points (docs/TODO.md): first batch

- **App tests:** `:shared:jvmTest` **194 tests, 0 failures** (was 186 before this batch); `:androidApp:testDebugUnitTest` **62 tests, 0
  failures**; `:androidApp:assembleQa` builds. New: `DragSelectTest` (3: a drag picks the run between its start and
  the finger in either direction and keeps earlier picks; dragging back gives stickers up; edge scrolling speeds up
  toward the edge and is capped), `LibraryTest` +3 (merging keeps the first pack, its own stickers first, each
  sticker once, renames it, turns 18+ when an 18+ sticker joins, stops Discover updates, deletes the other packs
  and no sticker; merging refuses still with moving, vault with library, and more than 30 together, changing
  nothing; deleting several packs keeps every sticker), `UiSnapshotTest.packsCanBePickedThenMergedOrDeleted` (a hold
  starts picking, a tap picks, Merge names the result, Delete asks and keeps the stickers),
  `OnboardingTest` (3), `StickerGesturesTest`, `PlainAppTextTest`. While selecting, a sticker tile offers no long
  press of its own: the grid's drag-select takes the hold (`UiSnapshotTest.aTapOpensAStickerAHoldSharesItAndSelectingStillWorks`).
  `UiSnapshotTest.homeCardsCloseAndComeBackAndTheWhatsAppTabSaysHowToRemoveAPack`: Home's mood chips are at least
  44 dp tall; Find a reply closes with its X and stays closed (the pref is stored); Settings → Appearance → Home cards
  brings it back; the WhatsApp tab's "Remove a pack from WhatsApp" opens to its three steps.
- **Worker tests:** `.venv\Scripts\python.exe -m pytest -o addopts=""` **553 passed, 3 skipped** (was 520); `ruff check .` clean. New: no drafts or
  held stickers from any run while the hard rules still reject (`test_create.py`, `test_policy.py`), building packs
  public at 12, full at 15, Vol 2 at 16, weekly release (`test_packs.py`, 37), the writer's `place` reaches the
  layout (`test_the_writers_place_for_a_line_reaches_the_layout`), a setup line goes above a cut-out
  (`test_render.py`).
- **Database tests:** `backend/supabase/test` `node --test` **32 passed**, including the new migration
  `20261209000001_three_reports_hide.sql`: 3 distinct reporters hide by default, content already reported 3 times is
  hidden when it applies, a number an admin chose (4) is kept, and no setting means 3.
- **Live (02:00 IST):** that migration applied with `python -m stickerworker migrate`; `migrate --dry-run` now lists
  nothing. Live already stored `auto_hide_reports: 3` and had 0 reports, so nothing was hidden.
- **Admin:** `npx tsc -b` clean, `npx vitest run` **248 passed** (26 files), `npx oxlint --deny-warnings` clean.
- **Not checked on the phone:** multi-select and merge, drag-select, the first-run page, the 18+ switch, the Stack
  launcher icon, the new sheet icons, the Home card X, the bigger mood chips and the WhatsApp tab's remove steps.

## 2026-12-09 (23:15 on 8 Dec – 00:40 IST) — politics hold, worn endings, tidy imported packs, text stickers, Looks

- **Worker tests:** `.venv\Scripts\python.exe -m pytest -o addopts=""` — **520 passed, 3 skipped** (was 505). New in
  `tests/test_policy.py`: politics is held for review by default, also when no face is recognised (an empty public
  figure with the analysis' `politics` flag, or an "Election ke baad ka scene" caption); everyday words ("modified
  plan", "Shah Rukh ka swag", "didi no 1", "aap kaise ho", "commodity") are not politics; Publish and Never modes and
  the caption block; a bad setting falls back to review. `tests/test_normalize.py`: the `politics` flag parses and older
  analyses read as false. `tests/test_recipes.py`: caption endings used twice or more are counted across categories,
  go last and reach the caption writer's prompt as `avoid_endings`.
- **Live check (read-only):** the two published stickers flagged as political on 8 Dec (`007a08bb…` "clockk itttt
  🕒🕒", `6f95c827…` "Modina Begam 🧕", both `direct` from Pinterest) are caught by the new `politics_signal`. They are
  still published; nothing live was changed.
- **Admin:** Settings → Publishing has **Politics** (Publish / Review first / Never; Review first when unset).
  `npx tsc -b` clean, `npx vitest run` **235 passed** (24 files), `npx oxlint --deny-warnings` clean.
- **App tests:** `:shared:jvmTest` **176 tests, 0 failures** (new: `PackTidyTest` 4, built from the S24's own pack
  names; `LibraryTest` +1 — tidying folds repeated imports, removes no sticker and leaves a pack in WhatsApp and the
  user's own packs alone; `AutoTagsTest` +1 — misread text names nothing); `:androidApp:testDebugUnitTest` **62 tests, 0
  failures** (new: `LooksTest` 4).
- **Tidy, on a copy of the phone's library** (pulled from the QA app): 60 packs → 53, 24 renamed, 7 folded into
  others, 983 stickers before and after; planning again finds nothing to do. **On the phone** Mine → Packs shows
  "Tidy your imported packs — Clean 17 pack names and fold 6 repeated packs into full ones." (the library had changed
  since the copy). **Tidy packs was not pressed on the phone**; that is left to the owner.
- **Phone, text stickers:** + → Text sticker. "Chai pe chalein?" with Sunburst saved at 512², 27 KB, exactly 16 px
  clear on every side; a long line with no backdrop saved at 512², 21 KB, clear 46/61/44/56 px. The Looks strip draws
  the typed line in every look. Both test stickers and their pack were deleted again.
- **Phone, a pack file coming in:** a `.wastickers` without `manifest.json` (Sticker Maker style) whose stickers were
  all in the library now makes the pack ("Done: 0 added · 3 already in library · 1 pack"); before, stickers already
  in the library were left out of it. The test pack was deleted again.
- **Phone, a pack going out:** Share pack offers "Saved stickers.wastickers" to WhatsApp, StickerDock and other apps
  (no target was chosen). The owner's Saved stickers pack shows "In every WhatsApp ✓".
- **Phone, photo creator Looks** (00:22 build, a drawn test face, deleted afterwards): the strip draws every look
  with the photo; with Remove background on, Sunburst and On fire draw the sunburst behind the cut-out, Meme puts
  "Bas kar pagle" on top, and the chosen look is outlined. A stale strip now stops between looks instead of finishing.
- **Live setting (00:36 IST, owner request):** `moderation.auto_hide_reports` 5 → 3: three different reporters now
  hide a sticker or pack from everyone (the database trigger reads this row).
- **Not checked on the phone:** the tidy itself, AutoTags v3's background re-read (garbled Indic readings dropped),
  the keyboard's Aa mode.

## 2026-12-08 (22:00–23:10 IST) — other sticker apps' packs, name cleanup, creator templates, keyboard fonts

- **App tests:** `:shared:jvmTest` **170 tests, 0 failures** (new: `PackNamesTest` 2, `FileLabelsTest` 2,
  `FancyTextTest` 3, `LibraryTest` +2 — Sticker.ly spellings merge into one pack; a pack from another app comes in
  once and then only grows); `:androidApp:testDebugUnitTest` **58 tests, 0 failures**. `:androidApp:assembleQa`
  builds; installed on the S24 at 23:05.
- **Phone, other apps' packs:** the QA build holds `com.whatsapp.sticker.READ` (granted=true) and reaches Sticker.ly's
  provider, which answers no app but WhatsApp ("Sticker.ly lists no packs (no answer)" in the event log); the Add sheet
  therefore shows no "Packs in your other sticker apps" row on this phone. Importing from an app that answers is
  covered by `LibraryTest` only, not by a phone check.
- **Phone, labels:** Mine reads "Moving sticker" where it read hash file names before.
- **Phone, photo creator:** Backdrop, Stamp and Caption style rows show and change the preview (Sunburst + 🔥 + Meme
  yellow; Night + 🔥 + Label). A saved Night + Label sticker is 512², 18 KB, with exactly 16 px clear on every side
  (deleted again afterwards).
- **Not checked on the phone:** the keyboard's Aa fonts mode.

## 2026-12-08 (05:30–06:15 IST) — the builders' work on the S24; margins, error log, tile retry, pack namer

- **App tests:** `:shared:jvmTest` **161 tests, 0 failures** (new: `AppLogTest` 3, `StickerTileRetryTest` 1, plus the
  builders' `DiscoverSearchTest` 25, `DiscoverUiTest` 6, `DiscoverFlowTest` 6, `SavedTrayTest` 8,
  `LibraryTypoSearchTest` 8); `:androidApp:testDebugUnitTest` **58 tests, 0 failures** (new: 3 placement tests in
  `VideoStickerMathTest`, plus `TrimMathTest` 13, `StickerPlacementTest` 7, `LeaveRuleTest` 4, `ImportListTest` 5).
  `:androidApp:assembleQa` builds; installed on the S24 at 06:05.
- **Worker tests:** **505 passed, 3 skipped** (new: the pack namer accepts one template with many jokes; a one-sticker
  group waits for a second member before the namer is asked).
- **Phone, Discover (QA build):** a typo search ("drma") finds both "drama" stickers, with counts on the tabs; the
  Moving filter on it gives "No stickers for … yet." with Clear filters, moods and the newest stickers; recent
  searches list with remove and Clear all; the keyboard's search key closes the keyboard; an empty pack list opens on
  Stickers. Long-press opens the sticker page: source credit with Open, tags, More like this, Send and Save; a tag
  chip runs that search ("cat": 6).
- **Phone, Mine → ★ Saved:** one saved sticker says "a WhatsApp pack needs 3, so save 2 more"; three show "Goes to
  WhatsApp: 3 still stickers." and the green Add to WhatsApp button (not pressed). The extra stars were removed again.
- **Phone, video creator** (portrait and landscape): filmstrip, "0.0–2.0 s · 2.0 s" readout, ±0.1 s buttons, "Stickers
  play without sound.", "Leave without saving?" after a change (an untouched creator closes at once). Saved stickers:
  2.2 s, 22 frames × 100 ms, 145 KB, 512², looping. **Since the 06:05 build the picture keeps 16 px top and bottom on
  every frame** (measured: 2.0 s, 20 frames, 117 KB; before, it touched both edges).
- **Phone, photo creator:** background removal with white outline; the leave dialog; the saved sticker is 512², 17 KB,
  with its picture exactly 16 px from every edge.
- **Phone, share:** a Home sticker opens the system share sheet; backing out leaves "On repeat" unchanged, also after a
  restart (defect 14, cancel path). Choosing a target was not tried (the sheet offers contacts).
- **Phone, light theme:** Home, Mine and the video creator (dark status-bar icons) read correctly; set back to Match
  phone. **Empty pack covers** now say "Empty" (06:05 build).
- **Not reproduced:** the first Discover open (05:30) failed on both tabs after about 20 s and a later search (05:52)
  returned the older function's answer: both are the phone's mobile connection (the same calls answer in
  250–750 ms from the PC, and the shared code returns the right rows on the JVM). Such failures are now written to
  the event log (below).
- **Live pass from this PC (05:58 IST):** 7 queued, 6 analyzed, 5 published, 2 rejected; compose created 3 packs (drafts).
  With the clarified namer, a compose-only run formed 3 more groups' packs; 7 groups stay refused (five have a single
  sticker, the rest mix unrelated jokes). Catalogue: 55 published, no pack at 8 yet.

## 2026-12-08 (later) — worker: pack gaps, empty cards, bare templates; live checks

- **Worker tests:** `.venv\Scripts\python.exe -m pytest -o addopts=""` — **503 passed, 3 skipped** (was 484). New:
  `tests/test_gaps.py` (8), `tests/test_empty_and_templates.py` (7), PIB off by default and HTML pages reported as
  "not a feed" (`tests/test_trends.py`, 10 pass), one slower retry for a provider timeout (`tests/test_source_search.py`).
- **Discover functions live:** `20261208000001_discover_search_related.sql` applied with `python -m stickerworker
  migrate` (`--dry-run` afterwards lists nothing). Adds `search_stickers_v2` (category, kind, offset, one-typo
  tolerance), `search_packs`, `related_packs`, `related_stickers` and `pack_previews` (with `include_adult`); read-only,
  each filters published and 18+ itself. Database suite (`backend/supabase/test`, `npm test`): **31 of 31 pass** (17 new
  in `discover.test.mjs`). Through the public API with the app's key (`tools/discover_smoke.py`): all five answer,
  no 18+ row for a general caller, "drma" finds "drama", an 81-character query returns nothing.
- **Second live pass from this PC (04:35 IST):** harvest used 1 pack-gap search and 2 18+ searches, create
  published 5 and rejected 2, compose added 7 to series; still no pack at 8. Catalogue: 50 published (3 18+).
- **Empty cards are rejected** (`imaging/metrics.py` `is_empty_card`, used by `imaging/validate.py` → problem
  `empty_card`). Run over every published and draft sticker on the live project (49): it flags exactly the two broken
  ones (a crop of a blank template panel, an unfilled "Marked Safe From ___ Today"); both were set to `held` and
  left Discover. A sparse line drawing on white is not flagged (test).
- **Blank Imgflip templates are caption-only** (`recipes.plan_recipes(template=…)`, `create.is_template`): a template
  with no text is never published bare; if no caption fits it makes no sticker. Templates that already carry text
  keep it (test).
- **Pack gaps** (`pipeline/gaps.py`): learned searches now lead with the topic groups nearest to `packs.series_min`;
  harvest gives them up to 2 arms per run (`arms_gap` in the run summary). Not yet observed in a live run.
- **Live pass from this PC:** trends → compose ran clean: 5 stickers published, 6 groups started, no pack published
  (none at 8 yet). Imgur inert (no client id), Openverse timed out twice, PIB feed rejects DTDs.
- **Public API smoke test** (`tools/discover_smoke.py`, read-only, publishable key): feed, pack list, pack stickers,
  search, blank and hostile search, and a WebP download all pass; no adult row in general results. **Fails:** the
  publishable key can read drafts, sources, settings, runs and pack items, because the open-admin demo policies
  (`backend/supabase/demo/open_admin.sql`) are live; with them it can also write and delete content.
  `backend/supabase/demo/close_admin.sql` reverses them (not applied: owner decision).
- **Phone (QA build of 01:40):** fixes 1, 2, 5, 6, 7, 8–9 from 8 Dec re-checked on the S24 and pass (WORKLOG).
- **HandNavigate:** `stickerdock-topic-yield` committed (58c2ea1) and pushed; its suite 47 tests OK (2 skipped).
  `funny_animals` disabled and both daily jobs re-enabled in the live tables. The VM still runs the old code.

## 2026-12-08 — live project: migrations applied, worker unblocked

Run from this PC against the live Supabase project (details:
[REQUIREMENTS_2026-12-08_collection-18plus-video.md](REQUIREMENTS_2026-12-08_collection-18plus-video.md) §2).

- **Migrations:** `python -m stickerworker migrate` applied `20261203000002_clip_review_and_no_animals`,
  `20261203000003_topic_packs` and `20261204000001_community_moderation`; `migrate --dry-run` afterwards lists
  nothing pending. Checked in the database: `stickers_status_check` allows `hidden`; `hidden_reason`, `hidden_at`,
  `stickers.topic` and `reports.reporter` exist; `restore_hidden`, `hidden_republished` and `clear_hidden_marks`
  exist; `settings.moderation.auto_hide_reports = 5`; `settings.recipes.clip_review = "auto"`.
- **Worker:** every GitHub run since 4 Dec ended in failure because `stickers.topic` was missing (create could not
  insert, compose crashed). After the migration, `run --stage create` from this PC published **12 stickers** (2
  drafts) from 14 waiting sources, and `run --stage compose` completed (4 series started, none at 8 yet). The
  public API returns the published stickers with the publishable key.
- **Not checked:** a scheduled GitHub run after the fix (none had fired yet when this was written).

### Same day — learning what to collect, 18+ lane, phone review, app fixes

- **Worker tests:** `.venv\Scripts\python.exe -m pytest -o addopts=""` — **484 passed, 3 skipped** (was 398), re-run
  after the change. New: `tests/test_taste.py`, `tests/test_plan.py`, and additions to harvest, prescreen, recipes
  and create tests. `policy.py` and `lexicon.py` have no diff.
- **Worker on live data:** `run --stage plan --dry-run` and `--stage harvest --dry-run` show the learned and 18+
  searches and the dropped trends (REQUIREMENTS 2026-12-08 §3.2). A real pass (harvest → prescreen → analyze →
  create → compose) and a 24-source HandNavigate trial ran from this PC: the catalogue now holds **42 published
  stickers (40 general, 2 18+)**, 2 drafts and 14 draft packs. The two 18+ stickers were viewed.
- **HandNavigate (other repo, branch `stickerdock-topic-yield`, uncommitted):** windows-agent suite 47 tests pass;
  its new yield query ran read-only against the live database and returned the weights in REQUIREMENTS §3.1.
- **Phone (S24):** second Sticker.ly tour ([stickerly-live-tour.md §6](research/stickerly-live-tour.md)) and a
  re-test of the QA app: 21 defects listed in REQUIREMENTS §7. A 3 s test video became a 512×512 animated WebP
  (20 frames × 100 ms, 168 KB); the photo creator removed a background in about 1 s; the age gate turns on and off.
- **App fixes for defects 1–10 and 15:** `:androidApp:assembleQa` builds and the new APK is installed on the phone
  (screen off, locked). `:androidApp:testDebugUnitTest` — 24 pass. `:shared:jvmTest` — 94 run, 93 pass.
  **Not re-checked on screen** — the phone was in the owner's hands, then locked.
- **Still failing:** `UiSnapshotTest.replyScreenshotReview…` failed in all three full runs on 7–8 Dec (Home never
  shows "Just added" within 30 s). The saved tree shows Home with a zero-height row where the sticker strip or the
  start card should be. It fails the same way with and without today's changes; cause not found.

## 2026-12-07 — export and add checked on the S24; tile and sheet fixes

QA build (`:androidApp:assembleQa`, R8) installed as `app.stickerdock.qa` on the S24 over USB; the CI-signed dev
build was left alone.

- **Device check, export and add (screenshots + pulled files):**
  - Picking 8 pictures imports 8 stickers and makes a pack; the pack page shows all 8.
  - Add to WhatsApp opens WhatsApp's own add sheet listing the 8 stickers (cancelled there; nothing was added).
  - Save pack file: the pulled `.wastickers` is a valid zip of 12 entries (title.txt, author.txt, tray.png, 8 WebPs,
    manifest.json). The test file was deleted from Downloads afterwards.
  - Gallery: `Pictures/StickerDock/…png` is a 512×512 RGBA PNG. Share as image hands the chooser `image/png`.
  - Discover shows its empty state; `packs` and `stickers` on the live API return HTTP 200 with `[]`.
- **Device check, today's fixes:** pack grid without buttons over the stickers, header reads "Not in WhatsApp
  yet"; long-press opens the sticker sheet fully above the navigation bar with Save / Share / Gallery / Pack /
  Delete and the edit fields folded; Save there puts a ★ badge on the tile; a dismissed import banner stays gone
  after leaving and returning to My stickers.
- **Not checked on the phone:** "My pictures · 7 Dec" naming and the "1 pack" wording need a fresh import; the
  add-result snackbar with Try again needs a confirmed add in WhatsApp, which we don't do on the owner's phone.
- **Shared tests:** `./gradlew :shared:jvmTest` — 94 run, 93 pass. The failure is the known flaky
  `UiSnapshotTest.replyScreenshotReview…`: Home never showed "Just added" within 30 s (same symptom as on 4 Dec,
  before today's changes). All other UI tests pass, including the sticker-sheet and selection flow.
- **Android tests:** `./gradlew :androidApp:testDebugUnitTest` — 24 passing.

## 2026-12-04 — "Volt" redesign, export, community moderation

Run on this PC on 4 Dec (JDK 21 at `D:\dev\jdk`; the app now builds locally):

- **Shared tests:** `./gradlew :shared:jvmTest` — 91 tests, all passing. New: `PackOrderTest`, `AddErrorsTest`,
  `ThemeModeTest` ([PackOrderAndAddErrorsTest.kt](../app/shared/src/jvmTest/kotlin/app/stickerdock/PackOrderAndAddErrorsTest.kt)),
  `DeepLinkTest.searchOpensPastedLinksAndPackCodes`, and the settings layout now has Appearance. The UI tests
  ([UiSnapshotTest.kt](../app/shared/src/jvmTest/kotlin/app/stickerdock/UiSnapshotTest.kt)) were moved to the new
  screens (Let's go, Create sheet → "Use pictures as they are", WhatsApp tab, Fresh packs, Save only) and clear
  the link inbox first, because a link left by one test opened Discover in the next.
- **Android tests:** `./gradlew :androidApp:testDebugUnitTest` — 24 passing (brush and video maths).
- **Build:** `:androidApp:assembleQa` builds (R8). Installed as `app.stickerdock.qa` on the S24 alongside the
  CI-signed dev build, which was left untouched.
- **Device check (S24, screenshots):** Welcome, Home (dark and light), Settings with the theme switch, Discover,
  Mine, WhatsApp tab and the Create sheet render on the new design; switching Settings → Theme → Light repaints the
  app at once. Discover shows its empty state because the live catalogue is empty (`discover_packs` and
  `discover_stickers` both return 0 rows with the publishable key).
- **Discover as a pack feed (after the live Sticker.ly tour):** Packs / Stickers tabs, store-style pack rows (age,
  meta line, one-tap Add that saves and adds to every WhatsApp, five 62 dp frameless thumbnails), packs paged 20 at a
  time and searchable by title. `FormatsTest` (3 tests: compact counts, "6mo" ages, timestamp offsets) passes.
  Compiles and builds into the QA APK; **not yet seen on the phone** (it was locked).
- **Flaky:** `UiSnapshotTest.replyScreenshotReview…` timed out waiting for Home's "Just added" row in 2 of 5 runs
  of the class and passed in the other 3. On failure it now saves the semantics tree to
  `shared/build/debug-tree.txt`. Cause not found yet.
- **Not yet checked on the phone:** saving a `.wastickers` file, gallery save, PNG share, the add-result snackbar
  with Try again, and pack codes. The phone was in use for the Sticker.ly tour, then locked.
- **Moderation:** worker `pytest` re-run here on the final tree: 398 passed / 3 skipped. The backend agent also
  ran PGlite migrations 14/14, admin vitest 235/235, `tsc` and `oxlint` clean, and the site smoke with the email
  empty and set (Node isn't on PATH here, so those weren't re-run). See
  [COMMUNITY_MODERATION.md](COMMUNITY_MODERATION.md). The migration is not applied to the live project.

## 2026-12-03 — four sessions merged, reviewed, fixed, all suites green

Everything from the four parallel sessions (app UX, Android creators, admin hands-off + Start fresh, worker
clips + topic packs) and their review follow-ups is merged onto one branch and pushed to `main`. Local suites that
run on this PC all pass on the merged tree:

- **Worker:** `python -m pytest` 384 passed / 5 skipped.
- **Admin:** `npm test` 230 passed (23 files); `npm run build` and `oxlint` clean.
- **Schema:** PGlite migration tests 11 passed.
- **Storefront:** the smoke passed on the storefront commits ([ed1c143](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/47054891324) and later).
- **App (shared + Android):** compiled only in CI (no JDK here); the App workflow passed on each session branch and
  on `main` after the merge. No device check — nothing has run on a phone this round.

**A cross-session review (76 agents, adversarially verified) caught four confirmed bugs that existed only because the
changes landed together; all four are fixed with tests before `main`:**
- CRITICAL: the admin bulk-publish would have pushed a never-fully-reviewed video sticker to public Discover,
  bypassing the worker's clip-review safety gate. Private clips are now always skipped by bulk publish.
- CRITICAL: the Supabase sticker query omitted the new `topic` column, so topic-first packs would never build on the
  live project. Column added.
- Pack titles: a model-derived topic title now passes `safe_name` before it can title a published pack.
- Pack bulk-publish no longer double-counts first-time publishes.

**Not verified / owner to do:** no phone check; live DB migrations not applied; `WORKER_SCHEDULE` still off; the
Start fresh control and live file deletion are unexercised against real Supabase (storage policies still needed).

## 2026-12-03 — Pinterest lane checked against the real Pinterest

[`backend/worker/tests/test_pinterest.py`](../backend/worker/tests/test_pinterest.py), 7 tests, all passing on this
PC with `STICKERDOCK_LIVE_PINTEREST=1` (4 offline, 3 live; the live ones are skipped by default so CI never calls
Pinterest).

- **A real image was fetched from Pinterest's CDN**: 44,409 bytes, served as `image/png`, sniffed as PNG from its
  bytes and decoded. It then went through the collector's path into `source_images` with its pin page and image
  URL kept, which is the credit the owner promised.
- **A plain HTTP GET of a Pinterest search page returns no pins** — the page is a JavaScript shell. This is the
  evidence for why collection goes through HandNavigate driving a real browser rather than a fetch. The test
  asserts it, so if Pinterest ever starts server-rendering results we find out.
- The same pin is queued once however often the stage runs, and a pin whose fingerprint is on the takedown list is
  refused rather than re-ingested.
- `harvest`, the worker's own collector, still cannot be pointed at Pinterest even when the settings name it.

Not covered: HandNavigate itself is a separate program and is not exercised here.

## 2026-12-03 — live Discover catalogue: 0 packs, 10 static stickers

Read-only check of the public catalogue endpoints (`discover_packs`, `discover_stickers`) with the publishable key,
the same calls the storefront makes:

- **0 packs are live.** The pack stage has never published one. With 10 stickers across 2 categories, no bucket can
  reach the hard-coded `SERIES_MIN = 8`, so it cannot emit a pack at today's volume.
- **10 stickers, all `kind = static`.** No animated sticker has ever reached Discover, which is the owner's
  "video stickers still don't work" complaint confirmed end to end.
- Categories: funny 6, reactions 4. Nothing else is represented.
- Two of the live captions are about animals ("Chai ki thandi, dog ki nind", "Ullu ka eye contact, boss!"), so the
  animal content the owner objected to is in the shipped output, not only in the settings.

This is a measurement of the live project, not of any pending change. It is the baseline the current worker session
has to move.

## 2026-12-03 — storefront smoke green again; admin generation scope merged

- **Storefront:** the [smoke run for `ed1c143`](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/47054891324)
  passed, which is the first green Storefront run since the site restyle on 2026-12-02. It loads the real page in
  headless Chromium and checks packs, the NEW badge, the 18+ toggle, search, the empty state, the pack sheet, the
  `?pack=` deep link, the copy button, tabs, theme persistence and the content pages, failing on any console error.
- **Storefront, two later runs also green:** [`0499b8a`](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/47090794706)
  (Terms page, now loaded by the smoke alongside the other content pages) and
  [`b1a442c`](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/47091064860) (the pack sheet's Open-in-app and
  download links, both asserted by the smoke). The `stickerdock://` link is verified only as far as the markup —
  that it actually opens the app needs a phone.
- **Admin generation scope** (categories checklist without animals, animated-recipes card with the clip review
  choice) merged as `28d81d9`. [Admin web CI](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/47053806705)
  passed on the merge, and `npm test` passed 186 tests in 19 files on this PC.
- **The rest of the branch** was last verified on `949847d`: App, iOS app, Admin web, Supabase schema and Sticker
  worker all green.
- **Not verified:**
  - Nothing from the four sessions running today is merged or verified yet.
  - No phone check of any kind — no device has been connected in this round of work.
  - The worker's clip path has not produced a published animated sticker; that is the point of the current
    worker session, and it is unproven until a run shows one.

## 2026-12-03 — clip auto-publish and no animals

- **Worker:** `python -m pytest` passed 336 tests, 2 skipped (ffmpeg-guarded render tests) on this PC.
  - [analyze tests](../backend/worker/tests/test_analyze.py): an animated source is judged from a 6-frame
    filmstrip (portrait grid) and records `frames_analyzed`; a still records none; a short clip records its
    smaller count; an animated source stays `animated_paused` with no vision spend while clips are off.
  - [create tests](../backend/worker/tests/test_create.py): a fully-analyzed clip auto-publishes to the stickers
    bucket; `clip_review = "always"` and poster-only/thin analyses stay private drafts in clip-review.
  - [policy tests](../backend/worker/tests/test_policy.py): a plain animal source is rejected
    (`animal_content_off`) while `animals` is off, allowed when it is on, and unaffected when no category list is
    passed; a meme that merely mentions an animal is unaffected.
  - [settings tests](../backend/worker/tests/test_quality.py): `clip_review` parses `auto`/`always` only.
  - The [end-to-end run](../backend/worker/tests/test_local_e2e.py) ships stills only on the sample folder (its
    only animated sources are animals, now rejected) and records the dog GIF as `rejected / animal_content_off`.
- **Schema:** the [PGlite migration suite](../backend/supabase/test/migrations.test.mjs) passed 11 tests,
  including a new one that seeds an owner-edited (clips-off) `recipes` row, the animals-listing `categories` row
  and a parked clip, then checks `20261203000002` rewrites both settings and revives only the parked clip.
- **Pending checks:** CI (worker + Supabase schema workflows) on push; no device check (worker-only change).

## 2026-12-03 — harvest collector, selection ranking and review fixes

- **Worker:** `python -m pytest` passed 293 tests on this PC.
  - The [harvest tests](../backend/worker/tests/test_harvest.py) cover these collector behaviours:
    - credited, licence-filtered collection from Imgflip and Openverse
    - skipping known URLs and takedowns
    - the daily cap, offline, disabled and dry-run modes
    - Thompson-sampling order
    - the yield bonus
    - dropping searches that name children or protected people
  - The same tests cover the prescreen side:
    - a template with a new caption is kept
    - a true duplicate is still rejected
    - the signal bonus never changes publish quality
- **Live, read-only harvest check** against the real APIs:
  - Imgflip returned 100 templates, 96 usable.
  - Openverse returned 20 CC photos for "surprised cat".
  - Commons returned 18 for "masala chai".
  - A dry run planned 6 sources across 4 searches. No downloads or writes.
- **App:** `:shared:jvmTest :shared:verifySqlDelightMigration :androidApp:assembleDebug` passed, with 59 JVM tests,
  for the review fixes A2–A32 ([review](REVIEW_2026-11-07.md)). No phone check yet.
- **Pending checks:**
  - Admin lint, tests and build, plus the PGlite schema test for `20261202000005_harvest_settings.sql` (no Node on
    this PC; CI runs them on push).
  - The new [release workflow](../.github/workflows/release.yml), including the iOS device build, runs for the first
    time on push.

## 2026-12-02 — Android APK verification

- [Android CI for `1d04096`](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/46873602825) passed the shared JVM
  suite, SQLDelight migration check and debug build. The local JVM report recorded 51 passing tests.
- The signed debug APK is at `app/androidApp/build/outputs/apk/debug/androidApp-debug.apk`. Its signature verified,
  and it installed and launched on the Android 15 emulator while retaining an imported sticker after upgrade.
  The local release build also produced `app/androidApp/build/outputs/apk/release/androidApp-release-unsigned.apk`.
- The emulator checks exercised image import, favorites, Find a reply, the Android photo picker, Settings, provider
  validation of a six-sticker animated pack and decoding a keyboard sticker in StickerDock's test field. A separate
  Discover-configured debug build downloaded and saved a live pack. The latest local debug APK uses the default
  build configuration, with Discover credentials unset.
- Debug lint reported one `AppCompatCustomView` error in the
  [keyboard test field](../app/androidApp/src/main/kotlin/app/stickerdock/android/keyboard/KeyboardTestActivity.kt#L31)
  and 54 warnings. The screenshot flow fell back to paste on the emulator without Google Play Services. Physical
  OCR and WhatsApp verification are pending.

## 2026-12-02 — sticker captions, themed packs and clip review

- [Create tests](../backend/worker/tests/test_create.py) cover caption history across runs, trend phrases supported
  by the source and genuine source animation written to private review storage. The
  [recipe tests](../backend/worker/tests/test_recipes.py) cover leaving a wordless reaction and choosing a caption
  per rating. [Pack tests](../backend/worker/tests/test_packs.py) exercise distinct members, editor order,
  static and animated separation and refill or withdrawal after takedowns.
- The local admin demo saved a theme after choosing and reordering published stickers. The
  [admin tests](../admin/src/api/stickers.test.ts) cover reviewed-clip promotion, byte integrity and stale edits.
  The [PGlite migration test](../backend/supabase/test/migrations.test.mjs) exercises private draft visibility,
  admin-only promotion and protection for referenced copies.
- The admin production build and lint passed. The admin suite passed 111 tests, and the PGlite suite passed six tests.
- The [worker suite](../backend/worker/tests) passed 271 tests with FFmpeg on `PATH`, including the regression for
  duplicate captions that resolve to the same 18+ rating.
- Live caption preference, approval against a deployed Supabase instance and physical WhatsApp playback are pending.

## 2026-12-02 — transcript-informed reply flow

- The Android debug build, shared JVM suite, and SQLDelight migration check passed.
- The [reply tests](../app/shared/src/jvmTest/kotlin/app/stickerdock/ReplyMatchTest.kt) exercise English, Hinglish,
  Hindi, and unknown phrases. The [Compose checks](../app/shared/src/jvmTest/kotlin/app/stickerdock/UiSnapshotTest.kt)
  cover the sample, Clear message, Home’s image-import shortcut and recently added stickers at 320 dp. A simulated
  OCR result checks confirmation, a send preview, and exclusion of vault and 18+ stickers with the adult setting enabled.
- Android photo-picker and OCR accuracy on a physical phone, and iOS device checks, are pending.

## 2026-12-01 — source discovery and local intake

- A live `source-search "red panda" --limit 8` returned eight image candidates from Commons and eight from Openverse.
  Openverse linked to Flickr photo pages. A separate `--media video` search returned four Commons WebM candidates.
  The [source search tests](../backend/worker/tests/test_source_search.py) also cover license filtering and partial
  provider failure.
- `stage-commons` staged one [CC0 photo](https://commons.wikimedia.org/wiki/File%3ARed_Panda_%2824986761703%29.jpg)
  and one [CC BY-SA WebM](https://commons.wikimedia.org/wiki/File%3A%D0%9C%D0%B0%D0%BB%D0%B0%D1%8F_%D0%BF%D0%B0%D0%BD%D0%B4%D0%B0_Red_panda.webm)
  in a temporary inbox. Local intake inserted both with creator, source page and license. [Worker commands](../backend/worker/README.md#find-and-stage-source-material)
- A local run with FakeAI rendered the Commons WebM as a 30-frame, three-second animated WebP at 328,218 bytes.
  It passed the [WebP validator](../backend/worker/stickerworker/imaging/validate.py) and kept the creator and file page in credit.
- The [intake tests](../backend/worker/tests/test_prescreen.py) cover blocking a different rendition when its source
  page matches a takedown.
- Worker `python -m pytest -ra` passed 267 tests with FFmpeg available in a temporary test environment. [Worker tests](../backend/worker/tests)

## 2026-12-01 — sticker factory pilot

- Worker `python -m pytest -ra` passed 263 tests with FFmpeg available in a temporary test environment. The
  [render tests](../backend/worker/tests/test_render.py) exercised the MP4 conversion path.
- The [pack tests](../backend/worker/tests/test_packs.py) verify editor-approved membership, category and rating
  checks, separate formats, duplicate filtering, the 8–12 size range, and takedown handling. A specific trend phrase
  or assigned trend ID qualifies for a daily pack. Generic keyword overlap leaves the candidate out.
- The [create-stage test](../backend/worker/tests/test_create.py) verifies that a moving GIF becomes a valid animated
  WebP with `motion_origin=source_clip`. A near-static GIF leaves no sticker in the catalog.
- An offline [worker run](../backend/worker/stickerworker/pipeline/runner.py) used FakeAI with six generated GIF fixtures,
  one MP4 and one WebM. It made eight validated animated stickers and composed **Cute Kids Animated** after the
  IDs were approved. Removing one made the same pack a seven-sticker draft. This was a local fixture catalog.
- Full-clip editorial review and add, play and send on the Galaxy S24 Ultra are pending.

## 2026-12-01 — sticker factory audit

- Read-only checks of the [configured storefront catalog](../site/index.html#L223) returned 71 general Discover
  packs, 69 labeled `memes`. All 255 general stickers credited Pinterest and 243 were labeled `memes`.
  The latest general sticker was published on November 14 at 08:43 IST. The counts use `rating=eq.general`
  on `discover_packs` and `discover_stickers`.
- The anonymous published sticker rows recorded all 78 general animated stickers as `motion`. Each shared a
  source ID and normalized caption with a static result. After grouping by source ID, three captions appeared
  on multiple sources, and the most repeated caption appeared on five. The [recipe planner](../backend/worker/stickerworker/pipeline/recipes.py)
  and [renderer](../backend/worker/stickerworker/pipeline/create.py) distinguish the still-image effects from source clips.
- Worker `python -m pytest -ra` passed 260 tests with FFmpeg available in a temporary test environment.
  The [render tests](../backend/worker/tests/test_render.py) include MP4 and GIF conversion and check the output
  against WhatsApp's WebP constraints.
- An offline smoke check used [folder intake](../backend/worker/stickerworker/pipeline/intake.py) and the
  [normal worker stages](../backend/worker/stickerworker/pipeline/runner.py) with FakeAI, `clip=true`, and
  `motion=false`. With generated fixture sources, the MP4 produced 30 frames over 3 s at 131,488 bytes and the
  GIF produced 13 frames over 1.3 s at 73,112 bytes. Both passed the [animated WebP validator](../backend/worker/stickerworker/imaging/validate.py).
  Real clip playback and sending on the S24 Ultra are pending.

## 2026-12-01 — Paper Reactions native UI

- The local Android debug APK built with `:androidApp:assembleDebug`. `:shared:jvmTest` and
  `:shared:verifySqlDelightMigration` also passed. The [vault shelf test](../app/shared/src/jvmTest/kotlin/app/stickerdock/LibraryTest.kt)
  verifies that private packs stay in the library and off the WhatsApp shelf.
- The [320 dp Compose checks](../app/shared/src/jvmTest/kotlin/app/stickerdock/UiSnapshotTest.kt)
  exercised Welcome, Home, Find a reply, WhatsApp setup, Settings, Reduce motion and opening and closing the vault.
  A local Discover fixture verified that the success screen appears after all three stickers are stored and
  that View in My stickers opens the saved pack list. Test renders are in `app/shared/build/ui-snapshots/`.
- Physical Android, live WhatsApp and iOS checks are pending for this build.

## 2026-11-11 — CI for `a1a9cf2`
- [Android CI](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/43007796313) passed `:shared:jvmTest`,
  `:shared:verifySqlDelightMigration` and `:androidApp:assembleDebug` for the send-first and A1 compatibility changes.
- [iOS CI](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/43007796304) passed the unsigned simulator build
  and shared iOS simulator tests.
- [Admin web](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/43007796551),
  [worker tests](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/43007796430) and
  [schema migration tests](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/43007796229) passed in CI.
- [Pages](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/43007796333) built the admin bundle and assembled
  the site. `configure-pages` could not create the Pages site with the workflow token, so deployment was skipped.
- Phone acceptance is pending for tap-to-send, the keyboard in a WhatsApp chat, animated sends and both accounts.

## 2026-11-11 — worker/admin/schema runs on this PC (no phone, no JDK/Android SDK)
- Worker `pytest` **259 passed, 1 skipped** in a fresh `backend/worker/.venv`: publish-all-safe defaults
  (gate off, min_quality 0), animated recipes paused (`animated_paused` parks GIF sources before vision spend),
  series packs publish at 8 / cap 12, gate and motion still fully tested when explicitly enabled.
- Admin `npm test` **106/106** and `npm run build` green: saving a rating change that breaks a pack's
  18+/general rule is blocked (`ratingBreaksPacks` + unit test).
- Schema (PGlite) **5/5**: both new migrations apply in order; new test proves an adult sticker in a general
  published pack is NOT served by `discover_pack_stickers` (W2 guard).
- A1 (Android 9–12L crashes) and W2 verified against code, then fixed. The Kotlin fix compiled in the
  [Android CI run above](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/43007796313). Device re-check pending.
- Live DB still has the old settings until the two 2026-11-11 migrations are applied (owner action).

## 2026-11-05 — on the owner's Galaxy S24 Ultra (Android 16 / One UI 8.5), debug build, phone locked (pattern)
All checks below ran over adb with debug-only command hooks; no WhatsApp UI was touched.
- **Dual Messenger install (D1)** ✅ `pm install-existing --user 95 app.stickerdock.dev` → "installed for user: 95".
- **Cross-user grant (D2)** ✅ `pm grant [--user 95] … INTERACT_ACROSS_USERS` → granted in users 0 and 95.
- **Companion ↔ main library (D3)** ✅ companion in user 95: hub ping true, shelf and library readable over
  `content://0@…sync`; main copy reaches the clone's WhatsApp whitelist provider (`content://95@com.whatsapp…`).
- **CrossProfileApps** ❌ from user 0 lists no targets (clone not offered); companion → user 0 works. Workaround in
  place: forwarded share intent → `CompanionRelayActivity`; a system chooser appears (ResolverActivity) — needs a
  screen check.
- **Real-data import (A2, debug path)** ✅ 666 files from WhatsApp/Media/WhatsApp Stickers (user 0) in 6.2 s →
  545 added, 40 duplicates, 81 skipped; companion sent 899 files from user 95 → 165 added, 611 duplicates (shared
  with account 1), 123 skipped. One library: **710 unique stickers (375 static, 335 animated), 51 packs.**
  Skips are animated stickers WhatsApp accepted in chats but packs reject (canvas > 512 or delta-frame > 500 KB);
  `AnimatedWebpFixer` recovered 82 by container rewrite; the rest need native re-encoding (backlog).
- **Provider correctness (P1/D5 data path)** ✅ 4 shelf packs (2 static, 2 animated, 30 each) pass the official
  sample's validation rules read through our provider in user 0 **and** through the companion's proxy provider in
  user 95 (what the clone WhatsApp will read).
- **Near-duplicates**: dHash on import (blank first frames skipped; animated also needs same frame count and ±10%
  duration) → 710 → 672 unique from both accounts. DB v1→v2 migration on the phone kept all 710 rows first.
- **Animated repair**: budgeted Fresco re-encoder → main-account import 666 files in 55 s: 549 added, 71 dup,
  46 skipped (was 81). Remaining skips: 26 WhatsApp `.was` Lottie stickers (converter added since, pending
  re-run), 17 with sub-8 ms frames the decoder rejected, 3 oversize.
- **Discover end to end (X1 partial)** ✅ worker offline run (FakeAI, 15 sample images: explicit, protected
  person, blank, tiny and duplicate correctly rejected; baby kept general) → `tools/feed_from_local.py` →
  `tools/dev_discover.py` → phone over `adb reverse` → Discover tab shows packs ("Office Ke Dukh") and stickers.
- UI reviewed on device (Library, Packs, Pack, WhatsApp hub, Discover); fixes applied: segmented switch,
  4-column grid, cover badge, expanded pack sheet with visible Save button, dialog sizing, infinite scroll.
- Pending owner-present checks: WhatsApp add dialogs (P1/D4), keyboard in WhatsApp (K2–K4), relay chooser.

- **Full two-account import, all converters** (Lottie `.was`, Fresco re-encoder, container fix, dHash): main
  666 files → 573 added / 73 dup / 20 skipped in 74 s; Dual Messenger 905 files → 187 added / 685 dup / 33 skipped
  in 146 s. **One library of 760 unique stickers (357 static, 403 animated)**; 8 shelf packs pass validation.
  Remaining skips were single-frame "animations" (static stickers in an animation wrapper) → now treated as
  static (fix pending re-run) and 3 files over 900 KB.
- **Final migration numbers** (single-frame fix in): main 666 → 590 added / 73 dup / **3 skipped**; Dual 905 →
  201 added / 702 dup / **2 skipped** (all five are animations over 900 KB). **791 unique stickers** (388 static,
  403 animated) from 1,571 files; 16/16 provider self-tests pass (8 packs × user 0 and user 95 proxy).
- **Photo creator** ✅ on device: ML Kit module downloaded, background removed, white outline, outlined caption
  "Kya baat hai boss", saved into a new "My creations" pack.
- **Keyboard (K1)** ✅ StickerDock keyboard shows the library (animated stickers play); tapping a sticker committed
  it as `image/webp.wasticker` (26 KB) into the test field, which decoded it. Owner's Samsung Keyboard restored.
- **Keyboard across Dual Messenger (K3)** ✅ a text field running in the clone profile (user 95) was served by the
  **main profile's** StickerDock keyboard (One UI 8.5 shares the parent's IME with the clone, unlike AOSP's
  per-profile IMEs); the sticker arrived as `content://0@app.stickerdock.dev.files/stickers/…`
  (`image/webp.wasticker`, 26 KB) and decoded. So the keyboard reaches the Dual Messenger WhatsApp with no
  companion or adb setup. Both profiles' default keyboard restored to Samsung Keyboard.
- **Keyboard search** ✅ 🔍 tab → own letter pad (works where the host field has no text); typing "chalo" showed
  "Chalo chalo", tapping it committed `image/webp.wasticker` (161 KB, decoded). Android 16 draws the IME edge to
  edge, so the keys now sit above the navigation bar (`navigationBarsPadding`), checked on screen.
- **Shelf management** ✅ WhatsApp tab lists the packs offered to WhatsApp with covers and per-WhatsApp add buttons;
  with 12 offered it shows "12 of 10" and the guideline warning; ✕ removed "Animated 4" with an Undo snackbar.
  Shelf restored to the original 8 afterwards. `:shared:jvmTest` 24/24 (shelf flow keeps under-3 packs listed).
- **Release (R8) build on device** ✅ new `qa` build type = release code + R8 full mode + debug hooks
  (`app.stickerdock.qa`, installed beside the dev build, removed afterwards). Under R8: imported 176 real files
  (173 added, 2 dup, 1 over 900 KB) incl. Fresco re-encodes and Lottie `.was`; provider self-test 4/4 OK; library,
  Discover feed + pack save (Ktor/serialization), navigation, keyboard commit (`image/webp.wasticker`, decoded)
  and the photo creator all worked. Two bugs found and fixed: ML Kit registrars lost their constructors under R8
  (`NoSuchMethodException …ComponentRegistrar.<init>`, background removal failed) → keep rule; switching keyboards
  while ours was showing crashed (`onDestroy` → `onFinishInputView` after DESTROYED; also affects debug builds)
  → fixed, re-checked on the QA build (no crash, Samsung Keyboard restored).
- **Samsung Freecess** froze the companion (user 95) ~50 s into a background import; the debug broadcast then hit
  the background ANR timeout and Android killed it. Real imports run from foreground screens / foreground jobs;
  debug hooks now release the broadcast immediately and run with the showcase screen in front.

## 2026-11-05 (later) — without the phone (it dropped off USB at 07:59)
- `:shared:jvmTest` 35/35: CoreTest 13, LibraryTest 14 (new: sort orders; duplicate merge keeps pack positions,
  moves covers, sums use, unions words, reports packs under 3, undo restores all; never merges 18+ with general or
  different animations), FeedPagerTest 6, UiSnapshotTest 2.
- Headless UI snapshots (Compose Desktop): library, packs, pack, WhatsApp shelf "12 of 10", Discover paging through
  3 pages to the end footer against the dev server, sort menu, Settings, Duplicates (merge + undo snackbar).
- `:androidApp:assembleDebug` builds with the duplicate finder's Android hashing hook; not yet run on the phone.
- Sticker sheet and multi-select gained **Share** (system share sheet), **Mark 18+ / general** (pack rating follows
  its stickers; undo) and **Move to / out of the private vault** (confirm lists the packs it leaves). LibraryTest
  15/15 incl. rating/vault; snapshots show the slimmer selection bar and its menu. Phone check pending.

## 2026-11-05 — pushed to GitHub, CI green
- Repo: https://github.com/dvajjala-ui/stickerlyv2 (public). History rewritten before the first push: commits use the
  owner's GitHub noreply address and the phone serial was removed from the docs. No secrets in any commit (scanned).
- `main` CI passed on GitHub: [App](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/41971725625) (shared JVM
  tests, SQLDelight migration check, debug APK), [Supabase schema](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/41971725595)
  (PGlite), [Sticker worker](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/41971584844) (pytest). iOS
  workflow not run yet.
- Branch `handnavigate-queue` (paused work): its schema test passes; its worker tests fail as expected (plan stage
  untested), see docs/HANDNAVIGATE_PLAN.md.
- Auto tags on the phone: the first rules read all 793 stickers (323 got names, 651 got search words, but some names
  were watermarks). The second rules (small print and watermarks skipped, captions kept apart from names) are built
  and unit-tested; the phone dropped off USB again before they could be installed.

## 2026-11-05 — Admin "Held" review queue (agent work, re-run by the lead)
- `admin` `npm test` 105/105 (was 76), `npm run build` ok. Held tab with gate scores and reasons, drawer quality
  section, bulk approve/reject with confirm and per-sticker failure list, Quality gate settings card; demo data
  covers each hold reason. Needs migration `20261105000003` applied before deploying (queries select its columns).

## 2026-11-05 — Supabase migrations executed (PGlite)
- `backend/supabase/test` (`npm test`) 4/4: all three migrations apply in order on PGlite 0.5.11 set up like a fresh
  Supabase project (roles + default grants, auth/storage stand-ins, pgcrypto, pg_trgm, pgvector 0.0.12). As the
  `anon` role only published stickers come back from `discover_stickers`, `search_stickers` and the `stickers` table
  (RLS); `held` + score checks hold; pack `sticker_count`/`version` count published stickers only and packs under 3
  stay out of `discover_packs`. First real execution of the schema; a live project is still owner-blocked.

## 2026-11-05 — worker quality gate (agent work, re-run by the lead)
- Worker `pytest` 198/198 (was 158): scorer unit tests on synthetic images, held-vs-published end to end,
  migration `20261105000003_quality_gate.sql` checked statically (not applied to a live DB yet), Supabase
  request shapes. Lead fix on top: prescreen fingerprints now page past PostgREST's 1,000-row cap.

## 2026-11-05 — tests (re-run by the lead, not only by the agents)
- Admin: `npm test` 76/76 pass; `npm run build` ok.
- Worker: `pytest` 158/158 pass (108 s). Ruff not installed in that venv (agent reported clean).
- `:shared:jvmTest` — 21/21 pass (12 core incl. AnimatedWebpFixer canvas/keyframe-drop/timing; 9 library incl.
  import grouping). Earlier: 17/17 pass (CoreTest 9: SHA-256 vs JDK on 8 sizes, WebP simple/lossless/extended/animated
  parsing, size/kind/timing rules, truncation, WhatsApp EXIF pack metadata, animated mux, tags/emoji;
  LibraryTest 8: dedup + restore of soft-deleted, invalid input writes no file, pack kind/vault/30 cap and tray,
  adult rating propagation, shelf eligibility 3–30 + version bumps + undo, autoPack splitting, search, purge).
- Device facts (S24 Ultra): see WORKLOG 2026-11-05.
