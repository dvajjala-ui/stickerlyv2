# The "Playful Reactions" pack (pilot)

Twelve different reactions for family chats, one pack of stills and one of moving stickers: 24 places.

**25 Dec 2026: 3 places are covered** (still: Laugh, Confused; moving: Laugh), and no picture already read could fill
another. A pack goes public with 12 stickers, so it needs all 12 places. It can't be made yet.

## Check again
Save this as `pilot.json`. The first word of a place is its name. The others count too.

```json
[{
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
}]
```

In `backend/worker`: `python -m stickerworker theme-gaps --themes pilot.json`. It only reads, with the database key in
`.env`. It lists what is covered, what is missing, and pictures already read that would fit (`fillable_now`). A sticker
counts when it is public, not 18+, in the category `baby`, and has one of the words in its caption, tags or description.

## Make it
- Write the same list into the table `settings`, row `pack_themes`. The admin shows it (Settings, Themed packs) but
  can't enter reactions. The factory then fills and publishes the pack by itself, and `baby` stickers go into no other.
- `create_focus.gaps` (off) makes fitting pictures first.
- The factory's own drawing knows only fixed subjects, so what is missing must be drawn in another way: one picture
  for each line below, with the same model and settings. Our own drawn characters, a clean outline, a see-through
  background, faces fit for a family, clear at about 140 px.

| Reaction | Picture |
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
| Curious, Goodbye | Lean in and listen. A big wave with both hands. |

## Judge it
Look at each sticker at chat size: does it fit its place? Then ask several adults who agreed to help, each alone, to
give 1 to 5 for how well it fits and how special the face feels, and to say if they would send it, and when. Note how
different the set is, how many people judged, how far they agree, and how many stickers are usable.
