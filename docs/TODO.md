# To do: owner requests of 9 Dec 2026

The owner's 15 points from 9 Dec, with what was found, what we do, and where each one stands.
Status words: **done**, **doing**, **next**, **owner** (needs the owner), **later**.
Live numbers are from read-only queries of the live project around 00:30 IST on 9 Dec.

**11 Dec update:** TODO 25 (Likes in Mine), TODO 27 (sticker navigation) and TODO 28 (permanent reply entry and
Android sharing) landed in `02c5a29`. See [STATUS.md](STATUS.md) for verification. The requests and original plans
are preserved below. TODO 26 still tracks the Profile redesign.

## Current priorities (owner update, 23 Dec)

- **iPhone is un-paused (23 Dec).** All iPhone parity plus a batch of new features were built in parallel, code-only,
  no device testing yet (owner: "update all stuff for iphone no testing still through just keep update it code wise").
  Built and compiling (Android + shared + iOS Kotlin), nothing on a phone, nothing applied or pushed. See
  [STATUS.md](STATUS.md) for the exact verified state and the per-feature list.
  - **Done, code-only:** iPhone — photo/video/text sticker maker, WebP + JPG/PNG/HEIC/GIF import, send/save, sticker
    keyboard, profile photo, reply finder, search by words, vault-aware backup, app icon, sideways layout, Android
    wording removed. Features — sticker/pack rankings + "Top this week", on-phone "For you" + sticker twins, like sync
    + Discover like counts, cloud backup (off) + pack history by month, movie/song/dialogue details + film packs, AI
    restyle (off) + trending AI stickers (off), smoother long animated stickers, masked gaali in the 18+ lane, owner
    bulk pack uploads in the admin.
  - **Owner choices waiting:** Apple Developer account (needed for the iPhone keyboard + share extension to work when
    installed); match iPhone video length (3 s) to Android (5 s); the gaali-word choices in CONTENT_POLICY; whether to
    turn on cloud backup (stores users' own stickers on the server); start AI art with trending only (restyle's image
    terms need picture rights). Migrations 20261224000001–000005 are applied (23 Dec).
- **Still paused:** second-WhatsApp functionality and testing (Dual Messenger / WhatsApp's in-app second account).

## Current priorities (owner update, 20 Dec)

- **Paused (superseded 23 Dec for iPhone; clone work stays paused):** iPhone and second-WhatsApp functionality and
  testing, including Dual Messenger and WhatsApp's in-app second account. Defer the pending pack-add verification and
  the older device/reference tasks from the prior plan.
- **First priority — sourcing and the image catalog (#4, #11, #17, #18):** improve how we find and select useful
  source material. Use Sticker.ly as a reference for pack structure and use authorized imports for actual assets.
  Persist intake records and private storage references, then analyze and index each item. Index source, credit and
  rights, media type and motion, OCR, language, region, topic, mood, reaction, subject, quality, and moderation
  status. Give the admin searchable views such as wholesome baby photos, moving clips and film/SRK references,
  with virtual collections over the same records. Keep provenance and takedown fingerprints attached.
  - **Done (20 Dec):** the admin Sources page has virtual collections (the three named views plus reactions, couples,
    animated, Hinglish, 18+ candidates and content-label views) — each a named preset filter over the same records,
    not a copy. The metadata stage now also indexes reaction, subject, region and content labels, searchable from the
    same box and collections. See [STATUS.md](STATUS.md). Still open here: structured equality filters for
    region/reaction/subject, and persisting every intake record with its private storage reference (the trusted-intake
    path exists; full per-item intake records and virtual-collection persistence remain).
  - **Done (23 Dec, not yet applied live):** exact Region / Reaction / Subject / Content-label filters; an intake record
    for every source, written by a database trigger from every collector, with the private storage reference, backfilled
    and never rewritten; saved views (admin-only). See [STATUS.md](STATUS.md).
- **Moderation metadata:** keep content labels separate from publishing eligibility. Acceptable mature humor can have
  tags such as innuendo, strong language or non-explicit romantic content, with language and region filters.
  Nudity and explicit sexual content are rejection reasons. Keep them out of the publishable catalog and of
  generation inputs. Keep child-themed assets wholesome and separate from all adult lanes.
  - **Done (20 Dec):** the metadata stage reads `content_labels` (innuendo, romantic, flirty, profanity, savage, dark)
    plus `reaction`, `subject` and `region` into `analysis.metadata`; these are tone/description only and never touch
    eligibility (the policy still decides from nsfw/minors/real_person). They are indexed for search
    (`20261220000006_source_facets_search.sql`) and shown in the admin, with content-label collections. Explicit and
    minor rules are unchanged. See [STATUS.md](STATUS.md). Structured (equality) column filters for region/reaction
    and gating these out of generation inputs are the next step; today they enrich the admin catalog.
  - **Done (23 Dec):** content labels never reach the caption writer, the GPT editor, the rank or the judge; a child in
    the metadata subject marks the picture as a possible minor before captions are written (stricter only).
- **Focused maker runs (#20, #22, #24):** schedule one brief at a time, for example motion-only, reactions-only,
  Gen Z, one current trend, or topical public-figure satire that meets the content policy. Use competitor patterns
  as research and ask GPT for specific reply situations, desired reactions, visual treatment and fallback wording.
  Query the eligible catalog first. Reuse matching stickers, then generate for missing reactions only. Review
  results at chat size for relevance, specificity, variety and policy before assembling a pack.
  - **Done (23 Dec):** `stickerworker theme-gaps` (read only) previews each curated theme's covered and missing
    reactions on the catalog and the sources that could fill them; Settings > Fill missing theme reactions first
    (`create_focus.gaps`, off by default) makes those sources first. **Next (owner):** run it on the live catalog
    with the pilot theme (docs/REACTION_PACK_PILOT.md), then the adult reviewers' scoring.
- **Accounts and uploads (#16, #18, #21):** support sign-up with public pseudonyms, sticker and pack submissions,
  ownership checks, moderation, source credit and reports/takedowns. Seed the catalog through one clearly labeled
  StickerDock account using the same submission path as users. Add labeled editorial accounts by category if
  needed. Keep administrative privileges on a separate account.
  The local Supabase foundation reserves private sticker uploads and exposes pseudonymous attribution for published
  stickers. Android has a Profile sign-in and private sticker submission screen. Trusted intake validates static
  WebPs and queues them for normal analysis. Private pack proposals
  accept 3–30 matching, published stickers from the same creator. Remaining work includes pack review and
  promotion, provisioning the editorial account, and testing the client and worker against an authorized staging
  environment.
  - **Done (23 Dec, not yet applied live):** pack review and promotion: an admin approves a proposal into a draft pack
    with a title the admin typed, after the members are checked again, or rejects it with a note the creator sees.
    **Owner:** create the editorial Auth user (one live row in `creator_profiles`, pseudonym "StickerDock (editorial)"),
    and decide whether a separate staging Supabase project is wanted for the client and worker tests.

## 0. Deployments and security (from the 9 Dec review)
- **Where things run:** GitHub `dvajjala-ui/stickerlyv2` (public repo): a push to main rebuilds the Android and
  iPhone builds on the rolling release, redeploys the Pages site and admin, and the worker runs every 30 minutes in
  GitHub Actions from main. Vercel `stickerlyv2.vercel.app` also builds from main. Supabase: one free-plan project
  (39 of 500 MB database, 0.15 of 1 GB storage). Railway: HandNavigate's `daily-collector` (10:00 IST daily, deployed a
  month ago) finds its own queue empty and collects nothing; Pinterest collection runs on the Oracle VM.
- **Collection requests never collected:** the worker has queued 20 HandNavigate jobs in `collection_queue` since
  4 Dec (trend topics of that day); all are still QUEUED. Correction (01:45 IST): nothing claims them. The HandNavigate
  worker on this PC is connected to the v1 site (`stickerdock.vercel.app`), not to v2, and the v2 queue consumer was
  paused unfinished in HandNavigate. Starting the PC worker would not help. The VM's two daily Pinterest jobs pick
  random verified topics only (point 2).
- **Worker runs (fixed, 9 Dec):** the "every 30 minutes" schedule actually fires 2 to 4 times a day (GitHub delays
  and drops scheduled runs on busy runners; the last run before this fix was 8 hours old with 40 pictures waiting
  and 6 read per run). A scheduled run that did work and leaves work waiting now starts a follow-up run itself, up to
  4 in a row (repository variable `WORKER_CHAIN` changes the number); a run that could do nothing starts none.
  **10 Dec, 01:05 IST:** no scheduled run since 13:53 IST on 9 Dec, which matches the usual 11 to 12 hour gaps
  (103 scheduled runs since 17 Nov, 1 to 4 a day). Runs by hand need the browser pane signed in to GitHub again.
- **Worker failures 4 to 7 Dec (fixed 8 Dec):** 11 scheduled runs failed: the code read `stickers.topic` before the
  live database had that column, so every create call failed (5 of 5 in a run) and the pack step crashed. The column
  has been there since 8 Dec, and every run since then passed.
- **Oracle (owner's email of 27 Nov):** the free trial ended on 27 Nov; only Always Free resources remain, and that
  is all the account uses. The VM `handnavigate-browser-core` (Mumbai, 1 OCPU, 1 GB, Ubuntu 24.04 Minimal, launched
  5 Nov) is marked Always Free and is running, so the trial ending removes nothing we use. Risk: Oracle may stop an
  Always Free VM that stays idle for 7 days (CPU under 20% at the 95th percentile); this one sat near 0.3% CPU. If
  the collector stops, look in Compute, Instances and press Start. No upgrade is needed or advised.
- **Security (owner):** the open-admin demo is still live: with the publishable key, which ships in the app and is
  in the public repo, anyone can write or delete stickers, packs, settings, reports and takedowns. No admin account
  exists yet (`public.admins` is empty), so closing it now would lock the admin panel. Steps: (1) the owner signs in
  to the admin with their email once; (2) their account goes into `public.admins`; (3) `backend/supabase/demo/close_admin.sql`
  is applied and the Pages and Vercel builds stop using demo mode (`VITE_OPEN_ADMIN` empty). Supabase's Security
  Advisor lists the same policies (9 Dec: "RLS Policy Always True" on 9 tables, 0 errors; STATUS).
- **Done (9 Dec, 11:20 IST, owner approved):** the one account in Supabase Auth (the owner's, signed in once on 7 Nov)
  is in `public.admins`; `close_admin.sql` is applied (0 "demo open admin" policies left); the admin no longer reads
  `VITE_OPEN_ADMIN`, so Pages and Vercel both show the sign-in page (`abee419`). Supabase Auth's Site URL was still
  `http://localhost:3000` with no redirect URLs, so the sign-in link could not have worked: the Site URL is now the
  Pages admin and the redirect list has the Pages admin, the Vercel admin and `localhost:5173`. Leaked-password
  protection needs the Pro plan (paid) and stays off; the admin signs in by email link or code, never a password.

## 1. Packs: built from meta info, public only when full (done in the worker; live with the next worker run)
- **Asked:** stop making packs daily. Keep sorting stickers by meta info and make a pack public only when 12 to 15
  similar stickers are in it, or once a week.
- **Found:** 39 packs, all drafts, none public. 33 of them hold 1 sticker. Packs are formed per topic group, named by
  the AI, and go public at 8 (`packs.series_min`), which no group reached.
- **Do:** each new sticker joins the building pack it matches best (same template, character, situation or reaction,
  mood, language, rating and kind). A building pack goes public when it reaches `packs.publish_at` (12) and stops
  taking stickers at `packs.max_size` (15), then a new volume starts. Optional weekly release of building packs with
  at least `packs.weekly_min` stickers (off unless switched on). Names come from what the stickers share.
- **Done (worker, 9 Dec):** `pipeline/packs.py` rewritten. A sticker joins the open pack of its kind and rating that
  fits it best: same picture or person first (same source, same meme template by image fingerprint, same famous
  person), then reaction, a shared mood (generic moods like "funny" don't count), language, topic, category. With no
  fit it starts its own pack, so every sticker gets one. One sticker per source, file and caption per pack. Public at
  12, full at 15, then Vol 2; counts, not dates, so no daily packs. The AI namer runs once, when a pack first goes
  public; a refused or bad title keeps the plain built-in one, and 18+ packs always say 18+. Weekly release off by
  default. The live row `{"series_min": 8}` is ignored now. Tests: `backend/worker/tests/test_packs.py` (37).
- **Found after the first runs (9 Dec, 03:00):** 65 published stickers in 48 draft packs, the largest 6. A sticker
  with no situation opened a pack under its own mood or topic word, and those are free text ("disbelieving",
  "shocking news"), so almost every sticker got a pack of its own. Packs also took in anything that shared a mood,
  topic, template or face, so "Cricket Josh" would have filled with non-cricket stickers.
- **Fixed (9 Dec, `9111773`):** one theme per sticker: its situation (office, chai, cricket, ...), else one of ten
  feelings (Shock Laga, Savage Replies, Bas Kar Bhai, Kuch Samajh Nahi Aaya, Full Pagalpan, Rona Aa Gaya, Gussa
  Mat Dilao, Khushi Ke Pal, Gyaan Ki Baatein, Purani Yaadein), else its category. The sticker joins that theme's
  building pack. No pack is built around a real person's face. Drafts that never went public are re-filed; the
  ones under mood or topic words are archived empty. Dry run on live: 22 packs, savage 11, office 7, shocked 7.
  **Owner question:** switch on the weekly release (Settings, Packs) so packs of 6 or more go public every Sunday?
  Today only savage is close to 12.

## 2. No 18+ stickers seen (doing)
- **Found:** 4 of 64 public stickers are 18+. No collected picture came from an 18+ topic (0 of 553 sources).
  The 18+ topics exist and are switched on in `collection_topics` (dark_memes, adult_humor, dirty_jokes), but
  HandNavigate only collects topics marked `pinterest_verified`, and only `deploy/free-vm/earn-topics.sh` on the VM
  marks them (one signed-in 20-picture batch per topic). 11 switched-on topics are still unverified: the three 18+
  ones, the three GIF ones (reaction_gifs, funny_gifs, movie_gifs), series_memes, old_movie_memes, girls_memes,
  boys_memes, bro_code. All 409 collected pictures come from the verified topics. In the app, 18+ stickers stay
  hidden until 18+ is switched on.
- **Collection check (01:40 IST, 9 Dec):** the VM's two daily jobs (09:00 and 10:45 IST, 20 pictures each, a random
  verified topic) delivered 40 pictures on 8 Dec, all "funny", and none from 25 Nov to 7 Dec. So the VM is now the
  only Pinterest source and it gives at most 40 pictures a day.
- **Done:** the 18+ switch is in the top bar (point 13). **Owner:** on the VM run
  `deploy/free-vm/earn-topics.sh` (from the HandNavigate checkout); this PC has no SSH key for the VM, and the Oracle
  console can't run it without a key or Run Command set up on the VM first.
- **Done (9 Dec, 11:15–11:40 IST, owner approved):** this PC does have the VM's key
  (`~/.ssh/handnavigate_oracle_20261105`). The VM's `earn-topics.sh` earns only the four old photo topics (wildlife,
  digital art, food, architecture), so `tools/earn-sticker-topics.sh` ran instead: one signed-in 20-picture batch for
  each enabled, unverified topic from `collection_topics`. 10 of 11 verified and imported (adult_humor, dark_memes,
  dirty_jokes, boys_memes, bro_code, girls_memes, old_movie_memes, series_memes, funny_gifs, reaction_gifs; 15 to 20
  new pictures each); movie_gifs failed (1 picture, "not a valid bounded image") and stays unverified. The VM's two
  daily jobs pick a random verified topic, so the 18+ topics are now in the rotation.

## 3. No review rounds; 3 reports hide an item (done; the re-queue runs after the push)
- **Asked:** no screening, approval, rejection or selection rounds. Every collected image is stored and used by
  its content; every sticker goes straight to the public catalogue. 3 reports hide a sticker or pack from everyone.
- **Found:** stickers can wait as drafts or held (2 and 2 now). Sources were dropped by the AI's "skip" (93), by
  an earlier generic-photo parking (167), by the animals switch (10) and by the hard rules (8). Auto-hide is at 5.
- **Do:** remove every hold: no drafts, no held, no "review first" settings, no clip review. An AI "skip" makes a
  sticker of the picture as it is. Parked pictures go back in the queue. Auto-hide at 3 different reporters, for
  stickers and packs; hidden items are shown to nobody.
- **Stays, automatically, with no human step:** sexually explicit material, hate or slurs, graphic violence,
  people protected by court orders, sexualising a real person, and anything showing a child in 18+ are never
  published. These are the project's fixed rules (AGENTS.md); they also keep the app within Indian law and the Play
  Store's rules.
- **Done (worker, 9 Dec):** no drafts or held stickers from any run: the policy never drafts, the quality gate
  records scores but never holds, old "review" settings read as publish, politics publishes unless set to Never,
  an AI skip or low score makes a plain sticker, and a clip checked only on its first frame publishes with a flag.
  The hard rules above still reject. Tests: `test_policy.py`, `test_create.py`
  (`test_create_makes_no_drafts_or_held_stickers`), `test_prescreen.py`, `test_recipes.py`.
- **Done (database, 9 Dec):** migration `20261209000001_three_reports_hide.sql`, applied to live: the threshold's
  fallback is 3, a stored 5 becomes 3 (live already stored 3), and anything already reported by 3 people is hidden
  (live had no reports). Tests: `backend/supabase/test/migrations.test.mjs` (32 pass).
- **Correction (02:45, 9 Dec):** the re-queue also brought back HandNavigate's test collections of 6 to 8 Nov
  (travel board, architecture, wildlife, nature, digital art and food photography searches, never sticker topics)
  and pictures the AI scores 0 to 2 of 10 ("not a sticker": cardigans, line graphs). The first run published 18 of
  them; they were taken back out and those pictures parked again (STATUS, 9 Dec 02:25). **Owner:** should the
  worker keep publishing pictures the AI scores 0 to 2? Until you say otherwise they are stored but not published;
  everything scored 3 or more is used as found, as you asked.
- **Fixed (9 Dec, `b252e2c`):** the worker now does what the line above says. Until then it still published a still
  scored 0 to 2 as found. Now it gets no recipe and is parked with `low_sticker_score`, its analysis kept, so one
  re-queue brings it back if you say yes. A blank template is still captioned, and a model "skip" scored 3 or more
  is still used as found (`test_recipes.py`, `test_create.py::test_a_picture_scored_below_three_is_kept_and_not_published`).
- **After the push:** pictures the AI skipped go back to the queue as analysed (they become plain stickers) and
  pictures parked as "generic" go back as new. The 2 draft and 2 held stickers from earlier runs stay as they are
  until the owner says otherwise (the admin can still publish them; the clip draft's file is private).
- **Correction (04:50, 9 Dec):** the first run after the re-queue (152) published 15 skipped pictures as found.
  Four were photos of strangers' children, and an older Openverse baby photo had gone out the same way. Those five
  are taken back (reversible, STATUS), and since `9b457f6` a plain photo of a private child is never published
  unchanged: it is kept with its analysis as `private_child_photo`. Captioned child stickers and memes are not
  affected. **Owner:** the worker's own harvest (Openverse, Wikimedia) brings plain photos of private adults: group
  selfies, a crowd, portraits. 5 are live and 13 more are queued. Publish them as found, or use "as found" only for
  your HandNavigate collection and keep the harvest's skipped photos parked? **Owner, second question:** the child
  rule also parks reaction pictures of children from your Pinterest collection that the AI would use as they are
  (in the queue now: a toddler in sunglasses giving a thumbs up). Keep parking them, or let your Pinterest ones
  through?
- **Checked (05:45, 9 Dec):** the five runs after `9b457f6` parked the 4 queued child photos. Two child stickers
  still went out: a likely teen under a "Parental Advisory: Explicit Content" label and a stranger's baby photo whose
  only text was a watermark. Both are taken back (reversible) and the worker now catches both (`1f200a8`). Since
  `106a194` the photos that go out as found rank last in Discover, whatever the answers to the questions above.

## 4. Sticker.ly: 4 packs exported, only a few stickers arrived (next)
- **Found:** WhatsApp's "WhatsApp Stickers" folder only keeps stickers that went through a chat, so a pack added
  from Sticker.ly leaves only the 1 or 2 stickers that were sent or received. Sticker.ly's sticker provider answers
  WhatsApp only. Nothing on the phone holds the whole pack for another app.
- **Do:** import from a Sticker.ly share link: in Sticker.ly tap Share on the pack, pick StickerDock (or paste the
  link). The public pack page lists the pack's pictures. **Owner:** Sticker.ly's terms page could not be read; say
  whether importing packs you already have this way is fine with you.

## 5. Select many stickers or packs (done, checked on the phone)
- **Do:** a Select button in Mine (Stickers and Packs). Tap to pick, drag across the grid to pick a run, like
  Gallery. Actions: Delete, Add to pack, Merge packs, Remove from pack, Share. Long-press keeps sharing (point 8).
- **Done (9 Dec), stickers:** Mine → Stickers has a Select button. While selecting, a tap picks or drops a sticker;
  hold one and drag to pick every sticker between, and the grid scrolls when the finger nears its top or bottom
  edge. The bar offers All / None, Add to pack, Delete (with Undo) and More (favourite, mark 18+ or general, move
  to the private vault). Outside selection a hold still shares.
- **Done (9 Dec), packs:** Mine → Packs has a Select button, and holding a pack starts picking too. **Merge** joins
  the picked packs into the first one picked, which keeps its place in WhatsApp and takes the name you type; each
  sticker comes once, and no sticker is deleted. It says why when it can't: still and moving stickers mixed, vault
  and library mixed, or more than 30 stickers together. **Delete** asks first and says the stickers stay in My
  stickers and which packs leave WhatsApp. Starting a selection closes an old message that would cover the bar.
  On a pack page the sheet's red action is Remove (from this pack, with Undo).
- **Tests:** `DragSelectTest`, `LibraryTest` (merge keeps the first pack and every sticker, refuses mixed kinds and
  over 30, deleting several packs keeps their stickers), `UiSnapshotTest.packsCanBePickedThenMergedOrDeleted`.
- **Phone (S24, 9 Dec):** Select in My stickers picks stickers. The bar cut its count to "2 selec…", so the count
  is now the check mark and the number (`21224cd`); seen in full on the phone after `a311044`.

## 6. Clean up WhatsApp's own sticker list (done, checked on the phone)
- **Found:** WhatsApp gives apps no way to remove a pack, ours or anyone's (WhatsApp/stickers issues 337 and 475).
  Only you can, in WhatsApp: open stickers, My stickers, delete. WhatsApp keeps stickers you already sent.
- **Already there:** the WhatsApp tab lists our packs offered to WhatsApp, each with an X that takes it out of
  StickerDock's list (with Undo); the message says to delete it in WhatsApp if it still shows.
- **Do:** add the 3 steps to remove packs inside WhatsApp to that tab, and say that packs from other apps and
  WhatsApp's own packs can only be removed there. Nothing of WhatsApp's is deleted by us.
- **Done (9 Dec):** the WhatsApp tab ends with **Remove a pack from WhatsApp** (tap to open): it says WhatsApp lets
  no app remove its packs, then the steps from WhatsApp's own Android help (faq.whatsapp.com, "How to use
  stickers"): in any chat tap the emoji button, then the sticker tab; tap + at the end of your packs, then My
  stickers; tap the bin next to the pack, then Remove. Stickers already sent stay in chats. Test:
  `UiSnapshotTest.homeCardsCloseAndComeBackAndTheWhatsAppTabSaysHowToRemoveAPack`.
- **Phone (S24, 9 Dec):** the WhatsApp tab's "Remove a pack from WhatsApp" opens with its three steps.

## 7. Moving stickers (doing)
- **Found:** 0 moving stickers are public. Only 7 moving sources ever arrived (Wikimedia videos). The worker judged
  them on a 6-frame filmstrip and the AI scored 4 of them 2, not sticker material; 1 was blank, 1 a duplicate.
  Checked 9 Dec: the four came from the harvest words "cassette tape" and "mind blown", which Wikimedia matched to a
  graffiti time-lapse ("Tape Art"), satellite videos of Sahara dust "blown" over the sea and of Canadian smoke
  "blown" by a storm, and grass "blown" by the wind. The AI read them right. HandNavigate's GIF topics were never
  verified (point 2), so it has collected no GIF yet: all 409 collected pictures are JPEG stills. HandNavigate
  already accepts GIF and animated WebP downloads and takes the largest rendition of each pin
  (`windows-agent/core/browser.py`); whether that rendition is the GIF itself for a GIF pin will show on the first
  GIF-topic run.
- **Do:** a clip the model scores below 3 is now kept, not published, like such a still (`6da8c8a`), so those four
  stay parked; a clip it scores 3 or more is made even when the model says skip. **Owner:** run `earn-topics.sh`
  on the VM (point 2) so the GIF topics start collecting; if GIF pins
  still arrive as stills, HandNavigate gets a change to fetch the pin's GIF or video. Sources where storing and
  converting is allowed: Wikimedia Commons (with credit). Tenor's API shut down on 30 June 2026; GIPHY forbids storing
  its files, so it can't feed stickers. You can upload your own short meme videos in the admin (Sources) or make one
  in the app (Video or GIF).
- **Done (9 Dec, `c6596a3`):** a Commons clip needs every search word in its title, so keyword matches like these four
  are no longer downloaded.
- **Found (9 Dec, 11:35 IST):** the GIF topics are verified now (point 2), but funny_gifs and reaction_gifs brought
  JPEG stills only: the collector takes the 236x/474x/736x renditions, and for the four probed pins the original is a
  JPEG too (`originals/<hash>.gif` answers 403). So Pinterest's GIF search gives stills; moving stickers from
  Pinterest need HandNavigate to open a pin and fetch its video (a change in the HandNavigate repo, not here).
- **Done (9 Dec, 12:40 IST, HandNavigate `ae8f85d`, live on the VM):** on the GIF topics the collector now brings
  moving files: a GIF pin's original GIF and a video pin's MP4 (H.264, at most 10 MB and 30 s), with the pin id as
  source credit; a pin without a readable moving file keeps its still. `movie_gifs` is verified, so all three GIF
  topics are. Three batches put 15 GIFs and 33 MP4s in `collected_images` (`mime_type` `image/gif` / `video/mp4`).
  The daily rotation does the same when it lands on a GIF topic.
- **Done (9 Dec, 12:50 IST, `6360f69`, committed, not pushed):** the worker's library stage imports the MP4s
  too. It passed pictures only and counted each MP4 `skipped_unsupported`. An MP4 is now queued as `video/mp4` with
  the checks a picture gets: the hash against HandNavigate's record, takedowns by file URL, page URL and hash,
  switched-off topics, and the 10 MiB limit of the `sources` bucket (HandNavigate's own MP4 limit, so its largest
  file fits). The type is read from the bytes. WebM passes as well; HandNavigate sends none. Tests:
  `backend/worker/tests/test_library.py` (7 new, one of them the whole way from the library to a published moving
  sticker with its credit, with the video decoder replaced).
- **Next:** push, then check the first worker run after it: the MP4s under `library.queued`, prescreen reading them
  with the runner's ffmpeg, and the first moving stickers from Pinterest. Each clip takes one of the day's 60
  vision calls. **10 Dec (`c0c0a64`):** a real MP4 shaped like HandNavigate's (portrait H.264 with sound, 12 s) now
  goes from the library to a published moving sticker in a test, here (ffmpeg 9.0.1) and in CI, which now installs
  ffmpeg.
- **Done (9 Dec, 13:50 IST; owner: "fix clips first"):** a clip follows the child rule of point 3 like a still. A
  private child's clip with only a watermark on it is kept as `private_child_photo`; one without text goes out only
  with our caption on it. The same gap in stills is closed: a child's photo the model asked a caption for went out
  unchanged when no caption fitted. Such a picture now waits for another try and, after 3, is kept with the others.
- **18+ clips (owner, 9 Dec: 18+ humour in video stickers too):** a clip already got 18+ captions like a still; now
  the GIF or video form of an 18+ topic also keeps its stickers in the 18+ lane. **Done (9 Dec, 18:51 IST; owner:
  "yes add them"):** HandNavigate has three 18+ GIF topics (`adult_humor_gifs`, `dark_humor_gifs`,
  `double_meaning_gifs`, HandNavigate `c5062a1`), all verified on the VM: 16 GIFs, 18 MP4s and 21 stills so far.
- **Done (10 Dec, 02:15 IST, `b9fd98c`):** a clip that moves gets a 1.5-point bonus in the vision queue (ranking
  only), since a clip seldom has words and lost the text bonus to every captioned still. The 15 waiting GIFs got
  it on live; 12 now lead the queue.

## 8. Tap opens a sticker, long-press shares it (done, checked on the phone)
- **Do:** everywhere in the app, a tap opens the sticker page (Send, Save, Add to pack, More like this, Report) and a
  long-press shares the picture straight away. The keyboard keeps tap to send, since sending is its job.
- **Done (9 Dec):** Home (On repeat, Just added, search, reply finder), Mine (grid, Saved, search), pack pages,
  and Discover (stickers, search, pack and sticker pages) all open on tap and share on hold; TalkBack reads "Open
  sticker" and "Share sticker". Selecting on a pack page starts from the sticker's menu (Select multiple), since hold
  now shares. On a pack page the sheet's red action is "Remove" (from this pack, with Undo), not "Delete", so a
  sticker is never deleted from the library by mistake there. Tests: `StickerGesturesTest`, `DiscoverFlowTest`,
  `UiSnapshotTest`.
- **Phone (S24, 9 Dec):** a tap on a sticker opened it; a hold opened Android's share sheet, closed without
  picking an app.

## 9. Better generated stickers (doing)
- **Found:** every captioned sticker has the same layout: the picture with a line under it, and lines read generic.
- **Do:** (1) text on top for setups, at the bottom for punchlines, top and bottom for two-part jokes; (2) the writer
  gets more of the picture: its own text (OCR), the face and mood, the meme template and how people use it, and 3 to
  5 real example lines for that template as references; (3) a cheap check that drops lines that would fit any
  picture.
- **Dropped (owner, 20 Dec):** cut-out looks with backdrops and stamps (the app's "Looks"). Not doing this.
- **Research:** MemeCap (EMNLP 2023, arxiv.org/abs/2305.13703): vision models read memes literally and miss the
  metaphor, so ask first "what situation would someone send this in", then write the line. HUMOR (2025,
  arxiv.org/abs/2512.24555): judge captions against others for the same template, not on one global "funny" score.
  For us: write 6 to 8 lines per picture after a short "situation, feeling, who sends it" step, rank them against
  each other for that picture, keep the best one or two, and drop any line that would fit any other picture.
- **Done (worker, 9 Dec):** the writer now settles the moment first and returns `place` (top setup or bottom
  punchline) and `fit` (how much the line needs this picture) for every line; lines it scores 4 or less lose
  to better-fitting ones but a picture never loses its only line; the renderer puts a top line above the
  picture or over its top band without covering the face (`tests/test_caption_fit.py`, `test_render.py`).
  create.py now passes `place` to both layouts, and a cut-out puts a setup line above the subject
  (`test_the_writers_place_for_a_line_reaches_the_layout`, `test_a_setup_line_goes_above_a_cutout`).
- **Done (worker, 9 Dec, `b65c71c`):** two-part jokes and references. The writer may give a line a setup when a
  setup and a payoff both fit; the setup goes at the top and the punchline at the bottom (around the picture, over
  its bands when they cover at most 12% of the subject, or with the picture shrunk between them; cut-outs and clips
  too, and the typewriter types the setup, holds, then the punchline). The caption is stored as one line, "setup /
  punchline", so every rule, the safety judge and search read the whole joke. analyze now names the meme template,
  and the writer gets 3 to 5 lines of our own published stickers on it, best first, as examples never to copy
  (`tests/test_two_part.py`, `tests/test_references.py`). The template name also counts in the protected-person and
  politics checks. Examples start empty: only pictures analysed from now on carry a template name.
- **Done (9 Dec, 11:30 IST, owner approved):** the worker job installs rembg with isnet-general-use (`981f5a6`,
  `a2d2bf4`). Read-only runs 170 and 172 loaded the model ("cut-out model ready", 179 MB download), and the Actions
  cache `rembg-isnet-general-use-v1` (160 MB) now holds it. A failed install only means no cut-outs, as before. The
  first live cut-outs come with the next run that creates stickers from pictures the AI asked to cut out.
- **Found (06:40, 9 Dec):** the live worker has never made a cut-out. Its job installs only the `ocr` extra, so
  `cutout.available()` is false on the runner, and the 61 of 375 pictures the AI asked to cut out (all scored 6
  to 9, 34 of them 9) became captioned pictures. **Owner:** allow `rembg` with the isnet-general-use model (about
  180 MB, Apache-2.0, downloaded once and kept in the Actions cache) on the runner; the looks (4) come with it. Two-part
  jokes: the 10 captioned stickers made since `b65c71c` have none yet.
- **Found and done (07:30, 9 Dec, `f2564a1`):** no two-part joke or top line had reached live: in a probe the writer
  put 18 of 18 lines at the bottom, because the prompt called one line the default. It now writes three forms, one
  each (a reply at the bottom, the situation on top, a two-part joke), and a third of sources each lean to one form
  when it scores at most 1 below the best line. Moving stickers put a top line above the clip. Next: check the first
  live run, then rank a picture's lines against each other instead of trusting the writer's own fit score.
- **Done (3) (08:17, 9 Dec, `b7b7d11`):** after the safety judge the text model ranks a picture's lines against each
  other and names weak ones (fit any picture, make no sense, read like a translation, describe the picture); weak
  lines go while another line of that rating is left, and the ranking replaces the writer's fit score. In a probe of
  six live pictures it called 5 of 17 lines weak, both nonsense two-part jokes among them. Next: see it on the
  scheduled live run.
- **Live (09:16, 9 Dec, run #165):** all 4 new captions came from a ranking; one judge call failed with HTTP 413
  (the safety model allows 2000 tokens a minute), fixed in `05811ef` and `2f94766` (1500 tokens, a 413 retried
  with 1000). Stickers record `caption_form` (`b9c37fe`).
- **18+ lines (10:20, 9 Dec):** they are tame; a ranker rule, example lines and another model did not help.
  **01:50, 10 Dec:** nor did a separate writer call. Most pictures show real people, who get savage and dark only;
  the edge comes from cartoons, templates and the 18+ topics, which wait for the next worker run.
- **Done (08:26, 9 Dec, `be267fd`):** crutch words: a word in 12% of the last two days' captions ("bhai" was in a
  quarter of them) goes to the writer as overused; in a probe the writer used them in 1 of 22 lines, against 3 of 22.

## 10. Admin pages (done)
- **Do:** Sources (every collected picture), Stickers (every generated sticker), Packs with two tabs: Active packs
  and Building packs. No review queue.
- **Done (9 Dec):** menu Overview, Sources, Stickers, Packs, Collect, Reports, Trends, Settings. Sources and Stickers
  list everything with filters; Packs has Active packs and Building packs ("9 of 12" with a bar). Removed: the
  review tabs, approve and reject, Publishing mode, "Publish everything waiting". Settings: Celebrities and Politics
  are Publish or Never; "Hide after N reports" (3); Packs (12, 15, weekly off, 6). Reports page kept (takedowns).
  248 admin tests pass.
- **Fixed (9 Dec, `99b6783`):** only series drafts show "N of 12"; bulk take down skips stickers already down,
  asks first above 25 and keeps only failed ones picked after a partial failure; a pack take down says its stickers
  stay; Packs has a third tab, Archived and down. 260 admin tests pass. The worker no longer empties or archives a
  series draft whose key an editor typed (`d19b990`).

## 11. More from Sticker.ly (later, needs the phone free)
- **Known (docs/research/stickerly-live-tour.md 2.12):** Sticker.ly's Profile has a cover, avatar, Edit Profile,
  follower counts and four icon tabs: packs, private, liked, history (backed-up packs by month, each with Share).
  Empty tabs show a title and one line, no button.
- **Do:** look again on the phone at how it manages and adds stickers and packs and how many taps "Add to WhatsApp"
  takes; then give Mine the same shape: a short header (your counts, 18+ and vault state), tabs Packs, Stickers,
  Saved (liked), Sent (history), and "Add to WhatsApp" one tap from every pack row.
- **Done (12 Dec):** three of the four tabs are on the Profile tab as icon tiles — **Packs, Liked, Vault (private)** —
  each opening that view in Mine, and the counts tap through the same way; the Vault tile runs the same confirm
  Settings uses. The sticker sheet (shared by Mine and pack pages) got a prominent like heart.
- **Done (23 Dec):** the fourth tile, **Sent**, opens Mine on the stickers you sent from StickerDock, the newest send
  first (Mine has a Sent chip too). Checked on the phone. **Left:** Sticker.ly's history is backed-up packs by month,
  each with Share; StickerDock keeps no pack backups by month, so that shape waits on a backup design. Follower-style
  counts wait on accounts (point 16).

## 12. Plain app text (done)
- **Do:** no long dashes, no AI words (seamless, unlock, elevate and the like), sentence case, short labels that
  start with a verb, errors that say the fix. A test fails if a long dash comes back into app text.
- **Done (9 Dec):** Android and shared app text, plus the iPhone messages; `PlainAppTextTest` scans the UI files and
  `strings.xml`.
- **Done (10 Dec, `1d48014`):** a generated caption with an action in asterisks ("*wink*") is dropped; one such
  live 18+ caption was seen in Discover on the S24.

## 13. Logo, first run, 18+ in the top bar, engagement (doing)
- **Do:** a first run of at most 2 screens with Skip: pick what you like (moods, languages), then connect WhatsApp;
  stickers show from the first second. A moving sticker collage behind it instead of a video (a video delays the
  first sticker). 18+ as a chip in the top bar: turning it on asks to confirm age once (Play's rule), turning it off
  is one tap. Bigger icons with labels (48 dp touch targets). Fair engagement: a weekly "your sticker week" recap,
  new packs on a fixed day, a "for you" row. No tricks: India's 2023 dark-pattern rules ban false urgency, guilt
  wording, nagging and disguised ads.
- **Done (9 Dec):** the owner left the logo to us: **Stack** (a volt sticker with a peeled corner in front of a second
  one, no face), now the launcher icon (with a themed-icon layer), the in-app mark, the site icon, the admin favicon
  and the social preview image. First run: "Let's go" leads to one page (pick moods, optional 18+, Skip at the top),
  then Home with the picked moods first. 18+ is a switch in the top bar on every tab: on asks the age question, off
  is one tap. The Create sheet and the sticker sheet use our own drawn icons instead of emoji and text symbols, at
  26 to 34 dp. **For you (9 Dec):** a row on Home under your own stickers: Discover stickers for the moods picked
  on the first-run page, then for words that keep coming back on the stickers you send (2 sends or more), at most 3
  words, never a sticker you already saved or deleted, 18+ only after opting in. The line under the title says
  which words ("Based on chai · office"); See all opens Discover's search for the first word. No row when nothing is
  known yet. Tests: `ForYouTest`, `UiSnapshotTest.forYouShowsDiscoverStickersForThePickedMoodsAndSaysWhichWords`.
  **Welcome collage (9 Dec):** the three stickers behind "Let's go" now sway slowly, each on its own rhythm (2.7 to
  3.6 seconds, a few degrees and a few dp), and stand still when the phone's reduce-motion setting is on. Built and
  tested (201 shared and 62 Android tests); not yet looked at on the S24. The coral sticker's words are now dark
  ink, 6.6:1 where white was 2.8:1 (`ThemeTest.theWelcomeCollagesStickersCarryReadableWords`), seen in the desktop
  render of the welcome screen.
  **Weekly recap (9 Dec, `e0a22da`):** "Your sticker week" on Home once a week: how many stickers you used and
  saved, and your four most used (a tap opens one, a hold shares it). The week starts the first time Home opens, so
  it comes back on the same day; a quiet week (under 3 used) shows nothing; the card stays 3 days or until its X.
  No streaks, no reminders. Tests: `WeeklyRecapTest`, `LibraryTest.aWeekCountsUsedAndSavedStickersAndListsTheMostUsed`,
  `UiSnapshotTest.homeShowsYourStickerWeekAndItsXClosesItUntilNextWeek`.
  Still to do: new packs on a fixed day waits on your answer about the weekly release (point 1); look at the
  collage and the recap on the S24. **10 Dec:** the latest app is on the S24 (Home and Discover load); the collage
  shows only on a fresh install and the recap after a week of use, so neither could be seen without clearing the
  app's data, which is not done on the owner's phone.

## 14. Second WhatsApp without a laptop (next)
- **Found:** Samsung's Dual Messenger accepts listed messenger apps only, and the setup needs two adb commands.
  The StickerDock keyboard already works in the Dual Messenger WhatsApp with no setup.
- **Do:** test Android's Wireless debugging with Shizuku on the S24 to run the setup from the phone itself (works on
  paper, not yet proven for this command). Until then: use the keyboard there, or the one-time laptop setup.
- **Found (12 Dec, S24, Android 17 / SDK 37):** the qa build's companion was already installed in the Dual Messenger
  user (95), but `INTERACT_ACROSS_USERS` was only *requested*, never granted, so Profile said "1 of 2 ready". With
  the owner's OK it was granted from the laptop (`pm grant` for user 0 and `--user 95`). The WhatsApp page then
  showed WhatsApp and "WhatsApp · Dual Messenger" both **Ready** and the second-WhatsApp card "Ready": the
  cross-user path (WhatsApp's whitelist query in user 95, the companion probe) works on Android 17. Not done yet: a
  real add into the Dual WhatsApp (it goes through WhatsApp's own confirm, the owner's step).
- **Found (12 Dec, research): Shizuku may not work on the S24 today.** Official Shizuku 13.6.0 (latest, 25 May) names
  no Android 17 support, and RikkaApps/Shizuku#2180 (open, no maintainer reply) reports that on Android 17 apps
  authorised under 16 keep working but authorising a *new* one breaks (the authorised list comes up empty); forks
  (Shevery, Nightzuku, Shizuku+, thedjchi) claim fixes. A route with no extra app: StickerDock pairs with the
  phone's own Wireless debugging and runs the `pm` lines itself. libadb-android (dual GPL-3.0-or-later /
  Apache-2.0; the Apache option pulls an LGPL dependency; "never gone through a security audit") supports pairing and
  a TLS connect to the same device; dadb (Apache-2.0) has no wireless pairing, so it can't. **Decision (owner, 13
  Dec): self-pairing**, accepting the LGPL spake2-android dependency and the unaudited library.
- **Built (13 Dec): "Set it up on this phone"** in the WhatsApp tab's second-WhatsApp card (Android 11+). Start opens
  Developer options at Wireless debugging and starts a short foreground service (`DualSetupService`) that listens over
  mDNS for the pairing screen; a notification then takes the 6-digit code (Settings closes its pairing dialog when you
  leave it; split screen and the in-app field are the fallback). `DualSetupRunner` pairs and connects on 127.0.0.1 with
  a key that exists only in memory, runs only `DualSetup.commands` (package name + numeric clone id, checked; nothing
  typed reaches the shell; the code is never stored or logged), and checks each line's exit status. The computer setup
  stays as a fallback. Tests: `DualSetupTest`, `UiSnapshotTest.theSecondWhatsAppCanBeSetUpOnThePhone`.

## 15. Home screen: placement, closing, quickest way to stickers (doing)
- **Do:** stickers in the first screen; the cards (Find a reply, WhatsApp status, Tidy) get a close X (48 dp, top
  right) and stay closed; fewer words; mood chips bigger. A full review of every screen against the research
  (thumb reach, 48 dp targets, visible actions instead of hidden gestures) goes in docs/research.
- **Done (9 Dec):** Find a reply and the WhatsApp card on Home have an X (48 dp) in place of their arrow; a closed
  card stays closed (Undo in the message), and Settings → Appearance → **Home cards** shows them again. Test:
  `UiSnapshotTest.homeCardsCloseAndComeBackAndTheWhatsAppTabSaysHowToRemoveAPack`. The mood chips on Home and in
  Discover are bigger: 44 dp pills with a 22 sp emoji and 15 sp word, up from 34 dp (the same test checks the
  height). **Fewer words, stickers first (9 Dec):** Home's first screen shows 8 of your stickers (two rows of four)
  instead of one row to swipe; Home's fixed lines are shorter ("Paste a message, get a sticker reply"; "Keyboard
  on: stickers work in every WhatsApp"); the Settings icon is a cog, since the sliders read as a filter. Tests:
  `homeShowsEightStickersInItsFirstScreen`, `homeLabelsAreNotCutOffAtLargeFontSizes`.
- **Screen review (9 Dec):** Discover, Create, My stickers, a pack page and Settings on the S24; findings with
  priorities in docs/research/ux-review-2026-12-09.md (Screen by screen). Fixed the same night (`a311044`, seen on
  the phone): round icon badges instead of the word "Moving" and the ★ label, no grey boxes after a small pack's
  stickers, readable text on the violet, the 18+ chip in the 18+ magenta. Then, pushed and seen on the phone:
  Discover's still or moving filter as one Type chip beside Packs | Stickers (`eb7dc75`, as Sticker.ly does) and a
  visible Select on the pack page (`14b1b26`), then violet only for AI (`32cd096`) and **All** in place of
  "Trending" for Discover's first chip (`9d82180`). **Discover's order (done, 05:40, 9 Dec, `106a194`):**
  newest first had put whatever the last worker run made on top (11 uncaptioned photos in the first three rows).
  Each sticker now carries a rank (words on it, the AI's own pick, its sticker score), the public view adds a
  freshness bonus that fades over ten days, and the app sorts by that, then by date; seen on the phone.
  **Trending (done, 06:00, 9 Dec, `a78fc58`):** phones count saves, WhatsApp-tray adds and shares of Discover stickers
  without knowing who (a daily hash, deleted after 30 days); each worker run sums the last 7 days into
  `stickers.uses_7d`, and `feed_score` adds up to 20 points for it. **Small items (done, `5f066d8`):** a pack page
  shows its name once, the vault's second paragraph is behind "More about the vault", and the digest switch is
  hidden until digests are sent. **Hold hint (done, 01:00, 10 Dec, `a40b2b7`):** "Tap a sticker to open it, hold to
  share it." shows only until the first hold-to-share, as the screen review proposed; installed on the S24.

## 16. Accounts and uploads: everyone anonymous (owner, 9 Dec; uploads work live, 23 Dec)
- **Asked (the owner's words, 9 Dec):** "i ma pllanig to allow users to make accoutnt and like upload stickers
  andevryone will be anonyms rather than real accoutns so no one sis tracable"
- **Reading:** users can make an account and upload stickers; every account is anonymous, not a real identity, so
  nobody can be traced back to a person.
- **Done (23 Dec):** the app submits as an anonymous creator, no email; checked live with two users (STATUS.md).
- **Done (23 Dec):** worker runs take in uploads by themselves.
- **Done (23 Dec):** the same creator continues after the app restarts; checked on the S24.
- **Done (23 Dec):** "Your stickers" in the submit dialog lists a creator's uploads with one plain state each
  (`my_submissions()`, live). The reason is never shown, so nobody can probe the filters with it.
- **Left:** a CAPTCHA against junk accounts, and the app's email option (codes are sent since 23 Dec; signing in with one is not checked yet).

## 17. Sticker.ly reference pull: phone + pack pages (owner, 9 Dec; waits for the phone)
- **Asked (the owner's words, 9 Dec, entire message):** "so if i connect my phone and like give u fulla access for
  refernce data can u lke featch all the stickly app stckrs and packs for jsut refercne and like how groiping anf
  aother stuff is groiped and how a stickers logic should be there not gernic and like jsutfor refernce cna u
  downalod and keep in a db for refernce ? also i ma pllanig to allow users to make accoutnt and like upload stickers
  andevryone will be anonyms rather than real accoutns so no one sis tracable add this in todo md file dirctlt as how
  i ahev wrttend" (the accounts half is point 16).
- **Reading:** connect the phone with full access and fetch all of Sticker.ly's stickers and packs into a local
  database, for reference only: how they group, how a pack is organised, what sticker logic looks like there, not
  generic.
- **Decided (owner, 9 Dec):** "Phone + pack pages". Then, in the owner's words: "npt curently crerenlty jsut update in
  todo and like if u want do some resrch and psuh md file realted to that dont currently satrt impimnting as pgone
  is not cojnnected" (not now; update the TODO and do the research; do not start implementing while the phone is not
  connected).
- **Found (9 Dec):** the phone alone gives fragments (gallery saves, chat stickers, maybe a cache folder); Sticker.ly's
  own database and its sticker provider are closed to adb. The public pack page gives a pack's name, maker, 9
  preview stickers and 5 related packs, nothing more; their one open API call is the Status feed and it is empty.
  Terms: personal, non-commercial use only; the owner accepts the risk for a private, never-published reference set,
  as with Pinterest. Sources, terms, schema and the step-by-step procedure: docs/research/stickerly-reference-pull.md.
- **Do (when the phone is here, about 90 minutes, owner present):** read-only pull of the shared folders; a screen
  walk of the app by deep link and `uiautomator` dumps (never Add, like, follow, report, buy, share, settings, save);
  then the pack pages by code, two hops of related packs, into `work/stickerly-ref/stickerly.sqlite` (git-ignored).
  Nothing from Sticker.ly enters the repo or the catalogue.
- **Owner:** the seed searches (hindi, tamil, telugu, cricket, bollywood, office, savage, love, good morning,
  birthday?) and the crawl cap (300 pages suggested).

## 18. Anonymous accounts, usage insights, richer metadata, the whole Sticker.ly library, audience research, trending AI stickers (owner, 9 Dec; researched, nothing built)
- **Asked (the owner's words, 9 Dec, entire message):** "allow user annamlys accout only rather than by there name jsut id
  and a random name wouldl be chosoe if they wanna uploade there sickers like reddit and we can make something like
  spotify montly / yearly wrap or dating or matches by sticekrs usage or like ranking of packs and stickers ot
  lunderstnd there stickers usage and sugegst simailr stickers and also update the mesta data to give mroe info a image
  than current likemove name or song name also would be good and make movide based stickers racks. also plan to
  downlaod the netier sticker librabry of the stickerly manully thugh usb desugginfafn than add in db some how maybe my
  sticekr dock aplcation in the same phone and add these requriemnt to md fiel and start doig resrh whlike how genz ,
  in,asot and gen aplha would like theapp maybe suporot a cause and also likr trending topics like politecs, moveis and
  trendsing sticker direcctly made up torugh dffernt new ai keys or things le a poc for all the requiremnt curent add
  this rquirment in md file entierly and start a resrch of all the stuff i mentioed"
- **Reading, one line each:**
  - (a) Accounts are anonymous only: no real names; an account is an id plus a random name chosen for the user, and it
    is needed only to upload stickers, like Reddit. (Extends point 16.)
  - (b) Usage insights: a Spotify-style monthly or yearly "wrap"; "dating or matches" by sticker usage; rankings of
    packs and stickers; understand each person's usage and suggest similar stickers.
  - (c) Richer metadata per image than today: movie name, song name and more; movie-based sticker packs.
  - (d) Download Sticker.ly's entire sticker library by hand over USB debugging and put it in a database somehow,
    maybe through the StickerDock app on the same phone. (Extends point 17.)
  - (e) Research how Gen Z, "in,asot" (word unclear: millennials?) and Gen Alpha would like the app; maybe support a
    cause.
  - (f) Trending topics such as politics and movies, and trending stickers made directly through different new AI
    services ("AI keys"); a proof of concept for all of these requirements.
  - (g) Put all of this in the md file entirely and start the research.
- **Researched (9 Dec), one page each in docs/research; each ends with a resolution path and owner questions.
  Nothing is built until the owner picks.**
  - (a) anonymous-accounts.md: Supabase's anonymous sign-in fits the free plan. "No one is traceable" can mean no
    name, email or phone is collected or shown; it cannot mean no logs. Indian law still asks for registration data
    kept 180 days, CERT-In system logs for 180 days, and since 20 Feb 2026 takedown within 3 hours of an order.
  - (b) usage-insights-and-wrapped.md: monthly and yearly recaps can be built on the phone from the weekly card;
    rankings come from the anonymous counts already collected. Matching people by usage counts as a dating feature
    (18+ on Apple, strict age checks on Play); a "sticker twin" that returns stickers, not people, is the safe form.
  - (c) image-metadata-movies-and-songs.md: the worker's Groq models are current. Add film, dialogue, song and era
    fields with a confidence; the actor is credit only, because India's personality-rights cases target an actor's
    face, name and catchphrases used for gain. TMDB and IMDb data need an agreement for commercial use; Wikidata
    first.
  - (d) stickerly-library-import.md: the entire library sits on Sticker.ly's servers; the phone holds only the owner's
    own packs, and no USB route reaches Sticker.ly's private storage. The 8 Dec provider read got no answer; three
    read-only dumpsys lines settle why. Licensed or open libraries can seed a real catalogue instead.
  - (e) audience-genz-genalpha-india.md: humour and honesty win, forced slang loses; political causes rank last for
    "support a cause". Cricket, festivals and dialogue remakes are safe trend fuel; altered politician likenesses
    are the risky end (arrests in six states in 2025 and 2026).
  - (f) trending-ai-stickers-poc.md: a free proof of concept fits the worker's existing Cloudflare key (about 90
    images a day, $0) with Hindi captions drawn by the worker itself. Paid step: Nano Banana 3 at about $3.36 a day
    for 100. Every provider forbids politician and actor likenesses, and each AI sticker needs a visible label.
  - Raw notes behind all six pages, with a link per fact: docs/research/notes/2026-12-09/.

## 19. The owner's prompts of 9 Dec, word for word
Every message the owner sent on 9 Dec, in order, exactly as written.
1. "so if i connect my phone and like give u fulla access for refernce data can u lke featch all the stickly app stckrs
   and packs for jsut refercne and like how groiping anf aother stuff is groiped and how a stickers logic should be
   there not gernic and like jsutfor refernce cna u downalod and keep in a db for refernce ? also i ma pllanig to allow
   users to make accoutnt and like upload stickers andevryone will be anonyms rather than real accoutns so no one sis
   tracable add this in todo md file dirctlt as how i ahev wrttend"
2. "Phone + pack pages"
3. "npt curently crerenlty jsut update in todo and like if u want do some resrch and psuh md file realted to that dont
   currently satrt impimnting as pgone is not cojnnected"
4. "allow user annamlys accout only rather than by there name jsut id and a random name wouldl be chosoe if they wanna
   uploade there sickers like reddit and we can make something like spotify montly / yearly wrap or dating or matches by
   sticekrs usage or like ranking of packs and stickers ot lunderstnd there stickers usage and sugegst simailr stickers
   and also update the mesta data to give mroe info a image than current likemove name or song name also would be good
   and make movide based stickers racks. also plan to downlaod the netier sticker librabry of the stickerly manully
   thugh usb desugginfafn than add in db some how maybe my sticekr dock aplcation in the same phone and add these
   requriemnt to md fiel and start doig resrh whlike how genz , in,asot and gen aplha would like theapp maybe suporot a
   cause and also likr trending topics like politecs, moveis and trendsing sticker direcctly made up torugh dffernt new
   ai keys or things le a poc for all the requiremnt curent add this rquirment in md file entierly and start a resrch of
   all the stuff i mentioed"
5. "the subagents u send ca u lowere taahere model for reserch. kee the current finding if poosible contineu ur
   profecces whatevr u wher ewokring on thorugh"
6. "continue working where u left off"
7. "ontinue working where u ekt off"
8. "psuh all finding to repo and also the preomte i agveu in todo md file"
9. "add in todo list jsut do what i say absiclly th eproemt ei gave u"

## 20. Sticker quality: stickers, not memes (owner, 9 Dec; the check, the judge and the sources built 10 Dec; cut-out by default, restyle and grading not built)
- **Asked (the owner's words, 9 Dec):** "if u see the stikcers they are not basiclly stickers there are meems like
  funny image on top of etxt yeah meems can be stciekrly like some of the meems look greta as stickers but rest feel
  genric this s a boototale nec i am trying t solve since much time like. quality of the stickrs and content its
  genric soemthing and good like out of 20 only 4-5 ar good which is no so great experince and same for the genrating
  packs like the are g0ood but the qauility sttill remiang the bottle neck and the main cause i thing is like i am
  facing issue like if qualitu os not uptop the mark we are basiclly some renaodm app like an aisop content so we need
  to thing ., do resefch m, maybe try and think f the stickly content genration thy have user upaod but we eneed to
  maych that if u want i can buy a real waulity qpi key for gemini , claude , open ai or some other ai toool. and ths
  in todo list"
- **Found (read-only, 19:40 IST):** of 150 published stickers, 107 are pictures used as found, 43 carry our caption
  in meme bars, **0 are cut-outs**, 0 move; 55 are pictures the AI said to skip; 47 are Openverse or Wikimedia stock
  photos. Of the newest 48, about 6 work as stickers (single funny faces or characters), the owner's "4-5 of 20".
  The rest are multi-panel strips and charts (unreadable at chat size), captioned stock photos and plain photos.
  Two slips: "Je suis Charlie" (tragedy) and edited photos of the Prime Minister.
- **Cause:** the factory makes memes, not stickers. Sticker.ly's look is one subject cut out with a white outline
  and a few big words (its editor does this by default). Ours never cut anything out, publishes every picture, leans
  on stock photos, and never judges the finished sticker. Details: docs/research/sticker-quality-bottleneck.md.
- **Plan:** (A) an "is it a sticker?" check in analyze (panels, subjects, words, stock scene); (B) cut-out with a
  white outline by default for any single face or character (rembg is on the runner); (C) a judge of the finished
  sticker at 160 px against 20 good and 20 bad examples the owner grades; (D) restyle good faces with an image model;
  (E) reaction-face sources instead of stock photos; (F) the owner grades 20 a day, target 3 in 5 good.
- **Owner:** (1) stop publishing what is not a sticker (strips, charts, screenshots, paragraph memes, stock photos;
  kept, not deleted)? (2) buy a Gemini key with a monthly cap (recommended: one key judges and draws; about $45 to
  $90 a month at 100 judged and 30 restyled a day)? (3) grade 20 good and 20 bad once in the admin?
- **Owner (10 Dec), picked from the plan:** stop publishing what is not a sticker; check each sticker at chat size;
  collect reaction faces and ready-cut sticker pictures, not stock photos; and the AI judge, in the owner's words:
  "explore good model for cheaper proce and new ai like gm /kimi maybe google that have same capability like these
  calude and ope but lelss api cost". Also asked: "like what do u need to keep rules like the sticekly app basiclly i
  dont think has any restrication like differt user directly uplaod there stickerly i dont think they scan them all
  and stuff maybe there can be ban or rmeoval but they dont ave any restriction on uplaod and many image ofpm and
  other movdie chacters and perons are aviable there".
- **Done (10 Dec, 12:05 IST):**
  - **The check** (`pipeline/stickerfit.py`, `settings.sticker_fit`, on): a picture the AI says to skip, a text
    post, more than 12 words, a score under 5, or a stock photo scored under 8 is kept with its analysis, not
    published, not deleted. On the 177 stickers live that morning it would have kept back 70 (41 of the 47 stock
    photos), but only 19 of the newest 48: the vision model scores two-panel memes with small words 8 or 9.
  - **Chat size:** no pixel measure told good from bad on the newest 48 (detail that survives shrinking to 140 px
    was the same for both), so the chat-size check is the judge, which sees the sticker that small.
  - **The judge** (`ai/sticker_judge.py`, `imaging/chatsize.py`, `pipeline/gate.py`): one cheap vision model sees
    each finished sticker at chat size (a still on light and dark, a clip as three moments) and answers send or
    keep. It works with any OpenAI-compatible model, so a cheaper one is a setting. It runs only with the
    `JUDGE_API_KEY` secret. A sticker it would not send is not published; while it cannot answer, the run waits; a
    wrong key switches it off and the run says so. **Never run against a real model: there is no key yet.**
  - **Cheaper models** (`docs/research/cheap-vision-models.md`): Gemini Flash-Lite about $0.11 to $0.44 for 1,000
    stickers, with a free tier; Z.ai's GLM-4.6V-Flash is free and FlashX about $0.06; OpenRouter has free Gemma 4.
    Kimi is about 20 times dearer. None was tested on Hinglish stickers.
  - **Sources:** the worker no longer searches Openverse and Wikimedia for stills (`harvest.stock`, off). HandNavigate
    has seven new Pinterest topics (migration 007): reaction faces, funny expressions, Bollywood reactions, Indian
    meme faces, cartoon reactions, ready-cut sticker pictures, WhatsApp stickers.
- **Hidden (10 Dec, 12:27 IST; owner: "Yes, hide them"):** the 70 live stickers the check would have kept back
  (62 the AI said to skip, 5 with too many words, 3 stock photos) are `hidden` with
  `hidden_reason = 'not_a_sticker:<why>'`. Discover shows 107 stickers; the four public packs stay public with 8,
  6, 11 and 10 stickers. Nothing was deleted. To bring one back: admin → Stickers → status **Hidden** → Restore
  (one, or select several and "Restore N"). Their 67 source pictures still read `used`, so the collector's learning
  still counts them as pictures that worked.
- **Done (23 Dec):** (B) is a switch, off: admin → Settings → Sticker recipes → "Cut out faces, cartoons and animals
  by default" makes a reaction, cartoon, animal or baby picture a cut-out with a white outline instead of a captioned
  card. (F) the admin sticker drawer has **Your grade** (Good / Bad) and today's good share against the 3-in-5 target,
  kept in its own `sticker_grades` table.
- **Not done:** turning (B) on (look at a few cut-out samples from a worker run first; rembg is not on the owner's
  PC); (D) restyle with an image model; feeding the owner's grades to the judge as its 20 good and 20 bad examples.
- **Owner to do for the judge:** make a free Gemini API key at aistudio.google.com (or a Z.ai key), then GitHub →
  stickerlyv2 → Settings → Secrets and variables → Actions → New repository secret, name `JUDGE_API_KEY`. For
  another model also set the variables `JUDGE_MODEL` and `JUDGE_BASE_URL`. Set a monthly spending cap at the provider.
- **On the rules:** ours are already close to Sticker.ly's. Film characters, actors and politicians are allowed as
  reaction stickers. Six things are never published (docs/CONTENT_POLICY.md): explicit sexual material, sexual
  content about a real person, a child in adult content, hate, people protected by a court order, jokes about
  victims and false claims about real people. Sticker.ly hosts what its users upload; here the app itself chooses
  and publishes, so the app is the publisher.

## 21. Owners never upload (owner, 10 Dec; replaced on 23 Dec by bulk upload in the admin, AGENTS.md)
- **Asked (the owner's words, 10 Dec):** "add this to todo list so basiclly as app owners we cant and should ot make
  liek addd the bad stickers make usere naomimsus and make differnt suers accoutn to uaaod this stickers rather than the
  admin acc"
- **Reading:** the people who run the app do not add stickers from the admin account, good or bad. Every upload comes
  from a separate anonymous user account, as point 16 describes. The admin account is for review and removal only.
- **Status:** not started; nothing is built. No code changes the admin upload path yet.
- **Owner:** does this rule cover the stickers the AI worker makes and publishes itself (point 20), or only uploads a
  person makes? And should the owner's own uploads, if any, go through an anonymous account like anyone else's?

## 22. Codex runs more of sticker making: tune it until it meets the requirements (owner, 10 Dec; to do)
- The GPT editor runs on the Oracle VPS with the owner's ChatGPT login (GPT-6.2-Sol, reasoning low): news trends,
  the daily review, and GPT captions (built, off). The owner wants Codex to take over more parts, so its results
  must be tuned against the requirements: stickers not memes, readable at chat size, short Hinglish lines, sharper
  18+ within the hard rules.
- The ordered to-do list is in docs/GPT_EDITOR.md, "Making Codex's results better": pin the model, a graded test set,
  compare models, versioned prompts, bigger tiles, the review in the admin, learn from use, then GPT captions on.

## 23. An old laptop as a home server (owner, 10 Dec; researched, nothing done)
- 4 GB RAM, 1 TB disk, weak battery: Ubuntu Server 24.04 LTS, lid closed, charger plus spike guard and a small UPS
  (no stabiliser needed), Tailscale to reach it. A second machine next to the Oracle VM, not a replacement.
- Research and the to-do list: docs/research/home-server-old-laptop.md.

## 24. Free AI services next to GPT: Gemini, Cloudflare and NVIDIA (owner, 10 Dec; step 1 LIVE, steps 2-4 next)
- **Asked (owner, 10 Dec):** use Cloudflare Workers AI (FLUX.2 klein 4B), NVIDIA's API catalogue and Gemini 3.1
  Flash-Lite for free, next to the Codex subscription, to assign metadata to pictures and for other AI jobs.
  Research: docs/research/free-ai-providers.md (limits, terms and sources, read 10 Dec).
  **Owner setup for all three: docs/AI_SERVICES_SETUP.md** (which key to make, where it goes).

### Who does what once this is built
| Service | Cost | Job in the factory | Runs on |
| --- | --- | --- | --- |
| Groq (today) | free/paid keys | first look at every picture (analyze), the caption writer's fallback | GitHub Actions |
| GPT via Codex (today) | the owner's ChatGPT plan | trends from the news (Luna), captions (Sol), the nightly review (Terra) | Oracle VPS |
| Gemini 3.1 Flash-Lite | free tier | **metadata**: search words, mood, occasion, text on the picture, a second opinion on the 18+ and child flags | GitHub Actions |
| Cloudflare Workers AI | free 10,000 neurons a day | **pictures**: FLUX.2 klein 4B restyles and new stickers; Llama 3.2 vision as the metadata fallback; text embeddings for search and repeats | GitHub Actions |
| NVIDIA API catalogue | free for prototyping only | **tests only**: compare image editors (Qwen-Image-Edit, FLUX Kontext), OCR and its content-safety model before choosing; never in the live pipeline (its terms forbid production use) | the owner's PC |

The hard rules stay in our code. Whatever a provider says, the worker's own checks run after it: explicit
content, children, real people, protected people, slurs. No provider's filter replaces them.

### Step 1: metadata with Gemini (first, because search and Discover need it most) — LIVE 10 Dec (verified)
- **Done (commit after this):** `ai/metadata.py` (OpenAI-compatible Gemini client, JSON answer, `ai_calls`
  provider `gemini`, the sticker-judge error split); a `metadata` stage (runner, after analyze, before create)
  and a `metadata` CLI command; `settings.metadata` (enabled/per_day/backfill, off by default); Env `GEMINI_*`;
  `sources_missing_metadata`/`stickers_of_source` on both stores; 21 unit tests. Enrich is a no-op until the key
  is set and `enabled` is turned on. Owner: make the key (docs/AI_SERVICES_SETUP.md), then I turn it on small.
- Still to do once it runs with a real key: tune the prompt on 30 labelled pictures; have create read
  `analysis.metadata` for richer sticker tags at creation; backfill the 116 live Discover stickers.

_Original plan:_
- **What it fills, per picture:**
  - search words in Hinglish and English (for example "gussa, angry, naraz");
  - mood, occasion (Monday, salary day, exams, Diwali), and the chat situation it answers;
  - the exact words on the picture and their script (Latin or Devanagari);
  - a short description, and emoji suggestions;
  - meme template name when it is one;
  - a second opinion on `nsfw`, `minors_likely`, `real_person`.
- **Where it goes:** a new `metadata` part of `source_images.analysis` (no migration: the analysis is JSON).
  Published stickers get it in `tags`, `emojis` and `search_text`, so the app's search finds them.
- **When the two disagree on safety:** the stricter answer wins (child or explicit from either one blocks or
  holds the picture).
- **Backfill:** the 116 live Discover stickers first, at a few dozen a day, so search improves for what is live now.
- **Privacy:** Gemini's free tier uses what we send to improve Google's products. Send only collected public
  pictures; never users' own uploads, the 18+ vault or anything from a user's phone.
- **Budget:** a settings row `metadata` (on/off, pictures a day, which provider). Gemini's free limits are not
  published, so the stage stops for the day on the first rate-limit answer and says so in its run summary.
- **Code:** `ai/gemini.py` (OpenAI-compatible endpoint, JSON schema answers), a `metadata` stage after analyze,
  `ai_calls` rows with provider `gemini`.
- **Tests:** a fake Gemini in the tests; then 30 labelled pictures (Hinglish text, Devanagari, clothed 18+ jokes,
  a child, a real person), scored against Groq's analysis before it goes live.
- **Owner to do:** make a free key at aistudio.google.com, add it as the GitHub secret `GEMINI_API_KEY`.

### Step 2: Cloudflare as the fallback and for search — BUILT 10 Dec (fallback live, pending CF 403 fix)
- **Metadata fallback:** Llama 3.2 11B vision when Gemini is out for the day (about 500 pictures a day inside the
  free neurons, zero data retention).
- **Embeddings** (`bge-m3`, text): one vector per caption to spot near-repeat captions across stickers, and "more
  like this" in Discover later. Stored in a new table only when that feature is built (an additive migration).
- **Owner to do:** a free Cloudflare account; its account ID and an API token with Workers AI permission, as the
  GitHub secrets `CLOUDFLARE_ACCOUNT_ID` and `CLOUDFLARE_API_TOKEN`.

### Step 3: new pictures with FLUX.2 klein 4B (TODO 20 D, restyle)
- **Restyle:** a photo becomes a cartoon or sticker-art version of the same moment (clean outline, plain
  background), for pictures that are good moments but poor stickers (busy background, low quality, too small).
- **Remake:** a meme template redrawn cleanly when the only copy we have is blurry.
- **Never:** a real, identifiable person restyled into anything sexual; nudity of any kind; removing a watermark or
  credit; copying an artist's style by name. Restyled stickers carry the AI-generated label and the source credit.
- **Volume:** about 300 stickers a day inside the free neurons (shared with Step 2). Start with 10 a day.
- **Checks:** every new picture goes back through the same analysis and safety checks as a collected one before it
  can publish; the GPT review sees them that night.
- **Tests:** 20 restyles judged by the owner in the admin before it runs daily.

### Step 4: NVIDIA, tests only
- On the owner's PC with a free developer key (never in GitHub secrets): compare Qwen-Image-Edit and FLUX Kontext
  against FLUX.2 klein on the same 20 pictures, OCR models on Devanagari captions, and the Nemotron content-safety
  model as a possible second safety check. Whichever wins moves to a provider whose terms allow production use.

### How we know it works
- Search: share of app searches that find a sticker, before and after the metadata backfill.
- Safety: zero stickers published that the stricter of the two opinions flagged.
- Restyle: the owner keeps at least 15 of the first 20.
- Cost: `ai_calls` per provider per day stays inside each free tier; the run summary says when a tier ran out.

## 25. Like stickers; liked stickers on the profile (owner, 11 Dec; built 12 Dec, STATUS)
- **Asked (the owner's words, 11 Dec):** "adding a like feature in app so we can like and add stickers into our like
  section of profile"
- **Reading:** a Like (heart) on every sticker: the Discover sticker page, pack pages, Mine, Home rows and search.
  Since a tap opens a sticker and a hold shares it (point 8), Like sits on the sticker page and in the sticker's
  menu. Liked stickers gather in a **Liked** section of the new profile page (point 26); tapping the heart again
  unlikes.
- **Already there:** Mine has a favourite (star) for the phone's own stickers and a Saved list for Discover stickers
  saved into the library (points 5, 8, 11). Point 11 already planned a Saved (liked) tab in Sticker.ly's shape.
- **Suggested shape:** one heart for both kinds. A Discover sticker is liked by its id without downloading it; a
  local sticker's like replaces the star. Likes live on the phone first; once anonymous accounts exist (point 16) they
  sync, and Discover can count likes to rank stickers and packs (point 18, "ranking of packs and stickers").
- **Status:** done (12 Dec). The sticker sheet (shared by Mine and the pack pages) now carries a **prominent like
  heart** on the sticker itself, sharing one state with the Like action; Discover stickers keep `RemoteLikeButton`.
  Liked stickers gather in Mine's **Liked** filter (local favourites + Discover likes), reached from the Profile's new
  **Liked** tile and the Likes count. One heart stands for the favourite — the local favourite flag is what the heart
  toggles (no separate star shown). `profileTabsOpenLikedAndTheVault` covers Profile → Liked. **Left (owner calls):**
  whether to show like counts on Discover, and cross-device sync once accounts exist (point 16/18).

## 26. Replace the WhatsApp tab with a profile page (owner, 11 Dec; built 12 Dec, STATUS)
- **Asked (the owner's words, 11 Dec):** "rmve the amobile app last tab of the whataspp and we willl add suers page
  there where user can make and updaets packs and see like stickers and otehr stuff basic stuff simarl to liek
  stickely app"
- **Today:** the bottom tabs are Home, Discover, Mine, WhatsApp (`HomeTab` in
  `app/shared/src/commonMain/kotlin/app/stickerdock/ui/Root.kt`). The WhatsApp tab holds: which WhatsApps are ready
  (personal, Business, Dual Messenger), the packs offered to WhatsApp ("N of 10") with remove, the StickerDock
  keyboard switch, and "Remove a pack from WhatsApp" (point 6).
- **Do:** the last tab becomes **Profile**, in Sticker.ly's shape (point 11; docs/research/stickerly-live-tour.md
  2.12): a header (anonymous name and picture, counts of packs, stickers and likes), then tabs **My packs** (make a
  pack, rename, change the cover, add or remove stickers, reorder, delete, Add to WhatsApp in one tap), **Liked**
  (point 25) and **Sent** (history), plus a way into Settings.
- **Keep the WhatsApp tab's jobs:** move them to a WhatsApp row on the profile or in Settings, so the readiness check,
  the keyboard switch, the pack count and the remove help stay one or two taps away.
- **Overlap with Mine:** Mine already lists packs and stickers. Sticker.ly has no separate "mine": the profile is the
  library. Decide whether Mine folds into Profile (tabs then: Home, Discover, Profile, with Create as the + button).
- **11 Dec first cut (`93758b2`):** folded Mine into Profile — tabs became Home · Discover · (+) · Profile, Profile = a
  header over the library.
- **Owner decision 12 Dec (reverses the fold):** keep **both** tabs. Nav is **Home · Discover · (+) · Mine · Profile**
  with the (+) centred (four tabs auto-centre it in `DockBar`). **Mine** = the library (My stickers / packs / Liked).
  **Profile** = a real page that **majorly mirrors Sticker.ly**: editable avatar (a photo picker), editable display
  name, counts, Settings and the rest. Also: the **18+ switch and the Settings gear move off every page's top bar onto
  the Profile page only** (declutter Home/Discover/Mine, like Sticker.ly, where that lives on the profile).
- **Sticker.ly profile, inspected on the S24 (12 Dec):** cover banner with bell / share / ⋮ top-right; a large circular
  avatar overlapping it; an **Edit Profile** pill; username + display name; **Followers / Following**; a four-icon tab
  row (packs ☰ · private 🔒 · liked ♡ · history 🕐) over the content; empty state "You don't have any stickers yet."
  Its nav is Home · Search · **Create (+ centred, filled)** · Fonts · **Profile (the avatar photo is the tab icon)**.
  We are anonymous/offline, so we mirror the top (cover + avatar + name + counts + edit) and put our own action rows
  (WhatsApp, Settings, Backup, 18+, vault) where Sticker.ly shows public content tabs.
- **New owner items (12 Dec):**
  - **Mine selection:** long-press a sticker to enter multi-select (Sticker.ly style); drop the chip-row "Select"
    button (it crowds the row). This moves single-share from hold → tap-then-share (changes the 9-Dec hold-to-share
    decision for the Mine grid; pack pages still hold-to-share for now).
  - **Discover is empty on the phone:** not a UI bug — the qa build ships with no feed URL (`discoverUrl` /
    `discoverAnonKey` default empty → `BuildConfig.DISCOVER_URL/ANON_KEY` empty → "Discover is warming up"). To see live
    stickers, build with the local Supabase URL + publishable key (stays in `.env`, never committed). Offered to wire.
- **Status:** done (12 Dec) — nav (Home · Discover · (+) · Mine · Profile, centred +), the Sticker.ly-shaped Profile
  (cover, avatar photo picker, editable name, counts, WhatsApp / My stickers / Settings rows), 18+ and Settings moved
  to the Profile header only, and long-press-to-select in Mine (Select button dropped). 222 JVM tests pass; verified on
  the S24 Ultra. See [STATUS.md](STATUS.md).
- **Done (12 Dec):** "Edit profile" now mirrors Sticker.ly's Edit Profile — the display name plus **Add / Change photo**
  and **Remove photo** (shown once one is set). New `HostActions.removeAvatar`, implemented in `AndroidHost`; test
  `theProfilePhotoCanBeChosenAndRemoved`.
- **Done (12 Dec, on-device):** the avatar now overhangs the cover and the profile photo is the Profile tab's dock
  icon — both Sticker.ly touches, walked on the S24. The earlier nice-to-have list for the Profile is cleared.

## 27. Bug: a sticker opened from another sticker's page starts scrolled down (owner, 11 Dec; fixed 11 Dec, STATUS)
- **Reported (the owner's words, 11 Dec):** "when i open a sticker and nest open a sticker i founf in taht tab the page
  open below and not from the top hwich is wred"
- **Where:** a sticker's page, then a sticker from its "More like this" row: the new page opens part way down, not at
  the top.
- **Likely cause (read from the code, not yet checked on the phone):** `Root.kt` opens a Discover sticker with
  `nav.navigate(RemoteStickerRoute(id)) { launchSingleTop = true }`. When the top page is already a sticker page,
  single-top reuses that page for the new id instead of stacking a new one, so the grid in `DiscoverStickerPage.kt`
  (a `LazyVerticalGrid` with no scroll state tied to the sticker) keeps the old scroll position. The same reuse
  probably makes Back skip the previous sticker, though the page's own comment says Back returns to it.
- **Fix:** stack a new page for a different sticker (keep the double-tap guard by skipping only when the top page
  already shows the same id), or key the grid state to the sticker id so a new sticker starts at the top. Check pack
  pages (`DiscoverPackPage.kt`, `PackScreen.kt`) and Mine's sticker sheet for the same thing.
- **Test:** a `DiscoverFlowTest` case: scroll down, open a related sticker, it starts at the top, Back returns to the
  first sticker. Then the S24.
- **Fixed (12 Dec):** the sticker path was already correct and covered by
  `relatedStickersStartAtTheTopAndBackRestoresThePreviousScroll`. The bug was on **pack** pages: `openRemotePack` used
  `launchSingleTop`, so a related pack reused the one pack page — keeping the old scroll and making Back skip the pack
  it came from. It now mirrors `openRemoteSticker` (stack a new page for a different pack, ignore a repeat tap on the
  same one), so a related pack opens at the top and Back returns to the first pack. New test
  `aRelatedPackOpensItsOwnPageSoBackReturnsToTheFirstPack`; whole `:shared:jvmTest` passes. **Not yet** re-checked on
  the S24 (phone disconnected).

## 28. The reply finder (reply to a chat, screenshot, text message) cannot be found (owner, 11 Dec; built 11 Dec, STATUS)
- **Reported (the owner's words, 11 Dec):** "the reoly to caht , scheeshot , etxt message cant be seen in any page"
- **What it is:** Find a reply (`FindReplyScreen.kt`): type or paste the message you got, or pick a screenshot
  (read on the phone by `ScreenshotText.kt`), choose a tone, get stickers to answer with (`ReplyMatch.kt`).
- **Why it is hidden (from the code):** its only door is the reply banner on Home (`ReplyBanner` in
  `ReactionHome.kt`). The banner has a close button; once closed (`home_reply_closed`), the only way back is the
  home-cards switch in Settings, which nobody will find.
- **Do:** a permanent door that cannot be closed: a "Reply to a chat" button by Home's search, in the Create (+)
  menu and on the profile page (point 26). Also let Android's share sheet send text or a screenshot to StickerDock
  and open the reply finder with it.
- **Test:** a UI test that the reply finder opens from each door with the banner closed; then the S24.
- **Done (12 Dec):** the finder already had permanent doors — a **"Reply to a chat"** button by Home's search and a
  **Reply to a chat** row in the Create (+) menu, plus Android's share sheet (shared text / screenshot opens it) —
  all covered by `replyIsAvailableFromHomeAndCreateEvenAfterClosingTheWhatsAppCard` and
  `sharedChatTextOpensFromLaunchAndANewScreenshotReplacesIt`. Added the last one the owner listed: a **Find a reply**
  row on the **Profile** page, now asserted in the same test. `:shared:jvmTest` passes. Not yet re-checked on the S24
  (phone disconnected).
