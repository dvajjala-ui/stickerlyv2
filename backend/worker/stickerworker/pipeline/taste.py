"""Taste profile: learn what to collect from what already became stickers (owner ask 2026-12-08).

Pure functions over two small store reads (`source_signals`, `published_stickers`). No embeddings (they are empty on
the live project) and no network.

- Yield per (collector, site, topic) over finished sources (`used` against rejected/failed/taken_down), smoothed with
  a Beta prior centred on the collector's own rate and ranked by a lower bound, so 2/2 never outranks 34/40.
- Avoid list: topics with enough finished sources and about zero yield (travel 0/40, food 1/20), across all sites.
- What worked: the situations (analysis topic, sticker topic), categories, moods and tags of used sources and
  published stickers, recent first, become searches for stills ("<situation> meme") and for motion
  ("<situation> reaction gif"). Topics that already convert well ("dank memes" 20/20) lead.
- 18+ humour searches while publish_policy.adult_lane is on: adult *humour* on clothed reaction material and meme
  templates (dark humour, savage replies, double meaning), learned from adult/dark sources and stickers, with a fixed
  seed list until there is evidence.

Every search passes `query_problem`: never a protected person, explicit words, slurs, child words, body/"hot" words,
animal words while animals are off, or a generic non-sticker topic. An 18+ search additionally never names a person,
a family member or anyone young. These only steer collection; policy.py still judges every image and caption.
"""
from __future__ import annotations

import math
from collections import Counter
from collections.abc import Iterable, Mapping, Sequence
from dataclasses import dataclass
from datetime import datetime, timedelta
from typing import Any

from ..imaging.decode import VIDEO_MIMES
from ..lexicon import lexical_flags
from ..policy import mentions_protected
from ..store.base import Row, StoreError
from ..textutil import normalize_name, tokens
from ..timeutil import parse_iso
from .context import Context
from .gaps import gap_queries
from .selection import FAILURE, SUCCESS, spread

WINDOW = timedelta(days=45)
SIGNAL_LIMIT = 4000
STICKER_LIMIT = 500
HALF_LIFE_DAYS = 14.0      # evidence from two weeks ago counts half
PRIOR_STRENGTH = 4.0       # pseudo-observations behind the prior
NEUTRAL_PRIOR = 0.5
Z = 1.0                    # lower bound = smoothed mean - Z * sd
AVOID_MIN_FINISHED = 10
AVOID_MAX_MEAN = 0.15      # neutral-prior smoothed yield at or below this, with enough evidence -> avoid
PROVEN_MIN_FINISHED = 4
PROVEN_MIN_LOWER = 0.5
PUBLISHED_WEIGHT = 1.5     # a published sticker is stronger evidence than a used source
MIN_TAG_ITEMS = 3          # a tag must recur on this many stickers/sources before it becomes a search
MAX_STILL, MAX_MOTION, MAX_ADULT, MAX_ADULT_MOTION = 16, 8, 10, 5
MAX_QUERY_WORDS = 7
DRAWN_COLLECTOR = "worker-art"  # pictures our image model drew (artrules.py): no search brought them
TEMPLATE_ARM = "meme templates"  # imgflip's single arm, not a search

CHILD_WORDS = frozenset({"baby", "babies", "kid", "kids", "child", "children", "toddler", "infant", "boy", "girl",
                         "school", "student", "students"})
# An 18+ search never points at anyone young, a family member or people singled out by gender: the lane is adult
# humour, not adult content about people.
ADULT_BLOCK_WORDS = CHILD_WORDS | frozenset({
    "teen", "teens", "teenage", "teenager", "teenagers", "young", "minor", "minors", "college", "schoolgirl",
    "girls", "boys", "ladki", "ladkiyan", "ladka", "bhabhi", "aunty", "aunties", "uncle", "mom", "mother", "mummy",
    "maa", "mumma", "dad", "father", "papa", "sister", "behen", "didi", "brother", "bhai", "family", "relatives",
    "teacher", "teachers", "couple", "couples",
})
# Words that pull sexualised imagery into a search; never searched, whatever the lane.
BODY_WORDS = frozenset({
    "hot", "sexy", "bikini", "lingerie", "nsfw", "dirty", "naughty", "thirst", "thirsty", "cleavage", "booty",
    "busty", "kiss", "kissing", "bed", "bedroom", "honeymoon", "suhagraat", "condom", "condoms", "seductive",
    "seduce", "horny", "nude", "naked", "onlyfans", "xxx", "porn",
})
ANIMAL_WORDS = frozenset({
    "animal", "animals", "cat", "cats", "kitten", "kittens", "dog", "dogs", "puppy", "puppies", "doggo", "owl",
    "parrot", "monkey", "monkeys", "bandar", "billi", "kutta", "goat", "cow", "pet", "pets", "wildlife", "bird",
    "birds",
})
# Topics HandNavigate showed to be ~0% sticker material on their own (travel 0/40, architecture 0/40, nature 0/30).
GENERIC_WORDS = frozenset({
    "travel", "architecture", "nature", "landscape", "landscapes", "art", "artwork", "painting", "paintings",
    "drawing", "food", "recipe", "recipes", "wildlife", "flowers", "flower", "scenery", "building", "buildings",
    "city", "cityscape", "sunset", "sunrise", "beach", "mountain", "mountains", "wallpaper", "wallpapers",
    "aesthetic", "interior", "design", "fashion", "outfit", "outfits", "makeup", "car", "cars", "garden", "decor",
    "photography", "tattoo", "nails", "hairstyle",
})
STICKER_CUES = frozenset({
    "meme", "memes", "reaction", "reactions", "gif", "gifs", "funny", "comedy", "humour", "humor", "joke", "jokes",
    "savage", "roast", "sarcastic", "sarcasm", "troll", "dank", "template", "templates", "mood", "expression",
})
GIF_WORDS = frozenset({"gif", "gifs", "clip", "clips", "video"})
ADULT_QUERY_MARKERS = ("dark humour", "dark humor", "dark comedy", "double meaning", "adult comedy",
                       "adult humour", "adult humor")
# Fixed 18+ humour searches for clothed reaction material and templates, used until there is evidence (and after,
# behind the learned ones). Never "18+", "hot", "sexy" or "nsfw": those pull explicit results.
ADULT_SEEDS: tuple[str, ...] = (
    "dark humour meme", "savage reply meme", "double meaning meme hindi", "adult comedy reaction",
    "dark comedy meme", "savage roast meme", "adult humour meme india", "sarcastic reply meme hindi",
)
ADULT_MOTION_SEEDS: tuple[str, ...] = ("savage reaction gif", "dark humour reaction gif", "awkward reaction gif")
ADULT_EVIDENCE_CATEGORIES = frozenset({"adult", "dark"})
# Flavour of an adult sticker/source -> its learned searches.
FLAVOUR_OF = {"dark": "dark humour", "adult": "double meaning"}
DEFAULT_FLAVOUR = "savage"
FLAVOUR_QUERIES = {"dark humour": "dark humour meme", "double meaning": "double meaning meme hindi",
                   "savage": "savage reply meme"}
FLAVOUR_MOTION = {"dark humour": "dark humour reaction gif", "double meaning": "awkward reaction gif",
                  "savage": "savage reaction gif"}
# What a successful category searches for. adult/dark feed the 18+ list; baby never becomes a search.
CATEGORY_QUERIES = {
    "reactions": "funny reaction meme", "funny": "funny meme india", "hinglish": "hinglish memes",
    "memes": "dank memes india", "movies": "bollywood movie memes", "old_movies": "old bollywood movie memes",
    "songs": "bollywood song memes", "office": "office memes india", "relationship": "relationship memes",
}  # festivals and trending stay date-driven (occasions.py, the trends stage), never an evergreen search
TAG_STOP = frozenset({
    "meme", "memes", "funny", "reaction", "reactions", "humor", "humour", "comedy", "lol", "text", "image", "picture",
    "photo", "cartoon", "person", "man", "woman", "men", "women", "people", "face", "hindi", "hinglish", "english",
    "indian", "india", "desi", "viral", "trending", "sticker", "whatsapp", "other", "scene", "couple", "baby",
    "animal", "template", "caption", "quote", "quotes", "white", "black", "background", "closeup", "close up",
    "expression", "emotion", "meme template", "text post",
})
# Person-name heuristic (shared with plan's trend filter): a token that is a common Indian/celebrity first name or
# surname. Conservative on purpose: a false hit only drops a search.
FIRST_NAMES = frozenset({
    "mohammad", "mohammed", "muhammad", "md", "mohd", "sheikh", "shaikh", "syed", "sri", "shri", "smt", "dr",
    "virat", "rohit", "shubman", "sachin", "hardik", "jasprit", "rishabh", "suryakumar", "ravindra", "yashasvi",
    "sanju", "shreyas", "salman", "aamir", "ranveer", "ranbir", "deepika", "alia", "katrina", "kareena", "priyanka",
    "shraddha", "kiara", "rashmika", "samantha", "allu", "prabhas", "rajinikanth", "akshay", "ajay", "narendra",
    "rahul", "arvind", "mamata", "yogi", "amit", "nitish", "lalu", "uddhav", "sharad", "elon", "donald",
    "cristiano", "lionel", "taylor", "kylian", "neeraj", "smriti", "harmanpreet", "sourav", "anushka", "tamannaah",
    "nora", "urfi", "disha", "janhvi", "ananya", "kartik", "varun", "sidharth", "ayushmann", "rajkummar", "pankaj",
    "nawazuddin", "kangana", "taapsee", "sonam",
})
SURNAMES = frozenset({
    "sharma", "verma", "gupta", "singh", "kumar", "khan", "kapoor", "khanna", "kohli", "gill", "pant", "iyer",
    "pandya", "bumrah", "jadeja", "ashwin", "dhoni", "tendulkar", "yadav", "patel", "modi", "gandhi", "kejriwal",
    "banerjee", "thackeray", "pawar", "chopra", "padukone", "bhatt", "kaif", "ranaut", "deol", "devgn", "roshan",
    "bachchan", "johar", "shroff", "mandanna", "reddy", "naidu", "nair", "menon", "pillai", "ghosh", "bose",
    "mukherjee", "chatterjee", "agarwal", "mehta", "trivedi", "pandey", "mishra", "tiwari", "dubey", "chauhan",
    "rathore", "thakur", "joshi", "kulkarni", "siraj", "shami", "musk", "trump", "biden", "swift", "ronaldo",
    "messi", "mbappe", "chaudhary", "chaudhry", "malhotra", "arora", "dutt", "rawal", "tripathi", "siddiqui",
    "kaushal", "malik", "akhtar", "shah",
})


@dataclass(frozen=True)
class TopicYield:
    collector: str
    site: str
    topic: str
    used: int
    failed: int
    pending: int
    mean: float   # smoothed yield (Beta prior centred on the collector's rate)
    lower: float  # ranking value: mean - Z * sd

    @property
    def finished(self) -> int:
        return self.used + self.failed


@dataclass(frozen=True)
class Profile:
    yields: tuple[TopicYield, ...] = ()
    avoid: frozenset[str] = frozenset()
    still: tuple[str, ...] = ()
    motion: tuple[str, ...] = ()
    adult: tuple[str, ...] = ()
    adult_motion: tuple[str, ...] = ()
    evidence: int = 0  # used sources and published stickers the queries were learned from
    gaps: tuple[str, ...] = ()  # searches for the packs nearest to publishing (pipeline/gaps.py); also in `still`

    def summary(self) -> dict[str, Any]:
        return {"evidence": self.evidence, "still": list(self.still[:5]), "motion": list(self.motion[:3]),
                "adult": list(self.adult[:3]), "gaps": list(self.gaps[:4]), "avoid": sorted(self.avoid)[:10]}


# ------------------------------------------------------------------ yield maths
def topic_key(value: Any) -> str:
    return " ".join(str(value or "").replace("_", " ").lower().split())


def smoothed(used: float, finished: float, prior: float = NEUTRAL_PRIOR, strength: float = PRIOR_STRENGTH) -> float:
    """Posterior mean of a Beta prior with `strength` pseudo-observations at rate `prior`."""
    return (used + strength * prior) / (finished + strength)


def lower_bound(used: float, finished: float, prior: float = NEUTRAL_PRIOR, strength: float = PRIOR_STRENGTH,
                z: float = Z) -> float:
    """Smoothed mean minus z standard deviations of the Beta posterior: little evidence ranks below a long record."""
    mean = smoothed(used, finished, prior, strength)
    sd = math.sqrt(mean * (1 - mean) / (finished + strength + 1))
    return mean - z * sd


def _outcome(status: Any) -> int | None:
    return 0 if status in SUCCESS else 1 if status in FAILURE else None


def yields_from(rows: Iterable[Mapping[str, Any]]) -> list[TopicYield]:
    """Per (collector, site, topic) yield, best lower bound first. Each collector's own rate is its prior."""
    counts: dict[tuple[str, str, str], list[int]] = {}
    for row in rows:
        key = (topic_key(row.get("collector")) or "unknown", topic_key(row.get("site")),
               topic_key(row.get("topic_hint")))
        if not key[2]:
            continue
        bucket = counts.setdefault(key, [0, 0, 0])
        outcome = _outcome(row.get("status"))
        bucket[2 if outcome is None else outcome] += 1
    per_collector: dict[str, list[int]] = {}
    for (collector, _, _), (used, failed, _) in counts.items():
        total = per_collector.setdefault(collector, [0, 0])
        total[0] += used
        total[1] += used + failed
    out = []
    for (collector, site, topic), (used, failed, pending) in counts.items():
        c_used, c_finished = per_collector[collector]
        prior = smoothed(c_used, c_finished)  # the collector's rate, itself shrunk towards 0.5
        finished = used + failed
        out.append(TopicYield(collector, site, topic, used, failed, pending,
                              round(smoothed(used, finished, prior), 4), round(lower_bound(used, finished, prior), 4)))
    out.sort(key=lambda y: (y.lower, y.finished), reverse=True)
    return out


def topic_totals(yields: Iterable[TopicYield]) -> dict[str, tuple[int, int]]:
    """(used, finished) per topic across every collector and site."""
    totals: dict[str, list[int]] = {}
    for item in yields:
        total = totals.setdefault(item.topic, [0, 0])
        total[0] += item.used
        total[1] += item.finished
    return {topic: (used, finished) for topic, (used, finished) in totals.items()}


def avoid_from(yields: Iterable[TopicYield]) -> frozenset[str]:
    """Topics with at least AVOID_MIN_FINISHED finished sources whose neutral-prior yield is about zero."""
    return frozenset(topic for topic, (used, finished) in topic_totals(yields).items()
                     if topic != TEMPLATE_ARM and finished >= AVOID_MIN_FINISHED
                     and smoothed(used, finished) <= AVOID_MAX_MEAN)


def avoided(query: str, avoid: frozenset[str]) -> bool:
    """True when the query, without its sticker cue words, is an avoided topic ("travel meme" for "travel")."""
    if not avoid:
        return False
    key = topic_key(query)
    core = " ".join(w for w in key.split() if w not in STICKER_CUES and w not in ("india", "indian", "desi", "hindi"))
    return key in avoid or (bool(core) and core in avoid)


# ------------------------------------------------------------------ query safety
def names_person(text: str) -> bool:
    """A token that is a common first name or surname (heuristic; see FIRST_NAMES/SURNAMES)."""
    return any(word in FIRST_NAMES or word in SURNAMES for word in tokens(text))


def _protected_tokens(protected: Sequence[str]) -> set[str]:
    return {part for name in protected for part in normalize_name(name).split() if len(part) >= 3}


def adult_query(text: Any) -> bool:
    """An 18+ humour search (dark humour, double meaning, adult comedy). create floors such sources to `adult`."""
    key = f" {topic_key(text)} "
    return any(f" {marker} " in key for marker in ADULT_QUERY_MARKERS)


def query_problem(query: str, *, protected: Sequence[str] = (), categories: Sequence[str] = (),
                  adult: bool = False) -> str | None:
    """Why a search must not run (None = fine). `adult` allows double-meaning words, never explicit ones."""
    key = topic_key(query)
    words = key.split()
    if not words or len(key) < 3:
        return "empty"
    if len(words) > MAX_QUERY_WORDS or len(key) > 80:
        return "too_long"
    flags = lexical_flags(key)
    if "explicit" in flags or "slur" in flags:
        return "explicit_or_slur"
    if "18+" in key or "18 plus" in key or set(tokens(key)) & BODY_WORDS:
        return "body"
    if "suggestive" in flags and not adult:
        return "suggestive"
    names = [name for name in protected if name]
    if mentions_protected(key, names) or any(name.lower() in key for name in names) \
            or set(tokens(key)) & _protected_tokens(names):
        return "protected"
    found = set(tokens(key))
    if found & CHILD_WORDS:
        return "child"
    if adult and found & ADULT_BLOCK_WORDS:
        return "adult_unsafe"
    if adult and names_person(key):
        return "person"
    if "animals" not in categories and found & ANIMAL_WORDS:
        return "animal"
    if found & GENERIC_WORDS and not found & STICKER_CUES:
        return "generic"
    return None


def clean_queries(queries: Iterable[str], *, protected: Sequence[str], categories: Sequence[str], adult: bool,
                  avoid: frozenset[str] = frozenset(), limit: int = 20, skip: Iterable[str] = ()) -> list[str]:
    """Deduped searches that pass query_problem and are not on the avoid list, in order, at most `limit`."""
    seen = {topic_key(s) for s in skip}
    out: list[str] = []
    for query in queries:
        key = topic_key(query)
        if not key or key in seen:
            continue
        seen.add(key)
        if avoided(key, avoid) or query_problem(key, protected=protected, categories=categories, adult=adult):
            continue
        out.append(key)
        if len(out) >= limit:
            break
    return out


# ------------------------------------------------------------------ evidence
def recency(when: Any, now: datetime) -> float:
    """1.0 now, halving every HALF_LIFE_DAYS; unknown times count half."""
    stamp = when if isinstance(when, datetime) else parse_iso(when) if isinstance(when, str) else None
    if stamp is None:
        return 0.5
    age = max(0.0, (now - stamp).total_seconds() / 86_400)
    return 0.5 ** (age / HALF_LIFE_DAYS)


def _strings(value: Any) -> tuple[str, ...]:
    if not isinstance(value, (list, tuple)):
        return ()
    return tuple(dict.fromkeys(topic_key(v) for v in value if isinstance(v, str) and topic_key(v)))


@dataclass
class _Evidence:
    weight: float = 0.0
    situation: str = ""
    category: str = ""
    moods: tuple[str, ...] = ()
    tags: tuple[str, ...] = ()
    animated: bool = False
    adult: bool = False
    minors: bool = False
    published: bool = False


def _source_evidence(row: Mapping[str, Any], now: datetime) -> _Evidence:
    frames = row.get("frames")
    return _Evidence(
        weight=recency(row.get("collected_at"), now), situation=topic_key(row.get("topic")),
        category=topic_key(row.get("category")).replace(" ", "_"), moods=_strings(row.get("mood")),
        tags=_strings(row.get("tags")),
        animated=row.get("mime") in VIDEO_MIMES or (isinstance(frames, int) and frames > 1),
        adult=topic_key(row.get("category")) in ADULT_EVIDENCE_CATEGORIES,
        minors=row.get("minors") is True or topic_key(row.get("category")) == "baby" or row.get("kind") == "baby")


def _merge(items: dict[str, _Evidence], key: str, extra: _Evidence) -> None:
    base = items.get(key)
    if base is None:
        items[key] = extra
        return
    base.weight = max(base.weight, extra.weight)
    base.situation = base.situation or extra.situation
    base.category = base.category or extra.category
    base.moods = tuple(dict.fromkeys((*base.moods, *extra.moods)))
    base.tags = tuple(dict.fromkeys((*base.tags, *extra.tags)))
    base.animated = base.animated or extra.animated
    base.adult = base.adult or extra.adult
    base.minors = base.minors or extra.minors
    base.published = base.published or extra.published


def evidence_from(signals: Iterable[Mapping[str, Any]], stickers: Iterable[Mapping[str, Any]],
                  now: datetime) -> list[_Evidence]:
    """One item per source that became stickers (used sources and published stickers, deduped by source)."""
    items: dict[str, _Evidence] = {}
    for row in signals:
        if row.get("status") in SUCCESS:
            _merge(items, f"source:{row.get('id') or id(row)}", _source_evidence(row, now))
    for sticker in stickers:
        if sticker.get("status", "published") != "published":
            continue
        category = topic_key(sticker.get("category")).replace(" ", "_")
        extra = _Evidence(
            weight=recency(sticker.get("published_at") or sticker.get("created_at"), now),
            situation=topic_key(sticker.get("topic")), category=category, tags=_strings(sticker.get("tags")),
            animated=sticker.get("kind") == "animated",
            adult=sticker.get("rating") == "adult" or category in ADULT_EVIDENCE_CATEGORIES,
            minors=category == "baby", published=True)
        source = sticker.get("source_id")
        _merge(items, f"source:{source}" if source else f"sticker:{sticker.get('id') or id(sticker)}", extra)
    for item in items.values():
        if item.published:
            item.weight *= PUBLISHED_WEIGHT
    return list(items.values())


def _ranked(counter: Counter[Any]) -> list[Any]:
    return [key for key, _ in sorted(counter.items(), key=lambda kv: (-kv[1], str(kv[0])))]


def _with(word: str, text: str) -> str:
    return text if word in text.split() else f"{text} {word}"


def profile_from_rows(signals: Sequence[Mapping[str, Any]], stickers: Sequence[Mapping[str, Any]], *,
                      now: datetime, protected: Sequence[str] = (), categories: Sequence[str] = (),
                      adult_lane: bool = True, pack_min: int = 0, pack_max: int = 15) -> Profile:
    """The whole profile from rows (pure: tests feed rows directly). `pack_min`/`pack_max` are settings.packs'
    publish_at/max_size for the pack-gap searches (pipeline/gaps.py); pack_min 0 switches those off."""
    yields = yields_from(signals)
    avoid = avoid_from(yields)
    totals = topic_totals(yields)
    used_all = sum(u for u, _ in totals.values())
    finished_all = sum(f for _, f in totals.values())
    overall = smoothed(used_all, finished_all)
    proven = sorted(((lower_bound(used, finished, overall), topic) for topic, (used, finished) in totals.items()
                     if topic != TEMPLATE_ARM and finished >= PROVEN_MIN_FINISHED),
                    reverse=True)
    proven_topics = [topic for lower, topic in proven if lower >= PROVEN_MIN_LOWER]

    items = evidence_from(signals, stickers, now)
    situations: Counter[str] = Counter()
    motion_situations: Counter[str] = Counter()
    cats: Counter[str] = Counter()
    moods: Counter[str] = Counter()
    tag_weight: Counter[str] = Counter()
    tag_items: Counter[str] = Counter()
    flavours: Counter[str] = Counter()
    adult_situations: Counter[tuple[str, str]] = Counter()
    for item in items:
        if item.situation:
            situations[item.situation] += item.weight
            if item.animated:
                motion_situations[item.situation] += item.weight
        if item.category:
            cats[item.category] += item.weight
        for mood in item.moods:
            moods[mood] += item.weight
        for tag in item.tags:
            tag_weight[tag] += item.weight
            tag_items[tag] += 1
        if item.adult and not item.minors:
            flavour = FLAVOUR_OF.get(item.category, DEFAULT_FLAVOUR)
            flavours[flavour] += item.weight
            if item.situation:
                adult_situations[(flavour, item.situation)] += item.weight
    mood_words = set(moods)
    tags = [t for t in _ranked(tag_weight) if tag_items[t] >= MIN_TAG_ITEMS and t not in TAG_STOP
            and t not in mood_words and t.replace(" ", "_") not in CATEGORY_QUERIES]

    def gif_hint(topic: str) -> bool:
        return bool(set(topic.split()) & GIF_WORDS)

    proven_still = [t for t in proven_topics if not gif_hint(t) and not adult_query(t)]
    proven_motion = [t for t in proven_topics if gif_hint(t) and not adult_query(t)]
    proven_adult = [t for t in proven_topics if adult_query(t) and not gif_hint(t)]
    proven_adult_motion = [t for t in proven_topics if adult_query(t) and gif_hint(t)]
    ranked_situations = _ranked(situations)
    # Packs nearest to going public come second only to proven topics: a pack with 9 of 12 is three good pictures
    # away from showing up in Discover. pack_min 0 (tests, old callers) switches this off.
    gap_still, gap_motion = (gap_queries(stickers, pack_min, max_size=pack_max, rotation=now.toordinal())
                             if pack_min > 0 else ([], []))
    still_lists = [
        proven_still,
        gap_still,
        [_with("meme", s) for s in ranked_situations],
        [CATEGORY_QUERIES[c] for c in _ranked(cats) if c in CATEGORY_QUERIES],
        [f"{m} reaction meme" for m in _ranked(moods)][:4],
        [_with("meme", t) for t in tags][:4],
    ]
    motion_lists = [
        proven_motion,
        gap_motion,
        [f"{s} reaction gif" for s in _ranked(motion_situations)],
        [f"{m} reaction gif" for m in _ranked(moods)][:3],
        [f"{s} reaction gif" for s in ranked_situations[:3]],
    ]
    common = {"protected": protected, "categories": categories, "avoid": avoid}
    still = clean_queries(spread(still_lists, 10 * MAX_STILL), adult=False, limit=MAX_STILL, **common)
    motion = clean_queries(spread(motion_lists, 10 * MAX_MOTION), adult=False, limit=MAX_MOTION, **common)
    adult: list[str] = []
    adult_motion: list[str] = []
    if adult_lane:
        ranked_flavours = _ranked(flavours)
        adult_lists = [
            proven_adult,
            [f"{flavour} {_with('meme', situation)}" for flavour, situation in _ranked(adult_situations)][:4],
            [FLAVOUR_QUERIES[f] for f in ranked_flavours],
        ]
        adult = clean_queries([*spread(adult_lists, 10 * MAX_ADULT), *ADULT_SEEDS], adult=True, limit=MAX_ADULT,
                              skip=still, **common)
        adult_motion = clean_queries([*proven_adult_motion, *(FLAVOUR_MOTION[f] for f in ranked_flavours),
                                      *ADULT_MOTION_SEEDS], adult=True, limit=MAX_ADULT_MOTION, skip=motion,
                                     **common)
    return Profile(tuple(yields), avoid, tuple(still), tuple(motion), tuple(adult), tuple(adult_motion),
                   evidence=len(items), gaps=tuple(q for q in still if q in set(gap_still)))


def build(ctx: Context) -> Profile:
    """Read the evidence and build the profile. Never raises on a store failure: the seeds still apply."""
    now = ctx.now()
    try:
        signals = [row for row in ctx.store.source_signals(now - WINDOW, SIGNAL_LIMIT)
                   if row.get("collector") != DRAWN_COLLECTOR]
    except (StoreError, AttributeError) as error:
        ctx.log(f"taste: no source signals ({error})")
        signals = []
    try:
        stickers: list[Row] = ctx.store.published_stickers(STICKER_LIMIT)
    except StoreError as error:
        ctx.log(f"taste: no published stickers ({error})")
        stickers = []
    return profile_from_rows(signals, stickers, now=now, protected=ctx.protected,
                             categories=ctx.settings.categories, adult_lane=ctx.settings.publish.adult_lane,
                             pack_min=ctx.settings.packs.publish_at, pack_max=ctx.settings.packs.max_size)
