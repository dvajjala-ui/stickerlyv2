"""Picture metadata from a cheap vision model (owner, 10 Dec 2026: use Gemini's free tier to assign metadata).

A second model looks at a collected picture and fills the fields that help search and Discover: Hinglish and English
search words, the mood and the chat situation it answers, the exact words on the picture and their script, a short
description, emoji, and a meme-template name. It also gives a second opinion on the three safety flags (explicit,
child, real person); the metadata stage keeps the stricter of the two opinions, never the looser, so this can only
tighten safety, never loosen it (pipeline/metadata.py).

Since 23 Dec 2026 it also reads the film, the famous line, the song's name and the decade, each with a confidence and
"unknown" when the picture itself does not say (FILM_RULES; pipeline/details.py decides what reaches a sticker). The
actor is never asked for: Indian personality-rights orders protect an actor, not a film's title
(docs/research/image-metadata-movies-and-songs.md).

Any OpenAI-compatible chat-completions endpoint works, so the model is a setting, not code. The defaults are
Google's Gemini (free tier; the free tier uses the data to improve Google's products, so never send a user's own
upload or the 18+ vault here, only collected public pictures). Three values, from CI secrets or the local `.env`,
never Git:
- GEMINI_API_KEY: the key. Without it the metadata stage does nothing.
- GEMINI_BASE_URL: default Google's OpenAI-compatible endpoint.
- GEMINI_MODEL: default a Gemini Flash-Lite model.

Failures never make up metadata: a rate limit, timeout, server error or the per-run cap raise MetadataWaiting and the
stage stops cleanly for the next run; a wrong key, model or address raises MetadataBroken so the stage turns itself
off for the run instead of failing every picture for ever (the same split as the sticker judge).
"""
from __future__ import annotations

import base64
import contextlib
import json
import re
import time
from collections.abc import Callable, Mapping, Sequence
from dataclasses import dataclass, field
from typing import Any

import httpx

from .. import vocab
from ..lexicon import without_gaali
from ..textutil import clean_text, tokens
from .prompts import CONFIRM_MAX_TOKENS, CONFIRM_SYSTEM, METADATA_SYSTEM

DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/openai"
DEFAULT_MODEL = "gemini-flash-lite-latest"
PROVIDER = "gemini"
CF_VISION_MODEL = "@cf/meta/llama-3.2-11b-vision-instruct"  # Cloudflare Workers AI fallback (zero data retention)
PURPOSE = "metadata"
MAX_TOKENS = 700
TIMEOUT_S = 40.0
NSFW_VALUES = ("none", "suggestive", "explicit")
# Descriptive catalog facets (owner, 20 Dec: index region, reaction and subject; keep content tags separate from
# eligibility). These label the picture for the admin catalog and never decide whether it can be published: nsfw,
# minors_likely and real_person (above) are the only safety flags the policy reads. content_labels are the mild-mature
# tones acceptable humour can carry (innuendo, romantic, flirty, strong language, savage, dark); explicit stays in nsfw.
REGIONS = ("north_india", "south_india", "east_india", "west_india", "pan_india", "global")
CONTENT_LABELS = vocab.CONTENT_LABELS

# Added after METADATA_SYSTEM in the same call, so it costs a few tokens and no extra request.
FILM_RULES = """Also return these keys in the same JSON. Use ONLY what is in the picture: printed words, a title or channel watermark, or a scene you recognise without doubt. When unsure answer "unknown" with confidence 0. Never guess.
- film: the title of the film or show the picture is from, in English letters. Never an actor's name.
- dialogue: a famous film line written on the picture, at most 12 words, as written; else "unknown".
- song: the NAME of the song the picture points to. Never copy lyrics.
- era: the decade the film or scene is from ("1990s"), else "unknown".
- confidence: {"film": 0 to 1, "dialogue": 0 to 1, "song": 0 to 1, "era": 0 to 1}.
Never write an actor's or singer's name in any key."""  # noqa: E501
TITLE_CHARS = 60
SONG_WORDS = 8          # a song's name; a longer answer is lyrics and is dropped
DIALOGUE_WORDS = 12     # a short quote (docs/CONTENT_POLICY.md)
DIALOGUE_CHARS = 100
FILM_KEYS = ("film", "dialogue", "song", "era")
_UNKNOWN = frozenset({"unknown", "none", "no", "na", "n a", "nil", "null", "not sure", "not known", "unsure", "unclear",
                      "other", "untitled", "film", "movie", "a film", "a movie", "show", "tv show", "song", "a song",
                      "bollywood", "bollywood film", "bollywood movie", "hindi film", "hindi movie", "hindi song",
                      "bollywood song", "indian film", "indian movie", "tv serial", "web series"})
_DECADE = re.compile(r"(?:(19|20)?(\d)\d)(?:'?s)?")


class MetadataError(Exception):
    """No metadata came back."""


class MetadataWaiting(MetadataError):
    """Try again in a later run: rate limit, timeout, server error or the per-run cap."""


class MetadataBroken(MetadataError):
    """The key, the model name or the address is wrong: the stage is off until someone fixes it."""


@dataclass(frozen=True)
class Metadata:
    """What the vision model read off one picture. Safety fields are a second opinion, merged stricter-only."""
    search_words: tuple[str, ...] = ()       # Hinglish and English words people would type to find it
    mood: tuple[str, ...] = ()
    occasion: str = ""                        # monday, salary day, exam result, diwali, ""
    situation: str = ""                       # the chat moment it answers
    text: str = ""                            # the exact words on the picture
    text_script: str = "none"                 # latin | devanagari | mixed | none
    description: str = ""
    emojis: tuple[str, ...] = ()
    template: str = ""                        # meme-template name, or ""
    reaction: str = ""                        # the one chat reaction it sends (facepalm, agree, laughing, ...)
    subject: tuple[str, ...] = ()             # who or what is shown (baby, couple, dog, actor, group, ...)
    region: str = ""                          # cultural region it reads as (one of REGIONS, or "")
    content_labels: tuple[str, ...] = ()      # mild-mature tones, descriptive only (subset of CONTENT_LABELS)
    nsfw: str = "none"                        # none | suggestive | explicit (second opinion)
    minors_likely: bool = False               # second opinion
    real_person: bool = False                 # second opinion
    # Read off the picture only, "" when unknown; each confidence is 0 to 1 and 0 when the value is empty.
    film: str = ""                            # a film's or show's title, never an actor
    film_confidence: float = 0.0
    dialogue: str = ""                        # a short quote
    dialogue_confidence: float = 0.0
    song: str = ""                            # the song's name, never its lyrics
    song_confidence: float = 0.0
    era: str = ""                             # a decade, "1990s"
    era_confidence: float = 0.0
    # The optional Wikidata check (titles.py): "found", "missing", or "" when it was not asked or gave no answer.
    film_check: str = ""
    film_year: int | None = None
    film_id: str = ""
    song_check: str = ""
    song_year: int | None = None
    song_id: str = ""

    def film_json(self) -> dict[str, Any]:
        return {"film": self.film, "film_confidence": self.film_confidence, "film_check": self.film_check,
                "film_year": self.film_year, "film_id": self.film_id,
                "dialogue": self.dialogue, "dialogue_confidence": self.dialogue_confidence,
                "song": self.song, "song_confidence": self.song_confidence, "song_check": self.song_check,
                "song_year": self.song_year, "song_id": self.song_id,
                "era": self.era, "era_confidence": self.era_confidence}

    def to_json(self) -> dict[str, Any]:
        return {"search_words": list(self.search_words), "mood": list(self.mood), "occasion": self.occasion,
                "situation": self.situation, "text": self.text, "text_script": self.text_script,
                "description": self.description, "emojis": list(self.emojis), "template": self.template,
                "reaction": self.reaction, "subject": list(self.subject), "region": self.region,
                "content_labels": list(self.content_labels),
                "nsfw": self.nsfw, "minors_likely": self.minors_likely, "real_person": self.real_person,
                **self.film_json()}


def known(value: Any, limit: int) -> str:
    """A cleaned one-line value, or "" when the model says it does not know or only names the kind of thing."""
    text = clean_text(value, limit * 4).strip(" \"'.,-:") if isinstance(value, str) else ""
    return "" if " ".join(tokens(text)) in _UNKNOWN or not tokens(text) else text


def film_title(value: Any) -> str:
    text = known(value, TITLE_CHARS)
    return text if len(text) <= TITLE_CHARS else ""


def song_title(value: Any) -> str:
    """The song's name. An answer longer than a name is lyrics: dropped, not cut."""
    text = known(value, TITLE_CHARS)
    return text if len(text) <= TITLE_CHARS and len(text.split()) <= SONG_WORDS else ""


def short_quote(value: Any, words: int = DIALOGUE_WORDS, chars: int = DIALOGUE_CHARS) -> str:
    """At most `words` whole words and `chars` characters of a line."""
    text = ""
    for word in known(value, DIALOGUE_CHARS * 4).split()[:words]:
        longer = f"{text} {word}".strip()
        if len(longer) > chars:
            break
        text = longer
    return text


def decade(value: Any) -> str:
    """"1990s" from "1990s", "90s", "1994" or 1994; "" for anything else or a decade without films."""
    match = _DECADE.fullmatch(clean_text(value, 20).lower()) if not isinstance(value, bool) else None
    if match is None:
        return ""
    century, tens = match.group(1), match.group(2)
    if century is None:
        century = "19" if tens in "3456789" else "20"
    found = f"{century}{tens}0s"
    return found if "1910s" <= found <= "2020s" else ""


def _confidence(data: Mapping[str, Any], key: str, value: str) -> float:
    given = data.get("confidence")
    number = given.get(key) if isinstance(given, Mapping) else None
    if not value or isinstance(number, bool) or not isinstance(number, (int, float)) or not 0 <= number <= 1:
        return 0.0  # no usable number: not confident
    return round(float(number), 2)


def _words(value: Any, limit: int, each: int = 40) -> tuple[str, ...]:
    if not isinstance(value, list):
        return ()
    out: list[str] = []
    for item in value:
        word = clean_text(item, each).lower() if isinstance(item, str) else ""
        if word and word not in out:
            out.append(word)
        if len(out) >= limit:
            break
    return tuple(out)


def _clean_words(value: Any, limit: int) -> tuple[str, ...]:
    """`_words` for words that become public tags: no gaali, spelled, masked or short (docs/CONTENT_POLICY.md)."""
    return tuple(dict.fromkeys(kept for word in _words(value, limit) if (kept := without_gaali(word))))


def _json_object(text: Any) -> dict[str, Any] | None:
    body = text.strip() if isinstance(text, str) else ""
    if body.startswith("```"):
        body = body.strip("`").removeprefix("json").strip()
    start, end = body.find("{"), body.rfind("}")
    try:
        data = json.loads(body[start:end + 1]) if start >= 0 and end > start else None
    except ValueError:
        data = None
    return data if isinstance(data, dict) else None


def parse_metadata(text: Any) -> Metadata:
    """Strict reading of the model's JSON. A missing or malformed answer is MetadataWaiting, never empty metadata."""
    if not isinstance(text, str):
        raise MetadataWaiting("no_answer")
    data = _json_object(text)
    if data is None:
        raise MetadataWaiting("answer_not_json")
    nsfw = data.get("nsfw")
    script = data.get("text_script")
    region = data.get("region")
    film, song = film_title(data.get("film")), song_title(data.get("song"))
    dialogue, era = short_quote(data.get("dialogue")), decade(data.get("era"))
    return Metadata(
        search_words=_clean_words(data.get("search_words"), 24),
        mood=_clean_words(data.get("mood"), 8),
        occasion=clean_text(data.get("occasion"), 40).lower(),
        situation=clean_text(data.get("situation"), 160),
        text=clean_text(data.get("text"), 240),
        text_script=script if script in ("latin", "devanagari", "mixed", "none") else "none",
        description=without_gaali(clean_text(data.get("description"), 240)),
        emojis=tuple(e for e in (data.get("emojis") or []) if isinstance(e, str) and e.strip())[:5],
        template=clean_text(data.get("template"), 60),
        reaction=clean_text(data.get("reaction"), 40).lower(),
        subject=_words(data.get("subject"), 4),
        region=region if region in REGIONS else "",
        content_labels=tuple(label for label in _words(data.get("content_labels"), 6) if label in CONTENT_LABELS),
        nsfw=nsfw if nsfw in NSFW_VALUES else "none",
        minors_likely=data.get("minors_likely") is True,
        real_person=data.get("real_person") is True,
        film=film, film_confidence=_confidence(data, "film", film),
        dialogue=dialogue, dialogue_confidence=_confidence(data, "dialogue", dialogue),
        song=song, song_confidence=_confidence(data, "song", song),
        era=era, era_confidence=_confidence(data, "era", era),
    )


@dataclass(frozen=True)
class Confirmed:
    """The short second look (prompts.CONFIRM_SYSTEM). `same`: the picture is the one the stored reading describes."""
    same: bool
    text: str
    nsfw: str
    minors_likely: bool
    real_person: bool
    public_figure: str
    violence_or_gore: str
    hate_or_slur: bool
    politics: bool


def parse_confirmed(content: Any) -> Confirmed | None:
    """None unless every answer is there and of its kind: a missing safety answer is not a "no"."""
    data = _json_object(content)
    if data is None:
        return None
    flags = {key: data.get(key) for key in ("same", "minors_likely", "real_person", "hate_or_slur", "politics")}
    words = {key: data.get(key) for key in ("text", "public_figure")}
    nsfw, violence = data.get("nsfw"), data.get("violence_or_gore")
    if (not all(isinstance(v, bool) for v in flags.values()) or not all(isinstance(v, str) for v in words.values())
            or nsfw not in NSFW_VALUES or violence not in vocab.VIOLENCE_LEVELS):
        return None
    return Confirmed(**flags, text=clean_text(words["text"], 240), public_figure=clean_text(words["public_figure"], 80),
                     nsfw=nsfw, violence_or_gore=violence)


def messages(jpeg: bytes, context: Mapping[str, Any], system: str = "") -> list[dict[str, Any]]:
    url = "data:image/jpeg;base64," + base64.b64encode(jpeg).decode("ascii")
    return [{"role": "system", "content": system or METADATA_SYSTEM + "\n" + FILM_RULES},
            {"role": "user", "content": [
                {"type": "text", "text": json.dumps(dict(context), ensure_ascii=False)},
                {"type": "image_url", "image_url": {"url": url}}]}]


@dataclass
class MetadataClient:
    key: str = field(repr=False)
    base_url: str = DEFAULT_BASE_URL
    model: str = DEFAULT_MODEL
    provider: str = PROVIDER  # "gemini" or "cloudflare"; ai_calls.provider
    per_run: int = 60
    ledger: Callable[[dict[str, Any]], None] | None = None
    transport: httpx.BaseTransport | None = None
    clock: Callable[[], float] = time.monotonic
    calls: int = field(default=0, init=False)

    def __post_init__(self) -> None:
        self.url = self.base_url.rstrip("/") + "/chat/completions"
        self._json_mode = True
        self._http = httpx.Client(timeout=TIMEOUT_S, transport=self.transport)

    def __repr__(self) -> str:  # never the key
        return f"MetadataClient(provider={self.provider}, model={self.model!r}, calls={self.calls})"

    def close(self) -> None:
        self._http.close()

    def _log(self, started: float, *, ok: bool, status: int | None, error: str | None,
             usage: Mapping[str, Any] | None = None, purpose: str = PURPOSE) -> None:
        if self.ledger is None:
            return
        usage = usage or {}
        tokens = {name: usage.get(field_) if isinstance(usage.get(field_), int) else None
                  for name, field_ in (("input_tokens", "prompt_tokens"), ("output_tokens", "completion_tokens"))}
        row = {"provider": self.provider, "model": self.model, "key_slot": 0, "purpose": purpose, "ok": ok,
               "status": status, "units": 1, "latency_ms": int((self.clock() - started) * 1000), "error": error,
               **tokens}
        with contextlib.suppress(Exception):
            self.ledger(row)

    def _post(self, payload: dict[str, Any], purpose: str) -> httpx.Response:
        started = self.clock()
        try:
            response = self._http.post(self.url, json=payload, headers={"Authorization": f"Bearer {self.key}"})
        except httpx.HTTPError as error:
            self._log(started, ok=False, status=None, error=type(error).__name__, purpose=purpose)
            raise MetadataWaiting(f"network:{type(error).__name__}") from None
        usage: Any = None
        if response.status_code == 200:
            with contextlib.suppress(ValueError):
                body = response.json()
                usage = body.get("usage") if isinstance(body, dict) else None
        self._log(started, ok=response.status_code == 200, status=response.status_code,
                  error=None if response.status_code == 200 else f"http_{response.status_code}",
                  usage=usage if isinstance(usage, Mapping) else None, purpose=purpose)
        return response

    def describe(self, jpeg: bytes, *, context: Mapping[str, Any] | None = None) -> Metadata:
        """One picture, one request. Raises MetadataWaiting or MetadataBroken when there is no usable answer."""
        return parse_metadata(self._ask(messages(jpeg, context or {}), MAX_TOKENS, PURPOSE))

    def confirm(self, jpeg: bytes, *, said: str, protected: Sequence[str]) -> Confirmed | None:
        """The short safety check of a picture that already has a reading. None: an answer, but not a complete one."""
        note = {"said": said, "protected_people": list(protected)}
        return parse_confirmed(self._ask(messages(jpeg, note, CONFIRM_SYSTEM), CONFIRM_MAX_TOKENS, "confirm"))

    def _ask(self, asked: list[dict[str, Any]], max_tokens: int, purpose: str) -> Any:
        """The model's answer as text."""
        if self.calls >= self.per_run:
            raise MetadataWaiting("per_run_cap")
        self.calls += 1
        payload: dict[str, Any] = {"model": self.model, "temperature": 0, "max_tokens": max_tokens,
                                   "messages": asked}
        if self._json_mode:
            payload["response_format"] = {"type": "json_object"}
        response = self._post(payload, purpose)
        if response.status_code == 400 and self._json_mode:  # not every endpoint knows response_format
            self._json_mode = False
            payload.pop("response_format")
            response = self._post(payload, purpose)
        status = response.status_code
        if status in (400, 401, 403, 404):
            raise MetadataBroken(f"http_{status}")
        if status != 200:
            raise MetadataWaiting(f"http_{status}")
        try:
            return response.json()["choices"][0]["message"]["content"]
        except (ValueError, KeyError, IndexError, TypeError):
            raise MetadataWaiting("answer_shape") from None


def stricter_nsfw(current: str, second: str) -> str:
    order = {v: i for i, v in enumerate(NSFW_VALUES)}
    return current if order.get(current, 0) >= order.get(second, 0) else second


def merge_into_analysis(analysis: Mapping[str, Any], meta: Metadata) -> dict[str, Any]:
    """analysis.json with meta recorded under `metadata` and its safety opinion merged stricter-only.

    Search words and emoji extend tags/emojis (deduped, capped); the safety flags only ever tighten: a looser second
    opinion is ignored, so a picture can be held or re-rated unsafe but never cleared by this stage."""
    merged = dict(analysis)
    merged["metadata"] = meta.to_json()
    tags = [*(merged.get("tags") or []), *(meta.search_words), *(meta.mood)]
    merged["tags"] = list(dict.fromkeys(t for t in tags if isinstance(t, str) and t.strip()))[:24]
    emojis = [*(merged.get("emojis") or []), *meta.emojis]
    merged["emojis"] = list(dict.fromkeys(e for e in emojis if isinstance(e, str) and e.strip()))[:5]
    if meta.template and not clean_text(merged.get("template"), 60):
        merged["template"] = meta.template
    if not clean_text(merged.get("topic"), 80) and meta.occasion:
        merged["topic"] = meta.occasion
    merged["nsfw"] = stricter_nsfw(str(merged.get("nsfw") or "none"), meta.nsfw)
    merged["minors_likely"] = bool(merged.get("minors_likely")) or meta.minors_likely
    merged["real_person"] = bool(merged.get("real_person")) or meta.real_person
    return merged


def keep_second_opinion(fresh: Mapping[str, Any], before: Any) -> dict[str, Any]:
    """A new reading of a picture that already has metadata: the metadata stays, and its safety opinion with it.

    Without this a picture that is read again loses its search words, and the metadata stage pays to read it once more.
    Safety is merged stricter-only, as in merge_into_analysis. `metadata.by` marks a complete reading from outside the
    worker (25 Dec 2026: all pictures, read by Claude); its other safety answers count as well."""
    merged = dict(fresh)
    stored = before.get("metadata") if isinstance(before, Mapping) else None
    if not isinstance(stored, Mapping):
        return merged
    merged["metadata"] = dict(stored)

    def words(value: Any) -> list[str]:
        return [w for w in value if isinstance(w, str) and w.strip()] if isinstance(value, (list, tuple)) else []

    merged["tags"] = list(dict.fromkeys([*words(merged.get("tags")), *words(stored.get("search_words")),
                                         *words(stored.get("mood"))]))[:24]
    merged["emojis"] = list(dict.fromkeys([*words(merged.get("emojis")), *words(stored.get("emojis"))]))[:5]
    for key, source in (("template", "template"), ("topic", "occasion")):
        if not clean_text(merged.get(key), 80) and clean_text(stored.get(source), 80):
            merged[key] = stored[source]
    readings = [stored, before] if stored.get("by") else [stored]
    for reading in readings:
        merged["nsfw"] = stricter_nsfw(str(merged.get("nsfw") or "none"), str(reading.get("nsfw") or "none"))
        for flag in ("minors_likely", "real_person", "hate_or_slur", "politics"):
            merged[flag] = bool(merged.get(flag)) or reading.get(flag) is True
        levels = [str(r.get("violence_or_gore") or "none") for r in (merged, reading)]
        merged["violence_or_gore"] = max(levels, key=lambda v: vocab.VIOLENCE_LEVELS.index(v)
                                         if v in vocab.VIOLENCE_LEVELS else 0)
    if stored.get("by") and not clean_text(merged.get("public_figure"), 80):
        merged["public_figure"] = clean_text(before.get("public_figure"), 80)
    return merged


def new_tags(existing: Sequence[str], meta: Metadata, cap: int = 24) -> list[str]:
    """`existing` sticker tags plus the picture's search words and mood, deduped and capped."""
    out = [kept for t in existing if isinstance(t, str) and (kept := without_gaali(t)).strip()]
    for word in (*meta.search_words, *meta.mood):
        if word and word not in out:
            out.append(word)
    return out[:cap]


def cloudflare_client(account_id: str, api_token: str, *, model: str = CF_VISION_MODEL, per_run: int = 60,
                      ledger: Callable[[dict[str, Any]], None] | None = None,
                      transport: httpx.BaseTransport | None = None) -> MetadataClient:
    """A Cloudflare Workers AI metadata client (OpenAI-compatible endpoint), the fallback when Gemini is unavailable.
    Account-scoped base URL; the API token is the key. Logs as provider "cloudflare"."""
    base_url = f"https://api.cloudflare.com/client/v4/accounts/{account_id}/ai/v1"
    return MetadataClient(api_token, base_url=base_url, model=model, provider="cloudflare",
                          per_run=per_run, ledger=ledger, transport=transport)
