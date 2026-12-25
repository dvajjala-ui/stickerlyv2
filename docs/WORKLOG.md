# Work log (newest first)

Resume here after any interruption. Each entry: what changed, how it was verified, what is next.

## 2026-12-25 (18:45): pictures that will be refused no longer use up the day's readings

- Every waiting picture has a stored reading (24 Dec). By it, create would refuse 188 of 995 after a second, paid reading: 112 real animals
  (switched off by the owner on 3 Dec) and 76 that break a safety rule. They now go to the end of the queue once, as copies do
  (`copies.known_refusal`, `prescreen.refused_as`, `refusals_put_last` in the run's summary). Nothing is refused by this.
- `prescreen.score_before` keeps the old place, so the animals can come back if the owner allows them again.
- A run takes six pictures at a time. The places of those that go last are now filled with the next ones, so a run still reads its share.
- Tried through the live client, reads only: of the first 68 pictures, 12 copies and 10 known refusals go last and 46 are read.
- Unproven: a live run with it.

## 2026-12-25 (16:00): a clip that never moves is treated as the still picture it is

- Telegram files can be WebM videos of one frame (33 ms). The reader samples a few frames a second and found none, so four uploads failed with
  "no_frames"; 24 more files this short were waiting. `clip.video_frames` now takes the first frame when a video is shorter than one tick.
- With "Scan collected images" off, a clip that does not move is let through, but reading it then refused it as a clip ("too short", "no
  visible motion"). It now goes on as a still and becomes a still sticker; 15 such files were waiting. With the switch on it is refused, as before.
- Tested from upload to finished sticker with a real one-frame WebM, a frozen WebM and a frozen GIF (`tests/test_still_clips.py`).
- The four failed files stay failed: by their earlier reading two show a real child and one is a medical photo (docs/WORK_QUEUE.md item 21).
- Live runs seen since the last entry: 08:55 to 09:31 UTC, five, all green. Eight cat stickers from the uploaded packs went live and look right.
  `copies_put_last` worked (1). Groq's day count rose about 22,000 tokens more than our calls explain (five pictures' worth); before
  today the two agreed within 3,500. Nothing in our code explains it. Watch whether it happens again.

## 2026-12-25 (14:15): a stuck package download no longer loses a GitHub run

- GitHub's test of the copies change (Sticker worker 406) never ran: installing ffmpeg hung until the job's 15 minutes were up. It takes
  14 seconds on other days. The tests had passed on this PC.
- The live run installed its packages the same way, without a limit, and GitHub starts it only about four times a day. Both jobs now use
  `backend/worker/tools/apt-install.sh`: a download is stopped after 75 seconds and tried again, up to three times, from the second time on
  without GitHub's nearest mirror. Installing itself is never interrupted. The cut-out model's download has five minutes; without it the run
  goes on and makes captioned stickers.
- Tested with stand-ins for sudo and apt-get (`tests/test_apt_install.py`): normal, hanging, one mirror only, old package list, server down.

## 2026-12-25 (13:30): copies of pictures already read wait at the end of the queue

- Correction to the entry of 24 Dec (late night): on live the factory does not refuse copies. The admin's "Scan collected images" switch has
  been off since 20 Dec, and it also switches off the duplicate check. 76 sources came through as "same template", 45 of them with exactly the
  same picture hash as one we had; some of those pictures are live twice.
- 12 of the next 46 pictures to be read, a day's allowance, were copies of pictures already read or refused for their content.
- The reading step now puts such a copy at the end of the queue, once (`pipeline/copies.py`, `prescreen.copy_of`, `copies_put_last` in the run's
  summary). Nothing is refused, so the owner's switch still means what it says. The same picture with other words keeps its place, and so do
  people's own uploads and our drawings.
- Tried on the live queue, read only: 42 of 748 waiting pictures would go last. Of 16 looser matches looked at side by side, 14 are the
  same picture or moment and two are another frame of the same scene.
- Unproven: a live run with it. The next one shows `copies_put_last`.
- Whether the switch goes back on is the owner's choice (docs/WORK_QUEUE.md item 20).

## 2026-12-25 (12:40): swear words taken out of old live stickers' search words

- With the owner's yes: `tools/sticker_words.py --status published --apply` corrected 26 live stickers. 24 lost words such as "wtf" (14), "pussy"
  (4) and "chutiya" (2) from their tags, two 18+ ones from their description (one is both), and `0064fb68` lost its misread channel stamp.
- Checked on live afterwards: 444 stickers as before, no caption, rating or other sticker changed, and the tool finds nothing more. The old
  words are in `backend/worker/out/sticker-words-20261225-050804.json` (this PC only).

## 2026-12-25 (12:00): everyday words read as swear words, and cleaner search words

- The word check folds repeated letters to catch disguises, and so read "chhod de yaar" (leave it) and "chot" (injury) as explicit, "pakki
  baat" (sure) as a slur and "chhuttiyan" (holidays) as a swear word. These exact spellings are now everyday words (`lexicon._HARMLESS`);
  "chod", "choot", "chutiyon", "behen chhod" and their disguises count as before. In 2,704 stored readings this changes one picture, which
  stays refused because it names a protected person. It matters for the captions and pictures to come.
- A sticker's tags are searched by everyone, and "pussy" went out as a tag of general cat stickers as late as last night. New stickers
  now lose explicit words and slurs from their tags, as they already lost gaali (`lexicon.public_words`), also when the reading came from
  outside the worker.
- `tools/sticker_words.py` does the same for old stickers: 25 live ones carry such a word in their tags or description. Nothing was changed
  on live (docs/WORK_QUEUE.md item 19).

## 2026-12-25 (11:30): search in Hindi letters, ready but not applied

- New migration `20261225000003_hindi_search.sql`: a search typed in Hindi letters also looks for the Hinglish spelling ("प्यार" for "pyaar"), for
  stickers and packs, on the website and in the app without a new version. **Not applied to the live database**: that needs the owner's yes
  (docs/WORK_QUEUE.md item 18).
- Tried on a local copy of the 444 live stickers: प्यार 53, गुस्सा 64, बिल्ली 50, गुड मॉर्निंग 19, the same as in Latin letters; today all find 0.
  Twenty searches in Latin letters gave the same answers in the same order as before. A search took 138 ms there instead of 119, one in
  Hindi letters 208.
- The spelling goes by rules plus about 60 listed words (`search_latin`). A word it spells differently from the stickers may still find few.
- `migrate.py` applies every waiting file, so this one goes live together with `20261225000001` and `20261225000002`.
- Found on the way: three general stickers carry a swear word as a search word (docs/WORK_QUEUE.md item 19).

## 2026-12-25 (10:30): the website searches like the app

- The website looked for the exact text typed, inside what it had loaded: "good morning" found nothing and "no" matched all 385 stickers. It
  now asks the platform (`search_stickers_v2`, `search_packs`), as the app does, best match first: 19 and 124. If that cannot be reached, the
  old text match is used. What a visitor types in the search box is therefore sent to our server, as in the app.
- Checked: a late answer never replaces a newer search, and a change of tab or 18+ never leaves the old results on screen (`site/smoke.py`;
  the new checks fail on the old page). Category names lose their underscore ("old movies").
- Open: a search typed in Hindi letters finds nothing anywhere, app included, because stickers are described in Latin letters.
  Also checked: every link on the site and all 444 live sticker files are fine, and the factory uses all of Groq's daily allowance.

## 2026-12-25 (09:40): the website asks for the age before 18+

- The 18+ switch turned on without a question, and a shared `?pack=` link opened an 18+ pack with the switch off. The contract says 18+ is
  shown only after the person says they are 18 or older. No 18+ pack was public yet; 59 18+ stickers were, behind the switch.
- Now the switch and a shared link both ask, in the app's words, and nothing 18+ is loaded before the yes. Someone who only used the old switch
  is asked once. A category that only 18+ stickers have is no longer listed for everyone. `site/smoke.py` checks all of it.
- Not checked: whether the app's own `stickerdock://pack/<id>` link asks too (mobile work is paused).

## 2026-12-25 (later that night): a short check for pictures that already have a reading, switched off

- New stage `confirm` (`pipeline/confirm.py`, `settings.metadata.confirm`, off): a waiting picture with a complete reading by Claude gets one
  short safety check by Gemini instead of a whole new reading by Groq. The questions are `analyze`'s own lines, the protected people
  included, which the outside readings never checked. The stricter answer wins; a missing answer is a doubt, and a doubt means the
  full reading. Photos of real children and users' own uploads are never sent.
- Read-only count on live: 872 for the short check, 215 full reading, 85 refused as they are. **Not run on the real model**: the key is only
  in GitHub's secrets. Turning it on is the owner's choice (docs/WORK_QUEUE.md item 11).
- docs/WORK_QUEUE.md item 0 is new: blocked pictures that wait for the owner's yes to be deleted.

## 2026-12-25 (night): anyone can report on the website, and what a reading really costs

- **Website:** nobody could report anything there. A pack's Report link only said "use the app", and a sticker had none, so a person who found
  their own photo needed the app first. Every sticker and pack has a Report button now, with the app's reasons and words and an optional note.
  It calls `report_content`, which was already public; no database change. `site/smoke.py` sends one that fails, one that works and one from
  inside a pack, on five screen sizes. No report was sent to the live system as a test.
- **Groq, corrected:** the "Groq's daily tokens" note below is wrong. Refused requests cost nothing: the ledger between two refusals falls by
  exactly 200,000 a day. Each answer costs what it reports plus about 2,048 for each picture, 8,700 for two. So about 46 pictures a day is
  the most this model reads, not 60, however often the worker runs. Groq's own pages: 2,048 a picture whatever its size, no caching for it.
- Live runs 398 to 402 and GitHub's tests are green; nothing new was published after 01:56 UTC, because of that limit.

## 2026-12-25 (evening): live stickers against their latest reading, website and admin faults

- **Safety:** 11 of 448 live stickers broke a safety rule under the reading stored now. The bulk tagging of 25 Dec wrote readings without
  comparing them with the stickers already out; only the `metadata` stage does that. New command `python -m stickerworker safety-check`
  reports them; `--hide ID...` hides only the ones named, and an admin can restore them.
- **Hidden after looking at them (done by Claude, not asked first):** `75546707` (a joke about twerking over a photo with children),
  `b59613c1` (Bart Simpson, 18+ innuendo), `0feb51d7` (cartoon with its genitals drawn), `bdbe881f` (cartoon with a bare bottom painted
  as an egg). None of them is a sticker the owner chose to keep. The other seven look like too strict a reading: docs/WORK_QUEUE.md item 14.
- **Admin:** a click on a field's title pressed the first button inside it: "Sites to search" lost pinterest, "Rating" set an 18+ sticker to
  General. Such a field is a named group now. No history of ratings is kept, so past slips cannot be listed; the check above found
  no live general sticker that this explains. Vitest skipped `.test.tsx` files; it runs them now (312 tests).
- **Website:** the header was cream on cream in dark mode; every sticker shows its source; stickers without words are named by their reaction;
  all stickers load, not only the newest 400. `site/smoke.py` checks contrast, credit and paging.
- **Live run 396, the first on the new code:** 13 stickers, no frame numbers as words; the four pictures stuck on
  `caption_safety_waiting` are used, and the caption check answered every time.
- That run stored one misread channel stamp ("STJLICKERS", `0064fb68`) as words. The stamp rule now knows its misspellings. The live
  sticker is unchanged: docs/WORK_QUEUE.md item 16.

## 2026-12-25 (later): a sticker's words are its own, and fewer wasted Mac builds

- **Found by looking at the 78 stickers published in 60 hours:** nine live stickers have "1 2 3 4 5 6" as their words. Those are the frame numbers `analyze`
  draws on a clip's grid; the model copied them. Eight more have only a Telegram channel's stamp ("STICKERS") for a caption.
- **Fixed for new pictures:** `analysis.without_frame_numbers` drops the whole row of numbers, and only when it is exactly as long as the
  grid; `textutil.printed_words` keeps stamps, @handles and links out of the public words (the reading keeps them for the credit check).
  The description no longer starts with "A numbered grid displaying six variations of".
- **Old stickers:** `backend/worker/tools/sticker_words.py` lists every change and writes only with `--apply`. **Applied to the 28
  live ones (owner, 25 Dec)**, checked after: nothing left to change. Old words: `backend/worker/out/sticker-words-20261225-014535.json`
  (not in Git). Hidden and rejected stickers were left.
- The crop box is asked to leave out app buttons on still pictures (two live ones show a mute icon and "Search image"). Unproven.
- **Release builds** start only for `app/`, `contracts/` or the workflow. Every worker change used to ask GitHub for a Mac and cancel the
  iPhone build already waiting for one.

## 2026-12-25 (morning): readings kept, Groq's allowance, storage

- **Readings:** `analyze` keeps a picture's `analysis.metadata` when it reads the picture again, and the stricter safety answer of the two
  wins (`ai/metadata.keep_second_opinion`). A reading marked `metadata.by` counts as a whole second opinion. Court-protected names
  in kept metadata are checked there too, because the metadata stage does not see the picture again.
- **Groq's daily tokens:** requests came 1 to 4 s after the reset Groq named and were turned away, 5 to 7 per 10 answers. Between two daily-limit
  messages the count adds up only if each of those counts in full (about 6,200 of 200,000). `RESET_MARGIN_S` waits 6 s more. Expected:
  about 60 pictures a day instead of 44, which is also `budgets.vision_per_day`. **Unproven until a day of live runs.**
- **Caption check switched off by mistake:** one waiting time for the whole Groq key let the picture model's daily limit stop the caption
  check and the ranking too, though Groq never refused them (0 of 40 calls in six days). `create` then held its pictures: 5 of 11 runs on
  24 Dec, `caption_safety_waiting`. Waiting is per model now (`KeySlot.cool`). Whole worker suite passes.
- **Storage:** 1.07 GB of files on a plan that includes 1 GB. HandNavigate's 1,471 pictures are stored twice (322 MB). `tools/collector_copies.py`
  in the worker counts them, and with `--apply` deletes the copies. **Not run with `--apply`: the owner decides.** HandNavigate now reads the copy
  in `sources` when its own is gone; the server needs that version first.
- **iPhone builds:** a second Java source when Temurin's site is down (it was, 25 Dec); the tests no longer run after a failed set-up.

## 2026-12-25 (02:15): every picture tagged and rated

- Owner: analyse, tag and rate every picture in Supabase. 2,335 were read by Claude, not by the worker's models: 1,585 never read before
  (1,014 of them the owner's uploads of 25 Dec) and 750 that lacked metadata. Users' own uploads (4) and taken-down pictures (2) were left out.
- Stored as the worker stores them (`analysis`, `analysis.metadata`, tags, `sticker_score`), marked `metadata.by = claude`. 273 stickers
  got more search words; `film-backfill --apply` filled 176 public ones. Nothing was published, hidden or deleted.
- 95 queued pictures that break a hard safety rule went to `rejected` (`last_error` `policy:...`). No other status changed.
- Real people were not named from their faces: `metadata.identity_checked = false` (1,261). The protected-people check still needs the worker.
- **Open:** the analyze stage reads a `screened` picture again and overwrites this reading.
- Backup, readings and the review list: `backend/worker/out/tagging-2026-12-25/` (not in Git).

## 2026-12-25 (night): one repository per service, made

- Owner: make the GitHub repositories, app, HandNavigate, backend and database apart, each knowing only itself. Six private ones:
  `stickerdock-app`, `-site`, `-admin`, `-database`, `-backend`, `-factory`; HandNavigate keeps its own. Copies on this PC:
  `D:\5. GitUploaded\stickerdock\`, each with a git-ignored `.env` holding only its own settings.
- **`STRUCTURE.md`** in each: what the service does, its folders, how work flows inside, settings, builds. `AGENTS.md` is now short: the rules for
  a specialist of that service.
- Guides no longer carry the whole project: contracts, `.gitignore` and rules are cut to the service, and a short skill per service explains
  what is behind its contract, read only when needed. Comments and documents that pointed into other services were reworded.
- The admin's README lost the database and factory internals. `split.py` lists mentions of files a repository does not have: none left.
- New repositories publish nothing until `LIVE` is `on`. **This one is still live: change things here until a service has switched over.**
- The backend's tests moved out of the database's and the admin's: `backend/supabase/functions/test/`, plain Node, nothing to install.
- The GPT editor reads `~/stickerdock-editor/.env` if it is there, otherwise the collector's as before. Nothing changed on the server.
- **Tested from the new folders:** app 412 shared and 57 Android tests and a debug build (contract test again after the last change); website: no
  console errors; admin 308 tests, style check, build; database 85 + 3; backend 31; factory: the whole suite, 3 skipped. No secret in any tracked file.
- **Next (owner):** the database change of step 1; which repositories become public; then switch one service at a time, the factory last.

## 2026-12-24 (20:00): one repository per service, prepared

- **Owner's wish:** one Git repository per service, so work on one does not need the whole project (docs/SERVICE_SPLIT_PLAN.md).
- **Public gap closed in code, not live:** migration `20261225000002_catalogue_only.sql`. The public key keeps the catalogue views and
  calls and loses the tables behind them. It must be applied before the plan is pushed: the plan describes the gap in a public repository.
- **Never put `security_barrier` on `discover_stickers` or `discover_packs`.** It made a search over 2,100 stickers take 25 seconds
  instead of 0.07. `public-access.test.mjs` now guards it.
- **Contracts** (`contracts/`): catalogue with sample rows, a person's account, intake, admin actions, shared rules. Each service has a test
  against its own. **Guides:** an `AGENTS.md` in each service folder.
- `migrate.py` moved from the factory to `backend/supabase/`: `python backend/supabase/migrate.py [--dry-run]`.
- `app/version-base.txt` is added to the version number, or phones would refuse updates from a new repository.
- `tools/split/split.py <folder>` makes the five repositories on this computer. It uploads nothing and never replaces a folder.
- **Next (owner):** OK the migration for the live project, then push; create the GitHub repositories; move the secrets.
  `python tools/discover_smoke.py` fails until the migration is live, and shows afterwards that it worked.

## 2026-12-24 (15:30): phones, tablets, sideways; permissions and privacy

- **Admin** (`styles.css`): one-row header on phones, sideways phones and upright tablets; pack rows fit the room they have; 40 px
  targets, 16 px fields (Safari zooms into smaller ones), notch and home bar; Grade shows picture and buttons side by side when
  sideways. The sideways rules must stay last in the file, or the base rules win.
- **Website:** two packs side by side on phones, covers shown whole, the search bar not sticky on a sideways phone, a readable "Get
  the app", and no Android download offered to an iPhone.
- **App:** `CreatorLayout.kt` (shared) puts the picture beside the controls when the screen is wider than tall. Android's create
  screens use it too: sideways, their picture was taller than the screen and "Done" in Touch up could not be reached. Page titles line up with the page
  on tablets; the theme choice says "Auto" (it was cut off at 320 dp).
- **Permissions:** Android 9 can save to the gallery (it asks for storage once; newer versions need nothing). No other permission was
  missing: notifications are asked when first needed, and the iPhone asks only to add photos.
- **Privacy:** the policy, terms, Play Store notes and `PrivacyInfo.xcprivacy` said no accounts and nothing collected. That stopped being true with
  submissions, sync and backup; they now say what is sent, and when. **The owner should read `site/privacy.html` before it goes public.**
- **Next:** push (retries the iPhone builds), then a look on the S24 sideways and on an iPhone.

## 2026-12-24 (14:30): the sticker maker's screen test is on

- Found why `CreatorScreensTest` never ended: with the clock driven by hand, `performScrollTo` loops until memory runs out. Use
  the test's own `show(...)` in tests that set `mainClock.autoAdvance = false`.
- **Next:** `ios.yml` on GitHub (no Mac was free for eaee2df), then a check on an iPhone.

## 2026-12-24 (13:15): iPhone can submit stickers

- The dialog moved from the Android app to `shared/.../creator/CreatorPanel.kt`. Each phone gives it a `CreatorPhone`: how a WebP
  is picked and where the creator is kept. Android's stored creator stays valid.
- On iPhone the dialog closes while the Files picker is open and comes back after it, because it is not known which of the two iOS
  shows in front. The sign-in is kept in a file that is left out of backups.
- `docs/IOS.md` brought up to date. **Next:** a check on an iPhone.

## 2026-12-24 (12:30): review of the merged batch, and iPhone brought up to it

- **Safety, worker:** (1) a moving sticker could use frames from after the first 3 s, which the safety reading had not seen. The
  reading now looks at the very frames the sticker is made of (`analysis.sticker_frames`); clips read before that keep to 3 s.
  (2) `remake` could publish a sticker again that was taken down while it worked. It now looks again before and after publishing.
- **Worker, smaller:** a remake that is refused is not tried every run (`quality_signals.remake_refused`; name it to try again);
  a wordless sticker takes the place only of one in its own lane; "not a sticker" refusals don't count with that rule off.
- **App:** a crafted WebM can't exhaust the stack; like counts are asked for again after a failed request; a pack brought in again
  after a rating change gets no twin, and nothing general goes into a pack that became 18+; WhatsApp is told of a pack after it is saved; a turned phone lets its old window go; an
  old "Stopped" ZIP no longer hides a paused folder import.
- **iPhone:** moving stickers play in the app; `.tgs` and `.was` files come in as stickers; a ZIP opened again completes its own
  pack, shows "x of y", can be stopped and says what was left out; Telegram links in long texts are found; errors reach the log.
- `ArchivePlan` and `StickerFileTypes` are shared by both phones now. `skiaMain` holds code for iPhone that the PC can test.
- **Left out on iPhone:** WebM video stickers (counted and explained), and web links from the share sheet.
- `ios.yml`, the worker tests and the Android build passed on GitHub (39e8e6e).

## 2026-12-24 (05:00): the Wikimedia search stops when it is told "busy"

- The worker's own search for clips (Wikimedia Commons) failed on all 14 runs looked at, 22 and 23 Dec. Asked by hand,
  Commons answers "cirrussearch-too-busy-error": its search is overloaded, ours is not broken. It answered one of six tries.
- The run summary now names the provider's reason, and after the first "busy" Commons is left alone for that run, stills
  and clips alike (`source_search.SourceBusy`). Before, each run asked up to 8 more times.
- Those requests carried the owner's GitHub address in the User-Agent. Now they carry only the app's name.

## 2026-12-24 (03:50): every general sticker looked over; two small fixes

- All 342 public general stickers were looked at as contact sheets (one frame each). No player controls or black bars seen.
- One line of ours joked about beef ("Jab baraat mein beef ho"). It is live again without words, the old one is hidden, and
  the caption check now refuses such words (`captions.FAITH_WORDS`, only for our own lines).
- The scheduled worker remakes old cut-outs that need no words (`remake --cutouts`), because only it has rembg. Three wait.
- The two pictures that failed as a pair are back in the queue.
- S24: opening a ZIP that was already imported adds nothing: "0 added, 34 already in library", and no extra pack. It is too
  quick to press Stop, so the "Stopped" message is still unseen on a phone.
- Dark mode seen on the S24: Home, Discover, quick look, Mine and Profile. All readable. The phone is back on Light.
- With 18+ on, the same picture stood twice side by side in Discover, once with an 18+ line. The two had equal ranks. The
  second sticker of a picture now ranks 4 lower (`rank.SECOND_LOSS`), and the 22 live ones were lowered too.
- For the owner: see WORK_QUEUE.md, "Needs the owner", 8 and 9.

## 2026-12-24 (02:30): the owner's Telegram packs go up; admin and reading fixes

- The owner's Chrome holds 47 Telegram packs. 18 were saved in their original format; 250 stickers in 18 packs were picked by
  eye and uploaded on the live `/upload` page, each with its source. They wait for the safety reading (40 a day).
- Left out: real children who are strangers, private people and couples, nudity and sex, gaali on real people, and
  Persian or Arabic lines. Packs that are only that were not downloaded.
- `settings.owner_packs`: on, 40 readings a day. The reading runs on GitHub, because this PC has no tesseract.
- Two pictures failed three times as a pair because the AI answered for one of them. They are now read one by one.
- Admin on live, every page opened: Collect's table scrolled the whole page, short pages stretched the header. Fixed.
- UX study: docs/research/ux-study-2026-12-24.md. From it: Discover is a wall of stickers (`DiscoverWall.kt`), Home opens
  with big moving stickers and your own faces for the moods (`HomeParts.kt`, `LiveSticker.kt`). Changed on purpose: holding a
  sticker on Discover's wall opens a quick look instead of sharing at once, and Home no longer shows nine on the first screen.
- Known: 6 of the 335 general stickers are a plain and a captioned version of one picture; two such pairs stand side by side.

## 2026-12-24 (late night): the worker finds copies, printed checkerboards and marks by itself (code only)

- Copies: a crop or another size of a picture we have is a duplicate (`pipeline/twins.py`), and so is a picture that was
  read and refused before. A finished sticker equal to a live one, picture and words, is not published. New words on the
  same picture still are. `stickerworker twins` lists live copies, read only. Run on live: 6 extra copies among 392 stickers, mostly
  a plain and a captioned version of one clip.
- A checkerboard printed into a still is made transparent; a clip with one, or one that cannot be lifted, is kept back.
- Marks: a web address or @handle is never removed. Such a picture is read later, ranks 4 points lower and gives way to
  a clean copy. Only a hosting site's address alone in a plain bar is cut (`imaging/stamps.py`).
- Readings: takedowns, unusable clips and pages of words end before the paid call, and requests are filled up.
- Checked on synthetic pictures (`tests/test_twins.py`) and on 255 collected pictures on this PC (deduplication.md). Not
  run on live, and tesseract is missing here, so the reading of marks was only tested with stand-ins.
- Next: three pictures per request: MODELS_AND_SOURCING.md, section 0.

## 2026-12-24 (night) — reactions without words, clean clips, swipe in Discover, easier admin

- Owner: some pictures are a reaction and need no text; judge it by the memes in Sticker.ly; some clips show a video
  player; Discover like Instagram; check on live and on the phone, not on localhost.
- Studied Sticker.ly on the S24 ("hindi memes" and two packs). "Hindi Movies Memes" (65.8K downloads): film stills with
  the film's own line, 2-6 words. "Toofan Exp" (2K in two weeks): faces, most cut out, no words. Not invented jokes.
- Worker: `pipeline/words.py` decides words or none, `imaging/player.py` finds a player's buttons, one crop per clip,
  `remake` replaces live stickers. The caption writer quotes the real line of a known scene. "gand", "lode" are 18+ only;
  Shin-chan, Nobita and other cartoon children count as children.
- Live: migrations 20261224000001-5 applied; 48 stickers remade (42 without words, 4 bars, 2 player controls), the old
  ones hidden as `replaced:*`. 12 more hidden after looking at all 332 stills: 4 `safety:*`, 1 `bad_crop`, 7 `duplicate`.
  `2df2636c` moved to 18+, as the owner decided on 10 Dec.
- App: a sticker's page swipes on to the next (on the S24, build 20261231). Fixed: a caption's outline reached into
  WhatsApp's margin, pack history could lose its order. Admin: one Menu on phones, a Words filter, plainer words (live).
- Next: `remake` for captioned cut-outs on a machine with rembg; Telegram pack links; Sticker.ly-to-app import check.

## 2026-12-24: Telegram packs by link (code only, switched off)

- Owner: paste a Telegram sticker link and the pack downloads into the app. Function `telegram-pack`, migration
  `20261225000001` and the app side are written; how it works is in ARCHITECTURE.md, "Telegram packs".
- Nothing is deployed, the migration is not applied and there is no bot yet. Until then the app says "Telegram import
  isn't switched on yet." Steps for the owner: `backend/supabase/functions/telegram-pack/README.md`.
- Next: a real pack of each kind on the phone. See-through video stickers are left out for now (STATUS.md).

## 2026-12-23 (evening) — iPhone parity + new features, built in parallel, code-only

- Owner: un-pause iPhone and build a batch of features, "no testing still through just keep update it code wise ... use
  multiple sub agents". Then: "ignore the testing part in localhost ... no localhost test everything in prod test or
  app test". So: finish + compile only; device/live checks come later.
- Ten subagents on one shared checkout, coordinated by the lead: iPhone host, iPhone sticker maker, iPhone
  keyboard/share, likes sync + cloud backup + pack history, rankings/suggestions/twins, smoother animations, owner
  uploads, movie details/packs, AI art, masked gaali. All ten reported done.
- Lead's own edits: stripped gaali from public captions/tags/pack names/film fields and owner-intake caption
  (`without_gaali`); extended shared-item inbox wait from 10 min to 1 day (iPhone); `is_submitted` now accepts the
  `owner` collector so a re-analysed owner upload is not re-rendered.
- Verified: combined `:shared:compileKotlinJvm` + `:androidApp:compileDebugKotlin` + `:shared:compileKotlinIosArm64`
  BUILD SUCCESSFUL; worker suite 1276 passed / 6 skipped / 0 failed after the gaali edits; ruff clean. NOT verified:
  any device/simulator run, any Swift compile, any migration applied, any CI run. Nothing committed, pushed or live.
- New migrations 20261224000001–000005 (likes, cloud backup, rankings, owner packs, film). All read as additive.
  Off-by-default: cloud backup, AI restyle, trending AI, owner packs, film packs, sync.
- Next: connect the S24 and install a build to check over USB; get the `.env` for the live Supabase; decide the push.
  Open owner choices are listed in STATUS.md and TODO.md. Known push risk: `app.yml` jvmTest has two never-run creator
  tests and one `@Ignore`d screen test.

## 2026-12-23 (early morning) — new Home and Discover, better stickers, creator remembered

- Owner asleep, asked for unattended work through the night with the phone connected.
- App: Home sends your own stickers, Discover finds new ones; the two no longer look alike. Back in "All packs" or a
  search now stays in Discover (it left the app). The creator survives an app restart.
- Worker: no caption goes out without the safety judge's verdict; pictures fill more of the sticker; the score measures
  chat size; pictures whose words are too small to read are kept back (`sticker_fit.min_letters`, 0 turns it off).
- Groq 429s now log which limit was hit. It is the daily one: 198,761 of 200,000 tokens (docs/MODELS_AND_SOURCING.md).
- App: "Your stickers" for creators; pack downloads run in the app's scope (`LocalAppScope`).
- App: tabs at the left when the phone is sideways. Admin: Settings > What makes a good sticker.
- CI: the App job for 4fb848a failed after 26 s, before any test; the same code passed here and in the next push.
- Not reachable from this PC: Railway (login expired) and the VPS (its SSH key is not here).

## 2026-12-23 (before dawn) — easier admin, a models plan, and a safety gap closed

- Admin: Overview says what needs the owner, Sources shows user uploads and waiting pictures, and a new Grade page
  takes one sticker at a time. Built by an agent, reviewed and tried in the demo admin at desktop and phone width.
- Which model does which job, and where pictures come from: [MODELS_AND_SOURCING.md](MODELS_AND_SOURCING.md). The limit
  on reading pictures is Groq's rate limit, not how often the worker runs.
- Safety: the metadata stage tightened a picture's reading after its sticker was public, and nothing acted on it. It
  now hides such a sticker (`hidden_reason` `safety:<rule>`); an admin can restore it. User uploads are left out of
  that stage. Live: 12 hidden by hand and 1 by the new check, 1 moved to 18+ (STATUS.md).
- Gemini is often rate limited and Cloudflare answers 403 (its token needs the Workers AI permission), so the metadata
  stage often stops early.

## 2026-12-23 (late night) — upload intake on a schedule, Gmail sender built

- Every full worker run now takes in up to 10 user uploads before its stages (owner: "Yes, automate it"). A failed
  intake never stops the run.
- Sign-in codes through the owner's Gmail, without a password: [GMAIL_SENDER.md](GMAIL_SENDER.md). Database hook, Google
  script and setup tool are built and tested together on PGlite; Google and pg_net are stand-ins there. **Live since
  23 Dec, 03:19 IST:** migration `20261223000004` applied, script deployed in the owner's account, hook on.
- The admin sign-in page takes codes of 6 to 10 digits.
- User uploads now go before collected pictures (`collector_bonus.creator` 5.0) and are published as submitted: no
  caption, cut-out, motion variant or second outline. Two users' stickers went from the phone to Discover (STATUS.md).

## 2026-12-23 (night) — anonymous creator uploads (proven live with two users)

- The email sign-in for "Submit a sticker" cannot work as set up: Supabase's built-in sender allows 2 emails an hour
  and its standard email holds a link, while the app asks for a code. The link opens the admin site.
- Custom SMTP through Gmail was tried and turned off again: Gmail refused the saved app password (535). The built-in
  sender and its standard templates are back.
- The app now submits as an anonymous creator by default (TODO 16): Continue, no email. Email stays as an option.
  "New creator" switches account; "Submit another" keeps it. Tokens stay in memory, so a restart is a new creator.
  `CreatorClientTest` (7), full `:shared:jvmTest` and `:androidApp:testDebugUnitTest` pass; on the S24.
- "Allow anonymous sign-ins" is on (owner's yes). Two creators uploaded from the S24; see STATUS.md.
- The two test cards were set to `rejected` after intake so no run can publish them. Test files removed from the phone.
- Next: consider a CAPTCHA (5 uploads a day is per account, and accounts
  are free to make).

## 2026-12-23 (later) — grades, cut-out switch, Sent tile, phone install

- Owner connected the phone and asked to keep going through the TODO and push. Done and verified in
  [STATUS.md](STATUS.md): owner grades in the admin (TODO 20 F), the cut-out switch (TODO 20 B, off), Profile's
  Sent tile (TODO 11), the Dual Messenger self-setup committed, and qa build `20261223` installed on the S24.
- Live database: `migrate --dry-run` lists only `20261223000001`–`3` as pending. Applied after the owner's go
  ("Apply them"): 1,556 intake records backfilled, and the anon key reads none of the new tables.
- Read-only `theme-gaps` on live (a 12-reaction pilot theme): 401 published stickers; memes already cover 10 of 12
  still reactions, reactions 6, funny 7, baby 2; nothing is `analyzed` and waiting, so gap-first making has nothing
  to pick from until new sources are analysed.
- Next: deploy the admin so the live admin uses the new tables; look at cut-out samples from a worker run, then turn the switch on; grade 20 good
  and 20 bad to give the judge examples.

## 2026-12-23 — catalog records, gap-first making, creator pack review

- Owner asked to work through the 20 Dec priorities (sourcing and catalog, focused maker runs, accounts and uploads,
  Sticker.ly). Done, and verified in [STATUS.md](STATUS.md):
  - exact Region / Reaction / Subject / Content-label filters
  - intake records written by a trigger for every source, with a backfill
  - saved views
  - content labels kept out of every caption prompt, and a child in the metadata subject treated as a minor
  - a read-only `stickerworker theme-gaps` preview and an opt-in gap-first create mode
  - admin review that turns a creator's proposal into a draft pack
- Not applied live: migrations `20261223000001` and `20261223000002`, and the worker and admin deploys.
- Not done:
  - running `theme-gaps` on the live catalog and the adult reviewers' scoring (needs the owner's go to read live
    and a reviewer group)
  - setting up the StickerDock editorial account (a live Auth user: owner step)
  - testing against a staging project (none exists)
  - Sticker.ly link import: TODO 4 waits on the owner's call on Sticker.ly's terms. The public page has only 9
    preview stickers, so a link alone cannot bring a whole pack. TODO 17 waits for the phone with the owner present.
- The Dual Messenger self-setup files from 13 Dec were committed later the same day (fc45e8c); the work stays paused.

## 2026-12-20 — archive imports, source collections, format focus and creator intake

- The Android archive importer preserves named packs across nested folders and keeps genuine 96 px stickers.
  A Sticker.ly link or a few saved WhatsApp chat stickers still does not provide an entire pack archive.
- The admin source list now supports exact collection topics, categories and text presence over the indexed catalog.
- Scheduled creation can focus on stills or moving sources as well as a topic. New animated renders cap at 500 KB,
  and composed packs exclude oversized members. Real-catalog benchmark and automated gap filling remain open.
- Trusted creator intake re-encodes static WebPs and sends eligible submissions through the existing source
  pipeline. Creators can submit private pack proposals from their published stickers. Promotion requires a later
  review flow. No live data or release changed. iPhone and second-WhatsApp work remain paused.

## 2026-12-20 — focused creation, source catalog and creator submissions

- Focused create runs can use an exact intake topic and process the highest pre-screen matches first. GPT receives
  a more specific caption brief centered on the visible reaction and when someone would use it in chat.
- The admin Sources page exposes more filters and analysis detail. A migration extends the catalog index with
  existing provenance, language, topic, and reply metadata.
- Added the local schema for pseudonymous creator profiles, private sticker submissions and editorial attribution.
  Still needed are client sign-up, verified submission intake and pack uploads.
- Sticker.ly remains a pack reference. For assets the owner has rights to use, the current import path takes
  user-selected archives or files. Full-pack import from Sticker.ly links remains open.

## 2026-12-20 — catalog-first reaction pack pilot

- Compose can fill an opt-in theme's ordered reaction slots from published stickers in its category and report gaps
  by format. The pilot instructions and quality rubric are in [the reaction-pack pilot](REACTION_PACK_PILOT.md).
- Next: preview the real catalog, generate only uncovered reactions, and score the outputs with consenting adult
  reviewers. On the phone, record the owner's pack-add result for Dual Messenger separately.

## 2026-12-11 — sticker navigation, reply shortcuts and local Likes

- TODO 27: separate sticker pages for related stickers, with Back through the pages and a direct Back to Discover action.
- TODO 28: permanent Reply to a chat shortcut under Home search, the same action in `+`, and an Android share target for text and screenshots.
- TODO 25: the existing favourites become hearts, with a Liked filter in Mine for them and for bookmarked Discover IDs. Discover Save still puts a copy in the library. The Profile redesign is tracked in TODO 26.
- Verification is recorded in [STATUS.md](STATUS.md).

## 2026-12-11 — everything confirmed in main; handoff refreshed; TODO 25–28

- **Owner:** closing this chat and project; wants all code and context in main so a new session can pick up from
  the repo alone. New requests: likes with a Liked section on the profile; the WhatsApp tab replaced by a
  Sticker.ly-style profile page (make and edit packs, liked stickers); bug: a sticker opened from another
  sticker's page starts scrolled down; bug: the reply finder (chat reply, screenshot, text) cannot be found.
- **Checked:** `git fetch`; every branch is merged into `origin/main` (`c8842b4`); `git cherry` and a line diff show
  the two unmerged branches hold only copies of `2c39568` and `53526e4`; the main checkout and all four worktrees
  had no uncommitted changes. Local `main` was 13 behind and was fast-forwarded.
- **Done (docs only):** TODO 25–28 written with the owner's words, where each lives in the code and a likely cause
  for the two bugs (read from the code, not run); AI_HANDOFF.md has an 11 Dec "start here" section (state, paths,
  owner preferences, PC facts carried over from the session notes).
- **Next:** TODO 27 and 28 are small app fixes (Root.kt sticker navigation; a lasting door to FindReplyScreen); 25
  and 26 need the owner's answers in TODO first. Old branches can be deleted.

## 2026-12-10 (19:00 IST) — Gemini metadata live and verified

- **Done:** turned the metadata stage on (per_day 20, backfill); fixed the model id (2.5-flash-lite 404 → the
  flash-lite-latest alias) and a store-parity crash (set_sticker_tags added to both stores + a guard test). Verified
  live: pictures enriched with Hinglish/English search words, their stickers re-tagged, safety second opinion stored.
- **Next:** let the 30-min schedule keep backfilling (~20/day, capped), watch the free-tier 503 rate; then Cloudflare
  steps 2-3 (metadata fallback, FLUX sticker art — secrets are in); later have create read analysis.metadata so new
  stickers inherit the richer tags at creation.

## 2026-12-10 (19:30 IST) — picture metadata via Gemini; admin GPT badge

- **Done:** admin marks who wrote a caption (`quality_signals.caption_by`), a "GPT caption" badge and a "Caption by"
  filter, the 11 samples backfilled to `gpt` (`e498acd`, deployed). Built the Gemini metadata path (TODO 24 step 1):
  client, `metadata` stage + CLI, settings switch (off), Env keys, store queries, 21 tests. Wrote
  docs/AI_SERVICES_SETUP.md — the owner's key setup for all three services.
- **Verified:** worker 799 passed / 6 skipped, ruff clean; admin 267 tests, tsc + oxlint clean (earlier).
- **Next:** owner makes the `GEMINI_API_KEY` secret; then turn `settings.metadata.enabled` on small, run once, show
  the search words in the admin, watch day-one free usage. Later: Cloudflare (steps 2–3), create reads
  `analysis.metadata`, backfill live Discover stickers.

## 2026-12-10 (17:30 IST) — GPT captions on; model per task; free AI research

- **Done:** GPT captions on live; per-task Codex model and effort (`editor.models`); trends in every caption sheet;
  free-AI research (Cloudflare, NVIDIA, Gemini). TODO 21 cherry-picked to main earlier (`2c39568`).
- **Verified:** see STATUS.
- **Next:** watch the first create run ask GPT and the next one publish GPT-captioned stickers; read tonight's
  review (Terra).

## 2026-12-10 (to 16:30 IST) — the GPT editor on the VPS; strong gaali 18+ only

- **Owner:** GPT via the CLI on the VPS for trends, captions and a daily review sheet; signed Codex in on the VPS
  themself (device code). Keeps `2df2636c` and `00060795`; strong gaali is 18+ content.
- **Done (branch `claude/gpt-editor`):** `lexicon.GAALI` and the profanity flag; `stickerworker/editor/` (Codex
  runner, sheets, trends, review, captions, mailbox); `editor.captions` setting (off) and the create stage's
  hand-off; `python -m stickerworker editor <task>`; `tools/gpt-editor/` (run.sh, units, install.sh) installed on
  the VPS; docs/GPT_EDITOR.md.
- **Found:** Codex's read-only sandbox still let the model read files (shell, then a config MCP server); the full
  lockdown stops it. Codex's web search needs its code runner, so trends read Google News India instead.
- **Verified:** see STATUS (lockdown on the VPS, a real trends run read back, a review dry run, tests).
- **Next:** read the first 23:30 review; the owner decides on `editor.captions = "gpt"` and on whether the 18+
  writers may use gaali themselves; merge the branch so the gaali rule reaches the worker.

## 2026-12-10 (12:27 IST) — the 70 live non-stickers hidden

- **Owner:** "Yes, hide them".
- **Done:** 70 published stickers set to `hidden` with `hidden_reason = 'not_a_sticker:<why>'` on live (one
  transaction); Discover 177 → 107, the 4 public packs stay public. Admin: "Hidden" filter and the reason on each
  hidden sticker. Nothing deleted; Restore in the admin brings any of them back.
- **Verified:** read back from the tables and the Discover views; admin 266 tests, tsc, oxlint.
- **Next:** the next worker run (compose prunes the 70 from their packs; the check applies to new pictures; the
  first stickers from the reaction-face topics). Then (B) cut-out with a white outline by default.

## 2026-12-10 (to 12:05 IST) — only stickers publish; the sticker judge; reaction-face topics

- **Owner:** from TODO 20's plan: stop publishing what is not a sticker, check at chat size, collect better
  pictures, and the AI judge on a cheaper model (GLM, Kimi, Google). Asked why we keep rules Sticker.ly lacks.
- **Done:** `pipeline/stickerfit.py` (the check, on by default), `ai/sticker_judge.py` + `imaging/chatsize.py` +
  the gate (the judge, needs `JUDGE_API_KEY`), `harvest.stock` off, admin reason words, worker.yml passes the judge
  secret and variables. HandNavigate migration 007: seven reaction-face topics, on live and on the VM.
- **Found:** the free check keeps back 70 of 177 live stickers but only 19 of the newest 48; a pixel measure of
  what survives at 140 px does not tell good from bad, so the judge is the chat-size check. Cheaper models:
  docs/research/cheap-vision-models.md (Gemini Flash-Lite with a free tier, Z.ai's free GLM-4.6V-Flash).
- **Verified:** worker 749 passed, 6 skipped; ruff clean; admin reasons test; CI passed on `63545cb`. All seven
  topics verified on the VM by 12:13 IST (123 pictures, mostly single faces and characters without words).
- **Not verified:** the judge on a real model; the first live run.
- **Next:** the owner adds `JUDGE_API_KEY` (TODO 20 has the steps); then read the first run's verdicts against the
  stickers and tune the prompt. Then (B) cut-out with a white outline by default, and grading in the admin.

## 2026-12-10 (02:18–02:50 IST) — a real MP4 in the tests; cut-outs explained

- **Done:** a Pinterest-shaped MP4 through every worker stage in a test, ffmpeg in the CI test job (`c0c0a64`).
- **Found:** no cut-out yet because the model now rarely asks for one (memes carry words); the iOS release job
  of run 46 got no macOS runner from GitHub; this PC has ffmpeg 9.0.1.
- **Next:** the next worker run: the GIFs first, the 33 MP4s imported and screened, the first moving stickers.

## 2026-12-10 (01:55–02:20 IST) — moving clips first in the vision queue

- **Done:** prescreen's motion bonus (`b9fd98c`); the 15 waiting GIFs given it on live, 12 now lead the queue.
- **Next:** the next worker run should analyse those GIFs first, import and screen the MP4s, and make the first
  moving stickers from Pinterest; check them on the S24.

## 2026-12-10 (01:33–01:55 IST) — the 18+ edge comes from the pictures

- **Tried:** a separate writer call for adult lines; no edgier (STATUS). Real people get savage and dark only, so
  the 18+ lane's edge depends on cartoons, templates and the 18+ topics.
- **Seen:** the judge's 413 retry works in a real call.
- **Corrected (memory):** the VM SSH key of 9 Dec is not on this PC; VM steps stay the owner's from here.
- **Next:** the next worker run: MP4 and 18+ topic imports, the first cut-out, no unjudged captions.

## 2026-12-10 (00:50–01:05 IST) — the hold hint, the schedule's real rhythm

- **Done:** the tap-and-hold hint shows until the first hold-to-share (`a40b2b7`); built with the feed settings and
  installed on the S24 (Discover loads, the hint shows).
- **Corrected:** an 11-hour gap between scheduled worker runs is this repository's usual rhythm, not a stall.
- **Next:** the next scheduled run (imports the MP4s and the 18+ GIF topics); the browser pane signed in to GitHub
  would allow runs by hand.

## 2026-12-09/10 (23:47–00:30 IST) — the phone again, *wink* captions, no scheduled runs

- **Done:** pulled `ae282be` (another session's work of 9 Dec, 11:20–18:51). Built and installed the QA app on the
  S24; Home and Discover load. A caption with an action in asterisks is dropped (`1d48014`).
- **Mistake, fixed:** the first local build had no Discover feed (no `-PdiscoverUrl`/`-PdiscoverAnonKey`), and it
  replaced a working build for 12 minutes. A local QA build always passes both, read from `.env`.
- **Found:** no scheduled worker run since 13:53 IST on 9 Dec. The browser pane is signed out of GitHub, so no run
  by hand either.
- **Next:** a worker run (by hand once GitHub is signed in, or the schedule): the library stage imports the MP4s and
  the 18+ GIF topics, prescreen reads them with ffmpeg, analysis spends the day's 60. Then the first moving stickers
  from Pinterest, and the 18+ GIF lane, on the phone.

## 2026-12-09 (13:20–14:10 IST) — a stranger's child is never a sticker unchanged, clip or still; 18+ clips

- **Owner (9 Dec, on the 18+ lane):** wants 18+ humour and adult text in video stickers as well as image stickers;
  the app is for adults. That is the 18+ lane of CONTENT_POLICY, which already reached clips: a clip gets an 18+
  caption the same way a still does (`test_a_clip_gets_an_18plus_variant_when_the_share_picks_its_source`). The
  hard rules stay: no nudity or sex acts, no sexual joke on a real person, nothing 18+ near a child. The owner also
  said "fix clips first", so the clip gap below was fixed before the push.
- **Done (worker):**
  - `plan_recipes`: a private child's clip whose only text is a watermark (a TikTok @handle) is kept as
    `private_child_photo`, like the still. A clip with text is never captioned over, so it went out unchanged.
  - `create._clip`: a private child's clip without text goes out only with our caption on it; no uncaptioned
    variant.
  - `create._statics`: the same for a still the model asked a caption for. When no caption fitted, the "reaction
    works without text" fallback published the child's photo unchanged (or as a bare cut-out). Found while fixing
    the clip.
  - `create.process`: such a picture now waits for another try like a blank template
    (`private_child_without_caption`), and after 3 tries joins the kept child photos as `private_child_photo`.
  - `create.adult_topic`: the GIF or video form of an 18+ topic ("dirty jokes gifs") keeps its stickers in the 18+
    lane like the still topic. HandNavigate has no 18+ GIF topic yet; its three 18+ topics are still topics.
- **Verified:** 8 new tests (`test_recipes.py`, `test_create.py`, `test_taste.py`), all failing on the old code
  (run against a copy of `HEAD`'s package). Worker `pytest` 704 passed, 5 skipped (the same five as before);
  ruff clean. A first full run stalled with no CPU use for 10 minutes and was stopped; the rerun took 3 minutes.
- **Pushed (13:53 IST):** branch and `main` at `aba8ac0`; the CI test jobs on both passed.
- **Live (read-only, 18:38 IST):** the last worker run was at 13:52 IST, before the push: the library stage saw the
  33 MP4s and skipped them (old code), the 15 GIFs wait as `screened`, and analyze stopped on
  `vision_budget_exhausted` (today's 60 calls were spent). GitHub has fired no scheduled run since 07:53 UTC (the
  schedule fires 2 to 4 times a day, TODO 0). No published sticker from a moving source is flagged with a minor.
- **Next:** the first scheduled run after the push should list the 33 MP4s under `library.queued` and read them in
  prescreen with ffmpeg; analysis waits for the vision budget (resets at IST midnight).
- **Done (18:40–18:51 IST; owner: "yes add them"):** three 18+ GIF topics in HandNavigate (`c5062a1`, pushed;
  inserted into the live `collection_topics`, nothing else changed): `adult_humor_gifs`, `dark_humor_gifs`,
  `double_meaning_gifs`. All three verified on the VM with the earn script: 55 new rows, 16 GIFs, 18 MP4s and 21
  stills; the service is active. The worker reads each as an 18+ topic (`create.adult_topic`), so their stickers
  go to the 18+ lane once the next runs import and analyse them.

## 2026-12-09 (12:38–12:55 IST) — the library stage imports HandNavigate's videos

- **Done (`6360f69`, committed, not pushed):** `pipeline/library.py` passes videos as well as pictures. It let
  only `IMAGE_MIMES` through: an MP4 was downloaded, counted `skipped_unsupported` and left for the next run to try
  again. An MP4 is now queued as `video/mp4` at `<site>/<sha[:2]>/<sha>.mp4`. Every other check is as it was and
  covers videos too: the sha256 against HandNavigate's record, takedowns (file URL, page URL, hash), switched-off
  topics, the 10 MiB limit. WebM passes as well: HandNavigate sends none, but the `sources` bucket and every later
  stage take it exactly like MP4, as harvest and the folder intake already do.
- **Found:** HandNavigate keeps an MP4 up to 10 MiB, the same limit as the `sources` bucket, so its largest file
  fits. A sticker from a HandNavigate source, still or moving, credits the Pinterest search page, not the pin: the
  library stage never reads the pin id (`source_post_id`; the `library_pending` view does not list it). A clip
  skips the rule that parks a plain picture of a stranger's child: `plan_recipes` returns the clip recipe before
  that check, so such a clip whose only words are a watermark goes out as found (a still is parked). Every imported
  file is stored twice (HandNavigate's bucket and `sources`) and an MP4 may be 10 MiB; storage stood at 0.15 of the
  free plan's 1 GB before the videos came and was not measured since.
- **Verified:** worker `pytest` 693 passed, 5 skipped (three live-Pinterest tests, two that need ffmpeg); ruff
  clean. Seven new tests in `tests/test_library.py`; five of them fail on the old filter, the other two check
  what must stay as it was. Not run: real MP4 decoding (this PC and the worker's test job have no ffmpeg; the worker
  run installs it) and no live worker run, so the MP4s (33 in the entry below) still wait in HandNavigate's library.
- **Next:** push; the first worker run after it should list the MP4s under `library.queued`, read them in prescreen
  and make the first moving stickers from Pinterest. Each clip takes one of the day's 60 vision calls.
- **Owner:** park a clip of a stranger's child the way a still is parked, until the child questions of TODO 3 are
  answered? Credit the pin itself (the view needs the pin id: one small additive migration)?

## 2026-12-09 (11:50–12:40 IST) — HandNavigate brings GIFs and videos from Pinterest

- **Done (HandNavigate repo, `19e5fca` and merge `ae8f85d`, pushed; live on the VM):** on a GIF topic the collector
  reads each pin's kind from the search grid. A GIF pin brings its original GIF, a video pin the MP4 its own pin
  page lists (from `v1.pinimg.com`, at most 10 MB and 30 s), every other pin its still. One bad download is
  skipped and noted instead of ending the batch (that is what failed `movie_gifs`). `collected_images.mime_type`
  and the private bucket now allow `image/gif` and `video/mp4`; the pin id is stored as `source_post_id`.
- **Found:** GitHub's HandNavigate `main` held three commits from 6–7 Nov that neither this PC's checkout nor the
  VM had (largest rendition, GIF acceptance, topic seeds); merged with the new work. Their topic-seed migrations
  were not run or copied to the VM (the topics live in the database, and one seeds `funny_animals`).
- **Checked on the VM:** `movie_gifs` verified (8 GIF, 8 MP4, 4 stills; 19 new rows); `funny_gifs` 3 GIF, 13 MP4,
  4 stills (17 new); `reaction_gifs` on the merged code 5 GIF, 13 MP4, 2 stills (17 new). The library holds
  15 GIFs and 33 MP4s (all H.264). `handnavigate-browser.service` is active; replaced VM files have a `.bak`.
  HandNavigate tests: agent 55 pass (2 skipped), transfer 21 pass.
- **Next:** the worker's library stage imports the GIFs but skips the MP4s: `pipeline/library.py` passes only
  `IMAGE_MIMES` and counts the rest `skipped_unsupported`. Accepting `VIDEO_MIMES` there (the `sources` bucket and
  `probe` already take MP4) is a small change with a test; then check the first moving stickers of a worker run.

## 2026-12-09 (11:00–11:45 IST) — owner steps done: admin closed, sticker topics earned, cut-outs on

The owner signed in to GitHub, Supabase and Oracle in the app's browser and approved every pending operation.
- **Migrations:** all five new ones (4, 8 and 9 Dec) were already on live; checked object by object (STATUS).
- **Admin closed:** the owner's account is in `public.admins`, `close_admin.sql` applied, Supabase Auth's Site URL
  and redirect list fixed (they still pointed at `localhost:3000`), the admin no longer reads `VITE_OPEN_ADMIN`
  (`abee419`); smoke test green, an anonymous insert into `settings` refused.
- **Oracle VM:** SSH works from this PC with `~/.ssh/handnavigate_oracle_20261105`. The VM's `earn-topics.sh` still
  earns the four old photo topics (wildlife among them), so `tools/earn-sticker-topics.sh` earns the enabled,
  unverified topics from the database instead: 10 of 11 verified; `movie_gifs` failed (1 picture). The "GIF" topics
  bring JPEG stills: Pinterest's search shows still pins and their originals are JPEGs.
- **Cut-outs:** the worker job installs rembg with isnet-general-use (`981f5a6`); runs 170 and 172 (read-only)
  loaded the model, and after `a2d2bf4` (`REMBG_HOME`) the 160 MB model is in the Actions cache.
- **Next:** the next scheduled worker run imports the ~200 new pictures (18+ topics among them) and makes the first
  cut-outs; check both. Moving stickers from Pinterest need HandNavigate to fetch a pin's video (its repo). Leaked-
  password protection needs the Pro plan; left off (the admin uses no passwords).
- **Owner (still open, product calls not taken on the blanket approval):** weekly pack release; publish pictures
  scored 0 to 2; private adults' photos from the harvest; Pinterest child reaction pictures; Sticker.ly link import;
  the tame 18+ lines (fewer 18+ stickers or tame ones); item 16 (anonymous accounts and uploads).

## 2026-12-09 (10:00–10:25 IST) — the judge's room, three 18+ probes

- **Done:** the caption judge asks for 1500 tokens again and retries a 413 once with 1000 (`2f94766`), after a
  probe showed 1000 runs out on hard lines and another showed how Groq's 413 estimate works.
- **Tried:** three ways to edgier 18+ lines (ranker rule, writer examples, Qwen as writer); none helped (STATUS).
- **Next:** the next worker run: no `caption_judged: false`. 18+ lines: let a picture whose two adult lines the
  ranker finds tame skip its 18+ sticker, counted against the lane's daily share, or ask the owner which matters
  more, fewer 18+ stickers or tame ones.

## 2026-12-09 (08:59–09:30 IST) — first live run with ranked captions, the judge's tokens a minute

- **Done:** worker run #165 by hand after the VM's 09:00 batch: 13 stickers, all 4 captions picked by the ranker,
  the `uses` stage's first live run. The caption judge fits the safety model's 2000 tokens a minute and Groq
  pacing is per model (`05811ef`). Stickers record their caption form (`b9c37fe`) and the admin shows it
  (`b4a7486`).
- **Found:** the adult lines are tame ("Meeting ka agenda: / Sab ko kaam ka stress", "Relationship ka GPS: lost /
  Re-calculate karna padega"). In a probe of 6 recent pictures, those of real people allow only savage and dark
  styles and the writer falls back to mild office or relationship jokes; a prompt line saying a tame line is not
  adult did not help.
- **Next:** the next scheduled run: no `caption_judged: false`, and the mix in `caption_form`. Then the adult lines:
  have the ranker name tame adult lines and drop them (a picture keeps its general sticker), probed first.

## 2026-12-09 (07:50–08:26 IST) — caption lines ranked against each other, crutch words

- **Done:** after the safety judge the text model orders a picture's lines against each other and names weak ones;
  its order replaces the writer's fit score and the per-source lean follows its places (`b7b7d11`). The worker README
  describes the three caption forms and the ranking. Words recent captions lean on ("bhai" in a quarter of them)
  go to the writer as overused (`be267fd`).
- **Found:** in a read-only probe of six live pictures the ranker called 5 of 17 lines weak, both nonsense two-part
  jokes among them, and the pick changed on 3 of the 6. Top lines won 4 of 6; watch the mix on live. 3 of the 6
  pictures got a "Mummy" line from the writer. "Jab" opens most situation lines, so it never counts as a crutch.
- **Next:** the scheduled worker run (about 11:00 UTC): stickers with `caption_ranked`, the weak counts in its log,
  all three forms and the `uses` stage on live. Cut-out looks once the cut-out model is allowed.

## 2026-12-09 (07:00–07:50 IST) — caption forms, Commons clips by title, collage contrast

- **Done:** captions in three forms with a lean per source, prompt examples inside the craft gate and off "salary",
  copies of them dropped, top lines above clips (`f2564a1`); a Commons clip needs every search word in its title
  (`c6596a3`); the welcome collage's coral sticker reads at 6.6:1 (`8b337ed`).
- **Found:** the live writer never used top text or a setup (18 of 18 probe lines at the bottom; all 10 live captions
  since `b65c71c`). Its lines still read generic in places ("Good vibes only, bro", "Village vibes, boss!"), and its
  own fit score mostly follows the order it writes in, so it is a weak signal for picking the best line.
- **Next:** the next scheduled worker run: captions in all three forms and the first two-part jokes on live, and the
  `uses` stage. Then rank a picture's lines against each other (HUMOR, 2025: judge captions against others for the
  same picture) instead of trusting the writer's fit. Cut-out looks once the cut-out model is allowed.

## 2026-12-09 (06:20–06:55 IST) — admin rank and uses, watermarks, junk clips, the cut-out gap

- **Done:** the admin's sticker panel shows the rank and this week's uses (`c98eac8`), and the list sorts by rank
  (`1805cd3`); watermark-only text no longer
  counts as words in the rank (`86781d3`; 2 live ranks corrected after a dry run); a clip the model scores below 3 is
  kept, not published (`6da8c8a`).
- **Found:** TODO 7 was wrong about the four skipped clips: they are satellite storms, a dirt path and a graffiti
  time-lapse that Wikimedia matched to the harvest words "mind blown" and "cassette tape", so they stay parked. The
  live worker has never made a cut-out (no `rembg` on the runner; the AI asked for 61). No two-part joke on live yet.
- **Next:** the next scheduled worker run (GitHub fires it about twice a day; the last at 23:29 UTC on 8 Dec) should
  list a `uses` stage. Cut-out looks (backdrops and stamps, TODO 9) once the cut-out model is allowed. The harvest's
  video search matches single words ("blown"); search whole phrases or reaction words instead.
- **Owner:** allow the cut-out model on the runner (about 180 MB, Apache-2.0, downloaded once and cached)?

## 2026-12-09 (05:55–06:20 IST) — Trending counts, the three P3 screen items

- **Done:** Discover now counts saves, tray adds and shares without knowing who, and ranks by them
  (`20261209000003_discover_trending.sql` applied to live first, then `a78fc58` with the worker's `uses` stage and the
  app's counting). The review's three P3 items are fixed (`5f066d8`).
- **Verified:** PGlite 34; worker 654 passed; app 213 + 62; anonymous counting checked on live with the
  publishable key, then the test rows deleted; Settings on the S24.
- **Next:** the next worker run records a `uses` stage; the first real counts arrive once phones run this build
  (the QA build on the S24 has it). Then: points 4, 7, 11 and 14 (owner steps), a "Trending" sort once there are counts.
- **Owner:** the counting is anonymous (a daily hash, nothing kept past 30 days), but Play's data-safety form should
  say the app collects "app interactions" (not linked to a person) before a public release.

## 2026-12-09 (05:25–05:55 IST) — Discover rank, child label and watermark rules, CI flake

- **Done:** Discover's sticker order is a stored rank plus freshness: the migration went to live first, then `106a194`
  with the worker and app sides. The App workflow's red run on `9d82180` was a racy test (`10dcbd8`). The latest
  runs' output is checked: two child stickers taken back, and the worker now catches both cases (`1f200a8`).
- **Verified:** PGlite 33, worker 653 passed, app 212 + 62, the live order read back through PostgREST, Discover →
  Stickers on the S24.
- **Next:** CI on the push; the next worker run's stickers carry a `rank`; the small P3 items (repeated pack title,
  vault text, digest switch); points 4, 7, 11 and 14. A real Trending needs recorded adds and shares.
- **Owner:** the rank lifts political memes like any other: two "clock it" edits of the Prime Minister from the
  Pinterest collection now sit in the first screen of All (politics and celebrities are set to publish). Still open:
  harvest skips, Pinterest child reaction pictures, closing the open admin, leaked-password protection.

## 2026-12-09 (05:00–05:15 IST) — violet only for AI, All chip, Supabase advisors

- **App:** `32cd096` (Video / GIF tile and Tidy card neutral) and `9d82180` (All chip); both builds passed and the
  three changes were seen together on the S24 before pushing.
- **Child rule, checked on live data:** the pushed planner over the 43 queued analyses parks exactly 4; one is a
  toddler reaction picture from Pinterest, so TODO 3 asks the owner whether Pinterest ones should pass.
- **Supabase advisors:** read only; findings in STATUS. The only real exposure is the open-admin demo (owner step at
  the top of TODO). The `search_path` warnings were left: the five helpers are not SECURITY DEFINER, and a fixed
  `search_path` stops SQL functions from being inlined, which the search expressions may rely on.
- **Next:** Discover's order (a stored rank: migration, worker, view, app), then the small items (repeated pack
  title, vault text, digest switch) and points 4, 7, 11 and 14. After the next worker run: check that the 4 queued
  child photos are parked and that the draft packs lost the 5 rejected stickers.

## 2026-12-09 (04:25–05:00 IST) — Type chip, pack Select, run 152 checked, child-photo rule

- **App:** the Type chip (`eb7dc75`) and the pack page's Select (`14b1b26`), both checked on the S24 before pushing.
- **Run 152:** started by hand from GitHub after the pushes and read back with read-only scripts. 15 skipped
  pictures went out as found; 5 photos of strangers' children (4 new, 1 older) were set to rejected by hand with an
  undo note. The photos of private adults stay up: TODO 3 asks for skipped pictures to go out as found, so they are
  put to the owner instead.
- **Worker (`9b457f6`):** `policy.private_child_photo` and the planner's `private_child_photo` reason; the content
  policy lists the rule.
- **Next:** colours by meaning (the edit is drafted), Discover's first tab, then points 4, 7, 11 and 14. After the
  next worker run: check that the 4 queued child photos are parked and that the draft packs lost the 5 rejected
  stickers.

## 2026-12-09 (03:55–04:40 IST) — phone checks, screen review, politics field

- **Phone checks (TODO 5, 6, 8)** on the S24 with the QA build; the cut selection count was fixed in `21224cd` and
  seen whole on the phone after `a311044`.
- **Screen review (TODO 15):** Discover, Create, My stickers, a pack page and Settings, viewing only; findings with
  priorities in docs/research/ux-review-2026-12-09.md. Fixed the same night in `a311044` (badges, pack strips, violet
  contrast, 18+ chip colour). Sticker.ly's tour (stickerly-live-tour.md) backs both the small badge and a one-chip
  type filter.
- **Politics field (`d5d5415`):** found during the read-only live survey of political and religious stickers: the
  prompt asked for `politics`, but the strict schema did not list it, so it never arrived. The religious-dress
  sticker was taken out by hand (STATUS); the prompt already covers such jokes since `be17b03`.
- **Editor drafts (`d19b990`)** and **admin fixes (`99b6783`)**: see STATUS.
- **Next:** Discover's controls in two rows (a Type chip with All, Still and Moving; the edit is drafted), a visible
  Select on the pack page, then points 4, 7, 11 and 14. When the next worker run lands, check two-part captions,
  themes and that pack `3b8cf960` lost the rejected sticker.

## 2026-12-09 (03:25–03:55 IST) — weekly recap, two-part captions, scores 0 to 2 kept

- **Weekly recap (TODO 13):** two read-only queries (`usedSince`, `weekCounts`), `Library.week()`, the pure
  `WeeklyRecap` rule (a rolling week from the first Home visit, since the app has no date library; quiet weeks and
  weeks that ended while the app was closed show nothing) and the Home card after "On repeat". Verified with the
  full app build (STATUS). Pushed `e0a22da`.
- **Captions agent (TODO 9):** reviewed its diff (policy only gets stricter: the template name now feeds the
  protected-person and politics checks; the Supabase read uses columns that exist: `source_images.collected_at`,
  `stickers.quality` and `quality_score` are smallint), ran the suite and ruff here, updated the README's compose
  section to packs by theme. Pushed `b65c71c`.
- **Score guard (TODO 3):** the TODO promised that stills scored 0 to 2 stay stored, not published, but the planner
  still published them as found. Fixed and pushed `b252e2c`.
- **Next:** review and commit the admin bug-fix agent's change when it reports; check CI for `b252e2c`; then the
  phone checks (points 5, 6, 8, the collage and the recap) when the phone is free, and points 4, 7, 11, 14 and 15.

## 2026-12-09 (02:55–03:50 IST) — packs by theme, moving collage, admin README

- **Packs (TODO 1):** the live survey showed why no pack reached 12: a sticker with no situation opened a pack
  under its own free mood or topic word, so 65 stickers sat in 48 packs. `grouping.FEELINGS` folds mood words into
  ten feelings; the analysis topic now counts like tags; a sticker joins only its theme's pack (situation, else
  feeling, else category). A first version kept the old "shares a mood, topic, template or face" joins, and the dry
  run showed "Cricket Josh" filling with non-cricket stickers, so those joins went. "boss" left the office words
  (Hinglish captions use it for "bro"); savage moved to the feelings so a wise Yoda face is gyaan, not savage.
  Verified: 616 worker tests, ruff, and a dry run on live (STATUS). Pushed `9111773`; the next worker run applies it.
- **Collage (TODO 13)** and **admin README** (agent, reviewed here) pushed; see STATUS.
- **Seen on this PC:** `D:\5. GitUploaded\sticker` (the v1 repo AGENTS.md keeps as reference) is no longer on disk
  and not in the Recycle Bin; the parent folder changed at 02:51. Nothing in this project's sessions removed it.
  The worker venv still runs (its base Python is elsewhere); ruff now comes from the worker venv
  (`.venv/Scripts/python.exe -m ruff`).
- **Next:** the caption agent's worker change (two-part captions, references; TODO 9), then the score 0 to 2 guard
  in recipes.py, then the worker README's pack section.

## 2026-12-09 (02:25–02:50 IST) — push, live re-queue, first no-review run, a correction

- **Pushed** and the CI passed (STATUS). Ran `live_apply_no_review.py --apply`, then dispatched the worker with
  `chain` 4.
- **What went wrong:** run #145 published 18 non-stickers. The re-queue sent back every AI-skipped and every parked
  picture, and among them were HandNavigate's test collections of 6 to 8 Nov (travel board, architecture, wildlife,
  nature, digital art and food photography searches; an earlier pass had parked them as generic topics) and
  pictures the AI scored 0 to 2 of 10. With no review rounds they went straight to Discover.
- **Fixed on live:** cancelled follow-up run #146; `live_repark.py` (dry run, then `--apply`) set the 18 stickers to
  `rejected` with a note and parked 203 pictures again. Pictures scored 3 or more stay queued, as the owner asked.
- **Still to do:** a code guard so a picture the AI scores 0 to 2 is stored but not published (recipes.py; waits
  for the caption agent's change to the same files), and the owner's answer on that band (TODO 3). The 5 building
  packs left empty go when the pack step next runs or by hand.

## 2026-12-09 (00:40–02:20 IST) — the owner's 15 points: no review rounds, building packs, admin, gestures, multi-select, first run, logo

- **The owner's 15 points** are in `docs/TODO.md`: what was found, what we do, and where each stands. Work follows
  that file from now on.
- **Deployments reviewed (TODO 0):** GitHub Actions, Vercel, Railway, Supabase and the Oracle VM. The worker's
  30-minute schedule fires only 2 to 4 times a day, so a scheduled run that did work and leaves work waiting now
  starts a follow-up run itself, up to 4 in a row (`worker.yml` input `chain`, repository variable `WORKER_CHAIN`).
  The 4 to 7 Dec failures were the missing `stickers.topic` column (fixed 8 Dec). Oracle's trial ended 27 Nov; the
  VM is Always Free and keeps running, but Oracle may stop it after 7 idle days. HandNavigate on this PC talks to
  the v1 site, so nothing consumes the v2 `collection_queue` yet.
- **No review rounds (TODO 3):** the worker never drafts or holds (agent work, reviewed and re-run here); only the
  hard rules reject. Migration `20261209000001_three_reports_hide.sql` makes 3 distinct reporters the database's
  fallback, moves a stored 5 to 3 and hides anything already reported 3 times; applied to live (live already stored
  3 and had no reports).
- **Building packs (TODO 1):** `pipeline/packs.py` rewritten: best-fit grouping by meta info, public at 12, full at
  15, then Vol 2, optional weekly release, the namer asked once at first publish; no daily packs.
- **Captions (TODO 9):** create.py passes the writer's `place` to both layouts; a cut-out puts a setup line above the
  subject.
- **Admin (TODO 10):** Overview, Sources, Stickers, Packs (Active and Building), Collect, Reports, Trends, Settings;
  the review tabs, approve and reject, and Publishing mode are gone.
- **App (TODO 5, 8, 12, 13):** tap opens a sticker and a hold shares it everywhere; Mine → Stickers selects with a
  tap or by holding and dragging across the grid (it scrolls at the edges); Mine → Packs selects with Select or a
  hold, then merges packs into the first picked (it keeps its WhatsApp place) or deletes them (stickers stay); a
  pack page's sheet says Remove, not Delete. App text has no long dashes (`PlainAppTextTest`). First run: one page
  to pick moods and, optionally, 18+, with Skip. 18+ is a switch in every tab's top bar (on asks the age question,
  off is one tap). New logo **Stack** (launcher icon with a themed layer, in-app mark, site, admin, social image)
  and our own drawn icons in the Create and sticker sheets.
- **Home and WhatsApp (TODO 15, 6):** Find a reply and the WhatsApp card on Home close with an X (48 dp) and stay
  closed (Undo in the message); Settings → Appearance → **Home cards** brings them back. No app can remove a pack
  from WhatsApp (WhatsApp offers no call for it), so the WhatsApp tab now shows the three steps to remove one in
  WhatsApp itself, for packs from any app. The mood chips on Home and in Discover are bigger (44 dp, up from 34).
- **Next:** push; then put the AI-skipped and parked pictures back in the queue (`live_apply_no_review.py`) and watch
  the next worker runs build packs. Phone check of the gestures, multi-select, first run and Home cards. Owner steps:
  run `earn-topics.sh` on the VM (18+ and GIF topics), sign in to the admin once so the open-admin demo can be
  closed, say whether Sticker.ly link import is fine, press Start on the VM if Oracle stops it. Then TODO 4, 7, 11,
  14, the rest of 13 (weekly recap, moving collage, a "for you" row) and of 15 (fewer words, the screen-by-screen
  review).

## 2026-12-09 (23:15 on 8 Dec – 00:40 IST) — owner: existing packs, make and share packs, what the admin published, better creating

- **Existing packs from Sticker.ly:** still not readable from the phone (its provider answers only WhatsApp; 8 Dec).
  What the earlier WhatsApp-folder import made of them is messy: Sticker.ly's codes in names, one pack spelled
  several ways, and the same folder imported twice into small packs. New **Tidy your imported packs** card in Mine →
  Packs (`library/PackTidy.kt`, `Library.tidyImportedPacks`, one transaction): only packs that came from an import and
  are neither in WhatsApp nor from Discover; packs with one name (codes off), kind and rating are refilled 30 at a
  time, oldest first, the emptied ones go, and a series is numbered " 2", " 3". Every sticker stays. "Not now" hides
  the card until the plan changes. Checked on a copy of the phone's library (STATUS); on the phone it waits for the
  owner.
- **Making and sharing packs:** packs share as `.wastickers` (WhatsApp, StickerDock or any app that takes the file).
  Receiving a Sticker Maker-style file (no `manifest.json`) left stickers already in the library out of the new pack;
  now they join it (`Importers.importLoose`). Checked on the phone with a copy of the owner's Saved stickers pack.
- **What the admin/worker published:** the two political stickers flagged on 8 Dec are still live. The worker now
  holds politics for review (new `publish_policy.politics`: publish / review / block, default review, also in
  hands-off mode), from the analysis' new `politics` flag or the caption, even when no face is recognised; the
  caption screen blocks political lines in Never mode. The analysis prompt's `hate_or_slur` now names mocking a
  religion's dress, names or customs. Captions stop reusing worn endings: endings used twice or more across all
  categories go to the writer as `avoid_endings` and such captions sort last. Admin: Settings → Publishing → Politics.
- **Labels from misread text:** on-device OCR of Gujarati stickers produced mixed-script nonsense that became names
  and tags. `AutoTags` v3 drops a reading that mixes Indic scripts or is mostly broken words, drops single broken
  words and app watermarks ("Made with Bobble", "sticker.ly"); stickers are re-read in the background.
- **Creating from references (Sticker.ly's Create rows):** **Text stickers** (+ → Text sticker, also in Mine → Add):
  type a line, pick a look, no photo; the text fills the sticker inside WhatsApp's 16 px margin, up to five lines.
  **Looks** strip in both creators: 11 one-tap presets (Classic, Meme, Sunburst, On fire, Love, Shy, Heartbreak,
  Dead, LOL, Headline, Plain), each drawn live with the user's own photo and text; a look sets backdrop, caption
  style, stamp, outline and caption position, and fills in a sample line only when the caption is empty
  (`create/Looks.kt`, `LooksTest`). The caption outline now stays inside the margin at large sizes.
- **Phone housekeeping:** test stickers, test packs, the pack file and the test picture were deleted again; logged in
  the session's phone log.
- **Next:** owner decisions — hide or keep the two political stickers (one is also in the owner's own Saved stickers),
  commit and push so the scheduled worker runs this code; then the tidy on the phone (owner's tap), the keyboard's Aa
  mode, sticker-page swipe, the pack-code result card, restoring touch-up strokes after the app is killed.

## 2026-12-08 (22:00–23:10 IST) — owner report "4 packs in Sticker.ly, 1 here"; Sticker.ly 3.29 review; creator templates

- **What the owner saw:** Sticker.ly → Profile → History lists 4 downloaded packs (Romantic couple, friends 🫂,
  Couples ❤️🔥, besos amor). Our QA library had imported both WhatsApp folders earlier today (977 stickers, 57 packs),
  but those 4 packs were not among them as packs.
- **Why:** WhatsApp's "WhatsApp Stickers" folder only holds stickers that went through chats (1–2 from each of those
  packs; 709 files, 296 different pack names, 499 with none). "WhatsApp Backup Excluded Stickers" is WhatsApp's own
  first-party packs (Howzat, Diwali…), not Sticker.ly's. Sticker.ly keeps its packs in its own storage and offers
  them through a provider guarded by `com.whatsapp.sticker.READ`. That permission is protection level *normal*, so
  StickerDock now holds it, but **Sticker.ly's provider returns nothing to any app but WhatsApp** (logged on the
  phone: "Sticker.ly lists no packs (no answer)"). Whole Sticker.ly packs can't be brought in from the phone.
- **Built anyway, for apps that do answer:** "Packs in your other sticker apps" in Mine → Add (only shown when an app
  lists packs): reads `metadata` / `stickers/<id>` / `stickers_asset/<id>/<file>` like WhatsApp, imports each pack whole
  with its name and publisher (`imports/OtherApps.kt`, `ImportWorker.MODE_APPS`, `Library.importAppPack`). Stickers
  already in the library join the pack instead of being copied; bringing a pack in again only adds what's new.
  Pack ids are kept as `app:<authority>/<id>` in `remote_id`, so `PackInfo.fromDiscover`/`fromOtherApp` now tell them
  apart (Discover updates only follow Discover packs). On this phone only ChatGPT's (empty) provider answered.
- **Imported names cleaned:** Sticker.ly's codes come off ("angry [ZBTPUA]" → "angry", "My stickers []" →
  "My stickers", "likedPack_0 [c_likedSticker_0]" → "Liked stickers") and spellings of one pack merge before the
  4-sticker rule (`PackNames`). File names that say nothing (STK-…-WA…, UUIDs, and now base64 hashes like
  "q1fXWrBG2Wi89JBO+oyEG2KvTDo=") are no labels: new imports store none and saved ones are no longer read out
  (Mine read "q1fX…=" to screen readers; now "Moving sticker").
- **Sticker.ly 3.29 review (phone, read-only):** new **Fonts** tab (type once, copy in ~12 Unicode styles); **Create**
  is template rows — Text styles, Highlight (cut-out on sunburst/gradient), Emotion (emoji on the chest), Disaster
  (cut-out in a scene); Home has For you / Creator / Trending / Following and seasonal chips (Christmas); Search has
  recent searches with Delete All (we have that). 
- **Built from it:** the photo creator has **Backdrop** (None, Sunburst, Pink burst, Sky, Night), **Stamp** (💔 🔥 😂 💀
  👉👈 🙏 ❤️ 😭 🤡 on the chest) and **Caption style** (Classic, Meme yellow, Label), all kept after process death.
  The sticker keyboard has an **Aa** chip: the message in the chat box in 12 styles, a tap swaps it in place; with an
  empty box, the letter pad writes the text (`core/FancyText.kt`).
- **Next:** check the keyboard's Aa mode on the phone (needs the owner to switch to the StickerDock keyboard once);
  a "tidy imported packs" action that regroups the earlier import with the new name rules; Disaster-style scenes;
  seasonal chips on Discover.

## 2026-12-08 (05:30–06:15 IST) — phone pass of the builders' work; error log, margins, tile retry, pack namer

- **Builders done, checked on the S24** (QA build; STATUS lists each check): Discover search, filters, recent
  searches, sticker page and tag search; ★ Saved → Add to WhatsApp; the video creator's filmstrip, fine adjust, sound
  note and leave dialog; the photo creator's margin; a cancelled share no longer counts as a use.
- **Discover failed once on the phone** ("Couldn't load. Check your connection." on both tabs after ~20 s, 05:30) and a
  search later fell back to the older function (05:52, ~10 s). The phone was on mobile data; the same requests take
  250–750 ms from the PC and the shared code returns the right rows on the JVM (a scratch probe, deleted). Lists and
  searches swallowed these errors, so nothing said why. New `core/AppLog.kt`: the Android app sends it to the event
  log (logcat tag `StickerDock`, Diagnostics screen); `FeedPager` and every search/related fallback in
  `DiscoverSearch` write there. Next time, `adb logcat -s StickerDock` names the cause.
- **Moving stickers keep WhatsApp's 16 px margin** (`VideoStickerMath.placement`, used by
  `AnimatedReencoder.encodeVideo` only; imported animations keep their own framing). Measured on the phone.
- **Tiles retry a failed picture** (`StickerTile`): once by itself after 1.5 s, then a ↻ mark that asks again on a tap
  and never sends (`StickerTileRetryTest`). **Empty pack covers** on Home say "Empty" instead of a blank card.
- **Pack namer** (`ai/prompts.py` PACK_SYSTEM): it refused every topic group as "not one situation" because one
  meme template with different replies looked like a grab-bag to it. The prompt now says the members already share the
  theme (template, character, scene, situation or reaction) and only a grab-bag is refused. Live compose-only run: 3
  more groups formed packs. Groups of one sticker are no longer sent to the namer (`MIN_TO_NAME`), which saved 5
  calls a pass. Still no pack at 8: the catalogue (55) is spread over many small groups.
- **Repeated lines on Discover:** "Shanivaar raati hume neend nahi aati" appears on three different cat memes. All three
  are `direct` stickers (the line was already on the meme), so the caption history (which covers written captions)
  does not apply. Left as is; a near-duplicate check for `direct` text would be the fix if it bothers.
- **Seen on the S24 only:** every Material button label draws as #4F504C instead of the theme's #12130F (Discover,
  Saved, creators). The same button rendered on the PC is #12130F, so it is the phone's text rendering; the label
  still meets 4.5:1 (4.6:1 on green, 7.2:1 on lime).
- **Housekeeping:** the three test stickers were deleted in the QA app (purged after 7 days by design); the test clip
  and picture were removed from the phone and the media index. The phone sat in landscape for part of the run, so the
  creators were checked in both orientations.
- **Next:** owner decisions (close the open-admin demo, logo, `packs.series_min`, commit and push so the scheduled
  worker runs this code); sticker-page swipe, per-pack share link and the pack-code result card; restore of touch-up
  strokes after the app is killed.

## 2026-12-08 (later) — owner items, open demo policies found, pack gaps, builders on Discover and the creators

- **Owner items done from this PC:** `funny_animals` switched off in `collection_topics` (`animals` already was);
  both HandNavigate daily jobs (`Daily Pinterest rotation` 09:00 IST, `Daily Pinterest memes (2)` 10:45 IST)
  re-enabled. The topic-weighting change is committed on HandNavigate's `stickerdock-topic-yield` branch (58c2ea1,
  47 tests pass) and pushed; main there is untouched. Still the owner's: pull that branch on the VM, restart the
  worker, run `earn-topics.sh` for the 18+ and GIF topics (no SSH key on this PC). Logo and Imgur id still open.
- **Security finding (not changed, owner decision needed):** the open-admin demo (`backend/supabase/demo/open_admin.sql`,
  applied 7 Nov for the Pages admin) is still live. With the publishable key that ships in the app, anyone can read
  drafts, sources, settings and runs, and **write or delete** stickers, packs, pack items, settings, reports and
  takedowns. `backend/supabase/demo/close_admin.sql` (new) reverses it; after it the admin panel needs a real
  sign-in. `tools/discover_smoke.py` (new, read-only) checks this and the public API.
- **Why the pack tab is empty:** 47 published stickers sit in about 27 topic groups and none reaches
  `packs.series_min` (8). New `pipeline/gaps.py`: the taste profile now leads with searches for the groups nearest
  to 8 (e.g. a group at 4 of 8 before one at 1), and harvest gives them up to 2 arms per run. 8 tests in
  `tests/test_gaps.py`; whole worker suite 492 passed, 3 skipped.
- **Worker pass from this PC (02:00 IST):** plan queued 4 topics for HandNavigate (100 planned today), harvest
  queued 8, analyze 6, create published 5 (1 rejected), compose started 6 groups, published no pack.
- **Phone re-check of the 8 Dec fixes (QA build of 01:40):** passed: Discover sheet opens fully with Send and Save
  above the navigation bar (1); Saved · Undo clears by itself (2); a Discover save shows ★ in Mine (7); the WhatsApp
  tab lists "Offered to WhatsApp · 1 of 10" (5); a never-added pack's menu has no Refresh/Remove (8–9). The 18+
  chip stays visible with 18+ off by design: tapping it opens the age check (6). The test save was deleted again.
- **Discover quality misses found on the phone:** a crop of the empty half of a two-panel template and an unfilled
  "Marked Safe From ___ Today" were public. Both are `held` now; `imaging/validate.py` rejects such "empty cards" and
  blank Imgflip templates are caption-only (STATUS). A tweet screenshot with a stranger's handle is still public: it
  breaks no hard rule, but it is a weak sticker.
- **Trends:** the PIB address began serving an HTML page, so every run logged "DTDs are not accepted". PIB is off by
  default now (its real feed redirects to the Hindi edition through a session URL, has no dates, and never produced a
  sticker topic); an HTML page is now reported as "not a feed". **Openverse** gets one slower retry after a timeout.
- **GitHub schedule:** the worker workflow is active but has not fired since run #140 (11:26 UTC on 7 Dec), although
  its cron is every 30 minutes; before that it fired about three times a day. Starting a run by hand needs a token
  this PC does not have, so passes run from this PC for now.
- **Mistake to remember:** in this shell a quoted heredoc still collapsed `\\` to `\`, so a Python patch wrote raw
  BOM bytes and a newline into `trends.py` and its test. Repaired; scripts with backslashes now go into a file first.
- **In progress:** four builder agents with fixed file ownership and one Gradle build at a time
  (`gradle_locked.sh` in the session scratchpad): Discover (search history, Still/Moving, pack page, sticker
  page, retry states), library/home defects and the failing UI test, the creators (video back/discard/sound note,
  filmstrip trimmer, picker, margin, cancelled share), and the backend search/related functions.

## 2026-12-08 — live project unblocked, learning what to collect, 18+ lane, second Sticker.ly tour

Full write-up: [REQUIREMENTS_2026-12-08_collection-18plus-video.md](REQUIREMENTS_2026-12-08_collection-18plus-video.md).

- **Live project.** The three pending migrations are applied (clip review + no animals, topic packs, community
  moderation). The worker schedule was already on; every run since 4 Dec had failed on the missing
  `stickers.topic` column, which is why Discover stayed empty after Start fresh. Sources that failed only on that
  were re-queued and `create` / `compose` ran from this PC. Discover has content again: 42 published stickers.
- **Learning what to collect.** Worker: `pipeline/taste.py` builds a profile from used sources and published
  stickers (yield per collector and topic, an avoid list, learned still and GIF searches); `plan` and `harvest`
  use it, raw trends that are names / lottery / fixtures are dropped, HandNavigate sources are analysed first and
  harvest steps back while they wait. HandNavigate (its own repo, branch `stickerdock-topic-yield`): random topic
  choice weighted by how many of a topic's pictures became stickers.
- **18+ humour lane.** 18+ humour searches (never words that pull sexual imagery), 18+ caption variants for half of
  the everyday humour sources, and clips can carry an 18+ caption. First two 18+ stickers published and viewed.
  The lane is thin because no 18+ topic has ever been collected: HandNavigate has been stopped since 14 Nov and its
  18+ topics were never verified. The hard rules are unchanged.
- **Imgur** was the `provider_error_imgur` in every run (keyless search now answers 429). It uses the official API
  now and stays off until a client id is set.
- **Logo.** Compared with Sticker.ly's icon from its APK: both are a smiling sticker with a peeled bottom-right
  corner. Not distinct enough; three face-free concepts are in `docs/research/logo/`.
- **Phone.** Second Sticker.ly tour (animated stickers, 18+, search, packs, collections) in the tour doc §6. QA app
  re-test found 21 defects; 1–10 and 15 fixed the same day (Discover sheet, timed Undo, retry after idle, creator
  status bars, WhatsApp tab wording, 18+ chip, Save = ★ Saved, plurals, "moving" everywhere).
- **Mistake to remember:** an edit script opened `DiscoverClient.kt` for writing before encoding the new text, hit
  an encoding error and left the file empty; it was restored from git and the edits redone. Scripts now encode
  first and write bytes.
- **Next:** owner restarts HandNavigate on the VM, deploys the topic weighting and verifies the 18+ and GIF topics;
  owner picks a logo; re-check today's app fixes on screen; the open defects (11–14, 16–20); the flaky Home test;
  P0-3 pack page and P0-6 search from the tour plan, plus the Still/Moving filter and filmstrip trimmer from §6.9.

## 2026-12-07 — S24 check of export and add, tile and sheet fixes

- **Checked on the S24 (QA build, phone over USB):** picking 8 test pictures imports them and makes a pack; the pack
  page shows them; "Add to WhatsApp" opens WhatsApp's own add sheet with all 8 (cancelled there, so nothing was
  added); Share pack offers a `.wastickers` file; "Save pack file" writes a valid zip (title, author, tray.png,
  8 WebPs, manifest.json — the test copy was deleted afterwards); Gallery saves a 512×512 PNG with transparency to
  `Pictures/StickerDock`; Share sends `image/png`. Discover shows its empty state: the live API answers 200 with
  `[]` for packs and stickers.
- **Fixed from what the phone showed:**
  - Sticker tiles no longer carry Send / ★ / ⋯ buttons over the art (they hid a third of each sticker at 4 columns).
    Tap sends, hold opens the sticker sheet (or selects, on a pack page). A small ★ badge marks favourites. Save
    and More stay available to screen readers as custom actions. Discover's pack sheet: hold a sticker to save it.
  - The sticker sheet opens fully, scrolls, and folds the name / search words / emoji fields behind one button, so
    Save, Share, Gallery, Pack and Delete are no longer under the navigation bar.
  - The pack header says "In WhatsApp ✓" or "Not in WhatsApp yet" instead of a bare "WhatsApp".
  - "1 packs" → "1 pack"; pictures you import now go into "My pictures · 7 Dec" instead of "Shared with StickerDock".
  - A finished import's banner stays dismissed after "OK" (it came back on every visit to My stickers).
- **Verified:** see STATUS 2026-12-07 (device screenshots, pulled files, 93/94 shared tests with the known flaky
  Home test, 24/24 Android tests).
- **Next:** the flaky Home "Just added" test (Home's sticker flows sometimes never deliver in the desktop test);
  P0-3 full Discover pack page and P0-6 search history from the tour plan (P0-3 needs Discover content to check on
  the phone); owner items unchanged — takedown email, moderation migration live, `WORKER_SCHEDULE=on`, the logo
  question, and the watermarked Sticker.ly PNG in `/sdcard/Pictures/sticker.ly/`.

## 2026-12-04 — "Volt" redesign, export features, community moderation, Sticker.ly study

- **Owner's brief (2026-12-04).** On the S24 the app looked like a web page: no brand, big and slow to scan. Fix the
  look using the Sticker.ly research, add a theme choice, make the core features work, add Sticker.ly-style pack and
  single-sticker export, publish without an approval layer and let the community remove bad items (auto-remove at
  5 reports, plus an email contact).
- **New design system, built from the launcher icon** (ink #12130F, lime "volt" #D9FF6A, paper #F7F6F1, one violet
  for AI features; DM Sans only, compact type). `Theme.kt` rewritten; new `Brand.kt` (logo mark, wordmark, peeled
  sticker shape, search pill, chips, segmented tabs, a dock bar with a raised Create button). Every main screen was
  rebuilt on it: Welcome, Home (search, mood chips, sticker strip, Find a reply, fresh/own packs), Discover, Mine,
  a WhatsApp tab, the Create sheet, Pack and Settings. **Theme setting:** Settings → Appearance → Match phone /
  Light / Dark, and the status bar follows it.
- **Export, like Sticker.ly but without watermarks or ads:** save a pack as a `.wastickers` file, save stickers to
  the gallery (Pictures/StickerDock), share stickers to any app. Still stickers go out as **PNG** so Instagram
  Stories, Snapchat and X accept them; animated ones stay WebP. Pack screen: round Share button next to Add, and
  "Add N more for WhatsApp" instead of a doomed add when a pack has fewer than 3.
- **Add to WhatsApp now reports back:** a plain sentence for each WhatsApp error (`AddErrors`) with **Try again**,
  instead of failing silently. Pack order: move left/right and "To front" (`PackOrder`).
- **Pack codes:** the Discover pack sheet has "Copy pack code"; pasting a code or a share link into Discover search
  opens that pack (`DeepLinks.fromSearch`).
- **Community moderation** (backend + admin + site; see [COMMUNITY_MODERATION.md](COMMUNITY_MODERATION.md)):
  5 distinct reporters auto-hide a sticker or pack (unpublished, not deleted; admin can Restore or Take down);
  publishing stays hands-off; the `policy.py` safety floor is unchanged. The takedown email has one place,
  `site/contact.js`, and is **empty until the owner picks an address**.
- **Sticker.ly research:** a static review of the APK the owner opened
  ([stickerly-apk-ui-review.md](research/stickerly-apk-ui-review.md)) and, at the owner's request, a live tour of
  the app on the phone with measured sizes and a P0–P2 build plan
  ([stickerly-live-tour.md](research/stickerly-live-tour.md)). Their mark is also a peeled-corner smiling sticker;
  the owner should judge whether ours (lime square on ink) is distinct enough. The tour left one watermarked PNG
  their download button saved in `/sdcard/Pictures/sticker.ly/`; our own test images are in
  `/sdcard/Pictures/StickerDockTest/`.
- **Built from the tour plan so far:** P0-1 (pack rows + `core/Formats.kt`) and P0-2 (Discover Packs / Stickers
  feed, title search on packs). Not yet: the full pack page (P0-3), sticker page (P0-4), creator steps (P0-5),
  search history and `search_packs` (P0-6), and the backend parts (`preview_paths`, save counts, related packs).
- **Found on the phone:** Discover is empty because the live catalogue has 0 packs and 0 stickers, not because of
  the app. It fills once `WORKER_SCHEDULE=on` and the worker's secrets are set. Dark text looks lighter on this
  S24 in every app (Sticker.ly's #222 also shows as #545454): a phone contrast setting, not our colours.
- **Next:** device-check the export, add and Discover flows on the S24 (needs the phone unlocked); build P0-3 to
  P0-6 from the tour plan; owner picks the takedown email, applies the moderation migration, and turns on
  `WORKER_SCHEDULE` so Discover has content.

## 2026-12-03 — merged all four sessions to main, after a cross-session review

- **All four session branches and their review follow-ups are merged to `main`** in one integration pass: app UX
  (plain language, content-first Home, forgiving search, report flow, shared-pack receive), Android (reliable video
  sticker creator, cutout touch-up brush that no longer drops paint, no dev tools in release), admin (hands-off
  publishing, bulk publish of waiting rows, and a **Start fresh** control that wipes the catalogue after a typed
  confirmation while keeping takedown fingerprints), worker (filmstrip clip analysis so clips auto-publish, animals
  off, topic-first packs with Hinglish naming, a coherence gate, and an occasion calendar).
- **The merge was reviewed by a 76-agent workflow and the findings adversarially verified.** Four confirmed bugs —
  a clip-publish safety hole, the topic column missing from the live sticker query, an unscreened pack title, and a
  double-counted pack publish — were fixed with tests before `main`. See STATUS.
- **A Pinterest fetch test** was added and run live: it really fetches and decodes a pin image, and records that a
  plain GET of a search page returns no pins (why HandNavigate drives a browser). Opt-in so CI never calls Pinterest.
- **Catalogue wipe:** the owner asked to clear all existing stickers. It cannot be done from this PC (no live keys),
  so the admin's **Start fresh** button does it from the panel — live counts, a typed confirmation, deletes the
  stored files too, empties orphaned packs, and never removes the takedown fingerprints. The owner runs it.
- **Next / owner:** apply the live migrations, set `WORKER_SCHEDULE=on` with the Groq and Supabase secrets, add the
  storage delete policies the Start fresh control needs, run `ci-signing.ps1`, and decide the pack minimum (8 vs 6).

## 2026-12-03 — parallel sessions: app UX, Android creators, hands-off publishing, topic packs

- **Owner's brief (2026-12-03).** The APK is going on sale, so it must read like a normal sticker app: easy
  navigation, nothing developer-facing, working video stickers, no animal stickers, topic-specific packs, and no
  approval wall between a generated sticker and Discover.
- **Four sessions are working in parallel**, each on its own branch and owning one area:
  - `claude/app-ux-consumer-8c0d63` — consumer pass over every shared screen: plain language, two-tap send,
    one obvious Add to WhatsApp, no internal terms (owns `app/shared/**`).
  - `claude/android-release-polish-689513` — video sticker creator correctness against WhatsApp's limits, photo
    creator, and removing debug surfaces from the release build (owns `app/androidApp/**`).
  - `claude/admin-hands-off-publishing` — align the admin defaults to the worker's, a one-action publishing mode,
    and bulk publish for the drafts already held back (owns `admin/**`).
  - `claude/video-stickers-topics-f81809` — filmstrip multi-frame analysis so clips can auto-publish, animals off,
    then topic grouping, pack naming and trendier caption prompts (owns `backend/**`).
- **Storefront CI fixed.** The smoke's fixtures carried fixed November dates, so the page's 48-hour NEW badge stopped
  appearing; and the restyle's Google Fonts link, stubbed as JSON, made Chromium log a console error the test counts
  as a failure. Fixtures are now dated relative to the run and fonts are stubbed as CSS.
- **Storefront, two gaps closed.** [Terms of use](../site/terms.html) was the one Play Store production requirement
  with nothing written for it; it is now written and linked. And a shared pack link finally does something: the pack
  sheet has an **Open in StickerDock** button on the `stickerdock://pack/<id>` scheme the Android manifest already
  registers, with the APK download beside it. `core/DeepLink.kt` already parsed both that scheme and the web
  `?pack=` form, so only the receiving screen is left (handed to the app session).
- **Pinterest lane tested against the real thing.** A new test file fetches a pin image from the CDN, decodes it and
  runs it through the collector's path with its credit intact; it also pins down that a plain GET of a search page
  returns no pins, which is why HandNavigate drives a browser. The live tests are opt-in
  (`STICKERDOCK_LIVE_PINTEREST=1`) so CI never calls Pinterest.
- **Store listing copy** drafted in [PLAY_STORE_LAUNCH.md](PLAY_STORE_LAUNCH.md) — name, short and full description,
  and what not to claim while the catalogue is empty.
- **Desk research** on competing sticker apps in
  [sticker-app-ux-2026.md](research/app-breakdowns/sticker-app-ux-2026.md) — partial, and tagged claim by claim.
  The headline finding: a broken "Add to WhatsApp" is the leading app's single biggest complaint.
- **Note on the reference APK.** The file the owner sent as Sticker.ly is Uptodown's own store/installer app
  (package `com.uptodown`): its resources hold 285 "uptodown" strings and no sticker or WhatsApp strings. No
  Sticker.ly UI was read from it, and none of its assets would be usable anyway.
- **All four branches are merged** into `codex/sticker-factory-pilot` and the result went to `main`.
- **Next:**
  - Owner: decide whether the pack minimum drops from 8 to 6 so packs surface sooner at today's volume.
  - Owner: apply the live migrations, set `WORKER_SCHEDULE=on` with the Groq and Supabase secrets, run
    `ci-signing.ps1`, and send real screenshots of any sticker app whose layout he wants copied.

## 2026-12-03 — clips that auto-publish, and no animal stickers

- **Video stickers can ship without a manual gate.** Analyze now judges an animated source on a **filmstrip** —
  up to 6 frames sampled across the clip, laid out as one numbered grid in a single vision call, safety taken from
  the worst frame — and records `frames_analyzed` in the analysis jsonb. A new `recipes.clip_review` setting
  (`auto` default, or `always`) lets a clip whose whole length was seen (`frames_analyzed ≥ 4`) take the normal
  policy/gate path and publish to `stickers/`; thin or poster-only clips, and `always`, still wait in private
  clip-review. The policy, validator and quality gate are unchanged.
- **No animal stickers** (owner decision). `animals` leaves the default enabled categories, and
  `policy.screen_source` rejects a plain animal source (`kind == "animal"`) with `animal_content_off` while the
  category is off. `animals` stays a valid category an owner can switch back on.
- **Migration** `20261203000002_clip_review_and_no_animals.sql` (additive): writes the `recipes` contract, drops
  `animals` from `categories` in place, and revives sources parked `animated_paused` back to `screened`.
- **Verified:** worker `pytest` 336 passed / 2 skipped (ffmpeg-guarded); PGlite migration suite 11 passed. See
  [STATUS.md](STATUS.md#2026-12-03--clip-auto-publish-and-no-animals).
- **Next:** topic-specific packs, trendier harvest/calendar input and caption-prompt tuning (follow-up session);
  remove the leftover animal searches from `harvest.THEMES` / `plan.EVERGREEN` as part of that.

## 2026-12-03 — downloads in the README, stronger sourcing, review fixes

- **Rolling release.** Every push to `main` builds the APK and an unsigned iPhone `.ipa` and publishes them on the
  `latest` release. The README links never change.
  - Signed APKs need the one-time [tools/ci-signing.ps1](../tools/ci-signing.ps1); until then the APK is a preview
    build (`app.stickerdock.dev`).
- **`harvest` stage.** The worker now collects for itself from Imgflip templates, Openverse and Commons.
  - Thompson sampling learns which searches turn into stickers, candidates are ranked before download, and picks are
    spread across searches.
  - Prescreen adds a yield-aware signal bonus to the vision queue and keeps templates that carry new captions.
  - [Research and design](research/sourcing-and-selection.md). It also flags that Pinterest scraping conflicts with
    Pinterest's developer rules (owner decision) and that Reddit's API is closed to new apps.
- **Review fixes.** Pending worker work committed (P9, P12–P14), admin rows W4–W8, D2, D3, F1–F6 and N*, and app rows
  A2–A32. See the [review](REVIEW_2026-11-07.md).
- **Migrations.** Local migrations renamed to `20261202000003/4` so they sort after the applied ones (both are
  idempotent). New `20261202000005_harvest_settings.sql`.
- **Next:**
  - Watch the first release run and the admin and schema CI.
  - Owner: run `ci-signing.ps1`, apply the new migrations, and decide on Pinterest.

## 2026-12-02 — caption choice, pack curation and clip review

- Caption generation uses the picture’s specific expression and a likely chat message. The worker filters recent
  repeats, keeps a reply per final rating, and permits a wordless output. Trend matches require source evidence.
- Admin editors can choose and order eligible stickers for a theme. Compose writes distinct static and animated
  lineups. The animated source recipe is opt-in and retains its whole-clip review step before Discover publication.
- See [STATUS.md](STATUS.md#2026-12-02--sticker-captions-themed-packs-and-clip-review) for verified checks and pending
  live acceptance. The [admin workflow](../admin/README.md#themed-packs-and-animated-clips) documents both controls.

## 2026-12-02 — App Breakdown ideas in Find a reply

- Turned the [21 transcript reviews](research/app-breakdowns/stickerdock-applications.md) into UI decisions,
  product experiments, and two Android beta demo hooks.
- Added a synthetic example, editable pasted text, Android screenshot line selection, and local sticker
  suggestions with preview and optional reply copy. The tone row uses original paper vector art with a brief
  lift and tilt. [Reply flow](flows/screenshot-replies.md#app-implementation)
- Home offers a direct image import for an empty library and shows the latest additions before the user has any
  favourites or recents. Empty Home searches can open Discover when configured.
- Android photo-picker and OCR acceptance on a physical phone is the next check.

## 2026-12-01 — source options and screenshot reply design

- Added Commons and Openverse candidate search and local staging for a selected Commons original. The
  [content strategy](CONTENT_STRATEGY.md#source-options-for-the-pilot) records which sources fit the pilot.
- Reviewed Qingsheng and wrote a [screenshot reply flow](flows/screenshot-replies.md) for the existing Find a reply screen.
- [STATUS.md](STATUS.md#2026-12-01--source-discovery-and-local-intake) records the source checks.

## 2026-12-01 — starter implementation for the sticker factory pilot

- Added editor-approved themed packs, more specific matching for daily trend packs, and visible-motion checks for
  clips. The [worker README](../backend/worker/README.md#try-a-themed-pack-offline) describes the local setup.
- [STATUS.md](STATUS.md#2026-12-01--sticker-factory-pilot) records the pack and clip checks. The caption preference
  study and public clip review workflow are the next parts of the pilot plan.

## 2026-12-01 — sticker factory audit and pilot plan

- Added a [pilot plan](research/sticker-factory-plan.md) for pack membership, genuine motion, editorial feedback,
  fresh and nostalgic topics, and creator-sourced media found through Pinterest.
- [STATUS.md](STATUS.md#2026-12-01--sticker-factory-audit) records the public catalog snapshot and local media tests.

## 2026-12-01 — Paper Reactions in the mobile app

- Ported the [design exploration](flows/mobile-design-exploration.md#native-implementation) to the shared
  Compose UI, including an illustrated Welcome, Home with local tone matching, first-pack success motion and
  Settings for backup, privacy, motion and WhatsApp setup.
- The [verification record](STATUS.md#2026-12-01--paper-reactions-native-ui) covers the Android build, compact
  Compose interactions and SQLDelight. Physical-phone acceptance is pending.

## 2026-11-11 — CI follow-up for `a1a9cf2`

- [STATUS.md](STATUS.md#2026-11-11--ci-for-a1a9cf2) records the Android, iOS, admin, worker and schema run results.
- Pages setup needs a repository admin or maintainer to select **GitHub Actions** as the publishing source in
  [Settings → Pages](https://github.com/dvajjala-ui/stickerlyv2/settings/pages). Then rerun the
  [Pages workflow](https://github.com/dvajjala-ui/stickerlyv2/actions/runs/43007796333). The current workflow
  publishes the storefront and the demo admin at `/admin/` with sign-in skipped.

## 2026-11-11 — send-first tap-to-send implemented in the app (owner: "Build it now")

Per `docs/flows/send-first-spec.md`:
- **Tap = Send** on every sticker surface (Discover grid + pack sheet, library grid, pack screen). Single
  stickers go through the existing FileProvider chooser with the sticker MIME `image/webp.wasticker`
  (`AndroidHost.shareUris`); Discover stickers download first via new `HostActions.shareStickerBytes`
  (cache/shared/send.webp). No false "Sent" toast. `markUsed` on send so Recents stays honest.
- **★ = Save**: Discover → rolling "Saved stickers" pack with Undo snackbar; the rolling-pack logic moved from
  `DiscoverSaver` into `Library.savedPack` (JVM-tested). Library/pack ★ = favourite.
- **Long-press = preview sheet**: full-width Send, Save, ⋯ (Add to WhatsApp tray, Add to a pack, Select
  multiple, Report). Library multi-select now starts via ⋯ → Select multiple; selection bar unchanged.
- **The 3+ rule is invisible**: `Library.prepareTray` tops 1–2-sticker packs up from favourites → recents
  (same kind/vault; a general pack never receives 18+). `AndroidHost.addToWhatsApp` auto-pads before
  validation and says "WhatsApp needs 3+ in a tray, so we added your recent ones." The "needs 3–30"
  dead-ends are gone from PackScreen, WhatsAppScreen and PackCard; thin packs show Add buttons.
- **Keyboard hero**: one-time first-run dialog pushes keyboard enable (prefs flag `keyboard_intro_shown`);
  WhatsApp tab lists the keyboard card first.
- **Tests**: 3 new `LibraryTest` cases (savedPack rolling/lanes; prepareTray favourites-then-recents;
  rating/vault/kind guards). `UiSnapshotTest` script updated for the new long-press/sheet gestures.

**Verified:** static review only on this PC — no JDK/Android SDK here, so CI app.yml
(`:shared:jvmTest :shared:verifySqlDelightMigration :androidApp:assembleDebug`) is the compile/test check
once pushed. Device acceptance (≤2 taps to send, keyboard-in-chat, animated send, both WhatsApps) pending
the owner's phone. Worker/admin/schema suites unchanged by this work (last runs: 259/106/5 green).

**Next:** push to run CI; phone acceptance; the two 2026-11-11 migrations still need applying (owner).

## 2026-11-11 — owner requests: verify review, publish-all, pause animated, sets of 8-12

**Verified (read-only agents + code):** A1 confirmed (no SDK_INT guards anywhere; `ApplicationInfoFlags` API 33
silently kills WhatsApp detection on 9–12L inside runCatching; `WEBP_LOSSY` API 30 crashes creator/import/tray on
9–10 as a NoSuchFieldError that escapes ImportWorker's `catch (Exception)`). W2 confirmed
(`discover_pack_stickers` had no rating filter; admin only warned; app saver promotes the local pack to adult
*after* downloading the leaked sticker).

**Owner decisions implemented (worker + schema + admin):**
1. Every safe sticker publishes: `quality_gate.enabled=false`, `publish_policy.min_quality=0` (defaults +
   migration `20261111000001`). Safety policy (policy.py) untouched — hard rules still reject explicit/minor/
   protected content. Reversible in admin Settings.
2. Animated recipes paused: new `recipes` setting `{motion:false, clip:false}`; `plan_recipes` returns
   `animated_paused` for GIF/video sources; analyze parks them **before** spending vision budget. Revive SQL in
   the migration header.
3. Packs are add-ready sets: series publish at **8**, cap **12** (was 3/30); daily trend packs 6–12.
4. W2 fixed: migration `20261111000002` adds `d.rating = p.rating` to `discover_pack_stickers`; admin blocks
   saving a rating change that would leave the sticker in a differently-rated pack (`ratingBreaksPacks`).
5. A1 fixed: SDK_INT 33 guard + legacy `getApplicationInfo(pkg, 0)` in WhatsAppDirectory; `LOSSY_WEBP` compat
   val (WEBP_LOSSY on 30+, legacy WEBP below) used by StickerNormalizer, TrayMaker, AnimatedReencoder.

**Verified by runs:** worker pytest **259 passed, 1 skipped** (new venv at backend/worker/.venv — none existed);
admin vitest **106/106** + `npm run build` green (Node v24 IS on this PC now); schema PGlite **5/5** incl. a new
W2 leak test. **Android compile NOT run here: no JDK/Android SDK on this machine** (D:\dev missing) — A1 fix
awaits CI app.yml; device re-check when the phone is connected.

**Not done / next:** apply the two new migrations to the live project (owner: `python -m stickerworker migrate`
with DB creds, or paste into Supabase SQL editor); send-first tap-to-send (spec ready, app work, needs device);
enable Reddit/Imgflip collection in HandNavigate (recipes already exist there); judge first real meme batch.

## 2026-11-05 — session 1 (owner asleep; autonomous overnight run)

**Device (owner's Galaxy S24 Ultra)** — authorized over USB.
- SM-S928B, Android 16 (SDK 36), One UI 8.5 (`ro.build.version.oneui=80500`).
- Users: 0 owner · **95 `DUAL_APP` type `profile.CLONE` (parent 0)** · 150 Secure Folder (`profile.PRIVATE`).
- `com.whatsapp` 2.26.39.74 installed in user 0 **and** user 95. WhatsApp Business not installed.
- Default IME Samsung Keyboard (`com.samsung.android.honeyboard`). Sticker.ly installed in user 0.
- Changed for overnight testing: `stay_on_while_plugged_in` 0 → 2 (USB). **Restore:** `adb shell svc power stayon false`.
- Rule: never open WhatsApp chats or send anything; install/uninstall our builds and read state only.

**Toolchain installed** (D:\dev): Temurin JDK 21.0.13+9 (sha256 verified), Android cmdline-tools +
platform-tools (adb 1.0.41), Gradle 9.6.1 (sha256 verified). Gradle user home `D:\dev\gradle-home`.

**Decisions made by owner** — see AGENTS.md "Owner decisions".

**Done tonight (see STATUS.md for evidence)**
- Android app builds (AGP 9.1.1 / Kotlin 2.4.10 / CMP 1.11.1); 24 JVM tests; installed on the S24 as
  `app.stickerdock.dev` in user 0 **and** user 95 (Dual Messenger companion, cross-user grants done).
- Real data: both WhatsApps' sticker folders imported into one library (672 unique after dedup).
- Provider validated (official sample rules) in user 0 and via the companion proxy in user 95.
- Owner's phone has an unlock pattern → screen-dependent checks via debug `ShowcaseActivity` (show-when-locked,
  our own UI only). Debug hooks: `adb shell am broadcast --user N -f 0x20 -a app.stickerdock.debug.COMMAND
  -p app.stickerdock.dev --es cmd <probe|import|companion_import|shelf_some|provider_selftest|stats|wipe>`.
- Test data streamed into each profile's app storage with `run-as app.stickerdock.dev --user N` (files at
  `files/import/wa` and `files/import/dual`); adb-created files in app media dirs are NOT readable (EACCES).
- Agents running: backend worker (Python), admin panel (React) + intake function, iOS shell.

**Next**
1. Fresco-based `AnimatedReencoder` build → re-import to recover remaining animated rejects; GIF → animated.
2. K1 keyboard check (`tools/keyboard-check.sh`), restore Samsung keyboard afterwards.
3. Integrate agents' work; local Discover dev server so the phone shows worker dry-run stickers.
4. Owner-present: WhatsApp Add dialogs (user 0, Dual via relay chooser), keyboard in WhatsApp (MIME list).

## 2026-11-05 — session 1, second half (07:00 →)
Commits since the first half, newest last (evidence in STATUS.md):
- Keyboard search with its own letter pad; keys kept above Android 16's edge-to-edge nav bar.
- Shelf management on the WhatsApp tab ("N of 10", warning, remove with undo).
- Release readiness: `qa` build type (R8 + debug hooks) run on the phone; fixed ML Kit under R8 and a keyboard
  teardown crash; `tools/release.ps1` signing script; SQLDelight v1 schema snapshot now committed.
- Discover infinite scroll / pull to refresh / retry (`FeedPager`, unit-tested).
- **Phone dropped off USB at 07:59** (Windows no longer sees it). Everything after that is verified with JVM tests and
  headless Compose Desktop snapshots (`UiSnapshotTest`) instead of the phone.
- Library sort (newest / most used / oldest / A–Z) and a duplicate finder with merge + undo.
- Share stickers; mark 18+; move to / out of the private vault (single and bulk).
- Worker quality gate (helper agent; re-run here: pytest 198/198) and the PostgREST 1,000-row paging fix.
- Auto tags: on-device text recognition (Latin + Devanagari), image labels, emoji words → `auto_tags`; WhatsApp
  file names no longer shown as names. Needed because 791 of 793 stickers on the phone had no words.

**When the phone is back:** install the dev build, `--es cmd autotag --ei n 30` (logs what OCR read), open
Settings → Words on stickers, search "kya" / "gussa" in the library and the keyboard, open Find duplicates,
scroll Discover past 60, then the owner checklist in OWNER_REQUESTS.md.
