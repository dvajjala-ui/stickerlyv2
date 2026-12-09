# Usage insights and wrapped: recaps on the phone, ranks from counts

**Status (9 Dec 2026):** asked by the owner on 9 Dec 2026 as TODO point 18(b): "something like spotify montly / yearly
wrap or dating or matches by stickers usage or like ranking of packs and stickers to understand their stickers usage
and suggest similar stickers". Research only. Nothing is built beyond what "How it works today" lists: the weekly
"Your sticker week" card, Home's "For you" row, Discover's anonymous use counts and stored rank, the tag-based
`related_*` functions and the worker's collection-side taste profile. The notes behind this page are in
`work/research_notes/StickerDock owner asks 9 Dec/usage_insights.md` (compiled 9 Dec 2026, web only). Short answer:
monthly and yearly recaps can be computed on the phone from counters the library already keeps, with nothing new
leaving the device; rankings can come from the counts the server already has, shown only above a minimum count;
similar stickers can start from the metadata the worker writes and move to image-text embeddings within the free
Supabase plan; matching real people by usage would rate the whole app 18+ on the App Store, needs an age gate that
Google says a self-declared switch may not satisfy, and collides with India's ban on behavioural monitoring of
under-18s, so the notes point to a "sticker twin" that returns stickers, not people. No proof of concept until the
owner picks from the resolution path.

## Problem

The owner wants four things from one source, sticker usage: a Spotify-style monthly or yearly recap, "dating or
matches" between people with similar usage, rankings of packs and stickers, and "suggest similar stickers". The
constraints are fixed. StickerDock has no accounts; point 18(a) would add anonymous accounts, and only for uploading.
The audience is WhatsApp users in India, and **WhatsApp admits 13-year-olds outside Europe**, so 13-to-17-year-olds
are in the audience ([WhatsApp Terms](https://www.whatsapp.com/legal/terms-of-service)). The backend is a free
Supabase project. The hard rules of `AGENTS.md` apply: no real identity, nothing that identifies a person from usage,
the 18+ lane stays age-gated, and no paid service without the owner's approval. The four asks split by where the
data must live: a personal recap needs one person's full history (the phone has it, the server must not); a ranking
needs everyone's counts (the server has them, under rotating hashes); similarity needs neither; matching people needs
per-person profiles on a server, which is the one thing the rules forbid.

## How it works today

There are no accounts. Every per-person number lives on the phone, and the server only sees counts under hashes that
change every day. The library keeps **one counter per sticker**, `use_count`, and one timestamp, `last_used_at`
(`app/shared/src/commonMain/sqldelight/app/stickerdock/db/Library.sq`, `markUsed`), incremented by the keyboard when
a sticker is sent and by the share flow when a share succeeds. There is no per-use log: the library knows how many
times a sticker was ever used and when it was last used, not on which days. Vault stickers never count.

The weekly card is `app/shared/src/commonMain/kotlin/app/stickerdock/ui/WeeklyRecap.kt`, with its rule tested in
`WeeklyRecapTest.kt`. It is computed on the device from the library's own database, with two preference keys
(`recap_since`, `recap_shown_at`). The week starts the first time Home opens and rolls on the same weekday. After a
week ends, Home shows "Your sticker week": one line, "You used 12 stickers and saved 3 new ones", and the four most
used stickers (a tap opens one, a hold shares it). "Used" means **distinct stickers whose last use fell in the week**;
a sticker sent ten times counts once. "Saved" counts stickers created in the week. The top four are ordered by
`use_count`, then `last_used_at`. A quiet week, under 3 used, shows nothing. The card stays 3 days or until its X,
then the next week starts; weeks that ended while the app was closed are skipped, a clock that went back restarts the
week, and turning 18+ off hides adult stickers. No streaks, no reminders (TODO 13, commit `e0a22da`). Home's "For
you" row is the only "suggest similar" today: Discover stickers for the moods picked on the first-run page, then for
words that keep coming back on the stickers you send (2 sends or more, at most 3 words), never a sticker already
saved or deleted, 18+ only after opting in. The words are found on the device.

What the phone tells the server is in `app/shared/src/commonMain/kotlin/app/stickerdock/discover/DiscoverClient.kt`:
`countUse(stickerId, kind)` with three kinds, `save` (saved to the library), `whatsapp` (put in the WhatsApp tray)
and `share`, called from the send-first flow, best effort. The server side is
`backend/supabase/migrations/20261209000003_discover_trending.sql`. `count_sticker_use` counts only published
stickers, stops at 1,000 uses per sticker per day, and stores a row keyed by a hash of the moderation secret, the
sticker, the caller's address and the day. One person counts **once per sticker per kind per day**, nothing links a
person's uses across stickers or days, and no account, device id or address is stored. Rows older than 30 days are
deleted whenever `refresh_sticker_uses()` runs, which the worker does once per run
(`backend/worker/stickerworker/pipeline/uses.py`); it writes each sticker's distinct users of the last 7 days into
`stickers.uses_7d`. The table has no read policies: only the two functions touch it.

Discover's order is the sum of three parts. The worker stores a **rank from 0 to 30** per sticker
(`backend/worker/stickerworker/pipeline/rank.py`, `feed_rank`): 10 when the sticker carries words, 10 when the AI
chose the picture (a recipe other than "skip" and a sticker score of 3 or more), plus the AI's sticker score; a
sticker without a rank counts as 15 (`20261209000002_discover_rank.sql`). The view `discover_stickers` adds a
freshness bonus of 10 on the day of publication, one less each day, and a popularity bonus of 4 points per doubling
of `uses_7d`, at most 20 (1 use 4, 3 uses 8, 7 uses 12, 31 or more 20), and exposes `uses_7d`. The app sorts by
`feed_score`, then date, then id. Packs are listed newest change first; **packs have no use counter** of their own.

"Related" today means metadata overlap, no usage and no embeddings (`20261208000001_discover_search_related.sql`).
`related_stickers` orders other published stickers by shared tags, then same category, then same source image or a
shared published pack; `related_packs` by same series, same category, then shared sticker tags; search v2 adds
one-typo tolerance. All are security invoker and never hand an adult row to a caller without `include_adult`.

The worker's taste profile (`backend/worker/stickerworker/pipeline/taste.py`) is about collection, not people: it
learns which collector, site and topic yield stickers (a Beta prior and a lower bound so 2 of 2 never beats 34 of
40), keeps an avoid list, and turns the situations, moods and tags of used sources and published stickers into
searches, over a 45-day window with a 14-day half-life. Its docstring says there are no embeddings: the
`embedding vector(384)` columns on `source_images` and `stickers` exist from the core migration but are empty on the
live project, and `grouping.py` keeps `embedding_group()` as a seam for a future clusterer. Fingerprints
(`backend/worker/stickerworker/pipeline/fingerprints.py`) are the takedown index, sha256, source URL and a perceptual
hash within 8 bits (6 for rendered stickers), plus `nearest()` for near-duplicate lookups;
`docs/research/deduplication.md` records the same dHash/pHash in the app and the worker. For the store,
`docs/PLAY_STORE_LAUNCH.md` plans a data-safety form saying no account and no personal data collected.

## What competitors and research say

**Spotify Wrapped** is a once-a-year, pre-computed story carousel over a Jan 1 to about mid-November window
([AP via ABC7, Dec 2025](https://abc7news.com/amp/post/time-unpack-spotify-wrapped-heres-how-music-streamer-compiled-2025-recap/18245154/)).
The 2025 edition reached **200 million engaged users in 24 hours and 500 million shares on day one**, with India named
among its growth markets ([Music Week, 4 Dec 2025](https://www.musicweek.com/digital/read/spotify-wrapped-2025-was-biggest-ever-with-200-million-engaged-users/093178)),
after users panned the 2024 edition and Spotify retooled it with labels and comparisons
([Fortune, 3 Dec 2026](https://fortune.com/2026/12/03/spotify-wrapped-2026-bad-bunny-marketing/)). The 2026 edition,
out on 2 Dec 2026, added **Audio Twin**: an anonymous pairing with a listener in another country, matched on two
artists, showing the twin's age, star sign, city and listening times, with no way to make contact
([The Tab, 2 Dec 2026](https://thetab.com/2026/12/02/as-people-demand-to-contact-their-audio-twin-spotify-wrapped-explains-how-it-works)).
Within a day a third-party site claimed 95,000 sign-ups from people uploading their twin's card to find each other,
with no real age verification ([TechCrunch, 2 Dec 2026](https://techcrunch.com/2026/12/02/someone-made-a-website-to-help-you-find-your-spotify-wrapped-audio-twin/));
an 18+ rule for Audio Twin is reported only in secondary coverage (not verified).

**The imitators repeat one format** and differ in one lever each. Duolingo's design history is the most useful:
adding the learner's **XP percentile to the share card raised shares**, but because the top 10% produced more than
half of all shares, Duolingo added "learner styles" so everyone had a label, which "significantly boosted share
rates"; lessons and time rose after the recap, without figures
([Duolingo Blog, 8 Dec 2022](https://blog.duolingo.com/year-in-review-behind-the-scenes)). Strava's Year in Sport
needs at least three activities, gives "Top X%" badges (Rare = top 10%, Legendary = top 2%), shares one image per card
and has toggles to hide comparisons ([Strava Support](https://support.strava.com/hc/en-us/articles/22067973274509-Your-Year-in-Sport)).
Apple Music has run a monthly Replay since 20 Feb 2024, for users who "listen to enough music"
([TechCrunch](https://techcrunch.com/2024/02/20/apple-music-introduces-a-monthly-version-of-replay)). Sticker.ly's
site shows sample packs with creator names and **no counts, no trending section and no recap**
([sticker.ly](https://sticker.ly/)). **No source publishes a measured retention effect of a monthly or weekly recap.**

**Store definitions decide what a recap must declare.** Apple: "Data that is processed only on device is not
'collected' and does not need to be disclosed"; "Product Interaction" and "Device ID" are declarable categories
([Apple App Privacy Details](https://developer.apple.com/app-store/app-privacy-details/)); guideline 5.1.2(iii)
forbids attempts to identify anonymous users from anonymised data
([App Store Review Guidelines](https://developer.apple.com/app-store/review/guidelines/)). Google: "'Collect' means
transmitting data from your app off a user's device"; "User data collected pseudonymously must be disclosed"; "App
interactions" is the usage category and "Device or other IDs" covers identifiers of a device or app
([Play Console Help](https://support.google.com/googleplay/android-developer/answer/10787469)). For aggregate counts
without identity, Apple's local differential privacy keeps only histogram entries above a threshold
([Apple ML Research, 2017](https://machinelearning.apple.com/research/learning-with-privacy-at-scale)) and Google's
public k-anonymity example uses **k = 50** ([Google](https://policies.google.com/technologies/anonymization)).
India's DPDP Act section 9 requires verifiable parental consent for anyone under 18 and bars "tracking or behavioural
monitoring of children" ([dpdpa.com s.9](https://dpdpa.com/dpdpa2023/chapter-2/section9.html)); the Rules were
notified on 14 Nov 2025, the children's obligations apply after 18 months (mid-2027), and penalties reach INR 2.5
billion ([India Briefing, 17 Nov 2025](https://www.india-briefing.com/news/dpdp-rules-2025-india-data-protection-law-compliance-40769.html)).

**Rankings.** Tenor's `featured` feed updates through the day and its `registershare` call feeds shares back into
ranking ([Tenor API docs](https://developers.google.com/tenor/guides/endpoints)). Neither store has a leaderboard
rule beyond anti-manipulation and not displaying platform identifiers
([App Store Review Guidelines](https://developer.apple.com/app-store/review/guidelines/)). The reusable formulas:

| Formula | Form | Source |
| --- | --- | --- |
| Hacker News | (votes − 1)^0.8 / (age_hours + 2)^1.8 × penalties | [righto.com, 2013](https://www.righto.com/2013/11/how-hacker-news-ranking-really-works.html) |
| Reddit hot | ln(votes) − age_seconds / 19543 (use ln(votes + 1) to avoid log of zero) | [Evan Miller](https://www.evanmiller.org/deriving-the-reddit-formula.html) |
| Wilson lower bound | rank a ratio (positive actions per view) by its lower confidence bound, z = 1.96 | [Evan Miller](https://www.evanmiller.org/how-not-to-sort-by-average-rating.html) |
| Discover today | rank 0–30 + freshness (10, fading over 10 days) + min(20, 4·log2(1 + uses_7d)) | `20261209000003_discover_trending.sql` |

**Similar stickers.** SigLIP 2 (20 Feb 2025) offers multilingual image-text encoders from ViT-B (86M parameters) to
1B, with "much better multilingual understanding" than SigLIP ([arXiv 2502.14786](https://arxiv.org/abs/2502.14786));
the So400m variant gives 1,152-dimensional vectors with a CPU backend
([Hugging Face](https://huggingface.co/openEuler/siglip2_so400m_patch14_384)). Google's Vertex
`multimodalembedding@001` returns 1,408 dimensions by default; its price was not captured
([Google Cloud](https://docs.cloud.google.com/vertex-ai/generative-ai/docs/model-reference/multimodal-embeddings-api)).
The Supabase Free plan gives **500 MB database, 1 GB file storage, 5 GB egress, 50,000 monthly users, 500,000 Edge
Function invocations, two projects, shared CPU with 500 MB RAM, and pauses a project after one week of inactivity;
Pro starts at $25 a month** ([Supabase pricing](https://supabase.com/pricing)). Supabase's own guidance is to skip
vector indexes for small datasets, since a sequential scan is exact
([Supabase docs](https://supabase.com/docs/guides/ai/going-to-prod)). The deployed sticker recommenders read the
conversation being typed ([arXiv 1902.02704](https://arxiv.org/abs/1902.02704v4)); StickerDock cannot read chats,
so its signals are search intent and the person's own usage.

**Matching people by taste.** Tinder claimed about 10% more matches for users with a Spotify Anthem, a company
figure without methodology ([TechCrunch, 9 Dec 2021](https://techcrunch.com/2021/12/09/tinder-is-partnering-with-spotify-to-launch-a-new-music-mode-feature/)).
Schmooze, an Indian meme-swipe dating app rated 17+ on the App Store, reports 5 million users and 3.5 billion swipes
used as behavioural signals ([YourStory, 15 Apr 2026](https://yourstory.com/2026/04/memes-matchmakers-inside-schmoozes-bet-on-ai-led-dating)).
The rules changed this year. From 16 Nov 2026 Apple's age questionnaire asks whether an app includes "Dating and
Relationships" and **such apps receive a minimum rating of 18+**, with every app's declaration due by 12 Jan 2027
([9to5Mac, 2 Nov 2026](https://9to5mac.com/2026/11/02/apple-to-require-18-age-ratings-for-dating-apps-and-ai-romantic-companions/)).
On Google Play, apps whose core function is matchmaking or dating, random connection with strangers, or anonymous
communication must block minors through Play Console tools; if dating is incidental, the feature must be age-gated
([Play Console Help](https://support.google.com/googleplay/android-developer/answer/16302250)); "Simple age gates
that can be easily circumvented may not be considered reasonable"
([Play Console Help](https://support.google.com/googleplay/android-developer/answer/16838200)); and social and dating
apps need published child-safety standards and a named contact
([Play Console Help](https://support.google.com/googleplay/android-developer/answer/14747720?hl=en)).

**Sharing a card.** Instagram documents a direct-to-Story path: on Android the intent `com.instagram.share.ADD_TO_STORY`
with a JPG or PNG background of at least **720 × 1280, 9:16 recommended**, passed as a content URI; on iOS the URL
scheme `instagram-stories://share?source_application=<appID>` with assets on the pasteboard; on both, "you must
provide a Facebook AppID" ([Meta for Developers](https://developers.facebook.com/docs/instagram-platform/sharing-to-stories)).
WhatsApp has no Status intent; the working path is `ACTION_SEND` with an image and `setPackage("com.whatsapp")`
([code2care](https://code2care.org/pages/share-image-to-whatsapp-with-caption-from-your-android-app/)), and WhatsApp's
own share-sheet "My Status" entry appeared in Android beta 2.25.20.3 on 1 Jul 2025
([WABetaInfo](https://wabetainfo.com/whatsapp-beta-for-android-2-25-20-3-whats-new/)); stable availability in India
is not verified.

## Gaps

The phone cannot yet say what happened in a month. The library stores one counter and one last-use time per sticker,
so "used this month" today would mean "last used this month", and a sticker used in March and again in June would
count only in June. A monthly or yearly recap needs a per-use log or daily counters on the phone, which do not exist.
The weekly card's "used" is also a count of distinct stickers, not of sends; "you sent 1,240 stickers" needs the log.

The server knows stickers, not packs or people. There is no pack-level use count; `uses_7d` is per sticker, the raw
rows live 30 days, and the hash includes the sticker, so the server cannot tell that one person used two stickers,
which is what "people who use this also use" would need. No impressions are counted, so a Wilson-style ratio (uses
per view) has nothing to divide by. No embeddings exist on the live project and the existing columns are 384 wide.

The paperwork has an open point. `docs/PLAY_STORE_LAUNCH.md` plans to declare no personal data collected, but the
notes read Play's form as requiring disclosure of pseudonymous data, which the daily-hashed use events are. Whether a
daily-rotating hash counts as a "Device or other ID" is not stated by Google (not verified), and no store sets a
numeric minimum count for publishing rankings; Google's k = 50 is an example, not a rule.

The notes are silent on several numbers. No source measures the retention effect of a monthly or weekly recap, and
Spotify's definition of "engaged user" and "share" could not be read (not verified). Sticker.ly's in-app counts and
any trending or recap screen were not checked; the phone reference pull (`stickerly-reference-pull.md`) still waits
for the phone. The SigLIP 2 licence, the Vertex price and whether pg_cron runs on the Free plan were not captured.
The WhatsApp share target for Business and clone instances differs by package and user profile; verify on the S24.
The Audio Twin 18+ rule, the 2026 Wrapped window and Play's exact date for the dating rule are reported only by
secondary outlets (not verified).

## Resolution path (easiest first)

### 1. Monthly and yearly recaps on the device (small)

Extend the weekly card rather than build a new system. Add an additive, tested migration to the library with a
per-use log or daily counters (`sticker_id`, `day`, `n`), written by the same `markUsed` path the keyboard and the
share flow already call; at a few dozen sends a day a year is a few thousand rows. Give `WeeklyRecap.step` two more
windows, a calendar month shown on the 1st and a year shown on a date the owner picks, with the same guards: a
minimum (Strava needs three activities; Apple's monthly Replay needs "enough"), no vault, 18+ hidden when the switch
is off, no streaks and no reminders, as TODO 13 requires under India's 2023 dark-pattern rules. The cards carry what
the format repeats everywhere: sends, distinct stickers, new saves, moving against still, the top five stickers, the
top pack, the busiest day, and a label every person gets from the moods and situations of their top stickers
(Duolingo's lesson: totals alone reward only the heaviest users). Render the share card on the device as a
1080 × 1920 PNG (9:16, above Instagram's 720 × 1280 minimum), write it through FileProvider and offer three buttons:
Instagram Story (`ADD_TO_STORY`, needs a Facebook App ID), WhatsApp (`ACTION_SEND` with the package set; the person
picks "My status" or a chat) and the system share sheet, with a Strava-style toggle to leave comparisons off. On the
store forms: a recap computed and shown on the device is not "collected" under either store's definition and the
share is user-initiated, so the recap adds nothing to declare, and nothing per person leaves the phone, which keeps
it outside DPDP's behavioural-monitoring concern for 13-to-17-year-olds. What the forms do need is the existing use
counting, declared as analytics ("App interactions" on Play, "Product Interaction" on Apple), plus a decision on the
device-ID question; that is a form fix, not a code change.

### 2. Rankings of packs and stickers from the counts the server has (small to medium)

The server already has `uses_7d` and 30 days of daily rows, so "Top stickers this week" is a query on
`discover_stickers` ordered by `uses_7d`, and a pack ranking is a view that sums or averages its members' uses (a sum
favours big packs, a mean small sharp ones; the owner chooses). Show a rank or a count only at or above a minimum k,
so a sticker with two uses never says "two people"; the notes offer Apple's thresholded histograms and Google's
k = 50 example, and a scheduled job can suppress small counts or add noise without any GPU. The daily hash and the
1,000-a-day flood guard already cap one person's influence. For a month view, apply a time decay over the 30-day
rows in `refresh_sticker_uses` rather than raw sums: a Reddit-style ln(uses + 1) − age / τ with τ set to how fast a
meme ages, or the 14-day half-life `taste.py` already uses on the collection side; weighting WhatsApp-tray adds and
shares above saves follows Tenor. A percentile for the recap ("your most-used sticker is in Discover's top 10%")
needs one histogram endpoint, bucket to count, which the phone reads and compares locally; no per-user row is ever
written. No store rule constrains any of this beyond not manipulating ranks and not showing platform identifiers.

### 3. Similar stickers, metadata first, then embeddings (medium)

Step one costs nothing new. `related_stickers` already ranks by shared tags, category and shared source or pack; add
the mood, situation, language and caption words the worker writes, and exclude anything within the fingerprint
distance of the seed so "similar" never means the same template again. On the device, widen the "For you" words from
recurring caption words to the tags and moods of the month's top stickers; nothing leaves the phone that does not
already (a `related_stickers` call sends one sticker id). Step two is embeddings on the free plan: the worker's CPU
runner embeds each new sticker once with SigLIP 2, whose multilingual training fits Hinglish and Indic captions, and
writes the vector to the sticker row (the existing columns are 384 wide; a wider model needs a new column, an
additive migration). Five thousand stickers at 1,152 floats are about 23 MB, or 8 MB at 384, far inside 500 MB, and
at this size Supabase's own advice is to skip the index, so the 500 MB RAM instance is not stressed. One SQL
function, `similar_stickers(p_sticker)`, returns cosine neighbours re-ranked by shared tags, situation and language,
minus the same fingerprint; the text tower gives search by meaning for free. "More like what I use" needs no history
on the server: the phone asks for the neighbours of its own top stickers and merges them, as "For you" does today,
and the server must not log request bodies. Edge Function and egress limits are untouched, since the function is a
Postgres call and vectors stay on the server. Vertex's hosted embeddings are the paid alternative and need the
owner's approval; the price was not captured.

### 4. "Dating or matches by usage": what was found, the rules, and the safe analogue (large, and a decision)

What exists elsewhere: Spotify's Audio Twin is anonymous, non-mutual and contact-free, shows coarse attributes, is
reported as adults-only (not verified), and still spawned a finder site with 95,000 sign-ups in a day, so every
attribute shown becomes a re-identification surface. Schmooze and Tinder's Anthems report only company figures.
The rules, as the notes read them: a feature that pairs two real people is, in Apple's wording since 16 Nov 2026, a
"Dating and Relationships" feature, so **the whole app would be rated 18+**; on Play it is at best incidental dating
that must be age-gated, and the app's only age signal is the self-declared 18+ switch, which is the "simple age gate"
Google says may not count; any message between matched anonymous ids brings Play's anonymous-communication rule and
the child-safety paperwork; and under DPDP a per-person taste profile used to pair people is behavioural monitoring,
which cannot be limited to adults when 13-to-17-year-olds are in the audience and there is no age signal. It also
needs per-person vectors on the server, which `AGENTS.md` forbids. The trade-off is plain: real matching needs the
accounts decision of point 18(a), age assurance stronger than a switch, an 18+ rating for the app and a new privacy
posture; it cannot be bolted onto today's hashes. The notes' safe analogue keeps the fun and drops the person: a
**"sticker twin" that returns a pack or a set of stickers** nearest to the taste the phone computes from its own top
stickers (the same call as step 3, with a playful label on the recap card), never a profile, never contact, nothing
stored. The weaker middle, "people who use this also use", needs the server to link one person's uses across stickers
for a day (a hash without the sticker in it), more linkage than today's design allows; that is for the owner to
accept or refuse, not for this page.

## Open questions for the owner

**Windows, dates and a label.** Spotify counts Jan 1 to mid-November and ships in early December; Strava unlocks its
streak card on 1 Jan. Calendar year shown on 1 Jan, or close in November and show in December? Monthly on the 1st? And
do you want a "sticker personality" on the card, built from the first-run moods and the top stickers' situations?

**Instagram Story button.** It needs a Facebook App ID from a Meta developer registration. Register, or rely on the
system share sheet, which also reaches Instagram and, on recent WhatsApp builds, "My Status"?

**Rankings.** What minimum count k hides small numbers (no store sets one; Google's example is 50)? Show "uses" on
cards, or only ranks and a "Trending" sort? Pack score as a sum (big packs win) or a mean (small sharp packs win)?

**Paid services.** SigLIP 2 on the CPU runner is free but its licence must be checked first; Vertex
`multimodalembedding` is paid (price not captured) and needs your approval before any key is made. Supabase Pro
($25 a month) is not needed by any of the four paths at a few thousand stickers; the one Free-plan risk is the pause
after a week of inactivity. Stay on Free until a limit is hit?

**Co-usage and matching.** Accept a per-day hash without the sticker in it, so the server can count pairs of stickers
one person used on the same day (deleted after 30 days), or keep today's rule that nothing links a person's uses? And
given the 18+ rating for the whole app, the Play age gate and DPDP, do you want matching of real people at all? If
yes, it waits on anonymous accounts (18(a)) and on an age-assurance method that is not a switch.

**Data-safety form and measurement.** Change `PLAY_STORE_LAUNCH.md` from "no personal data collected" to declare the
pseudonymous use counts as analytics, and settle the device-ID question with the form in front of us? And since an
on-device recap cannot be measured without sending something, count "recap shown" and "recap shared" as daily
anonymous totals the way sticker uses are counted, or not measure at all?
