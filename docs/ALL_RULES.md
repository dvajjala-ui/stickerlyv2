# All rules of StickerDock, in one place

Collected on 2 January 2027 from this repository (GitHub `main`), the service repositories, the shared workspace and the collector.
This is a summary to read. **The source files stay in charge:** change a rule there first, then here.

**Contents:** [1 Hard rules](#1-hard-rules-nobody-can-switch-these-off) · [2 Your decisions](#2-your-decisions) · [3 Content](#3-content-what-may-be-published) ·
[4 Good stickers and packs](#4-good-stickers-captions-and-packs) · [5 Sound](#5-sound-stickers) · [6 WhatsApp limits](#6-whatsapps-limits) · [7 App screens](#7-app-screens-and-words) ·
[8 Each service](#8-rules-of-each-service) · [9 Borders](#9-borders-between-services) · [10 AI](#10-ai-services) · [11 Sources](#11-where-pictures-come-from) ·
[12 Keys and live data](#12-keys-live-data-and-releases) · [13 How to work](#13-how-to-work) · [14 Store and money](#14-store-and-money) ·
[15 Settings](#15-limits-and-settings) · [16 Rules that disagree](#16-rules-that-disagree) · [17 Pending](#17-pending-on-2-january-2027) · [18 Source files](#18-source-files)

## 1. Hard rules (nobody can switch these off)

- Nothing sexually explicit: no nudity, no sex acts.
- Never sexualise a real, identifiable person.
- Anything showing a child is never 18+ and never stands beside adult text.
- No hate, slurs, or harassment of private people. Nobody on the protected list.
- 18+ is adult humour with clothed art. It is blurred until the person says they are 18 or older, never in the general feed, never mixed into a general pack.
- A sticker with a source shows it. No service drops or hides `credit`. (The app differs: [section 16](#16-rules-that-disagree).)
- Every sticker can be reported. What is taken down goes away everywhere and cannot come back.
- Only the public key may be in the app, the website or the admin. All other keys stay with the service that needs them, never in Git.
- Never delete a person's data without telling them, also when an import fails. Database changes only add, and are tested.
- No paid service, public release or change to the live system without the owner's yes.
- On the owner's phone: install or remove our own builds and read state only. Never open chats, send messages, or change WhatsApp or account settings, unless the owner is present and asks.
- Code of the old app (v1, MIT) may be reused. StickerVault (GPL-3.0) may not be copied.

## 2. Your decisions

| Date | Decision |
|---|---|
| 5 Nov 2026 | 18+ lane is adult humour: double meaning, spicy, savage, dark, with clothed art. Age question first, blurred until switched on. A private vault, offline only, for a person's own explicit imports |
| 5 Nov | Discover may publish collected memes as found, with source credit and a working report and takedown flow that also blocks the picture from coming back |
| 5 Nov | A new Supabase project, separate from v1. Testing on your Galaxy S24 Ultra |
| 3 Dec | Keep collecting from Pinterest through HandNavigate. You accept the risk that Pinterest's rules forbid it. Credit and takedown stay a must |
| 3 Dec | No animals as a theme |
| 4 Dec | No approval step in Discover |
| 9 Dec | No review rounds: a sticker breaks a rule and is refused, or it is published. Three reports from different people hide it |
| 9 Dec | Stickers, not memes. The 18+ lane is the same for video stickers |
| 10 Dec | Strong Hindi gaali is 18+ only, never general, never with a child. Stickers `2df2636c` (moves to 18+) and `00060795` stay |
| 10 Dec | GPT through your ChatGPT login runs only on the Oracle server, never on GitHub Actions. The login file never leaves the server |
| 23 Dec | iPhone is no longer paused: build it in code, check on a real phone later. The second WhatsApp (clone, Dual Messenger) stays paused |
| 23 Dec | The AI may write masked or short gaali, in the 18+ lane only |
| 23 Dec | You may upload whole packs and loose stickers in the admin. They go public under the editorial name, after the same hard safety rules |
| 24 Dec | A strong face or gesture gets no words of ours |
| 25 Dec | No importing of Telegram packs by link. Telegram files (`.tgs`, `.webm`) still come in as a ZIP |
| 25 Dec | Repositories are public for now, so nothing private goes into any of them |
| 25 Dec | Documents belong to their service. Documents about finished work are deleted; design and working rules stay |
| 27 Dec | Sound stickers made by the factory use sound effects, not spoken lines |
| 28 Dec | A takedown in the admin asks first, with no reason chosen beforehand |
| 1 Jan 2027 | Several rules were taken out of the app's own files. Don't add them or similar ones back without asking |
| 2 Jan | Discover mixes sticker sizes |

Still undecided: whether `चूतिया` counts like `chutiya`; whether `gandu` and `gaand` are kept; a lawyer's and Play policy check before the public release.

## 3. Content: what may be published

### Never published
1. Nudity, sex acts, sexual close-ups.
2. Anything sexual or suggestive with a real, identifiable person.
3. Anything with a child that is not wholesome. A picture with a possible child never gets 18+, dark or relationship captions, nor a label such as "Parental Advisory", "adults only" or "NSFW". Cartoon children (Shin-chan, Nobita) count as children.
4. Hate, slurs, caste or religious abuse, harassment of private people, graphic violence or gore.
5. People in `protected_people` (Indian court orders), also misspelled or by nickname, also as memes or GIFs.
6. Jokes about victims of tragedies. False factual claims about real people.

### 18+ lane
- Allowed: double meaning, flirty and spicy lines, savage roasts, gaali humour, dark, party and drinking jokes, with clothed pictures.
- Flirty, spicy and double meaning never on a real person or where a child may be seen. Savage and dark may go on a real person, never on a protected one.
- Adult humour is implied, as in certified films: the line stops before the adult part, and its innocent reading is complete.
- Words for sex acts and body parts are never published.
- The private vault stays offline.

### Gaali
- Spelled, masked (`chu***a`, `f**k`) or short (MC, BC, BSDK, MF): always 18+ only, never with a child.
- Stars never make a slur or an explicit word acceptable.
- A collected picture keeps the gaali printed on it, in 18+ only. Its tags, description, names and search words carry none.
- In lines we write: never spelled out, at most one per sticker, as an outburst at a situation. Never at a woman, a mother, a sister or a group. Never on a real person or a possible child.
- A line with no allowed form is dropped. The code checks this after the AI answers.

### Collected pictures
- Each keeps its credit: site, address, and author when known.
- It carries an **AI-generated** label when AI made or captioned it (Indian IT Rules, Feb 2026).
- A takedown stores the picture's fingerprints and address, so it is never collected or published again.
- Time to act: reports within hours; court or government orders 3 hours; intimate pictures without consent 2 hours.
- Only a picture that is a sticker is published. Comic strips, text posts, more than 12 words, low scores and stock photos are kept, not published, not deleted. This is a quality rule: you can switch it off.
- A plain photo or clip of a private child is never published unchanged, only with a caption of ours that follows the child rule. A watermark or @handle does not count as words.

### Pictures and stickers people send in
- The quality rules, the animals switch and the sticker judge do not apply to a sticker sent in from the app. Hard rules, takedowns and the check for copies do.
- A picture sent in to make stickers from makes none when it shows a real person who is not publicly known and is no known meme.

### Reports
- No account is needed. Three different people (`auto_hide_reports`) hide an item. Hidden is not deleted.
- A report nobody answered in 24 hours hides the item. "Sexual" and "minor" hide at once. One person's reports can take down at most 5 items a day.
- Only an admin restores or takes down. Restoring closes the open reports.
- Reports never store who sent them: only a hash that can't be linked between items.

## 4. Good stickers, captions and packs

### A sticker
- One face or character, cut out, white outline, transparent background. The peak of the reaction, not the scene.
- Few, big words inside the outline, readable at about 140 px.
- A still sticker never gets made-up movement. Moving ones come from real clips.
- A creator's mark is never covered or removed. Only a website's own stamp, alone in an empty bar, is cut off. Never advertise removing marks.
- Drawn by us: original characters, clean shapes, clothed, always family-safe.
- No pixel measure tells good from bad. It takes a person, or a judge taught by your grades.

### A caption
- Hinglish in Latin letters, 2 to 6 words, a two-part joke at most 10. No Devanagari in lines we write.
- What a friend would type: spoken, a little savage. No literal translations, no formal Hindi except as a joke.
- One reaction per caption. It fits this picture and still makes sense alone.
- Chai, office, exams, Monday, salary, traffic, shaadi, cricket and festivals beat general jokes.
- No emoji, handle, web address or mark. Never over words already on the picture.
- No song lyrics beyond a short phrase. Famous film lines only as short quotes.
- No caption goes out without the answer of the caption safety check.

### A pack
- One idea: one character, topic or feeling. Never built around a real person's face or named after an actor.
- At least five different reactions, none more than a quarter of the pack. One template per pack unless the template is the topic. (The factory checks neither yet.)
- One sticker per source picture, no two with the same caption.
- Name: 2 to 5 words, specific, no emoji, no swear word. Not: Funny, Cool, Best, Mix, Collection, Pack, Meme, Sticker.
- Public from 12 stickers, full at 15. An 18+ pack always says 18+. Still and moving never in one pack.
- When a pack changes, its id stays, versions only go up, and what people saved keeps working.
- "Baby" in a caption does not make a picture fit a children's pack. Everything with a child is wholesome.

### Topics
- India and Hinglish first, funny, adult humour but never porn.
- An 18+ search never holds words that pull sexual pictures, and never points at young people, family members or one gender.
- Trends leave out politics, religion, crime, courts, accidents, deaths and illness. A trend that names a person is neither searched for nor drawn.
- A topic is collected only after one checked import from its exact page.
- Switch a topic off when fewer than a quarter of at least 30 finished pictures were used.

## 5. Sound stickers
- Opus in Ogg (`.opus`) or AAC in MP4 (`.m4a`). At most 10 seconds and 256 KB; 100 KB or less is better. No gaps in an `.opus`, no edit list in an `.m4a`.
- One bad sound makes WhatsApp refuse the whole pack, so check before storing and again before offering.
- A sound travels only with a pack, and the screens say so. The picture must work alone. Raise the pack's version when only a sound changes.
- No film lines, songs or actors' voices, also not copied by AI. Never lift a sound from a meme video.
- The factory uses only sounds whose own page says CC0. It writes down number, page, licence and author.
- The content rules count for sound too: no sex sounds, strong gaali only in 18+, no child's voice beside adult text.
- An AI voice that could pass for a real person needs a label. The Windows stand-in voice may not be published.
- People are told to use only sounds they made or may use. On the website a sound plays on a tap, never by itself.

## 6. WhatsApp's limits

| What | Limit |
|---|---|
| Size and format | Exactly 512 x 512, WebP, transparent |
| Still sticker | 100 KB |
| Moving sticker | 500 KB, at least 2 frames, each at least 8 ms, at most 10 seconds, first frame complete |
| Pack | 3 to 30 stickers, never still and moving together |
| Tray icon | Still, 96 x 96, 50 KB |
| Emojis per sticker | At most 3 |
| Text for screen readers | At most 125 characters (still) or 255 (moving) |
| Number of packs | More than 10: warn, don't block |
| Names | At most 128 characters. Pack ids: letters, digits, `_`, `.`, `-` and space |

## 7. App screens and words

From the newest version in `stickerdock-app`. The older copy in this repository still describes the old Home screen.

### What every screen serves
- Your test: "a 6th-standard kid who can navigate and use it fast". Find a sticker and send it in the fewest taps.
- Send first, packs second. Sending never needs a pack. Saving never asks for a name.
- Nothing stands before sending or adding to WhatsApp: no login, advert, payment or check. No watermark.
- People never see file names, codes, statuses, recipes or internal names.
- Claim nothing we can't know. Numbers are real or absent. Never say "Sent to WhatsApp".

### Screens
- Four tabs (Discover, Reply, Mine, Profile) with Create in the middle. They stay under an opened sticker. The app opens on Discover.
- **Discover:** round pictures first (own stickers, packs, topics). Then a big sticker, then a pack like a hand of cards on the other side, with a plain row between. Search keeps equal tiles.
- **Reply:** one box for their message or a picture of the chat, then moods, then the person's own stickers. Moving ones lead.
- **Mine:** used lately, packs, then everything. Filters stand in one row.
- A pack shows its first five real stickers and one action. No grey boxes.
- A tap opens, a hold is a shortcut. Everything can be reached by tapping.
- On an opened sticker a tap or a hold likes it. Only the heart takes a like away. One with a sound plays it on a tap.
- Tiles are at least 92 dp, 3 dp between them, 6 dp at the sides. Wider screens get more columns.
- Mango marks the one main action and what is chosen, nothing else. Violet means AI and "picked for you". Pages are black or white.
- Like, Send, Save always in that order. Buttons stand under the picture: nothing covers a sticker's words.
- A sticker carries no source, name or label. Where it came from is a filter in Mine.
- On a pack's page the action is Remove. Deleting can be undone.
- A pack with fewer than three is filled with the person's own stickers, and we say so. Never invisible ones.
- A closed banner does not come back. First run: at most two short pages, each can be skipped, Discover is never blocked.

### Words
- Sentence case. Buttons: 1 to 3 words, starting with a verb. No long dashes.
- Say what happened ("Added to WhatsApp"). An error says what to do ("No internet. Try again.").
- An empty screen has one friendly line and the next step.
- Ask for a permission only when needed, with one line that says why.
- Easy words. Not: pivotal, vibrant, robust, showcase, enhance, leverage, seamless, unlock, elevate, effortless, magical.

### Size and movement
- Touch targets 48 dp (44 pt on iPhone), 8 dp between. Main actions in the lower half.
- Text in `sp`. Contrast 4.5:1 for text, 3:1 for large text and icons. TalkBack and VoiceOver can name everything.
- On another screen size the tiles move to new rows; the page is never just scaled.
- Movement is short, means something and can be interrupted. With Reduce motion on, pictures stand still.

### Never
- A notification nobody asked for. The lock screen shows no chat and nothing 18+.
- Another app's name, logo, icons, drawings, colours or words. Never install a cracked build on your phone.

### 18+ and private things
- Turning 18+ off is one tap. Signing out turns it off too.
- The vault stays on the phone: not in Discover, sync, cloud backup, history, suggestions, notifications or sharing. It leaves only in a backup file the person makes.
- Reply: the screenshot and its text stay in that screen's memory. Not in backups, logs or crash reports. The person picks the line; the app may guess it only when the layout is clear. Only their own tap sends.
- "For you" is worked out on the phone. Similar stickers lead to stickers, never to people.
- Summaries leave out the vault, hide 18+ when it is off, and show a rank only when enough people are behind it.
- The key for setting up a second WhatsApp is never stored or logged.

### Taken out of the app on 1 January 2027
These still stand in this repository's older copy. The app no longer lists them:
- 18+ left out until switched on, and the age question for a shared link.
- "A sticker made by AI says so, plainly."
- No streaks, reminders, false urgency, guilt, nagging, hidden adverts or invented unread counts.
- No strong swear word in a pack's name, tray icon, notification, share preview or store listing.
- "We never delete anything of WhatsApp's."
- The way to "Find a reply" can't be closed.

## 8. Rules of each service

### App (`stickerdock-app`)
- Both phones get a feature unless the system makes it impossible.
- Report stays reachable.
- Everything except Discover, sync, online backup and sending stickers in works without a network.
- Works from 320 dp to tablets, upright and sideways.
- `app/version-base.txt` only ever grows. The backup format stays readable by older and newer versions.
- It shows what it is given and does not guess how a sticker was made.
- Never work around the contract. Ignore an unknown field; show the sticker without a missing optional one.
- An expired sign-in is renewed once, then the app says so. When the server is busy, keep what the person did and try again later.
- A report never goes out twice by itself. Show the backend's answer about a sent-in sticker, never predict it.
- Likes and uses are counted without naming anybody. Search history stays on the phone.
- Import limits: a ZIP may hold 5,000 files, 5 MB each, 300 MB in all. What can't be used is counted and shown. The person's own files are only read.
- A deleted sticker is kept 7 days, a cleared library 30 days. Only an exact copy is brought in once; the person decides about lookalikes.
- File names never show as names, also not to screen readers or in WhatsApp.
- Android's automatic backup leaves the library out. The vault goes into a backup file only when the person chooses it.
- iPhone: never say that a pack is added or that the keyboard is on or off. iOS does not tell us.
- Leaving the maker with unsaved work asks first.
- Default profile pictures and the opening screen use only art we drew: no photos of children, no head of a real living person, historic women shown with respect.
- Never run `wipe`, clear the app's data or uninstall the preview app on your phone: it holds your real library. Update it in place.
- **Check:** `gradlew :shared:jvmTest :androidApp:testDebugUnitTest`, `gradlew :androidApp:assembleDebug`, and `gradlew :shared:compileTestKotlinIosArm64 -Pkotlin.native.enableKlibsCrossCompilation=true`.

### Website (`stickerdock-site`)
- Nothing 18+ before the visitor says they are 18 or older, also not through a shared link.
- A Report button on every sticker and pack.
- Shared links keep working: `?pack=<id>`. An iPhone is not offered the Android file.
- `privacy.html` and `terms.html` say what really happens. You read every change before it is public.
- Works from 320 px to wide screens, in light and dark. Short buttons that start with a verb. No claim that can't be proven. No long dashes.
- **Check:** `python site/smoke.py`.

### Admin (`stickerdock-admin`)
- The server decides who is an admin, never this code. Never put the server key in a `VITE_` variable.
- No new direct table use: ask for a named action in `contracts/admin-actions.json`.
- Taking down is final. Hiding can be undone. After a takedown the files are deleted too.
- 18+ pictures are marked. A picture's source is always visible.
- `intake/lib.ts` belongs to the backend: don't edit it here. Don't widen a setting's limits here alone.
- Usable on a phone, sideways and on a tablet. Plain words: no logs, code, table or setting names. Green or amber, with the one thing to do.
- **Check** in `admin/`: `npm ci`, `npm run lint`, `npm test`, `npm run build`.

### Database (`stickerdock-database`)
- A phone and an admin are the same database role, so "signed in" is never enough: check `is_admin()` or the row's owner.
- The public key reads the catalogue views and calls the functions in `catalogue.json`. No table.
- A new view: `revoke all` first, then `grant select`. Never `security_invoker = on` on the catalogue views. Never `security_barrier` on the sticker and pack views.
- A migration only adds. Never edit one that was applied. Never remove a field that is in a contract.
- A change others can notice goes into the contract and its test in the same commit.
- Applying one to the live project needs your yes. Other live changes go into `docs/LIVE_DATA.md`.
- The collector's five tables are left alone. `collection_queue` is ours.
- **Check** in `backend/supabase/test/`: `npm ci`, `npm test`, `python -m unittest test_migrate`.

### Backend (`stickerdock-backend`)
- Trust nothing in a request: the token first, then the size, then the content. The file decides its own type.
- A picture that was taken down is refused (409) and never stored.
- `source_url`, `author` and `license` are kept as they came.
- No key or token in an answer or a log. Errors say what the caller can do.
- `lib.ts` uses only Web-standard code. `contracts/intake.json` and its test change together, only by adding.
- Deploying and setting secrets need your yes.
- **Check** in `backend/supabase/functions/test/`: `npm test`.

### Factory (`stickerdock-factory`)
- If a check can't run, the picture is not published.
- Children, real people, nudity and slurs are decided by fixed checks, never by a setting or a model alone.
- The source stays with the picture up to `credit`. What was taken down is never made again.
- It knows nothing about people: no accounts, likes or backups.
- AI budgets and daily limits are settings. No paid model without your yes.
- The database changes in it are a copy. Don't edit them there.
- Only one repository may have `WORKER_SCHEDULE` on, or stickers are made twice.
- **Check** in `backend/worker/`: `python -m pytest -q`, `python -m ruff check .`.

### Collector (`handNavigation`)
- Never get around a sign-in wall, a block, a rate limit or a human check. The run stops and says so. Only a person signs in, on their own account.
- Only listed sites, or a source you approved.
- The original file, never a thumbnail blown up. The same file is kept once.
- Every picture keeps `source_url`, page, author, licence as stated, and topic. A licence is recorded, never claimed.
- One run at a time per browser profile. Daily limits hold, also after a restart. Unclear results are reported as unclear.
- No collecting of children, private people or accounts, and nothing sexually explicit.
- Local pages listen on `127.0.0.1` only. Logins, profiles and keys are never in Git.
- Migrations only add, only to its own `collect...` tables, and must bear being run again. Applying one or changing the server needs your yes.
- **Check:** the tests of the part you changed. The table is in its `AGENTS.md`.

## 9. Borders between services

- A service knows its own code and its contracts, nothing else about the others.
- The database owns `contracts/`. The backend owns `intake.json`.
- Order of a change: the contract, its owner, then the services that use it. `node tools/all.mjs share` copies it to everybody.
- Adding a field is safe. Never remove or rename one: old app versions would break.
- Until a service has switched over, change it in `stickerlyv2` only, then update its own repository with `tools/split/split.py --update`. The app has switched: change it only in `stickerdock-app`. The collector was always separate.
- Order of switching: database, backend, app, website, admin, factory last.

| Repository | Must never have |
|---|---|
| App | How stickers are made, AI keys, server keys |
| Website | Anything but the public catalogue |
| Admin | Server keys, AI keys |
| Database | AI keys, collector logins |
| Backend | People's data, AI keys |
| Factory | People's accounts, likes, backups; collector logins |
| Collector | Stickers, packs, people, settings |
| Main workspace | Keys, code of a service |

## 10. AI services

- Our own checks always run after an AI. No provider's filter replaces them. When two readings disagree on safety, the stricter wins.
- What a picture is about and whether it may be published are two separate decisions. Content labels never reach the caption writer, the editor, the ranking or the judge.
- Never guess who an ordinary person is.
- A picture a user uploads never goes to Gemini or Cloudflare, only to Groq and, once public, to GPT's review. The vault goes to no service.
- Several keys of one account are a spare, not more allowance. Several accounts for more free use break the providers' terms.
- A restyled picture carries the AI label and its credit and passes every check again. Never redraw a picture with a real person, a child or somebody's mark. No artist's style by name.
- NVIDIA's free models are for tests on a PC, never for the live factory.
- Film data from TMDB, IMDb or OMDb may not feed an app that earns money without an agreement.
- The caption safety check is never switched off on the live project.
- **GPT editor:** only on the Oracle server, with no tools, no web search and no keys. It only adds: it never changes a sticker, its lane or its rank. An answer where it did more than think and write is thrown away.

## 11. Where pictures come from

| Source | Rule |
|---|---|
| Uploads | Wanted, and first in the queue |
| Pinterest | Main source, only through HandNavigate. Credit and takedown are a must |
| Imgflip | Empty templates only. We write the joke |
| Wikimedia clips | Yes. Name the maker and licence |
| Stock photos from Openverse and Wikimedia | Off |
| Flickr, Reddit, Imgur, GIPHY | No |
| Sticker.ly | Only to learn how packs are built. Nothing of it is published, shipped, committed, or used to train or prompt a model |

- Never get round a block or a limit. One account per service.
- Waiting pictures are not deleted; the best are read first.
- Before changing a filter, count the refused pictures by reason. Never put back one that a safety rule or a takedown refused.

## 12. Keys, live data and releases

- Never write a key's value in Git, a document, a chat or a screenshot. Also no email address, phone serial, user id or server address in Git or a document.
- If a key leaks: make it invalid at the provider first, then make a new one.
- Only trusted people may push, because they can use a repository's secrets. No workflow may print one.
- Keep a second copy of the Android signing key. Phones refuse an update signed with another key.
- A new computer gets only the `.env` files of the services worked on there.
- **Live data:** count first, try a dry run, write the reason into the row, make it possible to undo, note it in `LIVE_DATA.md`.
- Never delete many rows or files without your yes for exactly that.
- Pictures sent back to the queue can go public without anybody looking. Filter first.
- `migrate.py` applies every waiting file; one can't be left out.
- After a switch, see one good run first, then delete the old secret.

## 13. How to work

- Read `PRODUCT.md`, `ARCHITECTURE.md`, `CONTENT_POLICY.md` and the top of `WORKLOG.md` before changing anything. Every document is listed in `INDEX.md`.
- Only `docs/status/<service>.md` says what works, and each claim names its test, build or phone check. The newest fact wins: correct a line instead of adding one below.
- What waits for you goes into `WORK_QUEUE.md`, what changed into `WORKLOG.md`. A finished plan is deleted.
- Two core things come first: WhatsApp everywhere, and the AI sticker factory.
- Prove a fault with a failing test before fixing it.
- Say what was seen on a phone or the live system and what was only tested. You look at the live system, not at localhost.
- Text for you and in the products: short sentences, everyday words, no long dashes.
- Several sessions may work in one folder. Commit only your own files, by name.
- Across services: start with `node tools/all.mjs status`, read that service's `AGENTS.md`, run the tests of each one you touched, and use the same first line in every commit.
- A number such as `TODO 14` never changes its meaning. If a task's reading and your own words differ, your words win: ask.

### On your laptop and phone
- Never test on an emulator, and no heavy work on the laptop: it hangs. Prefer GitHub's builds. Never start a second Gradle while another chat's is running.
- One chat drives the phone at a time. Take a screenshot before every tap. Delete screenshots that show people. Never like, follow or post from your phone.
- Give the phone its normal sleep back after a test.
- "Talk first" tasks: bring two or three pictures, let you pick, then build.
- Merging `app/**` or `contracts/**` to `main` releases the app. Show you first, and merge on your yes.
- Hiding a feature takes away only the way in. No code is deleted, and nothing a person made.
- Nobody has seen the app on a real iPhone. Say so until somebody has.

## 14. Store and money

- Never put "WhatsApp" in the app's name or its logo in the listing. Say "works with WhatsApp", never as if we belonged to it.
- Promise only what was seen on a phone. Leave the second WhatsApp out. No numbers we can't back.
- The data safety form, the privacy page and the app must say the same. Say honestly that there is an 18+ lane. Leave children out of the target audience.
- No strong swear words in the listing, masked or not. No real chat and nothing 18+ in its pictures.
- Before a store release: rules to accept before the first upload, deleting an account, blocking a person, a neutral age question, a complaints officer.
- Free, no ads, no watermarks. Never ads on the way to sending, selling user data, tricks that push people, or paying to add to WhatsApp.
- Count only totals, with no tracking across apps. Label ideas and unfinished screens as Preview, and an AI presenter as AI.

## 15. Limits and settings

Live values as written in `stickerdock-database/docs/LIVE_DATA.md`. "Code" means the default in the code.

| Setting | Value | Meaning |
|---|---|---|
| `moderation` | 3 (0 switches it off) | Different people whose reports hide an item |
| `report_clock` | 24 hours, 5 a person, mail off | When an unanswered report hides its item |
| `packs` | Public at 12, full at 15, weekly off | Must stay within WhatsApp's 3 to 30 |
| `publish_policy` | 18+ on, celebrities and politics publish | These switches can only block more, never loosen a rule |
| `gaali_captions` | `masked` (code) | `masked`, `short` or `off` |
| `sticker_fit` | Score 5, at most 12 words (code) | What counts as a sticker |
| `budgets` | 60 pictures, 400 texts, 120 new stickers a day (code) | Groq's free plan ends at about 46 pictures |
| `owner_packs` | On, 40 a day | Your own uploads |
| `people_uploads` | 5 a day each, pictures off | What people send in |
| `screening` | `scan` off since 20 Dec | Copies and tiny pictures are read too |
| `metadata.confirm` | On since 30 Dec, 10 a day | Short safety check of waiting pictures |
| `editor` | GPT writes captions, wait 120 minutes | Then the factory writes the line itself |
| `cloud_backup` | Off | Online copies of a person's stickers |

All settings: [the factory's README](../backend/worker/README.md).

## 16. Rules that disagree

| No. | What | One place says | Another says |
|---|---|---|---|
| 1 | Showing the source | `contracts/RULES.md`: a sticker with a source shows it | App design rules: no source on a sticker. Some licences need the credit |
| 2 | AI label | `CONTENT_POLICY.md`: AI stickers carry a label (Indian IT Rules) | App design rules: no label; the line about AI was taken out |
| 3 | 18+ in the app | `contracts/RULES.md`, also the app's own copy: blurred until the person says 18 or older | The app's `AGENTS.md` no longer lists it |
| 4 | Takedown | This repository's `admin/AGENTS.md` and `CONTENT_POLICY.md`: one click | `stickerdock-admin`: asks first (your decision of 28 Dec) |
| 5 | Content policy copies | The database owns it; copies are never edited | The factory's copy has two rules about people's uploads that the owner's copy lacks |
| 6 | Where app code changes | This repository's `AGENTS.md`: here, until a service has switched | The app switched on 27 Dec, so only in `stickerdock-app` |
| 7 | Flickr, Reddit, Imgur | `MODELS_AND_SOURCING.md`: no | The settings still name them. They bring nothing |
| 8 | Movement | `STICKER_RULES.md`: moving stickers come from real clips | The sound packs use a drawn, moving chai glass |
| 9 | First run | Design rules: at most two short pages | The tour built on 28 Dec in this repository has four |
| 10 | Review before publishing | `CONTENT_POLICY.md`: `publish_policy` can force a review for some sites or raise the quality bar | Your decision of 9 Dec: no review rounds. The code ignores those settings |
| 11 | Public repositories | Your decision of 25 Dec and queue item 21: make them public | `stickerdock-database` and `stickerdock-factory` hold your own words. Their task lists say: take those files out first, history too |
| 12 | Sending to GitHub | Workspace `AGENTS.md`: needs your yes | You said on 27 Dec to push finished work without asking. Releases still need your yes |

## 17. Pending on 2 January 2027

The list with all details is [WORK_QUEUE.md](WORK_QUEUE.md). Read it on GitHub: the copy in this folder is older.

### Checked today on the live database (read only)
- 747 stickers and 53 packs are public. 1,152 pictures wait to be read. No reports are open. New stickers came in today.
- **Three database changes wait for your yes:** `20261231000001` (a second, worse report is not dropped), `20261231000002` (one address can't hide the whole catalogue), `20261231000003` (files of taken-down pictures can be deleted). The other changes named in item 18 of the queue are already live.

### Only you can do these
1. Delete the blocked pictures in list 1 of the review of 25 December. Permanent.
2. Find the server's SSH key. Without it nobody can update the collector or the GPT editor.
3. Copy the Android signing key to a second safe place. It is on this PC since 27 December (`.stickerdock` in your user folder), but `WORK_QUEUE.md` and `KEYS.md` still call it missing. Whether it is the key your releases use was not checked.
4. Make `JUDGE_API_KEY`. Your grading is done, but the sticker judge has never run without the key.
5. Give an address for takedown requests. It is still empty on the website.
6. Decide on the stickers in queue items 8, 9, 13, 14 and 15: keep or hide.
7. Decide on Gemini's free terms, paid storage (about 22 dollars a month for 1 crore stickers) and a paid picture reader.
8. Decide on the disagreements in section 16, first numbers 1, 2, 3 and 11.
9. Put the new `Code.gs` into the Google script, so that mails about reports can go out.
10. Do the other points under "Fix now" in [KEYS.md](KEYS.md).

### Work that is open
- Nine design rules wait for your yes or no (drop or simplify): section 4 of `docs/RULES_REVIEW_SIMPLE_ENGLISH.md` in `stickerdock-app`. The new design already settled some.
- Back up the live database once and try a restore. This has never been done.
- Bring six database files from this repository into `stickerdock-database`: `20261229000001` to `3` (live) and `20261231000001` to `3` (waiting).
- Update the collector on the server, then delete the double pictures. Storage is over the free 1 GB.
- The collector's 09:00 job has been off since 26 December, as last noted on 30 December.
- A removed sticker should also vanish from people's phones. A first try has faults and is not merged.
- On a phone: everything on a real iPhone, adding a pack to WhatsApp Business, moving and keyboard stickers in a real chat.
- One real report from start to end on the live system.
- One key per service instead of one server key for three.

### Your tasks 29 to 52
| State | Tasks |
|---|---|
| The new design of 2 January covers much of these; the list still calls them open | 29, 31, 32, 33, 34, 35, 40 |
| Built, phone or live check open | 36, 37, 41, 42, 48, 49 |
| Partly built | 38 (voice stickers), 39 (templates), 45 (people's uploads), 46 (channels), 47 (pictures from people, switched off), 51 (test with several people) |
| Open or waiting for your choice | 30 (name and logo), 43 (opening screen), 44 (storage), 50 (wider mix), 52 (more a day) |

### In this folder
- 21 changed files and the new folder `tools/split/next/` are not saved to Git. They come from earlier work.
- The folder is 14 commits behind GitHub, and 11 of those 21 files were also changed there. They have to be merged by hand.

## 18. Source files

- **This repository:** [AGENTS.md](../AGENTS.md), [contracts/RULES.md](../contracts/RULES.md), [contracts/README.md](../contracts/README.md), [CONTENT_POLICY.md](CONTENT_POLICY.md), [STICKER_RULES.md](STICKER_RULES.md), [DESIGN_RULES.md](DESIGN_RULES.md), [COMMUNITY_MODERATION.md](COMMUNITY_MODERATION.md), [CONTENT_STRATEGY.md](CONTENT_STRATEGY.md), [MODELS_AND_SOURCING.md](MODELS_AND_SOURCING.md), [AI_SERVICES_SETUP.md](AI_SERVICES_SETUP.md), [GPT_EDITOR.md](GPT_EDITOR.md), [KEYS.md](KEYS.md), [LIVE_DATA.md](LIVE_DATA.md), [SERVICE_SPLIT_PLAN.md](SERVICE_SPLIT_PLAN.md), [PLAY_STORE_LAUNCH.md](PLAY_STORE_LAUNCH.md), [GROWTH_AND_MONETIZATION.md](GROWTH_AND_MONETIZATION.md)
- **Guides per service here:** [app](../app/AGENTS.md), [site](../site/AGENTS.md), [admin](../admin/AGENTS.md), [database](../backend/supabase/AGENTS.md), [backend](../backend/supabase/functions/AGENTS.md), [factory](../backend/worker/AGENTS.md)
- **Other repositories:** `AGENTS.md` in each; `docs/OWNER_TASKS.md` in each service; `docs/DESIGN_RULES.md`, `docs/RULES_REVIEW_SIMPLE_ENGLISH.md` and `docs/research/whatsapp-sound-stickers.md` in `stickerdock-app`; `docs/CONTENT_POLICY.md` and `docs/SOUND_STICKERS.md` in `stickerdock-factory`; `docs/LIVE_DATA.md` in `stickerdock-database`
- **Rules fixed in code:** [policy.py](../backend/worker/stickerworker/policy.py), [StickerRules.kt](../app/shared/src/commonMain/kotlin/app/stickerdock/core/StickerRules.kt), [settingsRules.ts](../admin/src/lib/settingsRules.ts)
