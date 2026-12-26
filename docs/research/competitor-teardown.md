# Competitor teardown — Sticker.ly + open-source makers

**State, 25 Dec 2026:** the WhatsApp contract of Result 2 is built, used on Android and not yet tried on a real iPhone,
and every pack is checked against its limits before it is offered; no regional sticker app has been taken apart.

What the market leader actually does, the exact WhatsApp export contract we must implement, and which
open-source code/patterns we can legally reuse.

Produced 3 Dec 2026 by **read-only static teardown** of two Sticker.ly v3.43.0 APKs plus a shallow read of five
GitHub repos. No app was installed or executed. Reproducible: see [Method](#method--reproducing-this).

---

## Problem (what we needed answered)
1. How does the category leader (**Sticker.ly**, by Snow/Naver) build its app, what features does it ship, and how
   does it monetise — so we know what "good" looks like and what to skip.
2. The **precise contract** for pushing a sticker library into *every* WhatsApp on a phone (consumer, Business,
   clones, second account) — the core of our "WhatsApp everywhere" capability.
3. Which open-source sticker code we can **legally reuse** vs only study, given our rule that v1 (MIT) is reusable but
   StickerVault (GPL) is not ([AGENTS.md](../../AGENTS.md)).

---

## Result 1 — Sticker.ly teardown

### Package & architecture (`com.snowcorp.stickerly.android`)
Clean-architecture, one module per feature, each split `data / domain / ui`:

| Module | Purpose |
| --- | --- |
| `base` | shared data/ui/domain + a dedicated **`whatsapp`** package (export + validation) + logging |
| `main` | pack list, home, **`StickerContentProvider`** |
| `edit` | the sticker editor |
| `giphy_api` / `gif_tab` | GIF search — now backed by **Tenor** (`media.tenor.com`), despite the "giphy" package name |
| `mediapicker` | photo/video picker |
| `share` | share sheet |
| `adp` | push (`AdpMessagingService`, FCM) |
| `adsdk` | ad glue |

- **UI:** Jetpack Compose, fully (≈21.9k code refs). **DI:** Hilt. **DB:** Room with explicit versioned migrations
  (`UserV1 → UserV2_9 → UserV2_20`). **JSON:** Moshi. **Images:** Glide (`StickerlyGlideModule`). **Async:** RxJava +
  Coroutines. **Imaging natives:** OpenCV, libwebp, pngquant, RenderScript toolkit, native filters.
- *Read vs us:* confirms a per-feature data/domain/ui split and Room-style versioned migrations. We intentionally
  diverge on stack (KMP + Compose Multiplatform + SQLDelight + on-device ML Kit).

### Backend surface (from embedded strings)
- API host **`https://api.sticker.ly`**, with a full environment split: `qa-api.sticker.ly`, `qa.sticker.ly`,
  `rc-api.sticker.ly` (release-candidate), `dev-stickerly-services.io.naver.com`.
- CDN **`stickerly.pstatic.net`** (Naver pstatic) for user profile/cover assets.
- Paths seen: `/collection/`, `/user/`, `/v1/events`, `/v2/purchase`, subscription
  `…/subscription-service/api/v1/inAppSubscriptions/account/`.
- Telemetry: Naver **NELO** (`kr-col-ext.nelo.navercorp.com`) + `log.snow.me`.

### Feature set (from UI strings)
- **AI factory + a credits economy:** "AI Image & Video Creation", an **AI Credits** balance you earn or buy
  ("Get AI Credits and create amazing content"), background removal ("Removing background…"), and a **template engine**
  ("Start with a Template", "Premium Templates", "exclusive templates").
- **Animated / video stickers** ("New! Animated stickers").
- **Rewarded-ad unlocks:** "Watch full video to add sticker", "Reward granted! All fonts unlocked for 12 hours."
- **Pack management:** New Pack, **Private Pack**, **Pack code / link** (shareable), Save-to-Pack, Share pack,
  optional WhatsApp number field on a pack.
- **Multi-destination export:** WhatsApp, **Telegram** ("export sticker packs to Telegram as well"), **Signal**.
- **Localisation** heaviest for **Indonesian, Spanish, Portuguese, Turkish, Italian** → their core markets are SEA +
  LATAM, not the US.

### Monetisation (this is most of the app by code volume)
- **Ad mediation via AppLovin MAX**, waterfalling **Mintegral (~8k refs), ironSource (~7.5k), Unity Ads, Vungle,
  Meta Audience Network, Pangle/ByteDance, PubMatic, InMobi, Ogury, Moloco, Fyber**, with **SafeDK** wrapping them.
- Attribution/analytics: **Adjust + Firebase**. Subscriptions via **Play Billing** (`/v2/purchase`, inAppSubscriptions).
- *Takeaway:* Sticker.ly is a free app wrapped in a very heavy ad stack. Our 18+/offline-vault + Discover model is a
  deliberately cleaner alternative — note the contrast in [GROWTH_AND_MONETIZATION.md](../GROWTH_AND_MONETIZATION.md).

### ⚠️ Safety finding — the "MOD"/"Premium" builds are tampered
The owner supplied two repack builds. The genuine Snow code is identical across both, **but** the
`MOD-OTR-(Getmodsapk.com)` build has third-party code **injected**:
- packages `com.android.google.lifeok` + `com.google.android.excon` with class names obfuscated using
  **invisible / Arabic unicode** characters (a malware-hiding hallmark);
- a **fake `InstallReferrerClientgma`** that hijacks install attribution;
- phones home to `getmodsapk.com/api/updates/…`, pulls remote images, and shows **crypto-donation dialogs**
  (base64 blobs decode to "JOIN TELEGRAM", "MOD APK", "Leeapk.com", USDT TRC20/ERC20/BEP20 wallet addresses).

**Rule: never install a cracked/MOD sticker build on the owner's S24.** Static read-only analysis is fine; device
testing uses the Play Store build only.

---

## Result 2 — The WhatsApp export contract (the spec we must hit)

WhatsApp **pulls** stickers from a read-only `ContentProvider` we expose; we never push files. Source of truth is the
official **`whatsapp/stickers`** sample (BSD — the one repo we may copy), and Sticker.ly's own
`WhatsAppPackValidator` enforces the same limits at runtime, so this is cross-confirmed.

### The provider (Android)
- Manifest: `android:exported="true"`, `android:readPermission="com.whatsapp.sticker.READ"`, authority **must start
  with our package name** (enforced in `onCreate`); declare `<queries>` for `com.whatsapp` and `com.whatsapp.w4b`
  (Android 11 package visibility).
- URI scheme (a wire contract — do **not** rename):
  - `content://<authority>/metadata` → all packs (dir cursor)
  - `content://<authority>/metadata/<identifier>` → one pack
  - `content://<authority>/stickers/<identifier>` → sticker rows for a pack
  - `content://<authority>/stickers_asset/<identifier>/<filename>` → the WebP/PNG bytes via `openAssetFile`
  - `getType` returns `image/webp` for stickers, `image/png` for the tray.

### Required cursor columns (exact names)
- **Pack:** `sticker_pack_identifier`, `sticker_pack_name`, `sticker_pack_publisher`, `sticker_pack_icon` (tray
  filename), `android_play_store_link`, `ios_app_download_link`, `sticker_pack_publisher_email`,
  `sticker_pack_publisher_website`, `sticker_pack_privacy_policy_website`, `sticker_pack_license_agreement_website`,
  `image_data_version`, `whatsapp_will_not_cache_stickers` (0/1), `animated_sticker_pack` (0/1).
- **Sticker:** `sticker_file_name`, `sticker_emoji` (comma-joined), `sticker_accessibility_text`.

### Add-pack intent
```
action  = "com.whatsapp.intent.action.ENABLE_STICKER_PACK"
extras  : sticker_pack_id        = <identifier>
          sticker_pack_authority = <our content-provider authority>
          sticker_pack_name      = <pack display name>
```
- Targets: consumer `com.whatsapp`, Business `com.whatsapp.w4b`. If both are installed and neither has the pack, use
  `Intent.createChooser`; otherwise `setPackage(...)` the one missing it. On `RESULT_CANCELED`, the returned intent may
  carry a `validation_error` string extra (dev-only).
- **Reaching "every WhatsApp" = extending this package list.** Snow's own APK additionally targets the clone
  **`com.gbwhatsapp`**. So Dual-Messenger / clone / second-account support is: detect installed WhatsApp-family
  packages and expose the provider + fire the intent at each.

### "Already added?" check
`content://<whatsappPkg>.provider.sticker_whitelist_check/is_whitelisted?authority=<ourAuthority>&identifier=<id>`
→ int column `result` (1 = whitelisted). If WhatsApp isn't installed, treat as true (don't block the UI).

### Hard limits (enforce as the publish gate)
| Rule | Value |
| --- | --- |
| Stickers per pack | **3–30** |
| Sticker image | **exactly 512×512 WebP** |
| Static file size | **≤ 100 KB** |
| Animated file size | **≤ 500 KB** |
| Animation duration / min frame | **≤ 10 000 ms** / **8 ms** |
| Tray icon | **PNG, ≤ 50 KB, 24–512 px** |
| Emoji per sticker | **1–3** |
| Identifier / name / publisher | **≤ 128 chars** |
| Accessibility text | static ≤ 125, animated ≤ 255 chars |
| Pack format | **all-static OR all-animated**, never mixed |
| Identifier charset | `[a-zA-Z0-9_-.' ]`, no `..`, no `/` (traversal guard) |

- **`image_data_version`** is a string bumped whenever a pack's assets change → forces WhatsApp to re-fetch. **This is
  our sync primitive**: keep stable pack IDs, bump the version on any edit, and the library stays in sync across every
  installed WhatsApp.
- `contents.json` is only for static-asset sample apps; a DB-driven app (us) builds the cursors directly and skips it.

### iOS note
No ContentProvider — the pack is passed to WhatsApp as JSON via pasteboard/URL scheme (`tray_image` = base64 PNG,
`image_data` = base64 WebP), same size/count limits. WhatsApp's README warns Apple tends to reject export-only iOS
apps. How our iPhone app does it: [IOS.md](../IOS.md).

---

## Result 3 — What we can take from each repo

| Repo | License | Reuse |
| --- | --- | --- |
| [whatsapp/stickers](https://github.com/whatsapp/stickers) | **BSD** | **Copy-safe with attribution** — the only repo with substantive reusable code |
| [theabbie/sticker.ly](https://github.com/theabbie/sticker.ly) | MIT | Copy-safe, but ~nothing to copy (a stub) |
| [projectGloria/Whatsapp-Sticker-Maker](https://github.com/projectGloria/Whatsapp-Sticker-Maker) | **none** (all-rights-reserved) | **Patterns only** |
| [vidit135g/Sticker_Maker](https://github.com/vidit135g/Sticker_Maker) | **GPL-3.0** | Patterns only |
| [lolocomotive/stickers](https://github.com/lolocomotive/stickers) | **GPL-3.0** | Patterns only |

Treat the three non-copy-safe repos exactly like StickerVault per AGENTS.md: **study, don't copy.**

- **whatsapp/stickers (BSD) — base to lift:** `StickerContentProvider`, `StickerPackValidator`,
  `AddStickerPackActivity`, `WhitelistCheck`, `ContentFileParser`. This is the canonical contract in Result 2.
- **theabbie/sticker.ly (MIT) — correction:** *not* a usable reverse-engineered client. It's one call —
  `GET http://api.sticker.ly/v3.1/status/overview?size=N` (a trending feed), no auth, no search, no upload. Our own APK
  teardown mapped more of Sticker.ly's real backend than this repo. Ignore it for contract work.
- **projectGloria (patterns only) — the best engineering reference:**
  - **Hardened provider:** read-only (throws `SecurityException` on insert/update/delete and on non-`"r"` open modes),
    canonical-path containment check (`file.parentFile == expectedParent`), filename whitelist from the DB, and it
    exposes **at most 10 packs**, only those explicitly marked `exposed` with zero validation issues.
  - **Non-destructive storage:** keeps **originals + edit instructions separate** from the generated 512×512 WebP, so
    re-edits don't degrade and deleting a source download doesn't break a pack. *Direct fit for our factory stages
    (recaption / cutout / motion / remake).*
  - **Encoding:** vendored **libwebp 1.6.0 via C++/JNI**; incremental animated-WebP encode with cooperative
    cancellation and **quality↓ / framerate↓ backoff** to hit 500 KB/10 s; byte-preserves already-compliant WebP
    instead of recompressing.
  - **Mixed packs:** wraps still stickers as **two identical animation frames** (no re-encode) so a pack stays
    uniform-format rather than being rejected.
- **vidit135g (GPL, patterns):** essentially *the BSD sample + a cutout editor* (magic brush `DrawView` + auto removal
  in a `backgroundRemover/` package). Its `ExploreFragment` is an empty stub — **no Discover, no remote API at all**;
  storage is local files only. Shows the minimal "fork sample + add cutout" path. Build our own cutout (we use ML Kit).
- **lolocomotive (GPL, patterns, Flutter):** cleanest small example of a **JSON pack model** + **ZIP interchange** —
  it imports/exports `.zip`, **`.wastickers`** and **`.stickify`** (all "a ZIP of images + a simple manifest"), a
  cheap format for **library backup/sync**. Also: tray auto-generated as 96×96 PNG on export; "quick mode" where
  sharing an image into the app adds it straight to WhatsApp; export via the `whatsapp_stickers_plus` plugin.

---

## Regional map (lighter — from a web survey, soft on hard rankings)
Third-party sticker-app download data mostly sits behind paid analytics, so treat this as direction, not ranking.
- **Global / US:** Sticker.ly is the category king and our north star (publish → Discover → reuse, + AI factory).
- **Russia / CIS:** sticker culture runs through **Telegram** — anyone publishes a pack via the `@Stickers` bot, every
  pack is a shareable `t.me` link, stickers import cross-app via API. That link-share + cross-app model is our
  "WhatsApp everywhere + Discover" vision, already proven. WhatsApp is still Russia's #1 messenger (Sept 2025).
- **MENA / Saudi:** content-driven — **Gulf-themed, Islamic/Arabic calligraphy, Arabic-text** packs (one app
  advertises "1000+ Islamic packs"), monetised via premium-pack IAP. → first-class Arabic/Islamic/Gulf Discover lanes.
- **India (big WhatsApp-sticker market):** regional-language + Bollywood/meme packs (Sticker Babai, StickersByHike).
  Reinforces [pack-curation-india.md](pack-curation-india.md) and our "publish collected memes/stills with credit".

---

## What StickerDock has of this
Android, in `app/androidApp/src/main/kotlin/app/stickerdock/android/whatsapp/`:
- **Targets** (`WhatsAppDirectory.kt`): `com.whatsapp` and `com.whatsapp.w4b`, in the phone's own profile and in a Dual
  Messenger profile. That copy has the same package name, so it needs our app in its profile, not a longer list. Clones
  with their own name, like `com.gbwhatsapp`, are not in the list.
- **Provider** (`WhatsAppStickerProvider.kt`, `StickerSource.kt`): read only. A file is found by pack and sticker id,
  never by a path, and nothing from the vault is served. The number of packs has no cap.
- **Limits** (`WhatsAppValidator.kt`): the pack is read through our own provider, the way WhatsApp reads it, and checked
  against the table above.
- **Sync:** pack ids stay, and every change raises the version that WhatsApp sees as `image_data_version`.
- **Pack files:** `.wastickers` and ZIP go in and out.
- **Missing:** the original picture and the editing steps of a sticker made in the app are not kept, so it can't be
  edited again later.

## Open question
- Worth tearing down a regional leader (an Arabic/Islamic or Indian-regional app) with the same pipeline to compare
  content taxonomy? Owner can drop an APK anytime.

---

## Method / reproducing this
- **Tooling-free:** no apktool, jadx or aapt was used. A pure-stdlib Python script opens the APK as a zip **in memory**
  and extracts the AndroidManifest string pool (permissions, components), the DEX string tables (SDK fingerprint, API
  hosts, feature/event strings) and the `resources.arsc` global string pool (UI labels). Run Python with `-I` on
  untrusted APKs; never execute or install them.
- **Gotcha:** an Uptodown "download" (`uptodown-com.<pkg>.apk`) is the Uptodown store client (`com.uptodown`), **not**
  the target app. Use APKMirror/APKPure or `adb pull` for the genuine package.
- The script and the string dumps of this run were not kept.

## Sources
- [whatsapp/stickers](https://github.com/whatsapp/stickers) ·
  [theabbie/sticker.ly](https://github.com/theabbie/sticker.ly) ·
  [projectGloria/Whatsapp-Sticker-Maker](https://github.com/projectGloria/Whatsapp-Sticker-Maker) ·
  [vidit135g/Sticker_Maker](https://github.com/vidit135g/Sticker_Maker) ·
  [lolocomotive/stickers](https://github.com/lolocomotive/stickers)
- Sticker.ly: [Play Store](https://play.google.com/store/apps/details?id=com.snowcorp.stickerly.android) ·
  [mwm.ai feature listing](https://mwm.ai/apps/sticker-ly-sticker-maker/1458740001)
- Regional: [Telegram Stickers docs](https://core.telegram.org/stickers) ·
  [Moscow Times — WhatsApp in Russia](https://www.themoscowtimes.com/2025/09/22/whatsapp-still-russias-most-widely-used-messenger-despite-video-call-restrictions-a90584/pdf) ·
  [Malavida — Sticker Babai](https://www.malavida.com/en/soft/sticker-babai/android/) ·
  [YourStory — StickersByHike](https://yourstory.com/2021/01/unicorn-hike-stickers-whatsapp-telegram-separate-app)
