# How the app is built

## The parts
- `shared/` (KMP: Android, iOS, JVM tests): `core/` WebP parsing (simple + extended + animated), animated muxer,
  WhatsApp rules, SHA-256, tags/emoji; `library/` SQLDelight sticker-first DB + rules; `discover/` client and saver;
  `creator/` sending stickers in; `sync/` likes and cloud backup; `ui/` Compose Multiplatform screens; `host/` interface
  the platform implements; `imports/` how a ZIP becomes packs; `create/` the iPhone's sticker maker (Android has its
  own, with the same layout). `skiaMain`, for iOS and the JVM tests: moving pictures and `.tgs`/`.was` with Skia.
- `androidApp/`: `whatsapp/` provider (WhatsApp contract) and directory (targets, whitelist, intents); `dual/`
  companion mode, sync provider, cross-profile launch; `keyboard/` IME; `create/` sticker maker; `imports/` SAF folder
  importer, archives, WorkManager job; `export/` .wastickers and backup; `media/` normalizer, tray maker; `tags/` words.
- Versions follow JetBrains' KMP-App-Template (AGP 9.1, Kotlin 2.4.10, CMP 1.11.1, Gradle 9.6.1).

### WhatsApp delivery model
- **Shelf**: packs flagged `on_shelf` with 3–30 live stickers are what our provider lists. Adding a pack puts it on
  the shelf. Each change bumps `data_version` (= `image_data_version`) and notifies observers.
- **Companion** (any other Android user/profile): same APK installed with `pm install-existing --user N`, both copies
  granted `INTERACT_ACROSS_USERS` (development permission, adb-grantable). The companion's provider proxies to the
  main copy's `SyncProvider` at `content://0@<app>.sync/…` (signature permission), so the clone WhatsApp sees the one
  library. Requests to add a pack in the clone are queued in the main copy and executed by the companion.
- **Opening the companion**: with `CrossProfileApps` where the phone lists the clone. One UI 8.5 (S24 Ultra) doesn't, so
  the main copy asks `content://<user>@<app>.sync` with a cross-user `call("whoami")` and opens the companion with an
  `ACTION_SEND` of type `application/vnd.stickerdock.request`, which Android forwards parent → clone.
  `CompanionRelayActivity` is disabled in the main copy, so the intent can only land in the companion (a system chooser
  may appear first).
- **Keyboard**: AOSP binds keyboards per profile (Android 10+), but on One UI 8.5 the Dual Messenger clone uses the
  main profile's keyboard (verified: commit from user 0 decoded in a user-95 field via `content://0@…`). So the main
  copy's keyboard already covers Dual Messenger; the companion keyboard is the fallback for OEMs that bind per profile.
- The companion can also send its profile's WhatsApp sticker folder to the main library (`incoming` insert +
  `begin_import`/`finish_import` calls), so both accounts' stickers end up in one deduplicated library.

### Import pipeline
`DocumentTree` (one DocumentsContract query per folder) → `StickerNormalizer` (valid WhatsApp WebP kept
byte-exact; static images re-encoded to 512² ≤100 KB; animated: container repair `AnimatedWebpFixer` for nearly-512
canvases, otherwise `AnimatedReencoder` = Fresco decode + composite + scale + Android WebP encode + shared muxer;
GIFs → animated) → `Library.addSticker` (SHA-256: the same file comes in once) → `packImported` (original pack names
with ≥4 stickers become packs; the rest merge into "From WhatsApp" packs of 30, static/animated apart).

Lookalikes are not left out: the same picture with another caption is another sticker. The duplicate finder shows them
(dHash; moving ones must also match in frame count and duration), and the person decides.

### Sticker files in a ZIP ("Open a sticker file")
A ZIP may hold WebP, `.tgs` and WebM files, as a pack saved from Telegram does. `Library.importWholePack` saves them as
local packs of at most 30, still and moving apart.
- Still WebP: the normal import path on both phones.
- `.tgs` (Lottie): Android draws it with the Lottie library already used for WhatsApp's `.was`; iPhone with Skia.
- WebM video: one without transparency goes through the video converter. Android's reader drops the transparency of a
  see-through one (a second VP9 picture beside each frame), so `core/WebmVideo` takes both pictures out of the file and
  `media/Vp9Decoder` runs two decoders side by side. A phone that can't do it leaves the sticker out and counts it; the
  iPhone leaves out all videos.

`ArchivePlan` decides the packs from the files' hashes, whatever the ZIP is called, so opening it again completes the
packs it already has. Converted files are remembered by hash (`Library.convertedSticker`) and not converted twice. Files
that can't be used are counted in the result.

### Words for stickers that arrive without any (auto tags)
Received WhatsApp stickers are named like `STK-20241027-WA0008` and carry at most three emojis. (On 5 Nov 2026, 791 of
793 on the owner's phone had no words at all, so search found nothing.) On Android, `AutoTagWorker` runs after imports,
at app start and on "Read now". It reads each sticker on the device with ML Kit, whose models come from Google Play
services; nothing is uploaded:
- Latin and Devanagari text recognition, on a mid-grey background so white captions with black outlines both read;
- image labels.

The iPhone reads text only, with Apple's Vision, in small batches while the app is open.

`core/AutoTags` turns what was read into search words:
- the caption text;
- a rough Devanagari→Latin romanization, so typing "kya baat" finds "क्या बात";
- Hinglish words for labels ("Smile" → khush) and for WhatsApp's emojis (😡 → gussa, angry).

They go to `sticker.auto_tags` and `auto_caption`, apart from the person's own tags and name. The caption is shown as
the name only when the sticker has none, or only a file name. File names never show as names
(`AutoTags.isMachineName`), including in WhatsApp's accessibility text and the companion keyboard. A higher
`AutoTags.VERSION` makes the app read every sticker again.

## Learned on the phone
- WhatsApp's own sticker folder holds only stickers that went through a chat, never whole packs. No app can remove a
  pack from WhatsApp.
- A test build needs `-PdiscoverUrl` and `-PdiscoverAnonKey`, or Discover stays empty.
- The app can't read files that adb made in its media folder. Stream them in with `run-as <package>`.
- Logs: `adb logcat -s StickerDock`.
- Debug and QA builds take commands (`DebugCommandReceiver.kt`):
  `adb shell am broadcast -a app.stickerdock.debug.COMMAND -p app.stickerdock.dev --es cmd stats`. For the QA build write `-p app.stickerdock.qa`.
  Also `import` (`--es dir <name>`; add `--es root internal` for files streamed in), `shelf` (`--es pack <id> --ez on true`), `shelf_some`,
  `provider_selftest`, `probe`, `companion_import`, `autotag`. `wipe` empties the library: never on the owner's phone.
- On the owner's phone the second WhatsApp runs as Android user 95, the secure folder as 150. The cross-user permission
  is given with `adb shell pm grant [--user 95] <package> android.permission.INTERACT_ACROSS_USERS`.
- After testing give the phone its normal sleep back: `adb shell svc power stayon false`. Never clear the app's data on
  the owner's phone.
- Cloud AI runs only in the factory; the app uses only AI that runs on the phone.
- The backup format must stay readable by older and newer versions.
- Design drafts in Figma: [screens](https://www.figma.com/design/Rz7nYnHwKQQGpOIj4Uq25E) and
  [prototype](https://www.figma.com/make/SBSs92peUmh68cc64qyNg2/StickerDock-Prototype).
