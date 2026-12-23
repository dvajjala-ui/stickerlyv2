"""Find candidates on public media APIs and stage a selected Commons original locally."""
from __future__ import annotations

import html
import json
import re
from collections.abc import Mapping
from dataclasses import dataclass
from pathlib import Path
from tempfile import TemporaryDirectory
from typing import Any
from urllib.parse import urlsplit

import httpx

from ..imaging.decode import EXTENSIONS, IMAGE_MIMES, VIDEO_MIMES, sniff_mime
from ..textutil import clean_text
from .intake import MAX_BYTES, clean_site

COMMONS_API = "https://commons.wikimedia.org/w/api.php"
OPENVERSE_API = "https://api.openverse.org/v1/images/"
# No contact in it: the owner has not chosen one to send (config.wikidata_contact is the same rule for Wikidata).
USER_AGENT = "StickerDockWorker/0.1 (sticker source search) httpx"
COMMONS_LICENSE = re.compile(r"public domain|cc0(?: 1\.0)?|cc by(?:-sa)? [1-4]\.\d", re.IGNORECASE)
OPENVERSE_LICENSES = ("cc0", "pdm", "by", "by-sa")
BUSY_CODES = frozenset({"cirrussearch-too-busy-error", "maxlag", "ratelimited", "readonly"})
MIMES = {"image": IMAGE_MIMES, "video": VIDEO_MIMES}


class SourceSearchError(RuntimeError):
    pass


class SourceBusy(SourceSearchError):
    """The provider says it is overloaded: ask it nothing more in this run."""


@dataclass(frozen=True)
class Candidate:
    site: str
    title: str
    page_url: str
    source_url: str
    author: str
    license: str
    license_url: str
    key: str = ""
    mime: str = ""
    bytes: int | None = None
    restrictions: str = ""
    width: int | None = None
    height: int | None = None
    duration: float | None = None  # seconds, for audio/video (Commons imageinfo); None for stills


def client() -> httpx.Client:
    return httpx.Client(timeout=15, headers={"User-Agent": USER_AGENT})


SLOW_PROVIDER_TIMEOUT = httpx.Timeout(15.0, read=35.0)


def _json(http: httpx.Client, url: str, params: dict[str, str]) -> dict[str, Any]:
    try:
        try:
            response = http.get(url, params=params)
        except httpx.TimeoutException:
            # Openverse's anonymous search takes ~8 s and sometimes runs past the client's 15 s (two timeouts in the
            # 8 Dec run). One slower retry; a second timeout is reported like any other provider error.
            response = http.get(url, params=params, timeout=SLOW_PROVIDER_TIMEOUT)
        response.raise_for_status()
        data = response.json()
    except httpx.HTTPStatusError as error:
        raise SourceSearchError(f"HTTP {error.response.status_code}") from None
    except (httpx.RequestError, ValueError) as error:
        raise SourceSearchError(type(error).__name__) from None
    if not isinstance(data, dict):
        raise SourceSearchError("provider returned an unexpected response")
    if "error" in data:
        # MediaWiki answers 200 with an error code. Commons' search was "cirrussearch-too-busy-error" on every run of
        # 22 and 23 Dec 2026, and each run went on asking 4 to 8 more times.
        code = data["error"].get("code") if isinstance(data["error"], dict) else data["error"]
        reason = clean_text(code, 60) if isinstance(code, str) else "no reason given"
        raise (SourceBusy if reason in BUSY_CODES else SourceSearchError)(f"provider error: {reason}")
    return data


def _https(value: Any) -> str:
    if not isinstance(value, str) or len(value) > 1000 or any(char.isspace() for char in value):
        return ""
    try:
        parsed = urlsplit(value)
    except ValueError:
        return ""
    return value if parsed.scheme == "https" and parsed.hostname and not parsed.username and not parsed.password else ""


def _license_link(value: Any) -> str:
    if isinstance(value, str) and value.startswith("http://creativecommons.org/"):
        value = "https://" + value.removeprefix("http://")
    return _https(value)


def _meta(info: Mapping[str, Any], key: str) -> str:
    metadata = info.get("extmetadata")
    record = metadata.get(key) if isinstance(metadata, dict) else None
    value = record.get("value") if isinstance(record, dict) else None
    if not isinstance(value, str):
        return ""
    return clean_text(html.unescape(re.sub(r"<[^>]+>", " ", value)), 300)


def _commons_pages(http: httpx.Client, **query: str) -> list[dict[str, Any]]:
    data = _json(http, COMMONS_API, {
        "action": "query", "format": "json", "formatversion": "2", "maxlag": "5", "prop": "imageinfo",
        "iiprop": "url|size|mime|extmetadata", "iiextmetadatafilter": "Artist|LicenseShortName|LicenseUrl|Restrictions",
        **query,
    })
    query_result = data.get("query", {})
    if not isinstance(query_result, dict):
        raise SourceSearchError("Wikimedia returned an invalid query result")
    pages = query_result.get("pages", [])
    if not isinstance(pages, list):
        raise SourceSearchError("Wikimedia returned an invalid page list")
    return sorted((page for page in pages if isinstance(page, dict)), key=lambda page: page.get("index") or 0)


def _commons_candidate(page: Mapping[str, Any]) -> Candidate | None:
    images = page.get("imageinfo", [])
    if not isinstance(images, list) or not images or not isinstance(images[0], dict):
        return None
    image = images[0]
    license_label = _meta(image, "LicenseShortName")
    source_url, page_url = _https(image.get("url")), _https(image.get("descriptionurl"))
    if not source_url or not page_url or not COMMONS_LICENSE.fullmatch(license_label):
        return None
    size = image.get("size")
    mime = image.get("mime")
    key, title = page.get("pageid"), page.get("title")
    if (not isinstance(size, int) or size < 12 or not isinstance(mime, str) or mime not in EXTENSIONS
            or not isinstance(key, int) or key < 1 or not isinstance(title, str) or not title):
        return None
    width = image.get("width") if isinstance(image.get("width"), int) else None
    height = image.get("height") if isinstance(image.get("height"), int) else None
    duration = float(image["duration"]) if isinstance(image.get("duration"), (int, float)) else None
    return Candidate(
        site="wikimedia", key=str(key), title=title, page_url=page_url,
        source_url=source_url, author=_meta(image, "Artist"), license=license_label,
        license_url=_license_link(_meta(image, "LicenseUrl")), mime=mime, bytes=size,
        restrictions=_meta(image, "Restrictions"), width=width, height=height, duration=duration,
    )


def search_commons(http: httpx.Client, topic: str, media: str, limit: int) -> list[Candidate]:
    query = f"{topic} filetype:video" if media == "video" else topic
    pages = _commons_pages(http, generator="search", gsrsearch=query, gsrnamespace="6", gsrlimit=str(limit))
    candidates = (_commons_candidate(page) for page in pages)
    return [candidate for candidate in candidates if candidate is not None and candidate.mime in MIMES[media]][:limit]


def search_openverse(http: httpx.Client, topic: str, limit: int) -> list[Candidate]:
    data = _json(http, OPENVERSE_API, {"q": topic, "page_size": str(limit),
                                     "license": ",".join(OPENVERSE_LICENSES)})
    rows = data.get("results")
    if not isinstance(rows, list):
        raise SourceSearchError("Openverse returned no results field")
    candidates = []
    for row in rows:
        if not isinstance(row, dict):
            continue
        page_url = _https(row.get("foreign_landing_url"))
        license_code = row.get("license")
        if not page_url or license_code not in OPENVERSE_LICENSES:
            continue
        title = clean_text(row.get("title"), 200) or "Untitled image"
        candidates.append(Candidate(
            site=clean_site(str(row.get("source") or "openverse")), title=title, page_url=page_url,
            source_url=_https(row.get("url")), author=clean_text(row.get("creator"), 200),
            license=clean_text(f"{license_code.upper()} {row.get('license_version') or ''}", 50),
            license_url=_license_link(row.get("license_url")), key=str(row.get("id") or ""),
        ))
    return candidates[:limit]


def stage_commons(http: httpx.Client, title: str, folder: Path, topic: str) -> tuple[Candidate, Path]:
    """Stage an operator-selected file with its source sidecar. Downloads stay in the local inbox."""
    title = title.strip()
    if not title.startswith("File:") or len(title) > 300 or "|" in title:
        raise SourceSearchError("supply one exact Wikimedia title beginning with File:")
    pages = _commons_pages(http, titles=title)
    candidate = _commons_candidate(pages[0]) if pages else None
    if candidate is None:
        raise SourceSearchError("no supported original with an eligible license label")
    if candidate.bytes is None or candidate.bytes > MAX_BYTES:
        raise SourceSearchError("original exceeds the worker's 10 MiB intake limit")
    parsed = urlsplit(candidate.source_url)
    if parsed.netloc != "upload.wikimedia.org" or not parsed.path.startswith("/wikipedia/commons/"):
        raise SourceSearchError("original URL is outside the Wikimedia Commons upload host")
    folder = folder.resolve()
    dest = folder / f"commons-{candidate.key}"
    if dest.exists():
        raise SourceSearchError(f"{dest} already exists")
    data = bytearray()
    try:
        with http.stream("GET", candidate.source_url, follow_redirects=False) as response:
            response.raise_for_status()
            for chunk in response.iter_bytes(chunk_size=65_536):
                if len(data) + len(chunk) > MAX_BYTES:
                    raise SourceSearchError("download exceeds the worker's 10 MiB intake limit")
                data.extend(chunk)
    except httpx.HTTPStatusError as error:
        raise SourceSearchError(f"original download returned HTTP {error.response.status_code}") from None
    except httpx.RequestError as error:
        raise SourceSearchError(f"original download failed ({type(error).__name__})") from None
    if len(data) != candidate.bytes or sniff_mime(data) != candidate.mime:
        raise SourceSearchError("download size or file type differs from the reported original")

    folder.mkdir(parents=True, exist_ok=True)
    name = f"original.{EXTENSIONS[candidate.mime]}"
    metadata = json.dumps({
        "site": candidate.site, "source_url": candidate.source_url, "page_url": candidate.page_url,
        "author": candidate.author, "license": " ".join(filter(None, (candidate.license, candidate.license_url))),
        "topic_hint": clean_text(topic, 120) or clean_text(title.removeprefix("File:"), 120),
    }, ensure_ascii=False, indent=2) + "\n"
    # Intake skips hidden directories, so it only sees the completed file and sidecar together.
    with TemporaryDirectory(prefix=".stage-", dir=folder) as temp:
        package = Path(temp) / "package"
        package.mkdir()
        (package / name).write_bytes(data)
        (package / f"{name}.json").write_text(metadata, encoding="utf-8")
        try:
            package.rename(dest)
        except FileExistsError:
            raise SourceSearchError(f"{dest} already exists") from None
    return candidate, dest / name
