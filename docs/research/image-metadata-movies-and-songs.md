# Name the film, never pack the face

**Status (9 Dec 2026):** asked by the owner on 9 Dec 2026 as TODO point 18(c) ("update the metadata to give more info
about an image than current, like movie name or song name" and "make movie-based sticker packs"). It extends the 3 Dec
2026 metadata requirements (`docs/REQUIREMENTS_2026-12-03_content-metadata.md`). Nothing is built. The finding: the
worker can carry film, character, dialogue and song fields at little new cost, because its vision model already sees
every picture and Qwen-class models name public figures; no source gives an accuracy number for Indian cinema, so an
owner-labelled test set comes before any pack is built from these fields. The cheapest paid call that names a public
figure is **Gemini 2.5 Flash-Lite at about $0.0001 per sticker-sized image**; Claude refuses to name people by
documented policy and OpenAI models refuse in practice.
Tesseract, the runner's OCR today, reads **2% of words** end to end on Indian scene text; Google Cloud Vision OCR reads
41% and is free for 1,000 images a month. Songs can be fingerprinted from clips only (AudD, 300 free calls, then $5 a
month), never from stills. The law sets the pack rule: Delhi High Court orders for Anil Kapoor (2023), Jackie Shroff
(2024) and Karan Johar (2025, with GIPHY and Tenor as defendants) protect an actor's face, voice and catchphrases
against commercial GIFs and memes, so packs group by film, dialogue, emotion or era and the actor is credit metadata
only. Wikidata and MusicBrainz are the only licence-clean metadata sources; TMDB and IMDb data cannot feed an app with
revenue without a written agreement.

## Problem

The owner wants each collected picture to say which film, scene, character, dialogue or song it comes from, and packs
built from that: "Hera Pheri dialogues", "old Bollywood", "Telugu mass scenes". Today the analysis names a meme template
and a famous person but has no field for a film, year, character, dialogue line or song, so compose cannot group by any
of them. Three things make this harder than adding fields: the worker runs on a GitHub Actions CPU runner with a free
Groq tier and a seeded vision budget of 60 pictures a day, so every extra call has to be free or near free; naming a
person is the one thing some vision providers will not do, and no pack is ever built around a real person's face; and
Indian law draws a line between "a sticker from a film" and "a sticker of an actor" that the design has to keep.

## How it works today

**The analysis.** Stage 2 (`backend/worker/stickerworker/pipeline/analyze.py`) sends up to three pictures per vision
call, highest prescreen score first, and a clip as a numbered six-frame filmstrip in one call. The system prompt
(`ANALYZE_SYSTEM` in `ai/prompts.py`) asks for one JSON object per picture: `kind` (meme, reaction, scene, cartoon,
text_post, animal, baby, couple, other); `has_text` and `text` (words on the picture, watermarks and @handles left out);
`language` (en, hi, hinglish, other, none); `category` from the enabled list; `mood`; `topic` (a situation such as
"monday office", never a bare feeling); `template` (the meme template's common name, added 9 Dec 2026); 5 to 15 search
`tags`; up to three `emojis`; a `description` that must "never guess who an ordinary person is"; `reply_context`; the
safety fields `nsfw`, `minors_likely`, `real_person`, `violence_or_gore`, `hate_or_slur`, `politics`; `public_figure`
("full name of a famous person you clearly recognise, else empty", protected-people spelling enforced);
`sticker_score`; `best_recipe`; `crop`; `caption_ideas`. `analysis.py` normalises it all into the source's `analysis`
JSONB with the model name. There is no field for a film, character, dialogue line, year, era or song. The general/adult
rating is not a vision output; `policy.py` sets it from the analysis and the caption.

**Captions and packs.** `pipeline/captions.py` asks the text model for two-to-six-word Hinglish replies in three forms,
ranks them, and since 9 Dec 2026 hands the writer three to five of our own published lines on the same meme template.
`pipeline/packs.py` gives every published sticker one theme: its situation (eleven fixed buckets such as office, chai,
cricket), else one of ten fixed feelings (Shock Laga, Savage Replies, Purani Yaadein and so on), else its category. A
pack goes public at 12 stickers and closes at 15. The module docstring states the rule: packs never group by a real
person's face. The enabled categories already include `movies`, `old_movies` and `songs` (migration
`20261105000001_core.sql`, line 45), so a category pack of film stills can exist today, but it is a grab-bag with no
film in the metadata. One more constraint sits in the pack namer prompt (`PACK_SYSTEM`): a title may carry "no real
people's names, film or show titles, or brands". A film-named pack needs that rule relaxed for the film series only.

**Fingerprints and OCR.** `pipeline/fingerprints.py` keeps sha256, source URL and a 64-bit pHash per picture; a takedown
blocks anything within Hamming distance 8, and finished stickers are compared at 6. That is the "template fingerprint"
TODO point 1 refers to; the model's `template` string is a separate, free-text key. OCR (`imaging/ocr.py`) is optional
Tesseract, and the worker job installs only the English and Hindi packs (`.github/workflows/worker.yml`, line 143). Its
text reaches the vision prompt as a 200-character hint. `docs/research/watermark-handling.md` records that watermark
lines are filtered out of names but never located or removed.

**Policy.** `policy.py` holds the court-order aliases ("jhakaas" and "jhakas" to Anil Kapoor, "bhidu" and "jaggu dada"
to Jackie Shroff, "big b" to Amitabh Bachchan) and `find_protected` checks `public_figure`, `text`, `description`,
`tags` and `template` against the `protected_people` table. A real person with any sexual signal is rejected
(`real_person_sexualised`); the `celebrities` setting defaults to `publish` and can only block. `docs/CONTENT_POLICY.md`
allows famous film dialogue "as short quotes" and bars verbatim song lyrics beyond a short phrase; every published
sticker carries credit and the takedown flow blocks re-ingestion. The 3 Dec 2026 requirements kept relationship,
reaction intent and occasion as fields to add (none has shipped), kept `real_person` and `public_figure` as safety
signals rather than a tagging feature, and constrained "stickers built around real actors" to generic, non-sexual
reactions that clear policy.

**The models.** The worker calls four Groq models: vision `qwen/qwen3.8-27b`, text `openai/gpt-oss-120b`, small text
`openai/gpt-oss-20b` and safety `openai/gpt-oss-safeguard-20b`, set as defaults in `config.py`, in the repo-root
`.env.example` (there is no `backend/worker/.env.example`) and in `.github/workflows/worker.yml`, where a repository
variable `GROQ_VISION_MODEL` can override the default. No `.py` file under `stickerworker` mentions "llama", "scout" or
"maverick". Against the notes read on 9 Dec 2026, the configured vision model is the one Groq lists today and
`gpt-oss-120b` is the replacement Groq itself named for Llama 4 Scout; the two 20b models are not covered by the notes
(not verified), though `docs/STATUS.md` records live calls to both on 9 Dec 2026. The client's `IMAGE_TOKENS = 2048`
matches Groq's rule for this model. Groq marks it a preview id that can rotate, so the first thing to verify against a
live run is the `model` string stored in the newest `analysis` rows and the value of the Actions variable.

## What competitors and research say

### Only Gemini and open Qwen or Llama models will name an actor

No provider's written policy forbids naming an actor who appears as a public figure in a film still, but behaviour
splits. Anthropic's vision documentation says plainly that **Claude "cannot be used to name people in images and
refuses to do so"** ([Anthropic vision docs](https://platform.claude.com/docs/en/build-with-claude/vision)), and its
usage policy effective 8 Dec 2026 lists facial recognition among prohibited surveillance uses while carving out
"clearly disclosed parody, satire, or fiction" ([Anthropic AUP](https://www.anthropic.com/legal/aup)). OpenAI's policy
of 20 Nov 2026 bars facial-recognition databases and real-time biometric identification but has no clause on naming a
person in a picture ([OpenAI usage policies](https://openai.com/policies/usage-policies/)); in practice GPT-4.1 refused
to name Barack Obama in a 2008 photo until a system prompt asserted permission, Claude Sonnet 4 described the scene
without a name, and **Gemini 2.5 Flash, Llama 4 Scout, Mistral Small 3.2 and Qwen 2.5-VL named him**; on a film poster
Gemini alone got the full cast right and Qwen listed character names instead of actors
([minimaxir.com, 28 July 2025](https://minimaxir.com/2025/07/llms-identify-people/)). Google's prohibited-use policy
(last modified 17 Dec 2024) bans biometrics without consent but has no people-identification clause
([Google GenAI policy](https://policies.google.com/terms/generative-ai/use-policy)), while its classic Cloud Vision API
"doesn't support facial recognition or individual identification" ([Cloud Vision faces](https://docs.cloud.google.com/vision/docs/detecting-faces)).
Meta's Llama 4 policy has no face clause but withholds multimodal rights from EU-based companies ([Llama 4 AUP](https://dev.meta.ai/llama/llama4/use-policy/)).
Amazon Rekognition sells RecognizeCelebrities at **$0.001 per image** for the first million a month, with nothing said
about Indian coverage ([AWS pricing, Nov 2021](https://aws.amazon.com/about-aws/whats-new/2021/11/amazon-rekognition-pricing-apis)).

The one measured benchmark is multiple choice, not free-form. On FaceXBench's celebrity-identification task **GPT-4o
scored 28.00%, below the 29.00% random baseline, GeminiPro 1.5 63.00%, Qwen2-VL-72B and InternVL2-76B 68.67%, and
Qwen2-VL-7B 56.33%**; Claude was not evaluated ([FaceXBench](https://arxiv.org/html/2501.10360v3)).
A search on 9 Dec 2026 for Bollywood screenshot-to-title recognition found no benchmark, only the MovieTour location
dataset with one Hindi scene ([MovieTour](https://arxiv.org/html/2312.00098v1)) and hobby tools such as WhatTheFilm
([Devpost](https://devpost.com/software/whatthefilm-0lzv1r)). Naming a film, scene or fictional character from set,
costume, caption or channel watermark is a different act from naming a person, and no policy text found forbids it.

### A sticker-sized image costs between $0.00003 and $0.0016 to look at

Gemini charges **258 tokens for an image at or under 384 px** and tiles larger ones at 258 tokens per 768 px tile
([Gemini image understanding](https://aistudio.google.com/docs/image-understanding)). At Gemini 2.5 Flash-Lite's $0.10
per million input tokens a 512 px sticker costs about **$0.0001**, or **$0.000026** if shrunk to 384 px first; Gemini
3.8 Flash is $0.75 per million through 31 Dec 2026 and $1.50 from 1 Jan 2027, so about $0.0008 per image
([Gemini pricing](https://aistudio.google.com/docs/pricing)). A free tier exists for the Flash and Flash-Lite models, but
the pages read give no daily request limits (not verified; [Gemini rate limits](https://aistudio.google.com/docs/rate-limits)). Anthropic counts one token per 28 px patch, so
512 px is 361 tokens, about **$0.00036 on Claude Haiku 4.5** ([Anthropic vision docs](https://platform.claude.com/docs/en/build-with-claude/vision)).
OpenAI's gpt-5.4-nano at $0.20 per million works out near **$0.00006** per image, and the Batch API halves it
([OpenAI pricing](https://developers.openai.com/api/docs/pricing)). Groq counts **2,048 tokens per image** on
qwen/qwen3.8-27b at $0.80 per million, about **$0.0016** on the paid tier ([Groq vision docs](https://console.groq.com/docs/vision);
[Groq models](https://console.groq.com/docs/models)). Groq shut down llama-4-scout on 17 July 2026, llama-4-maverick
on 9 March 2026 and qwen3.6-27b on 14 Sept 2026 in favour of qwen3.8-27b
([Groq deprecations](https://console.groq.com/docs/deprecations)). OpenRouter hosts Qwen3-VL models from about $0.10
to $0.25 per million input tokens (approximate, from snippets; [OpenRouter](https://openrouter.ai/qwen/qwen3-vl-32b-instruct/pricing)).
Output tokens add a comparable amount to every figure above.

### Classical OCR fails on Indian scene text; Cloud Vision and Gemini do not

Burned-in meme captions behave like scene text, and the Bharat Scene Text benchmark (100,000 words, 11 Indian languages,
v2 of 9 Apr 2026) is unkind to CPU engines: cropped-word recognition for **Tesseract is 0.20 Hindi, 0.13 Tamil, 0.09
Telugu, 0.18 Bengali, 0.12 Kannada and 0.03 Malayalam**; PaddleOCR reaches 0.31 Hindi and 0.28 Tamil but does not
support Bengali or Malayalam; EasyOCR does not support Tamil or Malayalam. End to end, **Google Cloud Vision OCR averages
0.41 word and 0.55 character recall (Hindi 0.55/0.66, Tamil 0.52/0.69, Telugu 0.42/0.60), GPT-4o 0.13/0.21 and
Tesseract 0.02/0.08** ([Bharat Scene Text](https://arxiv.org/html/2511.23071v2)). On clean printed documents Tesseract
does far better (93% Hindi, 78% Tamil, 93% Malayalam), which is why synthetic tests mislead
([ICON 2024](https://aclanthology.org/2024.icon-1.48/)). For real Devanagari scans the June 2026 study puts **Gemini 2.5
Flash at chrF++ 86.3, Claude Opus 4.7 at 82.2, Qwen3-VL-8B at 75.2 and GPT-5.5 at 58.5**, level with EasyOCR; all ten
systems score 91 to 98 on rendered text ([arXiv 2606.29213](https://arxiv.org/abs/2606.29213)). No study measures a
VLM on Tamil, Telugu, Bengali or Kannada captions beyond GPT-4o. Cloud Vision OCR lists Bengali, Hindi, Tamil and
Telugu ([Cloud Vision languages](https://docs.cloud.google.com/vision/docs/languages)) and gives **1,000 free units a
month, then $1.50 per 1,000** ([Cloud Vision pricing](https://cloud.google.com/vision/pricing)). Azure Read's list of
19 Oct 2026 has Hindi and Marathi but not Tamil, Telugu, Bengali, Kannada or Malayalam; its free tier is 5,000
transactions a month at 20 a minute and the per-1,000 price did not render (not verified)
([Azure language support](https://learn.microsoft.com/en-us/azure/ai-services/computer-vision/language-support);
[Azure pricing](https://azure.microsoft.com/en-us/pricing/details/computer-vision/)). Romanised Hindi is Latin
script, so any engine reads it; the work moves to spelling normalisation.

### Template identification is pHash plus CLIP against a library you build yourself

Imgflip's free `get_memes` endpoint returns about a hundred popular, largely Western templates with id, name and image;
search is Premium at $9.99 a month with 200 searches included ([Imgflip API](https://imgflip.com/api)). Know Your Meme
returned HTTP 403 to automated reading and the MemeMatch authors note it "lacks reliable template-to-instance mappings"
([MemeMatch, ICWSM](https://ojs.aaai.org/index.php/ICWSM/article/download/42785/50345/46886)). The academic recipe is
**perceptual hashing for exact and near copies, CLIP nearest neighbour for recaptions and re-crops**, trained on over
100,000 labelled and 1.5 million unlabelled memes ([arXiv 2408.08126](https://arxiv.org/html/2408.08126)); CLIP
clustering without a library leaves **47.9% to 62.2% noise**, and pHash alone collapsed remixed memes into one cluster
([arXiv 2505.00056](https://arxiv.org/html/2505.00056v2)). No Bollywood or Indian template dataset exists on Hugging
Face or Kaggle as of 9 Dec 2026; Memotion 3 (10,000 Hinglish memes) and TamilMemes are labelled for sentiment or
trolling, not template ([Memotion 3](https://arxiv.org/pdf/2303.09892); [TamilMemes](https://aclanthology.org/2020.wildre-1.2)).

### Reverse image search: one terms-clean route, several scraped ones

Google Cloud Vision Web Detection returns web entities, best-guess labels and matching pages for **$3.50 per 1,000
after 1,000 free a month** ([Web Detection](https://docs.cloud.google.com/vision/docs/detecting-web);
[pricing](https://cloud.google.com/vision/pricing)). The Bing Search APIs, which held Visual Search, were retired on
11 Aug 2025 ([Microsoft lifecycle](https://learn.microsoft.com/en-us/lifecycle/announcements/bing-search-api-retirement)).
TinEye's only public prices date from 3 Aug 2015 ($0.01 to $0.04 a search) and its API page returned 404 on 9 Dec 2026 ([TinEye](https://blog.tineye.com/new-image-search-pricing/)).
Google Lens and Yandex are reachable only through
scrapers such as SerpApi (250 free searches a month, then $25 for 1,000; [SerpApi pricing](https://serpapi.com/pricing)),
which sits against Google's terms of 30 July 2026 on automated access ([Google ToS](https://policies.google.com/terms)).

### Songs: fingerprint clips, infer from stills, store MusicBrainz IDs only

AudD gives **300 free requests on signup, then $5 a month for 1,000 and $0.005 each beyond**, fingerprints about 12
seconds of audio against 160 million songs, and says nothing about Indian coverage ([AudD](https://audd.io/)). ACRCloud
claims over 150 million tracks, a 14-day trial and pay-per-use pricing behind a login ([ACRCloud](https://www.acrcloud.com/music-recognition/)).
AcoustID is free only for non-commercial use ([AcoustID](https://acoustid.org)). Spotify's developer policy forbids training models on its content and synchronising
recordings with visual media ([Spotify policy](https://developer.spotify.com/policy)), so Spotify fields must never be
stored. MusicBrainz core data is CC0 at one request a second ([MusicBrainz licence](https://musicbrainz.org/doc/About/Data_License)).

### Film metadata: Wikidata is CC0, TMDB and IMDb are not for a revenue app

TMDB's terms of 20 Oct 2023 permit no commercial use without a written agreement, require its logo and notice, and bar
caching beyond six months ([TMDB terms](https://www.themoviedb.org/api-terms-of-use)); a project is commercial "if the
primary purpose is to create revenue" ([TMDB FAQ](https://developer.themoviedb.org/docs/faq)). IMDb's non-commercial
datasets hold titles, regional AKAs, principals with character names and ratings, no stills, quotes or plots, and must
not be used to build a movie database ([IMDb datasets](https://data.imdb.com/non-commercial-datasets/);
[IMDb help](https://help.imdb.com/article/imdb/general-information/can-i-use-imdb-data-in-my-software/G5JTRESSHJBBHTGX)).
OMDb is CC BY-NC 4.0 with posters for patrons only ([OMDb](https://www.omdbapi.com/)). No licensed database of Indian
film dialogue exists; OpenSubtitles files are user transcriptions searchable by title, not by quote ([OpenSubtitles](https://opensubtitles.tawk.help/article/about-the-api)).

### Indian law: the film still is a copy, the actor's face is a persona

Section 52(1)(a) of the Copyright Act permits fair dealing only for private use including research, criticism or
review, and reporting current events; films and sound recordings are protected for **60 years from the year after
publication** ([Copyright law of India](https://en.wikipedia.org/wiki/Copyright_law_of_India)). So a film first
published in India up to 1965 is out of copyright in 2026, while its lyrics and music carry the author's life plus 60.
No Indian court has ruled on memes; commentary agrees entertainment memes fit the exceptions poorly
([Legal500, 12 Jan 2026](https://www.legal500.com/intelligence/india/intellectual-property/memes-reels-and-fair-use-why-indian-copyright-law-needs-a-social-media-amendment);
[CNLU, July 2025](https://www.cnlu.ac.in/wp-content/uploads/2025/07/Memes-Copyright-And-Intermediarys-Liability-What-Needs-Clarity-in-Indias-Copyright-Law-Shubhank-Suman-Kanchan-Barna.pdf)).
The Delhi High Court's Division Bench in TV Today v. Newslaundry (20 March 2026) restated that fair dealing must not be
excessive and "cannot piggyback on another's work", and left the facts to trial
([Delhi HC judgment](https://delhihighcourt.nic.in/app/showFileJudgment/75220032026FAC2682022_130936.txt)).
Personality rights are the sharper risk. Anil Kapoor v. Simply Life India (20 Sept 2023) restrained commercial use of
his name, image, voice and the catchphrase "jhakaas", including GIFs ([Bar & Bench](https://www.barandbench.com/news/delhi-high-court-order-to-prevent-misuse-image-voice-dialogue-anil-kapoor-misuse-ai));
Jackie Shroff's order of May 2024 protected "Bhidu" and "Jaggu Dada" against merchandise and insulting memes but left a
"Thug Life" video up as artistic expression ([SCC Online](https://www.scconline.com/blog/post/2024/05/21/dhc-restrains-entities-infringing-jackie-shroff-publicity-personality-rights/)).
**Karan Johar v. John Doe (17 Sept 2025) names GIPHY as defendant 5 and Tenor as defendant 6**, restrains GIFs made
"either for monetary gains or otherwise for commercial purposes", and declined to take down eight URLs covered by the
parody and caricature exception of D.M. Entertainment v. Baby Gift House ([order PDF](https://www.livelaw.in/pdf_upload/highcourtorder-621613.pdf)).
The Madras High Court protected Rajinikanth's name, caricature and "style of delivering dialogues" in 2014 to 2015
([The News Minute](https://www.thenewsminute.com/article/madras-hc-blocks-movie-protect-rajinikanths-personality-rights-18309)).
Rights holders act by strike rather than suit: T-Series struck Kunal Kamra's parody of "Hawa Hawai" in March 2025
([Business Standard](https://business-standard.com/india-news/kunal-kamra-tseries-eknath-shinde-parody-video-youtube-copyright-125032600950_1.html)).

### Competitors name packs by film, actor, language, dialogue and era

Sticker.ly's user packs (titles from search listings; pack pages returned 403) are named by film ("PK Movie Dialogues
Amir khan", "Welcome Movie", "Old Bollywood Movie Dialogues"), by actor ("Akshay Kumar Dialogue & Reac.", "Rajnikant
Memes", "Allu Arjun : DJ"), by language ("Marathi Dialogue", "Allu Arjun Malayalam Stickers"), by genre or era
("Bollywood Comedy Kings") and by TV show ("Bigg Boss Famous dialogue") ([Sticker.ly 1PE20Y](https://sticker.ly/s/1PE20Y);
[72OUWJ](https://sticker.ly/s/72OUWJ); [02YXWM](https://sticker.ly/s/02YXWM); [NEEDW9](http://sticker.ly/s/NEEDW9);
[RF92R9](https://sticker.ly/s/RF92R9)). A "Bollywood Songs" collection contained Pororo and Sabrina Carpenter packs,
so user titles are unreliable labels ([0EQRSL](https://sticker.ly/s/0EQRSL)). Official film stickers arrive only through
studio deals: Hike's Bharat and Gully Boy dialogue packs in 2019 ([exchange4media](https://www.exchange4media.com/digital-news/hike-ties-up-with-gully-boy-as-exclusive-messaging-partner-94625.html)),
Meta and Netflix's "The Archies on Netflix" WhatsApp pack in Dec 2023 ([Bollywood Hungama](https://www.bollywoodhungama.com/news/bollywood/archies-netflix-partners-meta-launch-film-themed-stickers-whatsapp)),
GIPHY channels run by Yash Raj Films, Red Chillies, Dharma, T-Series and Zee Cinema ([GIPHY](https://giphy.com/explore/bollywood2-stickers)),
and Sony Music India's Tenor page tagged by actor and singer ([Tenor](https://tenor.com/official/sonymusicindia)).

## Gaps

No source measures how well any vision model names a Hindi, Tamil, Telugu, Malayalam or Kannada film, scene or
character from a still; the only proxy is multiple-choice celebrity identification at 63% to 69%, so free-form naming
of Indian actors will be worse and must be measured on an owner-labelled set. Whether the worker's current Qwen model
on Groq names Indian actors at a useful rate is untested, as is whether Claude will name a film or a fictional
character rather than a person. Gemini's free-tier daily limits were not on the pages read. No VLM has been measured
on Tamil, Telugu, Bengali or Kannada captions beyond GPT-4o's 0.13, and no benchmark covers romanised-Hindi captions.
No published precision exists for CLIP template
matching on Indian memes, and Know Your Meme's terms were unreadable. Cloud Vision Web Detection's accuracy on Indian
stills needs a pilot. AudD's and ACRCloud's coverage of Indian film music is undocumented, ACRCloud's price is behind a
login, and JioSaavn and Gaana have no official API found. Wikidata's and TMDB's coverage of Indian films was not
counted, and no licensed dialogue database exists. No Indian judgment treats memes or sticker packs as fair dealing,
the Karan Johar hearings from 19 Feb 2026 were not checked, and no studio notice to a sticker app was found. In the
repository, the analysis has no film, character, dialogue, year, era or song field, the `template` key has no exemplar
table to join to, OCR covers only English and Hindi, and the pack namer forbids film titles.

## Resolution path (easiest first)

1. **Confirm the model names on a live run.** Read the `model` string in the newest `analysis` rows and the Actions
   variable `GROQ_VISION_MODEL`; expect `qwen/qwen3.8-27b`. No code change unless the variable points elsewhere.
2. **Add the fields to the prompt and schema.** Extend `ANALYZE_SYSTEM`, `schemas.py` and `Analysis` with
   `film_title`, `film_language`, `release_year`, `character`, `actor` (credit only, never a theme), `dialogue_text`
   (script as written plus a romanisation), `song_title` and `era`, each with a 0-to-1 confidence and empty when
   unsure. Keep `public_figure` as the safety signal it is. Qwen-class models name public figures, so the current Groq
   call can try this at no new cost; the extra output tokens shrink the batch on the 8,000 tokens-per-minute free tier.
   If accuracy on a 100-still owner-labelled set is poor, the cheapest provider that names public figures is Gemini 2.5
   Flash-Lite at about $0.0001 per 512 px image (paid; owner approval). Claude and OpenAI are not candidates for the
   naming fields. The prompt keeps "never guess who an ordinary person is": a name is asked only for a famous actor in
   a film still, never for a private person.
3. **OCR of burned-in captions.** For Hindi the current Tesseract pass stays as the free fallback. For Tamil, Telugu,
   Bengali and Kannada the measured choice is Google Cloud Vision OCR (1,000 free units a month, then $1.50 per 1,000);
   for Devanagari a Gemini 2.5 Flash call reads best. Send the OCR text to the analysis as it does today, add
   `dialogue_text` from it, and normalise romanised Hindi with the text model. Beyond 1,000 a month is an owner question.
4. **An in-house template library.** Keep a table of exemplars (pHash, CLIP embedding, template name, film, scene,
   character), seeded from Imgflip's free list and grown from our own collected pictures: pHash within 8 bits for
   re-posts, CLIP nearest neighbour for recaptions, and a human confirming each new exemplar because automatic clusters
   carry 48% to 62% noise. Join `analysis.template` to it so a known Indian template inherits film and character
   fields. CLIP on the CPU runner is untimed; run it as a batch step and measure.
5. **Song identification for clips only.** Send a 12-second excerpt of a HandNavigate MP4 to AudD's free 300 calls as a
   coverage test on Hindi, Tamil and Telugu film songs; store the MusicBrainz id it returns, never Spotify fields. For
   stills, `song_title` can only come from a lyric line, a "song:" caption or a label watermark, stored with the note
   "inferred from caption". The $5 a month tier is an owner question.
6. **Movie packs.** Add fixed series keys beside today's situation and feeling buckets: `film:` (one film), `dialogue:`
   (one line) and `era:` (pre-1966, 70s to 90s, 2000s), with the emotion buckets already there. Never a key for an
   actor; the actor stays in credit metadata and search. Relax the namer rule so a `film:` pack may carry the title.
   Films first published up to 1965 are out of copyright and the safest first lane, though their songs are not. The
   personality-rights orders (Anil Kapoor, Jackie Shroff, Karan Johar, Rajinikanth) target exactly the "actor plus
   catchphrase" pack, and the Karan Johar court left parody and caricature alone, so film and emotion packs sit on the
   right side of that line while an actor pack does not. Source credit, the takedown flow, re-ingestion blocking and
   the `protected_people` table stay as they are.
7. **Licence-clean metadata.** Enrich `film_title` from Wikidata (CC0: title, language, year, cast with character
   role) and `song_title` from MusicBrainz (CC0). TMDB permits no commercial use without a written agreement and caps
   caching at six months; IMDb's datasets are non-commercial and forbid building a film database; OMDb is CC BY-NC.
   None may feed an app that earns revenue unless the owner signs an agreement.

## Open questions for the owner

1. Stay on Groq's Qwen for the film and actor fields (free, accuracy on Indian cinema untested) or add Gemini 2.5
   Flash-Lite at about $0.0001 per image, a paid service needing approval?
2. Who labels the 100-still test set that decides whether step 2 can drive packs, and which languages come first?
3. Google Cloud Vision OCR for Tamil and Telugu captions: 1,000 free a month, then $1.50 per 1,000. Approve paid use?
4. AudD for clips: 300 free, then $5 a month for 1,000. Approve the paid tier if the coverage test passes?
5. Pack naming: may a film pack carry the film's title (today's namer rule forbids it), and should the first movie
   packs be by film, by dialogue or by era (pre-1966 first)?
6. Reverse image search for stills our library does not know: Cloud Vision Web Detection ($3.50 per 1,000 after
   1,000 free) or Google Lens through a scraper (the same risk class as the Pinterest decision of 3 Dec 2026)?
7. Should the actor credit be visible to users in search and on the credit line, or stored only for admins?
8. Should TMDB be approached for a written agreement, or is Wikidata-only metadata acceptable for the first year?
