# Work log (newest first)

Resume here after any interruption. Each entry: what changed, how it was verified, what is next.

## 2026-12-04 — "Volt" redesign, export features, community moderation, Sticker.ly study

- **Owner's brief (2026-12-04).** On the S24 the app looked like a web page: no brand, big and slow to scan. Fix the
  look using the Sticker.ly research, add a theme choice, make the core features work, add Sticker.ly-style pack and
  single-sticker export, publish without an approval layer and let the community remove bad items (auto-remove at
  5 reports, plus an email contact).
- **New design system, built from the launcher icon** (ink #12130F, lime "volt" #D9FF6A, paper #F7F6F1, one violet
  for AI features; DM Sans only, compact type). `Theme.kt` rewritten; new `Brand.kt` (logo mark, wordmark, peeled
  sticker shape, search pill, chips, segmented tabs, a dock bar with a raised Create button). Every main screen was
  rebuilt on it: Welcome, Home (search, mood chips, sticker strip, Find a reply, fresh/own packs), Discover, Mine,
  a WhatsApp tab, the Create sheet, Pack and Settings. **Theme setting:** Settings → Appearance → Match phone /
  Light / Dark, and the status bar follows it.
- **Export, like Sticker.ly but without watermarks or ads:** save a pack as a `.wastickers` file, save stickers to
  the gallery (Pictures/StickerDock), share stickers to any app. Still stickers go out as **PNG** so Instagram
  Stories, Snapchat and X accept them; animated ones stay WebP. Pack screen: round Share button next to Add, and
  "Add N more for WhatsApp" instead of a doomed add when a pack has fewer than 3.
- **Add to WhatsApp now reports back:** a plain sentence for each WhatsApp error (`AddErrors`) with **Try again**,
  instead of failing silently. Pack order: move left/right and "To front" (`PackOrder`).
- **Pack codes:** the Discover pack sheet has "Copy pack code"; pasting a code or a share link into Discover search
  opens that pack (`DeepLinks.fromSearch`).
- **Community moderation** (backend + admin + site; see [COMMUNITY_MODERATION.md](COMMUNITY_MODERATION.md)):
  5 distinct reporters auto-hide a sticker or pack (unpublished, not deleted; admin can Restore or Take down);
  publishing stays hands-off; the `policy.py` safety floor is unchanged. The takedown email has one place,
  `site/contact.js`, and is **empty until the owner picks an address**.
- **Sticker.ly research:** a static review of the APK the owner opened
  ([stickerly-apk-ui-review.md](research/stickerly-apk-ui-review.md)) and, at the owner's request, a live tour of
  the app on the phone with measured sizes and a P0–P2 build plan
  ([stickerly-live-tour.md](research/stickerly-live-tour.md)). Their mark is also a peeled-corner smiling sticker;
  the owner should judge whether ours (lime square on ink) is distinct enough. The tour left one watermarked PNG
  their download button saved in `/sdcard/Pictures/sticker.ly/`; our own test images are in
  `/sdcard/Pictures/StickerDockTest/`.
- **Built from the tour plan so far:** P0-1 (pack rows + `core/Formats.kt`) and P0-2 (Discover Packs / Stickers
  feed, title search on packs). Not yet: the full pack page (P0-3), sticker page (P0-4), creator steps (P0-5),
  search history and `search_packs` (P0-6), and the backend parts (`preview_paths`, save counts, related packs).
- **Found on the phone:** Discover is empty because the live catalogue has 0 packs and 0 stickers, not because of
  the app. It fills once `WORKER_SCHEDULE=on` and the worker's secrets are set. Dark text looks lighter on this
  S24 in every app (Sticker.ly's #222 also shows as #545454): a phone contrast setting, not our colours.
- **Next:** device-check the export, add and Discover flows on the S24 (needs the phone unlocked); build P0-3 to
  P0-6 from the tour plan; owner picks the takedown email, applies the moderation migration, and turns on
  `WORKER_SCHEDULE` so Discover has content.

## 2026-12-03 — merged all four sessions to main, after a cross-session review

- **All four session branches and their review follow-ups are merged to `main`** in one integration pass: app UX
  (plain language, content-first Home, forgiving search, report flow, shared-pack receive), Android (reliable video
  sticker creator, cutout touch-up brush that no longer drops paint, no dev tools in release), admin (hands-off
  publishing, bulk publish of waiting rows, and a **Start fresh** control that wipes the catalogue after a typed
  confirmation while keeping takedown fingerprints), worker (filmstrip clip analysis so clips auto-publish, animals
  off, topic-first packs with Hinglish naming, a coherence gate, and an occasion calendar).
- **The merge was reviewed by a 76-agent workflow and the findings adversarially verified.** Four confirmed bugs —
  a clip-publish safety hole, the topic column missing from the live sticker query, an unscreened pack title, and a
  double-counted pack publish — were fixed with tests before `main`. See STATUS.
- **A Pinterest fetch test** was added and run live: it really fetches and decodes a pin image, and records that a
  plain GET of a search page returns no pins (why HandNavigate drives a browser). Opt-in so CI never calls Pinterest.
- **Catalogue wipe:** the owner asked to clear all existing stickers. It cannot be done from this PC (no live keys),
  so the admin's **Start fresh** button does it from the panel — live counts, a typed confirmation, deletes the
  stored files too, empties orphaned packs, and never removes the takedown fingerprints. The owner runs it.
- **Next / owner:** apply the live migrations, set `WORKER_SCHEDULE=on` with the Groq and Supabase secrets, add the
  storage delete policies the Start fresh control needs, run `ci-signing.ps1`, and decide the pack minimum (8 vs 6).

## 2026-12-03 — parallel sessions: app UX, Android creators, hands-off publishing, topic packs

- **Owner's brief (2026-12-03).** The APK is going on sale, so it must read like a normal sticker app: easy
  navigation, nothing developer-facing, working video stickers, no animal stickers, topic-specific packs, and no
  approval wall between a generated sticker and Discover.
- **Four sessions are working in parallel**, each on its own branch and owning one area:
  - `claude/app-ux-consumer-8c0d63` — consumer pass over every shared screen: plain language, two-tap send,
    one obvious Add to WhatsApp, no internal terms (owns `app/shared/**`).
  - `claude/android-release-polish-689513` — video sticker creator correctness against WhatsApp's limits, photo
    creator, and removing debug surfaces from the release build (owns `app/androidApp/**`).
  - `claude/admin-hands-off-publishing` — align the admin defaults to the worker's, a one-action publishing mode,
    and bulk publish for the drafts already held back (owns `admin/**`).
  - `claude/video-stickers-topics-f81809` — filmstrip multi-frame analysis so clips can auto-publish, animals off,
    then topic grouping, pack naming and trendier caption prompts (owns `backend/**`).
- **Storefront CI fixed.** The smoke's fixtures carried fixed November dates, so the page's 48-hour NEW badge stopped
  appearing; and the restyle's Google Fonts link, stubbed as JSON, made Chromium log a console error the test counts
  as a failure. Fixtures are now dated relative to the run and fonts are stubbed as CSS.
- **Storefront, two gaps closed.** [Terms of use](../site/terms.html) was the one Play Store production requirement
  with nothing written for it; it is now written and linked. And a shared pack link finally does something: the pack
  sheet has an **Open in StickerDock** button on the `stickerdock://pack/<id>` scheme the Android manifest already
  registers, with the APK download beside it. `core/DeepLink.kt` already parsed both that scheme and the web
  `?pack=` form, so only the receiving screen is left (handed to the app session).
- **Pinterest lane tested against the real thing.** A new test file fetches a pin image from the CDN, decodes it and
  runs it through the collector's path with its credit intact; it also pins down that a plain GET of a search page
  returns no pins, which is why HandNavigate drives a browser. The live tests are opt-in
  (`STICKERDOCK_LIVE_PINTEREST=1`) so CI never calls Pinterest.
- **Store listing copy** drafted in [PLAY_STORE_LAUNCH.md](PLAY_STORE_LAUNCH.md) — name, short and full description,
  and what not to claim while the catalogue is empty.
- **Desk research** on competing sticker apps in
  [sticker-app-ux-2026.md](research/app-breakdowns/sticker-app-ux-2026.md) — partial, and tagged claim by claim.
  The headline finding: a broken "Add to WhatsApp" is the leading app's single biggest complaint.
- **Note on the reference APK.** The file the owner sent as Sticker.ly is Uptodown's own store/installer app
  (package `com.uptodown`): its resources hold 285 "uptodown" strings and no sticker or WhatsApp strings. No
  Sticker.ly UI was read from it, and none of its assets would be usable anyway.
- **All four branches are merged** into `codex/sticker-factory-pilot` and the result went to `main`.
- **Next:**
  - Owner: decide whether the pack minimum drops from 8 to 6 so packs surface sooner at today's volume.
  - Owner: apply the live migrations, set `WORKER_SCHEDULE=on` with the Groq and Supabase secrets, run
    `ci-signing.ps1`, and send real screenshots of any sticker app whose layout he wants copied.

## 2026-12-03 — clips that auto-publish, and no animal stickers

- **Video stickers can ship without a manual gate.** Analyze now judges an animated source on a **filmstrip** —
  up to 6 frames sampled across the clip, laid out as one numbered grid in a single vision call, safety taken from
  the worst frame — and records `frames_analyzed` in the analysis jsonb. A new `recipes.clip_review` setting
  (`auto` default, or `always`) lets a clip whose whole length was seen (`frames_analyzed ≥ 4`) take the normal
  policy/gate path and publish to `stickers/`; thin or poster-only clips, and `always`, still wait in private
  clip-review. The policy, validator and quality gate are unchanged.
- **No animal stickers** (owner decision). `animals` leaves the default enabled categories, and
  `policy.screen_source` rejects a plain animal source (`kind == "animal"`) with `animal_content_off` while the
  category is off. `animals` stays a valid category an owner can switch back on.
- **Migration** `20261203000002_clip_review_and_no_animals.sql` (additive): writes the `recipes` contract, drops
  `animals` from `categories` in place, and revives sources parked `animated_paused` back to `screened`.
- **Verified:** worker `pytest` 336 passed / 2 skipped (ffmpeg-guarded); PGlite migration suite 11 passed. See
  [STATUS.md](STATUS.md#2026-12-03--clip-auto-publish-and-no-animals).
- **Next:** topic-specific packs, trendier harvest/calendar input and caption-prompt tuning (follow-up session);
  remove the leftover animal searches from `harvest.THEMES` / `plan.EVERGREEN` as part of that.

## 2026-12-03 — downloads in the README, stronger sourcing, review fixes

- **Rolling release.** Every push to `main` builds the APK and an unsigned iPhone `.ipa` and publishes them on the
  `latest` release. The README links never change.
  - Signed APKs need the one-time [tools/ci-signing.ps1](../tools/ci-signing.ps1); until then the APK is a preview
    build (`app.stickerdock.dev`).
- **`harvest` stage.** The worker now collects for itself from Imgflip templates, Openverse and Commons.
  - Thompson sampling learns which searches turn into stickers, candidates are ranked before download, and picks are
    spread across searches.
  - Prescreen adds a yield-aware signal bonus to the vision queue and keeps templates that carry new captions.
  - [Research and design](research/sourcing-and-selection.md). It also flags that Pinterest scraping conflicts with
    Pinterest's developer rules (owner decision) and that Reddit's API is closed to new apps.
- **Review fixes.** Pending worker work committed (P9, P12–P14), admin rows W4–W8, D2, D3, F1–F6 and N*, and app rows
  A2–A32. See the [review](REVIEW_2026-11-07.md).
- **Migrations.** Local migrations renamed to `20261202000003/4` so they sort after the applied ones (both are
  idempotent). New `20261202000005_harvest_settings.sql`.
- **Next:**
  - Watch the first release run and the admin and schema CI.
  - Owner: run `ci-signing.ps1`, apply the new migrations, and decide on Pinterest.

## 2026-12-02 — caption choice, pack curation and clip review

- Caption generation uses the picture’s specific expression and a likely chat message. The worker filters recent
  repeats, keeps a reply per final rating, and permits a wordless output. Trend matches require source evidence.
- Admin editors can choose and order eligible stickers for a theme. Compose writes distinct static and animated
  lineups. The animated source recipe is opt-in and retains its whole-clip review step before Discover publication.
- See [STATUS.md](STATUS.md#2026-12-02--sticker-captions-themed-packs-and-clip-review) for verified checks and pending
  live acceptance. The [admin workflow](../admin/README.md#themed-packs-and-animated-clips) documents both controls.

## 2026-12-02 — App Breakdown ideas in Find a reply

- Turned the [21 transcript reviews](research/app-breakdowns/stickerdock-applications.md) into UI decisions,
  product experiments, and two Android beta demo hooks.
- Added a synthetic example, editable pasted text, Android screenshot line selection, and local sticker
  suggestions with preview and optional reply copy. The tone row uses original paper vector art with a brief
  lift and tilt. [Reply flow](flows/screenshot-replies.md#app-implementation)
- Home offers a direct image import for an empty library and shows the latest additions before the user has any
  favourites or recents. Empty Home searches can open Discover when configured.
- Android photo-picker and OCR acceptance on a physical phone is the next check.

## 2026-12-01 — source options and screenshot reply design

- Added Commons and Openverse candidate search and local staging for a selected Commons original. The
  [content strategy](CONTENT_STRATEGY.md#source-options-for-the-pilot) records which sources fit the pilot.
- Reviewed Qingsheng and wrote a [screenshot reply flow](flows/screenshot-replies.md) for the existing Find a reply screen.
- [STATUS.md](STATUS.md#2026-12-01--source-discovery-and-local-intake) records the source checks.

## 2026-12-01 — starter implementation for the sticker factory pilot

- Added editor-approved themed packs, more specific matching for daily trend packs, and visible-motion checks for
  clips. The [worker README](../backend/worker/README.md#try-a-themed-pack-offline) describes the local setup.
- [STATUS.md](STATUS.md#2026-12-01--sticker-factory-pilot) records the pack and clip checks. The caption preference
  study and public clip review workflow are the next parts of the pilot plan.

## 2026-12-01 — sticker factory audit and pilot plan

- Added a [pilot plan](research/sticker-factory-plan.md) for pack membership, genuine motion, editorial feedback,
  fresh and nostalgic topics, and creator-sourced media found through Pinterest.
- [STATUS.md](STATUS.md#2026-12-01--sticker-factory-audit) records the public catalog snapshot and local media tests.

## 2026-12-01 — Paper Reactions in the mobile app

- Ported the [design exploration](flows/mobile-design-exploration.md#native-implementation) to the shared
  Compose UI, including an illustrated Welcome, Home with local tone matching, first-pack success motion and
  Settings for backup, privacy, motion and WhatsApp setup.
- The [verification record](STATUS.md#2026-12-01--paper-reactions-native-ui) covers the Android build, compact
  Compose interactions and SQLDelight. Physical-phone acceptance is pending.

## 2026-11-11 — CI follow-up for `a1a9cf2`

- [STATUS.md](STATUS.md#2026-11-11--ci-for-a1a9cf2) records the Android, iOS, admin, worker and schema run results.
- Pages setup needs a repository admin or maintainer to select **GitHub Actions** as the publishing source in
  [Settings → Pages](https://github.com/dvajjala-ui/stickerlyv2/settings/pages). Then rerun the
  [Pages workflow](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/43007796333). The current workflow
  publishes the storefront and the demo admin at `/admin/` with sign-in skipped.

## 2026-11-11 — send-first tap-to-send implemented in the app (owner: "Build it now")

Per `docs/flows/send-first-spec.md`:
- **Tap = Send** on every sticker surface (Discover grid + pack sheet, library grid, pack screen). Single
  stickers go through the existing FileProvider chooser with the sticker MIME `image/webp.wasticker`
  (`AndroidHost.shareUris`); Discover stickers download first via new `HostActions.shareStickerBytes`
  (cache/shared/send.webp). No false "Sent" toast. `markUsed` on send so Recents stays honest.
- **★ = Save**: Discover → rolling "Saved stickers" pack with Undo snackbar; the rolling-pack logic moved from
  `DiscoverSaver` into `Library.savedPack` (JVM-tested). Library/pack ★ = favourite.
- **Long-press = preview sheet**: full-width Send, Save, ⋯ (Add to WhatsApp tray, Add to a pack, Select
  multiple, Report). Library multi-select now starts via ⋯ → Select multiple; selection bar unchanged.
- **The 3+ rule is invisible**: `Library.prepareTray` tops 1–2-sticker packs up from favourites → recents
  (same kind/vault; a general pack never receives 18+). `AndroidHost.addToWhatsApp` auto-pads before
  validation and says "WhatsApp needs 3+ in a tray, so we added your recent ones." The "needs 3–30"
  dead-ends are gone from PackScreen, WhatsAppScreen and PackCard; thin packs show Add buttons.
- **Keyboard hero**: one-time first-run dialog pushes keyboard enable (prefs flag `keyboard_intro_shown`);
  WhatsApp tab lists the keyboard card first.
- **Tests**: 3 new `LibraryTest` cases (savedPack rolling/lanes; prepareTray favourites-then-recents;
  rating/vault/kind guards). `UiSnapshotTest` script updated for the new long-press/sheet gestures.

**Verified:** static review only on this PC — no JDK/Android SDK here, so CI app.yml
(`:shared:jvmTest :shared:verifySqlDelightMigration :androidApp:assembleDebug`) is the compile/test check
once pushed. Device acceptance (≤2 taps to send, keyboard-in-chat, animated send, both WhatsApps) pending
the owner's phone. Worker/admin/schema suites unchanged by this work (last runs: 259/106/5 green).

**Next:** push to run CI; phone acceptance; the two 2026-11-11 migrations still need applying (owner).

## 2026-11-11 — owner requests: verify review, publish-all, pause animated, sets of 8-12

**Verified (read-only agents + code):** A1 confirmed (no SDK_INT guards anywhere; `ApplicationInfoFlags` API 33
silently kills WhatsApp detection on 9–12L inside runCatching; `WEBP_LOSSY` API 30 crashes creator/import/tray on
9–10 as a NoSuchFieldError that escapes ImportWorker's `catch (Exception)`). W2 confirmed
(`discover_pack_stickers` had no rating filter; admin only warned; app saver promotes the local pack to adult
*after* downloading the leaked sticker).

**Owner decisions implemented (worker + schema + admin):**
1. Every safe sticker publishes: `quality_gate.enabled=false`, `publish_policy.min_quality=0` (defaults +
   migration `20261111000001`). Safety policy (policy.py) untouched — hard rules still reject explicit/minor/
   protected content. Reversible in admin Settings.
2. Animated recipes paused: new `recipes` setting `{motion:false, clip:false}`; `plan_recipes` returns
   `animated_paused` for GIF/video sources; analyze parks them **before** spending vision budget. Revive SQL in
   the migration header.
3. Packs are add-ready sets: series publish at **8**, cap **12** (was 3/30); daily trend packs 6–12.
4. W2 fixed: migration `20261111000002` adds `d.rating = p.rating` to `discover_pack_stickers`; admin blocks
   saving a rating change that would leave the sticker in a differently-rated pack (`ratingBreaksPacks`).
5. A1 fixed: SDK_INT 33 guard + legacy `getApplicationInfo(pkg, 0)` in WhatsAppDirectory; `LOSSY_WEBP` compat
   val (WEBP_LOSSY on 30+, legacy WEBP below) used by StickerNormalizer, TrayMaker, AnimatedReencoder.

**Verified by runs:** worker pytest **259 passed, 1 skipped** (new venv at backend/worker/.venv — none existed);
admin vitest **106/106** + `npm run build` green (Node v24 IS on this PC now); schema PGlite **5/5** incl. a new
W2 leak test. **Android compile NOT run here: no JDK/Android SDK on this machine** (D:\dev missing) — A1 fix
awaits CI app.yml; device re-check when the phone is connected.

**Not done / next:** apply the two new migrations to the live project (owner: `python -m stickerworker migrate`
with DB creds, or paste into Supabase SQL editor); send-first tap-to-send (spec ready, app work, needs device);
enable Reddit/Imgflip collection in HandNavigate (recipes already exist there); judge first real meme batch.

## 2026-11-05 — session 1 (owner asleep; autonomous overnight run)

**Device (owner's Galaxy S24 Ultra)** — authorized over USB.
- SM-S928B, Android 16 (SDK 36), One UI 8.5 (`ro.build.version.oneui=80500`).
- Users: 0 owner · **95 `DUAL_APP` type `profile.CLONE` (parent 0)** · 150 Secure Folder (`profile.PRIVATE`).
- `com.whatsapp` 2.26.39.74 installed in user 0 **and** user 95. WhatsApp Business not installed.
- Default IME Samsung Keyboard (`com.samsung.android.honeyboard`). Sticker.ly installed in user 0.
- Changed for overnight testing: `stay_on_while_plugged_in` 0 → 2 (USB). **Restore:** `adb shell svc power stayon false`.
- Rule: never open WhatsApp chats or send anything; install/uninstall our builds and read state only.

**Toolchain installed** (D:\dev): Temurin JDK 21.0.13+9 (sha256 verified), Android cmdline-tools +
platform-tools (adb 1.0.41), Gradle 9.6.1 (sha256 verified). Gradle user home `D:\dev\gradle-home`.

**Decisions made by owner** — see AGENTS.md "Owner decisions".

**Done tonight (see STATUS.md for evidence)**
- Android app builds (AGP 9.1.1 / Kotlin 2.4.10 / CMP 1.11.1); 24 JVM tests; installed on the S24 as
  `app.stickerdock.dev` in user 0 **and** user 95 (Dual Messenger companion, cross-user grants done).
- Real data: both WhatsApps' sticker folders imported into one library (672 unique after dedup).
- Provider validated (official sample rules) in user 0 and via the companion proxy in user 95.
- Owner's phone has an unlock pattern → screen-dependent checks via debug `ShowcaseActivity` (show-when-locked,
  our own UI only). Debug hooks: `adb shell am broadcast --user N -f 0x20 -a app.stickerdock.debug.COMMAND
  -p app.stickerdock.dev --es cmd <probe|import|companion_import|shelf_some|provider_selftest|stats|wipe>`.
- Test data streamed into each profile's app storage with `run-as app.stickerdock.dev --user N` (files at
  `files/import/wa` and `files/import/dual`); adb-created files in app media dirs are NOT readable (EACCES).
- Agents running: backend worker (Python), admin panel (React) + intake function, iOS shell.

**Next**
1. Fresco-based `AnimatedReencoder` build → re-import to recover remaining animated rejects; GIF → animated.
2. K1 keyboard check (`tools/keyboard-check.sh`), restore Samsung keyboard afterwards.
3. Integrate agents' work; local Discover dev server so the phone shows worker dry-run stickers.
4. Owner-present: WhatsApp Add dialogs (user 0, Dual via relay chooser), keyboard in WhatsApp (MIME list).

## 2026-11-05 — session 1, second half (07:00 →)
Commits since the first half, newest last (evidence in STATUS.md):
- Keyboard search with its own letter pad; keys kept above Android 16's edge-to-edge nav bar.
- Shelf management on the WhatsApp tab ("N of 10", warning, remove with undo).
- Release readiness: `qa` build type (R8 + debug hooks) run on the phone; fixed ML Kit under R8 and a keyboard
  teardown crash; `tools/release.ps1` signing script; SQLDelight v1 schema snapshot now committed.
- Discover infinite scroll / pull to refresh / retry (`FeedPager`, unit-tested).
- **Phone dropped off USB at 07:59** (Windows no longer sees it). Everything after that is verified with JVM tests and
  headless Compose Desktop snapshots (`UiSnapshotTest`) instead of the phone.
- Library sort (newest / most used / oldest / A–Z) and a duplicate finder with merge + undo.
- Share stickers; mark 18+; move to / out of the private vault (single and bulk).
- Worker quality gate (helper agent; re-run here: pytest 198/198) and the PostgREST 1,000-row paging fix.
- Auto tags: on-device text recognition (Latin + Devanagari), image labels, emoji words → `auto_tags`; WhatsApp
  file names no longer shown as names. Needed because 791 of 793 stickers on the phone had no words.

**When the phone is back:** install the dev build, `--es cmd autotag --ei n 30` (logs what OCR read), open
Settings → Words on stickers, search "kya" / "gussa" in the library and the keyboard, open Find duplicates,
scroll Discover past 60, then the owner checklist in OWNER_REQUESTS.md.
