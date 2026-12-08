package app.stickerdock

import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.discover.ForYou
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.library.Origin
import app.stickerdock.library.StickerItem
import kotlin.test.Test
import kotlin.test.assertEquals

/** Home's "For you" row: which words it searches, and which Discover stickers it shows. */
class ForYouTest {
    private fun sent(tags: String) = StickerItem(
        id = tags, sha256 = tags, kind = StickerKind.STATIC, rating = Rating.GENERAL, vault = false, bytes = 1, frames = 1,
        label = "", tags = tags, emojis = "", origin = Origin.IMPORT.name, originRef = null, favorite = false, createdAt = 0,
    )

    private fun remote(id: String, rating: String = "general") = RemoteSticker(id, rating = rating, filePath = "$id.webp")

    @Test fun pickedMoodsComeFirstThenWordsThatKeepComingBackOnSentStickers() {
        val recent = listOf(sent("chai office"), sent("office monday"), sent("chai"), sent("cricket"), sent("office"))
        // office is on 3 sends, chai on 2, monday and cricket once: chance, not taste.
        assertEquals(listOf("lol", "office", "chai"), ForYou.terms(listOf("lol"), recent))
        assertEquals(listOf("office", "chai"), ForYou.terms(emptyList(), recent))
        // A picked mood is not searched twice, and three picks leave no room for learned words.
        assertEquals(listOf("chai", "office"), ForYou.terms(listOf("Chai"), recent))
        assertEquals(listOf("lol", "sad", "party"), ForYou.terms(listOf("lol", "sad", "party", "sleep"), recent))
    }

    @Test fun wordsThatSayNothingAboutTasteAreLeftOut() {
        val recent = List(4) { sent("sticker whatsapp stk 2024 hai ok") }
        assertEquals(emptyList(), ForYou.terms(emptyList(), recent))
    }

    @Test fun equalCountsGoToTheWordSentMostRecently() {
        val recent = listOf(sent("pyaar"), sent("gussa"), sent("pyaar"), sent("gussa"))
        assertEquals(listOf("pyaar", "gussa"), ForYou.terms(emptyList(), recent))
    }

    @Test fun theRowTakesTurnsSkipsWhatYouHaveAndShowsEachStickerOnce() {
        val lol = listOf(remote("a"), remote("b"), remote("c"))
        val chai = listOf(remote("b"), remote("d"), remote("e"))
        val row = ForYou.pick(listOf(lol, chai), owned = setOf("c"), includeAdult = false)
        assertEquals(listOf("a", "b", "d", "e"), row.map { it.id })
        assertEquals(listOf("a", "b"), ForYou.pick(listOf(lol, chai), owned = emptySet(), includeAdult = false, limit = 2).map { it.id })
    }

    @Test fun adultStickersOnlyAppearOnceTheViewerOptedIn() {
        val answer = listOf(remote("spicy", rating = "adult"), remote("plain"))
        assertEquals(listOf("plain"), ForYou.pick(listOf(answer), emptySet(), includeAdult = false).map { it.id })
        assertEquals(listOf("spicy", "plain"), ForYou.pick(listOf(answer), emptySet(), includeAdult = true).map { it.id })
    }
}
