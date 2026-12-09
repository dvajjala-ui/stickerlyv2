# Research library

Deep-dive research + planning so any AI/engineer can understand *why* the system is built the way it is, what is
broken, and the resolution path — not just a task list. Each file follows the same shape: **Problem → How it works
today → What competitors/research say (with links) → Gaps → Resolution path (easiest first) → Open questions**.

Research notes and implementation plans, started 7 Nov 2026.

| File | Covers |
| --- | --- |
| [sticker-factory-plan.md](sticker-factory-plan.md) | December Discover audit and a pilot for themed packs, source motion, humor evaluation, trend selection, and Pinterest sourcing |
| [architecture-and-patterns.md](architecture-and-patterns.md) | the whole system: stack, data flow, the patterns/logic/reasons per component (app, admin, worker, collector), and the top problems→solutions |
| [watermark-handling.md](watermark-handling.md) | detecting & removing watermarks/handles on collected images (open-source tools, pipeline fit, rights caveat) |
| [animated-stickers.md](animated-stickers.md) | real animated stickers vs the current synthetic "bounce"; WhatsApp animated-WebP limits; using GIF/video sources well |
| [competitor-teardown.md](competitor-teardown.md) | Sticker.ly APK teardown (arch, backend, features, monetisation, mod-malware flag), the exact WhatsApp export contract + limits, and what's legally reusable from 5 open-source repos |
| [deduplication.md](deduplication.md) | the dedupe tool's gaps (app + worker), better near-duplicate detection/clustering, keep-best, review UX |
| [stickerly-reference-pull.md](stickerly-reference-pull.md) | a local, never-committed reference database of Sticker.ly packs to study grouping: what the phone, the app screens and the public pack pages each give, their terms, the SQLite schema and the 90-minute procedure (waits for the phone) |
| [app-breakdowns/](app-breakdowns/) | supplied App Breakdown transcripts for future UI/UX research, including onboarding, navigation, motion, trust, feedback and retention patterns |

Related planning already in `docs/`: [UX_RESEARCH_AND_GAPS.md](../UX_RESEARCH_AND_GAPS.md) (send-first flow, competitor
UX), [REVIEW_2026-11-07.md](../REVIEW_2026-11-07.md) (~60 verified code findings), [WORK_QUEUE.md](../WORK_QUEUE.md)
(ordered plan), [AI_HANDOFF.md](../AI_HANDOFF.md) (lineage, how to run, where creds live).

## Method / how to use this
1. Read `architecture-and-patterns.md` to get the mental model.
2. For a feature, read its research file, then turn the "resolution path" into tasks in `WORK_QUEUE.md` with
   acceptance criteria before writing code.
3. Prefer the cheapest resolution that ships value; most items need no new service and no security/key changes.
4. Validate: worker = pytest; storefront = `site/smoke.py` (Playwright); app = `:shared:jvmTest` + device; admin = CI.
