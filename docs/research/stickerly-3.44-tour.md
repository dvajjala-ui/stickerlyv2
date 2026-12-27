# Sticker.ly 3.44.0: third tour, new features and first-run onboarding

**State, 27 Dec 2026.** Sticker.ly updated on the owner's phone from 3.29.0 to **3.44.0** the same day
(versionCode 1032900 to 1034400). This is the third tour. It adds to
[stickerly-live-tour.md](stickerly-live-tour.md) (tours on 4 and 8 Dec, version 3.29.0) and records only
what changed. The build plan in that doc (sections 5 and 6.9) still stands; this page adds the new
onboarding, which that doc listed as "could not reach".

**Copy structure and patterns only.** Sticker.ly's name, logo, art, copy and prices are theirs. Nothing
from the app is copied into this repo. The screenshots and video frames are kept out of Git (they hold
Sticker.ly art and the owner's own account). They live locally in the gitignored folder
`work/stickerly-3.44/` (`screens/`, `onboarding/`) for whoever builds this. Every build note below uses
our own tokens (`Theme.kt`), our icons and our words.

## 1. Method and scope
- **When and what.** 27 Dec 2026, Sticker.ly 3.44.0, on the owner's Galaxy S24 Ultra over USB debugging.
  The owner was present and using the phone at the same time, so the live part was read only and short.
- **Screen.** 1440 x 3120 px at density 640, so 4 px = 1 dp and the screen is 360 x 780 dp. (The earlier
  tours were at 384 x 832 dp; the owner changed the display size since.)
- **Account.** A plain account with no PLUS. The earlier tours ran on a PLUS account, so ads were hidden
  then and are visible now.
- **Onboarding.** Read from the owner's fresh-install screen recording (about 157 s). The earlier tours
  could not reach first run because it needs a clean install.
- **What I did not do.** No Add, purchase, follow, report, send, search typing, picker or account change.
  I did not run an AI generation (it costs credits and needs a personal photo). I did not open a sound
  pack (the owner was on the phone).

## 2. What changed since 3.29.0, in short
- The bottom bar is now **Home, Search, Create, AI Create, Profile**. The old **Fonts** tab is gone and a
  new **AI Create** tab takes its place.
- **AI image and video creation** is now a main feature, with its own tab and its own currency (credits).
- **Sound stickers** now exist (the Animated creator has a Sound option; the data has an `isSound` flag).
- **Ads are back on the free tier**: a real ad banner in the feed, an "AD" badge on the Add button, and a
  credit wall on AI. The ad SDK on disk is Moloco.
- The feed is now heavily Indian and Hindi for this account, where the earlier tours saw mostly Indonesian
  and Brazilian packs.

## 3. AI Create tab (the headline feature)
- Header: "AI Create: Try Free", a **credit counter** (a coin, "C 0") and a **history** button.
- A **free-trial promo**: "Make a meme sticker with your face" (before and after face photos).
- A **prompt box**, "Create or edit with AI": attach a photo, type "What would you like to create?", send.
  So it does text to sticker and photo editing in one box.
- Rails of AI face and video templates. You put in a face photo and it animates it:
  - **Reactions**: Love Heart, Rage Flame, Scream.
  - **Effects**: The End, Spitting Bills, Time-lapse.
  - **Meme**: dramatic black and white portrait, glow, and so on.
- In short, a CapCut-style AI effects library inside the sticker app, paid for with credits.

## 4. Create tab (the manual maker), reworked
- Header has "Create sticker", a "Get PLUS" pill and a history button.
- Top tiles are still **Regular** and **Animated**, but **Animated now carries a "Sound" badge**. So
  Sticker.ly now supports **sound stickers**. This reverses their earlier stance: the 8 Dec tour
  (section 6.2) found a notice saying sound was not supported and that "audio" packs would be removed.
  This directly backs the owner's own sound-sticker work.
- The same **"Create or edit with AI"** prompt box is here too.
- A new AI quick-edit rail: **Change Background, New Hairstyle, Animate Photo**.
- Templates are grouped under **"Start with a Template"** by category (Text, and more), each a live
  preview over a sample photo.

## 5. Monetization and ads (new, because this account has no PLUS)
- The feed injects a real third-party **ad banner** (a food-delivery ad was seen between the top row and
  the first pack).
- The pack **Add button carries an "AD" badge**, so adding a pack on the free tier shows an ad first.
- Ad SDK on disk: **Moloco** (`cache/com.moloco.sdk.xenoss.sdkdevkit.android.cache`).
- AI Create is metered by **credits**. A "Go ad-free with Sticker.ly PLUS" line sits under the bar, and a
  "Get PLUS for FREE" banner is on Profile.
- Prices seen in onboarding: a 7-day free trial, then about 999/year, 199/month, and a weekly plan, with
  "3300 AI Credits every year" on the yearly plan and "250 credits" on the plan list.

## 6. File types and data model (from the app's own HTTP cache)
Cache path on the phone: `Android/data/com.snowcorp.stickerly.android/cache/http/` (`.0` headers,
`.1` bodies). API bodies are gzipped JSON, wrapped in `{"result": ...}`.

### Sticker and pack files
- A published pack is delivered as **one ZIP** (`resourceZip: "pack.zip"`) of **WebP** images from Naver's
  CDN (`stickerly.pstatic.net/sticker_pack/<id>/<prefix>`), with `resourceFiles[]` (30 names) and a
  `resourceVersion` integer for cache-busting.
- Individual stickers are **WebP with alpha** (VP8X with the alpha flag; plain backgrounds are VP8X).

### Editor templates: a ZIP of WebP layers plus a JSON recipe
Each template ZIP holds `img_deco_*.webp`, `bg_*.webp`, `frame_*.webp` (all WebP with alpha) and a JSON
recipe. Recipe shape (example: a new-year template):
```
background: { url, contentMode: FILL|FIT, movable, removable }
images[]:   { url, x, y, width, height,
              aosX, aosY, aosWidth, aosHeight,   // Android-specific coordinates
              rotation, contentMode, movable, removable }
userAsset:  { contentMode, movable, removable,
              targetImage:      { type: "CUTOUT", keepOriginalRatio },
              userAssetCanvasSize: { type: "CUTOUT" } }   // where the user's auto cut-out is dropped in
sampleImageUrl: "<preview>.webp"
```
This is the same idea as our own plan's "start from a look" (live-tour P0-5 step 2 and P2-17): layers
with positions, plus a slot for the user's cut-out. It is a clean, simple format we can copy the shape of.

### Pack object (API JSON)
```
packId         "BCYT7A"                         // 6-char code
shareUrl       sticker.ly/s/BCYT7A
name, authorName, owner, website
user           { oid, userName, isOfficial, creatorType, profileUrl }
isAnimated / animated, isSound, isPaid, isOfficial, isNewSlot
nsfwScore                                        // NEW: numeric moderation score per pack
categoryType / subCategoryType / fullCategoryPath   // NEW taxonomy, e.g. "common/similar_personal"
resourceUrlPrefix, resourceZip, resourceVersion, resourceFiles[30], trayResourceUrl
trayIndex                                         // tray icon may not be sticker 0
viewCount, exportCount                            // views and downloads
```
New since our earlier notes: **`isSound`**, **`nsfwScore`**, and the **category taxonomy** fields.

## 7. First-run onboarding (from the screen recording)
Exact order. Each image reference points to `work/stickerly-3.44/onboarding/`.

1. **Splash.** An animated sticker collage on a light purple background, with small media controls, so the
   stickers play like a reel.
2. **Value carousel, 4 screens.** Each screen is the same shape: a large demo on top, then a panel with
   the "Sticker.ly PLUS" wordmark, a bold two-line headline, and one full-width purple **CONTINUE** pill.
   - "No ads, no limits, unlock billions of stickers" (purple background, animated collage).
   - "Find perfect stickers with personalized & smart search" (purple, a mock search for "Capybara" with
     a language chip and a "5+ Stickers" chip).
   - "Create unique stickers in seconds with 1000+ templates" (purple, template demos).
   - "Turn any photo into AI videos & images" (dark background, a full-screen AI video).
3. **PLUS paywall** (dark, with a close X and a "Restore" link). Headline "No ads, no limits, Unlock all
   the benefits with PLUS". A "3300 AI Credits every year" pill. Benefits: No Ads No Waiting, AI Video &
   Image Creation, Unlimited Premium Sticker Packs, All Future Updates. Fine print about billing and
   cancel-anytime. CTA "Try 7 Days Free, then ~999/year". A "See all plans" link.
4. **Plans detail.** 7-day free trial, a weekly, a yearly and a monthly plan, with a credit allowance.
5. **Sign-in** (white, blue "Sticker.ly" wordmark). "Continue with Facebook", "Continue with Google", a
   terms line, and a close X. It is skippable, so the app can be used without an account.
6. **Notifications ask.** "Don't Miss Out! Get notified about trending packs and upcoming content...", a
   cut-out cat sticker illustration, a blue "Enable Notifications" button and a "Not now" link.
7. **Lands on Home**, which at once shows a "Sound stickers are here!" banner and a "Make stickers with
   sound! Use the original sound from your video" promo (Create a sound sticker / Not now).

**Their design language (for reference, not to copy):** one violet or indigo primary, light purple
backgrounds with dark backgrounds for the AI and paywall screens, bold two-line headlines, full-width
pill buttons, cut-out sticker illustrations, and a "Sticker.ly PLUS" lockup.

## 8. What to build for StickerDock
Same rules as the live-tour build plan: no ad gates, no watermarks, no paid-only tools; our tokens
(Spacing, Radius, type), our icons, our palette (ink, volt, paper, violet); additive migrations with
tests; a UI test or device check before any claim in `docs/status/app.md`.

- **Onboarding carousel (new).** A 3 or 4 screen value carousel in Compose, then a soft sign-in, then a
  soft notification ask, then land on Home with one feature spotlight.
  - Keep their shape: big demo, two-line headline, one full-width `volt` pill, a row of page dots, and a
    "Skip" text button.
  - Our screens, our words. Suggested value props: "One library, every WhatsApp", "Make a sticker from any
    photo", "Find it in Hinglish". A fourth for our AI factory if it is ready.
  - **Drop the paywall.** We do not sell PLUS. Where they push PLUS, we show a value prop or nothing.
  - **Sign-in stays optional**, matching [anonymous-accounts.md](anonymous-accounts.md). Anonymous use is
    the default; sign-in can come later.
  - **Notification ask stays soft** ("Not now" is first-class), and only after the carousel, never on the
    first screen.
  - Land on Home with our own spotlight (the sticker keyboard, or "make a sticker"), not an ad or a promo
    for a paid plan.
  - Files: a new `ui/onboarding/` with the carousel; store "seen onboarding" in the settings store; show it
    once on first run. Add a `UiSnapshotTest.kt` case per screen.
- **Templates as layers plus a recipe.** Adopt the shape in section 6: a background, a list of placed
  layers with position, size and rotation, and a `CUTOUT` slot for the user's cut-out. This feeds P0-5
  step 2 ("pick a look") and P2-17 ("start from a look").
- **Sound stickers.** The market leader now ships them, which backs our own work. Next useful step is to
  open one of their sound packs and see how the audio is stored (not done this pass).
- **Moderation score.** Their `nsfwScore` is a server-side number. Ours already goes further (age gate,
  blur, the worker's minors rule). Keep that edge.
- **Categories.** Their `fullCategoryPath` taxonomy backs discovery; it lines up with our category-bubble
  plan (live-tour P1-10).
- **Keep our differentiators.** No ads, no watermark, no paywalled tools. They degrade the free tier hard
  (an ad on every Add, feed ad units, credit walls). Our clean free experience is a real difference.

## 9. Open, not done this pass
- Did not open a **sound pack** to see how the audio is packaged (owner was using the phone).
- Did not run an **AI Create** generation (costs credits, needs a personal photo, against tour rules).
- Search depth looked unchanged from the earlier tours on the landing screen.
- This doc is not yet linked from `docs/INDEX.md` (that file was being edited by another session at the
  time; link it in when safe).
