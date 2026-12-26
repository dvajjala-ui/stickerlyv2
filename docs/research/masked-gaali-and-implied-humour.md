# Masked gaali and implied humour in the 18+ lane

**State, 25 Dec 2026:** the masking rules and the implied-humour rules are built and on
(`publish_policy.gaali_captions` = masked); the owner questions at the end are open.

Researched 23 Dec 2026. Not legal advice. "Unverified" means no primary source could be read.

## Problem
The owner wants strong gaali in the 18+ lane written masked (first and last letter, stars between) or as common
short forms, and adult humour the way certified films do it: implied, never shown.

## How it works today
- [CONTENT_POLICY.md](../CONTENT_POLICY.md): strong gaali is 18+ only; words for sex acts and body parts are
  never published.
- `stickerworker/lexicon.py` reads a masked word as the word it hides: `chu***a`, `m*******d` and `मा***द` count as
  gaali, `l**d`, `MKC` and `TMKC` as explicit, `r***i` as a slur. It writes our own captions in the allowed form.
- `चूतिया` is flagged explicit (it contains the stem `चूत`), while Latin `chutiya` is only profanity.

## What the rules say

### Indian film certification (CBFC)
- [Guidelines of 16 Sep 2026](https://mib.gov.in/sites/default/files/2026-09/revised-guidelines-for-certification-of-films.pdf)
  replace the 1991 ones (the copy read is marked "to be published" in the Gazette). For every certificate:
  no vulgarity or obscenity (2i), no double meanings that "cater to baser instincts" (2j), nothing degrading women
  (2k), nothing contemptuous of racial, religious or other groups (2n), no defamation (2t).
- The work is judged whole (3a). Unsuitable for non-adults means A (4). UA is split into 7+, 13+ and 16+ (5b),
  first brought in by the [2024 rules](https://www.pib.gov.in/PressReleaseIframePage.aspx?PRID=2014950).
- The guidelines give no word list and do not mention mute or beep. In practice boards ask to mute or replace words,
  also on A films: [Mirzapur: The Movie, 2026](https://axpertmedia.in/mirzapur-the-movie-censor-cuts-cuss-words-intimate-scenes/)
  (secondary report), and [Gully Boy, 2019, UA](https://gulfnews.com/amp/entertainment/bollywood/gully-boy-swear-words-to-be-cut-out-in-india-1.62051169).
  Which words get beeped is case by case (unverified as a rule).

### OTT: IT Rules 2021, Part III
- [The Schedule](https://mib.gov.in/sites/default/files/2024-02/IT(Intermediary%20Guidelines%20and%20Digital%20Media%20Ethics%20Code)%20Rules,%202021%20English.pdf):
  five ratings (U, U/A 7+, 13+, 16+, A). Expletives count as offensive language, judged by audience, context and
  language; no word list. U/A 16+ to A depends on how implicit or explicit sex is. Songs with sexual innuendo get a
  higher rating. A needs reliable age verification.
- Anything prohibited by law stays prohibited at every rating. In July 2025 the government
  [blocked 25 OTT platforms](https://techcrunch.com/2025/07/25/india-bans-streaming-apps-youve-never-heard-of-but-millions-watch) for obscene content.
- These ratings are for publishers of films and shows. A sticker app is closer to an intermediary (our reading, unverified).

### MPA (US) and BBFC (UK)
- [MPA rules](https://www.filmratings.com/wp-content/uploads/2025/08/rating_rules.pdf): one harsh sexual expletive,
  used as an exclamation, means at least PG-13; more than one, or one used in a sexual sense, normally means R.
- [BBFC 15](https://www.bbfc.co.uk/rating/15): strong language allowed, very strong sometimes; strong sex references
  allowed, frequent crude ones unlikely. At 12A strong language must be
  [infrequent](https://bbfc.co.uk/education/issues/language) (search excerpt; the page did not load). At 18, works made
  [mainly to arouse](https://www.bbfc.co.uk/rating/18) are treated as pornography. No BBFC or MPA rule found on masked text.

## Implying without showing
Art is a clothed cartoon person or an object, never an animal (owner setting). No sexual imagery.

| Technique | What films do | Sticker text (8 words or fewer) | Art |
| --- | --- | --- | --- |
| Cutaway | cut to something else | "Darwaza band. Agla scene: subah ki chai." | two cups |
| Beep | hide the word with a tone | "Tu bada *BEEEP* insaan hai yaar." | megaphone |
| Interrupted line | cut the word off | "Teri toh... arre aunty ji, namaste!" | frozen man, folded hands |
| Reaction shot | show only the face | "Maine kuch nahi suna. Kuch. Nahi." | wide-eyed chai cup |
| Misdirection | set up, then innocent ending | "Raat bhar jaage... Excel ke saath." | tired clothed worker |
| Double meaning | innocent reading stays valid | "Size matter karta hai... samose ka." | giant samosa |
| Minced oath | a harmless word stands in | "BC matlab Bas Chai. Shaant." | kettle |

Films get innuendo past censors only case by case: see 2j above, and the BBFC's
[sex reference limits](https://www.bbfc.co.uk/rating/15). Keep the innocent reading complete on its own.

## Masking and short forms

### What is used
- MC and BC are the well documented short forms
  ([Wikipedia](https://en.wikipedia.org/wiki/Hindustani_profanity)). BSDK means bhosdike
  ([Wiktionary](https://en.wiktionary.org/wiki/bsdk)). Wiktionary also lists
  [Hindi minced forms](https://en.wiktionary.org/wiki/%E0%A4%AE%E0%A4%BE%E0%A4%A6%E0%A4%B0%E0%A4%9A%E0%A5%8B%E0%A4%A6).
- Vowel-star spellings such as `m*darch*d` appear in Hinglish posts
  ([Mathur et al. dataset paper](https://arxiv.org/pdf/1809.08652v1.pdf)). First-and-last masking such as `chu***a` is
  the owner's convention; no source setting a standard for it was found, in Latin or Devanagari (unverified).
- BKL, MKC and TMKC rest on user-written entries such as
  [Urban Dictionary](https://www.urbandictionary.com/define.php?term=bkl). BKL and MKC expand to body-part words.
  TMKC is unverified. All three are obscure to older readers (our judgement).

### The rule a program can apply
1. Mild words (harami, haramkhor, kamina, kamine, shit, wtf) stay plain. Masking makes them harder to read.
2. madarchod, behenchod, bhosdike and motherfucker use the short form: MC, BC, BSDK, MF. A full mask is the fallback.
3. Latin mask: join a two-word form and take the family's listed spelling. Keep the first letter (first three for the
   chutiya family) and the last. One `*` for each hidden letter.
4. Devanagari mask: split into aksharas (a consonant or vowel with its matras and nukta). Keep the first and last akshara,
   one `*` for each hidden one. Do not split by code point.
5. A starred string is accepted only if it is exactly in the table. Any other letters-plus-stars token is read as a
   wildcard against the slur and explicit lists; a possible match goes to review.

### Word table (`_GAALI`, `_PROFANITY`, Devanagari)
| Family and lexicon spellings | Write as | Mask | Note |
| --- | --- | --- | --- |
| madarchod, maderchod, madarchood, madharchod, maadarchod, madarchot, madarchodd, "madar chod" | MC | `m*******d` | clear |
| behenchod, bhenchod, behanchod, benchod, bahenchod, behnchod, bhainchod, bhenchodd, behencho, bhencho | BC | `b*******d` | mask can read as "bastard"; prefer BC |
| bhosdike, bhosadike, bhosdika, bhosadika, "bhosdi ke" | BSDK | `b******e` | mask alone is unclear |
| bhosdiwale, bhosadiwale, "bhosdi wale" | BSDK wale | `b********e` | mask too long to read |
| mc | MC | none | also "emcee"; context decides |
| bc | BC | none | also "before Christ" |
| bsdk | BSDK | none | clear |
| bkl | do not write | none | stands for a body-part phrase |
| chutiya, chutia, chutya | chu***a | `chu***a` (6 letters: `chu**a`) | clear; never write `ch*t` or `chu*` |
| chutiye; chutiyo | chu***e; chu***o | same | clear |
| chutiyapa | chu*****a | `chu*****a` | clear |
| gandu; gaandu | g***u; g****u | same | body-derived insult; owner question 1 |
| harami; haramkhor | plain | none | `h****i` is obscure |
| kamina; kamine | plain | none | `k***a` could be read as a religious slur |
| jhaat, jhatu, lodu, gaand, gand | do not write | none | body-part words; `l**u` reads as a sex-organ word |
| fuck, fck | f**k | `f**k` | clear |
| fucking | f*****g | `f*****g` | clear |
| wtf | WTF | none | clear |
| shit | plain | none | `s**t` can read as a slur on women |
| bitch | do not write | none | aimed at a woman it breaks CBFC 2k |
| bastard | b*****d | `b*****d` | clear |
| asshole | a*****e | `a*****e` | fairly clear |
| motherfucker | MF | `m**********r` | mask too long to read |
| मादरचोद, मादर चोद | MC | `मा***द` | |
| बहनचोद, बहन चोद, बहिनचोद | BC | `ब***द` | |
| बेहनचोद; भैनचोद | BC | `बे***द`; `भै**द` | |
| भोसड़ीके, भोसडीके, "भोसड़ी के" | BSDK | `भो**के` | |
| भोसड़ीवाले, भोसडीवाले | BSDK wale | `भो***ले` | |

### Stars that can turn into something worse
Never output or accept: `r***i` (slur for a sex worker, or a sexual violence word), `bh***i` or `bh***` (caste slur or
`bhosdi`), `ch***r` (caste slur), `k***a` (religious slur), `m***e` (religious slur), `n****r`, `r*****d` (ableist),
`l**d`, `l***a`, `ch*t`, `ch**`, `c***`, `c**k`, `d**k`. This list is our own judgement.

## Stores, WhatsApp and law
**Masking does not make explicit sexual words, slurs, or content about real people or children acceptable.** No source
below treats stars as a defence.

- **Google Play** [Sexual content and profanity](https://support.google.com/googleplay/android-developer/answer/9878810):
  lists profanity, slurs and sexual keywords, in the app or listing, as violations. It says nothing about masking. So
  gaali stickers carry real store risk even behind the gate.
- **User content** ([policy](https://support.google.com/googleplay/android-developer/answer/9876937),
  [detail](https://support.google.com/googleplay/android-developer/answer/12923286)): terms, moderation, report and
  block. Incidental sexual content only if hidden by default, at least two actions to reveal, children age-screened,
  and the app is not mainly for it.
- **Rating questionnaire** ([ratings help](https://support.google.com/googleplay/android-developer/answer/9859655)):
  the exact questions are not public (unverified); answer for profanity, crude humour and user content as shipped.
  IARC 12+ excludes sexual expletives, 16+ allows strong language. Wrong answers can get the app removed.
- **WhatsApp** [sticker guidelines](https://www.whatsapp.com/legal/stickers-guidelines): no sexually explicit
  stickers, sexual violence, hateful conduct or unauthorised use of a real person. They also ask that stickers suit
  everyone who uses WhatsApp, which is stricter than our 18+ lane. Profanity is not named.
- **BNS** [294](https://devgan.in/bns/section/294/) (obscene material, including electronic; up to 2 years first time)
  and [296](https://devgan.in/bns/section/296/) (obscene words in public to others' annoyance; up to 3 months). Unofficial copy.
- **IT Act** [67 and 67A](https://internetdemocracy.in/laws/the-information-technology-amendment-act-2008/section-67-and-67a/):
  obscene material, up to 3 years first time; sexually explicit acts, up to 5 years. Unofficial summary.
- **Profanity is not by itself obscenity:** [Apoorva Arora v State, 2024](https://api.sci.gov.in/supremecourt/2023/17000/17000_2023_16_1501_51599_Judgement_19-Mar-2024.pdf),
  paras 35-37. It concerned a web series and does not cover every sticker, person or target.
- **IT Rules 2021** [rule 3(1)(b)](https://indiankanoon.org/doc/111130067/): users must be told not to share obscene,
  pornographic, child-harmful, gender-harassing or privacy-invading content. Court and government orders have a
  [3 hour deadline since Feb 2026](https://www.livelaw.in/pdf_upload/2026/02/10/it-rules-2026-amendment-655195.pdf).

## Rules
Rules 1 to 8 are built (`lexicon.py`, `policy.own_caption`, `ai/prompts.py`).
1. A masked or short-form gaali is the same as the spelled word: `profanity` flag, 18+ only, never with a child,
   never aimed at or captioned on a real person.
2. Before the word lists are used, a masked string is read as its word (NFC, any case, `*`, `＊` or `•`). MF counts
   too, but not next to words about mutual funds ("MF sahi hai").
3. Any other letters-plus-stars token is a wildcard against the slur and explicit lists and counts as the word it can
   hide. A line of ours with a mask nobody can read is dropped.
4. MKC, TMKC and "behen ke laude" style forms are explicit.
5. Our captions use only the "Write as" column; never "do not write" words.
6. Explicit words, sex acts, body parts and slurs are rejected, masked or not. No starred version of them is generated.
7. At most one gaali per sticker, never aimed at a woman, mother, sister or a group as the subject of the joke.
8. Implied humour: use the seven techniques, 8 words or fewer, clothed or object art, innocent reading complete.
9. No gaali, masked or not, in pack names, tray icons, tags shown publicly, notifications, share previews or the store listing.
10. Keep 18+ hidden by default: age screen plus at least two actions to reveal; report and block on every item; answer
    the rating questionnaire to match.

## Owner questions
1. `bkl`, `lodu`, `jhaat`, `gandu`, `gaand` refer to body parts, which the policy says are never published. Today a
   picture with one printed on it goes to the 18+ lane, and our captions may write `g***u`. Keep, or reject?
2. Play lists profanity as a violation. Ship gaali stickers in the Play build, or keep them out of it?
3. WhatsApp wants stickers suitable for everyone. Accept that risk for 18+ packs added to WhatsApp?
4. Should `चूतिया` be allowed in 18+ like `chutiya`? Today it and `चू*या` are never published.
5. Will a lawyer review the 18+ lane before any public release?
