# Start from zero: 10,000 real stickers as the teacher

Proposal, 25 Dec 2026. Nothing is built yet. I tried the idea today on 1,276 real stickers from 16 packs, and on the 95 stickers you marked good
or bad.

## 1. The answer

**Yes, your 10,000 popular stickers can teach the new StickerDock.** We read them once and write down what they teach, in files. HandNavigate uses
these files to find better pictures, and the image AI uses them to make new stickers. When a better AI comes out, it uses the same files. So
the work is not lost.

| File | What is in it | What it is for |
|---|---|---|
| **1. Sticker list** | One line per sticker: what it says, who is in it, words, language, length, family, pack, downloads | All the rest is made from it |
| **2. Map** | What stickers say, in how many packs, and with which kind of picture | With 0 stickers, it tells us what to make first |
| **3. Topic files** (`.md`) | One page per topic: what to take, what to leave out, what to search, example pictures | HandNavigate and the factory |
| **4. Drawing instructions** | The picture, the movement, the words | The image AI |
| **5. Pack plans** | Which messages and which family make a good pack | The pack builder |
| **6. Exam** | Real packs and marks that the AI has never seen | A new AI or a new rule must pass it first |

**Message** means what a sticker says, like "sorry" or "love you".

**Family** means stickers that belong together: same character, same show or same style. A family is good for a pack when its stickers say many
different things. In the test, "cute cat clips" said 12 different things, "couple hug drawings" only 2.

**Do we make pictures from your stickers? Yes, but we don't copy them.** The AI reads them and writes down what works: the message, the face, the
movement. It takes only what at least three stickers have in common. The image AI gets these words and our own character. It gets the sticker itself
only if the sticker is yours, or its maker said yes.

## 2. What I need from you

1. **Mostly Indian packs.** They are very different from the others (section 6). 1,000 stickers are enough to begin.
2. **One folder per pack**, with the pack's name, inside `D:\sticker-teacher\packs\`. If the same sticker is in two packs, leave it in both.
3. **The link and the number of downloads**, if you see them. One list for all packs is enough. Without downloads we can't know what is really
   popular.
4. **Some packs that are not popular**, about 1 in 5. Only then can we see what the popular ones do better.
5. **18+ packs in a folder of their own.** Leave out packs with nude pictures and packs that are mainly about children. If a normal pack has a few
   pictures with a child, the AI takes those out first.
6. **Not through the upload page in the admin.** That page is for publishing.
7. **Your marks, good or bad.** About 320 before we open: 60, then 100, then 160. After that 20 a week. You get a simple page with one picture and two
   buttons. Your 95 marks already count.

## 3. What you decide

1. **Where do the packs come from?** They belong to other people. Telegram does not allow using its content to train or test AI [1]. Our own rule of
   9 Dec keeps Sticker.ly packs away from AI. Safe are your own packs, and packs whose maker said yes. Please decide this before you collect. It is
   also about the packs of today's test (`DETAILS.md`).
2. **Only learn, or also publish?** My advice: only learn. Publish a pack only if it is yours or its maker said yes. Then write "mine" in the
   folder name. The 1,014 files you uploaded on 25 Dec are from the same packs. Today's factory makes stickers from them and publishes what passes
   its checks.
3. **Animals again?** They are off since 3 Dec by your decision. But you marked 13 of 14 real animals good, and the drawing instructions I have are
   for a cat. If you say no, I first write another topic for step 1.

## 4. Steps

| # | Step | Your part | Done when |
|---|---|---|---|
| 1 | **Small trial first.** 20 new drawings, 20 pictures from new searches (10 chosen by the AI, 10 simply the first ones) and 20 of today's stickers, all mixed | The four things below. Choose our cat: I show four drawings, you pick one. Mark the 60 | At least 10 of the 20 drawn and 10 of the 20 found are good |
| 2 | **Collect.** This can run at the same time | Packs in folders | The folders are on this PC |
| 3 | **Safety first, then read.** An AI takes out what breaks our safety rules. Then it reads the rest and makes the list and the map | A yes before anything is deleted | The AI reads some stickers twice and gives the same message for 77 of 100, as in the test |
| 4 | **Exam** | Mark 100 stickers from packs the AI has not seen | The AI sees one good and one bad sticker and picks the good one, at least 68 times out of 100. Guessing gives 50 |
| 5 | **First ten topic files**, with drawing instructions and pack plans | Look at the picture sheets and say what is wrong | Every rule says where it comes from: your marks, the packs, or a guess |
| 6 | **First ten packs, made by hand** | Mark the 120 new stickers, mixed with 40 of today's | At least 3 of 4 new ones are good (today 6 of 10) |
| 7 | **Make it automatic**, one service after the other | A yes for each live change | One job runs alone, from the search to the chosen pictures |
| 8 | **Start from zero** | A yes | The new packs are open. The old stickers are hidden, not deleted |
| 9 | **Every week** | 20 marks | The exam is passed again and weak searches are off |

**If step 1 fails, we repair the drawing or the searching first.** More real stickers would not help then.

**What step 1 needs from you**

1. **Cloudflare, free:** give our key the permission "Workers AI". With this alone I can already test the drawing.
2. **A yes to about $3:** a second image AI (Gemini, needs payment switched on, about $2) and a video AI (about $1).
3. **HandNavigate:** its server key file is missing on this PC. Copy it here. Don't send it in the chat.
4. **Pinterest:** sign in once for HandNavigate. I show you where.

**Cost.** Reading runs in Claude on this PC, so there is no new bill. 1,276 stickers took three and a half minutes. 10,000 use a lot of your Claude
plan, so it may take some days. If the daily choosing must run without your PC later, it costs about $8 to $16 a month (calculated, not measured).

## 5. Look at a sample

I made these today. They are in `work/teacher-pilot/` on this PC, not on GitHub.

- `map.md`: 29 messages, and in how many packs they are
- `sticker-list.csv`: all 1,276 stickers, opens in Excel
- `topics/real-animals.md`: one topic file, with 12 first drawing instructions, a pack plan and two picture sheets
- `movements.md`: how 38 real stickers move

**You can help at once:** open `topics/real-animals-check.jpg`. The AI would leave these 20 out. Tell me the numbers of the good ones.

**In a hurry? You can stop reading here.**

## 6. What the test showed

**Indian packs are different.** So your Indian packs decide, not the others.

| | 14 other packs | 2 Indian packs | Made by our factory |
|---|---|---|---|
| Move | 74% | 18% | 18% |
| Have words | 16% | 67% | 70% |

**Your marks teach the AI your taste.** It sees one sticker you like and one you don't. How often does it pick the right one?

| Who picks | Right |
|---|---|
| A coin | 50% |
| The factory's own score today | 51% |
| Claude without your marks | 58 to 66% |
| Claude after seeing about 63 of your marks | 76 to 78% |

These are only 95 marks from one person. The true number can be anything from 53 to 89%. And it learned which **kinds** you like: between two stickers
of the same kind, your marks did not help yet.

**Your mark is stronger than any rule.** The AI wanted to leave out animals that are only cute. You had marked five of them, all good. So a rule
without your marks is only a guess. A guess alone never forbids a kind of picture: you see examples first.

**Packs are collections.** 10 of the 16 packs say 20 or more different things. None has only one character. There is no "best first" order.

**Rare or missing:** hello, bye, good night, sorry and well done are together 59 of 1,276. "Good morning" and "thank you" are not there at all.
Your Indian packs will show if people want them.

## 7. What each service does

All services stay separate. **We start in one only, the factory.** HandNavigate is second. The app and the website are last.

| Service | What changes |
|---|---|
| **Factory** | Keeps the six files. Chooses, makes and packs with them |
| **HandNavigate** | Gets a clearer task: what to search, how many to look at, how many to keep. The one that runs today does not read our job list. Connecting the two is the biggest job |
| **Database, backend** | One fixed list of messages, and a place for the clearer task |
| **Admin** | Shows the map, and which messages have too few stickers |
| **App, website** | Search by message. Later, what your users save and share counts more than your marks |

## 8. HandNavigate: the best 20, not the first 20

Today it has 31 general searches like "funny memes" and takes the pictures in the order Pinterest shows them.

1. **Search for a message and who shows it:** "dog crying looking at phone".
2. **Look first, download later.** It brings about 60 small previews. The AI picks the best 20. Only these are downloaded, in full size.
3. **Find the best moment of a clip.** Today the factory takes the first 3 seconds. Better: the 3 seconds around the change.
4. **One short file per source:** what works there, what fails, what is allowed. Pinterest first, then Imgflip.
5. **Count what is good**, not what was downloaded. A search is switched off when the AI finds fewer than 1 good in 3. You check some of them every
   week.

It still stops when a site asks to sign in, sets a limit or checks for robots. It still keeps the source of every picture.

## 9. Drawing new stickers

- **Two drawings per sticker:** the message, and the calm moment before it. About half of the 84 clips I looked at work like this: calm for about 0.8
  seconds, then one quick change. Your Indian packs must show if it is true for India too.
- **The first picture already shows the message**, for a very short time. WhatsApp stops a moving sticker on its first picture [2].
- **Two ways to move:** our own program switches between the two drawings (free), or a video AI draws the movement (about $0.02 a second [3]).
- **Like a photo, or with a very strong face:** big eyes, open mouth. In the pack with soft drawn cats you marked only 1 of 11 good.
- **Our own characters**, no real people and no known characters. 6 of 10 real stickers show people. HandNavigate has to find those.
- **Our program writes the Hinglish words.** You marked 17 of 22 stickers with our own line good. One drawing gives both: with and without words.

## 10. What is not proven yet

- **That people will send the new stickers more.** I know only your marks.
- **That popular stickers teach more than others.** The test packs had no download numbers.
- **That the AI can pick the best of similar pictures**, that the new searches bring better ones, and that our drawings are good. Nothing was downloaded
  or drawn yet. Step 1 tests all three.

**For the builder:** test results, limits and technical notes are in `work/teacher-pilot/DETAILS.md` on this PC.

Sources, read on 25 Dec 2026: [1] [Telegram: content licensing](https://telegram.org/tos/content-licensing). [2]
[WhatsApp: rules for sticker packs](https://github.com/WhatsApp/stickers/blob/main/Android/README.md). [3]
[Cloudflare: P-Video](https://developers.cloudflare.com/ai/models/pruna/p-video/).
