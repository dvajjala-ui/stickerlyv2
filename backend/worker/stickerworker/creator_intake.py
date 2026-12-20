"""Service-only bridge from private creator uploads to the normal source queue."""
from __future__ import annotations

import hashlib
import io
import re
from urllib.parse import urlsplit
from uuid import UUID

from PIL import Image

from .imaging.encode import STATIC_LIMIT, encode_static
from .imaging.metrics import phash_hex
from .pipeline.fingerprints import TakedownIndex
from .store.base import StoreError
from .store.supabase import SupabaseStore


def clean_static(raw: bytes) -> tuple[bytes, str, str]:
    if (len(raw) > STATIC_LIMIT or raw[:4] != b"RIFF" or raw[8:12] != b"WEBP"
            or int.from_bytes(raw[4:8], "little") != len(raw) - 8
            or (raw[12:16] == b"VP8X" and raw[20:21] and raw[20] & 2)):
        raise ValueError("expected static WebP")
    with Image.open(io.BytesIO(raw), formats=["WEBP"]) as src:
        if src.size != (512, 512) or src.n_frames != 1:
            raise ValueError("expected one 512x512 frame")
        rgba = src.convert("RGBA")
        rgba.info.clear()
        clean = encode_static(rgba)
        before = phash_hex(rgba)
    with Image.open(io.BytesIO(clean)) as staged:
        return clean, before, phash_hex(staged)


def valid_credit(url: str | None) -> bool:
    # Credit is display-only. Never fetch a URL supplied by a creator.
    if url is None:
        return True
    if not url.isascii() or "\\" in url or not url.isprintable() or " " in url:
        return False
    parts = urlsplit(url)
    return parts.scheme == "https" and bool(re.fullmatch(r"(?:[a-zA-Z0-9-]+\.)+[a-zA-Z]{2,63}", parts.netloc))


def ingest_submissions(store: SupabaseStore, limit: int = 10) -> dict[str, int]:
    counts = dict.fromkeys(("queued", "rejected", "skipped", "errors"), 0)
    if not 1 <= limit <= 50:
        raise ValueError("creator intake limit must be 1..50")
    pending = store._call("POST", "/rest/v1/rpc/pending_creator_uploads", json_body={"p_limit": limit}).json()
    if not pending:
        return counts
    blocked = TakedownIndex(store.takedowns())
    for row in pending:
        key = str(UUID(row["id"]))
        params = {"p_id": key, "p_original": None, "p_sha": None, "p_phash": None, "p_bytes": None}
        try:
            raw = store.download("submissions", key + ".webp")
            original = hashlib.sha256(raw).hexdigest()
            url = row["source_url"]
            try:
                if not valid_credit(url):
                    raise ValueError("invalid source credit")
                clean, before, after = clean_static(raw)
            except (OSError, ValueError, Image.DecompressionBombError, EOFError):
                pass  # Finalize as rejected. The private original is never deleted here.
            else:
                digest = hashlib.sha256(clean).hexdigest()
                if not (blocked.match(sha256=original, phash=before, url=url)
                        or blocked.match(sha256=digest, phash=after)):
                    store.upload("sources", f"creators/{key}/{digest}.webp", clean, "image/webp")
                    params.update(p_original=original, p_sha=digest, p_phash=after, p_bytes=len(clean))
            result = store._call("POST", "/rest/v1/rpc/finish_creator_upload", json_body=params).json()
            counts[result] += 1
        except StoreError:
            counts["errors"] += 1  # transport/storage failure leaves the reservation retryable
    return counts
