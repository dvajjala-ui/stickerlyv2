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
| [anonymous-accounts.md](anonymous-accounts.md) | anonymous-only accounts (id plus a random name) on Supabase: reinstall survival, abuse controls, minors, and what India's IT Rules (2026 amendment), CERT-In and the DPDP Act still require |
| [usage-insights-and-wrapped.md](usage-insights-and-wrapped.md) | monthly and yearly recaps on the phone, pack and sticker rankings from anonymous counts, similar-sticker suggestions, and why matching people by usage is an 18+ dating feature in the stores |
| [image-metadata-movies-and-songs.md](image-metadata-movies-and-songs.md) | film, dialogue and song metadata from stills and clips: vision models and their rules on naming people, Indic OCR, templates, licence-clean film data, personality-rights cases, movie packs |
| [stickerly-library-import.md](stickerly-library-import.md) | why no USB route copies Sticker.ly's library (it is server-side), the three dumpsys checks for WhatsApp's sticker permission, the legal line, and licensed or open libraries instead |
| [audience-genz-genalpha-india.md](audience-genz-genalpha-india.md) | Gen Z, millennials and Gen Alpha in India: humour and honesty, minors' rules, supporting a cause, trending topics by risk (cricket to politics), and free India trend sources |
| [trending-ai-stickers-poc.md](trending-ai-stickers-poc.md) | AI-made trend stickers: image and video models and prices in Dec 2026, likeness and politics policies, output ownership, AI labelling duties, and a free proof of concept on the worker's keys |
| [cheap-vision-models.md](cheap-vision-models.md) | cheap and free vision models for the sticker judge (10 Dec): prices per 1,000 judgements, free tiers, OpenAI-compatible addresses; what was verified on an official page and what was not; image-generation prices |
| [free-ai-providers.md](free-ai-providers.md) | free tiers of Cloudflare Workers AI (FLUX.2 klein, Llama vision), NVIDIA's API catalogue and Gemini 3.1 Flash-Lite (10 Dec): limits, what each can do for picture metadata and sticker images, terms |
| [sticker-quality-bottleneck.md](sticker-quality-bottleneck.md) | why 1 in 4 stickers is good (9 Dec, 150 live graded): memes used as found, 0 cut-outs, stock photos; the plan (sticker check, cut-out by default, finished-sticker judge, restyle) and which paid AI key to buy |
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
