# AI / engineer handoff — read this first

One page to pick up StickerDock v2 without re-discovering everything. Written 7 Nov 2026; the section below is
the 11 Dec 2026 update and wins where they differ.

## Update, 11 Dec 2026: start here
- **All code is in GitHub `main`.** Checked 11 Dec: every branch is merged into `origin/main` (tip `c8842b4` before
  this docs commit), and no worktree had uncommitted changes. Two old branches, `claude/todo-owner-upload-rule` and
  `codex/sticker-factory-pilot`, hold only copies of commits already in main (TODO 21 = `2c39568`, TODO 20 research =
  `53526e4`). Start from a fresh `git clone` or `git pull` of main.
- **Paths now:** this repo at `F:\dwarkesh\stickerlyv2`, HandNavigate at `F:\dwarkesh\handNavigate` (the
  `D:\5. GitUploaded\…` paths further down are from November).
- **Read next:** [TODO.md](TODO.md) (every owner request, 0–28, with status and the owner's own words), the top of
  [WORKLOG.md](WORKLOG.md) (newest first, "Next" on each entry), [STATUS.md](STATUS.md) (what is verified),
  [GPT_EDITOR.md](GPT_EDITOR.md) (Codex on the Oracle VPS), [AI_SERVICES_SETUP.md](AI_SERVICES_SETUP.md) (Gemini,
  Cloudflare, NVIDIA keys).
- **Open work:** TODO 16 anonymous accounts, 17 Sticker.ly reference pull (needs the phone), 20 cut-out and restyle,
  21 owners never upload, 22 Codex tuning, 23 home server, 24 steps 2–4, and from 11 Dec: 25 likes, 26 a profile tab
  in place of the WhatsApp tab, 27 the sticker page opening scrolled down, 28 the reply finder has no lasting door.

### Owner preferences to keep
- Content: no animal stickers; video stickers ship; packs are topic-specific, not generic; stickers, not memes
  (TODO 20); 18+ humour is wanted in clips and stills alike, and strong gaali or crude cartoon humour go in the 18+
  lane, not general.
- Design: "like a real Sticker.ly app", content first with a vivid accent; Sticker.ly is inspiration only.
- Working style: the owner writes quickly and informally; record their words as-is in TODO "Asked" lines, then a
  plain reading. Parallel agents and sessions are fine. Research and write-up subagents run on a cheaper model
  (Sonnet) and resume saved notes rather than restart. When the phone is not connected, do docs and research only.

### This PC, as found on 9–10 Dec
- `D:\dev` (JDK, SDK, Gradle in AGENTS.md) is often missing. A working toolchain is at
  `F:\dwarkesh\.stickerdock-toolchain\` (`android-sdk\platform-tools\adb.exe` verified; java and gradle there not
  tried). `tools/device-facts.sh` takes `ADB=/f/dwarkesh/.stickerdock-toolchain/android-sdk/platform-tools/adb.exe`.
- When no local Android build is possible, CI (`app.yml`: `:shared:jvmTest`, `:shared:verifySqlDelightMigration`,
  `:androidApp:assembleDebug`) is the compile check; stay with APIs already used in the app (icons from
  material-icons-core only).
- Worker venv runs Python 3.14 (CI runs 3.12, keep code 3.12-compatible); the full pytest run takes about 2.5 min;
  ffmpeg is installed, and the MP4/WebM tests need the real `ffmpeg` on the path.
- No `gh` CLI: the repo is public, so `curl https://api.github.com/repos/dvajjala-ui/stickerlyv2/actions/runs`
  lists CI and worker runs.
- HandNavigate: GitHub main can be ahead of the local checkout and of the VM copy (a plain copy, not a git
  checkout). `git fetch` and compare `main..origin/main` before editing; compare file md5s before deploying.
- Competitor study: a stdlib Python script reads an APK as a zip in memory (manifest, DEX strings,
  resources.arsc) with no SDK. Uptodown's file is its store app, not the target app; get the real one from
  APKMirror/APKPure or `adb pull`.
- GPT editor: redeploy with `tools/gpt-editor/install.sh` after copying `backend/worker`; each Codex call costs about
  20–35k tokens of the plan, so pictures go in batched sheets; trends come from Google News India RSS that the task
  fetches itself.

## What StickerDock is
India-first WhatsApp sticker app. One sticker library across every WhatsApp on a phone (personal, Business, Dual
Messenger), plus a daily stream of AI-made Hinglish/Bollywood meme packs in a Discover feed. Free, no ads, private
vault. Full overview: [SUMMARY.md](SUMMARY.md). Product/UX direction: [UX_RESEARCH_AND_GAPS.md](UX_RESEARCH_AND_GAPS.md).

## Repositories (all owner = GitHub `dvajjala-ui`)
| Repo | Local path | What |
| --- | --- | --- |
| **stickerlyv2** (public) — https://github.com/dvajjala-ui/stickerlyv2 | `D:\5. GitUploaded\stickerdock-next` | the product: `app/` (KMP+Compose Android/iOS), `backend/worker/` (Python AI factory), `backend/supabase/` (schema+intake), `admin/` (React), `site/` (public storefront), `docs/` |
| **handNavigation** (public) — https://github.com/dvajjala-ui/handNavigation | `D:\5. GitUploaded\hand` | the image collector (Playwright) that runs on the Oracle VM and fills Supabase |
| stickerdock (v1, old) — https://github.com/dvajjala-ui/stickerdock | `D:\5. GitUploaded\sticker` | the previous app; reference only. v1→v2 coverage: [V1_FEATURE_PARITY.md](V1_FEATURE_PARITY.md) |

Push with: `git -c user.name="Dwarkesh Vajjala" -c credential.https://github.com.username=dvajjala-ui push origin main`
(Git Credential Manager holds several accounts, so the username must be pinned). Commit trailer:
`Co-Authored-By: Claude <noreply@anthropic.com>`.

## Live services
- **Supabase** project `kyvowdxtwazxhsdjajpm` (shared by the app, worker, admin, storefront AND HandNavigate).
  Tables: StickerDock content (settings, source_images, stickers, packs, pack_items, reports, takedowns, trends,
  protected_people, ai_calls, worker_runs, admins) + HandNavigate (collection_topics/jobs/runs, collected_images).
  Buckets: `stickers` (public), `sources` (private), `handnavigate-images` (private).
- **Vercel**: admin at `stickerlyv2.vercel.app` (owner's Hobby account). Storefront can also deploy there (root `site/`)
  or via GitHub Pages (`pages.yml`; owner must set Settings→Pages→Source=GitHub Actions).
- **Oracle VM** `handnavigate-browser-core` (Mumbai, E2.1.Micro, Ubuntu): runs HandNavigate daily ~09:00 + 10:45 IST.
  Details + how to drive it: [ORACLE_VM.md](ORACLE_VM.md), [HANDNAVIGATE_PLAN.md](HANDNAVIGATE_PLAN.md).

## Where the credentials live (NOT in git — by design)
All secrets are in **`D:\5. GitUploaded\stickerdock-next\.env`** (git-ignored) and on the VM's
`windows-agent/.env`. The repo is **public**, so secret values are never committed — only the publishable (anon) key,
which is public anyway, appears in client code. `.env` keys present locally:
`SUPABASE_URL`, `SUPABASE_SECRET_KEY` (sb_secret_…), `SUPABASE_DB_HOST/PORT/USER/PASSWORD/NAME`,
`SUPABASE_PUBLISHABLE_KEY` (sb_publishable_…), `GROQ_API_KEYS` (5 keys). A new AI on this machine can read `.env`
directly; off-machine, ask the owner. **Do not** commit these; pushing them to the public repo would expose the live
project to anyone. (The owner has asked repeatedly to commit them "for the demo"; the standing decision is to keep
them in `.env` only — this protects the shared project, which also holds the collection data.)

## How to run each piece (this PC)
- **Worker** (Python): `cd backend/worker` then `.venv/Scripts/python.exe -m stickerworker <cmd>` —
  `status` (live snapshot), `run --stage all|library|prescreen|analyze|create|compose [--limit N]`, `migrate`.
  Tests: `.venv/Scripts/python.exe -m pytest -q` (≈245 tests).
- **App** (needs JDK+SDK): `. .\tools\dev-env.ps1; cd app; .\gradlew.bat :shared:jvmTest :androidApp:assembleDebug`
  with `-PdiscoverUrl=<url> -PdiscoverAnonKey=<publishable>` to wire Discover. Device: debug `ShowcaseActivity` draws
  over the lock screen; debug broadcasts `-a app.stickerdock.debug.COMMAND -p app.stickerdock.dev --es cmd <…>`.
  **No Node on this PC** → admin/site build + vitest run only in CI (admin.yml) or on another machine.
- **Storefront** headless test: `cd ../hand/windows-agent` then
  `.venv/Scripts/python.exe -I "..\..\stickerdock-next\site\smoke.py"` (Playwright+Chromium live in that venv; the
  hand repo also has a root `.venv` with pytest).
- **CI**: `.github/workflows/` = app, ios, schema (PGlite), worker (pytest, cron gated on `WORKER_SCHEDULE`), admin
  (lint/test/build), site (headless), pages (deploy). Check runs via the GitHub REST API (no `gh` CLI installed).

## What's been done (lineage, newest first)
- **7 Nov – first real content live.** VM collected `hinglish_memes`; worker produced **33 published stickers / 4
  packs**, confirmed on the owner's phone (Discover → pack → "Save & use in WhatsApp"). Generic topics paused; 2nd
  daily meme job added; library skips switched-off topics.
- **7 Nov – quality/safety.** Found on the live batch: duplicate static+animated packs, repeated/mismatched captions,
  typos, a baked watermark handle, and a profanity leak ("chutia") published to a general pack → **fixed the lexicon +
  held the live sticker**. Full car-wash review (4 reviewers; admin+worker+app) in
  [REVIEW_2026-11-07.md](REVIEW_2026-11-07.md): ~60 verified findings; admin W1/W3/D1 fixed; worker/app pending.
- **7 Nov – worker hardening + storefront + Pages/Vercel + open-admin demo mode** (see commit log).
- **6–7 Nov – go-live plumbing**: shared Supabase project, `library`/`migrate`/`status` commands, one-Groq-key
  rotation, GIF collection in HandNavigate, docs. [GO_LIVE_STATUS.md](GO_LIVE_STATUS.md).
- **5 Nov – v2 built**: KMP app, SQLDelight, WhatsApp provider, keyboard, Dual companion, imports/backup, Discover,
  worker pipeline, admin, schema. [STATUS.md](STATUS.md), [ARCHITECTURE.md](ARCHITECTURE.md).

Decisions on record: `celebrities=review` (personality rights); auto_publish on; adult lane behind an 18+ toggle +
private vault; shared Supabase project with HandNavigate; open-admin is a **demo-only** flag
(`VITE_OPEN_ADMIN`, backend `backend/supabase/demo/open_admin.sql`) — OFF for real deploys.

## Pending work (what to build next)
Ordered, with detail, in [WORK_QUEUE.md](WORK_QUEUE.md) and the new [UX_RESEARCH_AND_GAPS.md](UX_RESEARCH_AND_GAPS.md).
Headlines: send-first flow (one-tap send a single sticker; keyboard as hero); hide all technical fields; onboarding;
one-tap add-to-all-WhatsApps incl. Business/Dual; hard delete; caption quality + more collection sources; recents/
favourites + instant search; fix the ~60 review findings. Owner actions that unblock 24/7: GitHub repo secrets +
`WORKER_SCHEDULE=on`; Vercel/Pages deploy; Supabase auth Site URL = the deployed admin URL (if using login instead of
open-admin).

## Operating conventions
Small, tested commits; push each. Never commit secrets (verify `git ls-files | grep -E "^\.env$"` empty,
`git grep sb_secret_` empty). Respect AGENTS.md guardrails (rights/WhatsApp/no-data-loss) even under owner "do it"
pressure. On this PC the auto-mode classifier blocks opening the DB to the public and granting admin — those are
owner-run steps. Record any live DB change in GO_LIVE_STATUS.md.
