# Play Store launch: what is ready, what is missing

Most people never install an app from outside the store. Good stickers and fast sending pay off only once StickerDock
can be installed from Google Play. This page lists what is ready, what is missing, and in which order.

## Account and tracks
- **Google Play Developer account** (one-time $25): owner.
- Tracks: **internal testing** (at once, up to 100 testers) → **closed test** → **open test** → **production**. Start
  internal testing the day the account exists; don't wait for "perfect".
- A personal account made after 13 November 2023 needs a closed test with at least 12 testers for 14 days in a row
  before production ([GROWTH_AND_MONETIZATION.md](GROWTH_AND_MONETIZATION.md) links Google's page).

## The app
- ✅ `targetSdk` is 37 (Android 17), `minSdk` 28 (Android 9). Google raises the lowest `targetSdk` it takes every year.
- ✅ Each pack is checked against WhatsApp's rules before it is offered (`WhatsAppValidator.kt`).
- ✅ 18+ is off until the person turns it on and says they are 18. Report is on every public sticker and pack.
- ☐ **Signing key** (owner): [KEYS.md](KEYS.md), "Fix now", point 2. Keep a copy of it in a safe place.
- ☐ **App Bundle (`.aab`).** Google Play takes no APK, and `tools/release.ps1` and GitHub build only APKs. Missing:
  `:androidApp:bundleRelease`.
- ☐ **What Google asks where people upload** ([research](research/anonymous-accounts.md)): rules to accept before the
  first upload, blocking a person, deleting the account and its data in the app and on a web page. None is built.
- ☐ **A neutral age question.** Google wants one that doesn't give the answer away. Ours is a button "I'm 18 or older".
- ☐ **Android 9 to 12.** The code handles what those versions lack, but no such phone has run it. Seen: Android 16 and
  17 on the S24, Android 15 in an emulator.

## Pictures for the listing (to make)
- Icon 512×512, feature graphic 1024×500, at least two phone screenshots. A short video is optional.
- Screenshots of the real app, in this order: a sticker being sent in a test chat → Discover → the maker in the middle
  of a cut-out → adding a pack to WhatsApp → My stickers. No real chat, nothing 18+.
- Category: Communication or Entertainment. Tags: stickers, WhatsApp, Hinglish, memes.

## Text for the listing (a draft: read it, change the voice)
- **Name (at most 30 characters):** `StickerDock: Hinglish Stickers` (30) or `StickerDock: Sticker Maker` (26). Never put
  "WhatsApp" in the name; the README of WhatsApp's own sticker code forbids it.
- **Short description (at most 80):** `Hinglish sticker packs that land. Make your own and add them to WhatsApp.` (73)
- **Full description (at most 4,000; people read the opening):**

  > Stickers that sound like you, not like a translation.
  >
  > StickerDock is made for how India chats. Hinglish reactions for office moods, Monday, exam week, the family group,
  > the whole drama. Find one, tap, send.
  >
  > **Make your own in seconds.** Pick a photo, cut it out, add a caption, send. Turn a short video or GIF into a
  > moving sticker. No sign-up. Want everybody to use it? Send it in without giving your name.
  >
  > **One library for all your WhatsApp packs.**
  >
  > **Your stuff stays yours.** Your library lives on your phone, and the private vault is never uploaded. No ads, no
  > login, no tracking.
  >
  > Not affiliated with WhatsApp or Meta. Works with WhatsApp through Android's official sticker interface.

- **Leave out:** inside words (pipeline, recipe, feed, provider); the logo of WhatsApp or of another app; strong swear
  words, masked or not; numbers we can't back (on 25 Dec 2026: 444 public stickers, 21 packs).
- **Promise only what was seen on a phone** ([TEST_MATRIX.md](TEST_MATRIX.md)). WhatsApp Business has not been tried yet.
  The second (cloned) WhatsApp is paused: leave it out. After a check with WhatsApp Business the line may say "One library for WhatsApp and WhatsApp Business".

## Rules and forms
- **Privacy page and terms of use** are written and public on the website (`site/privacy.html`, `site/terms.html`). The
  owner still has to read them and put a mail address into `site/contact.js`; until then both point to the Report button.
- **Indian law** ([research](research/anonymous-accounts.md)): an app with uploads must name a person for complaints (a
  grievance officer). The data protection law's duties (notice, security, children, deletion) start on 13 May 2027.
- **Data safety form:** declare honestly, the same as the iPhone's `PrivacyInfo.xcprivacy` and the privacy page. Using
  the app needs no account and we don't collect contacts, location or camera. What a person can choose to send, never
  for tracking or ads: submitted stickers and their words, an account id, an email only if they sign in with one; liked
  stickers with sync; backed-up stickers with cloud backup; the reason of a report. Saves, WhatsApp adds and shares of
  Discover stickers are counted without saying who.
- **Content rating (IARC) and audience:** say that there is an **18+ lane** (adult humour, no nudity). Google's "Mature
  17+" covers strong language. Leave children out of the target audience, or its Families rules apply
  ([research](research/audience-genz-genalpha-india.md)). A false answer can get the app removed.
- **Swear words:** Google's rules list profanity as a violation and name no exception for an age question
  ([research](research/masked-gaali-and-implied-humour.md)). Decide before production what the store build shows.
- **Other people's pictures** are the riskiest area. Memes and celebrities are published as found (owner's choice) and
  can bring complaints and strikes. What protects us: the source is shown, a taken-down picture can't come back, nobody
  on the list of protected people is published. For the store, prefer our own drawings and licensed pictures.
- **WhatsApp's name:** "works with WhatsApp", never as if we belonged to it.

## Order
1. Owner: developer account, signing key, mail address.
2. Add the `.aab` build and start internal testing, known gaps included, to learn how it goes.
3. Build what Google asks where people upload, and the neutral age question.
4. Make the pictures; fill in the data safety and rating forms.
5. A lawyer's look at the content and Google's rules, before the public release (owner).
6. Closed test with friends → correct what they find → open test → production.

## Ready for production when
- No crash and no way to lose stickers is known.
- The `.aab` installs from internal testing, and Google's pre-launch report is clean on Android 9 to 17. That report and
  Firebase Test Lab are free and run the app on many phones.
- Somebody new finds a sticker, sends it and adds a pack without help, in WhatsApp and in WhatsApp Business.
