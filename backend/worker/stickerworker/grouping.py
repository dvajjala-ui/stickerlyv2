"""Deterministic, CPU-cheap theme/reaction grouping for pack composition.

The composer used to fill a series per (category, kind, rating), so every pack was an
interchangeable "Meme Mania" look-alike. This module instead derives a coherent
*theme / reaction intent* for each sticker from signals it already carries — tags,
caption, category, description, and (when the source row is joined) its mood — and
groups by that. A pack becomes a set with a shared situation or mood
("Office Ke Dukh", "Chai Pe Charcha", "Cricket Josh") instead of a whole category.

Rules here are transparent keyword/intent buckets: no ML, no network, fully offline
and unit-testable. `embedding_group()` is the seam where CLIP (or any embedding)
can later refine or replace the keyword buckets without touching the composer:
`group_key()` consults it first and falls back to the keyword rule.

Two short, fixed lists (9 Dec 2026): situations (`BUCKETS`: office, chai, cricket, ...) and, for a sticker that
names no situation, feelings (`FEELINGS`: shocked, confused, unimpressed, ...). The analysis' moods are free words
("smug", "mildly annoyed", "disbelieving"); filing packs under them made one pack per word, so 65 stickers sat in
48 packs and none reached 12. The feeling list folds those words into a few reactions people actually send.
"""
from __future__ import annotations

from collections.abc import Mapping, Sequence
from dataclasses import dataclass

from .textutil import tokens

MappingRow = Mapping[str, object]


@dataclass(frozen=True)
class Bucket:
    """A theme/reaction bucket. `keywords` are single tokens; `phrases` match as substrings.

    `keywords` is an *ordered* tuple so the intent signature derived from it is deterministic.
    """

    id: str
    title: str
    description: str
    keywords: tuple[str, ...] = ()
    phrases: tuple[str, ...] = ()


# Order matters: on a tie in match count, the earlier bucket wins. Situations only; attitudes are FEELINGS.
BUCKETS: tuple[Bucket, ...] = (
    Bucket("office", "Office Ke Dukh", "Boss, deadline aur Monday ki kahani",
           ("office", "kaam", "work", "deadline", "meeting", "colleague",
            "monday", "hr", "manager", "client", "appraisal", "overtime"),
           ("work from home", "office ke dukh")),
    Bucket("chai", "Chai Pe Charcha", "Chai, gossip aur timepass ka full maza",
           ("chai", "tea", "coffee", "gossip", "adda", "charcha", "tapri", "cutting", "nashta", "breakfast"),
           ("chai pe charcha", "chai sutta")),
    Bucket("cricket", "Cricket Josh", "Match, chauka-chhakka aur pura josh",
           ("cricket", "match", "ipl", "six", "chauka", "chhakka", "wicket", "bowler", "batsman", "stadium"),
           ("world cup", "team india", "last ball")),
    Bucket("relationship", "Pyaar Aur Lafde", "Crush, breakup aur rishton ke scene",
           ("love", "pyaar", "crush", "breakup", "girlfriend", "boyfriend", "shaadi", "rishta",
            "single", "valentine", "dil", "ex", "propose", "romantic", "flirty", "flirting", "blushing"),
           ("ex girlfriend", "dil toot")),
    Bucket("festival", "Tyohaar Vibes", "Festival, chhutti aur celebration mood",
           ("festival", "diwali", "holi", "eid", "rakhi", "navratri", "pongal", "christmas",
            "celebration", "tyohaar", "chhutti", "holiday"),
           ("new year", "happy diwali")),
    Bucket("foodie", "Foodie Feelings", "Khaana, bhookh aur cheat-day feels",
           ("food", "khana", "khaana", "bhookh", "hungry", "biryani", "pizza", "samosa",
            "maggi", "foodie", "swaad", "chatpata"),
           ("cheat day", "late night craving")),
    Bucket("money", "Paisa Hi Paisa", "Salary, kharcha aur jeb khaali",
           ("money", "paisa", "salary", "kharcha", "loan", "emi", "broke", "amir", "garib", "budget", "sale"),
           ("month end", "pay day")),
    Bucket("study", "Exam Ki Tension", "Exam, padhai aur result ka dar",
           ("exam", "study", "padhai", "result", "marks", "college", "school", "homework",
            "syllabus", "viva", "backlog", "assignment"),
           ("last minute", "night before exam")),
    Bucket("fitness", "Gym Ka Junoon", "Gym, diet aur workout ke scene",
           ("gym", "fitness", "workout", "protein", "diet", "exercise", "muscles", "bodybuilding", "gains",
            "cardio"),
           ("leg day", "gym bro")),
    Bucket("wholesome", "Dil Se Dil Tak", "Wholesome, cute aur feel-good moments",
           ("wholesome", "cute", "hug", "support", "proud", "blessing", "sweet", "aww", "apna", "dost",
            "adorable", "loving", "affectionate", "heartwarming", "grateful", "innocent"),
           ("love you", "feel good", "best friend")),
    Bucket("sleepy", "Neend Gang", "Neend, aalas aur weekend ke feels",
           ("sleep", "neend", "tired", "thaka", "sunday", "weekend", "aalas", "lazy", "nap", "sona",
            "sleepy", "exhausted", "drowsy", "yawning"),
           ("so jao", "monday morning")),
)

# Feelings, for a sticker that names no situation above: the reactions people send, in a few groups. The words are
# the analysis' mood words and the plain words people tag them with. A situation always wins over a feeling.
FEELINGS: tuple[Bucket, ...] = (
    Bucket("shocked", "Shock Laga", "Kya! Sach mein? Wale reactions",
           ("shocked", "surprised", "shock", "surprise", "stunned", "disbelief", "disbelieving", "speechless",
            "astonished", "amazed", "panic", "panicked", "scared", "horrified", "alarmed", "startled", "omg",
            "unbelievable", "afraid", "terrified", "nervous")),
    Bucket("savage", "Savage Replies", "Seedhi baat, bina bakwaas ke",
           ("savage", "roast", "taana", "sarcasm", "insult", "attitude", "aukaat", "burn", "bakwas", "ghamand",
            "sarcastic", "smug", "sassy", "cocky", "smirk", "smirking", "scheming", "sly", "mischievous",
            "confident", "arrogant", "swag", "boastful"),
           ("reh gaya", "seedhi baat")),
    Bucket("confused", "Kuch Samajh Nahi Aaya", "Confused, awkward aur lost moments",
           ("confused", "puzzled", "perplexed", "bewildered", "awkward", "clueless", "unsure", "doubtful",
            "skeptical", "questioning", "embarrassed")),
    Bucket("unimpressed", "Bas Kar Bhai", "Unimpressed, bored aur judging wale replies",
           ("unimpressed", "deadpan", "dismissive", "bored", "annoyed", "irritated", "judging", "judgmental",
            "judgemental", "disgusted", "cringe", "eyeroll", "rejecting", "unamused", "indifferent", "suspicious")),
    Bucket("chaos", "Full Pagalpan", "Chaos, absurd aur bina sense ke moments",
           ("chaotic", "chaos", "absurd", "crazy", "unhinged", "silly", "goofy", "weird", "bizarre", "manic",
            "hyper", "nonsense", "pagal", "dramatic")),
    Bucket("sad", "Rona Aa Gaya", "Dukh, aansu aur emotional moments",
           ("sad", "crying", "cry", "emotional", "heartbroken", "depressed", "upset", "hurt", "disappointed",
            "betrayed", "tears", "rona", "lonely", "melancholy", "regret")),
    Bucket("angry", "Gussa Mat Dilao", "Gussa, irritation aur rage wale replies",
           ("angry", "furious", "rage", "frustrated", "gussa", "fuming", "aggressive", "threatening", "violent",
            "slap", "thappad")),
    Bucket("happy", "Khushi Ke Pal", "Khushi, josh aur jashn ke pal",
           ("happy", "joyful", "excited", "celebrating", "cheerful", "laughing", "delighted", "ecstatic",
            "clapping", "dancing", "yay", "victorious", "triumphant")),
    Bucket("gyaan", "Gyaan Ki Baatein", "Serious face, deep thoughts aur free ki salah",
           ("wise", "philosophical", "thoughtful", "serious", "stoic", "calm", "composed", "contemplative", "gyaan",
            "advice", "motivational", "motivation", "inspirational", "knowing", "focused", "determined")),
    Bucket("nostalgia", "Purani Yaadein", "Bachpan, 90s aur throwback wale moments",
           ("nostalgic", "nostalgia", "retro", "throwback", "childhood", "bachpan", "90s", "vintage")),
)

BUCKET_BY_ID: dict[str, Bucket] = {b.id: b for b in (*BUCKETS, *FEELINGS)}
# Theme titles the deterministic namer can reuse (see naming.fallback_pack_name).
BUCKET_TITLES: dict[str, tuple[str, str]] = {b.id: (b.title, b.description) for b in (*BUCKETS, *FEELINGS)}


def _bag(row: MappingRow, mood: Sequence[str] = ()) -> tuple[frozenset[str], str]:
    """Return the token set and a joined lower-case string used for phrase matching."""
    tags = row.get("tags") or ()
    parts: list[str] = []
    # The analysis' topic ("monday office", "exam result") names the situation as well as the tags do.
    for value in (row.get("caption"), row.get("description"), row.get("topic")):
        if isinstance(value, str):
            parts.append(value)
    text_tokens: set[str] = set()
    for part in parts:
        text_tokens.update(tokens(part))
    joined_bits: list[str] = [str(t).lower() for t in tags if t]
    joined_bits.extend(str(m).lower() for m in mood if m)
    joined_bits.extend(parts)
    for bit in tags:
        text_tokens.update(tokens(str(bit)))
    for bit in mood:
        text_tokens.update(tokens(str(bit)))
    return frozenset(text_tokens), " " + " ".join(joined_bits).lower() + " "


def _matched(bucket: Bucket, bag: frozenset[str], joined: str) -> tuple[str, ...]:
    """Keywords/phrases of a bucket present in the sticker, in the bucket's declared order."""
    hits = [kw for kw in bucket.keywords if kw in bag]
    hits.extend(ph for ph in bucket.phrases if ph in joined)
    return tuple(hits)


TOPIC_PREFIX = "topic:"


def topic_key(row: MappingRow) -> str | None:
    """The specific situation/occasion this sticker is for (analyze's `topic`, slugged), or None.

    This is the owner's "topic-specific, not generic" signal (owner decision 2026-12-03). A sticker that
    carries a topic groups by it first, so a pack is "Monday Office" rather than a broad "Office Ke Dukh".
    """
    topic = row.get("topic")
    if not isinstance(topic, str):
        return None
    slug = "-".join(tokens(topic))
    return TOPIC_PREFIX + slug if slug else None


def is_specific_group(key: str) -> bool:
    """True when a group key is a real topic or reaction/theme bucket, not a bare category fallback.

    The composer only builds a series pack from a specific group (owner decision 2026-12-03: topic-specific
    packs, not generic category bundles). Stickers that fall back to their category stay unpacked singles
    until they earn a topic or a reaction bucket.
    """
    return key.startswith(TOPIC_PREFIX) or key in BUCKET_BY_ID


def keyword_bucket(row: MappingRow, mood: Sequence[str] = ()) -> Bucket | None:
    """The best-matching situation bucket, else the best-matching feeling, else None. Deterministic: most hits
    wins, ties on declaration order."""
    bag, joined = _bag(row, mood)
    for buckets in (BUCKETS, FEELINGS):
        best: Bucket | None = None
        best_score = 0
        for bucket in buckets:
            score = len(_matched(bucket, bag, joined))
            if score > best_score:
                best, best_score = bucket, score
        if best is not None:
            return best
    return None


def embedding_group(row: MappingRow, mood: Sequence[str] = ()) -> str | None:
    """Seam for a future CLIP/embedding clusterer. Returns a bucket id, or None to fall back.

    Keep this pure and CPU-cheap, or guard a heavier implementation behind a setting so the
    default compose run stays offline and fast.
    """
    return None


def group_key(row: MappingRow, mood: Sequence[str] = ()) -> str:
    """The grouping id for a sticker: its specific topic first, then a reaction/theme bucket, then category.

    Topic-first (owner decision 2026-12-03) makes packs situation-specific. When a sticker has no topic the
    keyword buckets keep the older behaviour, and the category is the final fallback, so old pack ids/series
    stay backward-compatible.
    """
    hinted = embedding_group(row, mood)
    if hinted and hinted in BUCKET_BY_ID:
        return hinted
    topic = topic_key(row)
    if topic is not None:
        return topic
    bucket = keyword_bucket(row, mood)
    if bucket is not None:
        return bucket.id
    category = row.get("category")
    return str(category) if category else "other"


def intent_signature(row: MappingRow, mood: Sequence[str] = ()) -> str:
    """A finer reaction signature used to spread distinct intents across a pack.

    Independent of how the pack was grouped: even inside a topic pack, the composer rotates one sticker per
    reaction intent (from the keyword buckets) before repeating one, so a topic pack covers distinct reactions
    rather than 20 of the same. Distinct captions are never dropped, only ordered.
    """
    bucket = keyword_bucket(row, mood)
    if bucket is None:
        key = group_key(row, mood)
        return key
    bag, joined = _bag(row, mood)
    matched = _matched(bucket, bag, joined)
    return bucket.id + "|" + ",".join(sorted(matched))
