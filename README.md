<div align="center">

# StickerDock

**One sticker library for every WhatsApp on your phone, plus fresh Hinglish reaction stickers every day.**

[![Release builds](https://github.com/dvajjala-ui/stickerlyv2/actions/workflows/release.yml/badge.svg)](https://github.com/dvajjala-ui/stickerlyv2/actions/workflows/release.yml)
[![App](https://github.com/dvajjala-ui/stickerlyv2/actions/workflows/app.yml/badge.svg)](https://github.com/dvajjala-ui/stickerlyv2/actions/workflows/app.yml)
[![Sticker worker](https://github.com/dvajjala-ui/stickerlyv2/actions/workflows/worker.yml/badge.svg)](https://github.com/dvajjala-ui/stickerlyv2/actions/workflows/worker.yml)
[![Admin web](https://github.com/dvajjala-ui/stickerlyv2/actions/workflows/admin.yml/badge.svg)](https://github.com/dvajjala-ui/stickerlyv2/actions/workflows/admin.yml)
[![Supabase schema](https://github.com/dvajjala-ui/stickerlyv2/actions/workflows/schema.yml/badge.svg)](https://github.com/dvajjala-ui/stickerlyv2/actions/workflows/schema.yml)

</div>

## ⬇️ Download the latest

Every push to `main` rebuilds the apps and replaces the files on the
[**`latest` release**](https://github.com/dvajjala-ui/stickerlyv2/releases/tag/latest). These links never change, so
bookmark them. They always give you the newest build.

| | Link | Notes |
| --- | --- | --- |
| 🤖 **Android** | [**StickerDock-android.apk**](https://github.com/dvajjala-ui/stickerlyv2/releases/download/latest/StickerDock-android.apk) | Open the link on the phone and allow "install unknown apps" once. Installs over the build before. |
| 🍎 **iPhone** | [**StickerDock-ios-unsigned.ipa**](https://github.com/dvajjala-ui/stickerlyv2/releases/download/latest/StickerDock-ios-unsigned.ipa) | Unsigned. Install it with [AltStore](https://altstore.io) or [Sideloadly](https://sideloadly.io) using your Apple ID. See [docs/IOS.md](docs/IOS.md#install-the-latest-build-on-an-iphone). |
| 🌐 **Website** | [**dvajjala-ui.github.io/stickerlyv2**](https://dvajjala-ui.github.io/stickerlyv2/) | Public Discover storefront. It redeploys automatically when `site/` changes. |
| 🛠️ **Admin panel** | [**…/stickerlyv2/admin/**](https://dvajjala-ui.github.io/stickerlyv2/admin/) | Sources, stickers, packs, reports and takedowns, trends and settings. |
| 📝 **What changed** | [**Release notes**](https://github.com/dvajjala-ui/stickerlyv2/releases/tag/latest) | The commit, build time, the changes since the previous build, and `SHA256SUMS.txt`. |

> **Signed or preview?** Until the one-time signing step below is done, the APK is a *preview* build
> (`app.stickerdock.dev`) that installs beside the release app. After it, every build is the signed
> `app.stickerdock` app and updates the one already on the phone. Pushes that change only `docs/` don't rebuild.

<details>
<summary><b>One-time owner setup: signed Android builds from CI</b></summary>

Run this once on the PC that holds the release key (`%USERPROFILE%\.stickerdock\`). It stores the key as GitHub
Actions secrets, either through `gh` or by copying each value to the clipboard for the GitHub secrets page:

```powershell
powershell -ExecutionPolicy Bypass -File .\tools\ci-signing.ps1
```

Then push an app change to `main` (or run **Actions → Release builds → Run workflow**).
</details>

## What it does

| | |
| --- | --- |
| **WhatsApp everywhere** | One sticker library for WhatsApp and WhatsApp Business. Tap a sticker, send it, or use the keyboard right inside a chat. The second WhatsApp of Samsung phones works too and is paused for now. |
| **Sticker factory** | Reads collected pictures with AI, writes Hinglish captions, makes still and moving stickers, checks them for safety and quality, and publishes stickers and packs to Discover. |

## How a sticker is made

```mermaid
flowchart LR
  C[Collector<br/>pictures with their source] --> Q[(Queue)]
  O[Uploads by the owner<br/>and by people] --> Q
  Q --> P[Free checks<br/>readable, new, not taken down]
  P --> R[AI reads the picture<br/>best ones first]
  R --> S{Safety rules}
  S -->|no| X[Kept back]
  S -->|yes| M[Sticker is made<br/>and checked again]
  M --> D[(Discover)] --> A[App and website] --> W[WhatsApp]
```

- **Safety is code, not a setting.** Nothing explicit, no sexualised real people, children never near adult content. See the [content policy](docs/CONTENT_POLICY.md).
- **Every sticker shows its source.** Anybody can report one; three reports hide it, and what is taken down never comes back.
- **It learns.** Searches whose pictures became stickers get more of the daily limit, new ones still get a try.

## Where things are

| Folder | Service |
| --- | --- |
| [`app/`](app) | The app for Android and iPhone, in Kotlin Multiplatform. [How it is built](app/ARCHITECTURE.md) |
| [`site/`](site) | The website: packs and stickers for everybody, legal pages |
| [`admin/`](admin) | The admin panel. [Pages and rules](admin/README.md) |
| [`backend/supabase/`](backend/supabase) | The database: tables, access rules, tests |
| [`backend/supabase/functions/`](backend/supabase/functions) | The backend: takes in collected pictures |
| [`backend/worker/`](backend/worker) | The sticker factory, in Python. [Steps, settings, commands](backend/worker/README.md) |
| [`contracts/`](contracts) | What passes between the services |
| [`tools/`](tools) | Set-up, release signing, phone checks, and the split into one repository per service |

Open [stickerdock-main](https://github.com/dvajjala-ui/stickerdock-main) for the full architecture and work across repositories, or open the individual service repository for a focused task. During the rollout, changes still go here for services that have yet to switch over. [Repository list and rollout](docs/SERVICE_SPLIT_PLAN.md).

## Build and run

<details>
<summary><b>Android app (Windows)</b></summary>

```powershell
. .\tools\dev-env.ps1
cd app
.\gradlew.bat :shared:jvmTest :shared:verifySqlDelightMigration :androidApp:assembleDebug
adb install -r androidApp\build\outputs\apk\debug\androidApp-debug.apk
```

Discover is optional at build time: `-PdiscoverUrl=https://<project>.supabase.co -PdiscoverAnonKey=<publishable key>`.
For a signed local build that updates an existing release install, run `tools\release.ps1` (add `-Install` to
install it on the connected phone).
</details>

<details>
<summary><b>Sticker worker</b></summary>

```powershell
cd backend\worker
python -m venv .venv; .\.venv\Scripts\pip install -e ".[dev]"
.\.venv\Scripts\python -m pytest
.\.venv\Scripts\python -m stickerworker status                         # live queue, content and AI spend
.\.venv\Scripts\python -m stickerworker run --stage harvest --dry-run  # what harvest would collect now
```

Stages, settings and commands are documented in [backend/worker/README.md](backend/worker/README.md).
</details>

<details>
<summary><b>Dual Messenger (one time, from a PC with adb)</b></summary>

```
adb shell pm list users                      # find the DUAL_APP user id (95 on Samsung)
adb shell pm install-existing --user 95 app.stickerdock
adb shell pm grant app.stickerdock android.permission.INTERACT_ACROSS_USERS
adb shell pm grant --user 95 app.stickerdock android.permission.INTERACT_ACROSS_USERS
```

Use `app.stickerdock.dev` for preview and debug builds. The Dual Messenger copy has no library of its own; it
serves that profile's WhatsApp from the main library.
</details>

## Documents

[All documents](docs/INDEX.md) · [What works, what is open](docs/STATUS.md) · [What comes next](docs/WORK_QUEUE.md) · [What changed](docs/WORKLOG.md)

---

<sub>StickerDock v2 is a clean rebuild of v1. Never commit keys; only the public Supabase URL and publishable key are
baked into builds. Hard rules for contributors and AI agents are in [AGENTS.md](AGENTS.md).</sub>
