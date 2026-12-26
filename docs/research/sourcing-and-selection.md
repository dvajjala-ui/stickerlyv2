# Sourcing and selection

**State, 25 Dec 2026:** the factory's own search runs with Imgflip's templates and short Commons clips, at most 60
pictures a day; its stock-photo search is off, Imgur, Reddit and GIPHY bring nothing, and Pinterest comes through
HandNavigate.

Where StickerDock's sticker material comes from, how the worker picks what to spend its vision budget on, and what
comes next. Researched 2 Dec 2026. Every outside claim links to its source. Items marked *unverified* could not be
confirmed from here.

## The problem

The Discover audit of 1 Dec 2026 found every general sticker credited to
Pinterest, and 69 of 71 general packs labelled `memes`. One collector and one source gave a narrow, repetitive catalogue.
It also carried the highest rights risk (below).

## What each source allows

| Source | Access | Can we download, recaption and redistribute? | Use it for |
| --- | --- | --- | --- |
| **Imgflip** `get_memes` | No key; about 100 most-captioned templates ([API](https://imgflip.com/api)) | Templates are user-uploaded and "not curated". Credit them as found, and the takedown flow covers them. Captioning ourselves avoids the free tier's watermark. | **Blank templates that we recaption in Hinglish.** Lowest-risk meme source. |
| **Openverse** | Anonymous, page size 20, throttled ([docs](https://docs.openverse.org/api/reference/authentication_and_throttling.html)) | Yes, within CC0, PDM, BY and BY-SA. Keep creator and licence for credit. | Festivals, food, city life. Still photos are off since 10 Dec (`harvest.stock`) |
| **Wikimedia Commons** | No key; descriptive User-Agent required ([policy](https://www.mediawiki.org/wiki/Wikimedia_APIs/Access_policy)) | Yes, per file licence. `extmetadata` gives artist and licence ([CommonsMetadata](https://www.mediawiki.org/wiki/Extension:CommonsMetadata/en)) | Culture, festivals, cricket, public-domain art |
| **Flickr** | API key; commercial use needs permission ([API ToS](https://www.flickr.com/services/api/tos/)) | Only CC-licensed photos (`license` filter, [method](https://flickr.com/services/api/flickr.photos.search.html)) | Not added; Openverse already indexes Flickr's CC photos |
| **Pinterest** | Developer guidelines forbid automated scraping, storing accessed data and "creat[ing] new content from Pins" ([guidelines](https://policy.pinterest.com/en/developer-guidelines)); trial API access is sandbox-only ([tiers](https://developers.pinterest.com/docs/key-concepts/access-tiers/)) | **No.** | Manual inspiration only |
| **Reddit** | Closed to new Data API apps from Oct 31, 2026, and public access ends March 2027 ([TechCrunch](https://techcrunch.com/2026/09/30/reddit-is-killing-rss-feeds-ending-public-api-access-because-of-ai-bots/)). Commercial use needs a contract ([TechCrunch 2024](https://techcrunch.com/2024/05/09/reddit-locks-down-its-public-data-in-new-content-policy-says-use-now-requires-a-contract)) | **No.** | A human scouting trends |
| **GIPHY** | Key; production needs approval | No: "do not… cache or store copies" ([best practices](https://developers.giphy.com/docs/api/best-practices/)) | Trending search terms only |
| **Tenor** | API shut down 30 Jun 2026 ([9to5Google](https://9to5google.com/2026/06/30/google-tenor-api-gif-updates/)) | n/a | n/a |
| **KLIPY** | Free test key ([docs](https://klipy.com/docs)) | *Unverified*: no storage or modification terms found. Ask before ingesting. | Possible trend signal |
| **Know Your Meme** | No API. Terms allow personal use only ([ToS](https://knowyourmeme.com/terms-of-service)) | No | Checking meme names and origins by hand |

**Owner decision (3 Dec 2026): keep Pinterest.** The HandNavigate collector keeps collecting from Pinterest, and the
worker keeps importing it. The owner accepts the risk that Pinterest's developer rules forbid that kind of collection,
storage and remixing. Source credit and the takedown flow stay mandatory. To change course later, switch the topics off
(`collection_topics.enabled`): a topic that is off is neither collected nor imported.

## What the worker does now (`harvest` + prescreen)

Code: [harvest.py](../../backend/worker/stickerworker/pipeline/harvest.py),
[selection.py](../../backend/worker/stickerworker/pipeline/selection.py),
[prescreen.py](../../backend/worker/stickerworker/pipeline/prescreen.py). Tests:
[test_harvest.py](../../backend/worker/tests/test_harvest.py).

1. **Arms.** An arm is one provider with one search; one arm is Imgflip's template list. First come the templates, the
   owner's `settings.harvest.topics`, searches learned from what became stickers, and 18+ humour searches (at most a
   quarter of the calls). Then come the occasions of the season and built-in reactions such as "eye roll". Searches
   naming children, protected people, slurs or explicit words are dropped. Still photos from Openverse and Commons are
   off (`harvest.stock`): 41 of the 47 stock photos published by 10 Dec were not stickers.
2. **Learning which arms work.** For each arm, sources that became stickers (`used`) count as successes. Rejected,
   failed and taken-down sources count as failures. Sources still in the queue are not counted. Each run orders the
   arms of a group by a draw from Beta(1 + successes, 1 + failures), which is Thompson sampling. Productive searches
   get more of the budget, new searches still get tried, and dead ones fade without a hard ban.
3. **Ranking before download.** Each candidate is scored as follows:
   `0.30·popularity + 0.30·relevance + 0.20·(1 − licence risk) + 0.20·shape fit`.
   - Popularity is the caption count on Imgflip and the result rank on the other providers.
   - Relevance is how many of the search's words appear in the candidate's title and tags.
   - Licence risk is 0 for CC0/PDM, 0.15 for BY, 0.35 for BY-SA and 0.5 for items credited as found.
   - Shape fit penalises extreme aspect ratios, images under 300 px, and 3+ panel comics.
   - Already-known URLs and takedowns are skipped before download, and non-commercial licences are never requested.
4. **Spread and caps.** Picks are taken round-robin across arms, so no single search fills a run. The caps are 6 per
   run and 30 per IST day by default, 60 a day on the live database (`settings.harvest`). While 20 HandNavigate
   pictures wait, a run fetches only a few clips.
5. **Vision-budget ranking.** Prescreen adds a *signal bonus* to the queue order, from −1 to +1.5 points on the
   0–10 score. It combines the harvest score with the source's site and topic **yield lift** over the last 30 days,
   so HandNavigate's topics benefit too. Like the text bonus, it only orders the queue: create subtracts both
   before scoring publish quality.
6. **Template-aware dedup.** A near-identical picture (pHash within 8 bits) is rejected, or read last while
   `settings.screening.scan` is off (live since 20 Dec), unless its OCR words differ clearly (overlap under 0.4). Then
   it is the same template carrying a new joke, and it is kept with `prescreen.template_of`.

Live check (2 Dec, read-only):
- Imgflip returned 100 templates, 96 usable.
- Openverse returned 20 relevant CC photos for "surprised cat".
- Commons returned 18 for "masala chai".
- A dry run would have queued 6 sources across 4 arms.

## Next steps, in order of value

| Step | Why | Cost |
| --- | --- | --- |
| Post-publish feedback as reward | Saves, adds to WhatsApp and shares per sticker, with time decay (score / (age_h + 2)^1.5, after [Hacker News ranking](https://www.righto.com/2013/11/how-hacker-news-ranking-really-works.html)), feed the bandit. Discover already ranks by the uses of the last 7 days. | The counts exist (`stickers.uses_7d`) |
| Local CLIP embeddings (MobileCLIP2-S0, 11M-parameter image tower, [paper](https://arxiv.org/pdf/2508.20691)) | Zero-shot lane and topic tags, semantic dedup and MMR diversity ([Carbonell & Goldstein](https://www.cs.cmu.edu/~jgc/publication/MMR_DiversityBased_Reranking_SIGIR_1998.pdf)) before vision. Clustering helps auto-build themed packs. | CPU torch is about 195 MB. Benchmark on the runner (*unverified* 150–400 ms per image). |
| Local NSFW screens: Falconsai ViT ([HF](https://huggingface.co/falconsai/nsfw_image_detection)) and NudeNet ([PyPI](https://pypi.org/project/nudenet)) | A second, deterministic gate in front of the model's own `nsfw` verdict. NudeNet's part detector suits the "clothed only" rule for the 18+ lane. | About 10–90 MB each |
| Own quality head | A logistic model on embeddings, trained on our publish and reject history. It replaces general photo-aesthetic predictors that rate photos, not memes. | Needs the embeddings above |

## Sources

All links are inline above. The research notes behind this page compared Reddit's hot formula, HN gravity,
imagehash thresholds ([arXiv 1704.02602](https://arxiv.org/pdf/1704.02602),
[arXiv 2009.11792](https://arxiv.org/pdf/2009.11792)), BK-trees ([pybktree](https://github.com/benhoyt/pybktree)) and
bandit libraries ([mabwiser](https://pypi.org/project/mabwiser/)). At our scale (thousands of sources), the
small numpy-free implementations in `selection.py` are enough.

## Video and take-risk lanes (3 Dec 2026)

Owner decision 3 Dec 2026: feed the real-video `clip` recipe, and add every source we can collect from (the owner
accepts the ToS/takedown risk). Source credit and the report/takedown flow stay mandatory on every lane.

### Wikimedia Commons WebM (permitted, keyless) — `settings.harvest.video`, on by default

Commons `imageinfo` returns `mime`, `size`, `width`/`height` and, for audio/video, `duration`. The video arm takes
only `video/webm` whose licence label is public-domain / CC0 / CC BY(-SA), capped at ~15 s and ~8 MB so only short
reaction beats are staged (the recipe trims to ≤ 3 s regardless). Longer or heavier files are filtered before any
download. Live probe (3 Dec, read-only): a `"cat filetype:video"` search returned WebM clips with real duration and
licence metadata (e.g. an 8.99 s CC-BY-SA 480p WebM); 40 s and 1080p/12 MB clips were correctly filtered out.

### Take-risk lane — `settings.harvest.risk_sources`, default `["imgur"]`

| Source | Access tried | Live probe (3 Dec, read-only) | Status |
| --- | --- | --- | --- |
| **Imgur** | Public search JSON (keyless), now the official gallery search | **200 OK**, 49 items; since then the keyless search answers every request with 429 | **On by default, inert.** Needs `IMGUR_CLIENT_ID`, which is not set. Images and animated `.gif`/`.mp4` (clip recipe). Albums and `nsfw` items skipped. |
| **Reddit** | `www.reddit.com/search.json` + `old.reddit.com/*.json` | **403 / HTML** for our User-Agent (anonymous reads are blocked) | **Shipped but inert / off by default.** Only runs on a host Reddit will serve; recorded `risk_inert_reddit`. |
| **GIPHY** | `api.giphy.com/v1/gifs/search` | not probed (needs a key) | **Shipped but inert / off by default.** Needs `GIPHY_API_KEY`; GIPHY's terms discourage storing copies, so it stays off even with a key unless the owner opts in. MP4 renditions feed the clip recipe. |

Each lane rides the same selection math (Thompson sampling over `(site, search)` arms, pre-download scoring, spread,
per-run/per-day caps, known-URL skip, dry-run downloads nothing) and the same credit + takedown checks as the
permitted lane. A provider that needs a key or cannot reach its host is skipped (`risk_inert_<source>`), never a crash.
