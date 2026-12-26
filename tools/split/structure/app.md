# Structure of the mobile app

One Kotlin Multiplatform project for Android and iPhone. Almost everything is shared; each phone adds only what the system does differently.

## Where things are
| Folder | What it does |
|---|---|
| `app/shared/src/commonMain/kotlin/app/stickerdock/` | Code both phones use |
| … `ui/` | Every screen. `Root.kt` is the frame and the navigation, `Theme.kt` and `Brand.kt` the look |
| … `library/` | The person's own stickers and packs, in a local SQLite database (`sqldelight/…/Library.sq`) |
| … `discover/` | Reads the public catalogue: feed, search, "for you" |
| … `create/` | The iPhone's sticker maker: photo, video, text, cut-out, touch up. Android has its own and shares the layout |
| … `creator/` | Sending a sticker in for the public catalogue |
| … `sync/` | Likes, several phones, cloud backup |
| … `imports/` | How a ZIP becomes packs |
| … `core/` | WebP reading and writing, WhatsApp's rules, tags, links, WebM and Lottie files. No screens |
| … `host/HostActions.kt` | What shared code asks of a phone. Each phone implements it |
| `app/shared/src/androidMain`, `iosMain`, `skiaMain`, `jvmMain` | The few parts that differ. `skiaMain` is iPhone code the PC can test |
| `app/androidApp/src/main/…/android/` | Android: `whatsapp/` (the sticker provider), `keyboard/`, `imports/`, `media/`, `create/`, `dual/` (second WhatsApp), `export/`, `tags/` |
| `app/iosApp/` | iPhone shell in Swift: app, sticker keyboard, share extension |
| `app/shared/src/jvmTest`, `app/androidApp/src/test` | Tests that need no phone |
| `contracts/` | What the app may read and do online, with sample rows |
| `docs/` | What works and what is open (`status/app.md`), design rules, device tests, iPhone notes, Play Store list, research |

## How things move inside the app
1. **Into the library:** import, a saved Discover sticker, or the sticker maker → `core/` checks and converts to WhatsApp's format → `library/`.
2. **Into WhatsApp:** a pack is put "on the shelf" → Android's provider lists it, or the iPhone hands it to WhatsApp → the person confirms there.
3. **Discover:** `discover/` loads pages → `ui/DiscoverModel.kt` arranges them → `DiscoverWall.kt` draws them. Nothing is stored until it is saved.
4. **Background work on Android:** `ImportWorker`, `AutoTagWorker`, `MaintenanceWorker`.

## Settings
Only two, both public: `SUPABASE_URL` and `SUPABASE_PUBLISHABLE_KEY` in `.env`. Without them Discover is empty, and sync, online backup and
sending stickers in are off. The rest works.
A build gets them as `-PdiscoverUrl` and `-PdiscoverAnonKey`.

## Builds on GitHub
| File | When | Result |
|---|---|---|
| `app.yml` | Every change to the code | Tests and a debug build |
| `ios.yml` | Shared or iPhone code, once `LIVE` is `on`, or by hand | iPhone build on a Mac |
| `release.yml` | Changes to `app/` or `contracts/` on `main`, once `LIVE` is `on` | Android and iPhone files on the release `latest` |

Signing needs the four `ANDROID_…` secrets; `tools/ci-signing.ps1` puts them in place. Without them the build is a preview app that installs beside
the real one. On this computer: `tools/release.ps1`.
