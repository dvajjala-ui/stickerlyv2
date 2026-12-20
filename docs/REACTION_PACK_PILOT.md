# Playful Reactions pilot

Use a copy of the sticker catalog or a read-only preview with the worker's dry-run store. Set `pack_themes` to
include the theme below in the pilot environment. The first phrase in each slot is its label for the compose
report. The worker searches caption, tags and description within the general-rated, published catalog for the
theme's category. Static and animated stickers are selected separately. The current pack-size and publication
settings apply.

```json
{
  "id": "playful-reactions",
  "category": "baby",
  "title": "Playful Reactions",
  "description": "Wholesome reactions for family chats",
  "reactions": [
    ["Excited", "can't wait"], ["Laugh", "funny", "hahaha"],
    ["Surprised", "shocked"], ["Confused", "kya"],
    ["Proud", "well done"], ["Shy", "sharmana"],
    ["Sleepy", "neend"], ["Playful no", "nope", "nahi"],
    ["Thankful", "thank you", "shukriya"], ["Comfort", "hug", "koi baat nahi"],
    ["Curious", "tell me more"], ["Goodbye", "bye", "see you"]
  ]
}
```

Review selected stickers at chat size and check that each fits its assigned reaction. Review
`theme_reaction_gaps["playful-reactions:static"]` before making new static stickers. For each missing reaction,
use its brief below. The composer reports gaps and leaves generation to the pilot operator.

For the separate 10-prompt generation benchmark, use one output per brief with the same model and settings.
Use original illustrated characters, clean silhouettes, transparent backgrounds and family-safe expressions.
Keep each expression legible at roughly 140 px.

| Reaction | Brief |
| --- | --- |
| Excited | Jump with both fists up after hearing a surprise outing is happening. |
| Laugh | A laugh that starts as a failed attempt to keep a straight face. |
| Surprised | Tiny open mouth and wide eyes after finding an extra ice cream scoop. |
| Confused | Tilted head and one raised eyebrow after getting two different answers. |
| Proud | Hold up a lopsided paper crown you just finished making. |
| Shy | Give a tiny smile from behind a drawing after someone compliments it. |
| Sleepy | Try to keep one eye open while holding a pillow. |
| Playful no | Cross both arms and shake your head at the idea of sharing the last ladoo. |
| Thankful | Clutch a small handmade card with a relieved, grateful smile. |
| Comfort | Offer a bandage and a reassuring smile after a scraped knee. |

If the pilot needs Curious or Goodbye, use a leaning-in, listening expression or a big two-handed wave.
Ask several consenting adults to score each output independently from 1 to 5 for reaction relevance and how specific
the expression feels. Score variety across the set, and record whether they would send each sticker and in what
situation. Report reviewer counts and agreement alongside the usable fraction.
