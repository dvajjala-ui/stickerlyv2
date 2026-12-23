# Models and sourcing: decisions (23 Dec 2026)

How to read this: **Repo** = what the code and records say. **Checked** = read on the provider's own page on
23 Dec 2026. **Recommendation** = proposed, not yet done. "Not verified" = no official number or wording found.
Section 0 was added after checking the live database (read only); where it differs from the text below, it wins.

## 0. Checked on the live project (23 Dec 2026)

- **Arrivals are about 40 pictures a day**, not the 160 the budgets allow (9 days, 14-22 Dec), and 5 to 20 of each day's
  40 were used. The queue of 226 is not caused by too much intake, so leave the daily targets as they are. The
  limit is reading: the worker runs 11 to 16 times a day and asks for 64 to 96 pictures, but Groq answers "rate limited"
  and 34 to 52 get read (17-22 Dec). Groq's own answer (23 Dec, 00:09 UTC): the daily
  token limit is what stops us, 198,761 of 200,000 used, refilling evenly over 24 hours. Our log shows 124K for the same
  day, because Groq appears to count what a request reserves (5,806) and not what it uses (about 4,600). An extra picture
  in a request costs about 630 tokens, the instructions about 2,800, so more pictures per request is the free gain.
- **Three pictures per request (24 Dec, not tried):** the worker sends two, because it counts 2,048 tokens a picture
  against the 8,000 a minute. Setting the repository variable `GROQ_VISION_TPM` to 9000 makes it three, without a code
  change; if Groq refuses the size (413), the worker goes back to two. Estimate from the numbers above: about a fifth
  fewer tokens per picture. Compare the readings of the same pictures at two and three before keeping it.
- **What makes stickers weak:** the nightly GPT review marked 66 published stickers as weak; 64 are pictures published
  as found, mostly with tiny or long text, several panels, or a distant subject.
- **Where pictures come from:** Pinterest 1,391 (512 used), Openverse 68 (40), Imgflip 50 (38), Wikimedia stills 41 (25),
  Wikimedia clips 6 (0 used). Flickr and Reddit have brought nothing, so stopping them changes nothing today.
  Imgflip and Openverse have the best share used; Wikimedia clips do not justify "more" yet.
- **Why 712 were rejected:** topic too generic 181, not a sticker 196 (156 the model would skip, 37 too much text, 3 text
  posts), duplicate 140, animals switched off 65, low score 37, real or protected people 40, private child photo 12, the
  rest small. The first lever is better topics, not looser filters.
- **Caption duplicate check** (`embeddings.dedupe`) is on, not off.
- **Caption safety gap:** 10 of 148 captioned stickers were published while the safety check could not answer.
- **Models decided:** metadata stays on `gemini-flash-lite-latest` (proven live); the sticker judge moves to the same
  model, because `gemini-2.5-flash-lite` returned 404 for us. `gemini-3.5-flash-lite` is a candidate, not tested here.

## 1. Models

| Job | Today (repo) | Recommendation | Fallback | Free limit, cost (checked) | Why |
| --- | --- | --- | --- | --- | --- |
| Read a picture | Groq `qwen/qwen3.8-27b`, 60/day | Keep | None in code: the run waits. Test Gemini (step 7) | 10 requests/min, 100/day, 8K tokens/min, 200K tokens/day [G1]. Free | Groq's only generally usable image model [G2]. Listed as preview [G3] |
| Metadata | `gemini-flash-lite-latest`, 100/day; Cloudflare `llama-3.2-11b-vision-instruct` behind it | Keep (section 0) | Cloudflare, as now (403 noted in TODO 24, not re-checked) | Gemini free; numbers not published [A3]. Paid $0.30 in / $2.50 out per 1M [A1]. Cloudflare 10,000 neurons/day [C1] | Stable, no shutdown date [A2][A4]. 3.1 Flash-Lite ends 7 May 2027 |
| Captions | GPT `gpt-6.2-sol` (Codex, VPS); trends `gpt-6-luna`; review `gpt-6.1-terra` | Keep | Groq `openai/gpt-oss-120b` (already automatic) | Owner's ChatGPT plan. Plus: Sol 17-180 messages per 5 h; `codex exec` listed [O1] | Sharpest lines in the 10 Dec bench |
| Small text (pack names; rank is on the 120b) | `openai/gpt-oss-20b` | Keep | `openai/gpt-oss-120b` by variable | 10/min, 100/day, 200K tokens/day [G1]. Free | Production model [G3] |
| Safety (captions) | `openai/gpt-oss-safeguard-20b` | Keep, and fix the gap below | Hard rules in `policy.py` | 3/min, 100/day, 2K tokens/min [G1]. Free | Takes our own policy. Preview [G3] |
| Judge of the finished sticker | None (`JUDGE_API_KEY` unset); default `gemini-2.5-flash-lite` | `gemini-flash-lite-latest` (section 0), record-only first | GPT nightly review | Free; paid about $0.44 per 1,000 [A1] | 2.5 is limited to past users [A4], so a new key would likely fail and switch the judge off |
| Embeddings | `gemini-embedding-001`, 200/day | Keep | None wired (Cloudflare `bge-m3` possible) | Free input [A1]; numbers not published. Ends 14 May 2028 [A2] | Changing model means embedding everything again |
| Cut-out | `rembg` `isnet-general-use` on the runner; switch off | Keep; turn on after samples (step 6) | Captioned card | Free, local. Code Apache-2.0; weights licence not verified [R1] | Makes stickers, not memes |
| Image generation | 0/day; a FLUX client exists, nothing calls it | Stay at 0; later test 20 with `flux-2-klein-4b` | None | About 31 neurons per 512 px edit [C1]; Gemini image models have no free tier [A1] | Fix sourcing and judging first |

Things that change the picture:
- **60 reads a day is the free ceiling.** Estimate: about 3,100 tokens a picture x 60 = 187K of Groq's 200K a day.
  Do not raise `vision_per_day`. With 46% of finished pictures used, that is about 28 used pictures a day, below the
  40-80 stickers in CONTENT_STRATEGY.
- **Groq's table says "Developer plan" but matches the token limits our account showed.** Confirm on the account's
  limits page. If 100 requests/day holds, `text_per_day: 400` is not reachable per model.
- **The caption safety check fails open** (repo, `pipeline/captions.py`): when it cannot answer, lines publish on the
  hard rules alone. Recommendation: leave the picture for the next run instead.
- **Gemini's free terms (owner decision)** [A5]: the API may not be used in an app "directed toward, or likely to be
  accessed by" under-18s; free data may train models and be read by people; no personal information may be sent;
  apps offered in the EEA, UK or Switzerland must use paid. Our 18+ gate covers only one lane, and collected pictures
  show real people. Decide whether to rely on it, pay, or move these jobs elsewhere. This is not legal advice.
- Groq says it keeps no inference data by default [G4]. No paid service is needed for this plan.

## 2. Images

Facts (repo): 617 sources used, 712 rejected (54% of finished), 226 screened and waiting. Up to 100 collected plus
60 harvested a day can arrive for 60 reads. Uploads go first.

| Source | Recommendation | Rights and credit |
| --- | --- | --- |
| User uploads | **More**; first in the queue | Published as sent; uploader's pseudonym; report and takedown |
| Pinterest (HandNavigate) | **Keep** (owner, 3 Dec), the main source; steer by topic results | Pinterest's rules forbid this [P1]; owner accepts. Credit and takedown mandatory |
| Imgflip templates | Keep, recaption in Hinglish | Permission belongs to each content owner [I1]; `get_memes` needs no key [I2]. Credit as found |
| Wikimedia short clips | **More** | Licence per file; name author and licence; share-alike applies to changed files [W1] |
| Openverse, Wikimedia stills | Keep stills off (`harvest.stock`) | CC licence per item; 41 of 47 stock photos were not stickers |
| Flickr (in `collect.sources`) | **Stop** | Commercial use needs a commercial key [F1]; Openverse covers its CC photos |
| Reddit (in `collect.sources`) | **Stop** (owner decides) | API closed to new apps (repo research, 2 Dec); collecting anyway means going around it |
| Imgur (harvest `risk_sources` default) | **Remove** | AGENTS.md: the worker's harvest uses only permitted sources. Inert today (no key) |
| Sticker.ly | Structure reference only | Nothing enters the catalogue |

No collection behind a login or around a block. CONTENT_STRATEGY mentions a "signed-in run" to verify a HandNavigate
topic; the owner should confirm what that sign-in is used for. One account per service; limits are not dodged.

**Daily targets (recommendation).** Now: `collect.daily_images` 40 and `harvest.daily_images` 10, so at most 50 arrive
for 60 reads. When fewer than 60 wait: 60 and 15. Keep the queue between 30 and 120.

**The 226 waiting:** delete nothing. They are already ranked, so the best go first.

**The rejections:** count them by `last_error`, site and topic before changing any filter. Requeue only those whose
rule has since changed (for example `animated_paused`). Switch off a topic when under a quarter of at least 30
finished pictures were used. Safety and takedown rejects are never requeued.

## 3. Metadata

Facts (repo):

| Group | Fields | Used for |
| --- | --- | --- |
| First read | kind, text, language, category, topic, template, mood, tags, emojis, description, reply_context, sticker_score, best_recipe, crop, caption_ideas | Making, packs, captions |
| Safety | nsfw, minors_likely, real_person, public_figure, violence, hate, politics | Policy |
| Metadata stage | search_words, occasion, situation, text_script, reaction, subject, region, content_labels | Admin filters and search; search_words and mood also become tags |
| Public sticker | caption, description, tags, emojis, category | All that app search reads |

Gaps: the words printed on the picture, situation, reaction and occasion are not searchable fields in the app. New
stickers keep 20 tags with the first read's ahead, so search words can be cut off. `embedding vector(384)` columns are
unused (vectors live in `sticker_embeddings`). `text_script`, `region` and `content_labels` are catalog-only.

Add only these (recommendation, additive migration):
1. Picture text in sticker search. No AI cost.
2. `reaction` (fixed list) and `situation` (falling back to reply_context) on the sticker, for search and packs.
3. `occasion` on the sticker, for festival and Monday or salary-day packs.
4. Later, after a labelled test: `film` and `dialogue` with a confidence. Never an actor as a pack key.

## 4. Order of work

| # | Step | Who | Cost | Worked when |
| --- | --- | --- | --- | --- |
| 1 | Add a second free picture reader for when Groq is rate limited (compare first, step 7; the Gemini terms above are the owner's decision) | Agent, then owner | Free | 60 or more pictures read a day; waiting falls below 60 |
| 2 | Read Groq's limits page; make the safety check wait instead of failing open | Owner, then agent | Free | No new sticker published without a safety verdict |
| 3 | Done for reasons (section 0). Next: switch off generic topics | Agent | Free | "Topic too generic" stops growing |
| 4 | Grade 20 good and 20 bad; add the judge key, `sticker_judge: record`; enforce at 80% agreement | Owner, then automatic | Free tier | Share graded good rises toward 3 in 5 |
| 5 | The metadata fields 1-3 | Agent; owner applies | Free | 20 chosen searches find more than today |
| 6 | Look at cut-out samples, then turn `cutout_default` on | Owner | Free | At least 3 in 5 samples graded good |
| 7 | Same 30 pictures through Groq, Gemini, Cloudflare (Hinglish, Devanagari, a child, a real person) | Agent | Free tier | A named fallback for reading, with no missed safety flag |
| 8 | 20 restyle samples | Agent; owner judges | Free neurons | Owner keeps 15 of 20 |

## Sources (checked 23 Dec 2026 unless marked repo research)

- [G1](https://console.groq.com/docs/rate-limits) [G2](https://console.groq.com/docs/vision)
  [G3](https://console.groq.com/docs/models) [G4](https://console.groq.com/docs/your-data)
- [A1](https://aistudio.google.com/docs/pricing) [A2](https://aistudio.google.com/docs/deprecations)
  [A3](https://aistudio.google.com/docs/rate-limits) [A4](https://aistudio.google.com/docs/models)
  [A5](https://aistudio.google.com/docs/terms)
- [C1](https://developers.cloudflare.com/workers-ai/platform/pricing/) · [O1](https://learn.chatgpt.com/docs/pricing) ·
  [R1](https://github.com/xuebinqin/DIS)
- [I1](https://imgflip.com/terms) [I2](https://imgflip.com/api) [F1](https://www.flickr.com/services/api/tos/)
  [W1](https://commons.wikimedia.org/wiki/Commons:Reusing_content_outside_Wikimedia)
- [P1](https://policy.pinterest.com/en/developer-guidelines) (repo research, 2 Dec, not re-read);
  [research/sourcing-and-selection.md](research/sourcing-and-selection.md)
