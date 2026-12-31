"""Supabase implementation of Store over PostgREST + Storage (service role, httpx)."""
from __future__ import annotations

import sys
import time
from collections.abc import Callable, Sequence
from datetime import datetime, timedelta
from typing import Any
from urllib.parse import quote

import httpx

from .. import vocab
from ..timeutil import iso, parse_iso, utcnow
from .base import SOURCES_BUCKET, Loans, Row, StoreError, remember_loans
from .drive_references import DriveReferences, reference_hash

MAX_DOWNLOAD_BYTES = 12_000_000
_RETRY_STATUSES = {500, 502, 503, 504}
TEMPLATE_SOURCE_LIMIT = 100  # newest used sources of one meme template read for its caption examples


def _in(values: Sequence[str]) -> str:
    return "in.(" + ",".join('"' + str(v).replace('"', "") + '"' for v in values) + ")"


def _batches(values: Sequence[str], size: int) -> list[Sequence[str]]:
    return [values[i:i + size] for i in range(0, len(values), size)]


def _safe_detail(response: httpx.Response) -> str:
    try:
        body = response.json()
    except ValueError:
        return ""
    if not isinstance(body, dict):
        return ""
    parts = [str(body.get(k, "")) for k in ("code", "error", "message") if body.get(k)]
    return " ".join(parts)[:200]


def auth_headers(key: str) -> dict[str, str]:
    """New keys (sb_secret_/sb_publishable_) go only in `apikey`: they aren't JWTs, and Supabase says not to send them
    as a Bearer token. The legacy service_role JWT keeps both headers."""
    headers = {"apikey": key, "User-Agent": "stickerworker/0.1"}
    if not key.startswith("sb_"):
        headers["Authorization"] = f"Bearer {key}"
    return headers


class SupabaseStore:
    kind = "supabase"

    def __init__(self, url: str, key: str, *, transport: httpx.BaseTransport | None = None,
                 timeout: float = 30.0, sleep: Callable[[float], None] = time.sleep,
                 reference_drive: DriveReferences | None = None, write_references_to_drive: bool = False) -> None:
        base = url.rstrip("/")
        if not (base.startswith("https://") or base.startswith(("http://localhost", "http://127.0.0.1"))):
            raise StoreError("SUPABASE_URL must be an https:// URL")
        if not key:
            raise StoreError("SUPABASE_SECRET_KEY is not set")
        self._http = httpx.Client(base_url=base, timeout=timeout, transport=transport, headers=auth_headers(key))
        self._sleep = sleep
        self.reference_drive = reference_drive
        self.write_references_to_drive = write_references_to_drive
        self._loans: Loans = {}

    def close(self) -> None:
        self._http.close()
        if self.reference_drive is not None:
            self.reference_drive.close()

    # ------------------------------------------------------------ transport
    def _call(self, method: str, path: str, *, params: dict[str, str] | None = None, json_body: Any = None,
              content: bytes | None = None, headers: dict[str, str] | None = None) -> httpx.Response:
        for attempt in range(3):
            try:
                response = self._http.request(method, path, params=params, json=json_body,
                                              content=content, headers=headers)
            except httpx.TransportError as error:
                if attempt == 2:
                    raise StoreError(f"{method} {path}: {type(error).__name__}") from None
                self._sleep(1.5 * (attempt + 1))
                continue
            if response.status_code < 300:
                return response
            if response.status_code in _RETRY_STATUSES and attempt < 2:
                self._sleep(1.5 * (attempt + 1))
                continue
            raise StoreError(f"{method} {path} -> HTTP {response.status_code} {_safe_detail(response)}".strip())
        raise StoreError(f"{method} {path}: retries exhausted")

    def _select(self, table: str, params: dict[str, str]) -> list[Row]:
        data = self._call("GET", f"/rest/v1/{table}", params=params).json()
        return data if isinstance(data, list) else []

    def _select_all(self, table: str, params: dict[str, str], cap: int = 20_000, page: int = 1000) -> list[Row]:
        rows: list[Row] = []
        while len(rows) < cap:
            chunk = self._select(table, {**params, "limit": str(min(page, cap - len(rows))),
                                         "offset": str(len(rows))})
            rows.extend(chunk)
            if len(chunk) < page:
                break
        return rows

    def _count(self, table: str, params: dict[str, str]) -> int:
        response = self._call("GET", f"/rest/v1/{table}", params={"select": "id", **params, "limit": "1"},
                              headers={"Prefer": "count=exact"})
        total = response.headers.get("content-range", "").rsplit("/", 1)[-1]
        return int(total) if total.isdigit() else len(response.json())

    def _insert(self, table: str, rows: Sequence[Row], *, returning: bool = True, on_conflict: str | None = None,
                ignore_duplicates: bool = False, merge: bool = False) -> list[Row]:
        prefer = ["return=representation" if returning else "return=minimal"]
        if ignore_duplicates:
            prefer.append("resolution=ignore-duplicates")
        if merge:
            prefer.append("resolution=merge-duplicates")
        response = self._call("POST", f"/rest/v1/{table}", params={"on_conflict": on_conflict} if on_conflict else None,
                              json_body=list(rows), headers={"Prefer": ",".join(prefer)})
        return response.json() if returning and response.content else []

    def _update(self, table: str, filters: dict[str, str], fields: Row, returning: bool = False) -> list[Row]:
        response = self._call("PATCH", f"/rest/v1/{table}", params=filters, json_body=fields,
                              headers={"Prefer": "return=representation" if returning else "return=minimal"})
        return response.json() if returning and response.content else []

    # ------------------------------------------------------------ reference data
    def load_settings(self) -> dict[str, Any]:
        return {row["key"]: row["value"] for row in self._select("settings", {"select": "key,value"})}

    def protected_people(self) -> list[str]:
        return [row["name"] for row in self._select("protected_people", {"select": "name"}) if row.get("name")]

    def takedowns(self) -> list[Row]:
        return self._select_all("takedowns", {"select": "sha256,phash,source_url"})

    # ------------------------------------------------------------ sources
    def _queue_filters(self, status: str, by_score: bool) -> dict[str, str]:
        order = "prescreen_score.desc.nullslast,collected_at.asc" if by_score else "collected_at.asc"
        return {"select": "*", "status": f"eq.{status}", "attempts": "lt.5",
                "or": f'(locked_until.is.null,locked_until.lt."{iso(utcnow())}")', "order": order}

    def _queue_scope(self, topic: str, animated: bool | None) -> dict[str, str]:
        filters = {"topic_hint": f"eq.{topic}"} if topic else {}
        if animated is True:
            filters["and"] = "(or(frames.gt.1,mime.like.video/*))"
        elif animated is False:
            filters.update(frames="lte.1", mime="not.like.video/*")
        return filters

    def claim_sources(self, status: str, next_status: str, limit: int, lease_seconds: int,
                      by_score: bool = False, *, topic: str = "", animated: bool | None = None) -> list[Row]:
        if not by_score and not topic and animated is None:
            rows = self._call("POST", "/rest/v1/rpc/claim_sources", json_body={
                "p_status": status, "p_next": next_status, "p_limit": limit,
                "p_lease_seconds": lease_seconds}).json()
            return remember_loans(self._loans, rows if isinstance(rows, list) else [])
        # The RPC does not support score ordering or a topic filter.
        claimed: list[Row] = []
        now = utcnow()
        lease = iso(now + timedelta(seconds=lease_seconds))
        for row in self.peek_sources(status, limit, by_score, topic=topic, animated=animated):
            filters = {"id": f"eq.{row['id']}", "status": f"eq.{status}", "attempts": f"eq.{row['attempts']}",
                       "or": f'(locked_until.is.null,locked_until.lt."{iso(now)}")'}
            filters.update(self._queue_scope(topic, animated))
            updated = self._update("source_images", filters,
                {"status": next_status, "locked_until": lease, "attempts": row["attempts"] + 1}, returning=True)
            claimed.extend(updated[:1])
        return remember_loans(self._loans, claimed)

    def claim_row(self, row: Row, status: str, next_status: str, lease_seconds: int) -> Row | None:
        now = utcnow()
        filters = {"id": f"eq.{row['id']}", "status": f"eq.{status}", "attempts": f"eq.{row['attempts']}",
                   "or": f'(locked_until.is.null,locked_until.lt."{iso(now)}")'}
        updated = self._update("source_images", filters, {
            "status": next_status, "locked_until": iso(now + timedelta(seconds=lease_seconds)),
            "attempts": row["attempts"] + 1}, returning=True)
        return remember_loans(self._loans, updated)[0] if updated else None

    def peek_sources(self, status: str, limit: int, by_score: bool = False, *, topic: str = "",
                     animated: bool | None = None) -> list[Row]:
        filters = {**self._queue_filters(status, by_score), **self._queue_scope(topic, animated), "limit": str(limit)}
        return self._select("source_images", filters)

    def update_source(self, source_id: str, fields: Row) -> None:
        """A picture this run has on loan is only saved while it is still as it was lent out. When the loan ran out in
        the meantime, an admin may have answered it or another run may have taken it; a takedown never waits."""
        loan = self._loans.get(source_id)
        if loan is None:
            self._update("source_images", {"id": f"eq.{source_id}"}, fields)
            return
        status, until = loan
        saved = self._update("source_images", {"id": f"eq.{source_id}", "status": f"eq.{status}",
                                               "locked_until": f"eq.{until}", "select": "id"}, fields, returning=True)
        if "locked_until" in fields:  # handed back, or left waiting until then
            del self._loans[source_id]
        if not saved:
            print(f"warning: source {source_id} was changed while this run had it; that change stays", file=sys.stderr)

    def reclaim_stale(self, status: str, back_to: str) -> int:
        now = iso(utcnow())
        stale = self._select("source_images", {"select": "id,attempts", "status": f"eq.{status}",
                                               "locked_until": f"lt.{now}", "limit": "500"})
        # An admin may answer one of these, or another run take it, while the ones before it are written.
        return sum(len(self._update("source_images", {"id": f"eq.{row['id']}", "status": f"eq.{status}",
                                                      "locked_until": f"lt.{now}", "select": "id"},
                                    {"status": back_to, "locked_until": None,
                                     "attempts": max(0, int(row.get("attempts", 1)) - 1)}, returning=True))
                   for row in stale)

    def insert_source(self, row: Row) -> Row | None:
        rows = self._insert("source_images", [row], on_conflict="sha256", ignore_duplicates=True)
        return rows[0] if rows else None

    def existing_sha256(self, hashes: Sequence[str]) -> set[str]:
        found: set[str] = set()
        for batch in _batches(list(hashes), 50):
            found |= {r["sha256"] for r in self._select("source_images", {"select": "sha256", "sha256": _in(batch)})}
        return found

    def source_outcomes(self, since: datetime) -> list[Row]:
        return self._select_all("source_images", {"select": "site,topic_hint,status,collector,collected_at",
                                                  "collected_at": f"gte.{iso(since)}", "order": "collected_at.desc"})

    def source_signals(self, since: datetime, limit: int) -> list[Row]:
        # `topic:analysis->>topic` returns only the analysis topic as text, not the whole analysis jsonb.
        return self._select_all("source_images", {
            "select": "id,site,collector,topic_hint,status,last_error,collected_at,category,mood,tags,kind,mime,"
                      "frames,minors,topic:analysis->>topic",
            "collected_at": f"gte.{iso(since)}", "order": "collected_at.desc,id.desc"}, cap=max(0, limit))

    def source(self, source_id: str) -> Row:
        # prescreen.new_caption reads a near-identical source's OCR words; only LocalStore had this read before
        # 2026-12-09, so on the live project that check raised AttributeError instead of comparing the captions.
        rows = self._select("source_images", {"select": "*", "id": f"eq.{source_id}", "limit": "1"})
        if not rows:
            raise StoreError("no such source")
        return rows[0]

    def source_meta(self, ids: Sequence[str]) -> list[Row]:
        rows: list[Row] = []
        for batch in _batches([i for i in dict.fromkeys(ids) if i], 50):
            rows += self._select("source_images", {"select": "id,mood,public_figure", "id": _in(batch)})
        return rows

    def existing_source_urls(self, urls: Sequence[str]) -> set[str]:
        found: set[str] = set()
        for batch in _batches([u for u in dict.fromkeys(urls) if u], 30):  # URLs are long: keep the query short
            found |= {r["source_url"] for r in self._select("source_images", {"select": "source_url",
                                                                              "source_url": _in(batch)})}
        return found

    def fingerprints(self, limit: int) -> list[tuple[str, str]]:
        # PostgREST caps each response at max-rows (1000 by default), so page up to `limit` per table;
        # a single limit=5000 request silently saw only the newest 1000.
        sources = self._select_all("source_images", {
            "select": "id,phash", "phash": "not.is.null", "status": "not.in.(rejected,failed)",
            "order": "collected_at.desc"}, cap=limit)
        stickers = self._select_all("stickers", {
            "select": "id,phash", "phash": "not.is.null", "status": "neq.rejected",
            "order": "created_at.desc"}, cap=limit)
        return [(f"source:{r['id']}", r["phash"]) for r in sources] + \
               [(f"sticker:{r['id']}", r["phash"]) for r in stickers]

    def window_fingerprints(self, limit: int) -> list[tuple[str, str, str]]:
        rows = self._select_all("source_images", {
            "select": "id,phash,windows:prescreen->>windows", "phash": "not.is.null",
            "status": "not.in.(rejected,failed)", "order": "collected_at.desc,id.desc"}, cap=limit)
        return [(r["id"], r["phash"], r.get("windows") or "") for r in rows]

    def refused_fingerprints(self, reasons: Sequence[str], limit: int) -> list[tuple[str, str]]:
        wanted = ",".join(f'last_error.like."{reason}"' if reason.endswith("*") else f'last_error.eq."{reason}"'
                          for reason in reasons)
        rows = self._select_all("source_images", {
            "select": "id,phash", "phash": "not.is.null", "status": "eq.rejected", "or": f"({wanted})",
            "order": "collected_at.desc,id.desc"}, cap=limit)
        return [(r["id"], r["phash"]) for r in rows]

    def pending_counts(self) -> dict[str, int]:
        return {status: self._count("source_images", {"status": f"eq.{status}", "attempts": "lt.5"})
                for status in ("new", "screened", "analyzed")}

    # ------------------------------------------------------------ files
    def reference_archive_record(self, path: str) -> Row:
        digest = reference_hash(path)
        if digest is None:
            raise StoreError("Reference does not have an eligible editorial source path")
        rows = self._select("source_images", {
            "select": "sha256,phash,source_url,page_url,status,mime,minors,nsfw", "storage_path": f"eq.{path}",
            "sha256": f"eq.{digest}", "limit": "1",
        })
        if not rows or rows[0]["status"] != "used" or rows[0]["minors"] is not False or rows[0]["nsfw"] != "none":
            raise StoreError("Choose a used general reference with no minors")
        return rows[0]

    def download(self, bucket: str, path: str) -> bytes:
        if bucket == SOURCES_BUCKET and self.reference_drive is not None and reference_hash(path) is not None:
            archived = self.reference_drive.download(path)
            if archived is not None:
                return archived
        data = self._call("GET", f"/storage/v1/object/{bucket}/{quote(path, safe='/')}").content
        if len(data) > MAX_DOWNLOAD_BYTES:
            raise StoreError("download exceeds size limit")
        return data

    def upload(self, bucket: str, path: str, data: bytes, content_type: str, cache_seconds: int = 3600) -> None:
        if (bucket == SOURCES_BUCKET and self.write_references_to_drive
                and self.reference_drive is not None and reference_hash(path) is not None):
            self.reference_drive.upload(path, data, content_type)
            return
        self._call("POST", f"/storage/v1/object/{bucket}/{quote(path, safe='/')}", content=data, headers={
            "Content-Type": content_type, "x-upsert": "true", "cache-control": f"max-age={cache_seconds}"})

    # ------------------------------------------------------------ stickers
    def insert_sticker(self, row: Row) -> Row:
        rows = self._insert("stickers", [row])
        if not rows:
            raise StoreError("sticker insert returned no row")
        return rows[0]

    def count_stickers_since(self, since: datetime) -> int:
        return self._count("stickers", {"created_at": f"gte.{iso(since)}"})

    def recent_captions(self, since: datetime, limit: int) -> list[Row]:
        return self._select("stickers", {
            "select": "caption,category,source_id", "rating": "eq.general", "status": "in.(published,draft)",
            "recipe": "in.(caption,cutout,remake,original)", "caption": "not.is.null",
            "created_at": f"gte.{iso(since)}",
            "order": "created_at.desc,id.desc", "limit": str(limit),
        })

    def template_captions(self, template: str, limit: int) -> list[Row]:
        # Two reads, like source_meta and stickers_by_id: the newest used sources whose analysis names this template
        # (a JSON path filter, no index needed at this size; one read per template per run), then their published
        # captions. Batches of ids are merged best first here.
        if not template or limit <= 0:
            return []
        sources = self._select("source_images", {
            "select": "id", "analysis->>template": f"eq.{template}", "status": "eq.used",
            "order": "collected_at.desc,id.desc", "limit": str(TEMPLATE_SOURCE_LIMIT)})
        rows: list[Row] = []
        for batch in _batches([str(r["id"]) for r in sources if r.get("id")], 50):
            rows += self._select("stickers", {
                "select": "caption,rating,quality,quality_score,published_at",
                "source_id": _in(batch), "status": "eq.published", "caption": "not.is.null",
                "recipe": "in.(caption,cutout,direct)",
                "order": "quality.desc.nullslast,quality_score.desc.nullslast,published_at.desc,id.desc",
                "limit": str(limit)})
        rows.sort(key=lambda r: str(r.get("published_at") or ""), reverse=True)
        rows.sort(key=lambda r: (-(r.get("quality") or 0), -(r.get("quality_score") or 0)))
        return rows[:limit]

    def sticker_counts(self) -> dict[str, int]:
        return {s: self._count("stickers", {"status": f"eq.{s}"})
                for s in ("published", "held", "hidden", "draft", "rejected", "taken_down")}

    def published_stickers(self, limit: int = 5000) -> list[Row]:
        # `topic` (migration 20261203000003) must be in the select: grouping.topic_key reads it to build the
        # topic-first series packs. Omit it and PostgREST returns None for every row, so no topic pack is ever
        # built on a live project even though the column is populated. (store/local.py selects * so it was fine.)
        return self._select_all("stickers", {
            "select": "id,kind,rating,category,quality,caption,language,tags,description,topic,trend_id,file_path,"
                      "published_at,created_at,status,source_id,sha256,phash,recipe,bytes,credit",
            "status": "eq.published", "order": "published_at.desc,id.desc"}, cap=limit)

    def stickers_by_id(self, ids: Sequence[str]) -> list[Row]:
        rows: list[Row] = []
        for batch in _batches(list(ids), 50):
            rows += self._select("stickers", {"select": "id,status,quality,kind,rating,category,topic,file_path,"
                                                        "source_id,sha256,phash,caption,language,tags,description,"
                                                        "recipe,bytes,published_at,quality_signals,credit",
                                              "id": _in(batch)})
        return rows

    def render_fingerprints(self, limit: int) -> list[tuple[str, str, str | None]]:
        rows = self._select_all("stickers", {
            "select": "id,render_phash,source_id", "render_phash": "not.is.null", "status": "in.(published,draft)",
            "order": "created_at.desc"}, cap=limit)
        return [(r["id"], r["render_phash"], r.get("source_id")) for r in rows]

    def has_stickers(self, source_id: str) -> bool:
        return self._count("stickers", {"source_id": f"eq.{source_id}", "status": "in.(published,draft,held)"}) > 0

    def sticker_sha_exists(self, sha256: str) -> bool:
        return self._count("stickers", {"sha256": f"eq.{sha256}"}) > 0

    # ------------------------------------------------------------ packs
    def packs(self) -> list[Row]:
        return self._select_all("packs", {"select": "*", "order": "created_at.asc"})

    def pack_items(self, pack_ids: Sequence[str]) -> list[Row]:
        rows: list[Row] = []
        for batch in _batches(list(pack_ids), 40):
            # A stable order keeps offset paging consistent (P14): without it PostgREST can repeat or drop rows
            # across pages.
            rows += self._select_all("pack_items", {"select": "pack_id,sticker_id,position", "pack_id": _in(batch),
                                                    "order": "pack_id.asc,position.asc"})
        return rows

    def pack_item_removals(self, pack_ids: Sequence[str]) -> list[Row]:
        rows: list[Row] = []
        for batch in _batches(pack_ids, 40):
            try:
                rows += self._select_all("pack_item_removals", {
                    "select": "pack_id,sticker_id", "pack_id": _in(batch),
                    "order": "pack_id.asc,sticker_id.asc",
                })
            except StoreError as error:
                if "HTTP 404 PGRST205" in str(error):
                    return []  # The add-only migration has not been applied to this project yet.
                raise
        return rows

    def insert_pack(self, row: Row) -> Row:
        rows = self._insert("packs", [row])
        if not rows:
            raise StoreError("pack insert returned no row")
        return rows[0]

    def update_pack(self, pack_id: str, fields: Row) -> None:
        self._update("packs", {"id": f"eq.{pack_id}"}, fields)

    def add_pack_items(self, rows: Sequence[Row], *, update_positions: bool = False) -> None:
        if rows:
            self._insert("pack_items", rows, returning=False, on_conflict="pack_id,sticker_id",
                         ignore_duplicates=not update_positions, merge=update_positions)

    def remove_pack_items(self, pack_id: str, sticker_ids: Sequence[str]) -> None:
        for batch in _batches(list(sticker_ids), 50):
            self._call("DELETE", "/rest/v1/pack_items", params={"pack_id": f"eq.{pack_id}", "sticker_id": _in(batch)})

    # ------------------------------------------------------------ trends
    def handnavigate_images(self, limit: int) -> list[Row]:
        select = ("id,source,topic_key,source_page_url,source_image_url,storage_path,sha256,mime_type,rights_status,"
                  "collected_at")
        try:
            # The library_pending view anti-joins source_images and filters switched-off topics server-side (P12),
            # so already-queued and disabled rows never eat the window and a big backlog drains across runs.
            return self._select_all("library_pending", {"select": select, "order": "collected_at.desc"}, cap=limit)
        except StoreError as error:
            # Before the view is migrated (or on a project without it) fall back to the plain newest-first read;
            # the caller still de-duplicates and topic-filters client-side, so nothing breaks.
            if "404" not in str(error) and "does not exist" not in str(error):
                raise
            return self._select_all("collected_images", {"select": select, "order": "collected_at.desc"}, cap=limit)

    def disabled_collection_topics(self) -> set[str]:
        rows = self._select("collection_topics", {"select": "key", "enabled": "is.false"})
        return {str(r["key"]) for r in rows if r.get("key")}

    def upsert_trends(self, rows: Sequence[Row]) -> int:
        if rows:
            self._insert("trends", rows, returning=False, on_conflict="day,title", merge=True)
        return len(rows)

    def active_trends(self, since: datetime) -> list[Row]:
        return self._select("trends", {"select": "*", "active": "is.true",
                                       "or": f'(created_at.gte."{iso(since)}",source.eq.owner)',
                                       "order": "score.desc", "limit": "60"})

    def deactivate_trends(self, before: datetime, sources: Sequence[str]) -> int:
        rows = self._update("trends", {"active": "is.true", "created_at": f"lt.{iso(before)}",
                                       "source": _in(sources)}, {"active": False}, returning=True)
        return len(rows)

    # ------------------------------------------------------------ ledger
    def log_ai_call(self, row: Row) -> None:
        try:
            self._insert("ai_calls", [row], returning=False)
        except StoreError as error:  # the ledger must not take the pipeline down
            print(f"warning: ai_calls insert failed: {error}", file=sys.stderr)

    def ai_usage_since(self, since: datetime) -> dict[str, int]:
        stamp = iso(since)
        # Sum the billed units of every HTTP-200 call (P13): a vision request can carry several images, and a batch
        # that fails normalization is still billed. Counting rows or analysed sources undercounts the daily cap.
        # The day's call volume is bounded by budgets (vision_per_day + text_per_day), so fetching the units column
        # and summing client-side is cheap and needs no aggregate RPC. Legacy rows without units count as one.
        def billed(purposes: Sequence[str]) -> int:
            rows = self._select_all("ai_calls", {"select": "units", "status": "eq.200", "purpose": _in(purposes),
                                                 "at": f"gte.{stamp}"})
            return sum(int(row.get("units") or 1) for row in rows)
        return {"vision": billed((vocab.VISION_PURPOSE, vocab.QUALITY_PURPOSE)), "text": billed(vocab.TEXT_PURPOSES)}

    def metadata_calls_since(self, since: datetime) -> int:
        """Successful metadata calls (any provider) since `since`, for the true per-day cap on pictures enriched."""
        rows = self._select_all("ai_calls", {"select": "units", "status": "eq.200",
                                             "purpose": "eq.metadata", "at": f"gte.{iso(since)}"})
        return sum(int(row.get("units") or 1) for row in rows)

    def provider_calls_since(self, provider: str, since: datetime) -> list[Row]:
        return self._select_all("ai_calls", {"select": "at,purpose,status,units,input_tokens,output_tokens",
                                             "provider": f"eq.{provider}", "at": f"gte.{iso(since)}",
                                             "order": "id.asc"})

    def restyle_candidates(self, reasons: Sequence[str], collectors: Sequence[str], limit: int) -> list[Row]:
        return self._select("source_images", {
            "select": "*", "status": "eq.rejected", "last_error": _in(reasons), "collector": _in(collectors),
            "analysis": "not.is.null", "real_person": "is.false", "minors": "is.false", "has_text": "is.false",
            "nsfw": "eq.none", "frames": "lte.1", "mime": "not.like.video/*", "prescreen->restyled": "is.null",
            "order": "sticker_score.desc.nullslast,collected_at.desc,id.asc", "limit": str(limit)})

    def planned_collection_images(self, plan_date: str) -> int:
        rows = self._select_all("collection_queue", {"select": "image_limit", "plan_date": f"eq.{plan_date}",
                                                    "status": "neq.CANCELLED", "cancel_requested": "is.false"})
        return sum(int(r.get("image_limit") or 0) for r in rows)

    def recent_collection_topics(self, since: datetime) -> list[str]:
        rows = self._select_all("collection_queue", {"select": "topics", "created_at": f"gte.{iso(since)}"}, cap=2000)
        return [topic for r in rows for topic in (r.get("topics") or [])]

    def insert_collection_jobs(self, rows: Sequence[Row]) -> int:
        if rows:
            self._insert("collection_queue", rows, returning=False)
        return len(rows)

    def start_run(self, stage: str) -> int | None:
        rows = self._insert("worker_runs", [{"stage": stage}])
        return rows[0]["id"] if rows else None

    def finish_run(self, run_id: int | None, ok: bool, summary: Row) -> None:
        if run_id is not None:
            self._update("worker_runs", {"id": f"eq.{run_id}"},
                         {"finished_at": iso(utcnow()), "ok": ok, "summary": summary})

    def last_run_at(self, stage: str) -> datetime | None:
        rows = self._select("worker_runs", {"select": "started_at", "stage": f"eq.{stage}", "ok": "is.true",
                                            "order": "started_at.desc", "limit": "1"})
        return parse_iso(rows[0]["started_at"]) if rows else None

    # ------------------------------------------------------------ the GPT editor (editor/, on the owner's VPS)
    def sources_missing_metadata(self, limit: int, *, backfill: bool = True) -> list[Row]:
        """Analyzed/used pictures that have an analysis but no `analysis.metadata` yet (ai/metadata.py).
        backfill: the ones that already became stickers first (so live search improves first), else newest first.
        A user's own upload is left out: it never goes to a free tier that may train on it."""
        params = {"select": "id,storage_path,mime,analysis,status",
                  "status": "in.(analyzed,used)", "analysis": "not.is.null",
                  "analysis->metadata": "is.null", "collector": "neq.creator", "limit": str(limit),
                  "order": "collected_at.desc,id.asc" if not backfill else "status.asc,collected_at.desc,id.asc"}
        return self._select("source_images", params)

    def stickers_of_source(self, source_id: str) -> list[Row]:
        return self._select("stickers", {"select": "id,tags,status,rating", "source_id": f"eq.{source_id}",
                                         "status": "in.(published,draft,held,hidden)"})

    def editor_requests(self, limit: int) -> list[Row]:
        """Pictures whose caption request waits in the mailbox (editor/mailbox.py), oldest first."""
        return self._select("source_images", {
            "select": "id,storage_path,mime,analysis", "status": "eq.analyzed",
            "analysis->editor->>state": "eq.wanted", "order": "collected_at.asc,id.asc", "limit": str(limit)})

    def answer_editor_request(self, source_id: str, analysis: Row) -> bool:
        """Store the answer and lift the worker's wait, only while the picture is still waiting for it (the worker may
        have stopped waiting and moved on). Returns whether it was stored."""
        rows = self._update("source_images", {"id": f"eq.{source_id}", "status": "eq.analyzed",
                                              "analysis->editor->>state": "eq.wanted"},
                            {"analysis": analysis, "locked_until": None}, returning=True)
        return bool(rows)

    def stickers_for_review(self, since: datetime, limit: int) -> list[Row]:
        """Published stickers made since then, oldest first, for the daily review."""
        return self._select_all("stickers", {
            "select": "id,file_path,kind,rating,category,caption,created_at,quality_signals",
            "status": "eq.published", "created_at": f"gte.{iso(since)}", "order": "created_at.asc,id.asc"},
            cap=limit)

    def set_quality_signals(self, sticker_id: str, signals: Row) -> None:
        self._update("stickers", {"id": f"eq.{sticker_id}"}, {"quality_signals": signals})

    def set_sticker_tags(self, sticker_id: str, tags: Sequence[str]) -> None:
        # The database rebuilds stickers.search_text from tags, so metadata search words become searchable.
        self._update("stickers", {"id": f"eq.{sticker_id}"}, {"tags": list(tags)})

    def stickers_missing_details(self, limit: int, *, columns: bool = True) -> list[Row]:
        params = {"select": "id,rating,source_id", "status": "eq.published", "source_id": "not.is.null",
                  "order": "published_at.asc,id.asc"}
        if columns:
            params["select"] += ",film,dialogue,song,era,occasion,reaction,situation,picture_text"
            params["details_at"] = "is.null"
        return self._select_all("stickers", params, cap=limit)

    def source_analyses(self, ids: Sequence[str]) -> list[Row]:
        rows: list[Row] = []
        for batch in _batches([i for i in dict.fromkeys(ids) if i], 50):
            rows += self._select("source_images", {"select": "id,analysis,public_figure", "id": _in(batch)})
        return rows

    def set_sticker_details(self, sticker_id: str, fields: Row) -> None:
        self._update("stickers", {"id": f"eq.{sticker_id}"}, fields)

    def sticker_films(self) -> list[Row]:
        return self._select_all("stickers", {"select": "id,film,film_confidence", "status": "eq.published",
                                             "film": "not.is.null", "order": "id.asc"})

    def title_check(self, kind: str, name: str) -> Row | None:
        rows = self._select("title_checks", {"select": "candidates,checked_at", "kind": f"eq.{kind}",
                                             "name": f"eq.{name}", "limit": "1"})
        return rows[0] if rows else None

    def save_title_check(self, row: Row) -> None:
        self._insert("title_checks", [row], returning=False, on_conflict="kind,name", merge=True)

    def hide_sticker(self, sticker_id: str, reason: str, note: str) -> None:
        self._update("stickers", {"id": f"eq.{sticker_id}", "status": "eq.published"},
                     {"status": "hidden", "hidden_reason": reason[:64], "hidden_at": iso(utcnow()),
                      "review_note": note})

    def stickers_missing_embedding(self, limit: int) -> list[Row]:
        """Published stickers with a caption and no embedding yet (an anti-join, filtered in Python: the embedded
        sticker_embeddings array is empty when none exists)."""
        rows = self._select("stickers", {
            "select": "id,caption,category,status,published_at,sticker_embeddings(sticker_id)",
            "status": "eq.published", "caption": "not.is.null",
            "or": "(credit->>site.is.null,credit->>site.neq.community)",
            "order": "published_at.desc,id.desc", "limit": str(max(limit * 5, 200))})
        out = []
        for r in rows:
            if r.get("sticker_embeddings") or not (r.get("caption") or "").strip():
                continue
            r.pop("sticker_embeddings", None)
            out.append(r)
            if len(out) >= limit:
                break
        return out

    def set_sticker_embedding(self, sticker_id: str, model: str, vector: Sequence[float]) -> None:
        vec = [float(x) for x in vector]
        self._insert("sticker_embeddings",
                     [{"sticker_id": sticker_id, "model": model, "dim": len(vec), "vector": vec}],
                     returning=False, on_conflict="sticker_id", merge=True)

    def caption_embeddings(self, limit: int, *, category: str | None = None) -> list[Row]:
        params = {"select": "sticker_id,vector,stickers!inner(caption,category,status,published_at)",
                  "stickers.status": "eq.published", "order": "created_at.desc", "limit": str(limit)}
        if category:
            params["stickers.category"] = f"eq.{category}"
        rows = self._select("sticker_embeddings", params)
        out = []
        for r in rows:
            sticker = r.get("stickers") or {}
            out.append({"sticker_id": r.get("sticker_id"), "caption": sticker.get("caption"),
                        "category": sticker.get("category"), "vector": r.get("vector") or []})
        return out

    def embedding_calls_since(self, since: datetime) -> int:
        rows = self._select_all("ai_calls", {"select": "units", "status": "eq.200",
                                             "purpose": "eq.embedding", "at": f"gte.{iso(since)}"})
        return sum(int(row.get("units") or 1) for row in rows)

    def refresh_sticker_uses(self) -> int:
        # One call: the database sums the last 7 days and deletes counts older than 30 (service role only).
        return int(self._call("POST", "/rest/v1/rpc/refresh_sticker_uses", json_body={}).json() or 0)
