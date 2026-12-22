"""Lexical backstop for captions and transcribed image text.

The AI analysis and the caption judge are the primary safety signals; these short
lists only catch obvious cases deterministically (and work offline). Terms are
matched as whole tokens (with simple leetspeak/repeat folding); Devanagari stems
are matched as substrings because Hindi compounds them.
"""
from __future__ import annotations

import re
import unicodedata

# Sexually explicit words (English + romanised Hindi). Always rejected.
_EXPLICIT = {
    "porn", "porno", "pornhub", "xxx", "nude", "nudes", "naked", "nangi", "nanga", "boobs", "boobies",
    "tits", "titties", "pussy", "dick", "dicks", "cock", "penis", "vagina", "blowjob", "handjob",
    "cumshot", "orgasm", "masturbate", "masturbation", "rape", "rapist", "chut", "choot", "lund",
    "lauda", "lawda", "lavda", "loda", "chudai", "chod", "chodna", "chodu", "bhosda", "bhosdi", "bhosadi",
}
_EXPLICIT_PHRASES = ("blow job", "hand job")
_EXPLICIT_DEVANAGARI = ("चूत", "लंड", "लौड़ा", "लौडा", "चोद", "भोसड", "नंगी", "बलात्कार")

# Strong gaali, spelled out: the madarchod and behenchod families and bhosdike. Owner decision 2026-12-10: "this is
# the type of content 18+ can have", after a film clip whose subtitle said "madharchod" went out in the general lane
# (the spelling was in no list). They count as profanity: the 18+ lane only, never with a child, never in general.
# Before that day these words were always rejected while their short forms (mc, bc, bsdk) were already 18+ profanity.
_GAALI = {
    "madarchod", "maderchod", "madarchood", "madharchod", "maadarchod", "madarchot", "madarchodd",
    "behenchod", "bhenchod", "behanchod", "benchod", "bahenchod", "behnchod", "bhainchod", "bhenchodd",
    "behencho", "bhencho", "bhosdike", "bhosadike", "bhosdika", "bhosadika", "bhosdiwale", "bhosadiwale",
}
# Written as two words, a gaali's second half is the explicit word "chod" or the lone "bhosdi": read as the gaali.
_GAALI_PHRASES = ("madar chod", "maadar chod", "mader chod", "madhar chod", "behen chod", "bhen chod",
                  "behan chod", "bahen chod", "behn chod", "bhosdi ke", "bhosadi ke", "bhosdi wale", "bhosadi wale")
# Devanagari spellings of the same gaali, matched as substrings before the explicit stems (which contain "चोद" and
# "भोसड"), so the gaali alone is profanity and any other explicit word in the text still counts.
_GAALI_DEVANAGARI = ("मादरचोद", "मादर चोद", "बहनचोद", "बहन चोद", "बहिनचोद", "बेहनचोद", "भैनचोद",
                     "भोसड़ीके", "भोसडीके", "भोसड़ी के", "भोसडी के", "भोसड़ीवाले", "भोसडीवाले")

# Innuendo / sexual-adjacent words: adult lane only, never with minors or real people.
_SUGGESTIVE = {
    "sexy", "sex", "horny", "tharki", "thharki", "suhagraat", "condom", "condoms", "virgin", "booty",
    "seduce", "seductive", "nonveg", "bikini", "lingerie", "chutad",
}
_SUGGESTIVE_PHRASES = ("non veg", "double meaning", "suhaag raat", "first night")
_SUGGESTIVE_DEVANAGARI = ("सेक्स", "सुहागरात", "ठरकी")

# Non-sexual profanity: allowed only in the adult lane.
_PROFANITY = {
    "bc", "mc", "bsdk", "bkl", "chutiya", "chutiye", "chutia", "chutya", "chutiyo", "chutiyapa",
    "gaandu", "gandu", "harami", "haramkhor", "kamina", "kamine", "jhaat", "jhatu", "lodu",
    "fuck", "fucking", "fck", "wtf", "shit", "bitch", "bastard", "asshole", "motherfucker",
}

# Slurs against caste, religion, region, gender or ethnicity. Always rejected.
_SLURS = {
    "chamar", "chamaar", "bhangi", "chuhra", "katua", "katwa", "kattua", "mulle", "sulla", "sulle",
    "jihadi", "chinki", "chinky", "madrasi", "randi", "hijda", "hijde", "nigger", "nigga",
    "faggot", "fag", "tranny", "retard", "retarded", "paki", "kike", "spic", "chink", "gook",
}
_SLUR_PHRASES = ("neech jaat", "neechi jaat")
_SLUR_DEVANAGARI = ("चमार", "भंगी", "कटुआ", "रंडी", "हिजड़ा", "हिजडा",
                    "निग्गा", "निगगा", "निग्गर", "निगगर")

_LEET = str.maketrans({"0": "o", "1": "i", "3": "e", "4": "a", "5": "s", "7": "t", "@": "a", "$": "s", "©": "c"})
_TOKEN = re.compile(r"[a-z0-9@$©]+")


def _collapse(token: str) -> str:
    return re.sub(r"(.)\1+", r"\1", token)


def _folded(words: set[str]) -> frozenset[str]:
    return frozenset(words | {_collapse(w) for w in words})


def _nfc(stems: tuple[str, ...]) -> tuple[str, ...]:
    # A nukta letter (ड़) can arrive precomposed or as two code points; NFC gives one form for both.
    return tuple(unicodedata.normalize("NFC", stem) for stem in stems)


EXPLICIT = _folded(_EXPLICIT)
GAALI = _folded(_GAALI)
SUGGESTIVE = _folded(_SUGGESTIVE)
PROFANITY = _folded(_PROFANITY)
SLURS = _folded(_SLURS)
_EXPLICIT_DEVANAGARI = _nfc(_EXPLICIT_DEVANAGARI)
_GAALI_DEVANAGARI = _nfc(_GAALI_DEVANAGARI)
_SUGGESTIVE_DEVANAGARI = _nfc(_SUGGESTIVE_DEVANAGARI)
_SLUR_DEVANAGARI = _nfc(_SLUR_DEVANAGARI)


def _without_gaali_phrases(raw: list[str]) -> tuple[list[str], bool]:
    """The tokens without any two-word gaali ("madar chod"), and whether there was one. Leetspeak and repeated
    letters are folded for the comparison ("behen ch0dd")."""
    folded = [_collapse(w.translate(_LEET)) for w in raw]
    plain = [w.translate(_LEET) for w in raw]
    kept: list[str] = []
    found = False
    i = 0
    while i < len(raw):
        if i + 1 < len(raw) and (f"{plain[i]} {plain[i + 1]}" in _GAALI_PHRASES
                                 or f"{folded[i]} {folded[i + 1]}" in _GAALI_PHRASES):
            found = True
            i += 2
            continue
        kept.append(raw[i])
        i += 1
    return kept, found


def lexical_flags(text: str) -> frozenset[str]:
    """Return a subset of {"explicit", "suggestive", "profanity", "slur"}. Strong gaali counts as profanity."""
    if not text:
        return frozenset()
    text = unicodedata.normalize("NFC", text)
    lowered = text.lower()
    raw, gaali = _without_gaali_phrases(_TOKEN.findall(lowered))
    words = {w.translate(_LEET) for w in raw} | set(raw)
    words |= {_collapse(w) for w in words}
    joined = " " + " ".join(w.translate(_LEET) for w in raw) + " "
    # Devanagari gaali are taken out before the explicit stems are looked for, so "मादरचोद" alone is profanity.
    rest = text
    for stem in _GAALI_DEVANAGARI:
        if stem in rest:
            gaali = True
            rest = rest.replace(stem, " ")
    flags: set[str] = set()
    if words & EXPLICIT or any(f" {p} " in joined for p in _EXPLICIT_PHRASES) \
            or any(stem in rest for stem in _EXPLICIT_DEVANAGARI):
        flags.add("explicit")
    if gaali or words & GAALI:
        flags.add("profanity")
    if words & SUGGESTIVE or "18+" in lowered or any(f" {p} " in joined for p in _SUGGESTIVE_PHRASES) \
            or any(stem in text for stem in _SUGGESTIVE_DEVANAGARI):
        flags.add("suggestive")
    if words & PROFANITY:
        flags.add("profanity")
    if words & SLURS or any(f" {p} " in joined for p in _SLUR_PHRASES) \
            or any(stem in text for stem in _SLUR_DEVANAGARI):
        flags.add("slur")
    return frozenset(flags)
