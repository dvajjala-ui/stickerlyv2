# Content strategy: what we collect, what we make of it, and the voice

India and Hinglish first, and really funny: reactions, films, series and songs, love, friends, office, and adult
**humour** (not porn). Still and moving. What passes the fixed checks goes public without anybody looking at it first;
three reports from different people hide it. What may never be published: [CONTENT_POLICY.md](CONTENT_POLICY.md). What
a good sticker, caption and pack are: [STICKER_RULES.md](STICKER_RULES.md).

## From picture to pack
HandNavigate (on the server, twice a day) collects → `library` copies the pictures into the factory's queue →
`prescreen` sorts them → `analyze`: Groq reads them → `metadata`: Gemini adds search words and looks at safety once
more → `create` picks how to make the sticker, takes a line from GPT or Groq where one helps, checks it and publishes
it → `compose` puts it into a pack → Discover → the person's library → WhatsApp.

A picture that is no sticker is kept and not published (`sticker_fit`). A line whose safety check gives no answer
waits.

## Topics (the collector's table `collection_topics`)
Each topic has one Pinterest page. It is collected only after one signed-in batch of 20 pictures from exactly that page
was checked and imported, so a wrong page never gets in. Which topics are on is a switch in the table.

| Group | Topics (keys) | Lane |
| --- | --- | --- |
| Faces, ready-cut stickers | reaction_faces, funny_expressions, bollywood_reactions, indian_meme_faces, cartoon_reactions, sticker_png, whatsapp_stickers | general |
| Memes | memes, indian_memes, hinglish_memes, reaction_memes, bollywood_memes, dank_memes, funny | general |
| Films and music | series_memes, movie_memes, old_movie_memes, song_memes | general |
| People | girls_memes, boys_memes, bro_code, love_memes | general |
| Moving | reaction_gifs, funny_gifs, movie_gifs | general |
| Adult **humour** | dark_memes, adult_humor, dirty_jokes; moving: adult_humor_gifs, dark_humor_gifs, double_meaning_gifs | 18+ |

Off: travel, architecture, nature, food and art, because pictures like these are no stickers (8 Dec 2026: 0 of 40, 0 of
40, 0 of 30 and 1 of 20 were used; art was not counted). And both animal topics: no animals as a theme (owner, 3 Dec).

**To add one:** a new row in a migration in `windows-agent/migrations` of the repository `handNavigation`, then
`tools/earn-sticker-topics.sh` on the server ([ORACLE_VM.md](ORACLE_VM.md)). Keys are lowercase. The factory reads
`old_movie_memes` as "old movie memes" and gives that to the AI as a hint. The key of an 18+ topic needs words that
the factory knows as 18+ (`create.adult_topic`), or its stickers can land in the general lane.

## Where pictures come from
Rights and reasons: [MODELS_AND_SOURCING.md](MODELS_AND_SOURCING.md) and
[research/sourcing-and-selection.md](research/sourcing-and-selection.md).
- **Uploads** by people and by the owner. Best for real Hinglish, office, festival and family moments.
- **Pinterest**, through HandNavigate, is the main source. Its rules forbid this; the owner accepts the risk (3 Dec).
  Naming the source and taking a picture down when asked are a must.
- **Imgflip** gives empty meme templates. We write the joke, in Hinglish.
- **Wikimedia Commons** gives short clips. The maker and the licence go with them.
- **Not used:** photos from Openverse and Wikimedia (`harvest.stock` is off: of the 47 published by 10 Dec, 41 were no
  stickers), Flickr, Reddit, Imgur, and GIPHY, whose rules forbid keeping copies.
- **By hand:** `source-search` lists pictures from Openverse and Wikimedia, `stage-commons` fetches one from Wikimedia
  ([the factory's README](../backend/worker/README.md)). Look up the licence on the picture's page. Page, maker and
  licence stay with the file.

## The voice
What a friend would type back at this picture. The rules for a line are in [STICKER_RULES.md](STICKER_RULES.md).
- Good: *Aaj mujhse baat mat karna, Chai ke bina system down, Main kuch nahi bolunga*. Too general, because they fit
  any picture: *Mood off hai, Kya scene hai*.
- Hinglish first, then English, spelled the way people type: *nahi, kya, bhai, yaar, scene, bakwaas*.
- The day's topics come from Google Trends and from GPT, which reads the news. Topics that always work fill the rest.
- **18+ is humour:** double meaning, spicy, flirty, savage, dark, with clothed art. A real person gets only savage or
  dark ones. Nothing adult near a child.
- Lines are drawn in Anton, and in Noto Sans Devanagari if they have Hindi letters.

## Settings that decide the most
All of them: [the factory's README](../backend/worker/README.md). What is set live: [LIVE_DATA.md](LIVE_DATA.md).
- `publish_policy`: `adult_lane` (18+ on or off), `celebrities` and `politics` (`publish` or `block`), `gaali_captions`
  (`masked`, `short` or `off`). People on the protected list are never published, whatever is set here.
- `sticker_fit`: how strict "is this a sticker?" is. The quality score is only noted down and holds nothing back.
- `budgets`: per day 60 pictures read, 400 text requests, 120 new stickers. Groq's free allowance ends sooner, at about
  46 pictures.
- `categories.enabled`: what may be made. While `animals` is not in the list, a plain picture of an animal is refused.

## How much a day
About 40 pictures arrived a day from 14 to 22 Dec 2026, and 5 to 20 of each day's became stickers. The factory can read
about 46. So better topics bring more than more pictures.
