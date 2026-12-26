# Cheap vision-judge LLM APIs, read 10 Dec 2026

**State, 25 Dec 2026:** the judge is built and would use Google's `gemini-flash-lite-latest`, but it has never run,
because there is no `JUDGE_API_KEY` yet (owner).

Research notes for the sticker judge (`backend/worker/stickerworker/ai/sticker_judge.py`, TODO 20), gathered by a
research agent on 10 Dec 2026. Nothing here was tested with a real key. Prices change: read the provider's own
pricing page before paying. The judge takes any OpenAI-compatible endpoint, so the model is a setting
(`JUDGE_MODEL`, `JUDGE_BASE_URL`), not code.

Cost per 1,000 judgements = 0.8M input tokens + 0.08M output tokens (image included in the 800 input tokens).
"V" = verified on an official page this session. "3P" = third-party page (OpenRouter, fal, Together, Fireworks, SiliconFlow, blogs). "NV" = not verified.

## Vision judges

| Provider / model | In / Out $ per 1M | $ per 1,000 judgements | Image billing | Free tier | OpenAI-compatible / JSON | Buy from India |
|---|---|---|---|---|---|---|
| Z.ai GLM-4.6V-Flash | Free / Free (V, docs.z.ai) | $0 | NV (tokens not documented) | Free model, rate limits NV | Base `https://api.z.ai/api/paas/v4` (chat/completions). No JSON-mode parameter documented; JSON only by prompting (V) | NV (Z.ai international signup; card acceptance NV) |
| Z.ai GLM-4.6V-FlashX | 0.04 / 0.4 (V) | 0.064 | NV | no | same as above | NV |
| Z.ai GLM-4.6V | 0.30 / 0.90 (V) | 0.31 | NV | no | same | NV |
| Z.ai GLM-4.5V | 0.60 / 1.80 (V) | 0.62 | NV | no | same | NV |
| OpenAI gpt-5-nano | 0.05 / 0.40 (V, developers.openai.com) | 0.072 | NV for this model (patch-based; page did not give it) | none (pay-as-you-go) | Yes, native; structured outputs (general knowledge, not re-verified) | Intl card, platform.openai.com (general knowledge) |
| OpenAI gpt-4o-mini | 0.15 / 0.60 (V) | 0.17 | NV (older models inflate small-image tokens) | none | same | same |
| OpenAI gpt-5-mini | 0.25 / 2.00 (V) | 0.36 | NV | none | same | same |
| Anthropic Claude Haiku 5.5 (prompts <=100K) | 0.10 / 0.50 (V, platform.claude.com) | 0.12 | ceil(w/28) x ceil(h/28) tokens: 160x160 = 36, 512x512 = 361 (V) | none, min $5 credit purchase (V) | Own Messages API (OpenAI-SDK compat layer NV); tool use / JSON available; batch -50% (V) | Credit card; Indian cards often fine (NV) |
| Google Gemini 2.5 Flash-Lite | 0.10 / 0.40 (V, aistudio.google.com/docs/pricing; text/image/video rate) | 0.11 | <=384px both sides = 258 tokens; larger = 258 per 768px tile (V, image-understanding doc; may differ on 3.x models) | Yes (free-tier column "Yes") | OpenAI-compat endpoint `https://generativelanguage.googleapis.com/v1beta/openai/` (general knowledge, not re-read); native `responseSchema` JSON | Google AI Studio key; billing via Cloud with international card (NV for India specifics) |
| Google Gemini 3.1 Flash-Lite | 0.25 / 1.50 (V) | 0.32 | as above | Yes | same | same |
| Google Gemini 3.5 Flash-Lite | 0.30 / 2.50 (V) | 0.44 | as above | Yes | same | same |
| Google Gemini 3 Flash Preview | 0.50 / 3.00 (V) | 0.64 | as above | Yes | same | same |
| Google Gemini 3.6 / 3.8 Flash | 0.75 / 3.75 through 2026, 1.50 / 7.50 from 1 Jan 2027 (V) | 0.92 now, 1.84 in 2027 | as above | Yes | same | same |
| Google Gemma 4 (AI Studio) | Free on free tier, no paid tier (V) | $0 | NV | Free; limits NV (see below) | Gemini API | same |
| OpenRouter Gemma 4 31B | 0.096 / 0.296 (3P, openrouter.ai) | 0.10 | NV | -- | OpenAI-compat `https://openrouter.ai/api/v1`; response_format listed | Card/crypto on OpenRouter (NV) |
| OpenRouter Gemma 4 26B A4B | 0.0433 / 0.159 (3P) | 0.048 | NV | -- | same | same |
| OpenRouter `google/gemma-4-31b-it:free`, `google/gemma-4-26b-a4b-it:free` | free (3P) | $0 | NV | Free variants; OpenRouter limits for free models not re-verified (page said only 429 = retry) | same | same |
| OpenRouter other free image-input models | free (3P): `nvidia/nemotron-3.5-super-vl:free`, `nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free`, `meta/muse-ember-1.1:free`. The `perplexity/pplx-decider-*` and nemotron rerank/embed ones are decision/embedding models, not judges | $0 | NV | -- | same | same |
| Alibaba qwen3-vl-plus (Singapore intl.) | 0.20 / 1.60 for <=32K (V, alibabacloud.com) | 0.29 | per-pixel rule not found on the pages read (NV) | 1M tokens free for 90 days (V) | DashScope OpenAI-compat intl endpoint (`dashscope-intl.aliyuncs.com/compatible-mode/v1`, general knowledge, not re-read) | Alibaba Cloud intl account, card (NV for India) |
| Alibaba qwen3-vl-flash / qwen-vl-max / qwen-vl-plus | NV: not on the Singapore page excerpt | NV | NV | NV | NV | NV |
| OpenRouter Qwen4 35B A3B | 0.024-0.06 in / 0.144-0.36 out (3P, several providers) | ~0.02-0.08 | NV; image support not confirmed on page | -- | OpenRouter | NV |
| DeepSeek `deepseek-flash` (V4.1-Flash-1017), vision = yes | cache miss 0.15 / 0.60 off-peak, 0.30 / 1.20 peak (V, api-docs.deepseek.com) | 0.17 off-peak, 0.34 peak | NV | none | OpenAI-compat (general knowledge); JSON NV | NV (Chinese provider; Indian card acceptance NV) |
| Moonshot Kimi K3 / K3.1 Pro (image + video input, V from guide) | prices not rendered on official page; OpenRouter shows ~$2 / $10 (3P); Together $3 / $15 (3P) | ~2.4 | NV | none | `https://api.moonshot.ai/v1`, JSON mode yes (V) | NV. K2 retired by end Dec 2026 (V). Far too expensive for a judge |
| Mistral Small 4 | 0.15 / 0.60 (V, docs.mistral.ai) | 0.17 | NV | free tier NV (page only said Moderation 2 is free) | OpenAI-style API, JSON schema (general knowledge) | NV |
| Ministral 3 (3B / 8B / 14B) | 0.10/0.10, 0.15/0.15, 0.20/0.20 (V) | 0.088 / 0.13 / 0.18 | NV; vision on Ministral 3 is NV from the page | NV | same | NV |
| xAI grok-4.3 / 4.20 | 1.25 / 2.50 (V, docs.grok.com) | 1.20 | NV | none | OpenAI-compat | too expensive |
| Groq | vision models: NV. Models page and limits page did not show a vision model or free limits | NV | NV | NV | OpenAI-compat `https://api.groq.com/openai/v1` | NV |
| SiliconFlow | DeepSeek-V4-Flash-Vision-Exp 0.44 / 1.32 (3P); Qwen-VL/GLM-V not listed in excerpt | ~0.46 | NV | $1 new-account credit (3P) | OpenAI-compat | NV |
| Together | GLM-5.3-Flash 0.15 / 0.50, MiniMax M3.1 Flash 0.15 / 0.60 (3P); vision support NV | ~0.16 | NV | none seen | OpenAI-compat | NV |
| Fireworks | GLM 5.3 Flash 0.15 / 0.50, DeepSeek V4.1 Flash 0.30 / 1.20 (3P); vision NV | ~0.16 | NV | none | OpenAI-compat | NV |
| MiniMax, Doubao/Seed | NV (not researched in depth) | NV | NV | NV | NV | NV |

Notes
- Gemini 2.5 Flash-Lite at $0.10 / $0.40 is still listed, but check deprecation dates before building on it; the pricing page flags other older models as deprecated (2.5 Flash Image shuts 15 Mar 2027).
- Gemini free-tier limits: official docs do not publish per-model numbers (the rate-limits page says "view in AI Studio"; the AI Studio rate-limit page needs login, not read). Only third-party figures (NV, conflicting): Gemini 3.1 Flash-Lite 15 RPM / 250K TPM / 500 RPD; Gemma 4 26B and 31B 15 RPM / 1,500 RPD; Gemini 3.5 Flash about 20 RPD. 300 judgements a day fits the 500 RPD Flash-Lite figure only if that is right. Limits are per project and the daily quota resets at midnight Pacific (V).
- Google AI Studio free-tier data may be used to improve products (general knowledge; not re-verified); matters for private images.
- Hindi/Hinglish quality was NOT tested; no benchmark was read. Qwen, Gemini and Claude are generally strongest on Indic scripts (general knowledge, not verified). Test on 30 labelled tiles before committing.
- Z.ai pricing page lists no GLM-5V (V). OpenRouter lists "Z.ai: GLM 5.3 Flash" at $0.023 / $0.068 batch (3P) but its page showed no image input, so likely text-only.

## Image generation / editing (price per image)

| Model | $ / image | Source | Transparent background? |
|---|---|---|---|
| Gemini 3.1 Flash Lite Image | 0.0336 (1K) | V aistudio pricing | no free tier; alpha NV |
| Gemini 2.5 Flash Image (deprecated, shuts 15 Mar 2027) | 0.039 | V | NV |
| Nano Banana 2.1 / 3 | 0.0336 (1K) | V | NV |
| Gemini 3.1 Flash Image (Nano Banana 2) | 0.045 (0.5K), 0.067 (1K) | V | NV |
| Nano Banana Pro (Gemini 3 Pro Image) | 0.134 (1K/2K) | V | NV |
| OpenAI gpt-image-2 / 2.5 / 2.6 | token priced: $8 in / $30 out per 1M image tokens; ~ $0.053 per image at Together (3P), fal lists $1 "unit" (unclear) | V / 3P | gpt-image models support transparent PNG (general knowledge, not re-verified) |
| Qwen-Image 2.1-turbo | 0.016 | V alibabacloud intl | NV |
| Qwen-Image 3.0 | 0.03 (1K), plus 0.003 input image | V | NV |
| Qwen-Image 2.0 | 0.035 | V | NV |
| Qwen-Image 3.0 Pro | 0.04 (1K) | V | NV |
| Seedream V4.5 (edit or t2i) | 0.04 | 3P fal.ai | NV |
| Seedream 5.0 Pro | 0.0675 | 3P fal.ai | NV |
| FLUX Kontext | NV on fal page; FLUX.2 [dev] 0.0154 on Together (3P) | 3P | NV |
| Z.ai CogView-4 | 0.01 | V docs.z.ai | NV |
| Z.ai GLM-Image | 0.015 | V | NV |
| xAI grok-imagine-image | 0.02 (v2.0: 0.04) | V docs.grok.com | NV |
| Bria RMBG 2.0 (background removal only, not generation) | 0.018 | 3P fal.ai | yes, cut-out |
| Kimi image generation | none found | -- | -- |

## Sources (all read 10 Dec 2026)
- https://aistudio.google.com/docs/pricing (redirect of ai.google.dev/gemini-api/docs/pricing); page truncated at 100K chars, remainder also read
- https://aistudio.google.com/docs/rate-limits (no free-tier numbers for Flash-Lite)
- https://aistudio.google.com/docs/image-understanding.md.txt
- Web search on Gemini free tier limits (third-party, conflicting): activepieces.com blog, developersdigest.tech, tilnote.io
- https://docs.z.ai/guides/overview/pricing ; https://docs.z.ai/guides/vlm/glm-4.6v
- https://developers.openai.com/api/docs/pricing (image-token guide not read: redirect not followed)
- https://platform.claude.com/docs/en/about-claude/pricing ; https://platform.claude.com/docs/en/build-with-claude/vision
- https://www.alibabacloud.com/help/en/model-studio/model-pricing (first 100K chars of 166K read; rest had nothing relevant)
- https://platform.kimi.ai/docs/pricing/chat (price tables empty in fetch); https://platform.kimi.ai/docs/guide/use-kimi-k3-model
- https://docs.mistral.ai/inference/pricing
- https://docs.grok.com/docs/models
- https://api-docs.deepseek.com/quick_start/pricing
- https://console.groq.com/docs/models ; https://console.groq.com/docs/rate-limits (no vision info)
- 3P: https://openrouter.ai/models?... (free + cheapest image-input lists), https://openrouter.ai/google/gemma-4-31b-it:free, https://openrouter.ai/qwen/qwen4-35b-a3b, https://openrouter.ai/z-ai/glm-5.3-flash, https://openrouter.ai/moonshotai/kimi-k3.1-pro, https://www.siliconflow.com/pricing, https://www.together.ai/pricing, https://fireworks.ai/pricing, https://fal.ai/pricing
- Not readable / not completed: ai.google.dev AI Studio rate-limit page (login), openai.com/api/pricing (returned plans page), Qwen3-VL-Flash price, Groq vision, Moonshot token prices, Doubao, MiniMax.
