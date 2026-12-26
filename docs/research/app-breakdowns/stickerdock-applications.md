# App Breakdown ideas for StickerDock

**State, 25 Dec 2026:** Find a reply is built with these ideas; the marketing and beta tests at the end of this page have not run.

The first pass applies these ideas to **Find a reply**. The screen shows the message before matching, offers a synthetic example, and updates a small set of local suggestions when the tone changes. Sticker previews let the user choose when to send. The editable SVG masters are in [reply-art](../reply-art/). The app uses their Compose-compatible vector versions. [Reply privacy rules](../../DESIGN_RULES.md#private-things) · [Compose resource formats](https://kotlinlang.org/docs/multiplatform/compose-multiplatform-resources-usage.html#images)

## What each review contributes

| Review | Observation | StickerDock application |
| --- | --- | --- |
| [Tiimo](app-breakdown-03-tiimo.md) | An incorrect transcription weakened trust when the original words were hard to inspect. | Review and edit one line before matching. |
| [Abode](app-breakdown-07-abode.md) | The editing controls enter with the keyboard and take little visual space. | Keep the excerpt, its actions and the tone picker on one scrolling screen. |
| [Not Boring](app-breakdown-08-not-boring.md) | One familiar task becomes distinctive through materials, response and sound. | Give tone selection a paper gesture and a static reduced-motion state. |
| [Ladder](app-breakdown-16-ladder.md) | A persistent resume control preserves a useful in-progress activity. | Keep normal library search and scroll while previewing a sticker. Keep chat excerpts within their active session. |
| [Gleam](app-breakdown-35-gleam.md) | Short repeatable lessons serve users sooner than the larger field quests. | Show a one-tap example and reward a repeat visit with useful recents. |
| [Brilliant](app-breakdown-58-brilliant.md) | Selection changes the artwork and the controls together. | Change the illustration, selected chip and suggestion order with the tone. |
| [Apple Journal](app-breakdown-68-apple-journal.md) | Controls appear with context, and unnecessary movement can distract while typing. | Show confirm and clear at the relevant moment. Animate the art when a tone changes. |
| [Chile app](app-breakdown-71-chile-app.md) | A copy action and an explicit handoff make an external task understandable. | Offer a short copyable reply and a separate sticker preview with Send. |
| [grug](app-breakdown-82-grug.md) | Consistent hand-drawn details give a small tool its own character. | Carry the existing paper look into the three custom reaction bubbles. |
| [ATC Aviation](app-breakdown-84-atc-aviation.md) | Legible type, strong color and simple filters make dense content approachable. | Keep Discover categories plainly named and use thumbnails to show meaningful differences. |
| [Vocabulary](app-breakdown-86-vocabulary.md) | The share sheet includes a legible preview, and notification examples explain their purpose. | Keep previews before sending. Prototype a followed-pack alert with real example copy. |
| [Apple Podcasts](app-breakdown-89-apple-podcasts.md) | The personal library stays distinct from editorial discovery. | Use the local library for reply results. Keep Discover as an explicit next step. |
| [PostKit](app-breakdown-92-postkit.md) | A demo flows into the real editor. Numbered presets are difficult to predict. | Run the example in the live reply screen and name each tone plainly. |
| [BoxBox Club F1](app-breakdown-93-boxbox-club-f1.md) | Promotional cards competing with the main action weaken hierarchy. | Put one action on the pack preview and keep the Home search in view. |
| [Drylander](app-breakdown-95-drylander-quit-drinking.md) | Badges steer attention, even when they point away from the task. | Reserve indicators for useful status such as an added pack or an actual update. |
| [BetterMe Fitness](app-breakdown-96-betterme-fitness.md) | Images explain choices quickly, while repeated upsells interrupt task flow. | Use small visual examples for tones. Keep choosing and sending a sticker direct. |
| [Stoke Journaling](app-breakdown-97-stoke-journaling.md) | Competing calls to action weaken an otherwise clear journaling screen. | Give the edited message one primary next action. |
| [Jump Seat](app-breakdown-98-jump-seat.md) | Stacked sheets delayed access to the home screen. | Let onboarding lead to Home. Use a single preview when the person taps a result. |
| [TouchTime World Clock](app-breakdown-99-touchtime-world-clock.md) | One control surface is easy to read. Nested sheets and an unexplained camera action are harder to follow. | Put screenshot selection where a reply starts, with a visible purpose and an editable result. |
| [Cat Collector](app-breakdown-100-cat-collector.md) | A simple saved-item animation and a shareable concept help the product show itself. | Show a real sticker result in a short demo. Explore public pack links after the add and send flows are verified. |
| [How to design an addictive app](how-to-design-an-addictive-app.md) | Dead ends interrupt a task, and fewer choices help people get started. | Give empty results a clear route to tone browsing or the library. Measure useful returns. |

## Product and marketing experiments

- **First-use improvements.** An empty library shows “Add from WhatsApp” (a folder on iPhone) and “Make one” on Home, and recently added stickers appear before users have built up favourites or recents. Next, test the first-use flow with one themed original pack.
- **Demo the outcome.** Try two opening lines, “When the office group moves the call again” and “When you know the sticker but can’t find it.” Keep the remaining 15-second cut identical. Show the editable sample message, tap Warm and preview a real local sticker. End with “Join the Android beta.” Compare completed signups from each opening line. [Early-access plan](../../GROWTH_AND_MONETIZATION.md#first-30-days-of-early-access-marketing)
- **Check whether it helps.** In an owner-present beta, observe time to first preview, whether the user chooses a suggestion and whether they return to search or send again. Ask why a suggestion missed. Use synthetic text in demos and capture task outcomes without storing chat excerpts.
- **Later retention test.** Once followed packs gain meaningful new stickers, try an in-app updates list. If testers ask for reminders, show an example and offer a weekly opt-in. Keep sign-in, payment and chat-history experiments outside this pass.
