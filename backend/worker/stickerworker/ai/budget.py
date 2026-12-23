"""Daily AI budgets from settings.budgets, seeded with today's usage from the ledger.

Units: `vision` counts images (one image ~ 2,048 input tokens), `text` counts requests.
"""
from __future__ import annotations

import math
from collections.abc import Iterable, Mapping
from dataclasses import dataclass, field
from typing import Any

from .base import AIUnavailable


class BudgetExhausted(AIUnavailable):
    def __init__(self, kind: str) -> None:
        self.kind = kind
        super().__init__(f"daily {kind} budget exhausted")


@dataclass
class Budget:
    limits: dict[str, int]
    used: dict[str, int] = field(default_factory=dict)

    def remaining(self, kind: str) -> int:
        return max(0, self.limits.get(kind, 0) - self.used.get(kind, 0))

    def take(self, kind: str, units: int) -> None:
        if units > self.remaining(kind):
            raise BudgetExhausted(kind)
        self.used[kind] = self.used.get(kind, 0) + units

    def refund(self, kind: str, units: int) -> None:
        self.used[kind] = max(0, self.used.get(kind, 0) - units)


# ------------------------------------------------------------------ Cloudflare neurons
# Workers AI gives an account 10,000 neurons a day free, reset at 00:00 UTC, for every model together: the pictures
# drawn (ai/cloudflare_image.py) and the metadata fallback (ai/metadata.cloudflare_client). Rates of Llama 3.2 11B
# vision, 23 Dec 2026: https://developers.cloudflare.com/workers-ai/platform/pricing/
FREE_NEURONS_PER_DAY = 10_000
NEURONS_PER_M_INPUT = 4_410
NEURONS_PER_M_OUTPUT = 61_493
UNKNOWN_CALL_NEURONS = 50  # a text or vision call whose answer did not say how many tokens it used


def cloudflare_neurons(calls: Iterable[Mapping[str, Any]]) -> int:
    """Neurons these ai_calls rows of provider "cloudflare" cost, rounded up. A picture row carries its neurons in
    `units`; one whose answer was lost (no status) counts as paid for."""
    total = 0.0
    for call in calls:
        status = call.get("status")
        if call.get("purpose") == "image":
            total += int(call.get("units") or 0) if status in (200, None) else 0
        elif status == 200:
            sent, written = call.get("input_tokens"), call.get("output_tokens")
            total += (UNKNOWN_CALL_NEURONS if sent is None or written is None
                      else (sent * NEURONS_PER_M_INPUT + written * NEURONS_PER_M_OUTPUT) / 1_000_000)
    return math.ceil(total)


@dataclass
class NeuronBudget:
    """How many neurons drawing may still use today. `limit` never exceeds the free day."""
    limit: int
    used: int = 0

    def __post_init__(self) -> None:
        self.limit = max(0, min(FREE_NEURONS_PER_DAY, self.limit))

    @property
    def remaining(self) -> int:
        return max(0, self.limit - self.used)

    def take(self, neurons: int) -> bool:
        """Spend them, or say there are not enough left."""
        if neurons > self.remaining:
            return False
        self.used += neurons
        return True
