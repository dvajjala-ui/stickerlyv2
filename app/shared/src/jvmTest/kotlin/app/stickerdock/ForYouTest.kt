package app.stickerdock

import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.discover.CaptionLanguage
import app.stickerdock.discover.ForYou
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.discover.StickerTwins
import app.stickerdock.discover.StickerWords
import app.stickerdock.library.Origin
import app.stickerdock.library.StickerItem
import app.stickerdock.ui.OnceSaved
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Discover's "For you" row and the sticker twins: what the phone makes of a person's stickers. */
class ForYouTest {
    private fun mine(tags: String, label: String = "", animated: Boolean = false, ref: String? = null, id: String = "$tags$label") = StickerItem(
        id = id, sha256 = "sha-$id", kind = if (animated) StickerKind.ANIMATED else StickerKind.STATIC, rating = Rating.GENERAL,
        vault = false, bytes = 1, frames = 1, label = label, tags = tags, emojis = "",
        origin = (if (ref != null) Origin.DISCOVER else Origin.IMPORT).name, originRef = ref, favorite = false, createdAt = 0,
    )

    private fun remote(id: String, tags: String = "", caption: String? = null, rating: String = "general", category: String? = null,
                       kind: String = "static", emojis: List<String> = emptyList()) =
        RemoteSticker(id, kind = kind, rating = rating, category = category, caption = caption, filePath = "$id.webp",
            tags = tags.split(' ').filter { it.isNotEmpty() }, emojis = emojis)

    private fun pick(pool: List<RemoteSticker>, signals: ForYou.Signals, day: Long = 1, adult: Boolean = false, limit: Int = ForYou.SHOWN,
                     owned: Set<String> = emptySet()) = ForYou.pick(pool, ForYou.taste(signals), adult, day, limit) { it.id in owned }

    private fun ForYou.Row.ids() = stickers.map { it.id }

    @Test fun onlyStickersThatShareWordsWithYoursAreForYou() {
        val pool = listOf(remote("cricket", "cricket match"), remote("office", "office boss"), remote("chai", "chai break"))
        val row = pick(pool, ForYou.Signals(sent = listOf(mine("office monday"), mine("chai"))))
        assertEquals(setOf("office", "chai"), row.ids().toSet(), "a popular sticker with nothing in common is not for you")
        assertEquals(setOf("office", "chai"), row.terms.toSet(), "the row names the words that decided it")
    }

    @Test fun nothingChosenMeansNoRow() {
        val pool = listOf(remote("a", "chai"))
        assertEquals(emptyList(), pick(pool, ForYou.Signals()).stickers)
        // Words that say nothing about taste are no taste either.
        assertEquals(emptyList(), pick(listOf(remote("a", "sticker whatsapp")), ForYou.Signals(sent = listOf(mine("sticker whatsapp stk 2024")))).stickers)
    }

    @Test fun aPickedMoodWorksBeforeAnythingWasSentAndFindsItThroughEmojisAndSpellings() {
        val pool = listOf(remote("boss", "office"), remote("laugh", emojis = listOf("😂")), remote("love", "pyar"))
        assertEquals(listOf("laugh"), pick(pool, ForYou.Signals(picks = listOf("lol"))).ids())
        assertEquals(listOf("love"), pick(pool, ForYou.Signals(picks = listOf("pyaar"))).ids())
        assertEquals(listOf("pyaar"), pick(pool, ForYou.Signals(picks = listOf("pyaar"))).terms, "in the words they picked")
    }

    @Test fun recentStickersCountMoreAndASendMoreThanASave() {
        val pool = listOf(remote("old", "cricket"), remote("new", "office"))
        val sent = List(3) { mine("office", id = "o$it") } + List(30) { mine("chutti", id = "x$it") } + List(3) { mine("cricket", id = "c$it") }
        assertEquals("new", pick(pool, ForYou.Signals(sent = sent)).ids().first())
        assertEquals("old", pick(pool, ForYou.Signals(sent = sent.reversed())).ids().first())
        assertEquals("new", pick(pool, ForYou.Signals(sent = listOf(mine("office")), saved = listOf(mine("cricket")))).ids().first())
        assertEquals("old", pick(pool, ForYou.Signals(likedInDiscover = listOf(remote("z", "cricket")), saved = listOf(mine("office")))).ids().first())
    }

    @Test fun languageAndMovingStickersSettleBetweenEqualWords() {
        val hinglish = List(4) { mine("chai", label = "Chai peena hai yaar $it") }
        val lines = listOf(remote("en", "chai", caption = "Time for tea"), remote("hi", "chai", caption = "Chalo chai yaar"))
        assertEquals("hi", pick(lines, ForYou.Signals(sent = hinglish)).ids().first())
        val motion = listOf(remote("still", "chai"), remote("moving", "chai", kind = "animated"))
        assertEquals("moving", pick(motion, ForYou.Signals(sent = List(4) { mine("chai", animated = true, id = "m$it") })).ids().first())
        assertEquals("still", pick(motion, ForYou.Signals(sent = List(4) { mine("chai", id = "s$it") })).ids().first())
    }

    @Test fun languagesAreToldApart() {
        assertEquals(CaptionLanguage.HINDI, CaptionLanguage.of("क्या बात है"))
        assertEquals(CaptionLanguage.HINGLISH, CaptionLanguage.of("Kya baat hai"))
        assertEquals(CaptionLanguage.ENGLISH, CaptionLanguage.of("Monday again"))
        assertNull(CaptionLanguage.of("😂"))
        assertNull(CaptionLanguage.of(null))
    }

    @Test fun theRowKeepsSomeVariety() {
        val office = (1..20).map { remote("o$it", "office boss", category = "office", caption = "Boss line $it") }
        val others = (1..8).map { remote("c$it", "chai", category = "funny", caption = "Chai line $it") }
        val row = pick(office + others, ForYou.Signals(sent = List(6) { mine("office boss", id = "s$it") } + mine("chai")))
        assertEquals(ForYou.SHOWN, row.stickers.size)
        assertEquals(ForYou.PER_CATEGORY, row.stickers.take(ForYou.PER_CATEGORY * 2).count { it.category == "office" })
        // One line on three pictures is shown once.
        val copies = (1..3).map { remote("k$it", "chai", caption = "Chai piyo") } + remote("d", "chai", caption = "Ek aur chai")
        assertEquals(2, pick(copies, ForYou.Signals(picks = listOf("chai"))).stickers.size)
    }

    @Test fun savedDeletedAndAdultStickersAreNeverSuggested() {
        val pool = listOf(remote("have", "chai"), remote("spicy", "chai", rating = "adult"), remote("new", "chai"))
        val signals = ForYou.Signals(picks = listOf("chai"))
        assertEquals(listOf("new"), pick(pool, signals, owned = setOf("have")).ids())
        assertEquals(setOf("new", "spicy"), pick(pool, signals, adult = true, owned = setOf("have")).ids().toSet())
        // A rating the app does not know is treated as 18+.
        assertEquals(emptyList(), pick(listOf(remote("odd", "chai", rating = "mature")), signals).ids())
    }

    @Test fun aDeletedStickerIsRememberedAfterTheLibraryForgetsIt() {
        val (a, b) = "11111111-1111-4111-8111-111111111111" to "22222222-2222-4222-8222-222222222222"
        val first = OnceSaved.merge(null, setOf(a, "not-an-id"))
        assertEquals(listOf(a), first)
        assertEquals(listOf(a, b), OnceSaved.merge(first.joinToString(","), setOf(b)), "gone from the library, still known")
        val many = (0 until OnceSaved.MAX + 5).joinToString(",") { "id$it" }
        assertEquals(OnceSaved.MAX, OnceSaved.merge(many, setOf(a)).size)
        assertEquals(a, OnceSaved.merge(many, setOf(a)).last())
    }

    @Test fun theRowIsTheSameAllDayAndMovesOnTheNext() {
        val pool = (1..60).map { remote("s$it", "chai mood$it", caption = "Line $it") }
        val signals = ForYou.Signals(picks = listOf("chai"))
        assertEquals(pick(pool, signals, day = 5).ids(), pick(pool, signals, day = 5).ids())
        assertNotEquals(pick(pool, signals, day = 5).ids(), pick(pool, signals, day = 6).ids())
        assertEquals(ForYou.day(0), ForYou.day(ForYou.DAY_MS - 1))
        assertEquals(1, ForYou.day(ForYou.DAY_MS))
    }

    @Test fun likenessIsZeroForNothingInCommonAndOneForTheSameWords() {
        val chai = StickerWords.of(remote("a", "chai office"))
        assertEquals(0.0, chai.likeness(StickerWords.of(remote("b", "cricket"))))
        assertEquals(1.0, chai.likeness(StickerWords.of(remote("c", "office chai"))), 1e-9)
        assertEquals(0.0, chai.likeness(StickerWords.of(remote("d"))), "a sticker without words is like nothing")
    }

    // ---------------------------------------------------------------- sticker twins

    private fun twins(mine: List<StickerItem>, pool: List<RemoteSticker>, found: Map<String, List<RemoteSticker>> = emptyMap(),
                      adult: Boolean = false, owned: Set<String> = emptySet()) =
        StickerTwins.pairs(mine, pool, found, adult) { it.id in owned }.map { it.mine.id to it.twin.id }

    @Test fun eachStickerGetsItsClosestTwinAndNoTwinIsUsedTwice() {
        val pool = listOf(remote("far", "cricket bat"), remote("boss", "office boss monday"), remote("desk", "office desk monday"))
        val sent = listOf(mine("office boss monday", id = "first"), mine("office monday boss", id = "second"), mine("rain", id = "alone"))
        assertEquals(listOf("first" to "boss", "second" to "desk"), twins(sent, pool), "a sticker nothing is close to has no pair")
    }

    @Test fun aSavedStickerIsComparedWithWhatDiscoverCallsRelatedAndNeverWithItself() {
        val pool = listOf(remote("pool", "office boss"))
        val sent = listOf(mine("office boss", ref = "self", id = "m"))
        val related = listOf(remote("self", "office boss"), remote("near", "office boss"))
        assertEquals(listOf("m" to "near"), twins(sent, pool, mapOf("m" to related)))
        assertEquals(listOf("m" to "pool"), twins(sent, pool), "without an answer the stickers already here are compared")
        assertEquals(emptyList(), twins(sent, emptyList(), mapOf("m" to related), owned = setOf("near")), "a twin you have is no news")
    }

    @Test fun twinsKeepTo18PlusRulesToo() {
        val pool = listOf(remote("spicy", "office boss", rating = "adult"))
        assertTrue(twins(listOf(mine("office boss")), pool).isEmpty())
        assertFalse(twins(listOf(mine("office boss")), pool, adult = true).isEmpty())
    }
}
