# Fresh start for the sticker factory

Proposal, 25 Dec 2026. Nothing is built yet. The numbers were read from the live project on 25 Dec, without changing anything.

**In short.** Start with an empty catalogue on your PC and about 10,000 reference stickers. Don't learn from all of them: sort them
into families, you say which families you like, and the factory learns from those. What it learns goes into short topic files that
the caption writer, HandNavigate and the image model all read. Then it makes whole packs on purpose, instead of hoping that 12
matching stickers turn up. It goes public only after it beats today's stickers in a blind test by you.

A **family** is a set of stickers that belong together: the same character, face, film or drawing style. A human-made pack is
usually one family.

This is work on one service, the factory, with HandNavigate as its collector. The app, website, admin and database stay as they are.

## 1. What today's numbers say

| Checked | Result | What it means |
|---|---|---|
| Your 95 grades | 62% good: 37 of 60 factory stickers, 22 of 35 human-made ones | Human-made is not automatically better. Learning from all 10,000 would teach the average |
| What decides your grade | The pack: "Mood Off Gang" 10 of 10 good, "Kitty Love" 1 of 11 | Ask you about families, not about single stickers |
| Does the AI know your taste? | Take one sticker you liked and one you didn't. The picture reader scores the liked one higher 54% of the time, the nightly GPT review 50%. A coin gets 50% | The factory sorts by scores that say almost nothing about your taste |
| How it was made | As found: 17 of 35 good. With our line: 17 of 22. Cut out: 3 of 3 | Using a picture as found is the weakest way. Small numbers, so a direction and not proof |
| Packs | None of the 73 draft packs has the 12 stickers it needs, and 42 have two or fewer. 201 of 427 public stickers are in no public pack | Packs have to be planned |
| Reading | About 85 pictures a day on the free limits | 10,000 one by one would take about four months |
| HandNavigate | 38 fixed Pinterest searches; pictures are taken in the order shown. 537 of 1,471 became stickers | It has to choose better. Size is solved for stills (491 of the last 610 are 512 px or more), not for clips (17 of 113) |
| Storage | 1.07 GB stored; Supabase's free plan includes 1 GB | The references stay on your PC |
| Use by people | 3 uses in the last week, no likes | Too little to learn from. For now your grades are the teacher |

## 2. The loop

```
 your packs ─► library on this PC ─► families ─► you: more / some / no
                                                     │
                     topic files ◄───────────────────┤
                     taste score ◄───────────────────┘
                          │
                          ▼
 pack plan ─► fill the gaps: 1 what we have, 2 HandNavigate, 3 draw ─► safety checks ─► your grade ─► Discover
     ▲                                                                                      │
     └────────────────────────── what you liked and refused, with counts ◄──────────────────┘
```

## 3. What you give me

**Packs, not loose files.** One folder per pack, named like the pack. The pack name and the order are the best lesson in how people
group stickers. Loose pictures are fine too; the computer then builds the families by likeness.

```
D:\sticker-lab\refs\
  Mood Off Gang\   01.webm  02.webm ...  about.txt
```

`about.txt` has up to three lines: the link, the maker, and one of these words:

| Word | Meaning | What the factory may do |
|---|---|---|
| `mine` | You made it, or the maker said yes | Learn from it, draw from it, publish it with credit |
| `open` | Free licence, such as CC0 or CC BY | The same, with credit |
| `study` | Everything else, and every folder without a word | Look and measure, to write the topic files. Never published, never given to an image model, never used to train anything |

Why `study` exists: Telegram's terms forbid using its content to train AI models, and our own rule of 9 Dec says the same for
Sticker.ly ([stickerly-reference-pull.md](research/stickerly-reference-pull.md)). This is not legal advice.

**Not through the admin.** 1,014 pictures and clips came in on its Sources page on 25 Dec. That page keeps no pack name, file name or
link, and it treats them as raw material: those that pass the checks would go public one by one, without a link or maker, some with
our line on them.

## 4. How it learns

### First: topic files

One short file per topic, written from the families you liked. Example, with made-up values:

```
---
topic: office
lane: general
send_when: [boss writes on Sunday, one more meeting, salary came]
reactions: [fake smile, slow clap, not my job, on my way, silent rage, dead inside,
            Friday dance, kal karta hoon, leave me alone, money rain, nodding, gone home]
looks: one tired character or one film face, close up
words: none, or 2 to 5 in Hinglish
search: [tired cat waiting reaction, fake smile boss face, friday dance gif]
like_these: [links of stickers you graded good]
refuse: [meeting photos, charts, screenshots, more than 6 words]
draw: round tired clerk, big eyes, thick white outline, no text
---
Learned: <date>, <what>, <good out of how many>
```

HandNavigate reads `search`, `like_these` and `refuse`. The pack builder reads `reactions`, the caption writer `send_when` and
`words`, the image model `looks` and `draw`.

- One page at most, and every learned line carries a count and a date. A line without numbers does not go in.
- Safety rules are not in these files. They stay in code, so no topic file can loosen them.
- First ten: office, friends, family group, love and fights, mood off, sleepy, month end, exams, savage replies, festivals and cricket.
  The 18+ topics follow with files of their own.
- Beside them: one file on what a good sticker looks like, one on how packs are built, one per source, and one on what you refused.

### Second: your taste

- You mark each family **more**, **some** or **no**. About 500 families at five seconds each is 40 minutes, in any number of sittings.
- Then about 300 single grades of our own stickers on the existing Grade page: 200 to learn from, 100 to test with.
- A small model learns from the pictures themselves, not from another AI's opinion. Research on photos and artworks found that about
  100 grades from one person are enough for this, and that asking an AI for a score works worse [1]. It also found that the
  learned taste does not carry over to another art style, so every kind of family needs some grades.
- **Pass mark:** on families it has never seen, it puts the liked sticker first at least 75% of the time (today 50 to 54%). If it
  fails, it is dropped and your family marks decide alone.

### Later: its own drawing style

Training an image model needs 12 GB of graphics memory [2]; this PC has 4 GB, so it means renting a computer. It uses only `mine`,
`open` and our own drawings that you graded good. Not before the first two work.

## 5. HandNavigate: the best 20, not the first 20

1. **Search for the gap.** "Tired cat waiting reaction" for a pack that lacks it, not "funny memes" every day.
2. **Search by example.** Start at the Pinterest page of a sticker you liked and look at what is shown beside it. The collector can
   already open an exact page; this use is not tried yet.
3. **Look first, download later.** Read about 200 small previews, drop copies, walls of text and what the taste score puts low, then
   take the best 20 in full size.
4. **Clips:** take the original GIF or MP4. Small size alone is no reason to refuse: 11 of the 14 smallest Pinterest pictures you
   graded were good.
5. **One file per source:** what is allowed, which searches work, what fails. Pinterest first, then Imgflip templates and Wikimedia
   clips. Flickr and Reddit go out; they have brought nothing.
6. **Count what you graded good**, not what became a sticker.

It still stops at a login wall, a block or a human check. The daily number goes up only after the good share does.

## 6. Packs on purpose

- A pack plan names one family, 12 to 15 reactions, moving or still, the lane and the title.
- It is filled in this order: stickers we have, HandNavigate, drawing. It goes public when 12 are in.
- At most ten plans are open at a time, so packs get finished.
- How many stickers, how many with words, which one comes first and how names are written: your packs will show it. Step 1 measures
  that instead of guessing.

## 7. Drawing what is missing

Only for gaps, and for our own invented characters: one character in 12 poses.

| | FLUX.2 klein on Cloudflare | Gemini Nano Banana 3 |
|---|---|---|
| Price | Free, about 230 a day with three reference pictures (estimate) | About $0.034 a picture, half in batch [3] |
| Reference pictures | Up to 4 | Up to 14 [4] |
| Transparent background | No, we cut it out | Yes [4] |
| Missing today | The Cloudflare token lacks the permission | A paid key |

Both get the same 20 orders, and you choose without knowing which is which. Our own code draws the words, because image models
misspell Hinglish. The rules in `artrules.py` stay: no real person, child, brand or known character.

## 8. The blind test

50 new stickers and 50 from today's Discover, mixed. You grade them without knowing which is which. The new ones must reach 80% good
(today 62%). If it is close, another 50 of each. Until they pass, nothing new goes public and nothing old is hidden.

## 9. Steps

| # | Step | From you | Done when |
|---|---|---|---|
| 0 | Hold the 1,014 uploads | A yes | None can go public, none is lost |
| 1 | Library on this PC: read in, find copies, build families, one sheet per family. A report on how human packs are built | Packs as folders. The 1,014 are enough to start | You can look through the families, and the report has numbers |
| 2 | Your taste | Mark the families, then 300 grades | The taste score passes, or is dropped |
| 3 | Ten topic files | Read them, correct them | Each has reactions, searches and refusals from families you liked |
| 4 | First five pack plans, filled from what we have and HandNavigate | Sign in to Pinterest on this PC | Five packs of 12 or more, each one family |
| 5 | Drawing test, then the first drawn pack | Choose. A yes if the paid one wins | One way is chosen |
| 6 | Blind test | 100 grades | 80% good |
| 7 | Fresh Discover | A yes | New packs are public. Old ones are hidden, not deleted |
| 8 | Keep learning | About 20 grades a day | A weekly report: good share, finished packs, refusals |

Steps 0 and 1 don't depend on any other decision below.

## 10. Cost

| Job | Free | Paid |
|---|---|---|
| Read all 10,000 one by one | About four months | About $5 to $15 once (Gemini Flash-Lite; estimate) |
| Read one sheet per liked family | A few days | About $1 |
| Draw a pack: 12 stickers, 4 tries each | Yes, FLUX | $0.80 to $1.60 |
| Train a drawing style | Not on this PC | A rented computer for one to three hours; price not checked |

The plan works without paying. I would pay for one thing first: reading, once your families are marked.

## 11. Your decisions

1. **The 1,014 uploads:** hold them? The factory runs a few times a day and would start on them in its next run.
2. **Where do the 10,000 come from?** Folders from Telegram or Sticker.ly are `study`. If you made them or have the makers' yes, they
   are `mine`, and the factory can do much more with them.
3. **Animals:** they are switched off since 3 Dec, and 72 pictures were refused for it. But 10 of the 11 animal stickers you graded
   were good, and more cat packs of yours are waiting. Allow animals as reaction characters?
4. **Storage:** 0.34 GB is the same 1,471 Pinterest pictures stored twice. Remove the second copy, after checking that nothing reads it?
5. **Money:** nothing now. Later up to $20 for reading and drawing, if the free way is too slow or too weak.

## 12. What could go wrong

- **95 grades are few.** The pack finding rests on five packs. Step 2 tests it before anything depends on it.
- **The taste score may fail.** Then your family marks do the sorting, which still works.
- **Pinterest can block the account.** You accepted that risk on 3 Dec. One browser, small numbers, no way around a block.
- **Free limits can change**, so reading and drawing each keep a second provider.
- **This repository is public.** The topic files and your taste belong in the private `stickerdock-factory` repository, where this is built.
- **Not measured yet:** how fast this PC reads pictures into the library. The first 100 will tell.

## For the builder

- New package in `stickerdock-factory`; the live worker keeps running unchanged until step 7. Data in `D:\sticker-lab`, outside Git and
  outside Supabase, on top of `LocalStore`.
- One table of references: sha256, file, pack, position, link, maker, use word, kind, size, frames, duration, phash, vector, family,
  mark. One function answers "may this be published, drawn from, trained on"; no word means `study`.
- Vectors: SigLIP 2 base (Apache 2.0 [5]) on this PC; moving stickers as the mean of three frames. Families: the pack first, then
  near neighbours across packs, with the threshold set so that known packs come out whole.
- Taste: logistic regression on the vectors. Split by family, never by sticker, or the result looks better than it is: with your five
  packs in the data, plain measurements seemed to predict your grades (70%); without them it was 58%.
- Family sheets go to an outside model only after you marked the family **more** or **some**, and never to a free tier that may train on them.
- Reuse: safety (`policy.py`, `lexicon.py`), `imaging/`, copies (`twins.py`), cut-out, words on stickers, `theme_gaps.py`, `artrules.py`.
  Replace: sorting by AI score, the fixed topics, packs by keyword (`grouping.py`).

## Sources

Read on 25 Dec 2026, except where noted.

1. Ryu and Yanaka, [What Do Vision-Language Models Encode for Personalized Image Aesthetics Assessment?](https://aclanthology.org/2026.findings-acl.1706/),
   Findings of ACL 2026. Photos and artworks, not stickers.
2. [Black Forest Labs, FLUX.2 klein training](https://docs.bfl.ai/flux_2/flux2_klein_training)
3. [Gemini API pricing](https://aistudio.google.com/docs/pricing). Check it again before paying.
4. [Gemini image generation](https://aistudio.google.com/docs/image-generation)
5. [SigLIP 2 base](https://huggingface.co/google/siglip2-base-patch16-256)
6. Telegram: [content licensing and AI](https://telegram.org/tos/content-licensing), [bot developer terms, 4.3](https://telegram.org/tos/bot-developers).
   Stickers are not named on either page.
7. [Supabase pricing](https://supabase.com/pricing) · [Cloudflare Workers AI pricing](https://developers.cloudflare.com/workers-ai/platform/pricing/) (read 23 Dec)
