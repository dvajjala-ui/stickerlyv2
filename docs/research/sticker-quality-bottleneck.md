# Sticker quality: why most stickers feel like generic memes (9 Dec 2026)

**State, 25 Dec 2026:** the check (A) is on, stock photos are out (E) and the admin has a grading page (F); the
cut-out (B) and the restyle (D, on Cloudflare's free model) are built and off; the judge (C) is built and has never
run.

**Owner, 9 Dec:** "they are not basically stickers, they are memes, like a funny image on top of text. Some memes
look great as stickers but the rest feel generic ... out of 20 only 4-5 are good ... if quality is not up to the
mark we are basically some random app ... do research, maybe think of Sticker.ly's content ... if you want I can
buy a real quality API key for Gemini, Claude, OpenAI or some other AI tool."

## What was live on 9 Dec (read-only queries, 19:40 IST)

150 published stickers. A contact sheet of the 48 newest was graded by eye (kept outside the repo: the pictures are
other people's work).

| Measure | Count | What it means |
| --- | --- | --- |
| Used exactly as found (`direct`) | 107 of 150 | A rectangle of someone's meme with rounded corners, not a sticker |
| Our caption on the picture (`caption`) | 43 | Impact-style bars over a photo: a meme format |
| Cut-out (subject without background) | **0** | The one format that looks like a sticker never ran |
| Moving | **0** | (TODO 7) |
| The AI itself said `skip` | 55 | Published because of the 9 Dec "use everything as found" decision |
| AI sticker score 3 or 4 of 10 | 36 | Weak by the model's own reading |
| 5 or more words already on the picture | 38 | Unreadable at chat size (WhatsApp shows a sticker at about 120 to 160 px) |
| From Openverse or Wikimedia | 47 | Mostly stock photos: an office meeting, gloves on a shelf, a street |
| From Imgflip | 43 | Blank templates, so always captioned meme format |

Of the 48 graded by eye, about **6 work as stickers**: single funny faces or characters (the pilot hamster, Mike
Wazowski's face, two or three reaction faces). That matches the owner's "4 or 5 in 20". The rest fall into:
- **Multi-panel memes, charts, tweet screenshots** (6 of 48): a strip of 3 to 4 panels or a "types of headaches"
  chart. Good memes, but at 140 px nobody can read them.
- **Captioned stock or template photos** (about 14): the "office meeting" photo with "Meeting ka agenda" bars. The
  line is fine; the picture has no face or feeling of its own.
- **Photos as found with nothing to say** (about 15): a man in a field, a woman in front of trees, a gloves display.
- **Two rule slips:** "Je suis Charlie" (a tragedy, CONTENT_POLICY rule 6) and two edited photos of the Prime
  Minister (politics is on "publish" today, so allowed, but they read as attacks, not reactions).

## Root cause on 9 Dec: the factory made memes, not stickers

Captions got a lot of work (TODO 9: forms, two-part jokes, ranking, crutch words). The bottleneck is not the line,
it is the **format and the source**:
1. **No sticker shape.** A sticker is one subject cut out of its background, with a white die-cut outline, one
   feeling, and 0 to 4 big words. Sticker.ly's editor does exactly this by default: an automatic AI cut in under a
   second, an automatic white outline (stickerly-live-tour.md). Our worker made 0 cut-outs: the cut-out ran only
   when the AI picked `cutout` (2 of 150 asks), and rembg was not installed on the runner before 9 Dec.
2. **Everything was published.** The 9 Dec decision to use every picture as found put memes, charts and stock
   photos in Discover. Nothing asked "is this a sticker?", only "does it break a rule?" and "is it a meme?".
3. **Sources without faces.** Openverse and Wikimedia stock photos and Imgflip blank templates are a third of the
   catalogue and almost never make a good sticker. Pinterest reaction faces make nearly all the good ones.
4. **No check of the finished sticker.** The quality gate scored the source and the caption, never the rendered
   sticker at the size people see it, against examples of what good looks like.

## What Sticker.ly's good content has in common
- One face or character, cut out, white outline, transparent background.
- An exaggerated expression: the peak of the reaction, not the scene around it.
- At most a few words, big, in a sticker font, inside the outline, not in bars above or below.
- Readable at 160 px: one key detail large (WhatsApp sticker specs: 512 × 512, transparent, 16 px margin,
  100 KB for stills).
- Packs are one character or one face doing 10 to 30 reactions, so a pack reads as a set.

## Plan (cheapest first)

| Step | What | Cost | State |
| --- | --- | --- | --- |
| A | **"Is it a sticker?" check** after analyze: panels, words, charts, screenshots, multi-panel strips, stock scenes. Those are kept, not published. | Free (Groq, same call) | On (`sticker_fit`) |
| B | **Cut-out by default** for any single face or character: subject cut out with rembg, white outline, short line in a sticker font inside the outline instead of Impact bars. | Free (rembg is on the runner since 9 Dec) | Off (`recipes.cutout_default`) until the owner has approved samples |
| C | **Final judge on the finished sticker** at 160 px, with 20 good and 20 bad examples graded by the owner: "would a 20-year-old in India send this in a chat?" Below the bar it is kept. | About $0.002 to $0.01 a sticker | Waits for `JUDGE_API_KEY` and the grades |
| D | **Restyle with an image model:** turn a good reaction face into a clean sticker (sharper outline, exaggerated expression, flat background), or draw an original character pack. | About $0.03 to $0.07 an image; a few a day are free on Cloudflare | Off (`art.restyle`). Never real private people or children; persona orders (protected_people) apply |
| E | **Better sources:** Pinterest topics for "reaction face", "meme face png", "funny face sticker", "sticker png" (often already cut out). Openverse and Wikimedia stock scenes stop feeding Discover. | Free | Done (`harvest.stock` off) |
| F | **Measure:** the owner grades 20 stickers a day in the admin (good / not a sticker). Target: from about 1 in 4 good to 3 in 5. | Free | The Grade page waits for the owner, 5 minutes a day |

A and B alone remove most of the "random meme" feel at no cost. C and D are where a paid key helps.

## Which paid key (prices from secondary sources, check the official pages before buying)

| Key | What it adds | Price seen (9 Dec 2026) |
| --- | --- | --- |
| **Google Gemini (recommended first)** | One key does both: a strong vision judge (Flash models) and image generation and editing ("Nano Banana 2", `gemini-3.1-flash-image`). Batch calls at half price. | Nano Banana 2 about $0.045 (512 px) to $0.067 (1K) an image; Lite about $0.034; Pro about $0.13 ([developersdigest](https://www.developersdigest.tech/models/image-generation/google-gemini-api), [aifreeapi](https://www.aifreeapi.com/en/posts/gemini-image-generation-api-pricing)) |
| OpenAI | `gpt-image-2` draws with a **transparent background** natively (preview), useful for stickers; strong vision too. | Token priced; about $0.006 (low) / $0.053 (medium) / $0.21 (high) per 1024 px image ([picassoia](https://blog.picassoia.com/gpt-image-2-api-pricing-cost-per-image-parameters-and-transparent-pngs), [costgoat](https://costgoat.com/pricing/openai-images)) |
| Anthropic Claude | A strong judge and Hinglish joke writer; **no image generation**, so it helps C and captions, not D. | Check the official pricing page |

**Budget sketch with Gemini:** judging 100 finished stickers a day (C) plus restyling 30 (D) is roughly $1.5 to $3 a
day, about $45 to $90 a month. Set a hard monthly cap in the Google console (for example $20 to start) and keep the
worker's own limits (`quality_gate.judge_per_run`, `art.per_day`) as the second brake.

## Owner questions
1. Buy a Gemini key with a monthly cap? It goes into GitHub's repository secrets only, never into Git.
2. Grade 20 good and 20 bad stickers once (in the admin) so the judge learns your taste?

## 10 Dec: what was built, and what the numbers said
- **The free check alone is not enough.** On the 177 stickers live on 10 Dec it would have kept back 70 (62 the AI
  said to skip, 5 with too many words, 3 stock photos scored 7), 41 of the 47 stock photos among them. On the newest
  48 it keeps back 19 and lets 29 through, and about 8 of those 29 are still not stickers: two-panel memes with
  small words, tall videos with black bars, a tiny picture under a big caption. The vision model scores them 8 or 9
  because it looks at the picture large.
- **No pixel measure works as a chat-size check.** On those 48, the share of edge detail that survives shrinking to
  140 px was 0.05 to 0.11 for the good stickers and 0.06 to 0.13 for the unreadable ones. So the chat-size check is
  a model that looks at the small picture: the sticker judge.
- **Built:** the check (`pipeline/stickerfit.py`), the judge for any OpenAI-compatible model
  (`ai/sticker_judge.py`), no stock stills in harvest, seven reaction-face topics in HandNavigate. The judge has not
  run against a real model: it needs a key. Cheaper models: [cheap-vision-models.md](cheap-vision-models.md).
- **Still the biggest step left:** the cut-out with a white outline (B), which waits for its switch. Without it a
  sticker is a picture in a rounded box with a caption above or below, and a tall picture ends up small next to its
  caption.

## Sources
- [Gemini API image pricing (developersdigest)](https://www.developersdigest.tech/models/image-generation/google-gemini-api)
- [Gemini image cost calculator (aifreeapi)](https://www.aifreeapi.com/en/posts/gemini-image-generation-api-pricing)
- [GPT Image 2 pricing and transparent PNGs (picassoia)](https://blog.picassoia.com/gpt-image-2-api-pricing-cost-per-image-parameters-and-transparent-pngs)
- [OpenAI image pricing calculator (costgoat)](https://costgoat.com/pricing/openai-images)
- [OpenAI transparent backgrounds for gpt-image-2 (mlq.ai)](https://mlq.ai/news/openai-previews-native-transparent-backgrounds-for-gpt-image-2-api/)
- [Die-cut sticker design tips (MOO)](https://support.moo.com/hc/en-us/articles/41351924461716-Design-Tips-For-Die-Cut-Stickers)
- [Adobe: sticker ideas](https://www.adobe.com/uk/products/firefly/discover/sticker-ideas.html)
- Our own: `stickerly-live-tour.md` (Sticker.ly's automatic cut and white outline), TODO 9 (caption work so far).
