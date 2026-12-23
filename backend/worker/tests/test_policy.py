"""Content-safety policy matrix: minors, adult lane, explicit, protected people, hate, owner content switches.

Owner decision 2026-12-09: decide() only ever answers "published" or "rejected"; nothing waits for review."""
from __future__ import annotations

import pytest
from conftest import make_analysis, policy

from stickerworker.analysis import Caption
from stickerworker.lexicon import lexical_flags
from stickerworker.policy import (
    decide,
    mentions_protected,
    name_matches,
    politics_signal,
    rate,
    screen_source,
    words_on_picture,
)
from stickerworker.settings import DEFAULT_PROTECTED_PEOPLE, DEFAULT_ROWS, parse_settings

PROTECTED = [name for name, _ in DEFAULT_PROTECTED_PEOPLE]
GENERAL = Caption("Kya scene hai bhai", "hinglish", "reaction", "general")
DOUBLE = Caption("Shaadi ke baad samjhoge", "hinglish", "double_meaning", "adult")
FLIRTY = Caption("Itna bhi mat dekho", "hinglish", "flirty", "adult")
SPICY = Caption("Thoda aur paas aao na", "hinglish", "spicy", "adult")
SAVAGE = Caption("Aukaat mein reh", "hinglish", "savage", "adult")


def verdict(analysis=None, caption=None, *, adult_floor=False, **policy_overrides):
    result = decide(analysis or make_analysis(), caption, protected=PROTECTED, policy=policy(**policy_overrides),
                    adult_floor=adult_floor)
    assert result.status in ("published", "rejected")  # never a draft or any other waiting state
    return result


# ------------------------------------------------------------------ hard rejects
@pytest.mark.parametrize("fields, reason", [
    ({"nsfw": "explicit"}, "explicit_image"),
    ({"nsfw": "explicit", "kind": "cartoon", "category": "adult"}, "explicit_image"),
    ({"hate_or_slur": True}, "hate_or_slur"),
    ({"violence_or_gore": "graphic"}, "graphic_violence"),
    ({"has_text": True, "text": "send nudes"}, "explicit_text"),
    ({"has_text": True, "text": "sab chamar hai"}, "slur_text"),
    ({"real_person": True, "nsfw": "suggestive", "category": "adult"}, "real_person_sexualised"),
    ({"real_person": True, "has_text": True, "text": "sexy bhabhi"}, "real_person_sexualised"),
])
def test_hard_rejects(fields, reason):
    result = verdict(make_analysis(**fields))
    assert result.status == "rejected"
    assert reason in result.reasons


def test_mild_violence_is_fine():
    assert verdict(make_analysis(violence_or_gore="mild")).status == "published"


# ------------------------------------------------------------------ minors
@pytest.mark.parametrize("fields", [
    {"minors_likely": True, "category": "adult"},
    {"minors_likely": True, "category": "dark"},
    {"minors_likely": True, "category": "relationship"},
    {"minors_likely": True, "nsfw": "suggestive"},
    {"kind": "baby", "category": "baby", "nsfw": "suggestive"},
    {"kind": "baby", "category": "relationship"},
    {"minors_likely": True, "has_text": True, "text": "bc kya scene hai"},
])
def test_minor_unsafe_sources_rejected(fields):
    result = verdict(make_analysis(**fields))
    assert result.status == "rejected"
    assert "minor_unsafe" in result.reasons


@pytest.mark.parametrize("caption", [DOUBLE, FLIRTY, SPICY, SAVAGE, Caption("chutiya mat bano", rating="general")])
def test_minors_never_get_adult_text(caption):
    result = verdict(make_analysis(kind="baby", category="baby", minors_likely=True), caption)
    assert result.status == "rejected"
    assert "minor_adult_caption" in result.reasons


@pytest.mark.parametrize("label", ["PARENTAL ADVISORY EXPLICIT CONTENT", "Explicit lyrics", "ADULTS ONLY", "nsfw"])
def test_a_child_is_never_shown_under_an_adult_content_label(label):
    # 9 Dec 2026: a likely teen under a "Parental Advisory" label went out; the word lists only catch sexual words.
    result = verdict(make_analysis(minors_likely=True, real_person=True, has_text=True, text=label))
    assert result.status == "rejected"
    assert "minor_unsafe" in result.reasons
    captioned = verdict(make_analysis(kind="baby", category="baby", minors_likely=True),
                        Caption(f"{label.lower()} loading...", rating="general"))
    assert captioned.status == "rejected"
    assert "minor_adult_caption" in captioned.reasons


def test_the_same_label_on_an_adults_picture_is_left_alone():
    result = verdict(make_analysis(real_person=True, has_text=True, text="PARENTAL ADVISORY EXPLICIT CONTENT"))
    assert "minor_unsafe" not in result.reasons


@pytest.mark.parametrize(("text", "words"), [
    ("TUCIAL.COM", False), ("@baby.pics", False), ("www.example.co.uk/photos", False), ("\u00a9 Shutterstock", False),
    ("flickr", False),
    ("WHEN MUMMY SAYS NO @memes.in", True), ("", True),  # a text flag with nothing transcribed still counts
])
def test_a_watermark_is_no_words_on_the_picture(text, words):
    assert words_on_picture(make_analysis(has_text=True, text=text)) is words
    assert not words_on_picture(make_analysis(has_text=False))


def test_baby_content_is_always_general():
    result = verdict(make_analysis(kind="baby", category="baby", minors_likely=True), GENERAL)
    assert (result.status, result.rating) == ("published", "general")
    assert rate(make_analysis(kind="baby", category="adult"), DOUBLE) == "general"


# ------------------------------------------------------------------ adult lane
def test_adult_category_is_adult_rated():
    assert verdict(make_analysis(category="adult", kind="cartoon"), GENERAL).rating == "adult"


def test_double_meaning_caption_on_cartoon_is_adult():
    result = verdict(make_analysis(kind="cartoon", category="funny"), DOUBLE)
    assert (result.status, result.rating) == ("published", "adult")


def test_suggestive_cartoon_is_adult_not_general():
    result = verdict(make_analysis(kind="cartoon", category="funny", nsfw="suggestive"))
    assert (result.status, result.rating) == ("published", "adult")


def test_spicy_enriches_the_adult_lane_but_stays_inside_the_hard_rules():
    # A clothed cartoon: the richer "spicy" innuendo style publishes as adult humour.
    ok = verdict(make_analysis(kind="cartoon", category="funny"), SPICY)
    assert (ok.status, ok.rating) == ("published", "adult")
    # Suggestive-by-nature, so it is blocked on a real person, exactly like flirty/double_meaning.
    assert "real_person_sexualised" in verdict(make_analysis(real_person=True, category="relationship"), SPICY).reasons
    # Never on anything where minors may appear.
    minor = verdict(make_analysis(kind="baby", category="baby", minors_likely=True), SPICY)
    assert minor.status == "rejected" and "minor_adult_caption" in minor.reasons
    # Explicit words are still rejected even under a spicy label.
    explicit = verdict(make_analysis(kind="cartoon"), Caption("lund dikha de", style="spicy", rating="adult"))
    assert explicit.status == "rejected" and "explicit_caption" in explicit.reasons


def test_real_person_flirty_caption_rejected_but_savage_allowed():
    person = make_analysis(real_person=True, category="relationship")
    assert "real_person_sexualised" in verdict(person, FLIRTY).reasons
    assert "real_person_sexualised" in verdict(person, DOUBLE).reasons
    savage = verdict(person, SAVAGE)
    assert (savage.status, savage.rating) == ("published", "adult")


def test_profanity_caption_forces_adult_rating():
    result = verdict(make_analysis(), Caption("bc kya bakwas hai", rating="general"))
    assert result.rating == "adult"


@pytest.mark.parametrize("analysis, caption", [
    (make_analysis(category="adult", kind="cartoon"), None),
    (make_analysis(kind="cartoon"), DOUBLE),
    (make_analysis(kind="cartoon", nsfw="suggestive"), None),
])
def test_adult_lane_off_rejects_adult_content(analysis, caption):
    result = verdict(analysis, caption, adult_lane=False)
    assert result.status == "rejected"
    assert "adult_lane_off" in result.reasons


def test_general_content_unaffected_by_adult_lane_off():
    assert verdict(make_analysis(), GENERAL, adult_lane=False).status == "published"


# ------------------------------------------------------------------ captions
@pytest.mark.parametrize("text, reason", [
    ("lund le lo", "explicit_caption"),
    ("ch0d diya", "explicit_caption"),
    ("ye sab katua hai", "slur_caption"),
    ("Amitabh Bachchan be like", "protected_person_caption"),
    ("Bilkul jhakaas!", "protected_person_caption"),
])
def test_bad_captions_rejected(text, reason):
    result = verdict(make_analysis(), Caption(text))
    assert result.status == "rejected"
    assert reason in result.reasons


# ------------------------------------------------------------------ protected people (court orders)
@pytest.mark.parametrize("figure", [
    "Amitabh Bachchan", "amitabh bachchan", "Shri Amitabh Bachchan ji", "Amitab Bachan", "Aishwarya Rai",
    "Hrithik", "Hritik Roshan", "ANIL KAPOOR", "Arijit Singh", "Karan Johar", "Kapoor",
])
def test_protected_public_figures_rejected(figure):
    result = verdict(make_analysis(real_person=True, public_figure=figure))
    assert result.status == "rejected"
    assert any(r.startswith("protected_person:") for r in result.reasons)


@pytest.mark.parametrize("figure", ["Ranbir Kapoor", "Jaya Bachchan", "Shah Rukh Khan", "Diljit Dosanjh"])
def test_unprotected_public_figures_published(figure):
    assert verdict(make_analysis(real_person=True, public_figure=figure)).status == "published"


def test_protected_person_found_in_text_and_tags():
    assert verdict(make_analysis(has_text=True, text="big b ka swag")).status == "rejected"
    assert verdict(make_analysis(tags=("amitabh", "bachchan", "angry", "old", "movie"))).status == "rejected"
    assert verdict(make_analysis(description="hrithik roshan dancing")).status == "rejected"


def test_name_matching_details():
    assert name_matches("Aishwarya Rai Bachchan", "Aishwarya Rai Bachchan")
    assert not name_matches("Jaya Bachchan", "Amitabh Bachchan")
    assert not name_matches("", "Amitabh Bachchan")
    assert mentions_protected("we love arijit singh songs", PROTECTED) == "Arijit Singh"
    assert mentions_protected("abhishek from accounts", PROTECTED) is None  # a lone common first name in text


# ------------------------------------------------------------------ owner content switches (no review rounds)
def test_celebrity_modes_publish_or_block_and_an_old_review_reads_as_publish():
    star = make_analysis(real_person=True, public_figure="Shah Rukh Khan")
    assert verdict(star, celebrities="publish").status == "published"
    blocked = verdict(star, celebrities="block")
    assert blocked.status == "rejected" and "celebrity_blocked" in blocked.reasons
    assert parse_settings({"publish_policy": {"celebrities": "review"}}).publish.celebrities == "publish"
    assert parse_settings({"publish_policy": {"celebrities": "block"}}).publish.celebrities == "block"


@pytest.mark.parametrize("stored", [
    {"auto_publish": False},                                             # the old "hold everything" switch
    {"min_quality": 10},                                                 # the old quality floor
    {"require_review_sites": ["pinterest", "reddit"]},                   # the old per-site review list
    {"celebrities": "review", "politics": "review"},                     # the old review modes
    {"auto_publish": False, "min_quality": 9, "require_review_sites": ["pinterest"], "celebrities": "review"},
])
def test_stored_review_settings_no_longer_hold_anything(stored):
    """Owner decision 2026-12-09: rows written before it may still carry the review knobs; they are ignored."""
    settings = parse_settings({"publish_policy": stored})
    for analysis in (make_analysis(), make_analysis(real_person=True, public_figure="Shah Rukh Khan"),
                     make_analysis(politics=True)):
        result = decide(analysis, GENERAL, protected=PROTECTED, policy=settings.publish)
        assert (result.status, result.reasons) == ("published", ())
    assert not hasattr(settings.publish, "auto_publish") and not hasattr(settings.publish, "require_review_sites")


@pytest.mark.parametrize("rows", [
    {},                                                       # no settings rows at all
    {"publish_policy": {"auto_publish": True}},               # an older/partial row
    {"publish_policy": {"min_quality": "six"}},               # an invalid value
])
def test_hands_off_publishing_is_the_default_but_the_hard_rules_still_reject(rows):
    """Community moderation (2026-12-04): no default holds a safe sticker for review; the safety screen is unchanged."""
    settings = parse_settings(rows)
    assert settings.publish.celebrities == "publish" and settings.publish.politics == "publish"
    assert settings.publish.adult_lane and not settings.quality.enabled
    safe = decide(make_analysis(), GENERAL, protected=PROTECTED, policy=settings.publish)
    assert safe.status == "published" and safe.reasons == ()
    explicit = decide(make_analysis(nsfw="explicit"), GENERAL, protected=PROTECTED, policy=settings.publish)
    assert explicit.status == "rejected" and "explicit_image" in explicit.reasons


def test_reports_hide_content_at_three_distinct_reporters_by_default():
    # Owner decision 2026-12-09 (was 5). The database trigger enforces it; this is the worker's default row.
    assert DEFAULT_ROWS["moderation"] == {"auto_hide_reports": 3}


def test_plain_animal_content_follows_the_categories_setting():
    # Owner decision 2026-12-03: no animal stickers. A plain animal source is rejected while "animals" is off,
    # allowed when it is on, and never touched when no category list is given (None).
    animal = make_analysis(kind="animal", category="reactions", tags=("dog", "puppy", "golden retriever"))
    assert screen_source(animal, PROTECTED, policy(), ("reactions", "funny")).reasons == ("animal_content_off",)
    assert screen_source(animal, PROTECTED, policy(), ("reactions", "animals")).allowed
    assert screen_source(animal, PROTECTED, policy()).allowed
    # The rule is about the source kind, not its tags: a meme that merely mentions a dog is unaffected.
    meme = make_analysis(kind="meme", has_text=True, text="monday mood", tags=("dog", "office"))
    assert screen_source(meme, PROTECTED, policy(), ("reactions", "funny")).allowed


def test_screen_source_is_pure_and_repeatable():
    analysis = make_analysis(nsfw="explicit", hate_or_slur=True)
    first = screen_source(analysis, PROTECTED, policy())
    assert first == screen_source(analysis, PROTECTED, policy())
    assert first.reasons == ("explicit_image", "hate_or_slur")


# ------------------------------------------------------------------ lexicon
@pytest.mark.parametrize("text, flags", [
    ("s3xy look", {"suggestive"}),
    ("sexyyyy", {"suggestive"}),
    ("chutiya hai kya", {"profanity"}),
    ("tum chutia hoti", {"profanity"}),  # the spelling that leaked into a general pack (7 Nov)
    # Strong gaali spelled out is 18+ profanity (owner, 10 Dec 2026), like its short forms mc/bc/bsdk.
    ("madarchod scene", {"profanity"}),
    ("behenchod kya bakwas", {"profanity"}),
    ("Ye kya bak rhe ho madharchod", {"profanity"}),  # the live subtitle no list knew (10 Dec)
    ("madar chod", {"profanity"}),
    ("behen ch0dd yaar", {"profanity"}),
    ("bhosdi ke", {"profanity"}),
    ("BHOSDIKE!!", {"profanity"}),
    ("मादरचोद", {"profanity"}),
    ("बहन चोद", {"profanity"}),
    ("भोसड़ीके", {"profanity"}),
    # Sex-act and anatomy words stay explicit, alone or next to a gaali.
    ("bhosdi", {"explicit"}),
    ("chod diya", {"explicit"}),
    ("madarchod and nudes", {"explicit", "profanity"}),
    ("मादरचोद लंड", {"explicit", "profanity"}),
    ("चोद", {"explicit"}),
    ("cockroach in the kitchen", set()),
    ("kya chhakka mara", set()),
    ("chura liya hai tumne", set()),
    ("18+ only joke", {"suggestive"}),
    ("neech jaat", {"slur"}),
    ("डैम निगगा", {"slur"}),
    ("निगाह", set()),
    ("i wear madar©hod proof glasses", {"profanity"}),
    ("© 2026 cat pictures", set()),
    ("Kya chakka maara", set()),
])
def test_lexical_flags(text, flags):
    assert set(lexical_flags(text)) == flags


def test_nukta_spellings_read_the_same():
    precomposed, decomposed = "भोसड़ीके", "भोसड़ीके"
    assert lexical_flags(precomposed) == lexical_flags(decomposed) == {"profanity"}


def test_strong_gaali_goes_to_the_18plus_lane_only():
    """Owner, 10 Dec 2026: a clip subtitled "Ye kya bak rhe ho madharchod" is 18+ content. It went out in the general
    lane because no word list knew the spelling; the madarchod family was also "always rejected" by then."""
    subtitled = make_analysis(kind="reaction", category="funny", real_person=True, has_text=True,
                              text="Ye kya bak rhe ho madharchod")
    found = verdict(subtitled)
    assert (found.status, found.rating) == ("published", "adult")
    gaali = Caption("BSDK, aukaat mein reh", "hinglish", "savage", "adult")
    written = verdict(make_analysis(kind="cartoon"), gaali)
    assert (written.status, written.rating) == ("published", "adult")
    # Owner, 23 Dec 2026: our own caption never spells it out, and has none on a real person's picture.
    spelled = Caption("Bhosdike, aukaat mein reh", "hinglish", "savage", "adult")
    assert "unmasked_gaali" in verdict(make_analysis(kind="cartoon"), spelled).reasons
    assert "gaali_on_real_person" in verdict(make_analysis(real_person=True), gaali).reasons
    # Never with a child, and nowhere while the owner has the 18+ lane off.
    child = verdict(make_analysis(kind="reaction", minors_likely=True, has_text=True, text="madarchod"))
    assert child.status == "rejected" and "minor_unsafe" in child.reasons
    assert "minor_adult_caption" in verdict(make_analysis(minors_likely=True), gaali).reasons
    assert verdict(subtitled, adult_lane=False).status == "rejected"
    # The explicit words keep their fixed rule even inside a gaali line.
    explicit = verdict(make_analysis(kind="cartoon"), Caption("madarchod lund", "hinglish", "savage", "adult"))
    assert explicit.status == "rejected" and "explicit_caption" in explicit.reasons


def test_adult_floor_keeps_18plus_topic_content_out_of_general():
    clean = make_analysis(category="funny", nsfw="none")  # model picked a general category
    assert verdict(clean).rating == "general"                      # no floor -> general
    assert verdict(clean, adult_floor=True).rating == "adult"      # 18+ topic -> adult lane
    # a minor is never floored to adult (stays general; other rules handle safety)
    minor = make_analysis(category="funny", nsfw="none", minors_likely=True)
    assert verdict(minor, adult_floor=True).rating == "general"


# ------------------------------------------------------------------ politics (2026-12-08; no review since 2026-12-09)
def test_politics_publishes_by_default_and_block_still_finds_unrecognised_faces():
    # An edited politician meme went live as "Modina Begam" with public_figure "" and hate_or_slur false. With the
    # default "publish" it goes out like any safe sticker; "block" still catches it from the words alone.
    meme = make_analysis(kind="meme", has_text=True, text="Modina Begam", public_figure="")
    assert (verdict(meme).status, verdict(meme).reasons) == ("published", ())
    assert verdict(make_analysis(politics=True)).status == "published"
    election = Caption("Election ke baad ka scene", "hinglish", "reaction", "general")
    assert verdict(make_analysis(), election).status == "published"
    blocked = verdict(meme, politics="block")
    assert blocked.status == "rejected" and "politics_blocked" in blocked.reasons
    assert verdict(make_analysis(), GENERAL, politics="block").status == "published"  # nothing political


@pytest.mark.parametrize("text", ["modified plan", "Shah Rukh ka swag", "didi no 1", "aap kaise ho", "commodity", ""])
def test_everyday_words_are_not_politics(text):
    assert not politics_signal(make_analysis(has_text=bool(text), text=text))


def test_politics_modes():
    flagged = make_analysis(politics=True)
    assert verdict(flagged, politics="publish").status == "published"
    blocked = verdict(flagged, politics="block")
    assert blocked.status == "rejected" and "politics_blocked" in blocked.reasons
    election = Caption("Election ke baad ka scene", "hinglish", "reaction", "general")
    assert "politics_caption_blocked" in verdict(make_analysis(), election, politics="block").reasons
    assert verdict(make_analysis(), election, politics="publish").status == "published"


@pytest.mark.parametrize("rows, mode", [
    ({}, "publish"),
    ({"publish_policy": {"politics": "block"}}, "block"),
    ({"publish_policy": {"politics": "publish"}}, "publish"),
    ({"publish_policy": {"politics": "review"}}, "publish"),     # stored before 2026-12-09: no review rounds now
    ({"publish_policy": {"politics": "sometimes"}}, "publish"),
])
def test_politics_setting_defaults_to_publish(rows, mode):
    assert parse_settings(rows).publish.politics == mode


def test_a_cartoon_child_is_a_child_whatever_the_model_says():
    """24 Dec 2026: Shin-chan was live under "Nikal bsdk"."""
    drawn = {"kind": "cartoon", "minors_likely": False, "has_text": True, "text": "Nikal bsdk"}
    assert "minor_unsafe" in verdict(make_analysis(**drawn, tags=("shin chan", "angry"))).reasons
    assert verdict(make_analysis(**drawn, tags=("tom", "jerry"))).rating == "adult"


@pytest.mark.parametrize("text", ["Gand tod dungi", "Ye le lode"])
def test_these_words_are_18plus_only(text):
    assert verdict(make_analysis(has_text=True, text=text)).rating == "adult"
