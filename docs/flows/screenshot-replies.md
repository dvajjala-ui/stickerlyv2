# Screenshot replies and sticker suggestions

Put **Choose screenshot** and **Paste a message** at the top of the existing **Find a reply** screen. After the user confirms the message, show up to three relevant stickers from their library and one short text reply they can copy. Keep the tone picker next to the results so the user can switch from playful to warm or direct in place. [Find a reply screen](../../app/shared/src/commonMain/kotlin/app/stickerdock/ui/ReactionHome.kt)

## What to borrow from Qingsheng

The linked project is a Claude Code coaching skill. Its screenshot workflow checks message order and participants, uses the context the user already supplied, and offers ready-to-send wording grounded in the conversation. When context is missing it asks for the detail that would change the answer. For StickerDock, the useful equivalent is an editable **Reply to** line, a fallback to paste or choose a line when OCR is uncertain, and a small set of options. Reply suggestions can cover friends, family, and work. [Qingsheng skill workflow](https://github.com/tomwong001/qingsheng-skill/blob/main/skill/SKILL.md#处理输入素材)

## Where suggestions appear

| Surface | Behavior |
| --- | --- |
| **Home → Find a reply** | One **Choose screenshot** action opens the system photo picker. **Paste a message** also works for a copied chat line or while the on-device OCR models are downloading. |
| **Find a reply results** | Show an editable excerpt above the tone picker. Put the first three sticker suggestions directly below the picker. Keep a short **Copy reply** option beside or below them. Use the existing tap-to-send and long-press preview behavior for stickers. |
| **Android Sharesheet** | Later add a distinct **Find a reply with StickerDock** target for a screenshot the user shares. The current image share target imports assets to the sticker library. [Current share routing](../../app/androidApp/src/main/kotlin/app/stickerdock/android/MainActivity.kt) |
| **StickerDock keyboard** | Keep the keyboard's first step a shortcut to the same screen if needed. Its current context comes from the host's draft before the cursor. Use the image picker or the user's explicit share to get the incoming message. [Keyboard input path](../../app/androidApp/src/main/kotlin/app/stickerdock/android/keyboard/StickerKeyboardService.kt) |

For “Can we move the call to tomorrow?”, a direct reply could be “Sure. What time works?” with a nod or calendar sticker. Switching to playful can surface a work-safe calendar joke if a matching sticker exists. A pasted message, a screenshot with one message, and a group screenshot with six messages all land on the same editable **Reply to** control.

## Implementation and acceptance

1. Add a read-only screenshot input to the reply screen. Reuse the Android app's Latin and Devanagari ML Kit models. Use text lines and their positions at screenshot resolution. The existing sticker tagger downsizes to 512 pixels and filters small print, which is suitable for sticker artwork and too aggressive for long chat captures. [Sticker tagger](../../app/androidApp/src/main/kotlin/app/stickerdock/android/tags/AutoTagger.kt) · [Android photo picker](https://developer.android.com/training/data-storage/shared/photopicker) · [ML Kit text recognition](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)
2. Show the likely message to reply to when the layout is clear. Offer editable text and candidate lines if a crop, a quoted reply, or group-chat layout makes speaker order uncertain. Give the user an optional **Friends**, **Family**, or **Work** context choice when it could change the tone.
3. Turn the selected text into general reply intent and tone tags such as `agree`, `congratulate`, `disbelief`, or `comfort`. Score local stickers by tag, tone, and recency or favorites. Use general, sendable stickers for this first pass. When there is no close match, offer to browse by tone or copy a short text reply.
4. Keep the screenshot and extracted text in screen memory for the active reply. Send a sticker only through the user's explicit tap using the existing share action. Qualify the flow with synthetic Hindi, Hinglish and English screenshots, including long conversations, dark mode, quoted replies, group chats, clipped text, and unreadable images. [Send action](../../app/shared/src/commonMain/kotlin/app/stickerdock/ui/SendFirst.kt)
