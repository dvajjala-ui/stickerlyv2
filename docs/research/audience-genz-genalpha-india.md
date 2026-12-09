# Young India wants humour, honesty and safe trends

**Status (9 Dec 2026).** Asked by the owner on 9 Dec 2026 as TODO point 18(e) (how Gen Z, "in,asot" and Gen Alpha
would like the app; maybe support a cause) and the trend half of 18(f) (politics, movies and other trending topics as
sticker content). The owner's word "in,asot" is unclear and was read as millennials. This page is research only:
nothing is built, no setting was changed, and no proof of concept starts until the owner answers the questions at the
end. Sources are the research notes of 9 Dec 2026 (web, every fact dated and linked) and the repository files named
below. Claims the notes could not confirm at a primary source are marked "(not verified)". Not legal advice.

**Short answer.** Young Indians will like StickerDock for the reason it was built: WhatsApp is where they already are
(**94% of Indian monthly WhatsApp users open it daily, about 38 minutes a day**, Sensor Tower for Nov 2025) and
**nearly 80% of Indian Gen Z say they rely on images and GIFs to express themselves** (Snap/BCG, Oct 2024). The
cheapest wins are tone and honesty: **87% of Indian 13-28s say humour is how their generation talks about serious
things**, four in five feel brands' online jokes sound like "older people trying to joke with them" (Omnicom/Snapchat,
Sept 2026), and about **30% say forced slang or trend-chasing hurts a brand** (Rukam/YouGov, Sept 2026). "Supporting a
cause" is credible only as visible action with a named partner, paid outside the app; in-app donations run into
Apple's approved-nonprofit rule, Google Play's tax-exempt paperwork and India's FCRA and 80G regimes, and political
causes are the least accepted by Indians of every age. Trending topics split cleanly: cricket reactions as original
art, festivals and short film-dialogue remakes are safe; film stills and IPL frames "as found" carry copyright
exposure that the mandatory credit-and-takedown flow must absorb inside the 3-hour window the Feb 2026 IT Rules set;
altered politician likenesses are the one lane where people were arrested in 2025-2026. The worker's trends stage
already reads the best free India signal (Google Trends RSS, live on 9 Dec 2026); the next free additions are
YouTube's India chart and Tenor's trending terms, and the paid ones (X at $0.010 per trends request) are owner
questions.

## Problem

The owner's 9 Dec 2026 message (read line by line in `docs/TODO.md`, point 18) asks how Gen Z, millennials and Gen
Alpha would like the app, whether it could support a cause, and whether politics, movies and other trending topics can
become sticker content. The repository answers none of this directly. The product page describes the user as someone
in India with more than one WhatsApp who sends Hinglish reactions all day; no page says who that is by age, which
languages beyond Hindi matter, or what a sixteen-year-old on a parent's phone should see. The 18+ adult-humour lane
and the owner's wish for anonymous-only accounts (18(a)) pull the store rating towards adults; the wish to reach Gen
Alpha pulls the other way, and Indian data law since 14 Nov 2025 treats everyone under 18 as a child. "Support a
cause" has no format, partner or legal check. Trending topics already feed the worker, but the politics switch
defaults to publish, the politician filter runs at create time rather than when a trend is stored, and since 9 Dec
2026 nothing is held for review, so every lane's risk lands on the hard rules and the takedown flow.

## How it works today

**Audience and voice.** The promise is one sticker library for every WhatsApp on the phone plus fresh AI-made reaction
stickers every day, for people in India who send mostly Hinglish reactions and are tired of Sticker.ly's re-adding,
lost stickers, ads and paywalls (`docs/PRODUCT.md`). The content strategy sets the voice: India and Hinglish first,
"Hinglish > English > Hindi", the romanised spellings people type, captions of a few words in Anton or Noto Sans
Devanagari, and local situations (chai, office, exams, salary, traffic, shaadi, cricket, festivals) over generic
humour (`docs/CONTENT_STRATEGY.md`). No regional language beyond Hindi is in the pipeline. Accounts, payments and
community uploads are out of this release; points 16 and 18(a) ask for anonymous-only accounts later.

**The 18+ lane and the hard rules.** `docs/CONTENT_POLICY.md` fixes six never-publish rules: sexually explicit
material; anything sexual about a real identifiable person; anything not wholesome involving a child, with no adult
label near a possible minor; hate, caste or religious abuse, harassment and gore; people under standing court orders;
jokes about tragedy victims and false claims about real people. The 18+ lane is adult humour on clothed art (double
meaning, flirty and spicy lines, savage roasts, mild gaali humour, dark and drinking jokes), self-declared 18+,
blurred until opted in, never in the default feed and never mixed into general packs; users' own explicit imports live
in an offline vault. Every published sticker carries a source credit and an AI-generated label where AI made or
captioned it. A report from the app hides an item after three different reporters, and a takedown stores the hashes so
the image is never ingested again, with a target of hours (3 for court or government orders, 2 for non-consensual
intimate imagery). Since 9 Dec 2026 a plain photo of a private child is never published unchanged (TODO point 3). Film
dialogue is fine as a short quote; song lyrics only as a short phrase.

**Politics and famous people.** `backend/worker/stickerworker/policy.py` keeps the hard rules as pure functions.
Court-protected people (the `protected_people` table, seeded with the Delhi and Bombay High Court names and their
catch-phrases such as "jhakaas") are always rejected, in pictures and in captions. A politics signal fires when the
vision model flags politics or when a name or pun from `POLITICS_RE` (modi and its puns, kejriwal, owaisi, mamata
banerjee, rahul gandhi, amit shah, yogi adityanath, bjp, congress party, lok sabha, elections, chunav, neta ji and
more) appears in the picture's text, tags or caption. That signal blocks only when `publish_policy.politics` is
"block"; the default in the worker's settings is "publish", and the owner's 9 Dec 2026 decision removed every review
round, so the switches can block but never hold ("politics publishes unless set to Never", TODO point 3). The
`celebrities` switch works the same way.

**Categories and the trends table.** The core migration seeds `categories.enabled` with reactions, funny, hinglish,
movies, old_movies, songs, memes, dark, relationship, office, festivals, animals (since switched off), baby, trending
and adult, and creates a `trends` table of day, title, summary, keywords, category, source, source URLs, score and an
active flag, unique per day and title, writable by admins only
(`backend/supabase/migrations/20261105000001_core.sql`). The `trends` stage
(`backend/worker/stickerworker/pipeline/trends.py`) fetches Google's Daily Search Trends RSS for India about every
three hours, keeps only titles, keywords and up to three news links per item (never bodies or images), drops items
older than 48 hours, drops anything whose words hit a sensitivity list (death, murder, accident, blast, riot, flood,
suicide, war, "passes away" and so on), skips titles that name a protected person, files items under festivals, movies
or songs by word lists and everything else under trending, scores Google items by the log of their approximate
traffic, and deactivates fetched trends older than 48 hours while leaving owner-entered topics alone. PIB's
press-release feed has a parser but has been off by default since 8 Dec 2026: its address began serving an HTML page
and its titles never became a sticker topic. A trend reaches a sticker by an explicit trend id or by a phrase match on
caption, description or tags. Nothing in this stage checks for politicians; that check happens at create time under
the "publish" default above.

**First run and engagement.** TODO point 13 (done 9 Dec 2026) gives a first run of one page (pick moods, optional 18+,
Skip at the top, stickers visible from the first second), an 18+ switch in the top bar that asks the age question once
when turned on and is one tap to turn off, a "For you" row built from the moods picked and from words that recur on
stickers the user sends (two sends or more), and a weekly "Your sticker week" recap with no streaks and no reminders,
written to respect India's 2023 dark-pattern rules. A language pick was in the plan; the done note lists moods and 18+
only. TODO point 2 records that the three 18+ collection topics (dark_memes, adult_humor, dirty_jokes) were verified
on 9 Dec 2026 and are now in the daily rotation.

**Already researched.** Indian pack taste, the Hinglish register, the 2027 occasion calendar and the
personality-rights case list are in `docs/research/pack-curation-india.md`; trend selection for packs (a shortlist
with event date, a verified context line and an expiry, 6-12 stickers per drop, the 48-hour window as the first cut)
is in `docs/research/sticker-factory-plan.md`. This page does not repeat them.

## What competitors and research say

### WhatsApp is a daily habit, and Indian Gen Z talks in pictures and jokes

TechCrunch reports WhatsApp "used by more than 500 million people" in India (a 2021 government figure) and Sensor
Tower data for Nov 2025 showing **94% of Indian monthly users open it daily, about 38 minutes a day** (US 59%, about
23 minutes), monthly users up 6% year on year while downloads fell about 49%, and WhatsApp Business monthly users up
130% since 2021 ([TechCrunch, 14 Dec
2025](https://techcrunch.com/2025/12/14/whatsapps-biggest-market-is-becoming-its-toughest-test)). WhatsApp last
confirmed 400 million Indian users on 26 Jul 2019
([TechCrunch](https://techcrunch.com/2019/07/26/whatsapp-india-users-400-million/)). India had 806 million internet
users and 491 million social media identities at the start of 2025; 13-17-year-olds are 8.6% of the population and
under-18s about 29%; the report gives **no WhatsApp figure and no age split of social users** ([DataReportal Digital
2025: India](https://datareportal.com/reports/digital-2025-india)). IAMAI-Kantar counts **958 million active internet
users, 57% rural**, 61% watching short video and AI-feature use at 57% among 15-24-year-olds ([YourStory, 29 Jan
2026](https://yourstory.com/2026/01/indias-internet-user-base-crosses-950-million-2025-iamai-report)); the 2024
edition found 57% prefer Indian languages, Hindi first ([Business Standard, 16 Jan
2025](https://business-standard.com/india-news/india-s-internet-users-to-exceed-900-mn-in-2025-driven-by-indic-languages-125011600835_1.html)).

Snap and BCG put Indian Gen Z at **377 million people** and found "nearly 80% rely on images, GIFs, and immersive
visuals to express themselves" ([Snap newsroom, 16 Oct
2024](https://newsroom.snap.com/how-gen-z-is-shaping-the-new-india)). Urban Gen Z is about 16% of the urban
population; 42% prefer English for reading, but local languages dominate video (56%) and audio (57%) ([Google-Kantar
via Storyboard18, 8 Aug
2025](https://www.storyboard18.com/digital/91-of-gen-z-in-india-turn-to-social-media-for-news-google-kantar-study-78577.htm)).
The Omnicom/Snapchat humour study of 13-28-year-olds in six countries found that in India **87% say humour is how
their generation talks about serious things, 90% that it lets them say what they would not say directly, 91% pay
closer attention to funny brands, 93% tell others about them**, and four in five feel brands' online humour is "older
people trying to joke with them" ([Social Samosa, 18 Sep
2026](https://www.socialsamosa.com/report/91-india-next-gen-pay-attention-brands-use-humour-12549059)). Rukam Capital
and YouGov (4,002 Indians aged 18-29 in 18 states) found **82% expect honesty and transparency** and about 30% say
influencer overuse, forced slang or trend-chasing hurts a brand ([MediaNews4U, 25 Sep
2026](https://www.medianews4u.com/82-of-gen-z-demand-brand-transparency-51-prioritise-quality-rukam-capital-study/)).
Outside India, 50% of Gen Z disengage when a brand forces a connection and 34% lose trust at performative activism
([Mediaweek, 24 Mar 2026](https://www.mediaweek.com.au/brands-missing-the-mark-with-gen-z), sample country not
stated), and 74% of US and Canadian Gen Z react negatively on learning marketing was AI-made ([Marketing Dive, 12 Aug
2026](https://www.marketingdive.com/press-release/20260812-the-ai-backlash-nearly-three-in-four-gen-z-have-punished-a-brand-over-ai-m-1/)).
The only sticker volume figure anywhere is WhatsApp's 2020 "billions of stickers are sent every day" ([WhatsApp blog,
21 Apr 2020](https://blog.whatsapp.com/staying-connected-through-stickers)).

Millennials appear only at the edges of the notes: 57% of millennials (63% of Gen Z) say they are more likely to buy
from companies that speak out on causes ([Sprout Social, 16 Oct
2025](https://sproutsocial.com/insights/brand-activism/), country not stated); over half of India's young workforce
lives paycheck to paycheck ([Deloitte India, 22 May
2025](https://www.deloitte.com/in/en/about/press-room/on-the-job-learning-drives-career-growth-for-94-precent-of-genzs.html));
and the r/ThirtiesIndia thread cited in `sticker-factory-plan.md` shows thirty-somethings saving stickers friends send
and making their own from reaction images
([Reddit](https://www.reddit.com/r/ThirtiesIndia/comments/1xbn4xo/millennials_where_do_you_get_your_whatsapp/)).

### Teens have a phone at home but often not their own; Gen Alpha is seen only through parents

ASER 2024 (rural) found about **90% of 14-16-year-olds have a smartphone at home and 82.2% can use one, but only 27%
of 14-year-olds and 37.8% of 16-year-olds own one** (boys 36.2%, girls 26.9%)
([ThePrint](https://theprint.in/india/education/in-rural-india-82-2-teens-aged-14-16-know-how-to-use-smartphone-but-only-57-use-it-for-studies/2467560);
[Ideas for
India](https://www.ideasforindia.in/topics/human-development/youth-s-digital-readiness-in-rural-india.html)).
LocalCircles' urban parent survey (57,000+ responses, 302 districts) reports 49% of 9-18-year-olds on screens 3+ hours
a day, 22% 6+ hours, and a split on how to verify parental consent (25% a central Aadhaar system, 27% a parent's
mobile or email without Aadhaar) ([LocalCircles, 22 Dec
2025](https://localcircles.com/a/press/page/children-social-media-addiction)). For Gen Alpha, a survey of 1,075
parents of 4-15-year-olds found 75.7% use smartphones, **18.5% have their own social accounts, 32.9% follow
influencers "often through parent-supervised accounts"**, and 78.1% of parents set device rules ([Social Samosa, 10
Mar 2026](https://www.socialsamosa.com/report/gen-alpha-brand-discovery-from-youtube-ads-11192163)). The share of
teens on a parent's phone is measured nowhere in the notes; ownership and access are the only proxies. For contrast,
WhatsApp reaches only 24% of US teens ([Pew, 9 Dec
2025](https://www.pewresearch.org/internet/2025/12/09/teens-social-media-and-ai-chatbots-2025/)).

### Minors in law and in the stores: no tracking under 18, and adult humour rates 17+

The DPDP Act 2023 s.9(3) says a data fiduciary "shall not undertake tracking or behavioural monitoring of children or
targeted advertising directed at children", a child being anyone under 18 ([DPDPA
s.9](https://dpdpa.com/dpdpa2023/chapter-2/section9.html)); commentators read the ban as covering first-party tracking
too, with contextual (non-tracking) recommendation generally outside it
([CyberPeace](https://cyberpeace.org/resources/blogs/prohibition-of-behavioral-tracking-and-targeted-advertising-for-children-under-the-dpdp-act-2023);
[CUTS](https://cuts-ccier.org/pdf/regulation-of-behavioural-monitoring-and-targeted-advertisements-directed-at-children-ensuring-personalisation-benefits-children.pdf)).
The DPDP Rules were notified on 14 Nov 2025; Rule 10 requires verifiable parental consent through reliable
identification such as Digital Locker, and the core rules take effect eighteen months after publication, about May
2027 ([SCC Online, 26 Dec
2025](https://www.scconline.com/blog/post/2025/12/26/digital-personal-data-protection-rules-2025-key-highlights/);
[LiveLaw, Nov
2025](https://www.livelaw.in/amp/top-stories/digital-personal-data-protection-rules-2025-notified-309928)).

Google Play requires a declared target audience, and any app that includes children must meet the Families policy: a
neutral age screen for mixed audiences, non-personalised ads for children, an "adult action" (PIN, birthdate, photo
ID) before children reach adult areas, and no targeting of children by apps focused on anonymous or stranger chat
([Play target audience](https://support.google.com/googleplay/android-developer/answer/9867159); [Play Families
policy](https://support.google.com/googleplay/android-developer/answer/9893335)); a snippet dates a stricter
anonymous-chat rule to 26 Aug 2026 (not verified) ([Play policy
updates](https://support.google.com/googleplay/android-developer/answer/17122218)). Play's Teen rating covers crude
humour and possibly strong language, **Mature 17+ covers "sexual content and/or strong language"**, and rating
authorities can change a rating after review ([Play content
ratings](https://support.google.com/googleplay/answer/6209544); [Play Console rating
help](https://support.google.com/googleplay/android-developer/answer/188189)). Play's Sexual Content and Profanity
policy bans apps that "contain or promote sexual content or profanity" with no age-rating carve-out ([Play restricted
content](https://support.google.com/googleplay/android-developer/answer/9878810)). Apple replaced 12+ and 17+ with
13+, 16+ and 18+ on 24-25 Jul 2025, with a 31 Jan 2026 deadline for the new questions ([Apple developer
news](https://developer.apple.com/news/?id=ks775ehf);
[TechCrunch](https://techcrunch.com/2025/07/25/apple-broadens-app-stores-age-rating-system)); its guidelines require
UGC apps to filter, report and block, and creator apps to use "an age restriction mechanism based on verified or
declared age" (1.2.1(a)) ([Apple guidelines](https://developer.apple.com/app-store/review/guidelines/)). Sticker.ly,
the reference competitor, is rated 4+ on the India App Store with 54k ratings averaging 4.7 and a ₹139/month
subscription ([App Store India](https://apps.apple.com/in/app/sticker-ly-sticker-maker/id1458740001)), and about 343.5
million installs by a third-party estimate ([AppGoblin, 7 Dec
2026](https://appgoblin.info/apps/com.snowcorp.stickerly.android)).

### Causes: Indians want proof of action, distrust brand activism and reject politics

The only India-wide cause survey found is old. YouGov India (1,010 urban online adults, Dec 2018) found **76% want
brands they like to have a point of view, 63% believe brands exploit social issues to promote themselves**, 34% say
brands should refrain from political or social views (37% among 18-29s), environment, education, human rights and
health awareness are the most acceptable causes, **political opinions are least favoured "across all demographics"**,
and the preferred proof is "sharing examples of support or action" (46%) ([YouGov
India](https://yougov.com/articles/22204-brands-take-stand-do-so-caution)). Havas found 70% of Indian 16-24s more
willing to buy from a brand that takes a stand (Oct 2022)
([MediaNews4U](https://www.medianews4u.com/gen-zs-willing-to-consider-brands-that-stands-up-for-environmental-and-social-causes-report/)).
Edelman's 2025 line is that trust "is earned through relevance, responsiveness, and relentless clarity of action", not
purpose statements; only 27% would trust a brand more for ignoring culture ([Edelman
2025](https://www.edelman.com/trust/2025/trust-barometer/special-report-brands)). A Statista figure that 59% of urban
Indians appreciate festival cause tie-ins is paywalled (not verified)
([Statista](https://statista.com/statistics/1420729/india-brands-engaged-in-social-cause-during-festivals)).

The precedents are an awareness pack with an institutional partner (WhatsApp and the WHO "Together at Home" pack, 21
Apr 2020, [WhatsApp blog](https://blog.whatsapp.com/staying-connected-through-stickers)) and creator revenue share
(LINE paid creators about 50% in 2014, 35% from Feb 2015, and charges a 30% platform fee outside Japan today,
[TechCrunch](https://techcrunch.com/?p=1159348); [LINE
help](https://help2.line.me/creators/web/categoryId/20002319/3/pc?lang=en)). Google added donate-to-nonprofit in the
Play Store in Dec 2018 with no 30% fee
([Fortune](https://fortune.com/2018/12/12/android-donate-charities-google-play-store-waive-30-fee/)). Store rules on
donations are strict: Apple lets "approved nonprofits" fundraise in-app with Apple Pay and tax receipts (3.2.1(vi))
and says everyone else "may only collect funds outside of the app, such as via Safari or SMS" (3.2.2(iv)) ([Apple
guidelines](https://developer.apple.com/app-store/review/guidelines/)), with developers reporting rejections even for
external links ([Apple forums](https://developer.apple.com/forums/thread/799549)); Play's billing must not be used for
tax-exempt donations, and a developer-quoted notice says proof of tax-exempt status must be filed or the feature
removed (secondhand) ([Play Payments policy](https://support.google.com/googleplay/android-developer/answer/9858738);
[AnkiDroid thread](https://groups.google.com/g/anki-android/c/eP4nJMMuzvc/m/_c319Z_wBwAJ)). In India, raising money
from foreign citizens needs FCRA registration and an SBI FCRA account (commercial guides; verify against the Act)
([Milaap](https://pages.milaap.org/2024/03/22/all-you-need-to-know-about-foreign-contributions-regulation-act-fcra/);
[Razorpay](https://razorpay.com/blog/fema-vs-fcra-differences-compliance-guide/)), and donors get an 80G deduction
only when the recipient holds an 80G certificate
([IDR](https://idronline.org/article/fundraising-and-communications/a-guide-to-tax-efficient-crowdfunding-for-individuals/)).
No Indian sticker or meme app with a charity pack or pledge was found.

### Trending topics: political memes are mainstream and, since 2025, a police matter

Of 970 million voters in 2024, 21-22% were 18-29; the BJP hired meme agencies, parties pushed memes through about **50
lakh WhatsApp groups**, official political spend on Google rose from ₹1.177 crore (2019) to ₹130 crore (2024), and the
Election Commission itself used memes to reach first-time voters ([afaqs, 14 Jun
2024](https://www.afaqs.com/news/mktg/memes-matter-the-language-of-indias-22-voters); [Business Standard, 31 Mar
2024](https://business-standard.com/politics/lok-sabha-polls-memes-become-a-favoured-tool-to-connect-with-young-voters-124033100640_1.html);
[ThePrint](https://theprint.in/politics/brainstorm-create-post-how-political-memes-have-become-a-marketing-technique-for-parties-in-india/2079220)).
The rules then hardened. The IT Rules amendment notified 10 Feb 2026 and effective 20 Feb 2026 defines "synthetically
generated information" as audio or visual content created or altered so it appears real, requires a prominently
visible label and permanent provenance metadata, bars removing them, makes large platforms require a user declaration,
and **cuts the takedown window to three hours** (two for some removals), with automated safeguards against CSAM and
non-consensual imagery ([Chambers](https://chambers.com/articles/who-must-label-ai-content-in-india-it-rules-2026);
[Outlook Business, 10 Feb
2026](https://www.outlookbusiness.com/news/it-rules-amendment-2026-3-hour-takedown-rule-synthetic-content-defined-new-compliance-norms));
the earlier 2025 amendment (15 Nov 2025) had kept 36 hours
([Chambers](https://chambers.com/articles/understanding-the-2025-amendment-to-india-s-intermediaries-rules)). The
Election Commission told parties on 6 May 2024 to remove deepfakes within three hours
([TechCrunch](https://techcrunch.com/2024/05/07/india-urges-political-parties-to-avoid-using-deepfakes-in-election-campaigns)),
required "AI-Generated" notations from 16 Jan 2025, and in Oct 2025 required labels covering at least 10% of the
visible area with the responsible entity named ([Business Today, 24 Oct
2025](https://www.businesstoday.in/india/story/eci-mandates-clear-labelling-of-ai-generated-content-in-political-campaigns-499535-2025-10-24)).
Criminal defamation under BNS s.356 carries up to two years ([BNS s.356](https://devgan.in/bns/section/356/)). Arrests
over posts or memes about chief ministers came in Telangana (13 Mar 2025, [Business
Standard](https://www.business-standard.com/india-news/telangana-journalists-arrested-revanth-reddy-video-controversy-125031300519_1.html)),
Odisha for an AI-morphed video of the CM (June 2025, [Asia News
Network](https://asianews.network/man-held-for-posting-ai-generated-morphed-video-of-cm-in-indias-odisha-on-social-media-platform)),
Karnataka (Sept 2025, [Deccan
Herald](https://www.deccanherald.com/india/karnataka/bengaluru/ex-serviceman-held-for-posting-derogatory-remarks-against-cmsiddaramaiah-3736565)),
Kerala (6 Aug 2026,
[Onmanorama](https://www.onmanorama.com/news/kerala/2026/08/06/cpm-leader-held-over-defamatory-social-media-post-against-kerala-cm.amp.html))
and Tamil Nadu (2026, [Free Press
Journal](https://www.freepressjournal.in/india/youtuber-maridhas-arrested-by-chennai-cyber-crime-police-over-alleged-defamatory-posts-against-cm-vijay)),
plus Assam on an MLA's complaint ([The
Quint](https://www.thequint.com/news/politics/assam-congress-spokesperson-arrested-over-tweet-against-bjp-mla)), a
Kerala case over a post about the PM ([The News
Minute](https://www.thenewsminute.com/kerala/makeup-artist-jaanmoni-arrested-on-complaint-of-insulting-pm-gets-station-bail))
and a West Bengal arrest for memes cut from the CM's speeches whose date may be 2022 (not verified)
([ThePrint](https://theprint.in/india/youtuber-arrested-for-meme-on-mamata-search-on-for-seven-more-content-creators/1145393)).

Film stills are copyrighted under s.14(d)(i) of the Copyright Act, so a still needs the producer's permission
([Mondaq](https://www.mondaq.com/india/copyright/796716/memes-use-of-still-photographs-from-the-movies-along-with-dialogues-a-case-of-copyright-violation-or-not));
India's fair dealing is a closed list with no parody or satire provision ([Asia
IP](https://asiaiplaw.com/section/cover-story/memes-fair-dealing-and-limitations-on-indias-listed-exceptions));
commercial intent weakens the defence and a funny caption or credit "does not automatically extinguish" the owner's
rights ([Mondaq](https://www.mondaq.com/india/copyright/1676888/the-meme-paradox-where-lols-meet-legal-liabilities));
disputes are mostly settled at platform level, not in court ([CNLU, Jul
2025](https://cnlu.ac.in/storage/2025/07/Memes-Copyright-And-Intermediarys-Liability-What-Needs-Clarity-in-Indias-Copyright-Law-Shubhank-Suman-Kanchan-Barna.pdf)).
The **BCCI "considers the usage of any video footage or even still photography from the IPL ... as 'commercial'"** and
made an Australian podcast remove every IPL 2025 video
([Wisden](https://www.wisden.com/series/ipl-2025/cricket-news/explained-why-australian-podcast-the-grade-cricketer-took-down-all-its-youtube-ipl-content);
[Outlook
India](https://www.outlookindia.com/sports/cricket/ipl-media-rights-commercial-and-editorial-usage-of-videos-grade-cricketer-podcast-bcci-legal-notice));
clips with comment may be fair dealing, but "mere reproduction without any comment" is not ([SpicyIP, May
2025](https://spicyip.com/2025/05/spicyip-tidbit-fair-dealing-or-foul-play-copyright-claims-in-an-ipl-breakfast-show.html)).
Play bans apps that "capitalize on or are insensitive toward a sensitive event" and content posted "to humiliate
someone publicly" ([Play policy](https://support.google.com/googleplay/android-developer/answer/9878810)) and applies
manipulated-media rules around elections ([Google
blog](https://blog.google/outreach-initiatives/civics/google-play-helping-safeguard-elections/)); Apple 1.1.1 bans
mean-spirited content aimed at a person, exempting "professional political satirists", and 1.1.7 bans profiting from
current tragedies ([Apple guidelines](https://developer.apple.com/app-store/review/guidelines/)).

### Hike, WhatsApp and ChatGPT: the platforms give creation away, so curation is what is left

Hike raised $260M+, was valued at $1.4B in 2016, shipped stickers in 40 Indian languages and 100+ animated festive
stickers in six languages, shut StickerChat in Jan 2021 because "global network effects are too strong", and closed on
13 Sep 2025 after the real-money-gaming ban ([TechCrunch, 18 Jan
2021](https://techcrunch.com/2021/01/18/tencent-backed-hike-once-indias-answer-to-whatsapp-has-given-up-on-messaging);
[Inc42](https://inc42.com/features/kavin-bharti-mittal-ai-powered-hike-sticker-chat-app);
[Digit](https://www.digit.in/press-release/apps/hike-launches-over-100-animated-stickers-in-six-languages-for-festive-season-44436.html);
[TechCrunch, 13 Sep
2025](https://techcrunch.com/2025/09/13/hike-once-a-unicorn-shuts-down-as-india-cracks-down-on-real-money-gaming/)).
WhatsApp added searchable GIPHY stickers and a sticker maker on 14 Aug 2024, with AI sticker creation in the US
([WhatsApp blog](https://blog.whatsapp.com/express-yourself-with-more-stickers)); its India availability is "beta,
some users" (not verified)
([India.com](https://www.india.com/technology/how-to-create-ai-stickers-of-anything-on-whatsapp-simple-step-by-step-guide-8256255/));
Lottie vector stickers are in beta with no third-party authoring
([WABetaInfo](https://wabetainfo.com/whatsapp-is-rolling-out-an-enhanced-sticker-experience-with-lottie-framework/));
WhatsApp has shipped an India "Howzat" cricket pack
([Gizbot](https://www.gizbot.com/apps/news/whatsapp-howzat-weird-is-wondeful-sticker-packs-download-076441.html)).
ChatGPT added free AI sticker packs globally on 25 Aug 2026, shareable to WhatsApp ([Business
Today](https://www.businesstoday.in/technology/artificial-intelligence/story/chatgpt-rolls-out-ai-generated-stickers-for-whatsapp-instagram-apple-messages-551159-2026-08-25)),
and Snapchat put its sticker library into other apps' keyboards on 25 Sep 2025 ([Snap
newsroom](https://newsroom.snap.com/snap-say-it-with-a-sticker)).

### Trend data today: Google Trends RSS is live and free; the rest has narrowed or costs money

The worker's feed, `https://trends.google.com/trending/rss?geo=IN`, was fetched on 9 Dec 2026 and returned ten Daily
Search Trends items with traffic bands and three news links each; the 8-9 Dec items were the IND-W vs SA-W Test
scorecard (50,000+), a Nagaland lottery result (2,000+), Nothing's AI earbuds (1,000+), Telugu director Sukumar (500+)
and the Telugu serial "Gundeninda Gudigantalu", with links from Economic Times, Mint, NDTV, Cricbuzz, Eenadu and
Samayam Telugu ([Google Trends RSS geo=IN](https://trends.google.com/trending/rss?geo=IN); [Trending Now
India](https://trends.google.com/trending?geo=IN); [Google Trends
help](https://support.google.com/trends/answer/3076011)). The Google Trends API is an alpha by application with a
5-year window, no pricing and no Trending Now ([Google Search Central, 24 Jul
2025](https://developers.google.com/search/blog/2025/07/trends-api); [alpha access
page](https://developers.google.com/search/apis/trends); [Search Engine
Journal](https://www.searchenginejournal.com/google-trends-api-alpha-launching-breaking-news/551935/)). YouTube's Data
API gives 10,000 units a day at one unit per list call, but **since 21 Jul 2025 `mostPopular` for `regionCode=IN`
returns the Music, Movies and Gaming charts, not general trending** ([YouTube revision
history](https://developers.google.com/youtube/v3/revision_history);
[videos.list](https://developers.google.com/youtube/v3/docs/videos/list); [API
overview](https://developers.google.com/youtube/v3/getting-started)). X charges per use: **$0.005 per post read,
$0.010 per trends request, $0.010 per user read, no minimum**, with $20 of credits after a first purchase ([X
pricing](https://docs.x.com/x-api/getting-started/pricing)); its earlier Basic tier was $200 a month ([TechCrunch, 30
Oct 2024](https://techcrunch.com/2024/10/30/x-makes-its-basic-api-tier-more-costly-launches-annual-subscriptions)).
Reddit's free tier (100 queries a minute) is for approved non-commercial use; commercial access was reported at about
$0.24 per 1,000 calls in 2023 (secondary sources; Reddit's wiki returned 403) ([The Register, 18 Apr
2023](https://www.theregister.com/2023/04/18/reddit_charging_ai_api/);
[Zuplo](https://zuplo.com/blog/2024/10/01/reddit-api-guide)). Tenor v2 refreshes trending terms hourly, takes country
and locale parameters and a content filter, and searches in 45+ languages ([Tenor
endpoints](https://developers.google.com/tenor/guides/endpoints)); GIPHY's trending must be called client-side, shown
unreordered with "Powered by GIPHY" and never mixed with other content, and new keys are beta keys at 100 calls an
hour (search summary) ([GIPHY trending](https://developers.giphy.com/docs/api/endpoint/trending/); [GIPHY
docs](https://developers.giphy.com/docs/api)). Sticker.ly's home feed has been a trending scroll since 2020
([YourStory, Jan 2020](https://yourstory.com/2020/01/app-friday-photo-editing-stickerly-whatsapp-stickers)).

## Gaps

What the notes could not find, as of 9 Dec 2026. No public figure splits WhatsApp India users by age; DataReportal
2025 omits WhatsApp altogether. No India survey measures sticker, GIF or emoji use by generation, favourite sticker
categories, animated versus still, or why people make their own stickers; "good morning" images and "savage reply"
packs appear in no 2024-2026 source. No figure gives the share of teens using a parent's phone. Gen Alpha data comes
only from parents, and nobody ranks what Indian Gen Z wants from a messaging or sticker app specifically; the findings
above are brand and consumer studies. The full Snap/BCG, Omnicom and Edelman reports were not retrieved (Edelman
returned 403), Deloitte's global sample is not India-only, and the Growth Distillery and Sprout samples name no
country. No Indian sticker or meme app with a cause pack, pledge or donate-per-share was found. No survey quantifies
young Indians' appetite for political memes; no court ruling settles whether satirical memes of politicians are
protected; the gazette text of the Feb 2026 amendment and the list of two-hour removals were not retrieved.
Sticker.ly's trending algorithm is undocumented; GIPHY and Tenor publish no India editorial feed; X's trends coverage
for Indian places was not checked; Reddit's official terms returned 403. On the repository side: the trends stage
filters tragedies and protected people but not politicians; the first run has no language pick; and nothing read for
this page says whether the "For you" row and the weekly recap are computed on the phone only, which decides their DPDP
exposure.

## Resolution path (easiest first)

### 1. Audience moves that cost nothing

Keep the voice the strategy already has and make it the rule for every string the app shows, not only captions. The
data says young Indians treat jokes as the serious register and spot imitation at once (87% "how our generation talks
about serious things", four in five "older people trying to joke with them"), so: no slang the caption model did not
learn from Indian chat (the register rules in `pack-curation-india.md`), no hype copy around auto-built packs, no
"trending" badge that is not backed by a `trends` row, and a plain "AI-made" label, which is a legal duty since 20 Feb
2026 anyway and matches the 82% who expect honesty. Hindi first, then the languages the trends feed already shows
(Telugu items arrived natively on 9 Dec 2026, so an item's script can route language before any classifier exists). On
first run, keep the one-page mood pick and add a language pick when regional packs exist; stickers in the first second
already fits a habit where 94% open WhatsApp daily. Treat the phone as shared: with ownership at 37.8% among rural
16-year-olds, the 18+ switch off by default and one tap to turn off (done) is the right default, and no adult state
should survive a sign-out. For millennials the notes are thin; the office, payday and family-group situations in
`pack-curation-india.md` match "over half ... paycheck to paycheck" and the r/ThirtiesIndia habit of saving friends'
stickers, and nothing else need change for them. Gen Alpha reaches the app through a parent's phone (18.5% have their
own social accounts; 78.1% of parents set rules), so wholesome family-group content (the Cute Kids theme in
`sticker-factory-plan.md`: original art, never a private child's photo, never near the 18+ lane) serves them without
building for children.

### 2. The minors question: options with their costs, no decision here

| Option | What it means | Cost and risk |
| --- | --- | --- |
| A. Adults only, as today | Declare an adult target audience on Play; the self-declared 18+ switch stays the only gate; no Families obligations. | The rating questionnaire will likely put the app at Mature 17+ on Play and 18+ on Apple because of the 18+ lane; "mild gaali humour" sits next to Play's profanity ban, which has no adult carve-out; under-18s are officially out, though they still see the general feed on a parent's phone. |
| B. Neutral age screen at first run, mixed audience | Ask age neutrally (no nudging), then hide the 18+ switch and usage-based personalisation for anyone under 18. | Triggers Play Families: the neutral screen, no interest-based ads, an "adult action" before adult areas, and no anonymous-chat targeting of children (18(a) accounts only upload, there is no chat, so this is workable). Knowing a user is a child creates DPDP duties: verifiable parental consent under Rule 10, enforced from about May 2027. Apple accepts declared age (1.2.1(a)). |
| C. Teen/13+ build without the 18+ lane | Split the lane into a separate adult app, or drop it. | Matches Sticker.ly's 4+ positioning and loses the differentiator the notes identify; two builds double the release work. |

Whatever the option, the DPDP point is the same: s.9(3) bars tracking and behavioural monitoring of anyone under 18,
and the app cannot know ages. The weekly recap and the "For you" words taken from stickers a user sends are
usage-derived; the moods picked on first run are declared and contextual, which commentators treat as outside the ban.
Two cheap defaults exist: keep every usage-derived feature on the phone with nothing sent to the server, or switch
usage-based personalisation on only after the 18+ declaration. Which the app does today is an open question below. No
tracking of under-18s also rules out a behavioural ad SDK in every option.

### 3. "Support a cause": formats ranked by risk and cost

| Rank | Format | Why it ranks here |
| --- | --- | --- |
| 1 | Partner awareness pack | A named Indian partner in education, environment or health (the most accepted causes) co-signs a pack; the WHO/WhatsApp precedent; no money moves; the cost is a conversation and art. Stay clear of disasters and deaths (Play sensitive events, Apple 1.1.7). |
| 2 | Published revenue-share pledge paid outside the app | A fixed share of future subscription revenue to a named 80G-registered partner, with a public ledger of what was paid; "examples of support or action" is the proof Indians prefer (46%). No in-app collection, so Apple 3.2.2(iv) and Play's donation rules do not bite. Cost: there is no revenue yet (payments are out of this release). |
| 3 | Creator revenue share | LINE's model (30% fee outside Japan); fits the "support the creator" instinct and needs no charity licence. Cost: payments and payout KYC, which conflicts with anonymous accounts unless handled off-app. |
| 4 | In-app donations | Needs Apple's approved-nonprofit status (not available to a for-profit app; link-out only) or Play tax-exempt documentation; FCRA bars foreign donors without registration, so any giving must be geofenced to Indian payers or routed through an FCRA-registered partner; 80G only through certified recipients. Highest cost, lowest store tolerance. |
| 5 | Political causes | Least acceptable to Indians across all ages (YouGov); 34% say refrain, 37% among 18-29s; the arrests and ECI rules above. Never. |

Credibility rests on action: 63% of Indians believe brands exploit causes and about a third of Gen Z lose trust at
performative activism, so a cause without a partner, a number and a ledger does more harm than none.

### 4. Trending content as a risk table

| Lane | Safety | Facts that set it |
| --- | --- | --- |
| Cricket reactions as original art (no broadcast stills, no real player's face) | Safe | Match results trend daily (IND-W vs SA-W at 50,000+ on 9 Dec 2026); the BCCI treats any IPL still or clip as commercial; cricketers hold personality-rights orders (Yuvraj Singh, in `pack-curation-india.md`). |
| Festivals and the regional calendar | Safe | Hike's six-language festive packs show the demand; the 2027 dates are in `pack-curation-india.md`; not a sensitive event. |
| Film-dialogue remakes (a short quote on original art or a cut-out) | Safe | `CONTENT_POLICY.md` allows short dialogue quotes; film lines drove the March 2026 meme templates ([Idiotic Media](https://idiotic.media/10-indian-meme-templates-that-went-viral-in-march-2026/)); a real name in a pack title needs clearing; never a protected person. |
| Film stills and OTT frames published as found | Middle | s.14(d)(i) copyright; a closed fair-dealing list without parody; a credit does not extinguish rights; disputes settle at platform level. Credit and a takedown inside 3 hours are the control. |
| IPL clips and stills as found | Middle to risky | The BCCI's "commercial" stance and takedowns across platforms; reproduction without comment is not fair dealing. |
| Real politicians, unaltered memes | Risky | BNS s.356 arrests in six states regardless of the party in power; Play's bullying rule; Apple 1.1.1 exempts professional satirists, not apps; politics publishes by default today. |
| Altered politician likenesses (AI recaption, morph, remake) | Riskiest | "Synthetically generated information" since 20 Feb 2026: visible label, permanent metadata, 3-hour takedown; the ECI's 10% label in campaigns; the Odisha arrest for an AI-morphed CM video; never sexualise anyone real. |
| Tragedies, disasters, deaths | Blocked | The trends stage's sensitivity list already drops them; Play sensitive events and Apple 1.1.7. |

### 5. Trend sources to add to the trends stage, free ones first

Google Trends RSS stays the base; the 9 Dec 2026 fetch shows it already carries cricket, regional film and TV, with
India news links to verify a context line. Four free changes come first. Add a politics check at trend time by reusing
`POLITICS_RE`, so a political search spike never enters `trends` unless the owner types it in as an owner topic. Add
YouTube's `videos.list` with `chart=mostPopular` and `regionCode=IN`: a free key, one unit per call out of 10,000 a
day, and since 21 Jul 2025 it returns Music, Movies and Gaming, which maps onto the movies and songs categories the
migration already seeds. Add Tenor v2 trending terms with `country=IN` and a Hindi locale as a keyword signal only
(free key, hourly refresh, content filter on); Tenor's media is not ingested, and a Tenor-to-GIPHY migration guide
exists, so treat the endpoint as something that may move. Owner topics (`source=owner`) already exist and remain the
cheapest trend of all. GIPHY's trending endpoint is not for the worker: it must be called client-side, shown
unreordered and never mixed. The paid sources are owner questions with their prices: X trends at $0.010 per request
and $0.005 per post read with no minimum (eight polls a day is about $2.40 a month before any post reads; India place
coverage unchecked); Reddit's commercial tier at about $0.24 per 1,000 calls (2023, secondary), the free tier being
non-commercial; the Google Trends API alpha (application only, no price, and no Trending Now, so of little use for
this purpose). Supabase Pro matters only if polling and stored rows grow; its price is not in these notes.

What this changes: the audience question is mostly answered by things the app already does (WhatsApp-first, Hinglish,
humour, no streaks) plus restraint in copy and a language plan; the two real decisions are the store rating the 18+
lane forces and whether politics stays on "publish" while the law gives three hours to take a sticker down.

## Open questions for the owner

1. Who is the audience on the store: adults only (declare an adult target audience, accept Mature 17+/18+ ratings), a
   mixed audience with a neutral age screen, or a Teen/13+ build with the 18+ lane split out? The page does not decide
   this.
2. Should the "For you" row and the weekly recap stay on the phone only, with nothing sent to the server, and should
   usage-based personalisation wait until 18+ is switched on? The repository files read here do not say where they are
   computed.
3. "Mild gaali humour" is allowed in the 18+ lane today; Play's profanity ban has no adult carve-out. Keep it, soften
   it, or keep it out of anything a reviewer sees?
4. Politics: the switch defaults to "publish". Set it to "block" for auto-built packs given the arrests and the 3-hour
   takedown rule, or keep it on and accept the risk? Either way, should the trends stage filter political topics at
   fetch time (free change)?
5. Film stills and IPL frames "as found": keep publishing them with credit and takedown (the standing decision), or
   restrict trending film and cricket content to remakes, cut-outs and original art?
6. A cause: which lane (education, environment, health; never politics), which named partner, and which format from
   the ranked table? A revenue pledge needs revenue, and payments are out of this release.
7. Paid trend sources: approve X at $0.010 per trends request plus $0.005 per post read, Reddit's commercial tier
   (about $0.24 per 1,000 calls, 2023, secondary), or neither? Apply for the Google Trends API alpha (no price listed,
   no Trending Now)? Supabase Pro only if needed; price not researched here.
8. Which languages after Hindi? Telugu items appear in the trends feed; the strategy today is Hinglish, English and
   Hindi only.
9. Does "in,asot" mean millennials? If it meant something else, this page covers the wrong cohort.
10. Gen Alpha: serve them only through parents' phones with wholesome family content (no Families regime, no
    children's data), or build for under-13s and take on Play Families and verifiable parental consent?
