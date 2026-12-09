# Copying the Sticker.ly library off an Android phone: feasibility, legality, and licensed alternatives (as of Dec 2026)

> Scope note: research-only brief. All web facts dated; third-party app-intelligence numbers are estimates and are flagged as such. "Unverified" items name the exact on-device check that would settle them. The owner's phone is a non-rooted Galaxy S24 Ultra (Android 14/15, One UI). Sticker.ly = `com.snowcorp.stickerly.android`, published by NAVER Z Corporation.

---

## Key Question 1 — Sticker.ly's scale and user base

### Takeaway
No official Naver Z / Snow user figures surfaced; the usable numbers are third-party estimates. As of early Dec 2026 Sticker.ly is a large app — on the order of ~310–345M lifetime Android installs and roughly 14–24M monthly active users — but no India-specific split and no library-size count (number of packs/stickers on the server) could be sourced.

### Cited Findings
- AppGoblin (crawled **7 Dec 2026**): **343.5M total installs**, **~23.7M MAU (estimate)**, **$1M+/mo revenue (estimate)**, **4.56★**, **2.4M ratings**; store last updated **2 Dec 2026**; first released **12 Apr 2019** — [AppGoblin](https://appgoblin.info/apps/com.snowcorp.stickerly.android)
- A second AppGoblin snapshot shows **~312.9M installs** and **14.3M MAU**, and ~**307.4M installs / 2.2M monthly installs** on another view — these differ by snapshot/date and should not be combined — [AppGoblin trends](https://appgoblin.info/apps/com.snowcorp.stickerly.android/trends)
- iOS listing (AppGoblin): **~84.1M installs**, **6.9M MAU** — [AppGoblin iOS](https://appgoblin.info/apps/1458740001/keywords)
- Publisher is **NAVER Z Corporation**; the app copyright line reads "© 2019 SNOW Inc." — [Apptopia](https://apptopia.com/ios/app/1458740001/about)
- Statista (AppTweak data) tracks Sticker.ly Android downloads Q1–Q3 2025, but the actual values are paywalled/hidden in results — [Statista](https://www.statista.com/statistics/1650802/stickerly-sticker-maker-app-downloads-on-android-devices-worldwide)

### Inferences
- Sticker.ly is clearly a top-tier sticker app by install base, which raises the stakes of any bulk copy (large, actively-moderated UGC catalogue owned by a well-resourced company).
- The "whole library" the owner imagines lives on Sticker.ly's servers and is far larger than anything on one phone; nothing on-device represents the full catalogue (see Q2/Q7).

### Gaps
- No India download/MAU share (would need Sensor Tower / AppTweak / data.ai or Naver investor disclosures).
- No count of total packs/stickers in Sticker.ly's catalogue from any source.
- A Korean-language `mt.co.kr` article dated 1 Dec 2026 appeared in results but was not fetched; may contain Naver Z figures.

---

## Key Question 2 — The `com.whatsapp.sticker.READ` permission: protection level, can a third-party app hold it, and the StickerDock internal conflict

### Takeaway
The **protection level of `com.whatsapp.sticker.READ` is not published anywhere public** — the WhatsApp/stickers GitHub repo only sets the *provider's* `readPermission` attribute, never the `<permission>` *definition*, which lives in WhatsApp's own closed manifest. So whether a self-signed third-party app (StickerDock) can read Sticker.ly's provider cannot be settled from documentation alone; it must be read off the device with `dumpsys`/`pm`. StickerDock's code comment asserts the level is **normal** and reports an empirical success; the project TODO asserts Sticker.ly "answers WhatsApp only." These are reconcilable only on the phone.

### Cited Findings
- The WhatsApp Android sample requires the sticker ContentProvider to be `android:exported="true"` with `android:readPermission="com.whatsapp.sticker.READ"`; a pack is "identified by the combination of the authority and identifier." The README does **not** state who defines the permission or its protection level — [WhatsApp stickers Android README](https://github.com/WhatsApp/stickers/blob/master/Android/README.md)
- The consumer-side whitelist provider is `com.whatsapp.provider.sticker_whitelist_check`, and per the README "Your app can only query whether the packs it provides have been added" — it does **not** allow checking other apps' packs — [WhatsApp stickers Android README](https://github.com/WhatsApp/stickers/blob/master/Android/README.md)
- Android base rules: `normal` is the default protection level; a `signature` permission "is granted only if the requesting app is signed with the same certificate as the app that declared it" — [Android permission element docs](https://developer.android.com/guide/topics/manifest/permission-element)
- Google's own custom-permission guidance: with `normal`, "most apps can request and get the permission," and such levels "provide little security"; also warns a different app can declare a same-named permission with a different protection level — [Android custom permissions risk](https://developer.android.com/privacy-and-security/risks/custom-permissions)
- Android enforces the read permission when the provider is first retrieved and on each operation; "If the requesting app doesn't have either permission, a SecurityException occurs" — [Android restrict interactions](https://developer.android.com/training/permissions/restrict-interactions)
- Two separate web searches for the shipped protection level returned **no** source; both recommend decompiling the installed WhatsApp APK or running `dumpsys package com.whatsapp` to read it directly — [search result summary, WhatsApp manifest query](https://developer.android.com/privacy-and-security/risks/custom-permissions)
- StickerDock's own code (`app/androidApp/.../imports/OtherApps.kt`, line 22) comments the permission is "protection level normal, so we hold it too," requests `com.whatsapp.sticker.READ`, and queries other apps' providers via `metadata`, `stickers/<pack>`, `stickers_asset/<pack>/<file>` — the comment's owner report (8 Dec) says 4 Sticker.ly packs + 1 local were read — [local file, not a URL].

### Inferences
- The read mechanics are symmetric: to read a provider guarded by `com.whatsapp.sticker.READ`, the **reader** must *hold* that permission. WhatsApp always holds it because WhatsApp is the definer. Whether StickerDock can hold it depends entirely on the level WhatsApp assigned:
  - **If `normal`** → any app that lists `<uses-permission android:name="com.whatsapp.sticker.READ"/>` is auto-granted it at install, so StickerDock *can* read Sticker.ly's provider. (Matches the code comment and the owner's "4 packs" report.)
  - **If `signature`** → only WhatsApp-co-signed apps hold it; StickerDock reads would fail with SecurityException. (Matches the TODO.)
- The owner's empirical success (4 packs actually imported) is the strongest single data point and, if accurate, implies the level is effectively **normal** on that device *and* that Sticker.ly's provider did not reject the non-WhatsApp caller. A theory of "signature" cannot explain a successful read.
- Even if the permission is `normal`, two further gates can still make the TODO right in practice: (a) Sticker.ly's provider code could check `getCallingPackage()` and return empty for non-WhatsApp callers (an app-level defense independent of the permission system); (b) **Android 11+ package visibility** — StickerDock must declare `<queries>`/authority visibility (or `QUERY_ALL_PACKAGES`) or `queryContentProviders` won't even surface Sticker.ly's provider (the code's "no sticker app found" warning log hints this gate exists).
- Crucially, the provider only exposes the packs the app offers to WhatsApp — i.e., the user's locally added/created packs (owner saw 4) — **not** Sticker.ly's server catalogue. So this path can never yield "the whole library," only the handful on the phone.

### The exact device checks that settle the conflict
- **Protection level as WhatsApp defines it:**
  `adb shell dumpsys package com.whatsapp | grep -i "sticker.READ"` → under "declared permissions:" expect a line like `com.whatsapp.sticker.READ: prot=normal, INSTALLED` (or `prot=signature`). The `prot=` token is the answer.
  Alternative: `adb shell pm list permissions -f | grep -i -A3 sticker` → shows `protectionLevel:` and the defining `package:`.
- **Whether StickerDock actually holds it** (only true if `normal` or co-signed):
  `adb shell dumpsys package app.stickerdock.android | grep -i "sticker.READ"` → look for `granted=true` under install permissions.
- **Confirm Sticker.ly's provider still uses that readPermission and is exported:**
  `adb shell dumpsys package com.snowcorp.stickerly.android | grep -i -B2 -A2 "readPermission"` (look for `StickerContentProvider … readPermission=com.whatsapp.sticker.READ exported=true`).
- Note: `adb shell content query` is **not** a valid proxy for the StickerDock case, because the shell user (uid 2000) does not hold app-defined custom permissions either (see Q3) — test the read from inside StickerDock or via logcat.

### Gaps
- The shipped protection level is genuinely undocumented publicly; only the device check resolves it.
- Whether Sticker.ly's current provider build adds an in-code `getCallingPackage()` WhatsApp-only check is unverified (would require decompiling the current Sticker.ly APK with jadx/apktool and inspecting the provider's `query()`).

---

## Key Question 3 — Can the adb shell user (uid 2000) query a provider protected by a custom readPermission?

### Takeaway
No — not for a custom app-defined permission. The shell user holds only a fixed platform-granted permission set and is not an app that "requests" custom permissions, so `adb shell content query` against Sticker.ly's provider should fail with a SecurityException/Permission Denial regardless of whether the level is normal or signature.

### Cited Findings
- Android checks the provider's read permission on retrieval and on every operation and throws SecurityException when the caller lacks it — [Android restrict interactions](https://developer.android.com/training/permissions/restrict-interactions)
- Reports of WhatsApp-family providers show the same failure mode from another process: logs stating a provider "is not exported from UID …" or that it must be exported or have a `grantUriPermission()` — [search result, SecurityException/permission denial]( https://developer.android.com/training/permissions/restrict-interactions)

### Inferences
- `normal` permissions are granted to **apps** that declare `<uses-permission>` in a manifest; the adb `shell` uid has no such manifest and is not in WhatsApp's custom-permission grant set, so it won't hold `com.whatsapp.sticker.READ`. `pm grant` only applies to runtime (dangerous) permissions on packages that request them, so it can't be used to hand the shell this permission.
- Therefore the "download via `adb shell content query`" idea fails at the permission wall even before any scoped-storage question. The provider is a dead end for adb.

### Device check
- `adb shell content query --uri content://com.snowcorp.stickerly.android.StickerContentProvider/metadata` → expect `java.lang.SecurityException: Permission Denial: … requires com.whatsapp.sticker.READ`. If instead it returns rows, the provider is effectively unguarded for shell (surprising; would warrant re-checking the readPermission with the Q2 dumpsys command).

### Gaps
- No single authoritative AOSP page was captured that enumerates the shell uid's exact granted-permission set vs. app-custom permissions; the conclusion is a strong inference from the permission model rather than a one-line citation.

---

## Key Question 4 — Android 14/15 (Samsung One UI 6/7): what can `adb shell` / `adb pull` read?

### Takeaway
Sticker.ly's actual data (Room DB + sticker files) lives in **internal** app storage (`/data/data/com.snowcorp.stickerly.android/`), which is unreachable to adb on a non-rooted phone. Scoped storage (Android 11+) additionally blocks other apps from `/sdcard/Android/data/<pkg>`; a USB-connected PC remains a partial exception for *that external* folder, but reports for recent Android/Samsung builds show the shell path tightening further.

### Cited Findings
- Since Android 11, access to `Android/data` and `Android/obb` is restricted; the allowed routes are "the built-in Files app" and "a connected PC or Mac (via USB)"; other apps including file managers are blocked — [Total Commander / Ghisler](https://www.ghisler.com/androidspecialfolders14.htm); the Android-14 note adds the Files app "is built into the operating system and cannot be uninstalled" — [Ghisler Android 14 page](https://www.ghisler.com/androidspecialfolders14.htm)
- Google: apps with All-Files access still cannot reach other apps' `Android/data/` directories — [Android manage-all-files](https://developer.android.com/training/data-storage/manage-all-files)
- `run-as` works only for debuggable apps, e.g. `adb -d shell "run-as $app cat /data/user/0/$app/file"`, and "Fails on 99% of production Play Store apps" — [securitycafe.ro, 2 Feb 2026](https://securitycafe.ro/2026/02/02/mobile-pentesting-101-the-death-of-adb-backup-modern-data-extraction-in-2026/)
- A Samsung community (r1.community.samsung.com) thread, post id **35878047** (Nov 2025), describes the same post-Android-11 `Android/data` restriction on One UI 8 and notes PC access was still possible at that time (no fix given) — Samsung community thread (Korean), surfaced via search; URL not re-verified this session
- A developer report states "Android 16's SELinux policy strictly prohibits the shell user from interacting with physical app sandbox directories," even via Shizuku — [dev.to, "Android 16 owns my data"](https://dev.to/devrayat000/i-bought-my-phone-but-android-16-owns-my-data-the-death-of-non-root-access-4bf1)

### Inferences
- The decisive point is *where Sticker.ly stores stickers*: internal app storage. adb (uid shell) cannot read `/data/data/<other pkg>/` on a non-rooted device; `run-as` requires the target app to be debuggable, which a Play Store release of Sticker.ly is not. So the Room DB and bundled WebP files are off-limits to adb.
- Even any cache Sticker.ly writes to `/sdcard/Android/data/com.snowcorp.stickerly.android/` is subject to scoped-storage blocking; whether `adb pull` of *another app's* `Android/data` subtree works is device/version-specific and trending toward "no" on current Samsung/One UI builds.

### Device checks
- `adb shell run-as com.snowcorp.stickerly.android ls` → expect `run-as: package not debuggable` (confirms internal storage is sealed).
- `adb pull /sdcard/Android/data/com.snowcorp.stickerly.android/ ./out` → expect permission denied / empty on One UI 6/7 if restricted.
- `adb exec-out run-as com.snowcorp.stickerly.android cat databases/<db>` → same `not debuggable` failure expected.

### Gaps
- No clean, current (2025-26) Samsung One UI 6/7-specific confirmation of whether `adb pull` on *another* app's `Android/data` succeeds or fails; reports conflict and are version-specific — settle by trying the `adb pull` above on the actual S24 Ultra.

---

## Key Question 5 — `adb backup`: is any app data reachable that way?

### Takeaway
Effectively dead for app data since Android 12. Modern apps targeting API 31+ are excluded from `adb backup` unless marked debuggable, so Sticker.ly's data is not extractable this way.

### Cited Findings
- Android 12 changed the default so that "for apps targeting API level 31 or higher, app data is left out" of an `adb backup`; developers can opt in only by setting `android:debuggable="true"` — [Android 12 backup/restore](https://developer.android.com/about/versions/12/backup-restore)
- 2026 pentest write-up: `adb backup` "excludes app data by default unless the app is specifically marked as debuggable," and a classic `adb backup` on Android 13 returned "empty directories"; `android:allowBackup="true"` "no longer suffices for adb" — [securitycafe.ro, 2 Feb 2026](https://securitycafe.ro/2026/02/02/mobile-pentesting-101-the-death-of-adb-backup-modern-data-extraction-in-2026/)

### Inferences
- A mainstream 2026 release like Sticker.ly targets a recent API (31+) and is not debuggable, so `adb backup` yields nothing useful. The "patch APK to debuggable, re-sign, reinstall" workaround requires the original signing cert (unavailable) or uninstalling first — which destroys the very data — and would also break Play/ToS terms.

### Gaps
- Sticker.ly's exact `targetSdkVersion` / `allowBackup` flags were not read from its manifest; confirm with `adb shell dumpsys package com.snowcorp.stickerly.android | grep -i "targetSdk\|allowBackup\|debuggable"`.

---

## Key Question 6 — Other no-root read paths (Shizuku, Smart Switch, Google One, accessibility, screen capture) and their policy risk

### Takeaway
None give clean access to another app's sticker data. Shizuku only grants shell-level power (same walls as adb). Vendor/cloud backups are encrypted and app-scoped. Accessibility scraping and screen capture can harvest rendered images one-by-one but are slow, lossy (not original WebP), and breach platform terms.

### Cited Findings
- Shizuku elevates an app to the **shell (ADB)** user, "not root"; "Shell (ADB) cannot access other apps' data files /data/user/0/<package>" and does not reach other apps' `/data/data` "unless the package is marked as debuggable" — [Shizuku privileged API / Pradeo test, via search summary](https://desecurity.github.io/hacktricks/mobile-pentesting/android-app-pentesting/shizuku-privileged-api.html); same limit reaffirmed under Android 16 SELinux — [dev.to](https://dev.to/devrayat000/i-bought-my-phone-but-android-16-owns-my-data-the-death-of-non-root-access-4bf1)
- (Format context) WhatsApp-ready stickers must be exactly 512×512 WebP, static ≤100KB / animated ≤500KB, 3–30 per pack — so any screen-capture harvest would need re-encoding and would lose the originals' fidelity — [WhatsApp stickers Android README](https://github.com/WhatsApp/stickers/blob/master/Android/README.md)

### Inferences
- Shizuku = adb-equivalent, so everything in Q3–Q5 applies unchanged; it does not unlock Sticker.ly's internal data.
- Samsung Smart Switch and Google One backups are device/account-scoped encrypted blobs; there is no supported way to pull another app's sticker DB out of them, and attempting to would be a terms/Play-policy problem as well as a technical one.
- Accessibility-service scraping and MediaProjection screen capture are the only "works on any screen" routes, but they capture rendered previews (downscaled, often with UI chrome), are rate-limited by human-speed navigation, and using an accessibility service for bulk content exfiltration violates Google Play's Accessibility and User Data policies and Sticker.ly's terms.

### Gaps
- No single citation was captured for Smart Switch/Google One backup internals; conclusion is from the general encrypted-app-scoped-backup model rather than a direct source.

---

## Key Question 7 — Legitimately importing Sticker.ly packs the user has added (`.wastickers`, Telegram, Signal intents)

### Takeaway
There is no WhatsApp-provided way to enumerate or read packs that *another* app added to WhatsApp — the whitelist provider only reports your own packs. The realistic "clean" local import is the direct provider read of Q2 (user's own local packs only), plus standard cross-app formats: `.wastickers` zips, Telegram `getStickerSet`, and Signal `signal.art` links.

### Cited Findings
- WhatsApp's `sticker_whitelist_check` lets an app "only query whether the packs it provides have been added" — no cross-app enumeration — [WhatsApp stickers Android README](https://github.com/WhatsApp/stickers/blob/master/Android/README.md)
- `.wastickers` is the zip interchange used by sticker-maker apps; the open-source `sticker-convert` tool converts between Signal, Telegram, WhatsApp (`.wastickers`), Line, Kakao, etc. (repo exists; README not fetched this session) — [sticker-convert](https://github.com/laggykiller/sticker-convert)
- Telegram Bot API `getStickerSet` returns a `StickerSet` whose entries carry a `file_id` usable to download the file; static Telegram stickers are WebP with one side 512px; sets hold up to 120 static / 50 animated — [Telegram stickers docs](https://core.telegram.org/stickers), [Telegram import-stickers](https://core.telegram.org/import-stickers)
- Signal packs are shared via the "`signal.art` link that you got when you created your sticker pack"; the signalstickers index is an "unofficial gallery," GPL-3.0 for the index, packs "added by the community," "Most of stickers from Telegram were ported" — [signalstickers/signalstickers](https://github.com/signalstickers/signalstickers)

### Inferences
- StickerDock importing the user's *own* Sticker.ly packs via the provider (Q2) is the legitimate analogue of how sticker-maker apps import `.wastickers`: it copies what the user already has, not the catalogue. This is defensible as the user acting on their own data.
- There is no standard intent for "give me every sticker pack on this phone"; each sticker app is a separate provider and WhatsApp does not broker cross-app reads. So "the entire Sticker.ly library" is not reachable by any sanctioned on-device import — only the user's local packs are.
- Telegram/Signal are the better *scale* sources because they expose documented download APIs (unlike Sticker.ly), but licensing of those user-made packs is unresolved (Q9).

### Gaps
- Whether Sticker.ly itself offers a `.wastickers`/share-out export was not confirmed (its in-app "share" generally pushes to WhatsApp, not a file). Verify in-app.

---

## Key Question 8 — Legal and ethical position (India + general) of bulk-copying another platform's UGC

### Takeaway
Bulk-copying Sticker.ly's catalogue is exposed on three independent fronts: (1) **contract** — Sticker.ly's ToS permit personal, non-commercial use only; (2) **copyright** — each uploaded sticker is its maker's work, so mass copying/republishing infringes; (3) **computer-misuse** — India's IT Act s43 (civil) and s66 (criminal, if dishonest/fraudulent intent) target access/copying "without permission." Private study of the user's *own* packs is low-risk; scraping and especially republishing the catalogue is high-risk.

### Cited Findings
- India IT Act **s43**: civil liability/compensation for accessing a computer resource or downloading/copying data "without the permission of the owner"; **s66**: makes s43 acts a criminal offence (up to 3 years and/or ₹5 lakh) where done "dishonestly or fraudulently" — [IT Act 2000 text](https://www.indiacode.nic.in/), summarized at [iPleaders](https://blog.ipleaders.in/data-scraping-legality/)
- Indian commentary: publicly visible data is not automatically safe to extract; copyright and privacy issues arise, "particularly … where scraping has resulted in the unauthorised reproduction of copyrighted website content" — [law.asia](https://law.asia/india-data-scraping-regulation/)
- Evading an already-imposed block (e.g., rotating identifiers) is "conduct a court can read as knowledge that permission was absent," supporting s66 intent — [iPleaders](https://blog.ipleaders.in/data-scraping-legality/)
- **hiQ v. LinkedIn**: the 9th Circuit reaffirmed (Apr 2022) that scraping publicly accessible data "is not a violation of the Computer Fraud and Abuse Act"; the case then settled (stipulated consent judgment filed 6 Dec 2022) after the district court held LinkedIn's anti-scraping **user-agreement terms were enforceable** and granted LinkedIn summary judgment on breach of contract — [Farella Braun + Martel](https://www.fbm.com/data-analytics/publications/what-recent-rulings-in-hiq-v-linkedin-and-other-cases-say-about-the-legality-of-data-scraping/), [Morgan Lewis](https://www.morganlewis.com/ja/blogs/sourcingatmorganlewis/2022/12/linkedin-v-hiq-landmark-data-scraping-suit-provides-guidance-to-data-scrapers-and-web-operators)
- Meta v. Bright Data (N.D. Cal., Jan 2024): results describe a court holding that scraping publicly available data did not violate the CFAA (citing hiQ), including where an "unauthorized person hir[es] an authorized agent" — but the case name could not be confirmed from the captured results (treat as unverified) — [Farella Braun + Martel](https://www.fbm.com/data-analytics/publications/what-recent-rulings-in-hiq-v-linkedin-and-other-cases-say-about-the-legality-of-data-scraping/)

### Inferences
- The US scraping cases are about *public web* data and the CFAA; they are only loosely analogous. Reading another app's **private provider / internal storage** without authorization is closer to "unauthorised access" and is weaker ground than public-web scraping — and still breaches contract + copyright.
- The consistent lesson across hiQ/Bright Data is that even where computer-misuse statutes don't bite, **contract (ToS) and copyright still do**. Sticker.ly's "personal, non-commercial use only" terms therefore bind a commercial competitor copying the catalogue, independent of the IT Act.
- Private research use (studying how the user's own downloaded packs are grouped) is materially lower-risk than building a redistributable DB; republishing collected stickers would compound ToS breach with direct copyright infringement of individual makers.

### Gaps
- No India-specific reported judgment on app-to-app data copying was found (Indian scraping commentary is mostly about web scraping).
- Exact current wording of Sticker.ly's ToS was not fetched this session (brief states personal/non-commercial only).

---

## Key Question 9 — Licensed / open sticker sources that could be imported at scale

### Takeaway
Several documented, API-accessible or openly-licensed sources exist. The cleanest for an app product are **Tenor** and **GIPHY** (free APIs, mandatory attribution, commercial use allowed/approved) and the open emoji sets **OpenMoji / Noto / Twemoji** (clear licences). **Telegram** and **Signal** offer huge volume via documented download, but the packs are user-made and their redistribution licensing is unresolved. **LINE** is closed/proprietary.

### Cited Findings
- **Tenor API** (Google): adding `searchfilter=sticker` returns transparent stickers; all content must be attributed via "Powered By Tenor" / "Search Tenor" / "Via Tenor"; API Terms permit commercial uses such as charging for API access and ad-enabled platforms (with limits) — [Tenor endpoints](https://developers.google.com/tenor/guides/endpoints), [Tenor attribution](https://developers.google.com/tenor/guides/attribution), [Tenor API Terms](https://developers.google.com/tenor/guides/api-terms). (Note: Tenor's *consumer* legal terms forbid commercial use — that page is separate from the API terms — [tenor.com legal](https://tenor.com/legal-terms).)
- **GIPHY API**: stickers via `api.giphy.com/v1/stickers/search`; apps must "conspicuously display 'Powered By GIPHY'"; testing uses a beta key and **production requires applying** for a production key; separate keys per app section/platform — [GIPHY API docs](https://developers.giphy.com/docs/api), [GIPHY production-key conditions](https://support.giphy.com/hc/en-us/articles/360035158592)
- **Telegram**: `getStickerSet` → downloadable `file_id`; static stickers are **512px WebP** (WhatsApp-format-ready); up to 120 static / 50 animated per set; terms on redistribution not addressed in docs — [Telegram stickers](https://core.telegram.org/stickers)
- **Signal**: community index (unofficial), GPL-3.0 index code, packs added by community and many "ported" from Telegram; shared via `signal.art` links; Signal stickers are WebP — [signalstickers/signalstickers](https://github.com/signalstickers/signalstickers)
- **OpenMoji**: **CC BY-SA 4.0**; free "for any purpose, even commercially"; attribution "All emojis designed by OpenMoji … License: CC BY-SA 4.0"; ShareAlike required; formats SVG + PNG 72×72 and 618×618 (color/black) — [OpenMoji FAQ](https://openmoji.org/faq)
- **Noto Emoji**: emoji fonts under **SIL OFL 1.1** (tools/most images Apache 2.0); a fork advertises "3,633 vector svgs and pngs" (unverified count) — [googlefonts/noto-emoji](https://github.com/googlefonts/noto-emoji)
- **Twemoji**: graphics **CC-BY 4.0**, code MIT (per the LaTeX `twemojis` package docs and a Twemoji license page surfaced in search; not fetched directly) — [twemojis CTAN docs](https://tug.ctan.org/macros/latex/contrib/twemojis/twemojis.pdf)

### Inferences
- For a WhatsApp sticker product, format fit is best from Telegram/Signal (already 512px WebP) and from re-rendering OpenMoji/Noto/Twemoji SVGs to 512px WebP ≤100KB. Tenor/GIPHY content is largely animated GIF and skews toward reactions, so it needs conversion and the attribution marks must remain visible.
- Open-licensed emoji sets (OpenMoji/Noto/Twemoji) are the only sources that are unambiguously safe to import *and republish* at scale, subject to attribution (and ShareAlike for OpenMoji). They are "art," not memes, so they suit a baseline library rather than trend content.
- Telegram/Signal volume is enormous but the per-pack licence is unknown (user-generated, often re-ported), so they carry a copyright/ToS risk similar in kind (though not in contract-with-a-competitor terms) to copying Sticker.ly; they are safer as *individually vetted* imports than as blanket scrapes.
- LINE Creators Market is a paid, closed marketplace — not an open source — and is out of scope for bulk import.

### Gaps
- Tenor/GIPHY exact free-tier quotas and whether a commercial production key is granted for this use case were not captured (check the Google Cloud console / GIPHY production-key application).
- Authoritative emoji **counts** for Noto (and OpenMoji) were not sourced from primary pages (fork/secondary numbers only).
- Wikimedia Commons / broader CC meme-illustration sets were not researched in depth this session (Commons is large but not sticker-formatted; per-file CC licences vary).

---

## Cross-cutting bottom line (for the report writer)
1. **"The entire Sticker.ly library" is not obtainable from one non-rooted phone by any method.** The catalogue is server-side; the phone holds only the user's few local packs (owner saw 4). The Room DB + WebP files are in sealed internal storage (no adb/run-as/Shizuku/adb-backup access).
2. **The only on-device import that works is the provider read** (StickerDock's existing path), and it copies the *user's own* packs — conditioned on the `com.whatsapp.sticker.READ` protection level, package visibility, and any in-provider caller check. Resolve the normal-vs-signature conflict with `adb shell dumpsys package com.whatsapp | grep -i sticker.READ`.
3. **Bulk-copying Sticker.ly's UGC for a competitor product is a contract + copyright + IT-Act exposure**, distinct from the lower-risk private study of the user's own packs.
4. **For a real reference/seed library, use licensed/open sources**: Telegram/Signal (volume, WebP, but per-pack licence risk), Tenor/GIPHY (free APIs, attribution, mostly animated), and OpenMoji/Noto/Twemoji (open licences, safe to republish with attribution).
