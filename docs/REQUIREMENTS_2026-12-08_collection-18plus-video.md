# Requirements and status — learning what to collect, HandNavigate first, the 18+ lane, video stickers (2026-12-08)

The owner's asks of 8 December, what was found in the live project, what was done, and what is left. Follows
[REQUIREMENTS_2026-12-03_content-metadata.md](REQUIREMENTS_2026-12-03_content-metadata.md); the hard rules in
`AGENTS.md` still apply and are repeated in §5.

## 1. The asks and how each is treated

| Ask (2026-12-08) | Treatment |
| --- | --- |
| Apply the moderation database change to the live project | **Done** (§2). The two earlier pending changes (clip review + no animals, topic packs) went with it, in order. |
| Turn on the worker schedule so Discover fills up | **Already on** (§2): GitHub runs it about three times a day. Every run since 4 Dec failed on a missing column; fixed by the migrations. |
| Decide whether our logo is distinct enough from Sticker.ly's | **Not distinct enough** (§6). Three face-free alternatives drawn; the owner picks one. |
| Learn from the stickers we already have what to download — images and videos | **Built in the worker and in HandNavigate** (§3). |
| Focus on HandNavigate images (quality) over the worker's own harvest | **Built** (§3): HandNavigate images are analysed first and harvest steps back while they wait. HandNavigate itself is stopped (§2). |
| Keep reviewing Sticker.ly on the phone; check that everything we built works | **Done on the S24** (§7). |
| Focus on 18+ content (adult comedy, dark comedy, clothed people), later "a bit more adult" from other sources; video stickers that work | **Kept as the 18+ humour lane** (§4, §5). Explicit material stays unpublishable. |

## 2. Live project (Supabase, shared with HandNavigate)

Checked and changed on 8 Dec from this PC (the `.env` now has the database login).

- **Migrations applied** with `python -m stickerworker migrate` (each file once, recorded in
  `stickerdock_migrations`): `20261203000002_clip_review_and_no_animals`, `20261203000003_topic_packs`,
  `20261204000001_community_moderation`. Verified after: the `hidden` status, `hidden_reason`/`hidden_at`, the
  `reports.reporter` column, `restore_hidden()` and the triggers exist; `settings.moderation = {"auto_hide_reports": 5}`;
  `settings.recipes = {"clip": true, "motion": false, "clip_review": "auto"}`. The owner's category list (no songs,
  no festivals) was kept. A read-only snapshot of the settings was taken first.
- **Why Discover was empty:** the catalogue was cleared with Start fresh on 3 Dec, and from 4 Dec every worker run
  failed: create could not insert stickers (`Could not find the 'topic' column of 'stickers'`) and compose crashed on
  the same column. The migration added it.
- **Worker schedule:** `WORKER_SCHEDULE` is already `on` and the secrets are set. GitHub fires the 30-minute cron
  about three times a day; the last 8 runs were marked failed for the reason above.
- **Unblocked by hand:** 10 sources that had failed only on the missing column were set back to `analyzed`, then
  `create` ran from this PC: 14 sources → **12 published stickers, 2 drafts** (the caption judge hit Groq's rate
  limit, so those two stay drafts). `compose` now runs: 4 topic packs started, none published yet (a series needs
  `packs.series_min` = 8 stickers).
- **HandNavigate is stopped:** 369 images collected between 5 and 14 Nov, nothing since. Both daily jobs
  ("Daily Pinterest rotation", "Daily Pinterest memes (2)") are disabled, and the last run (15 Nov) halted with
  "Transfer runtime budget exhausted". The six 18+ topics (`adult_humor`, `dark_memes`, `dirty_jokes`, `boys_memes`,
  `girls_memes`, `bro_code`) exist and are enabled but have never had their Pinterest source verified, so they are
  never picked.
- **The worker's collect plan goes nowhere:** `plan` writes daily jobs to `collection_queue`, which HandNavigate does
  not read (16 rows waiting). Its topics are raw Google Trends titles — people's names, lottery results, fixtures.

### Yield: what actually became a sticker (used / collected)

| Collector | Topics | Yield |
| --- | --- | --- |
| HandNavigate (Pinterest) | dank memes 20/20, hinglish memes 20/20, movie memes 19/20, indian memes 34/40, memes 16/20, funny animals 58/60 | **≈ 90–100%** |
| HandNavigate (Pinterest) | travel 0/40, architecture 0/40, nature 0/30, art 0/20, food 1/20, animals 1/39 | ≈ 0% (generic, not sticker material) |
| Worker harvest | Openverse, Wikimedia stills (mostly `model_skip`), Wikimedia video 0/6, Imgflip templates 4/4 | ≈ 20% |

The owner's read is right: HandNavigate's meme searches are the best source we have, and the worker's own harvest
is a weak top-up.

## 3. Learning what to collect

"Learning" here means using what we already know about every picture we collected — whether it became a sticker,
and what the analysis said it was (situation, category, mood, tags) — to decide what to fetch next. No model is
trained; the signals are counts and labels, which is what the data supports today (no image embeddings are stored:
`source_images.embedding` is empty).

### 3.1 HandNavigate picks topics by yield (repo `handNavigation`, branch `stickerdock-topic-yield`, not merged)

- Before: a daily job picked **uniformly** among enabled + verified topics.
- Now: each topic is weighted by how many of its pictures became StickerDock stickers, joined on `sha256`
  (`collected_images` → `source_images.status`): `weight = max(0.05, (used + 2) / (used + not_used + 4))` — a
  Beta(2,2) prior, so a new topic starts at 0.5 and still gets tried, and nothing drops below 0.05. Deterministic per
  job and day, as before. If `source_images` is missing or the count query fails, it falls back to the old uniform
  pick.
- Checked: the windows-agent suite passes (47 tests, 6 new); the new count query was run **read-only against the
  live database** from this PC and works. With today's counts the six proven topics get about two thirds of the days
  and each untried topic about 6.5%:

  | Topic | Used / not | Share of days |
  | --- | --- | --- |
  | funny_animals | 58 / 2 | 12.2% |
  | dank_memes, hinglish_memes | 20 / 0 | 11.9% each |
  | movie_memes | 19 / 1 | 11.3% |
  | indian_memes | 34 / 6 | 10.6% |
  | memes | 16 / 4 | 9.7% |
  | bollywood, funny, love, reaction, song memes | no outcomes yet | 6.5% each |

- **Caveat:** animal stickers are off since 3 Dec, so new `funny_animals` pictures will be rejected; the topic should
  be switched off in `collection_topics` (owner decision, §8).
- Deploy (owner, on the VM, outside the 09:00 IST job): merge and push the branch, then
  `cd ~/handnavigate && git pull --ff-only && systemctl --user restart handnavigate-browser.service`; the read-only
  check in `deploy/free-vm/README.md` should print "weighted by StickerDock outcomes".

### 3.2 The worker learns from used sources and published stickers (`backend/worker`, not committed yet)

New module `pipeline/taste.py` builds a **taste profile** on every run from what the database already holds:

- **Yield per (collector, topic)** with a Beta prior, and an **avoid list** of topics with enough evidence and almost
  no stickers. On today's data the avoid list is exactly: animals, architecture, art, food, nature, travel.
- **What worked:** the situations, categories, moods and tags of used sources and published stickers, recent first,
  turned into searches — "<situation> meme" for stills and "<situation> reaction gif" for motion.
- Every search is cleaned: no protected people, no explicit words or slurs, no generic non-sticker topics, no
  animal searches while animals are off.

Where it is used:

| Stage | Before | Now |
| --- | --- | --- |
| `plan` (the daily HandNavigate list) | Raw Google Trends titles first | Owner topics → learned searches → occasions → evergreen. A trend is kept only if it reads like a sticker situation; names, lottery results and fixtures are dropped |
| `harvest` | Built-in themes | Learned searches first, a capped share of 18+ humour searches, GIF searches sent to the motion providers |
| analyze queue | By score only | HandNavigate sources get a ranking bonus (`budgets.collector_bonus`, default +2), so they use the 60-a-day vision budget first |
| `harvest` again | Always runs | Steps back while 20 or more HandNavigate images wait (`harvest.backlog_pause`) |

**Dry run against live data (8 Dec, read-only):** the day's plan became "confused reaction meme, dark humour meme,
dank memes india, savage reply meme, funny reaction meme, hinglish memes, double meaning meme hindi, shocking news
meme, adult comedy reaction, shocked reaction meme, …" — 6 learned and 4 18+ humour topics — and 55 raw trends were
dropped (29 not a situation, 11 empty, 9 fixtures, 5 people, 1 lottery). Harvest drew on 194 pieces of evidence and
tried 5 learned and 2 18+ searches out of 8.

Known limits:
- The person filter is a name list, so an unfamiliar name still gets through ("quentin tarantino meme" did).
  `policy.py` still screens whatever comes back.
- **The plan still does not reach Pinterest.** HandNavigate reads its own `collection_topics`, not the worker's
  `collection_queue`. Until HandNavigate claims that queue (the parked `handnavigate-queue` design) the learned list
  only steers the worker's own harvest; §3.1 is what steers HandNavigate today.
- **Imgur is off.** Its keyless search now answers HTTP 429 to everyone — that was the `provider_error_imgur` in
  every run. The provider now uses Imgur's official API and stays off, with the reason recorded once
  (`needs_key:IMGUR_CLIENT_ID`), until the owner registers a client id (§8). It never downloads posts Imgur flags
  NSFW.

New settings (defaults apply when the live row has no such key, so no migration): `publish_policy.adult_caption_share`
0.5 · `budgets.collector_bonus` `{"handnavigate": 2.0}` · `collect.learned` 6 · `collect.adult_share` 0.33 ·
`harvest.learned` 4 · `harvest.adult_share` 0.25 · `harvest.backlog_pause` 20. Details in the worker README,
"Learning what to collect (2026-12-08)".

Tests: worker suite 398 → **484 passed**, 3 skipped (re-run after the change). `policy.py` and `lexicon.py` are
unchanged.

## 4. The 18+ lane and video stickers

**18+ humour (worker).**
- Collection: fixed 18+ humour searches until there is evidence — "dark humour meme", "savage reply meme",
  "double meaning meme hindi", "adult comedy reaction", "dark comedy meme", "savage roast meme", "adult humour meme
  india", "sarcastic reply meme hindi", plus three reaction-GIF searches — then searches learned from stickers in
  the adult and dark categories. An 18+ search never contains words that pull sexual imagery ("hot", "sexy", "nsfw",
  …) or point at young people, family members or people singled out by gender.
- Captions: sources in the adult, dark and relationship categories, and anything collected from an 18+ topic or
  search, always ask the writer for 18+ variants. Half of the everyday humour sources (reactions, funny, memes,
  hinglish, office, movies) now ask too (`adult_caption_share`), which is what lets the lane fill. The same picture
  can therefore yield a general sticker and an 18+ one.
- Unchanged limits: nothing when a child may appear; a real person only gets the non-sexual styles (savage, dark);
  public figures are left out of the extra share; every caption still passes the policy, the craft check and the
  safety judge. Stickers from "dark humour", "double meaning" and "adult comedy" searches stay out of the general lane.

**Video stickers (worker).** The `clip` recipe is on and `clip_review` is now `auto` live, so a clip whose whole
length was safety-checked can publish. A clip can now carry a general and an 18+ caption as two stickers. Real
motion material is the gap: Wikimedia video yields 0/6, Imgur is off (§3.2), and HandNavigate's three GIF topics
(`funny_gifs`, `movie_gifs`, `reaction_gifs`) have never been verified on the VM.

**Trial on live data (8 Dec).** 24 HandNavigate memes whose stickers Start fresh had removed were put back
through `create` with the new code: 23 published, 1 rejected (an animal picture). **None came out 18+.** Two reasons,
both about material rather than code:
- These are text memes, used as found (`direct` recipe). A picture that already carries text is never recaptioned,
  so the new caption share has nothing to act on.
- **No picture has ever been collected from an 18+ topic** (0 sources with an 18+ topic or search; 3 sources in the
  whole table are marked suggestive). The lane fills only when HandNavigate collects its 18+ topics (§8) or the
  worker's 18+ searches bring material in.

**One full pass with the new code (8 Dec, from this PC):** harvest queued 8 pictures (5 learned searches, 2 18+
searches tried), 6 were analysed, and create published 7 stickers from 5 of them — **2 of them 18+**, the first in
the catalogue. Both are cartoon meme templates with a mild flirty caption ("Tux pehne, dil dhadakne lagta", "Half
lid, full tension"); both were looked at and are within the rules. They prove the path works; they are tame, and
better 18+ humour needs better source material (§8, step 1). Live totals after the pass: **42 published stickers
(40 general, 2 18+), 2 drafts, 14 packs started, none published** — a pack needs 8 stickers on one situation
(`packs.series_min`), so Discover's Packs tab stays empty for now; lowering it to 4–5 would show packs sooner
(owner's call).

**In the app.** The age gate turns on and off correctly. With 18+ on, only the 18+ chip changes and it is empty,
so blur and labels could not be judged yet. A 3-second test video became a moving sticker: 512×512 animated WebP,
20 frames at 100 ms, 168 KB, trim kept (§7).

## 5. Hard rules (from AGENTS.md — not owner-adjustable)

- Never publish sexually explicit material (nudity, sex acts) — not in Discover, not in packs, not "a bit".
- Never sexualise a real, identifiable person.
- Anything that may show a child is never 18+ and never paired with adult text.
- Source credit and the report/takedown flow stay; a takedown also blocks re-collection.

"18+" in this app means adult **humour** — double meaning, spicy, savage, dark — on clothed people and art,
age-gated and blurred until the user opts in. "A bit more adult" can mean spicier captions and more suggestive (still
clothed) material in that lane; it cannot mean nudity or sex acts. The private vault stays the only place for a
user's own explicit imports, offline on their phone.

## 6. Logo

Compared side by side with Sticker.ly's launcher icon, taken from the APK installed on the phone
(`res/mipmap-xxxhdpi-v4/ic_launcher.png`; not stored in this repo).

- **Theirs:** a white round sticker with a smiley face (two eyes, a smile) and its bottom-right corner peeling, on blue.
- **Ours:** a lime rounded-square sticker with a smiley face and its bottom-right corner peeling, on near-black.

**Decision: not distinct enough.** The colours differ, but the part people remember — a smiling sticker with a
peeled bottom-right corner — is the same idea in the same place, and both apps sit next to each other in the same
store category. Colour alone does not separate two marks.

Three face-free alternatives, same palette ([concepts](research/logo/2026-12-08-concepts.png)):
1. **Stack** — two stickers, one behind the other: a collection that goes everywhere ("dock").
2. **Monogram** — a bold ink "S" on the peeled lime sticker.
3. **Reply** — the sticker with a chat tail. Not recommended: a green speech bubble drifts toward WhatsApp's mark.

Changing the mark touches the launcher icon (`ic_launcher_foreground.xml`), the in-app `StickerFace` (7 uses in
`ui/`), the iOS app icon, and `site/icon.svg` / `og.png`. Waiting for the owner's pick.

## 7. Phone checks (S24, 8 Dec)

**Sticker.ly, second tour** — written up as §6 of
[stickerly-live-tour.md](research/stickerly-live-tour.md). The points that matter for us:
- Moving stickers are never labelled, cannot be shared or downloaded singly, and their trimmer has no time readout
  (about 0.5–5 s). Ours are labelled and export singly; a filmstrip trimmer with a readout is worth copying.
- There is **no** 18+ setting, age gate, blur or label; searching "18+" returns unblurred packs, one built on a
  photo of a toddler. Our age gate, blur and child rule are a real difference, and worth keeping strict.
- Search has no suggestions and the Stickers tab dead-ends on no results.
- Worth adding, in order: one meaning of "Saved" (done below), the word "moving" everywhere (done below) plus a
  Still/Moving filter in Discover, a filmstrip trimmer up to 5 s, a back button and discard prompt in the video
  creator, no-results screens that offer something, loading placeholders with a retry, credit pages for sources.

**StickerDock QA app** — passed: theme switch, age gate on/off, Discover's stickers and chips, Save, tap-to-send
from Discover / a pack / a moving sticker (share sheet opened, backed out, nothing sent), delete, the video creator
and the photo creator (background removal in about 1 s).

Defects found, and what was done the same day:

| # | Defect | Status |
| --- | --- | --- |
| 1 | Discover's sticker sheet opened half-height; Send under the navigation bar, Save off-screen | Fixed: opens fully, scrolls |
| 2 | "Saved · Undo" messages never went away, and showed under the open sheet | Fixed: 10 s, then gone; Save closes the sheet first |
| 3 | First Discover load after the app sat idle failed although the network worked | Fixed: one quick retry on a dead connection (not for reports) |
| 4 | White status-bar icons on the light creators, grey strip behind the navigation buttons | Fixed: bars follow the app's theme in both creators |
| 5 | WhatsApp tab said "0 packs added" above "In WhatsApp · 1 of 10" | Fixed: the list is "Offered to WhatsApp" |
| 6 | 18+ switched off, but Discover kept the 18+ chip and still asked for adult items | Fixed |
| 7 | Discover's Save did not show under ★ Saved in My stickers | Fixed: a saved sticker is starred |
| 8–9 | Pack menu offered Refresh / Remove for a pack never added; delete dialog said it "disappears from WhatsApp" | Fixed |
| 10, 15 | "1 stickers"; moving stickers called GIF, moving and animated in different places | Fixed: plurals, and "moving" everywhere |
| 11–14, 16–20 | Smaller: fifth thumbnail blank, empty states without an action, "drma" finds nothing, search ignores the chip, a cancelled share counts as a use, low-contrast outline, multi-select picker, 4 px top margin on photo stickers, clipped labels on Home, uncaptioned stickers read as "Sticker" | Open |

The fixes build and pass the tests (STATUS 2026-12-08) but were **not re-checked on the phone**: the owner was using
it by hand when the check ended, so nothing was installed over the running app.

## 8. Owner actions

Updated later on 8 Dec, after the owner asked for items 1-4 to be worked on and for everything that needs a key or an
id to wait.

1. **Restart HandNavigate on the VM** — it has collected nothing since 14 Nov.
   - Done from this PC: both daily jobs re-enabled (`Daily Pinterest rotation` 09:00 IST, `Daily Pinterest memes (2)`
     10:45 IST); the topic-weighting change committed on HandNavigate's `stickerdock-topic-yield` branch (58c2ea1,
     47 tests OK) and pushed. HandNavigate's main is untouched.
   - Still on the VM (no SSH key on this PC): check out and pull `stickerdock-topic-yield`, restart
     `handnavigate-browser.service`, then verify the 18+ and GIF topics so they can be picked:
     `deploy/free-vm/earn-topics.sh adult_humor dark_memes dirty_jokes boys_memes girls_memes bro_code funny_gifs movie_gifs reaction_gifs`.
     This is the step that brings quality 18+ and video material in.
2. **Animal topics** — done: `funny_animals` disabled (`animals` already was).
3. **Pick a logo** (§6) — open.
4. **Imgur client id** (optional, for GIF/video material) — deferred by the owner. When it exists: register an app,
   check its terms for our use, add `IMGUR_CLIENT_ID` as a repository secret and pass it in `worker.yml`. Until then
   the Imgur arm reports `needs_key:IMGUR_CLIENT_ID` and is skipped.
5. **Close the open-admin demo (new, security)** — the public admin page
   (`https://dvajjala-ui.github.io/stickerlyv2/admin/`) runs in "open admin (demo)" mode with the publishable key,
   and the demo policies from `backend/supabase/demo/open_admin.sql` are live. Anyone who finds that page, or reads
   the key out of the app, can read drafts, sources and settings and can edit or delete stickers, packs, settings,
   reports and takedowns. No admin account exists yet (`public.admins` is empty; one auth user is signed up).
   To close it: add your own account to `public.admins`, set `VITE_OPEN_ADMIN: ''` in `.github/workflows/pages.yml`
   and redeploy, then run `backend/supabase/demo/close_admin.sql`. `python tools/discover_smoke.py` then shows every
   "closed" line passing. Nothing has been changed yet: the panel would stop working until the account exists.
6. Still open from before: the takedown email in `site/contact.js`, and the watermarked Sticker.ly image in
   `/sdcard/Pictures/sticker.ly/`.
