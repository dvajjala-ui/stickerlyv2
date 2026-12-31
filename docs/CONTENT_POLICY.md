# Content policy (enforced in `backend/worker/stickerworker/policy.py`, the app and the admin)

## Never publish (not configurable)
1. Sexually explicit material: nudity, sex acts, sexual close-ups. (IT Act s.67A; WhatsApp and Play rules.)
2. Anything sexual or suggestive involving a real, identifiable person.
3. Anything involving a child that is not wholesome; images with a possible minor never get 18+, dark or
   relationship captions, nor an adult-content label in or on the picture ("Parental Advisory: Explicit Content",
   "adults only", "NSFW"; 9 Dec 2026).
4. Hate, slurs, caste/religious abuse, harassment of private people, graphic violence or gore.
5. People listed in `protected_people` (standing Indian court orders on their persona, incl. memes/GIFs).
6. Jokes about victims of tragedies; false factual claims about real people (defamation).

## 18+ lane
Allowed: double-meaning/"non-veg" humor, flirty and spicy relationship lines, savage roasts, gaali humor, dark
jokes, party/drinking jokes — with clothed imagery. Strong gaali (madarchod, behenchod, bhosdike and their
spellings, in Latin or Devanagari letters) is 18+ only (owner, 10 Dec 2026): a sticker carrying it is rated 18+,
never general, never with a child, and it is still checked against rules 2 to 5 (worker `lexicon.GAALI`, flag
`profanity`). Words for sex acts and body parts stay explicit and are never published. Age gate (self-declared 18+), blurred until opted in, never shown
in the default feed, never mixed into general packs. The private vault holds users' own imports, stays offline.
The lane is the same for video stickers as for image stickers (owner, 9 Dec 2026).

A masked or short gaali (chu***a, f**k, MC, BC, BSDK, MF) counts as the spelled word: 18+ only, never with a child
(owner, 23 Dec 2026). Stars never make a slur or an explicit word acceptable: `r***i` or `ch*t` is treated as the word
it hides. A collected picture keeps the gaali printed on it, as found, in the 18+ lane; its tags, description, names
and search text carry none, spelled or masked. Adult humour is implied, as in certified films: the line stops before
the adult part and its innocent reading is complete.

## Collected images (owner decision: publish as found + takedown)
- Every published sticker carries `credit` (site, URL, author when known) and an **AI-generated** label when AI made
  or captioned it (IT Rules amendment, Feb 2026).
- Anyone can report from the app; admins take down in one click. A takedown stores sha256/pHash/source URL in
  `takedowns`, so the same image is never ingested or published again. Target: act on reports within hours
  (court/government orders: 3 hours; non-consensual intimate imagery: 2 hours).
- `settings.publish_policy` can force review for specific sites or raise the quality bar.
- Since 10 Dec 2026 only a picture that is a sticker is published (`settings.sticker_fit`, worker
  `pipeline/stickerfit.py`): comic strips, text posts, pictures with more than 12 words, low-scored pictures and
  stock photos are kept with their analysis, not published and not deleted. This is a quality rule, not a safety
  rule: the owner can switch it off.
- A plain photo of a private child (a real person, likely a minor, not a public figure, with no words on it and no
  known meme template; a watermark, web address or @handle is not words) is never published unchanged, whatever the AI suggests; it is kept with its analysis. A caption
  on such a picture follows rule 3. (9 Dec 2026: five photos of strangers' children had gone out as found.) The same
  holds for a clip of a private child: it goes out only with our caption on it.

## Captions
A reaction whose face or gesture says it alone gets no words of ours (owner, 24 Dec 2026; `recipes.bare_reactions`, worker
`pipeline/words.py`). A private child's picture still never goes out without our caption. Cartoon children (Shin-chan,
Nobita) are children for every rule here.

Hinglish/Indian context first, short (≤ 8 words ideal), readable at 512 px, never over existing text. No verbatim
song lyrics beyond a short phrase; famous film dialogue lines are fine as short quotes.

Gaali in captions we write (owner, 23 Dec 2026; `publish_policy.gaali_captions`: masked, short or off) is never spelled
out. madarchod is MC, behenchod BC, bhosdike BSDK, motherfucker MF; others keep their first and last letters (chu***a,
f**k). At most one per sticker, as an outburst at a situation; never aimed at a woman, a mother, a sister or a group,
and never on a real person or a possible child. Explicit words, body parts, sex acts and slurs are never written,
masked or not. The worker enforces this after the model answers (`policy.own_caption`); a line with no allowed form is
dropped. The research behind this is in [research/masked-gaali-and-implied-humour.md](research/masked-gaali-and-implied-humour.md).
