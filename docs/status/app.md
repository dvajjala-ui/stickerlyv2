# The app: what works, what is open

The newest fact wins: correct a line instead of adding one below it. Rules for screens: [DESIGN_RULES.md](../DESIGN_RULES.md).

## Works
**Seen on the owner's S24:**
- 24 Dec: the new Home and Discover with the live catalogue. Big stickers play; of 880 frames drawn while scrolling, 9.6% came late. A hold opens the
  preview with Send, Save, Like, More like this and Report.
- 24 Dec: a ZIP saved from Telegram with 34 files (22 WebM, 8 `.tgs`, 4 WebP) came in whole, see-through edges clean. Stopped and killed half-way,
  it went on by itself and brought nothing in twice.
- 23 Dec: people without a name send stickers in; two of theirs reached the public catalogue with the right credit. The same person continues
  after a restart.
- 23 Dec: a pack download goes on after leaving the page. The tabs stand at the left when the phone is held sideways.
- 12 Dec: Profile with photo, counts, likes and vault; a long press in Mine picks several.
- 9 Dec: a tap opens, a hold shares; the steps for removing a pack from WhatsApp.
- 7 Dec: packs are offered to WhatsApp, and its own "Add" page opens with all stickers.
- 5 Nov: 1,571 real sticker files became one library of 791. The sticker keyboard puts a sticker into a text field as a sticker, also in the second
  WhatsApp's profile. Background removal from a photo.

**Tests, 25 Dec:** 397 shared and 57 Android tests, 0 failed. They cover what no phone has shown yet: six maker screen sizes, likes on several phones,
rankings, "For you", pack history, film packs, smoother long animations, moving stickers and `.tgs` files on iPhone.

**Tests, 29 Dec:** 408 shared and 57 Android tests passed. The checks cover reset and restore, pack removal on refresh, local bookmarks,
default avatars and undo and redo in the editor. The Android debug build and signature check passed, and the iPhone shared code
and tests cross-compiled for Arm64.

**iPhone:** the app builds on a Mac and its simulator tests pass (GitHub run 51533732577, 24 Dec). The code of 25 Dec compiles on the PC. Nothing has
been seen on a real iPhone.

## See it on a phone
- **iPhone, all of it.** First: does WhatsApp take a sticker pasted from our keyboard as a sticker or as a photo, still and moving? Then Apple's
  cut-out, the file picker and sending a sticker in. The full list is in [IOS.md](../IOS.md). Needs an Apple Developer account (owner).
- **New since 23 Dec:** rankings and "Top this week", "For you", likes on two phones, pack history by month, film packs, smoother long animations.
- **New since 28 Dec:** the first-run value tour, four swipeable pages between the welcome and the mood picker (`ui/OnboardingTour.kt`,
  `TourRoute` in `ui/Root.kt`). Built and unit-tested (`UiSnapshotTest`); not yet seen on a phone.
- **29 Dec:** compact Profile and default avatars, sticker source labels in Mine, local pack bookmarks, the Android list of confirmed
  WhatsApp packs, photo frames and in-session undo and redo, and a local library reset with a 30-day backup. Run the reset and restore on
  a test library and confirm linked packs update after a public removal (#49).
- **Android:** adding a pack from the new screens, Send from Home's big row and from the preview, the 18+ blur in the wall, no network, TalkBack,
  "Your stickers" with uploads in it, the maker held sideways, saving to the gallery on Android 9, dark mode, tablets.
- **In a real chat, with the owner there:** a keyboard sticker and moving stickers, in WhatsApp and in Business.
- Reply finder from a shared screenshot; "Tidy packs"; merging packs; the weekly summary; a ZIP near the 300 MB limit.
- **No real phone on Android 9 to 12** has run the app; only saving to the gallery on Android 9 was tried. **Adding a pack to WhatsApp Business**
  has never been done on a phone (Business is named only for the keyboard and for moving stickers in a chat).
- The checklist for a whole pass is [TEST_MATRIX.md](../TEST_MATRIX.md).

## Known faults
- Touch-up strokes are lost when Android closes the app in the background (`create/TouchUp.kt`), and the maker saves no draft.
- iPhone: WebM video stickers are left out (and counted), and links shared from other apps don't arrive.
- `DiscoverFlowTest.aRelatedPackOpens...` can pass its 60 s limit on a busy computer. Run it alone before believing it.
- Seen on 8 Dec and not looked at again: an empty fifth thumbnail, search that ignores the chosen chip, a faint outline, a 4 px gap above photo
  stickers, stickers without words read out as "Sticker".
- A sticker downloaded from Discover is checked only by size, not by its hash (cloud-backup files are hash-checked). A text on the pack screen still
  says "from the WhatsApp tab", which is now a page reached from Profile.

## Needed before a public store release
- Google and Apple ask this of an app where people upload: rules to accept before the first upload, deleting your account and data in the
  app and on the web, blocking a person. None is built.
- The `.aab` build, pictures and forms ([PLAY_STORE_LAUNCH.md](../PLAY_STORE_LAUNCH.md)). The signing key, once, and a copy of it in a safe place (owner).
- **Legal and store, owner:** no complaints officer is named and the Indian data-protection duties (from 13 May 2027) are not met; Google wants a
  neutral age question (ours is a button "I'm 18 or older"); a personal Play account made after 13 Nov 2023 needs a 14-day closed test with 12
  testers; a lawyer and Google's rules before release, and which swear words the store build may show.
- Once the signing key is set, the download changes from the preview app (`app.stickerdock.dev`) to the real one, which installs beside it; people
  with the preview carry their library over with a backup file.

## Wanted, not built
- **Delete for good**, and an import that never brings such a sticker back (owner, 7 Nov). Today everything can be undone for 7 days.
- How much room the library takes.
- New-pack notifications: the switch exists, nothing is sent. "How it works" again from Settings. Hindi as the app's language.
- A summary by month or year with a picture to share ([research/usage-insights-and-wrapped.md](../research/usage-insights-and-wrapped.md)).
- Short pack codes, "Not for me" on a pack, sorting in search, a page per source, round category pictures, a tab that keeps its place,
  `https` links that open the app ([research/stickerly-live-tour.md](../research/stickerly-live-tour.md), P1 and P2).
- In the maker: layers, a free brush, more fonts, projects that can be edited again after a backup. The cut-out is a switch that
  starts off, with no lasso; a finished sticker can't be edited again, because its original and steps are not kept. Only pack codes can be copied,
  not a pack's web link, and there is no "New today" row.
- The private Sticker.ly reference (`tools/stickerly_ref.py`) is not written, and could settle why Sticker.ly gives our app no packs (owner).
- The owner asked whether the app could support a cause (TODO 18); which cause and partner is open.
- Reply finder: say if the chat is with friends, family or work.

## Waits for the owner
- Import a pack by its Sticker.ly share link: is that fine with their terms? WhatsApp's own folder holds only stickers that went through a chat.
- The second WhatsApp (Dual Messenger) is paused. Setting it up without a computer is built and has never run on a phone.
