# Device test matrix (owner's Galaxy S24 Ultra; Android 17 since December 2026, Android 16 with One UI 8.5 in November)

Status: ☐ not run · ✅ pass · ❌ fail · ⚠ partial. What was seen and when goes in [status/app.md](status/app.md). The date here is the last time.

| # | Check | How | Status |
|---|---|---|---|
| A1 | A new build installs over the old one and opens, data kept | `adb install -r`, launch | ✅ 23 Dec |
| A2 | Folder import of WhatsApp Stickers (1,000+), dedup, packs named from EXIF | Import from this phone | ⚠ 1,571 real files through the debug command (5 Nov); the folder picker not seen |
| A3 | Import survives leaving the app / process death and resumes | kill during import | ⚠ a ZIP, stopped and killed half-way (24 Dec); a folder not seen |
| A4 | ZIP/.wastickers/v1 backup import | share or pick files | ⚠ Telegram ZIP (24 Dec) and `.wastickers` (9 Dec); v1 backup not seen |
| P1 | Add pack to WhatsApp (user 0): WhatsApp's dialog appears, Added ✓ shows after | pack screen → Add | ⚠ the dialog opens with every sticker (7 Dec), a pack in WhatsApp shows ✓ (9 Dec); not from the new screens |
| P2 | Edit pack (add/remove sticker) → WhatsApp reloads (provider log shows re-query) | Diagnostics events | ☐ |
| P3 | More than 10 packs on the shelf accepted by WhatsApp | add 11+ | ☐ |
| P4 | Second account inside WhatsApp: pack goes to active account; switching + Add again | owner present | ☐ |
| D1 | `pm install-existing --user 95` works | adb | ✅ 5 Nov |
| D2 | `pm grant [--user 95] … INTERACT_ACROSS_USERS` works | adb | ✅ 12 Dec, Android 17 |
| D3 | Companion reads main library over `content://0@…sync` | WhatsApp page: "All 2 ready" | ✅ 12 Dec, Android 17 |
| D4 | Main app opens the companion; clone WhatsApp shows add dialog | Add → Dual | ☐ paused (owner) |
| D5 | Clone WhatsApp reads packs from companion provider, stickers display | owner present | ☐ paused (owner) |
| K1 | Keyboard enabled; test field receives `image/webp.wasticker` commit | `tools/keyboard-check.sh` | ✅ 5 Nov: arrived as a sticker and decoded |
| K2 | WhatsApp composer MIME list captured (owner present; no message sent) | Diagnostics events | ☐ |
| K3 | Keyboard inside Dual Messenger | test field in user 95 | ✅ 5 Nov: the main profile's keyboard serves the clone |
| K4 | Sticker sent via keyboard arrives as a sticker (animated plays) | owner present | ☐ |
| X1 | Discover feed loads, save sticker/pack, pack follows updates | live catalogue | ⚠ feed (24 Dec) and pack save (23 Dec); following updates not seen |
| X2 | Discover infinite scroll reaches the end of a 126-sticker feed (3 pages), footer shown | JVM snapshots | ✅ headless; ☐ on phone |
| R1 | R8 release code: import, provider, Discover, keyboard, photo creator (ML Kit) | `qa` build on phone | ✅ 5 Nov |
| S1 | Shelf: "N of 10", warning past 10, remove with undo | WhatsApp page | ✅ 5 Nov |
| N1 | New Home and Discover wall; a hold opens the preview | live catalogue | ✅ 24 Dec; 9.6% of 880 frames late while scrolling |
| N2 | Send from Home's big row and from the preview | owner present | ☐ |
| N3 | Phone held sideways: tabs at the left, nothing under Android's buttons | turn the phone | ✅ 23 Dec; ☐ the sticker maker |
| N4 | Profile: photo, counts, likes, vault | Profile | ✅ 12 Dec |
| N5 | Send in a sticker without a name; same person after a restart | Profile → Submit a sticker | ✅ 23 Dec |
| N6 | Sticker from a photo (cut-out, caption), a video and text | Create | ✅ 5 Nov, 8 and 9 Dec |
| N7 | Save to the gallery | sticker sheet → Gallery | ✅ 7 Dec; ☐ on Android 9 |
| N8 | Rankings, "For you", pack history, film packs, likes on two phones, smoother long animations | live catalogue | ☐ |
| N9 | 18+ off: none in Discover, a shared link asks first; no network, TalkBack, dark mode, tablet | each main screen | ☐ |
| N10 | Reply finder from a shared screenshot; Tidy packs; merging packs; weekly summary; a ZIP near 300 MB | owner present | ☐ |
| I1 | iPhone: the app builds on a Mac, simulator tests pass | `ios.yml` | ✅ 24 Dec, run 51533732577 |
| I2 | iPhone: everything on a real one | the list in [IOS.md](IOS.md) | ☐ |

## Accounts, sticker types and moderation (TODO 51)

The local database flow in `backend/supabase/test/persona-sticker-flow.test.mjs` uses generated profiles and rows.
It covers account isolation, the public feed and the three-report rule. These checks still need the app and live test setup.

| Owns | Test |
|---|---|
| App, database | Browse with no account. Upload from a guest session without typing an email. Restart and check that the upload stays under the same profile. Sign in with an email on a second profile and verify that neither can see the other’s private uploads. |
| App, factory | Use a still reaction, a wholesome baby sticker, an animated sticker and a clothed 18+ joke. Check that adult content stays out until opt-in and a possible child never goes into the adult lane. Include an invalid file, a duplicate and a taken-down file. |
| Factory, database, admin | Publish a pack from the user lane and a pack from a named StickerDock editorial channel. Confirm their attribution and that their packs stay apart. Use generated accounts and original sample stickers. |
| Admin, database, app, website | Report one sticker in a pack. Repeat the report as the same profile, then report as two other people. Check the sticker and the pack on the app and website. Verify the admin can restore it or remove just that member. |
| Admin, database, app, website | After TODO 48 is built, check the same ticket number across the report and admin, optional email, a reviewed case at 23 hours, and an untouched case at 24 hours that hides its target but leaves the ticket open. |

## Without a phone
- `gradlew :shared:jvmTest :androidApp:testDebugUnitTest`: 505 shared and 58 Android tests (31 Dec 2026, in the `stickerdock-app` repository). Admin: 331 tests (31 Dec 2026, `admin/`, `npm test`).
- UI snapshots: `$env:STICKERDOCK_SNAPSHOTS='1'; gradlew :shared:jvmTest --tests '*UiSnapshotTest*'` renders the
  shared screens to `app/shared/build/ui-snapshots/`. Put six or more WhatsApp-ready `.webp` files in
  `work/dev-feed/stickers` first; the Discover shots also need `tools/dev_discover.py <feed folder>` running.
- Release code paths: `gradlew :androidApp:assembleQa` → `app.stickerdock.qa` (R8 + debug hooks), installable beside
  the dev build. On the owner's phone this app holds his real library: install over it with `adb install -r`, never uninstall it.
