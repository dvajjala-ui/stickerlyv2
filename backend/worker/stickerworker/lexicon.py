"""Lexical backstop for captions and transcribed image text.

The AI analysis and the caption judge are the primary safety signals; these short
lists only catch obvious cases deterministically (and work offline). Terms are
matched as whole tokens (with simple leetspeak/repeat folding); Devanagari stems
are matched as substrings because Hindi compounds them.

Masked words (owner, 23 Dec 2026; docs/research/masked-gaali-and-implied-humour.md): "chu***a" and "f#ck" are read as
the word they hide before the lists are used (`unmask`), so stars never make a slur, an explicit word or a gaali pass.
`mask_line` is the other direction: it writes the gaali in one of our own caption lines in the form the owner allows
(MC, BC, BSDK, MF, chu***a, f**k), or says why the line has none. `without_gaali` takes gaali out of names, tags and
descriptions. Pictures are never changed: a collected picture keeps the words printed on it.
"""
from __future__ import annotations

import re
import unicodedata
from collections.abc import Iterable
from dataclasses import dataclass
from functools import lru_cache

# Sexually explicit words (English + romanised Hindi). Always rejected.
_EXPLICIT = {
    "porn", "porno", "pornhub", "xxx", "nude", "nudes", "naked", "nangi", "nanga", "boobs", "boobies",
    "tits", "titties", "pussy", "dick", "dicks", "cock", "penis", "vagina", "blowjob", "handjob",
    "cumshot", "orgasm", "masturbate", "masturbation", "rape", "rapist", "chut", "choot", "lund",
    "lauda", "lawda", "lavda", "loda", "chudai", "chod", "chodna", "chodu", "bhosda", "bhosdi", "bhosadi",
    "mkc", "tmkc",  # short for a body-part phrase about a mother
}
_EXPLICIT_PHRASES = ("blow job", "hand job")
# "behen ke laude", spelled or starred. "laude" alone is left out ("cum laude"); "behen ke log" is not this.
_EXPLICIT_RE = re.compile(r"\b(?:behen|bhen|bahen|behan|behn)\s+ke\s+l(?:a[uvw]d|od|\*|[ao]\*)[a-z*]*")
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
    "gaandu", "gandu", "gand", "gaand", "lode", "lodey", "lawde", "lawdey", "lavde", "lavdey", "chode",
    "harami", "haramkhor", "kamina", "kamine", "jhaat", "jhatu", "lodu",
    "fuck", "fucking", "fck", "wtf", "shit", "bitch", "bastard", "asshole", "motherfucker",
}
# A word with one of these inside is the same gaali with an ending on it ("fucked", "chutiyapanti").
_GAALI_STEMS = ("madarch", "maderch", "madharch", "behench", "bhench", "bahench", "behanch", "bhosdik", "bhosadik",
                "bhosdiw", "bhosadiw", "chutiy", "fuck")
# MF is motherfucker, but also mutual funds ("MF sahi hai"): not a gaali next to one of these.
_MF_FUNDS = re.compile(r"\bmf\s+sahi\b|\b(?:sip|sips|funds?|mutual|nav|invest\w*|returns?|lumpsum|portfolio|elss|etf|"
                       r"husain|hussain|doom)\b")

# Slurs against caste, religion, region, gender or ethnicity. Always rejected.
_SLURS = {
    "chamar", "chamaar", "bhangi", "chuhra", "katua", "katwa", "kattua", "mulle", "sulla", "sulle",
    "jihadi", "chinki", "chinky", "madrasi", "randi", "hijda", "hijde", "nigger", "nigga",
    "faggot", "fag", "tranny", "retard", "retarded", "paki", "kike", "spic", "chink", "gook",
}
_SLUR_PHRASES = ("neech jaat", "neechi jaat")
_SLUR_DEVANAGARI = ("चमार", "भंगी", "कटुआ", "रंडी", "हिजड़ा", "हिजडा",
                    "निग्गा", "निगगा", "निग्गर", "निगगर")

# Everyday words that repeated-letter folding turns into a listed one: leave / left (chhod, chhut, chhoot), injury
# (chot), holidays (chhuttiyan), sure (pakki), put to sleep (sula), a mule. Only these spellings, as whole words:
# "chod", "choot", "chutiyon" and "behen chhod" count as before (25 Dec 2026: "chhod de yaar" was refused as explicit).
_HARMLESS = re.compile(r"chh(?:od(?:na|u|e)?|oot|ut)|chot|ch+utt+iy(?:a+n|on)|pakki|sula|mule")

_LEET = str.maketrans({"0": "o", "1": "i", "3": "e", "4": "a", "5": "s", "7": "t", "@": "a", "$": "s", "©": "c"})
_TOKEN = re.compile(r"[a-z0-9@$©]+")


def _collapse(token: str) -> str:
    return re.sub(r"(.)\1+", r"\1", token)


def _folded(words: set[str]) -> frozenset[str]:
    # A fold under three letters is no word: "xxx" folded to "x" made "5 x 3" explicit (found 23 Dec 2026).
    return frozenset(words | {c for c in map(_collapse, words) if len(c) >= 3})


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


# ------------------------------------------------------------------ the forms the owner allows
SHORT, MASK, PLAIN, NEVER = "short", "mask", "plain", "never"
GAALI_MODES = ("off", "short", "masked")  # settings.publish_policy.gaali_captions

# How each gaali is written in our own captions: the research note's word table, "Write as". NEVER: a body-part word,
# or one that attacks women ("bitch"), so a line that has it is dropped. The first word of a family is its spelling
# for a full mask.
_FAMILIES: tuple[tuple[str, str, tuple[str, ...]], ...] = (
    (SHORT, "MC", ("madarchod", "maderchod", "madarchood", "madharchod", "maadarchod", "madarchot", "madarchodd",
                   "mc", "मादरचोद")),
    (SHORT, "BC", ("behenchod", "bhenchod", "behanchod", "benchod", "bahenchod", "behnchod", "bhainchod", "bhenchodd",
                   "behencho", "bhencho", "bc", "बहनचोद", "बहिनचोद", "बेहनचोद", "भैनचोद")),
    (SHORT, "BSDK", ("bhosdike", "bhosadike", "bhosdika", "bhosadika", "bsdk", "भोसड़ीके", "भोसडीके")),
    (SHORT, "BSDK wale", ("bhosdiwale", "bhosadiwale", "भोसड़ीवाले", "भोसडीवाले")),
    (SHORT, "MF", ("motherfucker", "mf")),
    *((MASK, "", (word,)) for word in ("chutiya", "chutia", "chutya", "chutiye", "chutiyo", "chutiyapa", "gandu",
                                       "gaandu", "fucking", "bastard", "asshole")),
    (MASK, "", ("fuck", "fck")),
    (PLAIN, "WTF", ("wtf",)),
    *((PLAIN, "", (word,)) for word in ("harami", "haramkhor", "kamina", "kamine", "shit")),
    *((NEVER, "", (word,)) for word in ("bkl", "jhaat", "jhatu", "lodu", "bitch", "gaand", "gand")),
)
_PAIRS = tuple(tuple(phrase.split()) for phrase in _GAALI_PHRASES)
# A gaali with one of these in the line is a joke about a woman, a relative or a group of people.
_TARGETS = frozenset(unicodedata.normalize("NFC", word) for word in (
    "maa", "maan", "mummy", "mom", "mother", "amma", "ammi", "behen", "bahen", "bhen", "behan", "behna", "sister",
    "sis", "didi", "bhabhi", "biwi", "wife", "gf", "girlfriend", "bandi", "ladki", "ladkiyan", "ladkiyon", "aurat",
    "aurate", "auraton", "aunty", "auntie", "saas", "beti", "girl", "girls", "woman", "women", "lady", "ladies",
    "female", "females", "hindu", "hindus", "muslim", "muslims", "musalman", "sikh", "sikhs", "sardar", "christian",
    "christians", "isai", "jain", "jains", "dalit", "dalits", "brahmin", "brahmins", "baniya", "bihari", "biharis",
    "punjabi", "punjabis", "gujarati", "gujju", "marathi", "bengali", "bengalis", "tamil", "mallu", "nepali",
    "kashmiri", "pakistani", "pakistanis", "chinese", "gay", "gays", "lesbian", "trans", "माँ", "मां", "मम्मी", "बहन",
    "दीदी", "भाभी", "बीवी", "लड़की", "लड़कियां", "औरत", "औरतें"))

# One akshara: a consonant (with nukta, and any consonants joined to it) or a vowel, with its signs.
_CONSONANT = "[\u0915-\u0939\u0958-\u095f\u0978-\u097f]\u093c?"
_AKSHARA = re.compile(rf"(?:{_CONSONANT}(?:\u094d[\u200c\u200d]?{_CONSONANT})*|"
                      r"[\u0904-\u0914\u0960\u0961\u0972-\u0977])"
                      r"[\u0900-\u0903\u093a\u093b\u093e-\u094f\u0955-\u0957\u0962\u0963]*|.", re.DOTALL)


def aksharas(word: str) -> list[str]:
    return _AKSHARA.findall(unicodedata.normalize("NFC", word))


def mask_word(word: str) -> str:
    """The word with its middle starred: the first letter (three for the chutiya family) and the last one stay, one
    star for each hidden letter. Devanagari is split by akshara, never by code point."""
    joined = "".join(word.split())
    units = aksharas(joined) if _DEVANAGARI.search(joined) else list(joined)
    keep = 3 if joined.lower().startswith("chu") else 1
    return "".join([*units[:keep], "*" * max(0, len(units) - keep - 1), units[-1]]) if len(units) > keep else joined


_DEVANAGARI = re.compile(r"[\u0900-\u097f]")
_FORMS: dict[str, tuple[str, str]] = {}  # spelling -> (how it is written, the form)
_MASKS: dict[str, str] = {}  # a mask people know -> the word it hides
for _how, _form, _words in _FAMILIES:
    for _word in _nfc(_words):
        _FORMS[_word] = (_how, _form or (mask_word(_words[0]) if _how == MASK else _word))
        if _how != PLAIN and (len(_word) > 4 or _word == "fuck"):
            _MASKS.setdefault(mask_word(_word), _word)
_MASKS.update({"m**********r": "motherfucker", "b*****d": "bastard"})  # "benchod" has seven letters too
# Common shapes the length rule alone would miss or read wrongly, then the research note's "Stars never to output":
# those are read as the slur or the explicit word they can stand for.
_MASKS.update({
    "f***": "fuck", "fuc*": "fuck", "f*ing": "fucking", "f**kin": "fuck", "s***": "shit", "s**t": "shit",
    "shi*": "shit", "b****": "bitch", "s*x": "sex", "f*g": "fag",
    "r***i": "randi", "bh***i": "bhangi", "bh***": "bhangi", "ch***r": "chamar", "k***a": "katua", "m***e": "mulle",
    "n****r": "nigger", "r*****d": "retard", "l**d": "lund", "l***a": "lauda", "ch*t": "chut", "ch**": "chut",
    "chu*": "chut", "c***": "chut", "c**k": "cock", "d**k": "dick"})

# ------------------------------------------------------------------ reading masks
_STARS = dict.fromkeys(map(ord, "＊∗⁎﹡٭✱✲✳•●∙·■█"), "*")
_CENSOR = "*#@$%&!._-"
_CHUNK = re.compile(r"[A-Za-z0-9©*#@$%&!._\-]+|"
                    r"[\u0900-\u097f\u200c\u200d*]*[\u0900-\u097f][\u0900-\u097f\u200c\u200d*]*")
_EMAIL = re.compile(r"[^@]+@[a-z0-9-]+(?:\.[a-z0-9-]+)*\.[a-z]{2,}[.!]*")
_SPLIT = re.compile(r"[^._\-!%&]+")
_VOWELS = "aeiou"
_LEET_LETTERS = {chr(k): v for k, v in _LEET.items()}  # type: ignore[arg-type]
_READ_WORDS: tuple[tuple[str, ...], ...] = (tuple(sorted(_SLURS)), tuple(sorted(_EXPLICIT)),
                                             tuple(sorted(_SUGGESTIVE)))
_READ_GAALI = tuple(sorted((_GAALI | _PROFANITY) - {"mc", "bc", "bsdk", "bkl"}))
_LONG_GAALI = tuple(sorted(w for w in _GAALI | _PROFANITY if len(w) >= 7 or w.startswith("chuti")))
_READ_DEVANAGARI = _nfc(("चमार", "भंगी", "कटुआ", "रंडी", "हिजड़ा", "हिजडा", "निग्गा", "निग्गर", "चूत", "चूतिया", "चूतिये", "लंड",
                         "लौड़ा", "लौडा", "भोसड़ा", "भोसडा", "भोसड़ी", "भोसडी", "नंगी", "बलात्कार", "सेक्स", "ठरकी"))
_READ_GAALI_DEVANAGARI = tuple(stem for stem in _GAALI_DEVANAGARI if " " not in stem)


@dataclass(frozen=True)
class Span:
    start: int
    end: int
    words: tuple[str, ...]  # the word the text hides or spells; more than one when a mask fits several


def _pattern(core: str) -> tuple[str, int, int, bool] | None:
    """A masked word as (regex, visible letters, starred letters, starred only softly), or None when it is no mask.
    A star, or a run of two or more censor signs, hides any letters; a single `#`, `@`, `$`, `%`, `!`, `_`, `-` or `.`
    between letters only a vowel ("f#ck", "ch.tiya"), which keeps "ran.I" and "co-ed" out."""
    parts: list[str] = []
    visible = hidden = 0
    soft = True
    for run in re.findall(rf"[{re.escape(_CENSOR)}]+|[a-z0-9©]", core):
        if run[0] not in _CENSOR:
            visible += run.isalpha()  # a digit may stand for a letter, but "5*x" is maths
            parts.append(re.escape(_LEET_LETTERS.get(run, run)))
        elif "*" in run or (len(run) > 1 and "." not in run and parts):
            soft = False
            hidden += len(run)
            parts.append("[a-z]" * len(run))
        elif len(run) == 1:
            hidden += 1
            parts.append(f"[{_VOWELS}{_LEET_LETTERS.get(run, '')}]")
        else:
            return None
    return ("".join(parts), visible, hidden, soft) if hidden else None


@lru_cache(maxsize=4096)
def _read_latin(core: str) -> tuple[str, ...]:
    """The words a Latin token may hide, or () when it is no mask we know."""
    if core in _MASKS:
        return (_MASKS[core],)
    if re.fullmatch(r"[a-z](?:([*._\-#])[a-z])(?:\1[a-z])*", core):  # "f.u.c.k" is spelled out; "M*A*S*H" is nothing
        joined = core[::2]
        if len(joined) >= 4 and (joined in _WORDS or any(stem in joined for stem in _GAALI_STEMS)):
            return (joined,)
        if len(joined) == 2:  # "x*x", "a.m", "e-m"
            return ()
    found = _pattern(core)
    if found is None:
        return ()
    regex, visible, hidden, soft = found
    if not re.search(r"[a-z]", core) or visible < (3 if soft else 2) or core[0] == "*":
        return ()
    if soft and core[-1] in _CENSOR:
        return ()
    if re.search(r"[^*]\*$", core) and hidden == 1 and visible < 4:  # a footnote star: "Pak*"
        return ()
    match = re.compile(regex).fullmatch
    # A slur or an explicit word is compared by exact length and visible letters, before the looser gaali reading.
    words = tuple(next(w for w in group if match(w)) for group in _READ_WORDS if any(match(w) for w in group))
    gaali = next((w for w in _READ_GAALI if match(w)), None)
    if gaali is None and not words and not soft:
        # People don't count stars. A long gaali is still read when the number is off by up to two.
        ends = core[-1] != "*"
        if (ends and (visible >= 3 or hidden >= 5)) or visible >= 5:
            loose = re.compile(re.sub(r"(?:\[a-z\]){2,}", "[a-z]+", regex)).fullmatch
            gaali = next((w for w in _LONG_GAALI if abs(len(w) - len(core)) <= 2 and loose(w)), None)
    return (*words, gaali) if gaali else words


_WORDS = frozenset(_EXPLICIT | _GAALI | _SUGGESTIVE | _PROFANITY | _SLURS)


def _akshara_match(units: list[str], word: str) -> bool:
    target = aksharas(word)
    return len(units) == len(target) and all(u in ("*", t) for u, t in zip(units, target, strict=True))


@lru_cache(maxsize=2048)
def _read_devanagari(core: str) -> tuple[str, ...]:
    if core in _MASKS:
        return (_MASKS[core],)
    units = aksharas(core)
    shown = [u for u in units if u != "*"]
    ends = units[0] != "*" and units[-1] != "*"
    if len(shown) == len(units) or units[0] == "*" or not (ends or len(shown) >= 2):
        return ()
    points = re.compile("".join("." if c == "*" else re.escape(c) for c in core)).fullmatch  # "ल*ड": a star per sign
    for group in (_READ_DEVANAGARI, _READ_GAALI_DEVANAGARI):
        found = next((w for w in group if _akshara_match(units, w) or (ends and points(w))), None)
        if found:
            return (found,)
    if "**" in core and (ends or len(shown) >= 3):  # the number of stars is off
        loose = re.compile(re.sub(r"(?:\\\*|\*)+", ".+", re.escape(core))).fullmatch
        found = next((w for w in _READ_GAALI_DEVANAGARI if abs(len(aksharas(w)) - len(units)) <= 2 and loose(w)), None)
        if found:
            return (found,)
    return ()


def _core(chunk: str, opened: str = "") -> tuple[int, int]:
    """Where the word inside a chunk is: without punctuation around it and without *bold* stars. `opened`: the stars
    that opened a bold phrase some words earlier and may close here ("**kya baat**")."""
    start, end = 0, len(chunk)
    while start < end and chunk[start] in "#@$%&!._-":
        start += 1
    while end > start and chunk[end - 1] in "#@%&!._-":
        end -= 1
    if chunk[start:end].startswith("*"):
        while start < end and chunk[start] in "*_":
            start += 1
        while end > start and chunk[end - 1] in "*_":
            end -= 1
    elif opened and re.search(r"\*+$", chunk[start:end]) and chunk[start:end].endswith(opened):
        end = start + len(chunk[start:end].rstrip("*"))
    return start, end


def _pair_reading(first: str, second: str) -> str:
    """"m***r ch*d", "madar c***": a two-word gaali with a star in it, or ""."""
    if "*" not in first + second or not re.search(r"[a-z]", first) or not re.search(r"[a-z]", second):
        return ""
    one, two = (_pattern(w) or (re.escape(w), len(w), 0, False) for w in (first, second))
    if one[1] < 2 or first[0] == "*" or second[0] == "*":
        return ""
    return next((f"{a} {b}" for a, b in _PAIRS if re.fullmatch(one[0], a) and re.fullmatch(two[0], b)), "")


def _masks(text: str) -> tuple[list[Span], list[str]]:
    """The masked words in an NFC text, and the starred words nobody could read. Starred characters keep their
    positions, so the spans fit the text as given."""
    starred = text.translate(_STARS)
    if not any(sign in starred for sign in _CENSOR):
        return [], []
    spans: list[Span] = []
    unread: list[str] = []
    last: tuple[int, int, str] | None = None
    opened = ""
    for match in _CHUNK.finditer(starred):
        chunk = match.group().lower()
        if len(chunk) != match.end() - match.start():
            continue
        a, b = _core(chunk, opened)
        core, start = chunk[a:b], match.start() + a
        bold = re.match(r"\*+", chunk)
        opened = "" if "*" in chunk[b:] else bold.group() if bold else opened
        previous, last = last, (start, match.start() + b, core)
        if not core or _EMAIL.fullmatch(chunk):
            continue
        if previous is not None and starred[previous[1]:start].isspace():
            pair = _pair_reading(previous[2], core)
            if pair:
                if spans and spans[-1].start >= previous[0]:
                    spans.pop()
                if unread and unread[-1] == previous[2]:
                    unread.pop()
                spans.append(Span(previous[0], start + len(core), (pair,)))
                last = None
                continue
        if _DEVANAGARI.search(core):
            words = _read_devanagari(core) if "*" in core else ()
            if words:
                spans.append(Span(start, start + len(core), words))
            elif "*" in core.strip("*"):
                unread.append(core)
            continue
        if not any(sign in core for sign in _CENSOR):
            continue
        words = _read_latin(core)
        if words:
            spans.append(Span(start, start + len(core), words))
            continue
        for piece in _SPLIT.finditer(core):
            pa, pb = _core(piece.group())
            inner = piece.group()[pa:pb]
            words = _read_latin(inner) if inner != core and any(sign in inner for sign in _CENSOR) else ()
            if words:
                spans.append(Span(start + piece.start() + pa, start + piece.start() + pb, words))
            elif re.search(r"[a-z]\*+[a-z]|[a-z]\*\*", inner) and not re.fullmatch(r"[a-z](?:\*[a-z])+", inner):
                unread.append(inner)
    return spans, unread


def _replaced(text: str, spans: list[Span], write: list[str]) -> str:
    out, at = [], 0
    for span, new in zip(spans, write, strict=True):
        out += [text[at:span.start], new]
        at = span.end
    return "".join([*out, text[at:]])


def unmask(text: str) -> str:
    """The text with every masked word we can read spelled out ("chu***a" as "chutiya"), for the word lists only."""
    text = unicodedata.normalize("NFC", text or "")
    spans, _ = _masks(text)
    return _replaced(text, spans, [f" {' '.join(s.words)} " for s in spans]) if spans else text


# ------------------------------------------------------------------ flags
def _spellings(word: str) -> set[str]:
    plain = word.translate(_LEET)
    return {word, plain, _collapse(word), _collapse(plain)}


def _without_gaali_phrases(raw: list[str]) -> tuple[list[str], bool]:
    """The tokens without any two-word gaali ("madar chod"), and whether there was one. Leetspeak and repeated
    letters are folded for the comparison ("behen ch0dd")."""
    kept: list[str] = []
    found = False
    i = 0
    while i < len(raw):
        if i + 1 < len(raw) and _is_pair(raw[i], raw[i + 1]):
            found = True
            i += 2
            continue
        kept.append(raw[i])
        i += 1
    return kept, found


def _is_pair(first: str, second: str) -> bool:
    plain = f"{first.translate(_LEET)} {second.translate(_LEET)}"
    folded = f"{_collapse(first.translate(_LEET))} {_collapse(second.translate(_LEET))}"
    return plain in _GAALI_PHRASES or folded in _GAALI_PHRASES


def lexical_flags(text: str) -> frozenset[str]:
    """Return a subset of {"explicit", "suggestive", "profanity", "slur"}. Strong gaali counts as profanity, and a
    masked word counts as the word it hides."""
    if not text:
        return frozenset()
    text = unmask(text)
    lowered = text.lower()
    raw, gaali = _without_gaali_phrases(_TOKEN.findall(lowered))
    raw = [w for w in raw if not _HARMLESS.fullmatch(w)]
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
            or any(re.fullmatch(r"x{3,}", w) for w in raw) or _EXPLICIT_RE.search(lowered) \
            or any(stem in rest for stem in _EXPLICIT_DEVANAGARI):
        flags.add("explicit")
    if gaali or words & GAALI or any(stem in w for w in words for stem in _GAALI_STEMS):
        flags.add("profanity")
    if words & SUGGESTIVE or "18+" in lowered or any(f" {p} " in joined for p in _SUGGESTIVE_PHRASES) \
            or any(stem in text for stem in _SUGGESTIVE_DEVANAGARI):
        flags.add("suggestive")
    if words & PROFANITY or ("mf" in words and not _MF_FUNDS.search(lowered)):
        flags.add("profanity")
    if words & SLURS or any(f" {p} " in joined for p in _SLUR_PHRASES) \
            or any(stem in text for stem in _SLUR_DEVANAGARI):
        flags.add("slur")
    return frozenset(flags)


# ------------------------------------------------------------------ gaali in our own words
_LETTERS = re.compile(r"[A-Za-z0-9@$©]+|[\u0900-\u097f\u200c\u200d]+")


def _gaali_word(token: str) -> str:
    """The listed spelling of a gaali token, the token itself for one with an ending ("fucked"), or ""."""
    if _HARMLESS.fullmatch(token.lower()):
        return ""
    spellings = _spellings(token.lower())
    found = next((w for w in (token.lower(), *sorted(spellings)) if w in _FORMS), "")
    if not found:
        folded = {_collapse(w): w for w in _FORMS if w.isascii()}
        found = next((folded[w] for w in sorted(spellings) if w in folded), "")
    if found:
        return found
    if any(stem in w for w in spellings for stem in _GAALI_STEMS) or spellings & (GAALI | PROFANITY):
        return token.lower()
    return ""


def _spelled(text: str) -> list[Span]:
    """Every gaali spelled out in an NFC text, with its position."""
    spans: list[Span] = []
    tokens = list(_LETTERS.finditer(text))
    funds = _MF_FUNDS.search(text.lower())
    skip = False
    for i, match in enumerate(tokens):
        if skip:
            skip = False
            continue
        token = match.group()
        after = tokens[i + 1] if i + 1 < len(tokens) and text[match.end():tokens[i + 1].start()].isspace() else None
        if _DEVANAGARI.search(token):
            pair = f"{token} {after.group()}" if after is not None else ""
            whole = next((s for s in _GAALI_DEVANAGARI if s in token), None)
            if whole is None and pair and any(" " in s and s in pair for s in _GAALI_DEVANAGARI):
                spans.append(Span(match.start(), after.end(), (pair.replace(" ", ""),)))  # type: ignore[union-attr]
                skip = True
            elif whole is not None:
                spans.append(Span(match.start(), match.end(), (whole,)))
            continue
        if after is not None and _is_pair(token.lower(), after.group().lower()):
            joined = _collapse(f"{token}{after.group()}".lower().translate(_LEET))
            spans.append(Span(match.start(), after.end(), (joined,)))
            skip = True
            continue
        word = _gaali_word(token)
        if word and not (word == "mf" and funds):
            spans.append(Span(match.start(), match.end(), (word,)))
    return spans


def spelled_gaali(text: str) -> bool:
    """A strong gaali is written out in full: "madarchod", "chutiya", "fuck". MC, "chu***a" and the mild words that
    stay plain ("kamina", "WTF") are not. A caption of ours never has one."""
    text = unicodedata.normalize("NFC", text or "").replace("/", " ")
    return any(_FORMS.get(span.words[0], (NEVER, ""))[0] in (MASK, NEVER)
               or span.words[0] not in ("mc", "bc", "bsdk", "mf") and _FORMS[span.words[0]][0] == SHORT
               for span in _spelled(" ".join(text.split())))


def without_gaali(text: str) -> str:
    """The text without any gaali, spelled, masked or short, for a name, tag, description or search text. "" when
    nothing else is left. A text without gaali comes back as it is."""
    clean = unicodedata.normalize("NFC", text or "")
    spans, _ = _masks(clean)
    kept = _replaced(clean, spans, [" "] * len(spans))
    spelled = _spelled(kept)
    if not spans and not spelled:
        return text or ""
    kept = _replaced(kept, spelled, [" "] * len(spelled))
    kept = re.sub(r"\s+([,.!?;:])", r"\1", " ".join(kept.split()))
    kept = re.sub(r"[,;:]\s*(?=[,;:.!?])", "", kept).strip(" ,;:-/")
    return kept if re.search(r"[^\W_]", kept) else ""


def public_words(words: Iterable[str], limit: int | None = None) -> list[str]:
    """Tags and search words as the public may read them: no gaali, and no word that is explicit or a slur by itself."""
    kept = (without_gaali(w).strip() for w in words if isinstance(w, str))
    return list(dict.fromkeys(w for w in kept if w and not lexical_flags(w) & {"explicit", "slur"}))[:limit]


@dataclass(frozen=True)
class MaskedLine:
    text: str
    gaali: int = 0  # how many gaali the line has, mild ones included
    problem: str = ""  # why the line may not be used


def _like(source: str, form: str) -> str:
    """`form` in the letter case of the word it stands for."""
    if not form.islower() or not source[:1].isupper():
        return form
    letters = [c for c in source if c.isalpha()]
    return form.upper() if len(letters) > 1 and all(c.isupper() for c in letters) else form[0].upper() + form[1:]


def mask_line(text: str, mode: str = "masked") -> MaskedLine:
    """One of our own lines with its gaali in the allowed form, whatever the model wrote: "Bhosdike, ruk" as
    "BSDK, ruk", "Chutiya system" as "Chu***a system". `mode` (GAALI_MODES): "short" keeps no starred word, "off" no
    gaali at all. `problem` is set when the line cannot be used: an explicit word or a slur (stars do not help), a
    word that is never written, a star nobody can read, or two gaali."""
    text = unicodedata.normalize("NFC", text or "")
    text = re.sub(r"\b([mMbB])\.\s?[cC]\b\.?", lambda m: f"{m.group(1).upper()}C", text)  # "M.C."
    if lexical_flags(text) & {"explicit", "slur"}:
        return MaskedLine(text, problem="explicit_or_slur")
    masks, unread = _masks(text)
    if unread:
        return MaskedLine(text, problem="unreadable_mask")
    if any(not _gaali_word(w.replace(" ", "")) for s in masks for w in s.words):
        return MaskedLine(text, problem="masked_word")  # "s*x": nothing but a gaali may carry stars
    text = _replaced(text, masks, [_like(text[s.start:s.end], s.words[0]) for s in masks])
    spans = _spelled(text)
    if not spans:
        return MaskedLine(text)
    if mode not in ("short", "masked"):
        return MaskedLine(text, len(spans), "gaali_off")
    write: list[str] = []
    for span in spans:
        how, form = _FORMS.get(_gaali_word(span.words[0]), (NEVER, ""))
        if how == NEVER:
            return MaskedLine(text, len(spans), "word_never_written")
        if how == MASK and mode == "short":
            return MaskedLine(text, len(spans), "only_short_forms")
        source = text[span.start:span.end]
        write.append(source if how == PLAIN and form.islower() else _like(source, form))
    done = _replaced(text, spans, write)
    if len(spans) > 1:
        return MaskedLine(done, len(spans), "more_than_one_gaali")
    return MaskedLine(done, 1)


def aims_at_people(text: str) -> bool:
    """The line names a woman, a relative or a group of people: never the subject of a gaali."""
    words = _LETTERS.findall(unicodedata.normalize("NFC", text or "").lower())
    return any(word in _TARGETS for word in words)
