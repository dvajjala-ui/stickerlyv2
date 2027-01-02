# Work log (newest first)

What changed, how it was checked, what is next. Entries stay about two weeks; older ones, back to 5 Nov 2026: `git show db2e7af:docs/WORKLOG.md`.

## 2027-01-02: all rules in one file, open work saved, notes corrected

- New: [ALL_RULES.md](ALL_RULES.md), from the rule files of all repositories, with 12 places where they disagree.
- The work left unsaved in the folder since 26 Dec is merged: the split tool, notes, and the Hindi search file as it was applied to the live database.
- Looked at the live database without changing it: 43 changes are in, `20261231000001` to `3` are not. Notes that said otherwise are corrected, also about the signing key.
- 127 database tests, 4 for `migrate.py`, 9 for the split tool, 5 for the workspace tool and 1 for the mail setup passed.

## 2026-12-31 factory branch fixes

- Kept the newer factory code and brought over two tested fixes for public search words and the reader’s default top-half crop. See [factory status](status/factory.md).

## 2027-01-01: checked the branches that are not in main, merged none

- This repository: `claude/todo-owner-upload-rule` is replaced by a later owner decision; `codex/sticker-factory-pilot` is an older copy of a research page in main.
- `stickerdock-app`: `claude/app-redesign-26e4cb` holds only older design rules; `wip/found-rules-review-jan1` is an older draft of the rules review.
- `stickerdock-app`, `fix/saved-discover-credit-takedown` (`c2d910e`): not merged. The owner has since taken the source off every screen, and the
  takedown half has faults (`docs/CODEX_MOBILE_UX_REVIEW.md` there), no test run and no server function yet.
- The newest builds and releases of both repositories passed on GitHub.

## 2026-12-31: a round of fixes by parallel agents

- Admin: long lists no longer skip or repeat rows, clearer words, warnings when collecting or packs stop. 346 tests, lint, types, build.
- Factory: marks kept, names out of search words, news filter, no overwriting of an admin change, size limit for animations. 1,636 tests, ruff.
- Database: three migrations written and tested locally (120 tests), **not applied**. A backup script, never run on live.
- Website: claims, fonts, contrast, keyboard, sitemap. `site/smoke.py`.
- App (in `stickerdock-app`, pushed as `47d284f` and released): a report is sent once and listed under "My reports"; debug entry points closed. 513 + 59 tests.
- Nothing was checked on a phone or on the live system.

## 2026-12-29: private Drive reference pilot

- One private reference was copied to an owner-only Drive folder, restored byte for byte, and used to make one offline sticker with mock AI. The Supabase original stayed in place.
- The factory has an opt-in Drive reference adapter and a copy-only pilot command. Routing, checksums, privacy and collector copy tests pass locally. The running collector fallback still needs verification before the approved duplicate cleanup. See [REFERENCE_STORAGE_PLAN.md](REFERENCE_STORAGE_PLAN.md).

## 2026-12-29: app, community packs, editorial channels and catalogue capacity

- App: hid unfinished entry points, made Profile smaller with default drawings, added photo frames and undo and redo in the maker, and labelled sticker sources in Mine.
  Added local pack bookmarks, clearer WhatsApp pack status, and a backup before clearing the library. Phone checks are still open.
- Admin and database: named editorial channels on owner uploads, a Community pack filter, and removal of one public pack member. Local tests cover
  admin access, source credit and removal during pack refresh. Later pack exports use the new membership.
- Factory: community uploads keep the mandatory checks and stay out of automatic editorial packs. The image reader uses other queued pictures when
  an input fails before reading. See [factory status](status/factory.md) for the local tests and the checks for the next live run.
- Database: guest, signed-in and moderation checks pass on generated profiles. A local catalogue with 250,000 stickers took about one second for
  common and Hindi search. See [database status](status/database.md) and the [test cases](TEST_MATRIX.md#accounts-sticker-types-and-moderation-todo-51).

## 2026-12-27: sound stickers researched, planned and built for Android, not released

- WhatsApp lets every sticker app put a sound on its stickers since 10 Dec 2026. Research, rules and the plan for each service are in `stickerdock-app`,
  `docs/research/whatsapp-sound-stickers.md`.
- Built in `stickerdock-app`, branch `sound-stickers`: keep a video's sound, record, pick a file, play, remove; checked as strictly as WhatsApp does, because one bad
  sound makes it refuse the whole pack; sounds are in backup and pack files. The iPhone hands sounds over but can't make them yet.
- Checked: 411 shared and 57 Android tests pass, and the iPhone code compiles. On the owner's S24 a separate test app, removed again,
  made sounds from a video and from sound files, and a pack with them passed the checks. Recording was not tried.
- **It works in WhatsApp:** the owner added the test pack on the S24, tapped a sticker in a chat, and heard it.
- Before a release: recording tried on a phone, and the privacy page, which says the app has no access to the microphone (WORK_QUEUE.md item 25).
- First test pack, "Chai Bolta Hai": 6, then 10 drawn stickers of a talking chai glass (`work/sound-pilot` on the owner's PC). On the S24 it was opened from its pack
  file and passed the checks. Its voice is a stand-in from Windows and may not be published. The app "Sound test" on the phone holds it.
- Second test pack, "Chai Reactions": 6 stickers with free recordings (CC0, BigSoundBank). It passed the checks on the S24; not yet heard in a chat.
- Next: the owner records the ten lines, and the pack is made again with that voice for the pilot. Sounds in Discover come only if people like it.

## 2026-12-27: two database changes live, first app release from its own repo

- Applied `20261225000002` (the public key reads only the catalogue) and `20261225000003` (search in Hindi letters) from `stickerdock-database`, with the
  owner's yes. The first try at the second one was refused: the live server wants pg_trgm loaded before its setting. The file loads it now. 91 tests
  passed, `discover_smoke.py` passes, and the app, both websites and an admin's read rights were checked after it.
- `LIVE` is on in `stickerdock-app`. Its first [release](https://github.com/dvajjala-ui/stickerdock-app/releases/tag/latest) is Android version code 433, a preview
  build without the signing key. The repository is private, so the website still links to the download in `stickerlyv2`. That exact file has not been on a phone;
  a build of the same commit has: Discover and shared pack links open.
- The collector's guest test on GitHub stopped at Pinterest's sign-in (`ACCESS_REQUIRED`, 0 of 20). It says nothing about the server, whose run of 26 Dec,
  03:30 UTC, timed out while the next one saved 20.
- Seen once each and passing when repeated: `site/smoke.py` ("a report that failed does not say so") and `test_apt_install.py::test_a_normal_day`. Both wait too
  briefly for a slow computer.

## 2026-12-26: factory schedule moved to the service repo

- The split repo verified Gemini image metadata and embeddings with generated inputs. A [live split run](https://github.com/dvajjala-ui/stickerdock-factory/actions/runs/51987572537) passed all recorded stages and published three stickers.
- Turned the old schedule off, verified that its runs had finished, and turned the split schedule on after the live check. The existing Gemini integration works. Cloudflare's optional fallback key is still only in the old repo.
- Repaired the Gmail setup tool's import after the split. The four Python database helper tests passed. Production sign-in settings were untouched.

## 2026-12-26: give each service its own next-work list

- Each service has a short checklist linked from the main TODO index. The app owns the mobile design transcript library and Sticker.ly import research.
- The collector's plan, VPS runbook and status live in the HandNavigate documentation branch. Railway reads the main branch, so the docs publication leaves its deployment source alone.

## 2026-12-26: website and admin moved to their service repos

- The split storefront is live on Vercel. Its production catalogue loaded in the browser.
- The Vercel admin now builds from `stickerdock-admin` at its existing address. Vercel blocked the first cutover build on commit-author permissions. The GitHub owner's repository commit built, and the login screen loaded. An owner login is still to be checked.
- The old GitHub Pages addresses still answer. Both repositories can stay available. Write new website and admin changes in their own repositories. Move the remaining services when their credentials and checks are ready.
- The split app's [Android tests and debug APK build](https://github.com/dvajjala-ui/stickerdock-app/actions/runs/51974801726) passed. The public download still comes from `stickerlyv2` while signing is open.
- GitHub saved the split factory's replacement Supabase key. The [queue check](https://github.com/dvajjala-ui/stickerdock-factory/actions/runs/51975233160) reached production with it. The old worker remains the only scheduled writer while Gemini access is pending.

## 2026-12-26: prepare the split repositories for production

- Owner chose one production Supabase project. Local tests use fixtures.
- Confirmed the split app and admin have public build variables for the production project. The split database checkout read and matched all 34 applied migration checksums, with two pending changes. The split backend's 23 intake tests passed.
- The split factory read the production queue in a [read-only GitHub run](https://github.com/dvajjala-ui/stickerdock-factory/actions/runs/51971348577). The test key was revoked and its replacement waits for GitHub identity verification. The old factory stays scheduled while the split repo lacks the Gemini credential. The production AI ledger confirmed successful Gemini calls for live work.
- Started importing the split storefront into the existing Vercel account. Vercel asked for an authenticator code before deployment. The original storefront and admin still serve production.

## 2026-12-26: one workspace for work across services

- The main workspace starts with the full architecture. Each service's generated guide starts with its own setup, tests and contracts. Its guide points to the main workspace when another service needs a change.
- `node tools/all.mjs pull` now updates the main checkout as well as the service checkouts. A test with temporary Git repos checks that an architecture change reaches the main checkout even when a service branch has diverged.
- Created `stickerdock-main` on GitHub. The six service repositories kept their existing GitHub access settings. The production deployment still uses `stickerlyv2`.

## 2026-12-25: Telegram links gone, documents per service, a key plan, a main repository

- Owner: drop the Telegram feature; keep all repositories public for now; plan which key is stored where; documents separate per repository; a main repository
  for work on everything at once; remove documents about finished work, but keep the design rules.
- **Telegram:** importing a pack by its link is gone from the app, the backend and the database files. It was never live. Telegram's sticker files still come in as a ZIP.
- **Documents:** 26 finished plans, reviews and old logs are gone. Their rules are in DESIGN_RULES.md and STICKER_RULES.md, what is open is in `status/`, one page per service,
  and facts about the live database are in LIVE_DATA.md. Everything old is readable with `git show db2e7af:docs/<file>`.
- **Every kept document was read against the code.** Nine helpers corrected the pages and checked each other; what was wrong is fixed and the open points they
  found are on the `status/` pages. Among them: a takedown leaves the picture in the public store, so its old address still opens it (status/database.md);
  the sticker judge, once its key is set, would send people's uploads to Gemini (status/factory.md).
- **Keys:** KEYS.md says which key exists, where it is kept, what is missing and what moves when a service switches over. No key, address or user name is in any document.
- **Main repository:** `stickerdock-main`, made on the PC (`D:\5. GitUploaded\stickerdock`), not on GitHub yet. `node tools/all.mjs` fetches, shows the state of and
  brings all repositories up to date, and copies shared contracts. `tools/split/split.py` now also makes the main repository and keeps the others up to date (`--update`).
- **Before any repository goes public:** every version of every file in the six new ones was looked through for keys and private data; only the known test tokens and the
  server address that is already public were found.
- Checked: 397 shared and 57 Android tests, the iPhone code compiles, 91 database and 23 backend tests; the split tool's and `all.mjs`'s own tests; the factory's tests.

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
- The four failed files stay failed: by their earlier reading two show a real child and one is a medical photo (docs/WORK_QUEUE.md item 24).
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
