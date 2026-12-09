"""Read-only smoke test of the live Discover API as an anonymous app user.

Run:  python tools/discover_smoke.py           (reads SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY from .env)
It only reads. It never files a report and never prints the key. Exit code 1 when a check fails.

What it proves, with the same key the app ships with:
- the feed, pack list, search and pack-sticker calls answer and have the fields the app parses;
- a general request never returns an adult row, and nothing unpublished is visible;
- the worker's tables (sources, reports, settings, queue, runs) are closed to the app key;
- a published sticker's file downloads and is a WebP within WhatsApp's size limit;
- the 8 Dec functions (search_stickers_v2, search_packs, related_*, pack_previews) are reported as present or absent.
"""
from __future__ import annotations

import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
STICKER_FIELDS = {"id", "kind", "rating", "file_path"}
PACK_FIELDS = {"id", "title", "kind", "rating", "sticker_count"}
CLOSED_TABLES = ("source_images", "reports", "settings", "worker_runs", "collection_queue", "collected_images",
                 "collection_topics", "collection_jobs", "collection_runs", "blocked_fingerprints")
NEW_RPCS = {
    "search_stickers_v2": {"q": "drama", "include_adult": False, "p_category": None, "p_kind": None, "max_rows": 5, "p_offset": 0},
    "search_packs": {"q": "office", "include_adult": False, "p_category": None, "p_kind": None, "max_rows": 5},
}


def load_env() -> tuple[str, str]:
    values = dict(os.environ)
    env = ROOT / ".env"
    if env.exists():
        for line in env.read_text(encoding="utf-8").splitlines():
            if "=" in line and not line.lstrip().startswith("#"):
                key, _, value = line.partition("=")
                values.setdefault(key.strip(), value.strip().strip('"').strip("'"))
    url, key = values.get("SUPABASE_URL", "").rstrip("/"), values.get("SUPABASE_PUBLISHABLE_KEY", "")
    if not url or not key:
        sys.exit("SUPABASE_URL / SUPABASE_PUBLISHABLE_KEY missing (.env)")
    return url, key


class Api:
    def __init__(self, base: str, key: str):
        self.base, self.key = base, key

    def call(self, path: str, params: dict | None = None, body: dict | None = None, raw: bool = False):
        url = f"{self.base}{path}" + ("?" + urllib.parse.urlencode(params) if params else "")
        data = json.dumps(body).encode() if body is not None else None
        request = urllib.request.Request(url, data=data, method="POST" if data is not None else "GET")
        if not raw:
            request.add_header("apikey", self.key)
            request.add_header("Authorization", f"Bearer {self.key}")
        if data is not None:
            request.add_header("Content-Type", "application/json")
        try:
            with urllib.request.urlopen(request, timeout=25) as response:
                payload = response.read()
                return response.status, (payload if raw else json.loads(payload or b"null"))
        except urllib.error.HTTPError as error:
            payload = error.read()
            try:
                return error.code, json.loads(payload)
            except ValueError:
                return error.code, payload[:200]


def main() -> int:
    api = Api(*load_env())
    failures: list[str] = []
    notes: list[str] = []

    def check(name: str, ok: bool, detail: str = "") -> None:
        print(("PASS  " if ok else "FAIL  ") + name + (f"  ({detail})" if detail else ""))
        if not ok:
            failures.append(name)

    def closed(status: int, rows) -> bool:
        return status in (401, 403, 404) or rows == []

    status, feed = api.call("/rest/v1/discover_stickers",
                            {"select": "*", "order": "published_at.desc", "limit": 200, "rating": "eq.general"})
    check("feed answers", status == 200 and isinstance(feed, list), f"HTTP {status}")
    feed = feed if isinstance(feed, list) else []
    check("feed rows have the app's fields", all(STICKER_FIELDS <= set(row) for row in feed))
    check("general feed has no adult row", all(row.get("rating") == "general" for row in feed))

    status, everything = api.call("/rest/v1/discover_stickers", {"select": "id,rating,kind,category", "limit": 1000})
    everything = everything if isinstance(everything, list) else []
    adult = [row for row in everything if row.get("rating") == "adult"]
    moving = [row for row in everything if row.get("kind") == "animated"]
    notes.append(f"catalogue: {len(everything)} stickers, {len(adult)} adult, {len(moving)} moving")

    status, rows = api.call("/rest/v1/stickers", {"select": "id,status", "status": "neq.published", "limit": 5})
    check("unpublished stickers are not readable", closed(status, rows), f"HTTP {status}")
    status, rows = api.call("/rest/v1/packs", {"select": "id,status", "status": "neq.published", "limit": 5})
    check("unpublished packs are not readable", closed(status, rows), f"HTTP {status}")
    for table in CLOSED_TABLES:
        status, rows = api.call(f"/rest/v1/{table}", {"select": "*", "limit": 1})
        check(f"{table} is closed to the app key", closed(status, rows), f"HTTP {status}")
    # pack_items is public for published packs only ("published pack items are public", core migration).
    status, items = api.call("/rest/v1/pack_items", {"select": "pack_id", "limit": 1000})
    items = items if isinstance(items, list) else []
    item_packs = sorted({row.get("pack_id") for row in items if row.get("pack_id")})
    shown = []
    if item_packs:
        status_p, shown = api.call("/rest/v1/packs", {"select": "id,status", "id": f"in.({','.join(item_packs)})"})
        shown = shown if isinstance(shown, list) else []
    check("pack_items shows only published packs' items",
          status in (200, 401, 403, 404) and all(p.get("status") == "published" for p in shown)
          and len(shown) == len(item_packs), f"HTTP {status}, {len(items)} rows from {len(item_packs)} packs")

    status, packs = api.call("/rest/v1/discover_packs", {"select": "*", "order": "updated_at.desc", "limit": 100})
    check("pack list answers", status == 200 and isinstance(packs, list), f"HTTP {status}")
    packs = packs if isinstance(packs, list) else []
    check("pack rows have the app's fields", all(PACK_FIELDS <= set(row) for row in packs))
    notes.append(f"published packs: {len(packs)}")
    general_pack = next((p for p in packs if p.get("rating") == "general"), None)
    if general_pack:
        status, members = api.call("/rest/v1/rpc/discover_pack_stickers", body={"p_pack": general_pack["id"]})
        check("pack stickers answer", status == 200 and isinstance(members, list) and len(members) > 0, f"HTTP {status}")

    for word in ("drama", "office", "chai"):
        status, found = api.call("/rest/v1/rpc/search_stickers", body={"q": word, "include_adult": False, "max_rows": 20})
        ok = status == 200 and isinstance(found, list)
        check(f"search '{word}' answers without adult rows", ok and all(r.get("rating") == "general" for r in found),
              f"HTTP {status}, {len(found) if ok else found} rows")
    status, blank = api.call("/rest/v1/rpc/search_stickers", body={"q": "   ", "include_adult": False, "max_rows": 20})
    check("blank search returns nothing", status == 200 and blank == [], f"HTTP {status}")
    status, hostile = api.call("/rest/v1/rpc/search_stickers", body={"q": "%_';--", "include_adult": False, "max_rows": 20})
    check("wildcard and quote characters in a search are harmless", status == 200 and isinstance(hostile, list), f"HTTP {status}")

    if feed:
        path = feed[0]["file_path"]
        status, blob = api.call("/storage/v1/object/public/stickers/" + urllib.parse.quote(path), raw=True)
        is_webp = isinstance(blob, bytes) and blob[:4] == b"RIFF" and blob[8:12] == b"WEBP"
        limit = 500_000 if feed[0].get("kind") == "animated" else 100_000
        check("a published sticker downloads as WebP within the size limit", status == 200 and is_webp and len(blob) <= limit,
              f"HTTP {status}, {len(blob) if isinstance(blob, bytes) else 0} bytes")

    for name, body in NEW_RPCS.items():
        status, rows = api.call(f"/rest/v1/rpc/{name}", body=body)
        if status == 404:
            notes.append(f"{name}: not on the server yet (the app falls back)")
        else:
            check(f"{name} answers without adult rows",
                  status == 200 and isinstance(rows, list) and all(r.get("rating") == "general" for r in rows), f"HTTP {status}")
    status, rows = api.call("/rest/v1/rpc/search_stickers_v2", body={**NEW_RPCS["search_stickers_v2"], "q": "drma"})
    if status != 404:
        check("search_stickers_v2 forgives one missing letter ('drma' finds 'drama')",
              status == 200 and isinstance(rows, list) and len(rows) > 0, f"HTTP {status}")
    status, rows = api.call("/rest/v1/rpc/search_stickers_v2", body={**NEW_RPCS["search_stickers_v2"], "q": "x" * 81})
    if status != 404:
        check("search_stickers_v2 refuses an over-long query", status == 200 and rows == [], f"HTTP {status}")
    pack_ids = [p["id"] for p in packs[:5]] or ["00000000-0000-0000-0000-000000000000"]
    status, rows = api.call("/rest/v1/rpc/pack_previews", body={"p_packs": pack_ids, "per_pack": 5, "include_adult": False})
    if status == 404:
        notes.append("pack_previews: not on the server yet")
    else:
        check("pack_previews answers", status == 200 and isinstance(rows, list), f"HTTP {status}")
    status, rows = api.call("/rest/v1/rpc/related_packs", body={"p_pack": pack_ids[0], "include_adult": False, "max_rows": 6})
    if status == 404:
        notes.append("related_packs: not on the server yet")
    else:
        check("related_packs answers without adult rows",
              status == 200 and isinstance(rows, list) and all(r.get("rating") == "general" for r in rows), f"HTTP {status}")
    if feed:
        status, rows = api.call("/rest/v1/rpc/related_stickers",
                                body={"p_sticker": feed[0]["id"], "include_adult": False, "max_rows": 6})
        if status == 404:
            notes.append("related_stickers: not on the server yet")
        else:
            check("related_stickers excludes itself and adult rows", status == 200 and isinstance(rows, list)
                  and all(r.get("rating") == "general" and r.get("id") != feed[0]["id"] for r in rows), f"HTTP {status}")

    if any(name.startswith("unpublished") or name.endswith("closed to the app key") for name in failures):
        notes.append("the app key can read (and with the demo policies, write) non-public tables: the open-admin demo "
                     "(backend/supabase/demo/open_admin.sql) is live. Close it with backend/supabase/demo/close_admin.sql "
                     "before anyone outside the demo gets the app.")
    for note in notes:
        print("NOTE  " + note)
    print("FAILED: " + ", ".join(failures) if failures else "All checks passed.")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
