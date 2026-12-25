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
| 🤖 **Android** | [**StickerDock-android.apk**](https://github.com/dvajjala-ui/stickerlyv2/releases/download/latest/StickerDock-android.apk) | Open the link on the phone and allow "install unknown apps" once. Installs over the previous build. |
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
| **WhatsApp everywhere** | One library that reaches WhatsApp, WhatsApp Business, Samsung Dual Messenger and WhatsApp's second account, and stays in sync. Tap a sticker to send it, star it to save it, and use the keyboard right inside a chat. |
| **AI sticker factory** | A worker collects images from permitted sources, understands them with Groq vision models, writes Hinglish captions, cuts out and recaptions images, checks quality and safety, then publishes single stickers and themed packs to Discover. |

## How the sticker factory chooses content

```mermaid
flowchart LR
  subgraph Collect
    T[trends<br/>Google Trends India, PIB, owner topics] --> P[plan<br/>jobs for the HandNavigate collector]
    H[harvest<br/>Imgflip templates · Openverse · Wikimedia Commons]
    L[library<br/>HandNavigate imports]
  end
  H --> S
  L --> S
  S[prescreen<br/>quality · pHash dedup · takedowns · OCR · ranking] --> A[analyze<br/>Groq vision, best first]
  A --> C[create<br/>captions · recaption · cutout · policy · quality gate]
  C --> K[compose<br/>themed packs 8–12]
  K --> D[(Discover)] --> APP[App and site] --> W[Every WhatsApp]
```

- **Only sources we may use.** `harvest` collects Imgflip's most-captioned blank templates, which our recaption
  recipe turns into new jokes. It also collects CC0, public-domain and CC BY(-SA) images from Openverse and
  Wikimedia Commons, with the creator and licence kept for credit. Pinterest scraping and the Reddit API are
  deliberately excluded. [Why](docs/research/sourcing-and-selection.md).
- **Ranked before download.** Each candidate is scored on popularity at the source, how relevant its title and tags
  are to the search, licence risk, and whether its shape suits a 512×512 sticker. Picks are spread across searches.
- **Learns what works.** Each (source, search) pair keeps a record of how many of its images became stickers, and
  Thompson sampling gives the productive ones more of the daily budget while new ones still get tried. The same
  record nudges the vision queue, so the 60 vision calls a day go to the most promising images.
- **No wasted duplicates, no lost jokes.** Near-identical pictures are dropped. The same template with a different
  caption on it is kept as a new joke.
- **Safety first.** Protected people, adult content, child safety and takedowns are enforced in code. See the
  [content policy](docs/CONTENT_POLICY.md).

## Repository map

| Folder | What lives there |
| --- | --- |
| [`app/`](app) | Kotlin Multiplatform app. `shared/` holds the library, WebP handling, Discover and the Compose UI. `androidApp/` has the WhatsApp provider, keyboard, Dual Messenger companion and imports. `iosApp/` is the SwiftUI shell. |
| [`backend/worker/`](backend/worker) | Python sticker factory: trends, plan, harvest, library, prescreen, analyze, create, compose. [README](backend/worker/README.md) |
| [`backend/supabase/`](backend/supabase) | Postgres schema and RLS migrations, the public Discover API, and the `intake` Edge Function. |
| [`admin/`](admin) | React admin panel. [README](admin/README.md) |
| [`site/`](site) | Public Discover storefront (static, reads published packs with the publishable key). |
| [`tools/`](tools) | Dev environment, release signing, Dual Messenger setup, device checks. |
| [`.github/workflows/`](.github/workflows) | CI for every part, the 30-minute worker cron, Pages deploy and the rolling release. |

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

## Docs

| Start here | Plans | Operating |
| --- | --- | --- |
| [AI handoff](docs/AI_HANDOFF.md) | [Product](docs/PRODUCT.md) and [review](docs/PRODUCT_REVIEW.md) | [Status: what's verified](docs/STATUS.md) |
| [Architecture](docs/ARCHITECTURE.md) | [Content strategy](docs/CONTENT_STRATEGY.md) | [Go-live status](docs/GO_LIVE_STATUS.md) |
| [Content policy](docs/CONTENT_POLICY.md) | [Sourcing and selection research](docs/research/sourcing-and-selection.md) | [Owner to-dos](docs/OWNER_REQUESTS.md) |
| [Work queue](docs/WORK_QUEUE.md) | [Sticker factory plan](docs/research/sticker-factory-plan.md) | [Deploy](docs/DEPLOY.md) · [iOS](docs/IOS.md) · [Oracle VM](docs/ORACLE_VM.md) |
| [Worklog](docs/WORKLOG.md) | [UX research](docs/UX_RESEARCH_AND_GAPS.md) | [Operations](docs/OPERATIONS_AND_RELIABILITY.md) |

The full index is [docs/INDEX.md](docs/INDEX.md).

---

<sub>StickerDock v2 is a clean rebuild of v1. Never commit keys; only the public Supabase URL and publishable key are
baked into builds. Hard rules for contributors and AI agents are in [AGENTS.md](AGENTS.md).</sub>
