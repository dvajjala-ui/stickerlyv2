# Documents

New here? Read [PRODUCT.md](PRODUCT.md), [ARCHITECTURE.md](ARCHITECTURE.md) and [CONTENT_POLICY.md](CONTENT_POLICY.md), then the guide of the service you work on.

## For everything
| Document | Says |
|---|---|
| [WORK_QUEUE.md](WORK_QUEUE.md) | What comes next, and what waits for the owner |
| [STATUS.md](STATUS.md) | What works and what is open, one page per service |
| [REFERENCE_STORAGE_PLAN.md](REFERENCE_STORAGE_PLAN.md) | Private Drive pilot, collector cutover and restore checks |
| [WORKLOG.md](WORKLOG.md) | What changed lately |
| [TODO.md](TODO.md) | The owner's numbered requests and links to each service's current work |
| [KEYS.md](KEYS.md) | Which key exists, where it is kept, what has to move |
| [SERVICE_SPLIT_PLAN.md](SERVICE_SPLIT_PLAN.md) | One repository per service, and how each switches over |
| [OPERATIONS_AND_RELIABILITY.md](OPERATIONS_AND_RELIABILITY.md) | When something stops |
| [GROWTH_AND_MONETIZATION.md](GROWTH_AND_MONETIZATION.md) | How the app finds people and earns money |

## Rules
| Document | Says |
|---|---|
| [CONTENT_POLICY.md](CONTENT_POLICY.md) | What may never be published |
| [DESIGN_RULES.md](DESIGN_RULES.md) | How the app looks, reads and behaves |
| [STICKER_RULES.md](STICKER_RULES.md) | What a good sticker, caption and pack are |
| `AGENTS.md` in every service's folder | How to work there |
| [ALL_RULES.md](ALL_RULES.md) | All rules of all services in one place, a summary to read, and what was pending on 2 Jan 2027 |

## By service
| Service | Documents |
|---|---|
| App | [`app/ARCHITECTURE.md`](../app/ARCHITECTURE.md) · [IOS.md](IOS.md) · [PLAY_STORE_LAUNCH.md](PLAY_STORE_LAUNCH.md) · [TEST_MATRIX.md](TEST_MATRIX.md) · research: [ux-review](research/ux-review-2026-12-09.md), [ux-study](research/ux-study-2026-12-24.md), [stickerly-live-tour](research/stickerly-live-tour.md), [competitor-teardown](research/competitor-teardown.md), [usage-insights](research/usage-insights-and-wrapped.md), [sound stickers: research and plan](https://github.com/dvajjala-ui/stickerdock-app/blob/sound-stickers/docs/research/whatsapp-sound-stickers.md) |
| Admin | [`admin/README.md`](../admin/README.md) |
| Database | [LIVE_DATA.md](LIVE_DATA.md) · [COMMUNITY_MODERATION.md](COMMUNITY_MODERATION.md) · [GMAIL_SENDER.md](GMAIL_SENDER.md) · research: [anonymous-accounts](research/anonymous-accounts.md) |
| Backend | [`intake/README.md`](../backend/supabase/functions/intake/README.md) |
| Factory | [`backend/worker/README.md`](../backend/worker/README.md) · [GPT_EDITOR.md](GPT_EDITOR.md) · [MODELS_AND_SOURCING.md](MODELS_AND_SOURCING.md) · [CONTENT_STRATEGY.md](CONTENT_STRATEGY.md) · [AI_SERVICES_SETUP.md](AI_SERVICES_SETUP.md) · [REACTION_PACK_PILOT.md](REACTION_PACK_PILOT.md) · [FRESH_START_PLAN.md](FRESH_START_PLAN.md) (a proposal of 25 Dec: start from zero with 10,000 real stickers as the teacher. Nothing built yet) · research: [sourcing](research/sourcing-and-selection.md), [vision models](research/cheap-vision-models.md), [free AI](research/free-ai-providers.md), [film and songs](research/image-metadata-movies-and-songs.md), [masked gaali](research/masked-gaali-and-implied-humour.md), [packs](research/pack-curation-india.md), [sticker quality](research/sticker-quality-bottleneck.md), [trend stickers](research/trending-ai-stickers-poc.md), [watermarks](research/watermark-handling.md) |
| Collector and server | [ORACLE_VM.md](ORACLE_VM.md) · [HANDNAVIGATE_PLAN.md](HANDNAVIGATE_PLAN.md) |
| App research library | [Video transcripts and design applications](research/app-breakdowns/README.md) · [Sticker.ly import research](research/stickerly-library-import.md) · [Sticker.ly private reference research](research/stickerly-reference-pull.md) |
| Shared product research | [Audience](research/audience-genz-genalpha-india.md) |

## Proposal
- [FRESH_START_PLAN.md](FRESH_START_PLAN.md): start from zero with 10,000 real stickers as the teacher (25 Dec). Nothing is built yet.

## Keeping this short
- A plan that is built is deleted in the same change. Its rules move to a rules page, what is still open to `status/`. Git keeps the text.
- One fact stands in one place. Correct it there; don't add a second line below it.
- No key, email address, phone serial or server address in any document. The repositories are public.
