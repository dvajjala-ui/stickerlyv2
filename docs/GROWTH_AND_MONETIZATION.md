# Growth and money

Who StickerDock is for, how people find it, why they stay, and how it may earn one day without giving up "free, no ads,
no watermarks". This is a plan. The campaign below has not started, and the sign-up page it needs is not built.

## First 30 days of early-access marketing

Start with Android users in India who are already the **sticker person in their WhatsApp group**, first those with two
WhatsApps. Make **Office Group Chat** the first preview pack: 8 to 12 different Hinglish replies in original art
([rules for a good pack](STICKER_RULES.md)). Give visitors three stickers to preview and one button, **Join the Android
beta waitlist**.

Beam tested a specific audience hook before launch. Cal AI showed one action people understood in seconds. Cat on Chair
sold a theme people cared about, and Verba changed its hook to reach people more likely to pay. For StickerDock, show
one reaction pack, test two opening lines, and count signups and first sends. [Superwall video](https://www.youtube.com/watch?v=2sLUhYP6a6k)

### What to do each week

| When | Marketing | Product |
| --- | --- | --- |
| Week 1 | Draft a pack preview and a waitlist form for the website. Ask for email and WhatsApp setup (one app, Business, in-app second account or Dual Messenger). Tell people the email is for beta invites. | Pick the strongest replies in original art and upload them in the admin as the starter pack. |
| Week 2 | Cut two 15-second clips with different hooks. Post each to Instagram Reels and YouTube Shorts once the signup page is approved and live. | Check that a first-time user can find the pack, add it and send a sticker on the S24 Ultra, with the owner operating WhatsApp. |
| Weeks 3 and 4 | Repeat the hook that brings in more eligible signups. Post one Reddit feedback request where developer posts are allowed. | Once install and send pass, invite a small Play test cohort. Fix the biggest onboarding issue and use testers’ sticker requests to pick the next pack. |

Budget about two hours a week for marketing. Make two short edits and reuse them across both video channels. Label concepts
and unfinished screens as **Preview**. Advertise each WhatsApp variant only after setting it up and sending have worked on a
build that testers can use without a computer. Use an invite-only Play test once there is a signed build. If the personal
account was created after 13 November 2023, plan for at least 12 testers opted in for 14 days in a row in a closed test
before applying for production access.
[What has been seen on a phone](status/app.md) · [Google Play test tracks](https://support.google.com/googleplay/android-developer/answer/9845334?hl=en) · [Personal account requirements](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en)

### First video and host

**Mira** is StickerDock’s fictional adult presenter. Give her the app’s colours (lime, ink black, paper white), dry Hinglish
delivery, and two reusable expressions. Put her in the opening, then spend most of the clip on the stickers and the app.

> Mira, StickerDock’s animated host. Hinglish reactions and Android beta previews ↓

| Time | First Reel and Short |
| --- | --- |
| 0 to 3 s | Mira sees “Quick call?” at 6:58 p.m. She says, “Office group ka ‘quick call’ at 6:58?” |
| 3 to 12 s | Show three replies, such as “Kal pakka,” “Chai break?” and “Good point.” Once verified on the phone, show the add-and-send flow. |
| 12 to 15 s | “Join the StickerDock Android beta waitlist.” Put the link in the profile. |

Try “Do your favourite stickers live on the wrong WhatsApp?” as the second opening with the same pack preview and CTA.
Once one hook draws signups, try the same edit with a photorealistic AI version of Mira on the StickerDock account. Label
her on screen as an AI presenter and use the platform’s AI disclosure controls. [Instagram AI disclosure](https://about.fb.com/news/2024/02/labeling-ai-generated-images-on-facebook-instagram-and-threads/) · [YouTube AI disclosure](https://support.google.com/youtube/answer/14328491?hl=en)

### Where people go next

- **Instagram and YouTube.** Point both profiles to the same waitlist with tagged links for each platform. During the
  hook test, ask one optional signup question, “Which clip brought you here?” Once sending is verified, add a short
  YouTube tutorial showing how to add the pack. [YouTube profile links](https://support.google.com/youtube/answer/13748639?hl=en)
- **Reddit.** Post as the developer. Ask how people move stickers between their WhatsApps and recruit testers where the
  community allows it. [Reddit posting guidelines](https://support.reddithelp.com/hc/en-us/articles/360043504051-Spam)
- **WhatsApp Channel.** Start an opt-in channel when there are pack drops or beta updates to share, about once a week.
  [WhatsApp Channels](https://about.fb.com/news/2023/09/whatsapp-channels-global-launch/)
- **GitHub.** Use the existing repo for curious developers to explore the code and report reproducible bugs. Send users
  who want to browse stickers to the pack preview. [StickerDock repository](https://github.com/dvajjala-ui/stickerlyv2)

### What to measure and sell

Pilot targets are **25 eligible signups, 10 testers who add a pack and send a first sticker, and 5 who send again within
seven days**. Count signups by channel and ask testers directly about first and repeat sends without collecting chat
content. If clips get views and few signups, try a more specific hook or simplify the form. If testers install and get
stuck before a send, fix onboarding.

Keep browsing, the starter pack, the library and sending free. Show returning testers a mockup of a separate original
pack, such as **Cricket Group Chat**, and ask whether they’d pay **₹49 once**. Use that as a price hypothesis. If there’s
interest, test real purchases with Play Billing in a later release. [Google Play payments policy](https://support.google.com/googleplay/android-developer/answer/9858738?hl=en)

## Market reality
- WhatsApp is near-universal in India; stickers are a core way people talk. The category leader is **Sticker.ly** (huge
  library and maker), but it has many ads, watermarks, an English slant, and has had criticism over privacy. Dozens of
  thin "WAStickerApps" hold old, weak packs.
- **What sets us apart:** Indian taste (Hinglish and Bollywood, funny, fresh), **no ads, no watermarks**, and **one
  library for both your WhatsApps**, which nobody else does well.

## Who it's for, most important first
1. **Everyday Hinglish chatter** (teens to 30s, group chats): the core. Wants to send today's mood with one tap.
2. **Two-numbers person** (personal and Business, or Dual Messenger): the clearest gap in the market.
3. **Meme-forward sharer:** tells others about us if the stickers are truly funny.
4. **Creator:** sends in own stickers and packs. Built; what a store asks of it is not ([status/app.md](status/app.md)).

## How they find us
- **The Play Store comes first.** Installing an app from a file scares people who are not technical. Start with internal
  or closed testing and widen it as Google's rules and the app allow: [PLAY_STORE_LAUNCH.md](PLAY_STORE_LAUNCH.md).
- **People showing it to people** costs nothing:
  - *Links to packs.* Every pack on the website has a link to copy and a button that opens it in the app
    (`stickerdock://pack/<id>`). The app itself can only copy a pack code so far, no link.
  - *No mark on stickers* (decided): neither a watermark nor "made with StickerDock".
  - *The keyboard.* A friend sees one perfect reaction after another in the group and asks which app that is.
- **Search engines:** the website can be found, but a pack has no page of its own and there is no sitemap. Pages such as
  "Monday meme stickers", "Bollywood reaction stickers" or Diwali and Holi packs would catch searches in their season.
- **Packs for the season:** festivals, cricket, exams. The factory already searches by a calendar of such days.

## Why they come back
- **Fresh stickers:** people must see that they are new. The website marks what is newer than 48 hours. The app has a
  "New today" row in Discover (what was published in the last 24 hours) and sends no notifications; one may only go to people who asked for it.
- **Recent and liked stickers** open Home and have their own tabs in the keyboard. Discover has "For you".
- **The vault and both WhatsApps:** once the library and both accounts live here, there is little reason to leave.

## How it may earn (keep it clean; the owner watches costs)
- **Stay free, no ads, no watermarks.** That is the marketing against Sticker.ly; small sums are not worth it.
- If it earns, then in a clean way, and never in front of sending:
  1. **StickerDock+ (once, or a small yearly price):** more room for cloud backup, new packs earlier, original art
     packs, more tools for creators. Extras, not the core.
  2. **Original art packs** as paid theme packs. Own art avoids questions about rights. AI drawing is built and off.
  3. **Packs by brands or creators,** clearly labelled, and only if they stay tasteful.
- **Never:** ads on the way to sending, selling user data, tricks that push people, paying to add to WhatsApp.

## What it costs
Supabase, GitHub Actions, the Oracle server, Groq, Gemini and Cloudflare are used on their free plans; GPT's captions
run on the owner's ChatGPT plan. What may cost money first: file storage, already over the free limit
([status/database.md](status/database.md)), then more picture reading (Groq paid, about $10 a month for 100 pictures a
day, estimated in Nov 2026). Stay on free plans until people come back by themselves.

## What is left, in this order
1. **Ready for a store:** what [status/app.md](status/app.md) lists under "Needed before a public store release".
2. **Easy to find and share:** a pack's link from the app, a page per pack on the website.
3. **The campaign above,** with better stickers in Discover first.
4. **Earning** (optional), judged by how many people stay, not by installs.

## What to measure, with respect for privacy
What counts most is **stickers sent per person and week**, then how many people come back after 1, 7 and 30 days.
Installs matter less. Today only saves, WhatsApp adds and shares of Discover stickers are counted, without saying who.
Whatever is added stays in totals, on our own backend, with no tracking across apps.
