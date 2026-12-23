"""Deterministic, Hinglish-friendly pack names used when the AI is unavailable."""
from __future__ import annotations

import zlib

from .ai.base import PackName
from .grouping import BUCKET_TITLES, TOPIC_PREFIX
from .textutil import tokens

CATEGORY_TITLES = {
    "reactions": "Reaction Dhamaka",
    "funny": "Hasi Ke Patakhe",
    "hinglish": "Hinglish Tadka",
    "movies": "Filmy Dialogues",
    "old_movies": "Purani Filmein, Naye Memes",
    "songs": "Gaane Wale Moods",
    "memes": "Meme Ki Dukaan",
    "dark": "Dark Mode Jokes",
    "relationship": "Pyaar Aur Lafde",
    "office": "Office Ke Dukh",
    "festivals": "Tyohaar Vibes",
    "animals": "Janwar Gang",
    "baby": "Chhote Ustad",
    "trending": "Aaj Ka Trend",
    "adult": "Non-Veg Jokes",
}


# Pack-title rules (research: docs/research/pack-curation-india.md, adopted as defaults 2026-12-03): a specific hook
# plus one Hinglish word, 2-5 words, never a generic catch-all word. An AI title that breaks them falls back.
TITLE_MIN_WORDS = 2
TITLE_MAX_WORDS = 5
TITLE_MAX_CHARS = 40
GENERIC_TITLE_WORDS = frozenset({"funny", "best", "mix", "pack", "packs", "cool", "collection", "memes", "meme",
                                 "stickers", "sticker", "random", "misc"})
# Hinglish tails for a topic's offline name, picked by a stable hash so a topic always gets the same one.
TOPIC_TAILS = ("Ka Scene", "Wali Feeling", "Wale Reactions")


def title_ok(title: str) -> bool:
    """A pack title the namer may use: 2-5 words, <= 40 characters, no generic catch-all word."""
    core = title.removeprefix("18+ ").removesuffix(" (Moving)").strip()
    words = tokens(core)
    return (TITLE_MIN_WORDS <= len(words) <= TITLE_MAX_WORDS and len(core) <= TITLE_MAX_CHARS
            and not GENERIC_TITLE_WORDS.intersection(words))


def topic_pack_name(bucket: str) -> PackName | None:
    """A specific fallback name for a topic bucket (grouping.TOPIC_PREFIX + slug), or None if it is not one.

    The AI namer (packs.publish_name) is preferred; this keeps even the offline/no-key path topic-specific and in
    the Hinglish voice ("Monday Office Ka Scene" rather than a generic "Reaction Dhamaka")."""
    if not bucket.startswith(TOPIC_PREFIX):
        return None
    slug = bucket.removeprefix(TOPIC_PREFIX)
    words = [w for w in slug.split("-") if w]
    if not words:
        return None
    tail = TOPIC_TAILS[zlib.crc32(slug.encode("utf-8")) % len(TOPIC_TAILS)]
    title = f"{' '.join(w.capitalize() for w in words[:3])} {tail}"[:TITLE_MAX_CHARS]
    return PackName(title, f"Jab baat {' '.join(words)} ki ho, yahi bhejo"[:120])


def film_pack_name(film: str) -> PackName:
    """A film pack's title and description. It names the film, never an actor, and says it is made by fans."""
    return PackName(f"{film} reactions", f"Reactions from {film}. Made by fans, not an official pack."[:120])


def fallback_pack_name(category: str, kind: str, rating: str, trend: str = "") -> PackName:
    if trend:
        base = f"Trending: {trend}"[:40]
        description = f"Aaj ke trend '{trend}' par fresh stickers"[:120]
    elif category in BUCKET_TITLES:  # a theme/reaction bucket from grouping.py
        base, description = BUCKET_TITLES[category]
    else:
        base = CATEGORY_TITLES.get(category, category.replace("_", " ").title() or "Sticker Mix")
        description = f"Fresh {category.replace('_', ' ')} stickers, updated as new ones arrive"[:120]
    if kind == "animated":
        base = f"{base} (Moving)"
    if rating == "adult":
        base = f"18+ {base}"
    return PackName(base[:60], description)


def volume_title(title: str, volume: int) -> str:
    return title if volume <= 1 else f"{title} Vol {volume}"[:128]
