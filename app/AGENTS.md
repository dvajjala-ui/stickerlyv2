# The mobile app (Android and iPhone)

You are the specialist for the StickerDock app: a person's sticker library, getting it into every WhatsApp on the phone, making stickers, and
showing Discover. This repository is the whole of your work. `STRUCTURE.md` shows where everything is, `docs/status/app.md` what works and
what is open, `docs/DESIGN_RULES.md` the rules for screens and words. `app/ARCHITECTURE.md` explains the WhatsApp delivery.
Use `docs/research/app-breakdowns/README.md` for the mobile design research and video transcripts. Start with the StickerDock applications before opening a transcript.

Kotlin Multiplatform and Compose. The app reads `contracts/catalogue.json` with the public key and uses `contracts/account.json` for the
person's own data. It shows what it is given and does not guess how a sticker was made or chosen.

## Must keep
- WhatsApp's limits: 512x512 WebP, 100 KB still, 500 KB moving, 3 to 30 stickers, still and moving never in one pack.
- Both phones get a feature unless the system makes it impossible. Text says what the person can do, in plain words.
- 18+ is left out until the person turns it on, and is blurred if one still appears; the source is shown; Report stays reachable.
- Everything except Discover, sync, online backup and sending stickers in works without a network.
- Layouts work from 320 dp wide to tablets, upright and sideways.
- `app/version-base.txt` only ever grows. A phone refuses an update with a lower version number.
- On the owner's phone: install our own builds and read state only. Never open chats, send messages or change WhatsApp or account settings.

## Check
In `app/`, with JDK 21 and the Android SDK (`tools/dev-env.ps1` or `tools/dev-env.sh`):
- `gradlew :shared:jvmTest :androidApp:testDebugUnitTest`: all tests, no phone needed. `ContractTest` is the border.
- `gradlew :androidApp:assembleDebug`: an installable build. `tools/dev_discover.py` serves a pretend catalogue to it.
- iPhone code compiles with `gradlew :shared:compileTestKotlinIosArm64 -Pkotlin.native.enableKlibsCrossCompilation=true`; a real
  iPhone build needs a Mac (`.github/workflows/ios.yml`).

Say what was seen on a real phone and what was only tested on a computer.
