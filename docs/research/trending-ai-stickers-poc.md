# Trending AI stickers: a free proof of concept first, paid models second

Status (9 Dec 2026): asked by the owner on 9 Dec 2026 as TODO point 18(f) ("trending topics such as politics and
movies, and trending stickers made directly through different new AI services; a proof of concept for all of these
requirements"). Research only. Nothing is built, and no new paid service is used without the owner's approval.

The short answer is that StickerDock can make trending AI stickers today at zero cash, by adding two free trend feeds to
the existing `trends` stage, having Groq write sticker ideas, drawing the art on the Cloudflare free allowance
(about 90 images a day), and keeping the worker's own caption renderer, cut-out, gate and policy. The paid step up is
Google's Nano Banana 3 (released 8 Dec 2026), which returns a transparent PNG for **$0.0336 per 1K image**, so 100
stickers a day cost about **$3.36 (about ₹302)** ([Gemini API pricing](https://aistudio.google.com/docs/pricing)). Two
facts shape the design. First, every provider forbids politician and actor likenesses, so "politics and movies"
stickers must be topic stickers (the event, the dialogue, the mood, original characters) and never caricatures.
Second, every AI-made sticker needs a visible label and a stored record, because India's IT Rules amendment has been in
force since 20 Feb 2026. Rupee figures use an assumed rate of ₹90 per US dollar, which is not from the notes and
should be checked.

## Problem

The owner wants stickers that follow what India is talking about (politics, movies, cricket, festivals) and are made
by the newest AI services, not only collected. Six questions sit under that: which image and video services have an
API in December 2026 and what they cost; which give transparent sticker-style output with readable Hindi or Tamil
text; what each allows for politicians, actors and copyrighted characters; who owns the output; what labelling the
IT Rules amendment of February 2026 requires; and which India trend sources can be read free. The last question is
what a proof of concept (POC) on the existing worker costs per day. The notes this page rests on were gathered on
9 Dec 2026 from provider pages where possible; where they used third-party sources this page says so.

## How it works today

**Trends.** The `trends` stage (`backend/worker/stickerworker/pipeline/trends.py`) reads the Google Trends India RSS
feed into a `trends` table. It keeps titles, keywords and links only, never article bodies or pictures. It skips
tragedy words (death, accident, blast and similar), drops any trend that names a protected person, and switches off
fetched items after 48 hours. PIB's RSS reader still exists but has been off by default since 8 Dec 2026, because the
address began serving an HTML page. Each trend gets a score from the log of its approximate traffic and a category
(festivals, movies, songs or trending). The owner can add topics by hand, and those are never expired automatically.
Trends today only steer collected pictures: `create` matches a sticker to a trend by phrase, it does not draw
anything new.

**Recipes and gates.** Every collected picture goes through `prescreen.py` (decode, quality numbers, duplicates,
takedowns, OCR), then analysis, then `recipes.py`, which picks from five recipes: direct (publish as found), recaption
(new caption on a reaction picture), cutout (subject cut out with rembg, using only a commercially usable model),
motion (zoom or pop effect on a still) and remake. A clip route handles real GIF and video sources. `create.py` renders
and validates to the WhatsApp format, then `gate.py` scores each sticker 0 to 100. Since 9 Dec 2026 the gate only
records its score and never holds a sticker back. The caption renderer sets Devanagari in a bundled Noto Sans
Devanagari font, so Hindi captions are drawn by the worker, not by an image model. The worker has no Tamil font.

**Policy.** `policy.py` holds the content gate: no protected people (names from standing court orders), no politician,
party, election or government as the subject when the owner's politics switch is on "block", no sexualising a real
person, and nothing with a child in the 18+ lane. `docs/CONTENT_POLICY.md` repeats these rules and also requires an
"AI-generated" label on every sticker AI made or captioned, citing the February 2026 IT Rules amendment. The worker
already stores an `ai_generated` flag per sticker, but the notes did not check whether Discover shows it.

**Keys.** The worker's configuration reads Groq keys (vision, text and a safety judge) and Supabase keys. The root
`.env.example` also lists `CLOUDFLARE_ACCOUNT_ID` and `CLOUDFLARE_API_TOKEN`, described as "original sticker art
(Cloudflare Workers AI FLUX.1 schnell)". A search of the worker package finds no code that uses them. The plan to draw
original art is old (BACKLOG item 15, v1's `tools/original_artwork.py`, "not run yet") and the worker has a budget
named `image_gen_per_day` that is set to 0 and read by nothing. Whether the owner has filled in the Cloudflare token is
not known from the repository.

**Already planned.** `docs/research/sticker-factory-plan.md` covers themed packs, trend shortlists and a 6 to 12
sticker trend drop, and `docs/research/animated-stickers.md` covers real motion, the WhatsApp animated limits and the
encoder quality ladder. This page does not repeat them. TODO point 9 (better generated stickers) is about captions on
collected pictures. Point 18 only lists the request and says no POC is built until the owner picks from these pages.

## What competitors and research say

### Image services and prices (9 Dec 2026)

No major provider has a free API tier for images. Google, OpenAI, Black Forest Labs (BFL), Ideogram and Recraft all
need a card or prepaid credit. Only Stability's 25 free credits and Hugging Face's $0.10 a month are token amounts
([Stability pricing](https://docs.stability.ai/pricing); [Hugging Face pricing](https://huggingface.co/docs/inference-providers/pricing)).
Midjourney has no official API, and wrappers break its terms ([aifreeapi](https://www.aifreeapi.com/en/posts/midjourney-api-guide.md), third party).

| Service and model | Price per image | Transparent output | Source |
| --- | --- | --- | --- |
| Google Nano Banana 3 (`gemini-nano-banana-3`, 8 Dec 2026) | $0.0336 at 1K, $0.0504 at 2K, $0.113 at 4K | Yes, native RGBA PNG; "available only on" this model | [pricing](https://aistudio.google.com/docs/pricing), [docs](https://aistudio.google.com/docs/image-generation) |
| OpenAI GPT Image 2.6 (Sunburst, Flare; 4 Nov 2026) | Token billing, $30 per million image-output tokens; no per-image table (not verified) | Yes, `background: "transparent"` | [pricing](https://developers.openai.com/api/docs/pricing), [guide](https://developers.openai.com/api/docs/guides/image-generation) |
| Ideogram 4.0 Turbo (8 Dec 2026 page) | $0.03 transparent at 1K or 2K; Default $0.06; Quality $0.10 | Yes | [Ideogram pricing](https://ideogram.ai/api-pricing/) |
| BFL FLUX 3.1 Image Fast | $0.015 at 1K (Quality $0.03, half price until 17 Dec 2026) | None documented; needs cut-out | [BFL pricing](https://bfl.ai/pricing) |
| Recraft V4.1 | $0.035 raster; background removal $0.01 | By a second call | [Recraft pricing](https://www.recraft.ai/docs/api-reference/pricing) |
| Cloudflare Workers AI, FLUX.2 klein 4B | 26.05 neurons per output tile; free up to 10,000 neurons a day | None documented | [Cloudflare pricing](https://developers.cloudflare.com/workers-ai/platform/pricing/) |

Quality differs sharply. On the Artificial Analysis text-to-image arena, GPT Image 2.6 Sunburst scores 1265 and Nano
Banana 3 scores 1215, FLUX 3.1 Fast 1184, Ideogram 4.0 Quality 1023 and Recraft V4.1 Utility 1025, while FLUX.2 klein 4B,
the model the free Cloudflare route uses, sits near the bottom at 837 ([Artificial Analysis](https://artificialanalysis.ai/image/leaderboard/text-to-image)).
So the free route is real but visibly weaker. Before Nano Banana 3, transparency needed a green background and a key-out
step, or a local rembg pass ([philschmid.de](https://www.philschmid.de/generate-stickers)).

Shutdowns matter for any plan that names a model. Imagen 4 shut down on 17 Aug 2026 with Nano Banana 3 as its replacement,
and `gemini-2.5-flash-image` goes on 15 Mar 2027 ([Gemini deprecations](https://aistudio.google.com/docs/deprecations)).
OpenAI retired `gpt-image-1` on 23 Oct 2026, `gpt-image-1-mini` and `gpt-image-1.5` on 1 Dec 2026, DALL-E on 12 May 2026,
and will retire `gpt-image-2` on 10 Feb 2027 ([OpenAI deprecations](https://developers.openai.com/api/docs/deprecations)).
Model names change every few months, so the worker should keep the model id in settings, not in code.

### Hindi and Tamil text

The only Hindi evidence is one agency test of 30 Nov 2026 on four Nano Banana versions. Short three or four line
Hindi layouts were all correct. A six-line layout at 1K made Pro and 2.1 rewrite 3 of 4 lines and turned Devanagari
numerals into Western digits, while the same layout at 2K came out 6 of 6 ([MediaInfoline](https://www.mediainfoline.com/article/diwali-pitch-mock-ups-in-hindi-and-english-we-tested-four-ai-image-models-before-nano-banana-pro-2-arrives)).
It is one test of 18 images and it predates Nano Banana 3. No source tested **Tamil on any model**, and Google, Ideogram
and OpenAI name no supported language list. Nano Banana 3 has no reviews yet.

### What providers allow for people, politics and characters

No provider licenses likeness of public figures. OpenAI bars "use of someone's likeness" without consent and political
campaigning ([OpenAI usage policies](https://openai.com/policies/usage-policies/), effective 20 Nov 2026). Google bars
impersonation meant to deceive and misleading claims about democratic processes, with no satire clause
([Google policy](https://policies.google.com/terms/generative-ai/use-policy)). BFL bars realistic depictions of real
people that are degrading or defamatory and any political campaigning ([BFL policy](https://bfl.ai/legal/usage-policy)).
Ideogram bars uploads of people without consent and political campaigning ([Ideogram policy](https://ideogram.ai/legal/usage-policy)).
Midjourney bars offensive images of public figures and election images ([Midjourney guidelines](https://docs.midjourney.com/docs/community-guidelines)).
xAI's policy page could not be fetched (HTTP 403), so its position is not verified. Copyrighted characters are not
named by any policy, but every provider pushes infringement risk to the user, and Ideogram "expressly disclaims any
liability" for commercial use ([ConductAtlas summary](https://conductatlas.com/platform/ideogram/ideogram-terms-of-service/user-ownership-of-outputs-and-commercial-use-rights/), third party).
Whether the Gemini API refuses public figures is only reported by resellers, not by Google. Meta's own WhatsApp AI
stickers were said to block real people at launch, yet testers made likenesses of famous people through misspellings
([Creative Bloq](https://creativebloq.com/news/facebook-whatsapp-ai-stickers)).

### Who owns the output

Providers do not keep it: OpenAI assigns its rights in output to the user ([OpenAI terms](https://openai.com/policies/terms-of-use/)),
Google says it "won't claim ownership" (an archived 20 Dec 2024 version; the current terms were not re-checked)
([Gemini terms](https://ai.google.dev/gemini-api/terms-archive/terms_12_20_24)), and Ideogram claims none
([Ideogram ToS](https://about.ideogram.ai/tos)). BFL's hosted-API ownership clause was not retrieved. Publishing is
therefore allowed by contract, but copyright in the picture is weak. India's section 2(d)(vi) names "the person who
causes the work to be created" as author of a computer-generated work, and whether prompting counts is unresolved
([Chambers](https://chambers.com/articles/who-owns-what-the-machine-makes-authorship-and-ownership-of-ai-generated-works-under-indian-law)).
The Copyright Office's DABUS order of 31 Aug 2026 refused AI authorship but found the work original
([Conventus Law](https://conventuslaw.com/report/india-can-ai-be-an-author-indian-copyright-office-clarifies-the-position-in-the-dabus-case/)).
In ANI v OpenAI the Delhi High Court's interim order of 24 Jul 2026 refused an injunction over training
([WIPO Lex](https://www.wipo.int/wipolex/en/judgments/details/3893)); that is about training, not output ownership.
DPIIT's Part II on AI outputs had not appeared by 9 Dec 2026. The US requires human authorship
([US Copyright Office](https://copyright.gov/newsnet/2025/1060.html)) and the EU has no specific rule but expects human
creativity ([EPRS briefing](https://www.europarl.europa.eu/thinktank/en/document/EPRS_BRI(2025)782585)). The practical
point: others may copy a published AI sticker, so the defensible assets are the curation, captions and brand.

### Labelling duties

India's IT (Intermediary Guidelines) Amendment Rules 2026, G.S.R. 120(E), dated 10 Feb 2026, are **in force since
20 Feb 2026**. They cover "synthetically generated information", meaning content made or altered so that it appears
real. Intermediaries offering generation tools must "prominently label" it, embed permanent metadata with a unique
identifier where technically feasible, and must not let anyone remove the label. Takedown clocks fall to 3 hours for
orders, and 2 hours for nudity, impersonation and morphed content ([MediaNama](https://www.medianama.com/2026/02/223-meity-amendments-it-rules-synthetic-media-deepfakes/);
[Khaitan note, 16 Feb 2026](https://khaitanco.com/sites/default/files/2026-02/ERGO%20-%20IT%20Rules%20Amendment%20-%2016%20February%202026.pdf)).
A draft of 21 Apr 2026 would require the label to stay visible for the whole duration of a video; whether it was
notified is not known ([Deccan Herald](https://www.deccanherald.com/india/meity-proposes-continuous-label-visibility-on-full-duration-of-ai-generated-content-3975764)).
The gazette text itself was not found, so wording comes from law-firm and press summaries.
EU AI Act Article 50 has applied since 2 Aug 2026, with machine-readable marking, and systems already on the market
have until 2 Dec 2026 ([Goodwin](https://www.goodwinlaw.com/en/insights/publications/2026/08/alerts-technology-dpc-eu-ai-act-transparency-obligations-now-in-force)).
From 2 Dec 2026 Meta makes unlabelled realistic AI images on Instagram and Facebook ineligible for recommendation
([TechCrunch](https://techcrunch.com/2026/12/02/instagram-cracks-down-on-undisclosed-realistic-ai-generated-content/)).
Google puts SynthID in all its image output, and OpenAI adds C2PA credentials plus SynthID; converting a file can lose
the credentials ([OpenAI provenance help](https://help.openai.com/en/articles/8912793)). Nothing was found on how
WhatsApp treats AI-made third-party stickers.

### Animated stickers

The Sora API closed on 24 Sep 2026 with no replacement, and Google's Veo 3.1 previews shut on 22 Oct 2026 in favour of
`gemini-omni-1.2-flash`, about $0.07 a second at 720p ([OpenAI deprecations](https://developers.openai.com/api/docs/deprecations);
[Gemini pricing](https://aistudio.google.com/docs/pricing)). The cheapest clips are Kling 2.5 Turbo and 2.6 at $0.042 a
second at 720p without audio, Runway Gen-4 Turbo at $0.05 and BFL FLUX 3 Video Draft at $0.06
([Kling](https://kling.ai/document-api/pricing/base/video.md); [Runway](https://docs.dev.runwayml.com/guides/pricing/);
[BFL](https://bfl.ai/pricing)). **No commercial API returns alpha video.** The open Wan-Alpha model makes RGBA video,
has an image-to-video version with checkpoints dated 19 Oct 2026, and is hosted on fal and Replicate, but the notes did
not fetch its price ([Wan-Alpha-I2V](https://huggingface.co/htdong/Wan-Alpha-I2V)). WhatsApp animated stickers must
be 512x512 WebP, at most 500 KB and 10 seconds ([WhatsApp README](https://github.com/WhatsApp/stickers/blob/main/Android/README.md)).

### Trend sources readable free

| Source | Verified 9 Dec 2026 | Free-use position |
| --- | --- | --- |
| Google Trends India RSS | 10 items with title, approximate traffic, date, picture and 2 to 3 news items ([feed](https://trends.google.com/trending/rss?geo=IN)) | No published terms (not researched) |
| Wikimedia top articles, hi.wikipedia | Top 1,000 a day; 7 Dec 2026 led with a 2026 Ramayana film page at 3,410 views ([endpoint](https://wikimedia.org/api/rest_v1/metrics/pageviews/top/hi.wikipedia/all-access/2026/12/07)) | No key; CC BY-SA 4.0; descriptive User-Agent asked |
| Google News RSS, Hindi and Tamil | 26 and 24 items ([Hindi feed](https://news.google.com/rss?hl=hi&gl=IN&ceid=IN:hi)) | No terms page researched |
| YouTube `mostPopular`, region IN | 1 unit of a 10,000-unit daily quota ([quota page](https://developers.google.com/youtube/v3/determine_quota_cost)) | Needs a Google API key; chart narrowing reported, not checked |
| Google Trends API | Invite-only alpha ([Google](https://developers.google.com/search/apis/trends)) | Not available |
| pytrends | Broken (404 and 429) ([dev.to](https://dev.to/esteban_ortega/pytrends-is-dead-heres-how-to-get-google-trends-data-in-2026-1a18), third party) | Do not use |
| X trends | $0.010 per request ([X pricing](https://docs.x.com/x-api/getting-started/pricing.md)) | Paid |
| Reddit Data API | Free only for non-commercial use ([techloy](https://www.techloy.com/reddit-api-pricing-in-2026-complete-guide-for-developers-and-businesses/), third party) | Not usable commercially |
| NewsAPI, GNews free tiers | 100 requests a day | Non-commercial ([parallel.ai](https://parallel.ai/articles/best-free-news-api), third party) |
| TMDB | Film data | Commercial use needs an agreement ([TMDB terms](https://themoviedb.org/api-terms-of-use)) |
| CricAPI free | 100 hits a day, a few minutes behind ([pricing](https://cricketdata.org/pricing/)) | Terms not stated |

### What other products do

Meta's AI stickers in WhatsApp work from a user's prompt, and ChatGPT added free prompt-to-pack stickers (up to nine
per pack, 18 styles) on 25 Aug 2026 ([BusinessToday](https://www.businesstoday.in/technology/artificial-intelligence/story/chatgpt-rolls-out-ai-generated-stickers-for-whatsapp-instagram-apple-messages-551159-2026-08-25)).
The notes found no product that makes stickers from trends automatically, and found nothing on Sticker.ly AI features.

## Gaps

The facts that decide the design are missing in these places. Tamil text rendering has no evidence for any model. Hindi
evidence is one agency test that predates Nano Banana 3. No source gives a per-image price for GPT Image 2.6, xAI's
price is third-party only, and Wan-Alpha's hosted price was not fetched. No transparent-output option is documented for
Cloudflare, BFL or Recraft raster. Whether Cloudflare returns PNG or JPEG is not stated, and CPU speed of klein 4B is
unknown. Real refusal behaviour for public-figure prompts was not tested on any API. The notes found nothing on
WhatsApp's own policy toward AI-made stickers or on Sticker.ly AI features. Whether the April 2026 label draft was
notified is unconfirmed, and the gazette text of G.S.R. 120(E) was not read. Google's terms for consuming the Trends RSS
in a product and the Google News RSS terms were not researched. In the repository, nobody has checked whether Discover
shows the `ai_generated` flag, whether the WebP encoder keeps any metadata, or whether the Cloudflare token is filled in.
The worker also never calls Cloudflare, so image generation code does not exist yet.

## Resolution path (easiest first)

**Rule for every step.** Real politicians, actors and cricketers are never drawn. A trend that names a person becomes a
topic sticker: the event, the film title as text, a famous dialogue as a short caption, a mood, a generic archetype
(a batsman, a "neta", a festival mascot) or an original character. This follows from every provider's policy and from
the project's hard rule on real people; the existing protected-people and politics checks stay in front of generation
and run again on the finished sticker. Nothing from the POC goes into the 18+ lane, and nothing shows a child. Each
AI-made sticker gets a visible label and stored metadata (step 1, item 7).

### 1. Free POC on the keys the worker already has
1. **Wider trend input.** Add two feeds beside Google Trends India: Wikimedia top articles for hi, ta and en
   Wikipedia (gives film, cricketer and election entities by name) and Google News RSS in Hindi and Tamil (gives
   headline text). The `trends.py` feed table already takes a parser per source, so each is one small parser. Keep
   titles and links only, as today, and credit Wikimedia as CC BY-SA asks.
2. **Ideas.** Groq's text model, already in the worker, turns each active trend into three to five sticker briefs: a
   situation, a feeling, a short Hinglish or Hindi caption and a person-free art prompt. It also classes the topic
   (politics, movies, cricket, festival, other) and rejects any brief that names a real person's likeness. The existing
   tragedy list, protected-people check and `policy.py` screens run on the trend and again on the brief.
3. **Art.** Cloudflare's free FLUX.2 klein 4B draws the picture from the person-free prompt, with **no text in the
   image**. A 1024x1024 image is about 104 neurons (4 output tiles at 26.05), so the 10,000-neuron free day covers
   **about 90 images a day** with no card (arithmetic from the Cloudflare page; the notes give the same figure). Beyond
   it the price is $0.011 per 1,000 neurons, about $0.001 an image.
4. **Cut-out.** The model has no documented transparency, so the prompt asks for a plain flat background and the
   worker's existing rembg cut-out removes it. The sticker is then built as today: 512x512 WebP with the white outline
   WhatsApp recommends.
5. **Caption.** The worker's own renderer draws the caption in Noto Sans Devanagari. This sidesteps the Hindi
   legibility risk completely, since the AI never draws letters. Tamil needs a Tamil font added to the worker (none
   is bundled; its licence has to be checked).
6. **Gates.** The existing quality gate scores the result and the content gate screens it. A Groq vision check reads the
   finished image and rejects anything showing a recognisable real person, text that is not the caption, or a child.
7. **Label and record.** Set `ai_generated` to true, store the model name, the trend id, the brief and a unique
   identifier per sticker in an additive migration, and show "AI-generated" on the sticker in Discover and in pack
   metadata. Do not remove or hide the label anywhere. Re-encoding to WebP drops file metadata (OpenAI warns that
   conversion loses credentials), so the database record and the visible label are the provenance. Keep the 3-hour
   takedown path working for these stickers.
8. **Volume and rollout.** Wire the existing `image_gen_per_day` budget (today 0) to the free allowance, set it near
   90 images, and plan for about 30 accepted stickers a day, because the gate's rejection rate for this model is
   unknown. Publish a trend drop of 6 to 12 stickers (the size in the sticker-factory plan) under a fixed theme.

Cost of step 1: **$0 cash a day**, plus Groq calls already inside `text_per_day` (400) and `vision_per_day` (60). The
vision budget of 60 is the tightest limit, since each check spends one call per image. Worker compute is not priced
here. A real build is a few days of engineering, which the notes do not estimate.

### 2. Paid step up: Nano Banana 3 or Ideogram (owner question)
Nano Banana 3 returns a true RGBA PNG, so rembg is not needed, and it is the model with the only Hindi evidence. It
needs one Google AI Studio billing key and a card. Ideogram 4.0 Turbo transparent is the alternative and costs about
the same, but has no Hindi evidence. The rupee column assumes ₹90 per dollar.

| Option (100 stickers a day) | Per day | Per 30 days | Notes |
| --- | --- | --- | --- |
| Nano Banana 3, 1K | $3.36, about ₹302 | $100.80, about ₹9,072 | Native alpha; Hindi 1K risk seen on older versions |
| Nano Banana 3, 2K | $5.04, about ₹454 | $151.20, about ₹13,608 | The only size where the Hindi test passed 6 of 6 |
| Ideogram 4.0 Turbo transparent | $3.00, about ₹270 | $90.00, about ₹8,100 | $10 minimum top-up; no free trial |
| FLUX 3.1 Image Fast plus rembg | $1.50, about ₹135 | $45.00, about ₹4,050 | No alpha, cut-out stays |
| Cloudflare klein 4B | $0 up to about 90 | $0 | Free route from step 1 |

The notes give a 30-day POC at 50 stickers a day as about $50 on Nano Banana 3 at 1K. Even here the worker should draw
art without text and render Hindi itself; AI-drawn text is worth testing only for short English or Hindi words in the art.
A cheap order is to run both routes on the same 20 briefs and compare. This is the owner's call, because it is the first
paid service. Keep the cap in settings, so a bug cannot spend more than the day's budget.

### 3. Animated trend stickers, later
No commercial API outputs alpha video, so the route is clip, frames, per-frame matting (rembg, already a worker
dependency), 512 px, then animated WebP stepped down in fps and quality until it is 500 KB or less, as the animated
stickers page describes. A 4-second clip costs about $0.17 on Kling 2.5 Turbo, $0.20 on Runway Gen-4 Turbo, $0.24 on
FLUX 3 Video Draft and $0.28 on Omni Flash at 720p (arithmetic from the per-second prices above). **100 clips cost about
$17 to $28 (₹1,530 to ₹2,520)**. Wan-Alpha gives true alpha from a still but its price is unknown. The April 2026
draft rule on continuous labels, if notified, would apply to animated stickers first. The same person-free rule holds,
and a clip with no frame check can drift into a real face, so check several frames.

### 4. What to measure, and for how long
Run the free POC for **14 days**, long enough to see two news cycles and a weekend. Measure four things. The first is
gate acceptance: the share of generated stickers that pass the quality and content gates (set a bar before the run, for
example half). The second is Hindi legibility: for every Hindi caption, a human reads the finished sticker, and the
POC repeats this with Tamil only after a Tamil font exists. The third is time per sticker from trend to published file,
against the 48-hour trend window. The fourth is cost: cash per accepted sticker, and for the paid trial the cost per 100.
Add two counts that guard the hard rules: how many briefs the policy rejected for naming a person, and how many finished
stickers a human found showing a recognisable real person (the target is zero). Then run the Nano Banana 3 trial for
7 days on the same briefs and compare acceptance and cost, once the owner approves it.

## Open questions for the owner

1. May the worker call Cloudflare's free FLUX.2 klein allowance for the POC, and is the Cloudflare token already filled
   in `.env`? The old `.env.example` names FLUX.1 schnell, and the notes price only klein 4B and 9B.
2. Do you approve a Google AI Studio billing key (card needed) to test Nano Banana 3? The test costs about $3.36 a day
   (about ₹302) for 100 stickers at 1K, or about $50 for 30 days at 50 a day. Is ₹90 per dollar a fair rate for your card?
3. Do you accept that politics and movie stickers are about the event, dialogue and mood, with generic or original
   characters, and never a likeness of a politician, actor or cricketer? Every provider forbids likenesses.
4. Is the 18+ lane out of scope for AI-made art in the POC? The hard rules still apply: never sexual, never a real person,
   never a child.
5. Is a visible "AI-generated" label on every generated sticker in Discover and in pack metadata acceptable, even where a
   flat cartoon may not meet the Rules' "appears real" test? Does StickerDock count as an intermediary that offers a
   generation tool? That is a legal question the notes cannot settle, so ask a lawyer before launch.
6. Is a 14-day run at about 30 accepted stickers a day the right size, and should animated stickers and Tamil (which
   needs a font and has no model evidence) wait until the results of steps 1 and 2 are in?
7. Who owns what we publish? Providers assign or disclaim output rights, but copyright in a purely prompted sticker is
   weak in the US and EU and unresolved in India. Are you content that the value lies in curation and brand, and
   should WhatsApp's own position on AI-made stickers (no source covers it) be checked before Discover promotes them?
