"""What every stage receives: the store, the (optional) AI, typed settings, env and a clock."""
from __future__ import annotations

import sys
from collections.abc import Callable
from dataclasses import dataclass, field
from datetime import datetime

from ..ai.base import AI
from ..ai.cloudflare_image import FluxClient
from ..ai.embeddings import EmbeddingsClient
from ..ai.metadata import MetadataClient
from ..ai.sticker_judge import StickerJudge
from ..analysis import Caption
from ..config import Env
from ..settings import Settings
from ..store.base import Store
from ..timeutil import ist_day_start, utcnow
from ..titles import TitleChecker
from .fingerprints import TakedownIndex


def _stderr(message: str) -> None:
    print(message, file=sys.stderr, flush=True)


@dataclass
class Context:
    store: Store
    settings: Settings
    env: Env
    ai: AI | None = None
    # The judge of finished stickers (another provider than `ai`); None without JUDGE_API_KEY, offline and in dry runs.
    judge: StickerJudge | None = None
    # Picture metadata enricher (ai/metadata.py); None without GEMINI_API_KEY, offline, in a dry run, or when off.
    metadata: MetadataClient | None = None
    metadata_fallback: MetadataClient | None = None
    # Caption embeddings (ai/embeddings.py); None without GEMINI_API_KEY, offline, in a dry run, or when off.
    embedder: EmbeddingsClient | None = None
    # The image model (ai/cloudflare_image.py) for the art stage; None without Cloudflare keys, offline, in a dry run,
    # or while settings.art is off.
    artist: FluxClient | None = None
    # The Wikidata title check (titles.py); None unless settings.film.wikidata, and never offline or in a dry run.
    titles: TitleChecker | None = None
    dry_run: bool = False
    now: Callable[[], datetime] = utcnow
    log: Callable[[str], None] = _stderr
    _protected: list[str] | None = field(default=None, repr=False)
    _takedowns: TakedownIndex | None = field(default=None, repr=False)
    # Caption examples per meme template (pipeline/captions.TemplateReferences fills it): each template is read at
    # most once per run, however many chunks create runs in.
    template_lines: dict[str, tuple[Caption, ...]] = field(default_factory=dict, repr=False)

    @property
    def protected(self) -> list[str]:
        if self._protected is None:
            self._protected = self.store.protected_people()
        return self._protected

    @property
    def takedowns(self) -> TakedownIndex:
        if self._takedowns is None:
            self._takedowns = TakedownIndex(self.store.takedowns())
        return self._takedowns

    def day_start(self) -> datetime:
        return ist_day_start(self.now())
