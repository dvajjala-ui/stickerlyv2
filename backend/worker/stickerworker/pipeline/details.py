"""What a published sticker knows about its picture, for search and film packs (23 Dec 2026).

The words printed on the picture, the reaction, the situation, the occasion, and the film, famous line, song and decade
the metadata stage read (ai/metadata.py). Everything comes from the stored analysis: no AI call, no download.

Rules, whatever a model wrote:
- An actor is never a film, a pack or a search word (Indian personality-rights orders). A field that names the person
  in the picture, or a well-known actor, is dropped.
- The protected-people list and the word lists of policy.py apply to every field: explicit words and slurs are dropped,
  and adult words are dropped from a general sticker.
- A line is a short quote and a song is only its name; a picture that points to a song keeps few of its printed words,
  because those may be lyrics.
- A value counts only from `settings.film.min_confidence` up, and not when the Wikidata check found no such title.

`fill` writes them to published stickers that have none yet. It never replaces a value: an admin's edit stays. Off
until migration 20261224000005 is applied, which adds the columns and turns `settings.film.fields` on.
"""
from __future__ import annotations

import re
from collections import Counter
from collections.abc import Iterable, Mapping, Sequence
from dataclasses import replace
from typing import Any

from ..ai.metadata import FILM_KEYS, Metadata, decade, film_title, short_quote, song_title
from ..lexicon import lexical_flags, public_words, without_gaali
from ..policy import ADULT_SIGNALS, mentions_protected, name_matches
from ..store.base import StoreError
from ..textutil import clean_text, normalize_name, printed_words, strip_emoji, tidy_caption
from ..timeutil import iso
from .context import Context

PER_RUN = 200
PICTURE_WORDS = 40
LYRIC_WORDS = 8  # printed words kept when the picture points to a song
# The columns of `stickers` this module fills, all text except film_confidence.
FIELDS = ("film", "dialogue", "song", "era", "occasion", "reaction", "situation", "picture_text")

# The faces Indian memes use most, as a second line behind the prompt and `public_figure`: a model that answers "Paresh
# Rawal" to "which film?" must not open a pack or a search word named after him. Full names only.
KNOWN_ACTORS = (
    "Aamir Khan", "Ajay Devgn", "Akshay Kumar", "Alia Bhatt", "Allu Arjun", "Amrish Puri", "Arshad Warsi",
    "Boman Irani",     "Deepika Padukone", "Dharmendra", "Johnny Lever", "Kader Khan", "Kajol", "Kangana Ranaut",
    "Kareena Kapoor", "Katrina Kaif", "Madhuri Dixit", "Mahesh Babu", "Manoj Bajpayee", "Mithun Chakraborty",
    "Mohanlal", "Nana Patekar", "Naseeruddin Shah", "Nawazuddin Siddiqui", "Pankaj Tripathi", "Paresh Rawal", "Prabhas",
    "Priyanka Chopra", "Rajesh Khanna", "Rajinikanth", "Rajkummar Rao", "Rajpal Yadav", "Ranbir Kapoor",
    "Ranveer Singh", "Saif Ali Khan", "Salman Khan", "Sanjay Dutt", "Shah Rukh Khan", "Shahid Kapoor", "Shakti Kapoor",
    "Sunil Shetty", "Suniel Shetty", "Tiger Shroff", "Vijay Raaz", "Vijay Sethupathi", "Vikrant Massey",
)
_ACTOR_RE = re.compile(r"\b(?:" + "|".join(re.escape(normalize_name(n)) for n in KNOWN_ACTORS) + r")\b")


def people(figure: Any) -> tuple[str, ...]:
    """The names in an analysis' `public_figure` ("Akshay Kumar, Paresh Rawal")."""
    parts = re.split(r",|/|&|\band\b", figure) if isinstance(figure, str) else ()
    return tuple(name for name in (clean_text(p, 80) for p in parts) if name)


NAMING_FIELDS = ("film", "dialogue", "song", "situation", "text")  # where words can name a person


def names_a_person(text: str, figures: Sequence[str]) -> bool:
    """The whole value is a person's name, or their full name stands inside it."""
    normalized = normalize_name(text)
    if not normalized:
        return False
    if _ACTOR_RE.search(normalized):
        return True
    padded = f" {normalized} "
    return any(name_matches(text, name) or f" {normalize_name(name)} " in padded
               for name in figures if normalize_name(name))


def search_words(words: Iterable[Any], *figures: Any, limit: int | None = None) -> list[str]:
    """Tags as the public may search them: no name of the person in the picture (`figures`: `public_figure` values), no
    known actor, no gaali or listed word. Only for stickers: the safety rules read the picture's full tags."""
    names = [name for figure in figures for name in people(figure)]
    return public_words((w for w in words if isinstance(w, str) and not names_a_person(w, names)), limit)


def _allowed(text: str, rating: str, protected: Sequence[str]) -> bool:
    flags = lexical_flags(text)
    if flags & {"explicit", "slur"} or (rating != "adult" and flags & ADULT_SIGNALS):
        return False
    return mentions_protected(text, protected) is None


def without_people(meta: Metadata, figure: Any) -> Metadata:
    """`meta` without the person in the picture: their name is no search word, film, song or line."""
    figures = people(figure)
    blank = {key: "" for key in ("film", "dialogue", "song") if names_a_person(getattr(meta, key), figures)}
    words = tuple(w for w in meta.search_words if not names_a_person(w, figures))
    return replace(meta, search_words=words, **blank, **{f"{key}_confidence": 0.0 for key in blank})


def protected_in(meta: Metadata, protected: Sequence[str]) -> str:
    """The court-protected person that the words on the picture or the film fields name, or ""."""
    return protected_in_stored({key: getattr(meta, key) for key in NAMING_FIELDS}, protected)


def protected_in_stored(metadata: Any, protected: Sequence[str]) -> str:
    """The same for metadata as it is stored in `analysis.metadata`."""
    for key in NAMING_FIELDS if isinstance(metadata, Mapping) else ():
        found = mentions_protected(clean_text(metadata.get(key), 500), protected)
        if found:
            return found
    return ""


def _sure(meta: Mapping[str, Any], key: str, least: float) -> bool:
    number = meta.get(f"{key}_confidence")
    return (isinstance(number, (int, float)) and not isinstance(number, bool) and number >= least
            and meta.get(f"{key}_check") != "missing")


def details_of(analysis: Any, *, rating: str, protected: Sequence[str] = (),
               min_confidence: float = 0.8) -> dict[str, Any]:
    """The sticker columns a stored analysis fills; only those with a usable value."""
    if not isinstance(analysis, Mapping):
        return {}
    stored = analysis.get("metadata")
    meta: Mapping[str, Any] = stored if isinstance(stored, Mapping) else {}
    sure = {key: _sure(meta, key, min_confidence) for key in FILM_KEYS}
    song = song_title(meta.get("song")) if sure["song"] else ""
    printed = analysis.get("text") if clean_text(analysis.get("text"), 10) else meta.get("text")
    printed = strip_emoji(tidy_caption(printed_words(clean_text(printed, 1000))))
    found = {
        "film": film_title(meta.get("film")) if sure["film"] else "",
        "dialogue": short_quote(meta.get("dialogue")) if sure["dialogue"] else "",
        "song": song,
        "era": decade(meta.get("era")) if sure["era"] else "",
        "occasion": clean_text(meta.get("occasion"), 40).lower(),
        "reaction": clean_text(meta.get("reaction"), 40).lower(),
        "situation": clean_text(meta.get("situation"), 160) or clean_text(analysis.get("reply_context"), 160),
        # A picture that points to a song may carry its lyrics, sure or not: keep only a short phrase then.
        "picture_text": short_quote(printed, LYRIC_WORDS if clean_text(meta.get("song"), 60) else PICTURE_WORDS, 240),
    }
    figures = people(analysis.get("public_figure"))
    fields: dict[str, Any] = {}
    for key, text in found.items():
        # The rules read the full words first; the public column then carries no gaali, not even in the 18+ lane. A
        # title or a line with a word missing is not that title or line any more, so those are left empty instead.
        if not text or not _allowed(text, rating, protected) or names_a_person(text, figures):
            continue
        kept = without_gaali(text)
        if kept and (kept == text or key not in ("film", "dialogue", "song")):
            fields[key] = kept
    if "film" in fields:
        fields["film_confidence"] = round(float(meta["film_confidence"]), 2)
    return fields


def fill(ctx: Context, limit: int = PER_RUN, *, dry_run: bool = False) -> dict[str, Any]:
    """Fill published stickers that were not looked at yet. With `dry_run` nothing is written and the new columns may
    still be missing, so the counts can be seen before the migration."""
    summary: Counter[str] = Counter()
    try:
        rows = ctx.store.stickers_missing_details(limit)
    except StoreError:
        if not dry_run:
            raise
        rows = ctx.store.stickers_missing_details(limit, columns=False)
        summary["columns_missing"] = 1
    analyses = {str(r["id"]): {**r["analysis"], "public_figure": ", ".join(
                    dict.fromkeys(n for n in (r["analysis"].get("public_figure"), r.get("public_figure")) if n))}
                for r in ctx.store.source_analyses(sorted({str(r["source_id"]) for r in rows if r.get("source_id")}))
                if isinstance(r.get("analysis"), dict)}
    counts: Counter[str] = Counter()
    films: Counter[str] = Counter()
    for row in rows:
        fields = details_of(analyses.get(str(row.get("source_id"))), rating=str(row.get("rating") or "general"),
                            protected=ctx.protected, min_confidence=ctx.settings.film.min_confidence)
        new = {key: value for key, value in fields.items() if row.get(key) is None}
        if "film" not in new:  # an admin's film has no confidence: it is certain
            new.pop("film_confidence", None)
        counts.update(key for key in new if key != "film_confidence")
        if "film" in new:
            films[new["film"]] += 1
        summary["looked_at"] += 1
        summary["with_details"] += bool(new)
        if not dry_run:
            ctx.store.set_sticker_details(row["id"], {**new, "details_at": iso(ctx.now())})
    return {**summary, "fields": dict(counts), "films": dict(films.most_common(20))}


def fill_quietly(ctx: Context) -> dict[str, Any]:
    """`fill` for the compose stage: off without `settings.film.fields`, and a failed read or write never stops it."""
    if not ctx.settings.film.fields:
        return {}
    try:
        return fill(ctx)
    except StoreError as error:
        ctx.log(f"compose: sticker details not filled ({error})")
        return {}


def reopen(ctx: Context, sticker_ids: Iterable[str]) -> None:
    """The picture has new metadata: the next fill looks at these stickers again (it only fills empty columns)."""
    if not ctx.settings.film.fields:
        return
    for sticker_id in sticker_ids:
        try:
            ctx.store.set_sticker_details(sticker_id, {"details_at": None})
        except StoreError as error:
            ctx.log(f"metadata: {sticker_id} keeps its old details ({error})")
