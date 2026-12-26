# Indian sticker packs: grouping, names, occasions and captions

**State, 25 Dec 2026:** packs by theme, the naming rules, the caption rules and the occasion calendar are built (public at 12 stickers, full at 15); five different reactions per pack and taking seasonal packs away after their date are not.

Desk research of 3 Dec 2026, web only. Evidence is thin in places and says so. "Synthesis" means a recommendation, not a sourced fact.

## Sources actually read (fetched, or search-snippet only, as marked)
- COMI-LINGUA paper (fetched HTML): https://arxiv.org/html/2503.21670
- ICON-2016 corpus analysis (fetched): http://openhumanitiesdata.metajnl.com/articles/10.5334/johd.44/ (DOI 10.5334/JOHD.44). Note: arXiv 1912.13109 is a Hinglish offensive-language paper, not the WhatsApp corpus: https://arxiv.org/abs/1912.13109
- Nature HSSC paper on Hinglish on social media (snippet only): https://www.nature.com/articles/s41599-024-03058-6.pdf
- Saveyra App Store listing (fetched): https://apps.apple.com/us/app/saveyra/id1377533326
- Sticker Babai on Malavida (fetched): https://www.malavida.com/en/soft/sticker-babai/android/
- STICKR / Hindi Stickers listings (snippet only): https://apps.apple.com/us/app/-/id1527460554 , https://apps.apple.com/us/app/id1467008911
- Google India, YouTube 2025 trends (fetched): https://blog.google/intl/en-in/products/platforms/2025s-biggest-trends-on-youtube-that-gave-india-a-new-shared-vernacular/
- Idiotic Media, March 2026 Indian meme templates (fetched): https://idiotic.media/10-indian-meme-templates-that-went-viral-in-march-2026/
- Meme/slang coverage (snippet only): https://theprint.in/feature/6-7-waah-shampy-waah-memes-2025/2815262 , https://openthemagazine.com/cover-stories/hey-there-delulu , https://vice.com/en/article/what-it-all-memes-for-desi-gen-z
- Calendarific India 2027 holidays (fetched): https://calendarific.com/holidays/2027/IN
- Diwali 2027 (snippets): https://www.drikpanchang.com/hindu-festivals/diwali/diwali.html
- CBSE 2027 date sheet (snippet): https://newsonair.gov.in/cbse-releases-2027-board-exam-date-sheet-exams-begin-16th-february/
- IPL 2027 window (snippets): https://www.mykhel.com/cricket/ipl-2027-to-start-earlier-as-bcci-confirm-new-dates-for-tournament-reason-revealed-441201.html , https://www.wisden.com/series/ipl-2026/cricket-news/explained-why-ipl-2027-may-start-earlier-than-previous-seasons
- Wedding muhurat (snippets): https://www.azafashions.com/blog/blog-indian-wedding-muhurat-dates-nov-dec-2026-outfit-planner/ , https://www.wedmegood.com/blog/best-hindu-wedding-dates-in-2027-auspicious-marriage-dates-for-your-big-day/amp
- Personality-rights coverage (snippets): https://www.livelaw.in/high-court/delhi-high-court/personality-rights-cant-extinguish-caricature-lampooning-parody-unless-commercial-exploitation-546926 , https://spicyip.com/2026/09/part-i-the-road-not-taken-down-delhi-hc-starts-sorting-the-personality-rights-salad-platter.html , https://www.verdictum.in/amp/delhi-high-court/abhishek-sharma-v-ashok-kumar-and-others-2026dhc10534-personality-rights-1626680 , https://www.livelaw.in/high-court/delhi-high-court/delhi-high-court-protects-cricketer-yuvraj-singhs-personality-rights-against-ai-misuse-orders-take-down-of-deepfakes-543872 , https://www.barandbench.com/news/litigation/delhi-high-court-protects-karan-johars-personality-rights-bars-misuse-of-morphed-images-kjo-acronym

Not found despite searching: a ranked list of most-downloaded India sticker packs, per-intent usage statistics, Play Store pack titles. The PDF fetches of both arXiv papers returned unreadable binary, so only HTML/abstract views were used.

## 1. Directives for the pipeline
There is no public data on pack performance, so items marked "synthesis" are judgement calls to A/B test, not findings.

**Grouping signal**
1. Group on one specific topic hook, then split by reaction intent inside it. Competing apps sell by narrow situation: Saveyra's packs are Valentine Week, Heartbreak, Happily Single, Cute Couple Conversation, Long Distance Love, Untold Things, One-Sided Love, College Romance (Saveyra listing). STICKR organizes by creators, comedians, cult films and memes (STICKR listing). Sticker Babai's categories are Memes, Movies, Humor, Politics, Sport (mainly cricket), Famous people (Malavida). Synthesis: "generic" packs likely come from clustering on visual or caption embedding alone. Add a required `topic` field (situation or community, e.g. hostel life, WFH Monday, shaadi season) and refuse to build a pack without one.
2. Prefer a situation or persona over a bare emotion ("Group chat ka Sharmaji" over "Funny"). Synthesis.
3. Within a topic, require intent coverage (section 3): at least 5 distinct intents per pack, no intent over 25 percent.
4. Dedupe near-identical art or captions inside a pack; one template per pack unless the template is the topic.

**Naming**
- Specific hook plus one Hinglish flavour word, 2 to 5 words. Ban generic words (Funny, Cool, Best, Mix, Collection, Pack). Saveyra's names are the model of specificity. At most one emoji. Avoid translated-sounding names ("Humorous Reactions"). Synthesis.
- Put the occasion or community in the name when seasonal (section 2) and retire the pack after the window.
- No real person's name or film title in a pack title unless cleared (section 7).

**Pack size** (synthesis; no source found). WhatsApp's limit is 3 to 30 stickers per pack (from memory, not re-verified here). Target 12 to 24: room for intent coverage, still curated. Do not pad to 30; drop packs under 8.

**Harvest seeds, next two quarters** (dates in section 2)
- Q1 2027 (Jan-Mar): board exams and exam stress, JEE Main, Republic Day, Maha Shivaratri, Holi, Eid, IPL pre-season, wedding season tail, Valentine's and single life.
- Q2 2027 (Apr-Jun): IPL playoffs, results anxiety, summer heat and power cuts, Ram Navami, Bakrid, travel and holidays, early monsoon.
- Always on: office/WFH, hostel/college, payday and broke, chai and food, delivery apps, traffic, family WhatsApp groups, relatives.
- Plus current-meme seeds refreshed monthly from roundups such as Idiotic Media (sections 4 and 5).

**Caption model prompt rules** (synthesis anchored on section 4 evidence)
- Roman-script Hinglish, Hindi-dominant (the ICON WhatsApp subset was about 79 percent Hindi tokens and 11 percent English), 2 to 6 words (the same paper says WhatsApp messages are typically 2-5 words).
- Casual spelling, light punctuation, at most one emoji, no Devanagari unless asked.
- One intent per caption; it must work without the image.
- Say what a friend would type; no literal translations. Ban formal Hindi (aapka, kripya, dhanyavaad) except as a joke.
- Caption the feeling for the pack topic, not the picture content.

Example snippets (illustrative voice written by me, not quoted from any corpus):
```
SYSTEM: You write sticker captions for Indian WhatsApp group chats.
Voice: a 22-year-old texting friends. Roman-script Hinglish, Hindi-heavy,
English only for words people really say in English (boss, salary, wifi, sorry).
Length: 2-6 words. No full stops. At most one emoji. One intent per caption.
Never translate an English idiom word for word.
Pack topic: {topic}. Required intent: {intent}.
Return 3 candidates, shortest first.
```
```
Topic: month-end broke   Intent: refuse
GOOD: "bhai udhaar nahi milega" / "salary aane do pehle" / "abhi wallet khali hai"
BAD:  "I am unable to lend money currently" / "Kripya dhairya rakhein"
```
```
Topic: shaadi season   Intent: late
GOOD: "bas 5 min mein aa raha hu" / "baraat nikal gayi kya"
BAD:  "Main shighra pahunchunga"
```

## 2. Occasion calendar (approximate; lunar dates can shift a day; sources disagree in places)
Dates below are from https://calendarific.com/holidays/2027/IN unless noted; several are marked provisional there.
- Republic Day: Tue 26 Jan 2027.
- Board exams: CBSE Class 10 and 12 start 16 Feb 2027; Class 10 ends 9 Mar, Class 12 ends 9 Apr (https://newsonair.gov.in/cbse-releases-2027-board-exam-date-sheet-exams-begin-16th-february/). JEE Main Session 1 listed 20-28 Jan 2027 by a single source; Session 2 unknown; NEET UG 2027 date not announced (unverified, snippets).
- Maha Shivaratri: Sat 6 Mar. Eid al-Fitr: about Wed 10 Mar (provisional). Holi: Mon 22 Mar (Holika Dahan about 21 Mar; some sources say 23 Mar).
- Chaitra Navratri: about 7 Apr (one source). Ram Navami: Thu 15 Apr. Bakrid: about Mon 17 May (provisional). Muharram: about Wed 16 Jun (provisional).
- IPL 2027: not officially confirmed in the sources. Reports say an earlier window than 2026, around 10 Mar to 15 May (one report), versus the originally circulated 14 Mar to 30 May. Unverified. Cricket drives the Mar-May peak; match results are daily triggers.
- Independence Day: Sun 15 Aug. Raksha Bandhan: Tue 17 Aug. Janmashtami: Wed 25 Aug. Ganesh Chaturthi: Sat 4 Sep. Onam: Sun 12 Sep.
- Sharad Navratri: about 30 Sep or 1 Oct. Dussehra: Sat 9 Oct (one source says 10 Oct). Diwali: Fri 29 Oct is best supported; one source gives 28 Oct and one outlier 8 Nov (https://www.drikpanchang.com/hindu-festivals/diwali/diwali.html). Bhai Dooj: about Sun 31 Oct. Christmas: Sat 25 Dec.
- Wedding season: restarted after Dev Uthani Ekadashi on 20 Nov 2026. Sampled muhurat dates include 21 and 24-26 Nov and several in 1-13 Dec 2026, with lists varying by panchang (https://www.azafashions.com/blog/blog-indian-wedding-muhurat-dates-nov-dec-2026-outfit-planner/). Kharmas pause from mid-December to about Makar Sankranti in mid-January. 2027 muhurat lists were sparse in results (https://www.wedmegood.com/blog/best-hindu-wedding-dates-in-2027-auspicious-marriage-dates-for-your-big-day/amp). A "52 lakh weddings" figure appears in a headline (https://www.boldsky.com/insync/india-winter-wedding-season-2026-52-lakh-weddings-173725.html) with no methodology found: unverified.
- Not sourced, general knowledge only, verify before relying: monsoon onset June to September; month-end and 1st-of-month payday jokes; Valentine's Week 7-14 Feb; New Year; Monday blues and Friday mood; result days; Makar Sankranti/Lohri/Pongal mid-January; Karwa Chauth and garba in autumn.

## 3. Reaction-intent taxonomy
No source gave a measured intent distribution. Grounding is limited to the Saveyra pack names (situational romance), the Hindi Stickers listing's "special Hindi expressions & Hindi reactions" (https://apps.apple.com/us/app/id1467008911) and Sticker Babai's category labels. The list is my synthesis; validate it against your own send/share telemetry.
- Core (a general pack should hit at least 5): agree/haan, refuse/nahi, laugh, sarcasm, congratulate, mock/roast, sulk/naraz, thanks, sorry, shock, good morning/night, bye.
- Situational: hungry/chai, late/on my way, broke/udhaar, sleepy, bored, busy/in a meeting, angry, love/miss you, heartbreak, stress/tension, don't care, wait/hold on, seen-but-ignoring, who asked, flirt, jealous, proud, pre-exam/result nerves.
- Rule: each sticker maps to exactly one intent so the pipeline can check coverage per pack.

## 4. Hinglish caption register
What is actually published:
- Script: users "use Roman script for everything, transliterating Hindi as necessary"; there is no standardised spelling, so one word has many spellings (ICON-2016 analysis, http://openhumanitiesdata.metajnl.com/articles/10.5334/johd.44/). The Nature HSSC paper agrees most users prefer romanised text (snippet).
- WhatsApp subset (3,218 tokens): about 79 percent Hindi, 11 percent English, 10 percent universal (punctuation, emoji, numbers); messages typically 2-5 words; short English forms such as "thnk u" and "ofc" appear (same page). The page quotes no full messages.
- COMI-LINGUA (125,615 filtered instances from news, X, YouTube and political sources, so more formal and broadcast than chat): English words sit inside Hindi sentences. The paper's example is "Kal mujhe hai, but will be an issue" (my extraction was incomplete). Sentences kept only at code-mixing index 9 or more; average about 19 (https://arxiv.org/html/2503.21670). Not WhatsApp data: use it for mixing patterns, not chat tone.
- Slang: 68 percent of surveyed Indian Gen Z (14-24, April 2025, SmithGeiger via Google) say they use slang picked up from internet videos or memes (https://blog.google/intl/en-in/products/platforms/2025s-biggest-trends-on-youtube-that-gave-india-a-new-shared-vernacular/). That post names "Tung Tung Tung Sahur" and Italian brainrot as shared shorthand. "6-7" was reported with influencers pitching it as an alternative to Hindi "19-20" (https://theprint.in/feature/6-7-waah-shampy-waah-memes-2025/2815262, snippet).
- Film-dialogue memes, March 2026: "Bachcha Hai Tu Mera" (from Dhurandhar) and "Main ek khush khabri lekar aaya hoon" (Khatta Meetha) (https://idiotic.media/10-indian-meme-templates-that-went-viral-in-march-2026/). Film lines carry copyright and personality risk (section 7).

Natural versus unnatural (synthesis; I found no study of "corporate Hinglish"): natural is short, with a Hindi grammatical spine, English nouns and fillers (bro, sorry, boss), clipped spellings and trailing particles (yaar, na, toh, bhai). Unnatural is a full English sentence with one Hindi word dropped in, Sanskritised Hindi, long grammatical sentences, brand-voice exclamations and literal translations of English idioms. I found no published corpus of real group-chat replies to quote; the sample phrases in section 1 are not sourced.

## 5. Real pack titles found
Count: 8 actual pack names, all from the Saveyra listing (https://apps.apple.com/us/app/saveyra/id1377533326): Valentine Week; Heartbreak; Happily Single; Cute Couple Conversation; Long Distance Love; Untold Things; One-Sided Love; College Romance.
Category-level labels, not pack titles: Memes, Movies, Humor, Politics, Sport, Famous people (Sticker Babai); popular YouTubers, stand-up comedians, Hindi cult movies, trending memes (STICKR, snippet). Voice words in Saveyra's description: "dil ki baat", "Mogambo style".
I could not retrieve real titles from Sticker.ly, Play Store or discovery feeds; that needs a browser session or API access. None invented.

## 6. Coherence
Little published evidence. Observed pattern: catalogues pick a narrow situation and keep it (Saveyra's romance sub-situations, STICKR's per-creator packs). Synthesis checklist: one art style and palette per pack; a recurring character or object where possible; consistent caption font, size and position; one voice (all casual lowercase, or all dialogue-style, not both); intent coverage rather than 24 variants of one joke; a tray icon that shows the topic; a title that matches the contents. Auto-reject a pack when style spread (for example embedding distance) or caption-voice variance passes a threshold tuned on hand-labelled good and bad packs.

## 7. Policy reality for Bollywood, film and celebrity stickers
- Delhi High Court has issued a long run of personality-rights orders protecting name, image, likeness and voice against AI deepfakes, morphed or obscene content and unauthorised merchandise. Reported plaintiffs include Aishwarya Rai Bachchan (Sept 2025), R. Madhavan (Dec 2025), Vivek Oberoi, Jubin Nautiyal, Sonakshi Sinha, Arjun Kapoor, Aman Gupta, Yuvraj Singh, Naga Chaitanya, Sri Sri Ravi Shankar, Karan Johar, Abhishek Sharma and Kriti Sanon; dates for some are unclear (https://www.livelaw.in/high-court/delhi-high-court/delhi-high-court-protects-cricketer-yuvraj-singhs-personality-rights-against-ai-misuse-orders-take-down-of-deepfakes-543872 , https://www.barandbench.com/news/litigation/delhi-high-court-protects-karan-johars-personality-rights-bars-misuse-of-morphed-images-kjo-acronym). SpicyIP counted five interim orders between 4 and 13 Aug 2026 alone (https://spicyip.com/2026/09/part-i-the-road-not-taken-down-delhi-hc-starts-sorting-the-personality-rights-salad-platter.html). Any blocklist goes stale within weeks, and it covers non-film people too (cricketers, entrepreneurs, spiritual leaders). Treat the list as a floor and refresh it on a schedule.
- Counterweight: in 2026 the court said personality rights should not be used to suppress caricature, lampooning or parody absent commercial exploitation, and decrees have carved out news, criticism, satire, parody, caricature and fan expression (https://www.livelaw.in/high-court/delhi-high-court/personality-rights-cant-extinguish-caricature-lampooning-parody-unless-commercial-exploitation-546926 , https://www.verdictum.in/amp/delhi-high-court/abhishek-sharma-v-ashok-kumar-and-others-2026dhc10534-personality-rights-1626680). Per snippets; I did not read the orders. Not legal advice.
- Higher risk for us (synthesis from the above): AI-generated or morphed faces of real people, cloned voices, merchandise-like use (a pack sold or promoted with a name or face), obscene or sexual content of anyone real (also a hard rule here), and AI-recaptioned or remade versions of real people. Film stills and dialogue add copyright exposure separate from personality rights. I found no India-specific ruling on stickers (unverified either way).
- Lower risk: original illustrated characters, generic archetypes (uncle, auntie, hostel, office), and clearly non-commercial fan-expression edits. Keep source credit and the takedown flow.
- Practical: keep the blocklist as data with a last-reviewed date; block names in pack titles and captions as well as faces; default AI outputs to no recognisable real face.
