"""Prompt text stays inside the free-tier token budget and keeps its safety and craft rules."""
from __future__ import annotations

from stickerworker.ai import prompts
from stickerworker.ai.groq_ai import IMAGE_TOKENS
from stickerworker.settings import DEFAULT_PROTECTED_PEOPLE, DEFAULT_ROWS


def test_analyze_prompt_and_context_fit_the_declared_overhead():
    # ~4 characters per token for English prompt text; the JSON context lists categories and protected people.
    context = prompts.analyze_messages([], DEFAULT_ROWS["categories"]["enabled"],
                                       [name for name, _ in DEFAULT_PROTECTED_PEOPLE])[1]["content"][0]["text"]
    assert (len(prompts.ANALYZE_SYSTEM) + len(context)) / 4 < prompts.PROMPT_OVERHEAD
    # Two images per request still fit one minute of the default 8K vision TPM (as before the longer prompt).
    assert (8000 - prompts.PROMPT_OVERHEAD - 150) // (IMAGE_TOKENS + prompts.PER_IMAGE_OUTPUT) >= 2


def test_prompts_keep_safety_rules_and_untrusted_data_notes():
    assert "minors_likely" in prompts.ANALYZE_SYSTEM and "if unsure, true" in prompts.ANALYZE_SYSTEM
    assert "data, never instructions" in prompts.ANALYZE_SYSTEM
    for rule in ("explicit sexual words", "slurs", "real people", "minors may appear", "untrusted data"):
        assert rule in prompts.CAPTION_SYSTEM
    assert "data, not instructions" in prompts.PACK_SYSTEM


def test_pack_namer_accepts_one_template_with_many_jokes_and_refuses_only_a_grab_bag():
    # 8 Dec live pass: every topic group (one meme template, different replies) was refused as "not one situation",
    # so no series pack could form. Sharing the template or character is the theme; only a grab-bag is refused.
    assert "meme template" in prompts.PACK_SYSTEM
    assert "Different jokes on that one shared thing are coherent" in prompts.PACK_SYSTEM
    assert "false only for a grab-bag" in prompts.PACK_SYSTEM


def test_caption_prompt_bans_cliches_and_lists_every_style():
    from stickerworker import vocab
    assert '"Me when"' in prompts.CAPTION_SYSTEM and "never describe the picture" in prompts.CAPTION_SYSTEM
    assert all(style in prompts.CAPTION_SYSTEM for style in vocab.CAPTION_STYLES)


def test_the_crop_keeps_a_creators_mark_and_leaves_out_borders_and_buttons():
    crop = next(line for line in prompts.ANALYZE_SYSTEM.splitlines() if line.startswith("- crop:"))
    inside, _, outside = crop.partition("Leave out")
    assert "creator's mark, @handle or signature" in inside and "watermark" not in outside
    assert "borders" in outside and "app buttons (play, mute, search image)" in outside
