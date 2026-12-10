"""What every editor task receives (the editor's own small Context; it never runs the worker's stages)."""
from __future__ import annotations

import sys
from collections.abc import Callable, Sequence
from dataclasses import dataclass, field
from datetime import datetime
from typing import Any, Protocol

from ..settings import Settings
from ..timeutil import utcnow
from .codex import CodexResult


class Asker(Protocol):
    model: str

    def ask(self, purpose: str, prompt: str, schema: Any, *, images: Sequence[bytes] = (),
            search: bool = False) -> CodexResult: ...


def _stderr(message: str) -> None:
    print(message, file=sys.stderr, flush=True)


@dataclass
class EditorContext:
    store: Any  # SupabaseStore (editor_requests, answer_editor_request, stickers_for_review, ...), or a test double
    codex: Asker
    settings: Settings
    protected: list[str] = field(default_factory=list)
    dry_run: bool = False  # ask GPT, write nothing
    now: Callable[[], datetime] = utcnow
    log: Callable[[str], None] = _stderr

    @property
    def model(self) -> str:
        return self.codex.model or "codex-default"
