# No USB route copies Sticker.ly's library

**Status (9 Dec 2026):** asked by the owner on 9 Dec (TODO point 18(d): download Sticker.ly's entire sticker library
by hand over USB debugging and put it in a database, maybe through StickerDock on the same phone). Researched the
same day; nothing is built. The finding is that this cannot be done, for a reason no tool changes: the library lives
on Sticker.ly's servers, and the phone holds only the packs the owner added or made (four, on 8 Dec). On a non-rooted
Galaxy S24 Ultra, adb reaches none of Sticker.ly's private storage. The one on-device route that exists is the
provider read StickerDock already ships, and on 8 Dec Sticker.ly answered it with nothing. Whether that is the
permission's protection level or Sticker.ly's own code is unverified until three read-only `dumpsys` lines run on the
phone (see "What competitors and research say"). What the owner can legitimately do instead is import their own packs,
run the agreed private reference pull (TODO point 17), and seed a real library from licensed or open sources. Hard
rules unchanged: nothing from Sticker.ly is committed, shipped in a build or put in the public catalogue; its art,
logo and copy are never reproduced; the phone is driven read-only over adb.

## Problem

The owner wants the category leader's whole catalogue in a local database to study how packs are grouped, and asked
whether USB debugging plus the StickerDock app on the same phone can fetch it. Two separate questions hide in that
ask. First, what is actually reachable on an unrooted Android 14/15 phone: Sticker.ly's internal database, its
downloaded pack files, its WhatsApp-facing provider, or only the fragments in shared storage. Second, what the project
may do with whatever it reaches: study it privately, or feed it to the public catalogue. The project already carries
two conflicting statements on the first question. `docs/TODO.md` point 4 says Sticker.ly's provider answers WhatsApp
only; `imports/OtherApps.kt` says the guarding permission is protection level normal, so StickerDock holds it too.
Both are written down as fact and neither was measured. This page separates what is known from what is assumed, and
keeps the legal line clear.

## How it works today

### The import module reads any provider guarded by WhatsApp's permission

`app/androidApp/src/main/kotlin/app/stickerdock/android/imports/OtherApps.kt` is the "Packs in your other sticker
apps" import. It asks the package manager for every content provider it can see, keeps the exported ones whose
`readPermission` is `com.whatsapp.sticker.READ`, drops StickerDock's own, and treats each authority as a source. For a
source it reads `metadata` for the pack rows (identifier, name, publisher, animated flag), then `stickers/<pack>` for
the file names and emojis, then opens `stickers_asset/<pack>/<file>` for the bytes. Each file is hashed, normalised
and added to the library; stickers already present join the pack instead of being copied, and the pack is kept as
`app:<authority>/<identifier>`. The module logs two different warnings that matter here: when a query returns a null
cursor it logs that the app "lists no packs (no answer)"; when a query throws, it logs "didn't list its packs" with
the exception. Its header comment asserts the permission is normal and records the owner's 8 Dec report of four packs
in Sticker.ly and one here.

### The manifest requests the permission and declares what the app may see

`app/androidApp/src/main/AndroidManifest.xml` lines 1 to 35 declare `<uses-permission
android:name="com.whatsapp.sticker.READ"/>` with a comment repeating the "normal" claim, and a `<queries>` block that
names `com.whatsapp` and `com.whatsapp.w4b` by package, the `ENABLE_STICKER_PACK` intent, and a MAIN/LAUNCHER intent
with a comment that sticker apps are launcher apps and their providers are found among these. Since Android 11, an app
sees only the packages its `<queries>` block covers, so a provider in an undeclared package is invisible to the
package manager and a query on its URI returns nothing
([Android package visibility](https://developer.android.com/training/package-visibility)). Sticker.ly's package
(`com.snowcorp.stickerly.android`) is not named; the launcher-intent query is what is meant to cover it. Hypothesis to
verify: that launcher query does make Sticker.ly visible. The 8 Dec log names Sticker.ly by its app label, which the
module only has after the package manager has listed its provider, so visibility was probably not the blocker that
day; the "no sticker app found: N providers visible" warning is the diagnostic if it ever is.

### What 8 Dec actually showed on the phone

`docs/WORKLOG.md`, entry 2026-12-08, is the only measurement. Sticker.ly's History listed four downloaded packs. The QA
build had imported both WhatsApp folders that day (977 stickers, 57 packs) and none of the four was among them as a
pack, because WhatsApp's folder keeps only stickers that went through a chat, one or two per pack. The provider read
was then run, and the phone logged "Sticker.ly lists no packs (no answer)"; on that phone only ChatGPT's empty
provider answered. So the reading that four packs were imported through the provider is wrong: the record says none
came over, and Sticker.ly's provider returned a null cursor to StickerDock. The worklog explains this as Sticker.ly
answering nobody but WhatsApp, and still states the permission is normal; neither claim was checked with `dumpsys`.
`docs/TODO.md` point 4 draws the same conclusion and proposes importing from a Sticker.ly share link instead.

### The agreed reference pull, not yet run

`docs/TODO.md` point 17 and `docs/research/stickerly-reference-pull.md` hold the owner's decision of 9 Dec ("Phone +
pack pages") and the procedure: a read-only `adb pull` of the shared folders, a screen walk of the app by deep link
with `uiautomator` dumps, then the public pack pages `https://sticker.ly/s/<code>` two hops deep, into
`work/stickerly-ref/stickerly.sqlite`. `work/` is in `.gitignore` (line 44). That page found the phone gives fragments
only, that each public page gives nine preview stickers and five related packs, that the one open API call is an empty
Status feed, and it read Sticker.ly's terms on 9 Dec. It is paused until the phone is connected.

### What the teardown says about Sticker.ly's provider

`docs/research/competitor-teardown.md` ("The provider (Android)") documents the wire contract both apps implement:
exported provider, `readPermission` `com.whatsapp.sticker.READ`, the `metadata`, `stickers` and `stickers_asset`
routes, and the `<queries>` entries for the two WhatsApp packages. `docs/research/stickerly-apk-ui-review.md`
("Providers.") confirms Sticker.ly's provider is exported behind that permission, refuses writes, serves WebP, and
that Sticker.ly's own `<queries>` lists WhatsApp, Business, three WhatsApp mods, Telegram, Instagram, Twitter and
Snapchat. Neither page records what Sticker.ly's `query()` does with a caller that is not WhatsApp.

## What competitors and research say

### "The entire library" lives on Sticker.ly's servers, not on any phone

Sticker.ly, published by NAVER Z Corporation ([Apptopia](https://apptopia.com/ios/app/1458740001/about)), is a
top-tier app by install base: one third-party snapshot crawled on 7 Dec 2026 estimates about 343.5M Android installs
and roughly 23.7M monthly active users ([AppGoblin](https://appgoblin.info/apps/com.snowcorp.stickerly.android));
another snapshot shows 312.9M installs and 14.3M MAU, so these are estimates that vary by date and must not be added
together ([AppGoblin trends](https://appgoblin.info/apps/com.snowcorp.stickerly.android/trends)). No source gives the
number of packs or stickers on the servers. A phone holds only the user's own downloaded, created and liked packs, in
Sticker.ly's private storage; the four packs of 8 Dec were the whole of what that phone had. Every USB method below is
bounded by those four packs even where it works, so "the entire library" is not a target any on-device method can
reach.

### The permission's protection level is published nowhere; three read-only lines settle it

WhatsApp's public sample sets only the provider's `readPermission` attribute; the `<permission>` definition that fixes
the protection level lives in WhatsApp's closed manifest, and the README does not state it
([WhatsApp stickers README](https://github.com/WhatsApp/stickers/blob/master/Android/README.md)). Android's rules are
simple once the level is known: `normal` is the default and is granted to any app that requests it at install;
`signature` is granted only to apps signed with the definer's certificate
([permission element](https://developer.android.com/guide/topics/manifest/permission-element),
[custom permissions](https://developer.android.com/privacy-and-security/risks/custom-permissions)). A caller without
the permission gets a `SecurityException` on the first query
([restrict interactions](https://developer.android.com/training/permissions/restrict-interactions)). The level is
unverified until these read-only diagnostics run on the phone (adb at
`F:\dwarkesh\.stickerdock-toolchain\android-sdk\platform-tools\adb.exe`; the QA build the phone runs is
`app.stickerdock.qa`, per `app/androidApp/build.gradle.kts`):

```
adb shell dumpsys package com.whatsapp | grep -i "sticker.READ"
adb shell dumpsys package app.stickerdock.qa | grep -i "sticker.READ"
```

In the first output, under "declared permissions", the token after `prot=` is the answer: `prot=normal` or
`prot=signature`. In the second, under install permissions, `granted=true` next to `com.whatsapp.sticker.READ` means
StickerDock holds it. A third line confirms Sticker.ly still exposes the provider and names its authority:
`adb shell dumpsys package com.snowcorp.stickerly.android | grep -i -B2 -A2 readPermission` should print a
`StickerContentProvider` line with `exported=true` and `readPermission=com.whatsapp.sticker.READ`. Mark the protection
level as unverified until that first line prints `prot=`. Two facts from the code narrow the outcome before the check
runs. A missing permission throws, and `OtherApps.kt` would then log "didn't list its packs" with the exception; the
phone logged "no answer", a null cursor. A null cursor from a visible, exported provider points not at the permission
wall but at Sticker.ly's own `query()` declining a non-WhatsApp caller, which Google notes an app can do independently
of the permission system ([custom permissions](https://developer.android.com/privacy-and-security/risks/custom-permissions)).
That reading is an inference, not verified; confirming it would need the current Sticker.ly APK's provider inspected,
which was not done. Either way the import works for apps that answer and not for Sticker.ly. Note that
`adb shell content query` is no shortcut: the adb shell user holds no app-defined custom permission, so a direct shell
query of the provider fails whatever the level is.

### No adb path reaches Sticker.ly's private storage on a non-rooted phone

Sticker.ly keeps its pack data (the Room `packs` and `stickers` tables, with names, makers, tags and `resourceZip`)
and its sticker files in internal app storage under `/data/data/com.snowcorp.stickerly.android/`. On a non-rooted
device the adb shell user cannot read another app's internal storage, and `run-as` works only for debuggable builds,
which a Play Store release is not
([securitycafe.ro, 2 Feb 2026](https://securitycafe.ro/2026/02/02/mobile-pentesting-101-the-death-of-adb-backup-modern-data-extraction-in-2026/)).
`adb backup` is closed for the same generation of apps: since Android 12, apps targeting API level 31 or higher are
left out of a backup unless marked debuggable ([Android 12 backup](https://developer.android.com/about/versions/12/backup-restore)),
and a current Sticker.ly release is neither (its exact `targetSdkVersion` and `allowBackup` flags were not read, so
this is not verified; one `dumpsys package` grep for `targetSdk`/`allowBackup`/`debuggable` would confirm it). Scoped
storage closes the external side: since Android 11 other apps are blocked from `Android/data/<pkg>`, and even an app
with all-files access cannot enter another app's `Android/data`
([manage all files](https://developer.android.com/training/data-storage/manage-all-files)); a PC over USB is the
documented exception for that one folder ([Ghisler, Android 14](https://www.ghisler.com/androidspecialfolders14.htm)),
and whether `adb pull` of Sticker.ly's `Android/data` subtree still works on One UI 6/7 is version-specific and
untested on this device ("Unknown until the phone is attached", per `stickerly-reference-pull.md`). Shizuku grants only
the same shell-level power as adb, so it hits the same walls and does not unlock the internal data. The honest summary:
the database and the original WebP files are sealed; shared storage holds only gallery saves and chat stickers.

### The only on-device import is the user's own packs; the legal line runs through republishing

There is no WhatsApp-provided way to enumerate packs another app added; WhatsApp's whitelist provider reports only your
own packs ([WhatsApp stickers README](https://github.com/WhatsApp/stickers/blob/master/Android/README.md)). So the one
sanctioned on-device import is the provider read, and it copies the user's own local packs, not a catalogue. That is
the clean analogue of how sticker-maker apps import `.wastickers` zips, Telegram sets or Signal `signal.art` links: the
user moving their own data. Bulk-copying Sticker.ly's catalogue is a different thing on three independent fronts.
Contract: Sticker.ly's terms of use licence User Content "solely for your personal, non-commercial use" and forbid
redistributing content other than your own (read 9 Dec, recorded in `stickerly-reference-pull.md`). Copyright: each
uploaded sticker is its maker's work, so mass copying and republishing infringes the makers, not just Sticker.ly.
Computer-misuse: India's IT Act section 43 attaches civil liability to copying data "without the permission of the
owner", and section 66 makes it criminal where done dishonestly or fraudulently
([iPleaders](https://blog.ipleaders.in/data-scraping-legality/)). The US scraping cases cut the other way only for
public web data under the CFAA, and even there contract and copyright survived: in hiQ v. LinkedIn the court still
found LinkedIn's anti-scraping terms enforceable and granted summary judgment on breach of contract
([Farella Braun + Martel](https://www.fbm.com/data-analytics/publications/what-recent-rulings-in-hiq-v-linkedin-and-other-cases-say-about-the-legality-of-data-scraping/)).
Reading another app's private provider is weaker ground than public-web scraping, not stronger. The decisive point for
this project: private study of the owner's own packs is low-risk, and the project's own source-credit and takedown
promises (`docs/CONTENT_POLICY.md`) do not cure a terms breach or copyright infringement. They govern what the public
catalogue may show; they are not permission to copy a competitor's UGC into it.

### Licensed and open libraries that can seed a real catalogue

If the goal is a large starting library rather than Sticker.ly specifically, documented sources exist, and they split
cleanly by what may be republished. The open emoji sets are the only ones safe to put in the public catalogue at scale:
OpenMoji is CC BY-SA 4.0, free for any purpose including commercial, with attribution and ShareAlike
([OpenMoji FAQ](https://openmoji.org/faq)); Noto Emoji ships under the SIL Open Font License
([googlefonts/noto-emoji](https://github.com/googlefonts/noto-emoji)); Twemoji graphics are CC-BY 4.0
([twemojis docs](https://tug.ctan.org/macros/latex/contrib/twemojis/twemojis.pdf)). These are art, not memes, and suit
a baseline library; they need re-rendering from SVG to 512px WebP. Tenor and GIPHY offer free APIs with commercial use
allowed, but each requires a visible attribution mark ("Powered By Tenor" / "Powered By GIPHY") and their content is
mostly animated GIF skewed toward reactions ([Tenor attribution](https://developers.google.com/tenor/guides/attribution),
[Tenor API terms](https://developers.google.com/tenor/guides/api-terms),
[GIPHY API docs](https://developers.giphy.com/docs/api)); GIPHY needs a production-key application before launch
([GIPHY production key](https://support.giphy.com/hc/en-us/articles/360035158592)). Telegram and Signal offer the most
volume in WhatsApp-ready 512px WebP via documented download (`getStickerSet`; `signal.art` links;
[Telegram stickers](https://core.telegram.org/stickers), [signalstickers](https://github.com/signalstickers/signalstickers)),
but their packs are user-made and often re-ported, so per-pack licensing is unresolved: treat them as individually
vetted imports for a private reference set, not blanket feeds into the public catalogue. The open-source `sticker-convert`
tool bridges these formats ([sticker-convert](https://github.com/laggykiller/sticker-convert)). In short: OpenMoji, Noto
and Twemoji can legitimately feed the public catalogue with attribution; Tenor and GIPHY can too, with their marks and
keys; Telegram, Signal and anything from Sticker.ly may only feed a private, never-published reference set.

## Gaps

- The protection level of `com.whatsapp.sticker.READ` on this device is not verified; the three `dumpsys` lines above
  settle it, and have not run (the phone is not connected).
- Why Sticker.ly's provider returned a null cursor on 8 Dec is inferred (an in-provider non-WhatsApp caller check), not
  confirmed; confirming it would need the current Sticker.ly APK's `query()` inspected.
- Whether `adb pull` of Sticker.ly's `Android/data` subtree works on this S24 Ultra (One UI 6/7) is untested; the
  reference-pull page already flags it as unknown until the phone is attached.
- Sticker.ly's `targetSdkVersion` and `allowBackup` flags were not read; one `dumpsys package` grep confirms the
  `adb backup` conclusion.
- No source gives Sticker.ly's catalogue size, its India share, or whether the app offers a `.wastickers` share-out
  (the in-app Share generally pushes to WhatsApp, not a file).
- Tenor/GIPHY free-tier quotas, and authoritative emoji counts for Noto and OpenMoji, were not sourced.

## Resolution path (easiest first)

1. **Run the device check and a test import of the owner's own packs (minutes, owner present).** Run the three
   read-only `dumpsys` lines to settle `prot=normal` vs `signature` and whether StickerDock holds the permission, then
   open "Packs in your other sticker apps" in Mine → Add and try to import the four Sticker.ly packs through the
   existing module. If Sticker.ly still answers "no packs", fall back to its share link / public pack page per TODO
   point 4. This reaches only the owner's own packs by design, and copies nothing else.
2. **Run the agreed reference pull (about 90 minutes, owner present) when the phone is here.** Follow
   `docs/research/stickerly-reference-pull.md`: read-only `adb pull` of the shared folders, the deep-link screen walk,
   then the public pack pages two hops deep, into `work/stickerly-ref/stickerly.sqlite`. This is a private study set
   only; nothing enters the repo, a build or the catalogue, and Sticker.ly's art, logo and copy are not reproduced.
3. **Seed a real library from licensed or open sources.** For the public catalogue, use OpenMoji (CC BY-SA, ShareAlike),
   Noto (OFL) and Twemoji (CC-BY) with attribution, and Tenor/GIPHY with their marks and a production key. For a private
   reference set only, add vetted Telegram and Signal packs. Keep Sticker.ly out of all three repository surfaces.

## Open questions for the owner

1. The research is clear that the full Sticker.ly catalogue cannot be pulled from the phone. Is the goal still a study
   of grouping (then the reference pull answers it), or a large usable library (then the licensed/open sources do)?
2. For the test import, are the owner's four downloaded packs the right ones to try, and is importing packs they already
   has acceptable to them (the question TODO point 4 left open)?
3. Which licensed/open sources should seed the public catalogue first? OpenMoji's ShareAlike and the Tenor/GIPHY
   attribution marks are conditions the owner should accept before they ship.
4. The notes do not cover whether the owner wants Telegram/Signal packs vetted individually for the catalogue, or kept
   to the private reference set only; this needs their call.
