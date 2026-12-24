# The app (Android and iPhone)

**Job:** the person's sticker library, getting it into every WhatsApp on the phone, making stickers, and showing Discover.
**Knows the rest only through** `contracts/catalogue.json` and `contracts/account.json`. It reads published stickers with the public
key. How they were collected, made or chosen is not the app's business, and it must not guess from it.

## Where things are
Kotlin Multiplatform and Compose. `ARCHITECTURE.md` beside this file explains the parts and the WhatsApp delivery.
- `app/shared/src/commonMain`: both phones. `ui/` screens, `library/` the local database, `discover/` the catalogue, `sync/` likes and
  backup, `creator/` sending stickers in, `create/` making them, `core/` WebP and WhatsApp's rules.
- `app/androidApp`: WhatsApp provider, keyboard, second WhatsApp, Android's own create screens. `app/iosApp`: the iPhone shell.

## Must keep
- WhatsApp's limits: 512x512 WebP, 100 KB still, 500 KB moving, 3 to 30 stickers, still and moving never in one pack.
- Both phones get a feature unless the system makes it impossible. Text says what the person can do, in plain words.
- 18+ stays blurred until opted in; the source is shown; Report stays reachable.
- Everything except Discover, sync and backup works without a network.
- Layouts work from 320 dp wide to tablets, upright and sideways.
- `app/version-base.txt` only ever grows. A phone refuses an update with a lower version number.

## Check
In `app/`, with JDK 21 and the Android SDK (`tools/dev-env.ps1` or `tools/dev-env.sh`):
- `gradlew :shared:jvmTest :androidApp:testDebugUnitTest`: all tests, no phone needed. `ContractTest` is the border.
- `gradlew :androidApp:assembleDebug`: an installable build. `tools/dev_discover.py` serves a pretend catalogue to it.
- iPhone code compiles with `gradlew :shared:compileTestKotlinIosArm64 -Pkotlin.native.enableKlibsCrossCompilation=true`; a real
  iPhone build needs a Mac (`.github/workflows/ios.yml`).

Say what was seen on a real phone and what was only tested on a computer.
