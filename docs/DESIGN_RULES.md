# Design rules of the app

What the owner decided and what research settled. Screens may change; these stay. Colours, sizes and fonts are in the app's `Theme.kt`.

## What every screen serves
- **The owner's test:** "a 6th-standard kid who can navigate and use it fast". Find a sticker and send it in the fewest taps.
- **Send first, packs second.** Sending one sticker never needs a pack. Saving one never asks for a name or a pack.
- **Nothing stands before sending or adding to WhatsApp:** no login, advert, payment or check. No watermark on anybody's sticker.
- **People never see how it works inside:** no file names, codes, statuses, recipes or internal names. They see the picture, a short caption and
  the actions.
- **Nothing is claimed that we can't know.** Numbers are real or absent. "Trending" needs real data. We never say "Sent to WhatsApp".

## The screens
- Four tabs (Home, Discover, Mine, Profile) with Create in the middle.
- **Home:** the person's own stickers, moving, ready to send. It must not look like Discover.
- **Discover:** stickers on the first screen; packs only as one-row strips between them.
- **A pack** shows its first five real stickers and its one action. With fewer, the rest stays empty: no grey boxes.
- **A tap opens a sticker, a hold is a shortcut** (Discover: preview with named actions; Mine: pick several; elsewhere: share). Tapping reaches it all.
- On a pack's page the action is Remove, so a sticker is never deleted from the library by mistake. Deleting can be undone.
- A pack needs three stickers for WhatsApp. A smaller one is filled with the person's own stickers, and we say so. Never invisible ones.
- The way to "Find a reply" (on Home "Reply to a chat") can't be closed. A banner that somebody closed does not come back.
- First run: at most two short pages, every step can be skipped, and nothing blocks the way to Discover.

## Words
- Sentence case. Buttons have 1 to 3 words and start with a verb. No long dashes (`PlainAppTextTest` checks this).
- Say what happened ("Added to WhatsApp", not "Success!"). An error says what to do ("No internet. Try again.").
- No dead ends: an empty screen has one friendly line and the next step.
- Ask for a permission only when a feature needs it, with one line that says why.
- Easy words that also suit people who mostly speak Hinglish. Not these: pivotal, vibrant, robust, showcase, enhance, leverage, seamless, unlock, elevate,
  effortless, magical.
- A sticker made by AI says so, plainly.

## Size, reach and movement
- Touch targets at least 48 dp (44 pt on iPhone), with 8 dp between them. Main actions sit in the lower half: about half of all people use one hand.
- Text sizes in `sp`. Contrast at least 4.5:1 for text and 3:1 for large text and icons. TalkBack and VoiceOver can name everything.
- On another screen size the tiles move to new rows; the whole page is never just scaled.
- Movement is short, can be interrupted, and means something. With Reduce motion on, pictures stand still.
- Violet means AI and "picked for you", nothing else.

## Never
- Streaks, reminders, false urgency, guilt, nagging, hidden adverts, invented unread counts. India's rules on dark patterns (30 Nov 2023)
  forbid most of them.
- A notification nobody asked for. When somebody turns them on, the lock screen shows no chat and nothing 18+.
- Another app's name, logo, icons, drawings, colours or words. We learn from structure and patterns only. Compare with the Play Store version;
  never install a cracked build on the owner's phone.

## 18+
- Off until the person turns it on and says they are 18 or older. While off, Discover and the library leave such stickers out, and one that comes
  another way (a link) opens only after that question. Turning it off is one tap. Signing out, once the app has it, turns it off too.
- No strong swear word, masked or not, in a pack's name, its tray icon, a notification, a share preview or the store listing.

## Private things
- **The vault stays on the phone.** Nothing in it reaches Discover, sync, cloud backup, history, suggestions, notifications or sharing. It leaves
  the phone only in a backup file the person makes with it.
- **Find a reply:** the screenshot and its text live in that screen's memory only; not in backups, logs or crash reports. The person picks the line to
  answer; the app may guess it only when the layout is clear. A sticker is sent only by the person's own tap.
- "For you" is worked out on the phone. Similar stickers lead to stickers, never to people.
- A yearly or weekly summary leaves out the vault, hides 18+ when it is off, and shows a rank or count only when enough people are behind it.
- We never delete anything of WhatsApp's.
- The key for setting up a second WhatsApp stays in memory. It is never stored or logged.

Longer reasons and sources: [research/ux-review-2026-12-09.md](research/ux-review-2026-12-09.md),
[research/ux-study-2026-12-24.md](research/ux-study-2026-12-24.md) and [research/stickerly-live-tour.md](research/stickerly-live-tour.md).
