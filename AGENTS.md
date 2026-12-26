# Working instructions — StickerDock (v2, `stickerdock-next`)

Read `docs/PRODUCT.md`, `docs/ARCHITECTURE.md`, `docs/CONTENT_POLICY.md` and the top of
`docs/WORKLOG.md` before changing anything. Every document is listed in `docs/INDEX.md`. Only
`docs/status/<service>.md` claims what works; every claim there names its test, build or device check.

## What this is
A clean rebuild of StickerDock (the v1 repo `../sticker` stays as reference and keeps running).
Two core capabilities, nothing else until they work end to end:
1. **WhatsApp everywhere** — one sticker library that reaches every WhatsApp on the phone
   (WhatsApp, Business, Dual Messenger/clone, WhatsApp's second account) and stays in sync.
2. **AI sticker factory** — understand collected images, make stickers (direct, recaption,
   cutout, motion, remake), publish individual stickers and auto-built packs to Discover.

## Services
Each service has its own guide; work inside one folder with it. What passes between them is in `contracts/` (owned by the database service; `intake.json` by the backend), and
`contracts/RULES.md` holds the rules they share. Each service also has a repository of its own (docs/SERVICE_SPLIT_PLAN.md). Until one has
switched over, change it here only, then bring its repository up to date with `tools/split/split.py --update`.
`app/AGENTS.md` · `site/AGENTS.md` · `admin/AGENTS.md` · `backend/supabase/AGENTS.md` (database) ·
`backend/supabase/functions/AGENTS.md` (backend) · `backend/worker/AGENTS.md` (factory)

## Owner decisions (2026-11-05)
- 18+ lane = adult humor (double meaning, spicy, savage, dark) with clothed art, age-gated and
  blurred until opted in, plus a private offline-only vault for users' own explicit imports.
- Discover may publish collected memes/stills as found, with source credit and a working
  report/takedown flow that also blocks re-ingestion.
- New Supabase project (separate from v1). Keys live only in local `.env` / CI secrets.
- Device testing on the owner's Galaxy S24 Ultra over USB debugging.
- (2026-12-03) Keep collecting from Pinterest through HandNavigate. The owner accepts the risk that this conflicts
  with Pinterest's developer rules (docs/research/sourcing-and-selection.md). Source credit and the takedown flow
  stay mandatory. The worker's own `harvest` stage uses only permitted sources.

- (2026-12-10) Strong Hindi gaali (madarchod, behenchod, bhosdike and their spellings) is 18+ content: published in
  the 18+ lane only, never in general and never with a child (docs/CONTENT_POLICY.md). The owner keeps stickers
  `2df2636c` (gaali subtitle, to be moved to 18+) and `00060795` (stick-figure joke "1 2 3 4 5 6"); the automatic
  check for nudity, genitals and sex acts is unchanged.
- (2026-12-10) GPT through the owner's ChatGPT login (Codex CLI) runs only on the Oracle VPS, never on GitHub
  Actions; the login file never leaves the VPS (docs/GPT_EDITOR.md).
- (2026-12-23) iPhone is no longer paused. Build iPhone parity and the new features code-only, no device testing for
  now; checking happens later on a real phone and on the live system. The second-WhatsApp (clone/Dual Messenger) work
  stays paused.
- (2026-12-23) The AI may write masked or short-form gaali in the 18+ lane only (chu***a, MC/BC/BSDK/MF), never
  spelled out, never aimed at a woman/relative/group, never on a real person or possible child, and implied "R-rated"
  humour in the style of certified films (`publish_policy.gaali_captions`: masked/short/off, default masked;
  docs/CONTENT_POLICY.md). The hard check for nudity, genitals, sex acts and slurs is unchanged. Open owner choices:
  whether Devanagari `चूतिया` should match Latin `chutiya`, whether `gandu`/`gaand` are kept, and lawyer/Play-policy
  review before public release.
- (2026-12-23) The owner can upload whole sticker packs and many loose stickers in the admin (`/upload`), published to
  the public catalogue under the editorial pseudonym after the same hard safety rules as any upload
  (`settings.owner_packs`, off by default; migration 20261224000004). This replaces TODO 21 ("owners never upload").
- (2026-12-25) No importing of Telegram packs by their link: the code is gone. Telegram's sticker files (`.tgs`, `.webm`) still come in as a ZIP.
- (2026-12-25) All repositories are public for now, so nothing private goes into any of them.
- (2026-12-25) Documents belong to their service. A document about finished work is deleted; design and working rules stay
  (docs/DESIGN_RULES.md, docs/STICKER_RULES.md). `stickerdock-main` is the repository for work on everything at once.

## Hard rules (not owner-adjustable)
- Never publish sexually explicit material (nudity, sex acts). Never sexualise a real,
  identifiable person. Anything showing a child is never 18+ and never paired with adult text.
- When driving the owner's phone over adb: never open chats, send messages, or change
  WhatsApp/account settings. Install/uninstall our own builds and read state only, unless
  the owner is present and asks.
- No secrets in Git. No paid services or public deployments without owner approval.
- Never silently delete user data on import errors; migrations are additive and tested.
- v1 code is the owner's MIT code and may be reused; StickerVault (GPL-3.0) may not be copied.

## How to work
- Put the fact where it belongs and correct what is there: what works or is open on the service's page in `docs/status/`, what waits for the owner in
  `docs/WORK_QUEUE.md`, what changed in `docs/WORKLOG.md`. A plan that is carried out goes away with the change that finishes it.
- Prove a fault before fixing it, with a test that fails first.
- Say what was seen on a phone or the live system and what was only tested. The owner looks at the live system, not at localhost.
- Live data: count first, try with a dry run, write the reason into the row, make it possible to undo, note it in `docs/LIVE_DATA.md`.
  Never delete many rows or files without the owner's yes for exactly that.
- Text for the owner and in the products: short sentences, everyday words, no long dashes.
- No key, email address, phone serial, user id or server address in Git or in a document.
- Several sessions may work in this folder. Commit only your own files, by name.

## Toolchain on the owner's PC
JDK 21 `D:\dev\jdk\jdk-21.0.13+9`, Android SDK `D:\dev\android-sdk`, Gradle home
`D:\dev\gradle-home`, adb `D:\dev\android-sdk\platform-tools\adb.exe`. Source
`tools/dev-env.ps1` (PowerShell) or `tools/dev-env.sh` (Git Bash) first.
Python 3.12: `../sticker/.venv` base interpreter; the worker has its own venv.
