# Free AI providers for StickerDock, read 10 Dec 2026

**State, 25 Dec 2026:** Gemini reads pictures and compares captions in the live factory; Cloudflare, its stand-in,
refused our token (403) when last looked at on 23 Dec, drawing with it is built and off, and NVIDIA is for tests on a
PC only.

Builds on `cheap-vision-models.md` (paid prices, not repeated here). Nothing was tested with a key, no account was
made. "Not stated" means the page did not say it. Picture counts are my own arithmetic from the stated prices and
are marked "estimate".

## Short answer

| Job | Try first | Why |
|---|---|---|
| Image metadata (tags, mood, category, text, 18+ flags) | Gemini 3.1 Flash-Lite, free tier | Free of charge, takes images, Google key only. But free-tier data trains Google products, and the per-day cap is not published. |
| Image generation / restyle | Cloudflare Workers AI `flux-2-klein-4b` | Generates and edits in one model, about 300 to 380 stickers a day inside the free 10,000 neurons, zero data retention. |
| Avoid | NVIDIA free API for anything automated | Terms say free endpoints are for prototyping, research, development and testing only. |

## 1. Cloudflare Workers AI

| Item | What the pages say | Source |
|---|---|---|
| Free allowance | "10,000 Neurons per day at no charge"; "All limits reset daily at 00:00 UTC". Page dated 2026-12-09 | https://developers.cloudflare.com/workers-ai/platform/pricing/ |
| Past the limit | "further operations will fail with an error" (no surprise bill). Paid: $0.011 per 1,000 neurons on Workers Paid | same |
| Rate limits (per minute) | Image-to-Text 720, Text-to-Image 720, Text Generation 300, Image Classification 3,000, Text Embeddings 3,000. Beta models may be lower. Page dated 2026-12-08 | https://developers.cloudflare.com/workers-ai/platform/limits/ |
| Vision models | `llava-1.5-7b-hf`, `moondream3.1-9B-A2B`, `llama-3.2-11b-vision-instruct`, `llama-4-scout-17b-16e-instruct`, `mistral-small-3.1-24b-instruct`, `gemma-4-26b-a4b-it`, `qwen3.8-27b`, `glm-5.3-flash`, `deepseek-v4.1-flash-1017`, kimi, inkling-2-small (some need Workers Paid or AI Gateway credits) | https://developers.cloudflare.com/workers-ai/models/ |
| Vision cost | `llama-3.2-11b-vision-instruct`: 4,410 neurons per M input tokens, 61,493 per M output tokens. `gemma-4-26b-a4b-it`: 9,091 / 27,273 (the page does not say if it takes images) | pricing page |
| Image generation | `flux-1-schnell` 4.80 neurons per tile + 9.60 per step; `flux-2-klein-4b` 5.37 per input tile + 26.05 per output tile; `flux-2-klein-9b` 1,363.64 per first megapixel; `flux-2-dev` 18.75 / 37.50 per tile per step; `lucid-origin` 636 per tile; `phoenix-1.0` 530 per tile | pricing page |
| Editing | `flux-2-klein-4b`, `flux-2-klein-9b`, `flux-2-dev`, `stable-diffusion-v1-5-inpainting` | models page |
| Background removal | None listed on the catalogue or pricing page | both |
| Embeddings | Text: bge family, `bge-m3` (1,075 neurons per M tokens), `qwen3-embedding-0.6b`. Image input: `embeddinggemma-2` (154 neurons per M tokens) | both |
| Calling | REST: `https://api.cloudflare.com/client/v4/accounts/{ACCOUNT_ID}/ai/run/{model}` with `Authorization: Bearer {API_TOKEN}`. Also OpenAI-compatible `/v1/chat/completions` and `/v1/embeddings` (stated on the Llama vision page; the Configurations page was not read) | https://developers.cloudflare.com/workers-ai/get-started/rest-api/ , https://developers.cloudflare.com/workers-ai/models/llama-3.2-11b-vision-instruct/ |
| Account | Free Cloudflare account, account ID, API token with Workers AI permissions | rest-api page |
| Data | Llama vision and FLUX.2 Klein pages say "Zero data retention: Yes". Training use: not stated beyond that | model pages |
| Terms | Llama needs acceptance of Meta's licence (send `"prompt": "agree"` once). FLUX.2 Klein links Black Forest Labs terms https://bfl.ai/legal/terms-of-service (not read). Commercial-use wording: not stated on the pricing page | model pages |
| Not stated | Image size limits and input schema for Klein; JSON mode for vision models; whether the free allowance covers REST calls (it should, since neurons are account-wide, but the page does not say so); content rules for adult humour | |

Estimates (my arithmetic):
- Tagging with `llama-3.2-11b-vision-instruct`: the page does not give tokens per image. Assuming about 1,700 input tokens (picture + prompt) and 150 output tokens, that is about 17 neurons, so roughly 500 pictures a day. If the image costs 3 times more, still about 200.
- One 512x512 sticker with `flux-2-klein-4b`, assuming 512x512 equals one tile: text-to-image 26.05 neurons gives about 380 a day. Edit with one 512x512 input: 31.4 neurons gives about 318 a day. A 1024x1024 output would be about 4 tiles, so about 90 a day.
- `flux-1-schnell` at an assumed 4 steps: about 43 neurons, so about 230 a day (step count not stated).
- Caption writing with a text model such as `llama-3.1-8b-instruct-fp8-fast` (4,119 / 34,868 per M tokens) is cheap: a 300-in / 60-out call is about 3.3 neurons.
- The 10,000 neurons are shared across all jobs.

Unsuitable or risky: no background-removal model, so cut-outs stay on our current tool. Klein quality for sticker art, Hindi text rendering, and adult-humour filtering are untested. GitHub Actions IPs are not mentioned as blocked anywhere; it is a normal API-token call.

## 2. NVIDIA API catalogue (build.nvidia.com)

| Item | What the pages say | Source |
|---|---|---|
| Free access | Developer Program members get "free access to NIM API endpoints for prototyping" | https://docs.api.nvidia.com/nim/docs/product |
| Allowed use | "for prototyping, research, development and testing purposes only". "Production use involves any use of NIM for purposes other than development, testing, research or evaluation." "Using NIM in production requires an NVIDIA AI Enterprise license" (from $4,500 per GPU per year) | same |
| Credits, rate limit | Not stated on any page read | discover, quickstart, product pages |
| Key | "Get API Key" on a model page, email and password, you join the Developer Program. Phone check: not mentioned | https://docs.api.nvidia.com/nim/docs/api-quickstart |
| Endpoint | OpenAI-compatible base URL: not stated on the pages read | |
| Vision models listed | Nemotron 3.5 Super VL, Nemotron 3 Nano Omni, Mistral Large 4, Inkling 2 Mini/Small, PaliGemma, OCR models (PaddleOCR, Nemotron OCR), Nemotron 3.5 Content Safety ("multimodal model for detecting unsafe and toxic content") | https://build.nvidia.com/models |
| Image generation / edit | FLUX.2-klein-4B, FLUX.1-dev, FLUX.1-Kontext-dev, FLUX.1-schnell, FLUX 3 Image Klein, Qwen-Image, Qwen-Image-Edit, Stable Diffusion 3.5 Large | same |

Verdict: the model list is wide and good (Qwen-Image-Edit, Kontext, a content-safety model, OCR), but the terms limit the free endpoints to prototyping and testing. A daily automated factory that publishes to a public app is "production". Use it only for one-off experiments and comparing models, never as a pipeline dependency. Free limits are unknown, so plan nothing around it.

## 3. Google Gemini API (AI Studio)

| Item | What the pages say | Source |
|---|---|---|
| `gemini-3.1-flash-lite-preview` | Deprecated: "shut down on May 25, 2026"; page tells you to move to Gemini 3.1 Flash-Lite. Do not build on the preview. Inputs: text, image, video, audio, PDF; output text; 1,048,576 input tokens, 65,536 output | https://aistudio.google.com/docs/models/gemini-3.1-flash-lite-preview |
| Gemini 3.1 Flash-Lite (current) | Free tier: yes, "Free of charge". "Used to improve our products": Yes on free, No on paid. Paid: $0.25 in, $1.50 out per M tokens | https://aistudio.google.com/docs/pricing |
| Gemini 3.1 Flash Lite Image | Free tier "Not available"; paid about $0.0336 per 1K image. Free-tier column says data used: Yes | same |
| Free-tier numbers (RPM / RPD) for Flash-Lite | Not stated. The rate-limit page lists numbers for only a few other models and says "Specified rate limits are not guaranteed"; you see your own limits at aistudio.google.com/rate-limit (login) | https://aistudio.google.com/docs/rate-limits |
| Limit scope | "per project, not per API key"; daily quota "resets at midnight Pacific time" | same |
| Region | The regions page says the Gemini API and AI Studio are available in listed countries and the page text names India; it does not mention the free tier on that page | https://aistudio.google.com/docs/available-regions |
| Image token cost | Not stated on the model page (earlier note: 258 tokens for a small image) | |
| Calling | Google key from AI Studio; OpenAI-compatible endpoint `https://generativelanguage.googleapis.com/v1beta/openai/` (from earlier notes, not re-read) | |
| Content rules | Not stated on pages read. Google's safety filters can block edgy or adult-humour images; test with real samples | |

Estimates: image tagging is about 400 to 800 tokens in, 150 out. If the unverified 500 requests-per-day figure is right, about 500 pictures a day; treat as unknown until the AI Studio limits page is read after login. No free image generation: image models need billing.

Risks: free-tier prompts and pictures may be used to improve Google products. Pictures we collect are mostly public memes, but never send private user uploads or the 18+ vault on the free tier. Free limits can change without notice and a project may need verification ("some projects need verification").

## Recommendation

1. Image metadata: try **Gemini 3.1 Flash-Lite free tier** first (best vision and Indic text reading in earlier notes, JSON schema output, one key). Run 30 labelled tiles, including Hinglish text and clothed 18+ jokes, and compare with **Cloudflare `llama-3.2-11b-vision-instruct`** as the second free path (zero data retention, about 500 a day, 720 per minute). Use both and fall back from one to the other when one returns a rate-limit error. Keep Groq as is until these beat it on the 30 tiles.
2. Generation and restyle: try **Cloudflare `flux-2-klein-4b`**. Test 20 stickers (text-to-image and edit) before relying on it. Expect about 300 a day, shared with tagging.
3. Cut-outs: neither service lists a background-removal model; keep the current method.
4. Avoid: NVIDIA free endpoints in the pipeline (prototype-only terms); the deprecated Gemini preview model; sending private or vault images to the Gemini free tier; any plan that assumes unpublished free limits.
5. Safety stays ours: the child and nudity checks must not depend only on a free provider's filter. Keep our own check on every picture.

## Sources (all read 10 Dec 2026)
- https://developers.cloudflare.com/workers-ai/models/flux-2-klein-4b/
- https://developers.cloudflare.com/workers-ai/models/
- https://developers.cloudflare.com/workers-ai/platform/pricing/
- https://developers.cloudflare.com/workers-ai/platform/limits/
- https://developers.cloudflare.com/workers-ai/get-started/rest-api/
- https://developers.cloudflare.com/workers-ai/models/llama-3.2-11b-vision-instruct/
- https://build.nvidia.com/explore/discover (no limits or terms on it)
- https://build.nvidia.com/models
- https://docs.api.nvidia.com/nim/docs/product
- https://docs.api.nvidia.com/nim/docs/api-quickstart
- https://aistudio.google.com/docs/models/gemini-3.1-flash-lite-preview
- https://aistudio.google.com/docs/pricing (first 100,000 of 115,189 characters read)
- https://aistudio.google.com/docs/rate-limits
- https://aistudio.google.com/docs/billing
- https://aistudio.google.com/docs/available-regions
- Not found: Cloudflare data-usage page (404), the Klein input schema, the BFL terms, the NVIDIA OpenAI base URL.
