"""Does a film or song with this name exist? An optional look-up in Wikidata (23 Dec 2026; data is CC0).

Off unless `settings.film.wikidata`. One small search per new name, one request at a time, at most `per_run` a run, and
every answer is kept in the `title_checks` table for 90 days, so a name is asked about once. Only the name goes out:
never a picture, a caption or anything about a person.

It gives the clean title, the year and the Wikidata id. Two films can share a name (Hera Pheri, 1976 and 2000): then the
decade read off the picture picks one, and without it the year and id stay empty rather than guessed.

A failure never blocks a sticker: any error, refusal or busy answer switches the check off for the run and the title
is used as the picture gave it. Wikimedia's rules followed here: a descriptive User-Agent, `maxlag`, serial requests,
cached answers (https://www.mediawiki.org/wiki/API:Etiquette). Their policy also asks for a contact in the User-Agent:
WIKIDATA_CONTACT adds one (a website is enough). There is none by default, so no personal detail leaves without the
owner's choice.
"""
from __future__ import annotations

import re
from collections.abc import Callable, Mapping, Sequence
from dataclasses import dataclass
from datetime import timedelta
from typing import Any

import httpx

from .store.base import Row, Store, StoreError
from .textutil import clean_text, normalize_name
from .timeutil import iso, parse_iso, utcnow

API = "https://www.wikidata.org/w/api.php"
KEEP = timedelta(days=90)
LIMIT = 10
MAX_NAME = 60
FOUND, MISSING, UNKNOWN = "found", "missing", ""

_KINDS = {"film": re.compile(r"\b(?:film|movie|television series|tv series|web series|sitcom)\b", re.IGNORECASE),
          "song": re.compile(r"\b(?:song|single)\b", re.IGNORECASE)}
# "Indian film actor" names a person, "film festival" an event and "song from the film X" a song: none is a film.
_NOT = (r"actor|actress|director|producer|singer|composer|lyricist|musician|writer|screenwriter|editor|cinematographer|"
        r"company|studio|festival|awards?|character|magazine|genre|album")
_NOT_A_TITLE = {"film": re.compile(rf"\b(?:{_NOT}|soundtrack|song)\b", re.IGNORECASE),
                "song": re.compile(rf"\b(?:{_NOT})\b", re.IGNORECASE)}
_YEAR = re.compile(r"\b(19[1-9]\d|20\d\d)\b")


@dataclass(frozen=True)
class TitleCheck:
    status: str = UNKNOWN  # found | missing | "" (no answer: use the title as read)
    title: str = ""
    year: int | None = None
    id: str = ""


def user_agent(contact: str = "") -> str:
    contact = re.sub(r"[^\x21-\x7e]|[()]", "", contact)[:100]
    return f"StickerMetadataBot/1.0{f' ({contact})' if contact else ''} httpx/{httpx.__version__}"


def candidates(kind: str, name: str, body: Any) -> list[Row]:
    """The search hits that are a `kind` with exactly this name (its label or an alias)."""
    found: list[Row] = []
    hits = body.get("search") if isinstance(body, Mapping) else None
    for hit in hits if isinstance(hits, list) else ():
        if not isinstance(hit, Mapping):
            continue
        match = hit.get("match")
        names = (hit.get("label"), match.get("text") if isinstance(match, Mapping) else None)
        what = clean_text(hit.get("description"), 200)
        about = re.split(r"\bby\b", what, maxsplit=1)[0]  # "2000 film by director X" is still a film
        if (not re.fullmatch(r"Q\d{1,12}", str(hit.get("id") or "")) or not _KINDS[kind].search(about)
                or _NOT_A_TITLE[kind].search(about)
                or normalize_name(name) not in {normalize_name(str(n)) for n in names if n}):
            continue
        year = _YEAR.search(what)
        found.append({"id": hit["id"], "title": clean_text(hit.get("label"), MAX_NAME) or name,
                      "year": int(year.group(1)) if year else None})
    return found


def choose(found: Sequence[Row], name: str, era: str = "") -> TitleCheck:
    """One title from the hits: the only one, or the only one of the picture's decade. Else just the shared name."""
    if not found:
        return TitleCheck(MISSING)
    same = [c for c in found if era and c.get("year") and f"{c['year'] // 10}0s" == era]
    pick = found[0] if len(found) == 1 else same[0] if len(same) == 1 else None
    if pick is None:
        return TitleCheck(FOUND, str(found[0].get("title") or name))
    return TitleCheck(FOUND, str(pick.get("title") or name), pick.get("year"), str(pick.get("id") or ""))


class TitleChecker:
    def __init__(self, store: Store, *, contact: str = "", per_run: int = 20,
                 transport: httpx.BaseTransport | None = None, now: Callable[[], Any] = utcnow,
                 log: Callable[[str], None] = lambda message: None) -> None:
        self.store, self.per_run, self.now, self.log = store, per_run, now, log
        self.calls = 0
        self.off = False
        self._http = httpx.Client(timeout=10.0, transport=transport, headers={"User-Agent": user_agent(contact)})

    def close(self) -> None:
        self._http.close()

    def check(self, kind: str, name: str, era: str = "") -> TitleCheck:
        name = clean_text(name, MAX_NAME)
        key = normalize_name(name)
        if kind not in _KINDS or not key:
            return TitleCheck()
        found = self._cached(kind, key)
        if found is None:
            if self.off or self.calls >= self.per_run:
                return TitleCheck()
            self.calls += 1
            try:
                found = self._ask(kind, name)
            except (httpx.HTTPError, ValueError) as error:
                self.off = True
                self.log(f"titles: the Wikidata check is off for this run ({type(error).__name__}: {error})"[:200])
                return TitleCheck()
            self._keep(kind, key, found)
        return choose(found, name, era)

    def _ask(self, kind: str, name: str) -> list[Row]:
        response = self._http.get(API, params={
            "action": "wbsearchentities", "search": name, "language": "en", "uselang": "en", "type": "item",
            "limit": str(LIMIT), "props": "", "format": "json", "maxlag": "5"})
        if response.status_code != 200:
            raise ValueError(f"http_{response.status_code}")
        body = response.json()
        if not isinstance(body, dict) or not isinstance(body.get("search"), list):  # maxlag answers 200 with "error"
            raise ValueError("no_result")
        return candidates(kind, name, body)

    def _cached(self, kind: str, key: str) -> list[Row] | None:
        try:
            row = self.store.title_check(kind, key)
        except StoreError:
            return None  # no cache is slower, never wrong
        if not row or not isinstance(row.get("candidates"), list):
            return None
        at = parse_iso(str(row.get("checked_at") or ""))
        return row["candidates"] if at is not None and self.now() - at < KEEP else None

    def _keep(self, kind: str, key: str, found: list[Row]) -> None:
        try:
            self.store.save_title_check({"kind": kind, "name": key, "candidates": found,
                                         "checked_at": iso(self.now())})
        except StoreError as error:
            self.log(f"titles: could not keep an answer ({error})"[:200])
