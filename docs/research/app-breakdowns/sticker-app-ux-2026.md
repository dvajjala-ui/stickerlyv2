# Sticker app UX: desk research (PARTIAL)

**State, 25 Dec 2026:** most recommendations in section 5 are built; editing a finished sticker's picture again and saving drafts are not, and the app opens on Home, not on Discover.

Desk research compiled on 2026-12-03 from web sources only, so coverage is partial (see "Coverage gaps"). Sources actually read:
- Sticker.ly App Store listing (iOS, developer shown as NAVER Z Corporation): https://apps.apple.com/us/app/-/id1458740001
- Sticker.ly iOS review aggregator: https://justuseapp.com/en/app/1458740001/sticker-ly-sticker-maker/reviews
- Search-result summary of a 2020 Sticker.ly write-up (page itself returned 403): https://yourstory.com/2020/01/app-friday-photo-editing-stickerly-whatsapp-stickers
- Telegram sticker API/editor page: https://core.telegram.org/stickers
- Telegram animated stickers blog: https://telegram.org/blog/animated-stickers
- Telegram bug tracker threads (search results only): https://bugs.telegram.org/c/46226/21
- Official WhatsApp stickers repo README: https://github.com/WhatsApp/stickers
- Vendor roundup (search snippet only, marketing-grade): https://dreamina.capcut.com/ai-image/best-ai-sticker-generator-apps

Everything below is tagged VERIFIED (read in a source above), REPORTED (secondhand/search snippet, treat with care) or UNVERIFIED (not found). Nothing in the UNVERIFIED lists should be treated as fact.

## Coverage gaps (be honest about these)

Not obtained: Google Play listings for Sticker.ly and Sticker Maker (pages returned only a title to our fetcher), Android-specific reviews, Sticker Maker (Viko) details, Telegram's help-center pages, any named newer AI sticker app beyond a vendor listicle, and any published UX teardown with screenshots. Sections on tab structure, create-flow step order, pack detail layout and onboarding are therefore thin or UNVERIFIED. For Sticker.ly the real app was looked at on 4 and 8 Dec 2026 ([stickerly-live-tour.md](../stickerly-live-tour.md)); for the others, open them on a device (read-only, structure only) before treating these as settled.

## 1. Sticker.ly

### What the listing says (VERIFIED, App Store, https://apps.apple.com/us/app/-/id1458740001)
- Pitch: a large library of animated WhatsApp stickers usable in chats and status.
- Follow creators/artists to receive new packs.
- Create animated stickers from video with "Auto Cut".
- Export packs to WhatsApp and Telegram; share packs via links.
- Create flow summarised as: name a pack, cut out subjects from photos, add captions.
- An AI feature (v3.30.0) turns photos into memes and videos.
- Free with in-app purchases: monthly $7.99, 6 months $19.99, yearly $39.99, and a "60 Avatars" pack at $4.99. (The aggregator page lists different prices, $5.99/$29.99, so prices vary by date or region; do not copy any figure.)
- Rating 4.8 from about 151K ratings (iOS). Category: Social Networking.
- Release note (VERIFIED, same page): v3.38.0 "make adding to WhatsApp more reliable, including a retry option without watching an ad". This implies the add-to-WhatsApp step can sit behind a rewarded ad in some cases. The exact conditions are UNVERIFIED.

### Navigation and landing (UNVERIFIED for current version)
- A 2020 review (REPORTED via search summary of YourStory) says the create action is a plus button in the middle of the home screen: tap plus, name the pack, pick photos; a pack needs at least three stickers before it appears in the app, and each sticker has an "Add" button with the WhatsApp logo.
- A recommended page exists (VERIFIED as praised by users in the aggregator). Beyond this, the exact tab set and default landing screen of the current app were not verified.

### Create flow (partly VERIFIED)
- Entry: central plus (REPORTED, 2020).
- Pick image(s), automatic cutout ("Auto Cut" praised by multiple reviewers, VERIFIED on aggregator), captions (listing), save into a named pack, then add to WhatsApp (listing).
- Reviewers say stickers cannot be edited after being added to a pack (VERIFIED, multiple App Store reviews).

### Pack detail (UNVERIFIED)
Only the 2020 note that each sticker row carries a WhatsApp "Add" action. Layout, share, report and author placement not verified.

### Discovery and social (partly VERIFIED)
- Follow creators; recommended page; community-made stickers praised (aggregator).
- Search is a recurring complaint: "no results" for common terms such as cats or memes, and a language setting forcing Spanish results for one user.
- Download counts, likes, creator profile structure: UNVERIFIED. Do not assume users value them; the reviews read only here praise variety and a recommended page, and do not mention likes or counts.

### Praise (VERIFIED, aggregator)
Easy to navigate and fun; Auto Cut cutout; large catalogue and community content; some users say it is free without ads (contradicted by the in-app purchase listing, so reviewers are likely on different versions).

### Complaints (VERIFIED, aggregator plus App Store snippets)
- WhatsApp export is the most frequent complaint (about 8 reviews): stopped working after an update, slow, intermittent failure, error saying WhatsApp does not permit animated stickers at the moment.
- Search returns nothing for basic terms.
- Crashes/freezes during creation with unsaved work lost; stickers stuck at 50%/100% loading; photos saved to device not appearing.
- No editing after adding to a pack; no reordering of packs.
- One privacy complaint: private packs allegedly viewable by others.
- Older reviews: update removed WhatsApp add button; stickers reportedly vanished from WhatsApp after 3 to 4 days (both REPORTED, 2021 to 2022, single users; the "vanish" claim is unexplained).
- Paywall: one older review says almost everything is locked behind an expensive premium (REPORTED). Which features are paid was not verified.

### Monetization (partly VERIFIED)
Subscription tiers as above; rewarded-ad gate on adding to WhatsApp is implied by the release note. Pro feature list UNVERIFIED.

### Proprietary, do not copy
Sticker.ly name and logo, "Auto Cut" branding, its avatar packs, any creator artwork, its icons, copy and screenshots.

## 2. Sticker Maker (Viko and others), WAStickerApps-style pack apps

UNVERIFIED almost entirely. The only thing read: a vendor roundup (REPORTED, https://filmora.wondershare.com/ai-sticker/apps-to-make-stickers-for-whatsapp.html, search snippet only) calls Sticker Maker user-friendly with minimal learning required and names Sticker Studio as Android-only.

What we do know of the platform contract (VERIFIED, https://github.com/WhatsApp/stickers):
- Third-party apps deliver packs to WhatsApp; users who install such an app can send the stickers immediately.
- Content must be "legal, authorized and acceptable" per WhatsApp's terms.
- Avoid "WhatsApp" in the app name; mention it in the store description only (capital W and A, no space).
- Technical limits (3 to 30 stickers, tray icon, sizes) live in the repo's Android README and were not read here; check them directly.

## 3. Telegram sticker UX

- VERIFIED (https://core.telegram.org/stickers): stickers are reached from the input field's sticker panel in any chat; a (+) button there opens the Sticker Editor, which turns photos into stickers with text, drawings and emoji, grouped into packs to share. The @Stickers mini app manages packs and shows usage statistics. Custom emoji sets are Premium-gated for adding/using.
- VERIFIED (https://telegram.org/blog/animated-stickers): the panel has a "Trending" section; typing an emoji suggests matching stickers; packs are shared as t.me/addstickers links.
- REPORTED (bug tracker, https://bugs.telegram.org/c/46226/21): Settings, Stickers and Emoji, "Suggest Stickers by Emoji" with "My Sets"/"All sets"; favourites capped at five (a feature request says the sixth replaces the first); a regression after an AI sticker search update broke emoji suggestions from saved packs on macOS, still reported in April 2026.
- Lesson (our inference): Telegram puts stickers where they are used (the chat input panel) with emoji-based lookup, and creation is one tap away from that same panel. WhatsApp cannot be embedded this way; our nearest equivalent is making our packs appear in WhatsApp's own sticker tray and keeping our app a short hop.

## 4. Newer AI sticker apps

Not researched beyond one vendor-written listicle (REPORTED, https://dreamina.capcut.com/ai-image/best-ai-sticker-generator-apps), which itself states no universal winner and that WhatsApp handoff from AI apps depends on device and app version. No independent hands-on test of text-to-sticker into WhatsApp on Android was found. UNVERIFIED: any named AI sticker app's flow, pricing or paywall.

## 5. Recommendations for our app

Grounded where a source is cited; otherwise labelled as judgement. Structural inspiration only.

1. Reliability of "Add to WhatsApp" beats every other feature. It was the single most frequent complaint on the leading app (about 8 reviews). Budget the most testing here: every WhatsApp variant, animated and static, clear success/failure state, a visible retry, and a plain-language message when WhatsApp refuses. Never gate it behind an ad or login.
2. Show the user a sendable sticker within the first minute (judgement). Onboarding: no account, no permission wall beyond photo access when needed; land on ready-made popular packs with one big "Add to WhatsApp" button.
3. Landing screen is Discover with ready-made packs, not a blank "my library" (judgement, supported by users praising the recommended page and catalogue). Decided otherwise: Home with the person's own stickers comes first, and never blank.
4. Bottom navigation of at most four items (judgement): Discover, Create (centre, prominent plus, matching the central-plus pattern REPORTED for Sticker.ly), My Stickers, Profile/Settings. No developer terms (no "ingest", "pipeline", "worker", "recipe", IDs, JSON, logs) anywhere in user UI.
5. Search must work first time for plain words and Hinglish/Indian languages (judgement; search failure is a repeated complaint). Provide query suggestions and category chips; never show an empty "no results" without suggested alternatives.
6. Create flow in five steps, one screen each (judgement, consistent with the verified listing flow of pick, cut out, caption): pick image, auto cutout (with a manual touch-up), caption/text, preview as it will look in a chat, save to a pack and add to WhatsApp. Autosave drafts so a crash never loses work (crashes losing work were reported).
7. Allow editing, deleting and reordering stickers inside a pack after saving (the missing edit was a repeated complaint).
8. Pack detail screen (judgement): cover grid of stickers, pack name, author with credit, sticker count, one primary "Add to WhatsApp" button pinned at the bottom, share, and a visible Report in an overflow menu. Show the source credit and takedown path per owner policy.
9. Name packs in plain mood/topic terms users search for (judgement); keep names short and in the user's language.
10. Social: keep light. Creator name and credit are required by our content policy; follow/likes/counts are optional and unproven as retention drivers in the reviews we read. Do not build them before sharing and add-to-WhatsApp are solid.
11. Monetization: if selling, prefer a clear free tier that includes sending stickers and basic creation, and charge for extras (more AI generations, HD export, no watermark). Show prices once, plainly. Avoid interstitial ads in the create and add flows. (Judgement; competitor pricing in sources is inconsistent so do not anchor on it.)
12. Privacy: private packs must actually be private (one reviewer left over this); label visibility clearly.
13. Text and tone for a schoolchild: short verbs ("Add to WhatsApp", "Make a sticker"), no jargon, large touch targets, works on low-end Android and slow networks (judgement).
14. Verify on a real device before claiming parity, using the checklist of gaps above.

## 6. What to avoid (from complaints)

- Add-to-WhatsApp that silently fails, hides behind an ad, or was removed in an update.
- Search that returns nothing for common words, or locks results to one language.
- Losing in-progress work on a crash; stickers stuck loading with no retry.
- No editing or reordering after save.
- Paywalling basics so most of the app is locked.
- Ambiguous privacy (private packs reachable by others).
- Naming the app with "WhatsApp" (platform branding rule, https://github.com/WhatsApp/stickers).
- Developer-facing wording or controls in the consumer UI.

## 7. Do not copy

Brand names (Sticker.ly, Auto Cut, Sticker Maker, Telegram's @Stickers), logos, icon sets, screenshots, store copy, creator artwork, avatar packs and any pack content from these apps. We take only general structure (bottom tabs, central create button, pack-then-add flow).
