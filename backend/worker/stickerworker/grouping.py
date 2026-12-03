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


# Order matters: on a tie in match count, the earlier bucket wins. Specific situations before broad moods.
BUCKETS: tuple[Bucket, ...] = (
    Bucket("office", "Office Ke Dukh", "Boss, deadline aur Monday ki kahani",
           ("office", "boss", "kaam", "work", "deadline", "meeting", "salary", "colleague",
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
            "single", "valentine", "dil", "ex", "propose"),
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
    Bucket("savage", "Savage Replies", "Seedhi baat, bina bakwaas ke",
           ("savage", "roast", "taana", "sarcasm", "insult", "attitude", "aukaat", "burn", "bakwas", "ghamand"),
           ("reh gaya", "seedhi baat")),
    Bucket("wholesome", "Dil Se Dil Tak", "Wholesome, cute aur feel-good moments",
           ("wholesome", "cute", "hug", "support", "proud", "blessing", "sweet", "aww", "apna", "dost"),
           ("love you", "feel good", "best friend")),
    Bucket("sleepy", "Neend Gang", "Neend, aalas aur weekend ke feels",
           ("sleep", "neend", "tired", "thaka", "sunday", "weekend", "aalas", "lazy", "nap", "sona"),
           ("so jao", "monday morning")),
)

BUCKET_BY_ID: dict[str, Bucket] = {b.id: b for b in BUCKETS}
# Theme titles the deterministic namer can reuse (see naming.fallback_pack_name).
BUCKET_TITLES: dict[str, tuple[str, str]] = {b.id: (b.title, b.description) for b in BUCKETS}


def _bag(row: MappingRow, mood: Sequence[str] = ()) -> tuple[frozenset[str], str]:
    """Return the token set and a joined lower-case string used for phrase matching."""
    tags = row.get("tags") or ()
    parts: list[str] = []
    for value in (row.get("caption"), row.get("description")):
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


def embedding_group(row: MappingRow, mood: Sequence[str] = ()) -> str | None:
    """Seam for a future CLIP/embedding clusterer. Returns a bucket id, or None to fall back.

    Keep this pure and CPU-cheap, or guard a heavier implementation behind a setting so the
    default compose run stays offline and fast.
    """
    return None


def group_key(row: MappingRow, mood: Sequence[str] = ()) -> str:
    """The theme bucket id for a sticker, or its category when nothing matches.

    Deterministic: the bucket with the most keyword/phrase hits wins; ties break on BUCKETS order.
    Falling back to the category keeps old category-only behaviour for un-themed stickers, so pack
    ids/series stay backward-compatible.
    """
    hinted = embedding_group(row, mood)
    if hinted and hinted in BUCKET_BY_ID:
        return hinted
    bag, joined = _bag(row, mood)
    best: Bucket | None = None
    best_score = 0
    for bucket in BUCKETS:
        score = len(_matched(bucket, bag, joined))
        if score > best_score:
            best, best_score = bucket, score
    if best is not None:
        return best.id
    category = row.get("category")
    return str(category) if category else "other"


def intent_signature(row: MappingRow, mood: Sequence[str] = ()) -> str:
    """A finer reaction signature used to spread distinct intents across a pack.

    Two stickers that hit the same bucket keywords express the same reaction; the composer
    rotates one per signature so a pack covers distinct intents before repeating. Distinct
    captions are never dropped, only ordered. This is the deterministic stand-in for the finer
    clustering CLIP embeddings would give.
    """
    key = group_key(row, mood)
    bucket = BUCKET_BY_ID.get(key)
    if bucket is None:
        return key
    bag, joined = _bag(row, mood)
    matched = _matched(bucket, bag, joined)
    return key + "|" + ",".join(sorted(matched))
