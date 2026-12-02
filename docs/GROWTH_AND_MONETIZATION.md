# Growth, positioning & monetization

Product-owner view: who buys/uses this, how they find us, why they stay, and how (if ever) it earns — without betraying
the "free, no ads, no watermarks" wedge. Planning only. Pairs with PRODUCT_REVIEW.md and UX_RESEARCH_AND_GAPS.md.

## First 30 days of early-access marketing

Start with Android users in India who are already the **sticker person in their WhatsApp group**. Recruit people who use
two WhatsApps within that audience. Make **Office Group Chat** the first preview pack, with 8–12 distinct Hinglish
replies and original paper-cutout art. Give visitors three stickers to preview and one button, **Join the Android beta
waitlist**. [Sticker factory pilot](research/sticker-factory-plan.md)

Beam tested a specific audience hook before launch. Cal AI showed one action people understood in seconds. Cat on Chair
sold a theme people cared about, and Verba changed its hook to reach people more likely to pay. For StickerDock, show
one reaction pack, test two opening lines, and count signups and first sends. [Superwall video](https://www.youtube.com/watch?v=2sLUhYP6a6k)

### What to do each week

| When | Marketing | Product |
| --- | --- | --- |
| Week 1 | Draft a storefront pack preview and a waitlist form. Ask for email and WhatsApp setup (one app, Business, in-app second account or Dual Messenger). Tell people the email is for beta invites. | Run original art through the sticker factory and pick the strongest replies for the starter pack. |
| Week 2 | Cut two 15-second clips with different hooks. Post each to Instagram Reels and YouTube Shorts once the signup page is approved and live. | Check that a first-time user can find the pack, add it and send a sticker on the S24 Ultra, with the owner operating WhatsApp. |
| Weeks 3–4 | Repeat the hook that brings in more eligible signups. Post one Reddit feedback request where developer posts are allowed. | Once install and send pass, invite a small Play test cohort. Fix the biggest onboarding issue and use testers’ sticker requests to pick the next pack. |

Budget about two hours a week for marketing. Make two short edits and reuse them across both video channels. Label concepts
and unfinished screens as **Preview**. Advertise each WhatsApp variant after its setup and send checks pass on the build
testers can install and use without ADB. Use an invite-only Play test once the signed build is ready. If the personal account
was created after 13 November 2023, plan for at least 12 testers opted in continuously for 14 days in a closed test before
applying for production access.
[App verification](STATUS.md#2026-12-01--paper-reactions-native-ui) · [Google Play test tracks](https://support.google.com/googleplay/android-developer/answer/9845334?hl=en) · [Personal account requirements](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en)

### First video and host

**Mira** is StickerDock’s fictional adult presenter. Give her a paper-cutout look to match the app, dry Hinglish delivery,
and two reusable expressions. Put her in the opening, then spend most of the clip on the stickers and the app.

> Mira, StickerDock’s animated host. Hinglish reactions and Android beta previews ↓

| Time | First Reel and Short |
| --- | --- |
| 0–3s | Mira sees “Quick call?” at 6:58 p.m. She says, “Office group ka ‘quick call’ at 6:58?” |
| 3–12s | Show three replies, such as “Kal pakka,” “Chai break?” and “Good point.” Once verified on the phone, show the add-and-send flow. |
| 12–15s | “Join the StickerDock Android beta waitlist.” Put the link in the profile. |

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
  library + maker) but it's ad-heavy, watermarked, English-skewed, and has had privacy criticism. Dozens of thin
  "WAStickerApps" fill the long tail with stale, low-quality packs.
- **Our wedge:** India-first taste (Hinglish/Bollywood, actually funny, fresh daily) + **no ads, no watermarks** +
  **one library across both your WhatsApps** (nobody does the multi-account part well). Taste + trust + multi-account.

## Who it's for (segments, priority order)
1. **Everyday Hinglish chatter** (teens–30s, group chats) — core; wants today's mood sticker, one tap to send.
2. **Two-numbers person** (personal + Business/Dual) — our sharpest, least-contested wedge.
3. **Meme-forward sharer** — evangelist if the content is genuinely funny; drives word-of-mouth.
4. (Later) **Creator** — makes/【shares packs; needs moderation first.

## Acquisition (how they find us)
- **Play Store is the #1 unlock.** Sideloading an APK scares non-technical users and kills the funnel. Start with
  internal or closed testing and expand as Play Console eligibility and app readiness allow. See `site/privacy.html`.
- **Built-in share loops (cheap, organic):**
  - *Shareable pack links* (storefront `?pack=` exists; add a `stickerdock://pack/<id>` deep link into the app). A user
    shares a pack → the link brings the next user straight to it.
  - *Every sent sticker is an ad.* A subtle, tasteful credit (not a watermark) or a one-time "made with StickerDock" only
    where it doesn't cheapen the sticker — decide carefully; our wedge is *no* watermarks, so lean toward none.
  - *Keyboard virality:* once a friend sees you firing off perfect reaction stickers in a group, they ask what app.
- **SEO/content:** the storefront is indexable; pack pages for "Monday meme stickers", "Bollywood reaction stickers",
  festival packs (Diwali/Holi) ride seasonal search. Add a sitemap + per-pack pages when a domain exists.
- **Seasonal drops:** festival/cricket/exam-season packs timed to the calendar (ties to the worker's trends stage).

## Retention (why they come back)
- **Fresh daily** is the hook — but it must be *visible*: a "New today" row + an optional daily-drop notification
  ("Monday-mood pack is live"). Without surfacing freshness, the hook is wasted.
- **Recents + favourites** in the send surface → the app becomes muscle memory.
- **Personalised Discover** later ("more like the packs you added").
- **The vault + both-WhatsApps** are retention moats: once your library and both accounts live here, you don't leave.

## Monetization (keep it clean; owner is budget-conscious)
- **Stay free, no ads, no watermarks** — that *is* the marketing against Sticker.ly. Don't trade the wedge for pennies.
- If/when it earns, the clean options (never gate the core send flow):
  1. **StickerDock+ (one-time or small annual):** bigger vault, early access to daily drops, original AI-art packs,
     advanced creator tools. Cosmetic/power, not core.
  2. **Original AI-art packs** (Cloudflare FLUX) as premium themed packs — original art sidesteps rights issues.
  3. **Brand/creator packs** (opt-in, clearly labelled) — a brand or creator sponsors a pack; only if it stays tasteful.
- **Never:** ads in the send path, selling user data, dark patterns, paywalling adding to WhatsApp. Reputation is the moat.

## Cost model (stay near-zero while proving it)
- Supabase free, GitHub Actions free, Oracle VM free, Groq free tier. The only likely spend: Groq paid (~$10/mo for
  ~100 images/day) and Cloudflare FLUX (optional). Keep the free rails until retention is proven.

## Milestones (suggested)
- **M0 (now):** real content live; fix the car-wash bugs; deploy admin+storefront.
- **M1 — "sendable":** send-first flow + hide technical fields + onboarding → genuinely usable by anyone.
- **M2 — "shippable":** Play Store internal test; shareable pack links; "new today" + notification.
- **M3 — "sticky":** recents/favourites, personalised Discover, both-WhatsApps one-tap, quality/dedup polish.
- **M4 — "earns" (optional):** StickerDock+, original-art packs, measured by retention not installs.

## What to measure (privacy-respecting)
Installs → keyboard-enabled rate → stickers sent/user/week (the north star) → D1/D7/D30 retention → packs added →
shares. Aggregate, on our backend, no cross-app tracking. Vanity (installs) matters less than **sends/user/week**.
