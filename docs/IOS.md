# StickerDock on iPhone

The iPhone app is the same Kotlin Multiplatform library and Compose UI as Android (`app/shared`), plus an iOS
host (`app/shared/src/iosMain`) and a thin SwiftUI shell (`app/iosApp`). It does what Android's app does, apart from
"What stays impossible on iPhone" and "Known gaps" below.

**Nobody has seen it on a real iPhone yet.** Say so until a device check has been done. The newest `ios.yml` run that
passed is 51533732577 of 24 Dec 2026 (commit 39e8e6e): the whole app, Swift included, builds on a Mac and the simulator
tests pass. What came later, mainly sending in a sticker, compiles on the PC and waits for the next Mac run.

## Files

| Path | What |
| --- | --- |
| `app/shared/src/iosMain/kotlin/app/stickerdock/ios/MainViewController.kt` | `MainViewController()` (Compose UI + iOS host) and `openUrl(url)` for everything iOS opens the app with: files, `stickerdock://pack/<id>`, `stickerdock://reply`; short messages |
| `.../ios/IosGraph.kt` | Database driver, `Library`, sticker files, prefs (NSUserDefaults), Discover, sync and creator clients from Info.plist, event log |
| `.../ios/IosHost.kt` | `HostActions` for iOS: WhatsApp, imports (queue, progress, pause, resume), send and save, creators, profile photo, reply finder, reading words, keyboard, backup, diagnostics, maintenance |
| `.../ios/Presenter.kt` | File and photo pickers, share sheet, alerts, action sheet, the app's Settings page |
| `.../ios/PhotoLibrary.kt`, `FolderBookmark.kt` | Saving to Photos (add-only); remembering the folder of a paused import |
| `.../ios/IosCreatorPhone.kt` | Sending in a sticker: the file picker and the remembered creator |
| `.../ios/create/` | What the shared sticker maker (`commonMain/.../create/`) needs from iOS: pickers, cut-out (Vision), video frames, WebP encoder (Skia's libwebp) |
| `.../ios/text/`, `.../ios/reply/` | Text recognition (Vision), the queue that reads words on stickers; the Share extension's inbox |
| `.../ios/keyboard/` | Copies the library to the App Group folder for the keyboard |
| `.../ios/NativeIo.kt`, `Images.kt` | NSData ↔ ByteArray, memory-mapped file reader, POSIX file writer, folders; tray PNG, dHash, PNG and GIF copies, downscaled photos |
| `.../ios/whatsapp/` | Pasteboard payload builder + pre-flight checks (pure Kotlin), sender (UIPasteboard + `whatsapp://stickerPack`) |
| `.../ios/imports/` | Archive import (all Android formats), folder import with the resumable journal, WebP checks (pure Kotlin) |
| `.../ios/export/Archives.kt` | `.wastickers` pack share and library backup writers (pure Kotlin) |
| `.../ios/zip/` | ZIP reader/writer (pure Kotlin) and raw-DEFLATE through the system zlib |
| `app/shared/src/iosTest/` | Simulator tests: ZIP (incl. a `java.util.zip` fixture), imports, backup round trip, WhatsApp JSON, UIKit images, keyboard copy, reply inbox, sticker maker, creator |
| `app/iosApp/project.yml` | XcodeGen spec (`xcodegen generate` → `StickerDock.xcodeproj`, not committed) |
| `app/iosApp/iosApp/` | `StickerDockApp.swift`, `ContentView.swift`, `Info.plist`, `StickerDock.entitlements` (App Group), `Assets.xcassets` (app icon), `PrivacyInfo.xcprivacy` |
| `app/iosApp/Keyboard/`, `app/iosApp/Share/` | Keyboard and Share extensions (Swift only) |
| `.github/workflows/ios.yml` | macOS CI: framework link, unsigned simulator app build, check of both extensions, simulator tests |

## How the iPhone host works

- **Library**: SQLite `Library/Application Support/databases/library.db` (SQLDelight native driver, foreign keys on,
  same schema and migrations as Android). Sticker files `Library/Application Support/stickers/<id>.webp`, written
  atomically with `NSFileProtectionCompleteUntilFirstUserAuthentication`. Ids are lowercase UUIDs, clock is epoch ms.
  Week-old soft-deleted stickers are purged at launch; followed Discover packs refresh at launch at most every 12 h.
- **Prefs**: `NSUserDefaults`, keys prefixed `settings.`.
- **Discover**: Info.plist `StickerDockDiscoverURL` / `StickerDockDiscoverKey`, filled from the build settings
  `STICKERDOCK_DISCOVER_URL` / `STICKERDOCK_DISCOVER_KEY` (empty by default = offline). Pass them on the
  `xcodebuild` command line or in an untracked `*.local.xcconfig`; never commit keys. (In an xcconfig, `//` starts a
  comment: write `https:/$()/host`.)
- **Send and save**: one or more stickers through the share sheet (as WebP, or PNG for still ones), a Discover sticker,
  a pack file to Files, stickers to Photos (PNG; moving ones as GIF, because Photos shows only the first picture of a
  moving WebP). Vault stickers and packs are refused everywhere. A sticker counts as used only when the sheet reports it
  was sent.
- **Making stickers**: from a photo, a video or GIF, or text. The result goes to "My creations" or "My moving
  creations", as on Android.
- **Profile photo**: picked with the system photo picker (no permission), scaled to 640 px, kept in the app's own
  folder; only its file name is remembered, because iOS moves the app folder on updates.
- **Find a reply**: reads a screenshot with Vision on the phone. Text or a picture shared from another app arrives
  through the Share extension: it writes one file to `reply-inbox/` in the App Group `group.app.stickerdock`, and the
  app takes the newest when it opens or comes to the front, then deletes them. Shares older than a day are dropped.
- **Words on stickers**: read with Vision in small batches while the app is open, not during an import, and not in Low
  Power Mode unless "Read now" was tapped. English and other Latin text always; Hindi and Marathi only when this iOS
  version lists them (checked at run time, shown in diagnostics). Pictures are not described on iPhone, only read.
- **Submit a sticker** (Profile): the same dialog as on Android (`creator/CreatorPanel.kt`). A WebP comes from the Files
  picker. The creator is kept in `creator/account.json` in the app's folder, which is left out of backups.
- **Keyboard**: a separate extension that shows the library copy in the App Group. Tapping a sticker copies it; the
  person pastes it. It needs Allow Full Access for that. Vault stickers are never copied to it.
- **Backup**: the same format as Android, with or without the private vault, and restoring either.
- **Sync**: likes and the online copy use the shared `SyncManager` with the Discover address and key. Off until turned on
  in Settings; vault stickers are left out.
- **Wording**: `HostActions.whatsAppFollowsEdits`, `knowsKeyboardState` and `canOpenWhatsAppFolder` are false on iPhone;
  the WhatsApp and pack screens use them to leave out what is only true on Android.

### Imports

| Entry | Picker | Notes |
| --- | --- | --- |
| ZIP, .wastickers or backup | Files picker (ZIP and `.wastickers`), copies | Several files are imported one after another |
| Drawn stickers | Any of these | Telegram `.tgs` and WhatsApp `.was` become moving stickers (still ones when nothing moves) |
| Photos and images | Photos picker or Files picker, copies | JPG, PNG, HEIC, GIF and WebP; anything that isn't a valid sticker yet is converted |
| From this phone's WhatsApp | Files picker (folder), in place | iPhone apps cannot open WhatsApp's own sticker folder: a one-time note explains this; pick a folder copied from an Android phone or a computer. A paused import continues or finishes from the Home card |
| Open in StickerDock | Files, Mail, share sheet | `.wastickers` and `.zip`; files are read in place (security-scoped) |

Archive formats are the Android ones, unchanged: `manifest.json` with schema `stickerdock.library.v2` (backup),
`stickerdock.pack.v2` (pack share), StickerDock v1 backups (`packs[]`, v1 MATURE packs become vault packs) and
plain ZIPs of images (grouped by WhatsApp EXIF pack name, else folder). Limits: 5 000 files, 5 MB per file and 300 MB
per archive; a StickerDock backup has no limit on count or total size. Oversized or damaged entries are skipped, and a
shared pack's 18+ rating is kept. The cover of a pack is found again by its content.

Folder imports use the same `import_session` / `import_item` journal as Android: cancelling (or iOS ending the
background time, or the app being closed) pauses the import. The folder is remembered with a security-scoped bookmark,
so Resume continues where it stopped; if the folder has moved, iOS asks for it again. Hidden files and
iCloud placeholders (files not downloaded to the iPhone) are skipped.

Imports run on a background thread; the app asks iOS for extra background time so a short switch to another app
doesn't stop them. Copies the system made for the app (picker copies, `Documents/Inbox`) are deleted after import;
the user's own files are only read.

### Sending to WhatsApp

Exactly what WhatsApp's official iOS sample does (github.com/WhatsApp/stickers, `iOS/`: `Interoperability.swift`,
`StickerPack.swift`, `Limits.swift`):

1. Pre-flight in Kotlin (`WhatsAppPayload.problems`): pack id characters, name and publisher 1–128 characters,
   3–30 stickers, every sticker a 512 × 512 WebP within the size limit (static ≤ 100 000 bytes, animated
   ≤ 500 000 bytes, frames ≥ 8 ms, ≤ 10 s, same kind as the pack), 1–3 emojis, tray exactly 96 × 96 PNG ≤ 50 KB.
2. JSON: `identifier`, `name`, `publisher`, `tray_image` (base64 PNG), `animated_sticker_pack: true` (animated packs
   only, as in the sample), optional `ios_app_store_link` / `android_play_store_link` (build settings
   `STICKERDOCK_APP_STORE_LINK` / `STICKERDOCK_PLAY_STORE_LINK`), `stickers: [{image_data, emojis, accessibility_text}]`.
   The tray icon is rendered from the cover sticker (UIImage decodes WebP on iOS 14+).
3. `UIPasteboard.general.setItems([["net.whatsapp.third-party.sticker-pack": json]], localOnly, expires in 60 s)`,
   then `UIApplication.open("whatsapp://stickerPack")`. `canOpenURL("whatsapp://")` (needs
   `LSApplicationQueriesSchemes: whatsapp`) decides whether the single "WhatsApp" target is ready.

## What stays impossible on iPhone

- **No live updates.** WhatsApp stores its own copy of the pack. Edits in StickerDock don't reach it; send the pack
  again. Whether WhatsApp then replaces the old copy or adds another is WhatsApp's choice: check on a device.
- **No "added" state.** iOS gives no way to ask WhatsApp which packs it has, so the app never shows a pack as added.
- **No choice between WhatsApp and WhatsApp Business.** Both register `whatsapp://`; iOS decides which one opens.
  StickerDock shows one "WhatsApp" target.
- **No clone or second-account targeting.** iOS has no Dual Messenger/clone profiles, and an app can't pick an
  account inside WhatsApp.
- **One pack per send**, through the pasteboard; nothing runs in the background and there is no ContentProvider.
- **No access to WhatsApp's files.** Received stickers can't be imported from WhatsApp on iPhone; use a backup,
  `.wastickers` files or a folder copied from Android.
- **Whether the keyboard is on.** iOS doesn't tell the app, so the app explains the steps and never claims it is on or off.
- **Sending a sticker straight from the keyboard.** A keyboard can only insert text; pictures go through copy and paste.
- **Choosing the keyboard for the person**, or opening the exact Settings page for it: the app opens its own page.

## Known gaps

- WebM video stickers (Telegram) can't be read on iPhone. An import counts them and says so.
- Web links shared from Safari and other apps don't arrive.
- Text recognition works only while the app is open; there is no background job as on Android.
- ZIP writing is STORED only and without ZIP64: at most 65 535 files and 4 GB per archive. Reading supports STORED,
  DEFLATE, data descriptors and ZIP64; encrypted archives are rejected.
- iPhone only (`TARGETED_DEVICE_FAMILY = 1`); arm64 simulator only (no Intel Macs).
- Moving stickers are played by our own Skia decoder (`skiaMain`, `MovingPictures`); it is tested on the PC, not on an iPhone.
- Installing with AltStore or Sideloadly re-signs the app and may drop the App Group. Then the keyboard has no stickers
  and shared messages don't arrive; the app says the keyboard isn't part of this install. The rest works.
- Saving is called "gallery" in the menus, as on Android; the iPhone calls it Photos.

## Build

### CI: `.github/workflows/ios.yml` (macos-15; pushes/PRs touching `app/shared`, `app/iosApp` or the Gradle setup, or manual)

GitHub is short of Macs: on 24 Dec 2026 two runs waited 15 minutes and never started. So changes to Android alone don't
start this workflow. Mac minutes are free in a public repository; in a private one each counts ten times.

1. JDK 21 (Temurin, or Azul when Temurin's site is down), Gradle cache, newest stable Xcode on the runner (Kotlin 2.4
   targets the Xcode 26 SDKs; macos-15 defaults to 16.4).
2. `./gradlew :shared:linkDebugFrameworkIosSimulatorArm64`.
3. `brew install xcodegen`, `xcodegen generate` in `app/iosApp`.
4. `xcodebuild build -scheme StickerDock -destination 'generic/platform=iOS Simulator' ARCHS=arm64 CODE_SIGNING_ALLOWED=NO`;
   the target's pre-build script runs `./gradlew :shared:embedAndSignAppleFrameworkForXcode` from `app/`.
5. Both extensions must be inside the app, with its version number; iOS ignores them otherwise.
6. `./gradlew :shared:iosSimulatorArm64Test`: iosTest on the simulator (also runs when step 4 or 5 failed).

Nothing is signed, uploaded or deployed. `app/gradlew` is committed without the executable bit, so CI runs
`chmod +x` and the Xcode script calls it through `/bin/sh`.

### Type-check on Windows (no Mac)

Kotlin can compile iOS klibs on Windows (no linking, no simulator tests). This catches compile errors in
`iosMain`/`iosTest` against the real iOS platform libraries before CI (first run downloads ~400 MB of Kotlin/Native):

```powershell
. .\tools\dev-env.ps1; cd app
.\gradlew.bat :shared:compileKotlinIosArm64 :shared:compileTestKotlinIosArm64 -Pkotlin.native.enableKlibsCrossCompilation=true
```

### On a Mac

Requirements: Xcode 26.x, JDK 21, the Android SDK (Gradle configures the Android modules too; the Xcode script
falls back to `~/Library/Android/sdk`), XcodeGen (`brew install xcodegen`).

```sh
cd app
./gradlew :shared:iosSimulatorArm64Test      # optional
cd iosApp && xcodegen generate && open StickerDock.xcodeproj
```

Run the `StickerDock` scheme on an iPhone simulator. For a device, set your team in `DEVELOPMENT_TEAM`
(project.yml or Xcode → Signing). The project gives Gradle only 2 GB, for the 8 GB Windows PC. If linking runs out of
memory, put `org.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1g` in `~/.gradle/gradle.properties`, as CI does.

## Install the latest build on an iPhone

Every push to `main` that changes `app/` or `contracts/` builds an unsigned device `.ipa` in
`.github/workflows/release.yml` and attaches it to the rolling
[`latest` release](https://github.com/dvajjala-ui/stickerlyv2/releases/tag/latest) as
`StickerDock-ios-unsigned.ipa`. iOS only runs signed apps, so the file needs signing on the way in:

1. Install [AltStore](https://altstore.io) or [Sideloadly](https://sideloadly.io) on a PC or Mac. Both sign with your own
   Apple ID; a free ID allows 3 apps, and each install lasts 7 days before it needs a refresh.
2. Download the `.ipa` from the README link, connect the iPhone, and sideload it with your Apple ID.
3. On the iPhone, trust the developer profile (Settings → General → VPN & Device Management) and turn on Developer Mode
   if iOS asks.

TestFlight replaces all of this once there is an Apple Developer account (below). Until then the build is a preview.

## Needs a Mac and an Apple developer account

- Signing and provisioning (team id, the `app.stickerdock` bundle id), running on an iPhone.
- TestFlight / App Store: review of `PrivacyInfo.xcprivacy`. It declares UserDefaults, file timestamps, boot time and
  disk space, no tracking, and the data a person can choose to send: email, account id, stickers and their words, likes.
  The App Store privacy answers must say the same. Also export compliance (`ITSAppUsesNonExemptEncryption = false`: HTTPS
  only), age rating and App Review rules for the 18+ lane and any user-generated content, and the App Store link for
  `STICKERDOCK_APP_STORE_LINK`.
- The App Group `group.app.stickerdock` registered for the app and both extensions.

## Device checks before claiming anything

1. First launch (Compose UI, no Info.plist errors), app icon, dark mode, turning the phone sideways.
2. Import an Android backup, a `.wastickers` file (Files, and "Open in" from a WhatsApp chat or Mail), a ZIP of
   WebP stickers, and a folder of WebP stickers (pause halfway, Resume, Finish; close the app halfway and open it again).
3. Add a static pack and an animated 30-sticker pack (largest pasteboard payload) to WhatsApp; repeat with only
   WhatsApp Business installed and with both installed (which app opens?).
4. Send the same pack again after editing it: replaced or duplicated in WhatsApp?
5. Share a pack (AirDrop/Files) and import it on Android; export a backup to Files and restore it on Android.
6. 18+ gate, vault, Discover (if configured), diagnostics text.
7. Make a sticker from a photo, a video and text; import a JPG, a PNG, a HEIC and a GIF.
8. Send one sticker to a chat; save a still and a moving one to Photos (does the GIF move?); save a pack file.
9. Set, change and remove the profile photo; update the app and check the photo is still there.
10. Find a reply from a screenshot in English and in Hindi; share a message and a picture from WhatsApp to StickerDock.
11. Search for a word printed on a sticker. Does diagnostics say Hindi is read?
12. Turn on the keyboard with Allow Full Access; paste a still and a moving sticker in WhatsApp: as sticker or as photo?
13. Back up with the vault, restore on another phone, and check the vault pack is still private.
14. Submit a sticker (Profile) with the file picker; close the app, open it again: is it still the same creator?

## Code that could still be shared

- Short messages (`HostActions.showMessage`): the iPhone draws an overlay above the bottom bar, Android uses a Toast. The
  shared Scaffold could show them.
- The pure-Kotlin ZIP, archive import and export, and WhatsApp JSON in `iosMain`. In `commonMain` both phones would use
  them and `jvmTest` would cover them. What decides the packs of a ZIP (`imports/ArchivePlan.kt`) is shared already.
