"""Local run report: report.json plus a static index.html gallery of packs and stickers."""
from __future__ import annotations

import html
import json
from pathlib import Path
from typing import Any

from ..settings import parse_settings
from ..store.base import CLIP_REVIEW_PREFIX, SOURCES_BUCKET, STICKERS_BUCKET
from ..store.local import LocalStore

STICKER_FIELDS = ("id", "recipe", "kind", "rating", "category", "status", "caption", "quality", "quality_score",
                  "quality_reasons", "quality_signals", "bytes", "review_note", "file_path")


def write_local_report(store: LocalStore, out: Path) -> dict[str, Any]:
    stickers = store.rows("stickers")
    packs = store.packs()
    items = store.pack_items([p["id"] for p in packs])
    gate = parse_settings(store.load_settings()).quality
    by_pack: dict[str, list[str]] = {}
    for item in items:
        by_pack.setdefault(item["pack_id"], []).append(item["sticker_id"])
    by_id = {s["id"]: s for s in stickers}
    # The quality gate only records (2026-12-09): weak renders are published and listed here; `held` rows can only
    # come from runs before that decision.
    weak = [s for s in stickers if gate.enabled and s["status"] == "published"
            and s.get("quality_score") is not None and s["quality_score"] < gate.min_score]
    held = [s for s in stickers if s["status"] == "held"]
    report = {
        "quality_gate": {"enabled": gate.enabled, "min_score": gate.min_score, "vision_judge": gate.vision_judge,
                         "judge_band": gate.judge_band, "below_min": len(weak), "held": len(held)},
        "stickers": [{k: s.get(k) for k in STICKER_FIELDS} for s in stickers],
        "packs": [{"title": p["title"], "kind": p["kind"], "rating": p["rating"], "status": p["status"],
                   "pack_type": p["pack_type"], "volume": p["volume"], "stickers": by_pack.get(p["id"], [])}
                  for p in packs],
        "sources": [{k: r.get(k) for k in ("id", "status", "last_error", "topic_hint", "prescreen_score")}
                    for r in store.rows("source_images")],
    }
    (out / "report.json").write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")

    def tile(sticker: dict[str, Any]) -> str:
        label = html.escape(f"{sticker['recipe']} · {sticker['kind']} · {sticker['rating']} · {sticker['status']}")
        caption = html.escape(sticker.get("caption") or "")
        score = sticker.get("quality_score")
        reasons = ", ".join(sticker.get("quality_reasons") or [])
        quality = "" if score is None else html.escape(f"quality {score}/100" + (f": {reasons}" if reasons else ""))
        path = sticker["file_path"]
        bucket = SOURCES_BUCKET if path.startswith(CLIP_REVIEW_PREFIX) else STICKERS_BUCKET
        return (f'<figure class="{html.escape(sticker["status"])}"><img src="storage/{bucket}/'
                f'{html.escape(path)}" loading="lazy" alt="">'
                f"<figcaption>{label}<br><b>{quality}</b><br>{caption}</figcaption></figure>")

    sections = []
    for pack in packs:
        tiles = "".join(tile(by_id[s]) for s in by_pack.get(pack["id"], []) if s in by_id)
        sections.append(f"<h2>{html.escape(pack['title'])} <small>({pack['kind']}, {pack['rating']}, "
                        f"{pack['status']})</small></h2><div class=grid>{tiles}</div>")
    packed = {sid for ids in by_pack.values() for sid in ids}
    if weak:
        sections.append(f"<h2>Scored below {gate.min_score}/100 <small>(published anyway: the quality gate only "
                        "records)</small></h2><div class=grid>" + "".join(tile(s) for s in weak) + "</div>")
    if held:
        sections.append("<h2>Held by an older run <small>(not published)</small></h2><div class=grid>"
                        + "".join(tile(s) for s in held) + "</div>")
    loose = [s for s in stickers if s["id"] not in packed and s["status"] != "held"]
    sections.append("<h2>Not in a pack yet</h2><div class=grid>" + "".join(tile(s) for s in loose) + "</div>")
    page = ("<!doctype html><meta charset=utf-8><title>StickerDock local run</title><style>"
            "body{font:14px system-ui;margin:16px;background:#e9e4dc}h2{margin-top:28px}"
            ".grid{display:flex;flex-wrap:wrap;gap:12px}figure{margin:0;width:180px}"
            "img{width:180px;height:180px;background:repeating-conic-gradient(#ccc 0 25%,#fff 0 50%) 0 0/16px 16px}"
            "figure.held img{outline:3px solid #b3261e}"
            "figcaption{font-size:11px;color:#333}</style>" + "".join(sections))
    (out / "index.html").write_text(page, encoding="utf-8")
    return {"report": str(out / "report.json"), "gallery": str(out / "index.html"), "stickers": len(stickers),
            "published": sum(1 for s in stickers if s["status"] == "published"), "below_min": len(weak),
            "held": len(held),
            "packs": len(packs)}
