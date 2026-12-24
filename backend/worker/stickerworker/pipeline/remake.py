"""`stickerworker remake`: make live stickers again with today's rules and put the new one in the old one's place.

Owner, 24 Dec 2026: live stickers wear a line their picture does not need, show a video player's buttons, or have black
bars. What is replaced, and the reason kept on the old one (`hidden_reason` "replaced:<reason>"):
- `no_words`: our line on a picture that says it alone (words.choose). Only in the general lane: an 18+ line is the
  joke. A line that was chosen under this rule (quality_signals.words) stays.
- `touchy_line`: our line jokes about beef, a cow or a place of worship (captions.FAITH_WORDS). It comes back without
  words.
- `player_controls`, `bars`: seen on the live moving sticker itself. The line on it is kept, and goes through every
  caption check again, the safety judge included.

A sticker refused for good is remembered (quality_signals.remake_refused) and only tried again when it is named.

The new sticker is rendered from the stored source and published by create.publish_draft, with all its checks. Then it
takes the old one's place in its packs, and only then the old one is hidden. Nothing is deleted: an admin can restore
the old one. A run that stops halfway is finished by the next one. When anything does not fit (the source is gone, the
new one is refused, its lane would change) the live sticker stays as it is and the summary says why.
"""
from __future__ import annotations

import hashlib
import uuid
from collections import defaultdict
from collections.abc import Iterator, Sequence
from dataclasses import dataclass, replace
from typing import Any

import numpy as np
from PIL import Image

from ..analysis import Analysis, Caption, InvalidAnalysis, analysis_from_row, normalize_caption
from ..imaging import clip, cutout, player
from ..imaging.decode import DecodeError, flatten
from ..imaging.encode import EncodeError
from ..imaging.layout import CARD_BORDER, CARD_RADIUS, clip_bars, trim_shared_borders
from ..policy import decide, screen_source
from ..store.base import SOURCES_BUCKET, STICKERS_BUCKET, Row, StoreError
from . import artrules, create, stickerfit, words
from .analyze import is_animated_source
from .captions import FAITH, CaptionSafetyWaiting, craft_problem
from .context import Context
from .gate import QualityGate

LIMIT = 20
NO_WORDS, TOUCHY, CONTROLS, BARS = "no_words", "touchy_line", "player_controls", "bars"
LOSES_LINE = (NO_WORDS, TOUCHY)
OUR_RECIPES = ("caption", "cutout")
EDGE = 3
BAR_SHARE = 0.02  # bars take at least this share of a side; less is a line of dark picture, not a bar
WHITE = 235


class Kept(Exception):
    """The live sticker stays as it is, and why."""


class Refused(Kept):
    """The finished new sticker was turned down; making it again would end the same way."""


@dataclass(frozen=True)
class Place:
    pack_id: str
    position: int


def picture_area(frame: Image.Image) -> tuple[int, int, int, int] | None:
    """Where the picture is on a finished sticker: inside the card's white border, without the caption. None for a
    cut-out, which has no card."""
    pixels = np.asarray(frame.convert("RGBA"))
    shown, white = pixels[..., 3] > 200, pixels[..., :3].min(axis=2) >= WHITE
    edges: list[tuple[int, int] | None] = []
    for row, light in zip(shown, white, strict=True):
        at = np.flatnonzero(row)
        solid = at.size > 60 and at.size == at[-1] - at[0] + 1
        edges.append((int(at[0]), int(at[-1]) + 1) if solid and light[at[0] + 1:at[0] + 4].all()
                     and light[at[-1] - 3:at[-1]].all() else None)
    rows = [i for i, edge in enumerate(edges) if edge is not None]
    if not rows:
        return None
    x0, x1 = max((edges[i] for i in rows), key=lambda e: e[1] - e[0])  # type: ignore[index,misc]
    side = [i for i in rows if abs(edges[i][0] - x0) <= 1 and abs(edges[i][1] - x1) <= 1]  # type: ignore[index]
    if len(side) < 40:
        return None
    # The rounded corners are narrower than the sides: go on to the white border above and below them.
    middle = (white & shown)[:, x0 + (x1 - x0) // 4:x1 - (x1 - x0) // 4].mean(axis=1) > 0.97
    top = next((y for y in range(side[0], 0, -1) if middle[y]), None)
    bottom = next((y for y in range(side[-1], frame.height - 1) if middle[y]), None)
    y0 = top + 1 if top is not None else side[0]
    y1 = bottom if bottom is not None else side[-1] + 1
    return (x0 + CARD_BORDER + 1, y0 + 1, x1 - CARD_BORDER - 1, y1 - 1) if y1 - y0 > 40 else None


def seen_on(data: bytes) -> str:
    """CONTROLS or BARS when the finished moving sticker shows them, else ""."""
    frames = [frame for frame, _ in clip.image_frames(data)]
    area = picture_area(frames[0])
    if area is None:
        return ""
    flat = [flatten(frame) for frame in frames]
    pictures = [frame.crop(area) for frame in flat]
    if player.find_controls(pictures)[1]:
        return CONTROLS
    # Sideways without the rows of the rounded corners, and up and down without their columns; EDGE px in from the
    # white border, whose blur would hide a bar.
    x0, y0, x1, y1 = area
    for box, side in (((x0 + EDGE, y0 + CARD_RADIUS, x1 - EDGE, y1 - CARD_RADIUS), 0),
                      ((x0 + CARD_RADIUS, y0 + EDGE, x1 - CARD_RADIUS, y1 - EDGE), 1)):
        inside = [frame.crop(box) for frame in flat]
        left = clip_bars(inside, against_picture=True)
        if left[side + 2] - left[side] < inside[0].size[side] * (1 - BAR_SHARE):
            return BARS
    return ""


def has_bars(frames: list[Image.Image]) -> bool:
    return trim_shared_borders(frames)[0].size != frames[0].size


def _own_line(sticker: Row) -> Caption:
    signals = sticker.get("quality_signals") or {}
    caption = normalize_caption({"text": sticker.get("caption"), "rating": sticker.get("rating"),
                                 "language": sticker.get("language"),
                                 "place": "top" if signals.get("caption_form") == "top" else "bottom"})
    if caption is None:
        raise Kept("no_caption_to_keep")
    return caption


class Remaker:
    def __init__(self, ctx: Context) -> None:
        # The stored line of the sticker being replaced is its nearest neighbour, so that check is not asked here;
        # the embed stage gives the new sticker its vector.
        self.ctx = replace(ctx, embedder=None)
        self.gate = QualityGate(self.ctx)
        self.sources: dict[str, Row] = {}
        # (source id, lane) -> the sticker without words made of it in this run
        self.bare: dict[tuple[str, str], str] = {}
        self.places: dict[str, list[Place]] = defaultdict(list)
        self.members: set[tuple[str, str]] = set()
        for item in ctx.store.pack_items([p["id"] for p in ctx.store.packs()]):
            self.places[item["sticker_id"]].append(Place(item["pack_id"], int(item["position"])))
            self.members.add((item["pack_id"], item["sticker_id"]))

    # ------------------------------------------------------------ what is wrong with a live sticker
    def _source(self, sticker: Row) -> tuple[Row, Analysis]:
        source_id = sticker.get("source_id")
        if not source_id:
            raise Kept("no_source")
        if source_id not in self.sources:
            self.sources[source_id] = self.ctx.store.source(source_id)
        row = self.sources[source_id]
        if create.is_submitted(row) or artrules.is_art(row):
            raise Kept("not_a_collected_picture")
        try:
            return row, create.generation_analysis(row, analysis_from_row(row, self.ctx.settings.categories))
        except InvalidAnalysis as error:
            raise Kept(f"analysis:{error}") from None

    def reason(self, sticker: Row) -> str:
        """Why this live sticker should be made again, or ""."""
        if sticker.get("recipe") not in (*OUR_RECIPES, "direct"):
            return ""
        row, analysis = self._source(sticker)
        if sticker["recipe"] in OUR_RECIPES and craft_problem(_own_line(sticker)) == FAITH:
            return TOUCHY
        if (sticker["recipe"] in OUR_RECIPES and sticker.get("rating") == "general"
                and not (sticker.get("quality_signals") or {}).get("words")
                and create.plan_for(self.ctx, row, analysis, try_caption=False).words == words.BARE):
            return NO_WORDS
        if sticker.get("kind") != "animated" or not is_animated_source(row):
            return ""
        return seen_on(self.ctx.store.download(STICKERS_BUCKET, sticker["file_path"]))

    # ------------------------------------------------------------ making the new one
    def _draft(self, sticker: Row, row: Row, analysis: Analysis, reason: str) -> create.Draft:
        ctx = self.ctx
        if ctx.takedowns.match(sha256=row["sha256"], phash=row.get("phash"), url=row.get("source_url")):
            raise Kept("takedown")
        verdict = screen_source(analysis, ctx.protected, ctx.settings.publish, ctx.settings.categories)
        if not verdict.allowed:
            raise Kept("policy:" + ",".join(verdict.reasons))
        if sticker["recipe"] == "cutout" and not cutout.available():
            raise Kept("cutout_unavailable")  # it would lose its shape and come back as a card
        plan = create.plan_for(ctx, row, analysis, try_caption=False)
        if not plan.recipes:
            raise Kept(plan.reason)
        unfit = stickerfit.problem(analysis, site=str(row.get("site") or ""), template=create.is_template(row),
                                   rules=ctx.settings.sticker_fit)
        if unfit:
            raise Kept(stickerfit.PREFIX + unfit)
        plan = replace(plan, recipes=tuple(r for r in plan.recipes if r != "motion"))
        data = ctx.store.download(SOURCES_BUCKET, row["storage_path"])
        keep = _own_line(sticker) if reason not in LOSES_LINE and sticker["recipe"] in OUR_RECIPES else None
        if keep is not None:
            plan = replace(plan, words=words.NEEDED)
        elif reason == TOUCHY:
            plan = replace(plan, words=words.BARE)
        if reason == BARS and not has_bars(clip.clip_frames(data, row["mime"], read_on=create.read_past_start(row))):
            raise Kept("bars_are_in_the_picture")  # nothing our trimming can take off: it would come out the same
        drafts = create.render(ctx, row, analysis, plan, data, [], written=[keep] if keep else None)
        draft = drafts[0] if drafts else None
        if draft is None or draft.kind != sticker["kind"] or (draft.caption is None) != (keep is None):
            raise Kept("line_not_allowed_any_more" if keep else "nothing_made")
        decision = decide(analysis, draft.caption, protected=ctx.protected, policy=ctx.settings.publish,
                          adult_floor=create.adult_topic(row))
        if decision.rejected or decision.rating != sticker["rating"]:
            raise Kept("policy:" + ",".join(decision.reasons) if decision.rejected else "lane_would_change")
        return replace(draft, words=create.words_note(plan, draft))

    def _live_twin(self, sticker: Row, data: bytes) -> str:
        """The same file made of this source before: by a run that stopped, or for another line on this picture."""
        ids = [s["id"] for s in self.ctx.store.stickers_of_source(sticker["source_id"]) if s["status"] == "published"]
        sha = hashlib.sha256(data).hexdigest()
        return next((s["id"] for s in self.ctx.store.stickers_by_id(ids)
                     if s.get("sha256") == sha and s["id"] != sticker["id"] and s["rating"] == sticker["rating"]), "")

    def _still_wanted(self, sticker: Row, row: Row) -> None:
        """Read again around publishing: someone may have taken it down while the new one was made."""
        now = self.ctx.store.stickers_by_id([sticker["id"]])
        if not now or now[0]["status"] != "published":
            raise Kept("changed_meanwhile")
        self.ctx._takedowns = None
        if self.ctx.store.source(row["id"])["status"] == "taken_down" or self.ctx.takedowns.match(
                sha256=row["sha256"], phash=row.get("phash"), url=row.get("source_url")):
            raise Kept("takedown")

    def replace(self, sticker: Row, reason: str) -> str:
        """Publish the new sticker, give it the old one's places, hide the old one. Returns the new one's id."""
        row, analysis = self._source(sticker)
        lane = (row["id"], sticker["rating"])
        new_id = self.bare.get(lane, "") if reason in LOSES_LINE else ""
        draft = None if new_id else self._draft(sticker, row, analysis, reason)
        self._still_wanted(sticker, row)
        if draft is not None:
            new_id = str(uuid.uuid4())
            result = create.publish_draft(self.ctx, row, analysis, draft, [], self.gate, sticker_id=new_id,
                                          replaces=sticker)
            if result == "rejected:duplicate":
                new_id = self._live_twin(sticker, draft.data)
                if not new_id:
                    raise Kept(result)
            elif result.startswith("rejected:") and result != "rejected:takedown":
                raise Refused(result)
            elif result != "published":
                raise Kept(result)
            else:
                try:  # publishing waits for the judge, so once more
                    self._still_wanted(sticker, row)
                except Kept as why:
                    self.ctx.store.hide_sticker(new_id, f"remake:{why}", f"{sticker['id']} went while this was made")
                    raise
            if reason in LOSES_LINE:
                self.bare[lane] = new_id
        items = [{"pack_id": place.pack_id, "sticker_id": new_id, "position": place.position}
                 for place in self.places[sticker["id"]] if (place.pack_id, new_id) not in self.members]
        if items:
            self.ctx.store.add_pack_items(items)
            self.members.update((item["pack_id"], new_id) for item in items)
        self.ctx.store.hide_sticker(sticker["id"], f"replaced:{reason}", f"replaced by {new_id} ({reason})")
        return new_id


def _could_improve(sticker: Row, cutouts: bool) -> bool:
    if cutouts:
        return sticker.get("recipe") == "cutout" and sticker.get("kind") == "static"
    return sticker.get("recipe") in OUR_RECIPES or (sticker.get("recipe") == "direct"
                                                    and sticker.get("kind") == "animated")


def _candidates(ctx: Context, ids: Sequence[str], cutouts: bool = False) -> Iterator[Row]:
    """The named stickers, or every published one a remake could improve, newest first."""
    wanted = list(ids) or [s["id"] for s in ctx.store.published_stickers() if _could_improve(s, cutouts)]
    for start in range(0, len(wanted), 50):
        rows = {str(r["id"]): r for r in ctx.store.stickers_by_id(wanted[start:start + 50])}
        for sticker_id in wanted[start:start + 50]:
            yield rows.get(sticker_id) or {"id": sticker_id, "status": "missing"}


def run(ctx: Context, ids: Sequence[str] = (), limit: int = LIMIT, *, cutouts: bool = False) -> dict[str, Any]:
    """Replace up to `limit` live stickers. With a DryRunStore everything is made and nothing is written.
    `cutouts`: only still cut-outs. They need rembg, which only the scheduled worker has."""
    remaker = Remaker(ctx)
    replaced: list[dict[str, Any]] = []
    kept: dict[str, str] = {}
    looked = 0
    for sticker in _candidates(ctx, ids, cutouts):
        if len(replaced) >= limit or remaker.gate.waiting:  # nothing can be published before the judge answers
            break
        looked += 1
        try:
            if sticker["status"] != "published":
                raise Kept(f"status_{sticker['status']}")
            signals = sticker.get("quality_signals") or {}
            if signals.get("remake_refused") and not ids:
                continue
            reason = remaker.reason(sticker)
            if not reason:
                if ids:
                    kept[sticker["id"]] = "nothing_to_change"
                continue
            new_id = remaker.replace(sticker, reason)
        except Refused as why:
            kept[sticker["id"]] = str(why)
            ctx.store.set_quality_signals(sticker["id"], {**signals, "remake_refused": str(why)[:200]})
        except Kept as why:
            kept[sticker["id"]] = str(why)
        except (StoreError, DecodeError, clip.ClipError, EncodeError) as error:
            kept[sticker["id"]] = f"{type(error).__name__}:{error}"[:200]
        except create.FakeTransparency:
            kept[sticker["id"]] = "fake_transparency"
        except CaptionSafetyWaiting as error:
            kept[sticker["id"]] = f"caption_safety_waiting:{error}"[:200]
        else:
            replaced.append({"old": sticker["id"], "new": new_id, "reason": reason, "caption": sticker.get("caption"),
                             "packs": len(remaker.places[sticker["id"]])})
    return {"looked_at": looked, "replaced": replaced, "kept": kept, **remaker.gate.summary()}
