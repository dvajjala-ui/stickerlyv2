"""Process configuration from environment variables. Secrets never appear in repr()."""
from __future__ import annotations

import os
import re
from collections.abc import Mapping
from dataclasses import dataclass, field
from pathlib import Path

PACKAGE_DIR = Path(__file__).resolve().parent


def default_out_dir() -> Path:
    """`backend/worker/out` for a source checkout, else `./stickerworker-out`."""
    checkout = PACKAGE_DIR.parent
    if (checkout / "pyproject.toml").is_file():
        return checkout / "out"
    return Path.cwd() / "stickerworker-out"


def parse_keys(*values: str | None) -> tuple[str, ...]:
    """Comma/whitespace separated key list, de-duplicated, order preserved."""
    keys: list[str] = []
    for value in values:
        for key in re.split(r"[\s,;]+", value or ""):
            if key and key not in keys:
                keys.append(key)
    return tuple(keys)


def _int(value: str | None, default: int, low: int, high: int) -> int:
    try:
        return max(low, min(high, int(str(value).strip())))
    except (TypeError, ValueError):
        return default


def _float(value: str | None, default: float, low: float, high: float) -> float:
    try:
        return max(low, min(high, float(str(value).strip())))
    except (TypeError, ValueError):
        return default


@dataclass(frozen=True)
class Env:
    supabase_url: str = ""
    supabase_key: str = field(default="", repr=False)
    groq_keys: tuple[str, ...] = field(default=(), repr=False)
    vision_model: str = "qwen/qwen3.8-27b"
    text_model: str = "openai/gpt-oss-120b"
    small_text_model: str = "openai/gpt-oss-20b"
    safety_model: str = "openai/gpt-oss-safeguard-20b"
    vision_batch: int = 3
    vision_tpm: int = 8000
    vision_reasoning: str = "none"
    text_reasoning: str = "low"
    max_wait_s: float = 75.0
    min_interval_s: float = 2.5
    rembg_model: str = "isnet-general-use"
    # Take-risk harvest lane (pipeline/harvest.py). Optional: an adapter that needs a key stays inert until it is set.
    imgur_client_id: str = field(default="", repr=False)
    giphy_key: str = field(default="", repr=False)
    # The sticker judge (ai/sticker_judge.py): any OpenAI-compatible vision model. No key, no judge.
    judge_key: str = field(default="", repr=False)
    judge_base_url: str = "https://generativelanguage.googleapis.com/v1beta/openai"
    judge_model: str = "gemini-flash-lite-latest"
    # Picture metadata (ai/metadata.py, owner 10 Dec 2026): any OpenAI-compatible vision model. No key, no metadata.
    gemini_key: str = field(default="", repr=False)
    gemini_base_url: str = "https://generativelanguage.googleapis.com/v1beta/openai"
    gemini_model: str = "gemini-flash-lite-latest"
    gemini_embed_model: str = "gemini-embedding-001"
    # Cloudflare Workers AI (ai/metadata.cloudflare_client): the metadata fallback when Gemini is unavailable.
    cloudflare_account_id: str = field(default="", repr=False)
    cloudflare_api_token: str = field(default="", repr=False)
    cloudflare_vision_model: str = "@cf/meta/llama-3.2-11b-vision-instruct"
    cloudflare_image_model: str = "@cf/black-forest-labs/flux-2-klein-4b"
    # A contact for the User-Agent of the Wikidata check (titles.py), e.g. a website. Empty: none is sent.
    wikidata_contact: str = ""
    out_dir: Path = field(default_factory=default_out_dir)

    @property
    def caption_judge_off(self) -> bool:
        """GROQ_SAFETY_MODEL was set to nothing: every caption is allowed unread (create.run says so)."""
        return not self.safety_model

    @property
    def has_judge(self) -> bool:
        return bool(self.judge_key)

    @property
    def has_gemini(self) -> bool:
        return bool(self.gemini_key)

    @property
    def has_cloudflare(self) -> bool:
        return bool(self.cloudflare_account_id and self.cloudflare_api_token)

    @property
    def has_supabase(self) -> bool:
        return bool(self.supabase_url and self.supabase_key)

    @property
    def has_groq(self) -> bool:
        return bool(self.groq_keys)

    @classmethod
    def from_environ(cls, environ: Mapping[str, str] | None = None) -> Env:
        env = os.environ if environ is None else environ

        def text(name: str, default: str) -> str:
            value = env.get(name)
            return value.strip() if value is not None else default

        out = text("STICKERWORKER_OUT", "")
        return cls(
            supabase_url=text("SUPABASE_URL", "").rstrip("/"),
            # New Supabase keys (sb_secret_...) or the legacy service_role JWT.
            supabase_key=text("SUPABASE_SECRET_KEY", "") or text("SUPABASE_SERVICE_ROLE_KEY", ""),
            groq_keys=parse_keys(env.get("GROQ_API_KEYS"), env.get("GROQ_API_KEY")),
            vision_model=text("GROQ_VISION_MODEL", cls.vision_model) or cls.vision_model,
            text_model=text("GROQ_TEXT_MODEL", cls.text_model) or cls.text_model,
            small_text_model=text("GROQ_SMALL_TEXT_MODEL", cls.small_text_model) or cls.small_text_model,
            # An explicitly empty GROQ_SAFETY_MODEL disables the caption judge.
            safety_model=text("GROQ_SAFETY_MODEL", cls.safety_model),
            vision_batch=_int(env.get("GROQ_VISION_BATCH"), 3, 1, 3),
            vision_tpm=_int(env.get("GROQ_VISION_TPM"), 8000, 2500, 10_000_000),
            vision_reasoning=text("GROQ_VISION_REASONING", cls.vision_reasoning),
            text_reasoning=text("GROQ_TEXT_REASONING", cls.text_reasoning),
            max_wait_s=_float(env.get("GROQ_MAX_WAIT_SECONDS"), 75.0, 0.0, 600.0),
            # Gap between Groq requests: 2.5 s keeps one key under the free tier's 30 requests a minute.
            min_interval_s=_float(env.get("GROQ_MIN_INTERVAL_SECONDS"), 2.5, 0.0, 60.0),
            rembg_model=text("REMBG_MODEL", cls.rembg_model) or cls.rembg_model,
            imgur_client_id=text("IMGUR_CLIENT_ID", ""),
            giphy_key=text("GIPHY_API_KEY", ""),
            judge_key=text("JUDGE_API_KEY", ""),
            judge_base_url=text("JUDGE_BASE_URL", "") or cls.judge_base_url,
            judge_model=text("JUDGE_MODEL", "") or cls.judge_model,
            gemini_key=text("GEMINI_API_KEY", ""),
            gemini_base_url=text("GEMINI_BASE_URL", "") or cls.gemini_base_url,
            gemini_model=text("GEMINI_MODEL", "") or cls.gemini_model,
            cloudflare_account_id=text("CLOUDFLARE_ACCOUNT_ID", ""),
            cloudflare_api_token=text("CLOUDFLARE_API_TOKEN", ""),
            cloudflare_vision_model=text("CLOUDFLARE_VISION_MODEL", "") or cls.cloudflare_vision_model,
            cloudflare_image_model=text("CLOUDFLARE_IMAGE_MODEL", "") or cls.cloudflare_image_model,
            gemini_embed_model=text("GEMINI_EMBED_MODEL", "") or cls.gemini_embed_model,
            wikidata_contact=text("WIKIDATA_CONTACT", ""),
            out_dir=Path(out) if out else default_out_dir(),
        )
