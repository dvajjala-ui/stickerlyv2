# The factory: what works, what is open

The newest fact wins: correct a line instead of adding one below it. What is built and how it works is in `backend/worker/README.md`; the rules for a good
sticker are in [STICKER_RULES.md](../STICKER_RULES.md).

## Works
- 31 Dec, local: 1,634 tests passed and 14 skipped. Ruff passed. The checked fixes keep common alternate spellings of a Hindi swear word out of public tags and ignore the reader’s default top-half crop.
- 31 Dec, local: 1,636 tests passed, 3 live Pinterest tests skipped, ruff clean (now also run on GitHub). Not yet seen in a live run:
  a creator's mark is no longer cropped away, names are left out of new search words, news topics are filtered (Hindi too), a run no longer
  overwrites a picture an admin changed meanwhile, and huge animations are refused. Look in the log for "was changed while this run had it".
- 29 Dec, local: 1,541 worker tests passed and 8 were skipped. The catalogue contract checks include optional sound metadata in
  the local store. Factory changes still need a live run.
- 25 Dec: 1,406 tests passed on 24 Dec, and every change since then with its own tests. It runs by itself on GitHub several times a day.
- 25 Dec: a live run made 13 stickers on the newest code of that night; the caption check answered every time.
- 25 Dec: 444 live stickers checked against today's rules (`safety-check`): four hidden, seven left for the owner
  ([WORK_QUEUE.md](../WORK_QUEUE.md) item 14). Swear words are out of the search words of 26 live stickers.
- 24 Dec: moving stickers use only frames the safety reading has seen. The owner's uploads go public by themselves, 40 a day.
- 23 Dec: people's uploads are taken in by themselves and published with their made-up name.
- 10 Dec: only pictures that are stickers are published (`sticker_fit`); 70 older ones are hidden, not deleted.
- 10 Dec: GPT on the server can't reach files or tools (tested by asking it to). Strong swear words land in 18+ only.

## Better stickers (the biggest step is still open)
- **Cut out with a white outline by default.** Built, off (`recipes.cutout_default`) until the owner has approved samples. Three captioned cut-outs
  wait to be made again on a machine with rembg.
- **The sticker judge has never run.** It needs a key (`JUDGE_API_KEY`) and the owner's 20 good and 20 bad grades.
  Set `sticker_judge` to `record` first. The default `enforce` holds stickers back from the first run, and the admin has no switch for it.
- 18+ lines are tame. Rules, examples, another model and a separate call did not help; real people limit the edge.
- AI restyle and drawn trend stickers are built and off. First 20 samples for the owner to judge.
- **The "Playful Reactions" pack can't be made yet:** 3 of its 24 places are covered ([REACTION_PACK_PILOT.md](../REACTION_PACK_PILOT.md)).
- **[FRESH_START_PLAN.md](../FRESH_START_PLAN.md)** proposes to rebuild the making around real, human-made packs. Nothing of it is built.
- Make GPT better, in order: the list at the end of [GPT_EDITOR.md](../GPT_EDITOR.md).

## Look for these in the next live runs
- **Community uploads (#45).** Local regression tests cover file and safety checks, local quality scoring only, and exclusion from
  automatically built editorial packs. Existing manually approved creator packs stay in their lane. Guest animation and sound uploads are open.
- **Daily output (#52).** `test_analyze.py` verifies that bad or missing inputs no longer leave available reading slots idle when
  there are usable pictures behind them. The provider's daily limit has not changed. Look at successful readings and stickers published per day.
- `copies_put_last` in a run's summary; about 46 pictures a day (Groq's real ceiling); `caption_safety_waiting` going down.
- App buttons left out of a crop, the small-text rule, marks and @handles read by tesseract: tested, never confirmed live.
- The first caption, daily review and news topic that GPT delivered on its own schedule.

## Known faults
- An actor's name in a sticker's description is still searchable. Our own caption can still cover a mark, and `remake --cutouts` still cuts marked pictures out.
- `budgets.image_gen_per_day` does nothing, but the admin still shows it.
- An empty `GROQ_SAFETY_MODEL` switches the caption judge off and captions go out on our own rules alone (the live runs on GitHub are safe: they fall
  back to the default model; the run summary now says `caption_judge_off`).
- **Credit names Pinterest's search page, not the pin** the picture came from (`pipeline/library.py` stores `source_page_url`; the collector sends no better one).
- Reading a `screened` picture again overwrites a reading made by hand (the 2,335 readings of 25 Dec, marked `metadata.by = claude`).
- Two different pictures with the same printed line are not seen as doubles.
- Sources of hidden or wiped stickers still count as used, which flatters their topic.
- `collect.sources` still holds Flickr and Reddit, and `risk_sources` still names Imgur (does nothing without a key), although
  [MODELS_AND_SOURCING.md](../MODELS_AND_SOURCING.md) decided against all three.
- It orders pictures from the collector (`collection_queue`), but nobody fetches those orders: 88 waited on 25 Dec.

## Wanted, not built
- Packs: at least five different reactions, seasonal packs taken out of sight after their date, a limit per category, a date on
  the list of protected people saying when it was last checked.
- Clips: pick the liveliest three seconds; store only what changes between frames (the app does this already).
- Reading: Tamil and Telugu print, a library of known meme templates, songs, film details from Wikidata. Three pictures per request to
  save Groq tokens. 30 labelled pictures to compare Groq, Gemini and Cloudflare.
- Topics from YouTube or Wikimedia's most-read pages, with a politics check on them.
- A regular check that nothing taken down has come back.
- The making does not learn from what people use (`stickers.uses_7d` feeds only Discover's order). Film, line, song and decade are never measured for
  how often they are right (the plan asks for 100 owner-labelled stills before `film.packs` goes on).
- `metadata.confirm`, the short extra safety check, is on since 30 Dec at 10 a day; look at its first real run (`worker_runs`, stage `confirm`). Cloudflare refused us (403, last seen 23 Dec),
  so the Gemini stand-in and the drawing samples can't work; and the owner has still to decide on Gemini's free terms (not for apps likely used by under-18s).
- Owner word choices that are on no other page: does the Devanagari spelling of `chutiya` count like the Latin one, and are `gandu` and `gaand` kept?
  Which language comes after Hindi (Tamil or Telugu need a new font first)? Should free drawings (OpenMoji, Noto, Twemoji) seed the catalogue?
- Photos of private children for which no caption fits are kept back (`private_child_photo`) until the owner decides (TODO 3).
- Unfinished since 7 Nov: the review of the backend, the database, the website and the collector (the admin, factory and app were done).
