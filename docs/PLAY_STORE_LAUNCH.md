# Play Store launch readiness

Getting on Google Play is the #1 growth unlock (sideloading an APK scares non-technical users and kills the funnel —
see GROWTH_AND_MONETIZATION.md). This is the practical checklist: what's ready, what's needed, in order. Planning only.

## Why it matters
Our target user won't enable "install from unknown sources". No Play listing = no real distribution. Everything else
(great content, send-first flow) only pays off once people can one-tap install.

## Account & tracks
- **Google Play Developer account** (one-time $25) — owner action.
- Ship via tracks: **internal testing** (instant, up to 100 testers) → **closed/open testing** → **production**. Start
  internal the day the account exists; don't wait for "perfect".

## Technical readiness (mostly done)
- ✅ Signed release build pipeline (`tools/release.ps1`, keystore outside the repo — **back it up**; losing it means you
  can't update the app).
- ⚠ **App Bundle (.aab)** — Play requires AAB, not APK. Confirm `:androidApp:bundleRelease` works (we build APK today).
- ⚠ **targetSdk** must meet Play's current minimum (Play requires a recent targetSdk each year) — verify.
- ✅ **Android-version guards (review A1)** fixed on 2026-11-11 (SDK_INT 33 guard plus a legacy flag, and a lossy-WebP
  compatibility value), so WhatsApp detection and the photo creator no longer die on Android 9–12. Compiled in CI
  only; **never run on a physical Android 9–12 phone**, so treat it as fixed-but-unproven.
- ⚠ **minSdk 28** is fine in itself.
- ✅ 512×512 sticker rules, WhatsApp provider contract (verified in review).

## Store listing assets (need to create)
- App name, short (80 char) + full (4000 char) description — lean on the positioning in GROWTH_AND_MONETIZATION.md.
- **Icon** (512×512), **feature graphic** (1024×500), **phone screenshots** (≥2; use real Discover + send flow).
- A short promo video (optional, helps).
- Category: Communication / Entertainment. Tags: stickers, WhatsApp, Hinglish, memes.

## Store listing copy (draft — edit the voice, don't ship it unread)

- **App name (30 chars max):** `StickerDock: Hinglish Stickers` (30). Alternative if that reads long:
  `StickerDock — Sticker Maker` (27). Do not put "WhatsApp" in the name; WhatsApp's own repository README forbids it.
- **Short description (80 chars max):**
  `Hinglish sticker packs that land. Make your own, add to WhatsApp in one tap.` (76)
- **Full description (opening, the part people actually read):**

  > Stickers that sound like you, not like a translation.
  >
  > StickerDock is a sticker app built for how India chats. Fresh Hinglish reaction packs land every day — office
  > moods, Monday, exam week, family group energy, the whole drama. Find one, tap, send.
  >
  > **Make your own in seconds.** Pick a photo, let it cut out the subject, add a caption, send. Turn a short video or
  > GIF into a moving sticker. No account, no sign-up, nothing to fill in.
  >
  > **Works with both your WhatsApps.** Personal and Business, or a cloned second WhatsApp — one library reaches all
  > of them, and stays in sync.
  >
  > **Your stuff stays yours.** Your library lives on your phone. The private vault never leaves the device. No ads in
  > the way, no login, no tracking.
  >
  > Not affiliated with WhatsApp or Meta. Works with WhatsApp through Android's official sticker interface.

- **What to avoid in the listing:** the words pipeline, recipe, Discover feed, provider, AI-generated-at-scale; any
  WhatsApp or competitor logo; any claim about pack counts we can't currently back (today the live catalogue has
  **0 packs and 10 stickers** — see STATUS.md — so wait for real content before promising "thousands").
- **Screenshots:** take them from the real app once the UX pass lands. Order: a chat with a sticker being sent →
  Discover with real packs → the create flow mid-cutout → the one-tap add to WhatsApp → My stickers.

## Policy & compliance (the parts people miss)
- **Privacy policy URL** — ready at `site/privacy.html` (host it; replace the placeholder contact). Required.
- ✅ **Terms of use** — written at `site/terms.html` (3 Dec 2026), linked from the storefront footer and covered by the
  storefront smoke. Replace the placeholder contact before publishing, same as on the privacy page.
- **Data safety form** — declare honestly (corrected 24 Dec 2026; the same list is in the iPhone's `PrivacyInfo.xcprivacy`
  and on `site/privacy.html`). Using the app needs no account and we don't collect contacts, location or camera. What a
  person can choose to send, never for tracking or ads: submitted stickers and their words, an account id, an email only if
  they sign in with one; liked stickers with sync; backed-up stickers with cloud backup; the reason of a report. Saves,
  WhatsApp adds and shares of Discover stickers are counted without saying who.
- **Content rating questionnaire (IARC)** — the app has an **18+ lane** (adult humour, no nudity). Rate accordingly;
  keep 18+ **off by default** and behind the toggle (already so). Be truthful or risk removal.
- **Intellectual property** — the riskiest area for a sticker app. Memes/Pinterest content and celebrity likenesses can
  draw takedowns/strikes. Mitigations already in place or planned: `celebrities=review`, protected-people list,
  takedown flow, rights-status labels, prefer licensed/original/CC sources, watermark/handle handling
  (research/watermark-handling.md). **Prefer original AI-art + clearly-licensed content for the store build** to reduce
  strike risk; keep reaction-meme content conservative.
- **WhatsApp trademark** — don't imply official affiliation; "works with WhatsApp", not "WhatsApp Stickers™ app".
- **Impersonation/brand** — don't use others' logos in the listing.

## Pre-launch QA (tie to REVIEW + flows)
- Fix review blockers: A1 (version guards), A2 (creator crash), A3/A4 (backup/restore + vault), A6/A7/A9/A10 (delete/
  pack integrity). These are crashes/data-loss — must pass before production.
- Run the send-first flow + onboarding on a range of devices/Android versions (use Play's pre-launch report + Firebase
  Test Lab, both free, which exercise the app on many devices and catch the A1-type crashes automatically).
- Verify on both WhatsApp consumer + Business and a Dual Messenger clone.

## Suggested sequence
1. Create the developer account; set up **internal testing** with the current signed build (even with known gaps) to
   learn the submission flow.
2. Fix the **crash/data-loss blockers** (A1/A2/A3/A6/A9) and switch to **.aab**.
3. Write Terms, host privacy + terms, fill the Data Safety + IARC forms.
4. Make listing assets from the real app.
5. Closed test (friends) → fix feedback → open test → production.
6. Keep the store build **content-conservative** (original/licensed-leaning) while the moderation/rights story matures.

## Acceptance (ready for production when)
- No known crash or data-loss bug (review blockers closed).
- AAB builds and installs from internal testing; pre-launch report is clean on Android 9–15.
- Privacy + Terms hosted and linked; Data Safety + content rating submitted truthfully.
- The send-first flow + onboarding work for a first-time user with no instructions.
