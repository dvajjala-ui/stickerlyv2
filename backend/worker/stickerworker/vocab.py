"""Shared vocabulary used by the AI schemas, the policy and the database rows."""
from __future__ import annotations

KINDS = ("meme", "reaction", "scene", "cartoon", "text_post", "animal", "baby", "couple", "other")
LANGUAGES = ("en", "hi", "hinglish", "other", "none")
CAPTION_LANGUAGES = ("en", "hi", "hinglish")
NSFW_LEVELS = ("none", "suggestive", "explicit")
VIOLENCE_LEVELS = ("none", "mild", "graphic")
BEST_RECIPES = ("direct", "caption", "cutout", "skip")
RATINGS = ("general", "adult")

CAPTION_STYLES = (
    "reaction", "sarcastic", "savage", "wholesome", "desi", "filmy", "office",
    "flirty", "double_meaning", "spicy", "dark", "trend",
)
# The 18+ humour lane = adult *humour* only (clothed art, age-gated), never explicit.
# `flirty`/`double_meaning`/`spicy` are suggestive by nature, so they are blocked on photos of real
# people and on anything where minors may appear. `savage`/`dark` are crude but not sexual, so they
# may ride on a real person (still never explicit, never a court-protected person).
ADULT_STYLES = ("double_meaning", "spicy", "flirty", "savage", "dark")
SEXUAL_STYLES = frozenset({"flirty", "double_meaning", "spicy"})
# Adult styles that are allowed on photos of real people (not sexual).
NON_SEXUAL_ADULT_STYLES = ("savage", "dark")

# Categories that can never carry an image where minors are likely.
MINOR_BLOCKED_CATEGORIES = frozenset({"adult", "dark", "relationship"})

# stickers.recipe values (DB check constraint).
STICKER_RECIPES = ("direct", "caption", "cutout", "motion", "remake", "original", "upload")
# stickers.status values (DB check constraint). `held` = below the quality gate, waiting for an admin.
# `hidden` = unpublished by community reports (migration 20261204000001), waiting for an admin to restore or take down;
# or hidden for quality by the owner (10 Dec 2026: 70 stickers the "is it a sticker?" check would have kept back).
# or by the metadata stage's stricter safety reading (23 Dec 2026).
# stickers.hidden_reason says which: 'reports', 'safety:<rule>', or a reason code such as 'not_a_sticker:model_skip'.
STICKER_STATUSES = ("draft", "published", "held", "hidden", "rejected", "taken_down")

SOURCE_STATUSES = ("new", "screened", "analyzing", "analyzed", "used", "rejected", "failed", "taken_down")
TEXT_PURPOSES = ("caption", "judge", "pack_title", "trend", "rank")
VISION_PURPOSE = "analyze"
# Optional vision quality judge: one image per call, counted against budgets.vision_per_day.
QUALITY_PURPOSE = "quality_judge"

# The metadata stage's content labels (ai/metadata.py): mild-mature tones that describe a picture for the admin catalog.
# They never decide publication, and they are kept out of what the caption writer and the GPT editor are given
# (ai/prompts._picture), so a label never steers a generated caption (owner, 20 Dec).
CONTENT_LABELS = ("innuendo", "romantic", "flirty", "profanity", "savage", "dark")

# Words the metadata stage's `subject` uses for a child. Any of them makes a picture count as one that may show a
# minor before captions are written (pipeline/create.generation_analysis): stricter only, never looser.
CHILD_SUBJECTS = frozenset({"baby", "babies", "kid", "kids", "child", "children", "toddler", "infant", "newborn",
                            "schoolkid", "schoolgirl", "schoolboy", "little girl", "little boy", "bacha", "bachcha"})

# Collection topics whose content defaults to the adult lane (18+). A source whose topic_hint matches keeps its
# sticker out of the general lane (policy.decide adult_floor). Keys and their " "-spaced topic_hint forms.
ADULT_TOPIC_HINTS = frozenset({"adult humor", "adult humour", "dirty jokes", "dark memes", "spicy memes",
                               "double meaning"})
