package app.stickerdock

import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.library.PackTidy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PackTidyTest {
    private fun row(name: String, count: Int, kind: StickerKind = StickerKind.STATIC, created: Long = 0, rating: Rating = Rating.GENERAL) =
        PackTidy.Row("$name@$created", name, kind.name, rating.name, count, created)

    private fun List<PackTidy.Group>.named(base: String, kind: StickerKind = StickerKind.STATIC) =
        single { it.base == base && it.packs.first().kind == kind.name }

    // The owner's phone, 8 Dec: two imports of the WhatsApp folder, Sticker.ly codes, and four spellings of "My stickers".
    private val phone = listOf(
        row("From WhatsApp", 30, created = 1), row("From WhatsApp 2", 30, created = 2), row("From WhatsApp 3", 3, created = 3),
        row("From WhatsApp", 30, created = 10), row("From WhatsApp 2", 21, created = 11),
        row("From WhatsApp · Animated", 30, StickerKind.ANIMATED, created = 1),
        row("angry [ZBTPUA]", 9, StickerKind.ANIMATED),
        row("likedPack_0 [c_likedSticker_0]", 8, StickerKind.ANIMATED), row("likedPack_0 [c_likedSticker_1]", 4),
        row("My Stickers", 2), row("My stickers", 17), row("My stickers []", 2), row("My Stickers 20", 4),
        row("Pack 1", 4), row("Memoji", 12), row("Spicy · 18+", 5, rating = Rating.ADULT),
    )

    @Test fun repeatedImportsBecomeOneSeriesOfFullPacksOldestFirst() {
        val series = PackTidy.plan(phone).named("From WhatsApp")
        assertEquals(listOf(1L, 2L, 3L, 10L, 11L), series.packs.map { it.createdAt })
        assertEquals(4, series.kept, "114 stickers fill four packs of 30")
        assertEquals(listOf("From WhatsApp", "From WhatsApp 2", "From WhatsApp 3", "From WhatsApp 4"), (0 until 4).map(series::nameAt))
    }

    @Test fun codesComeOffAndKindsStayApart() {
        val groups = PackTidy.plan(phone)
        assertEquals("angry", groups.named("angry", StickerKind.ANIMATED).nameAt(0), "no still sibling, so no · Animated")
        assertEquals("Liked stickers", groups.named("Liked stickers").nameAt(0))
        assertEquals("Liked stickers · Animated", groups.named("Liked stickers", StickerKind.ANIMATED).nameAt(0))
        assertEquals("From WhatsApp · Animated", groups.named("From WhatsApp", StickerKind.ANIMATED).nameAt(0))
        val mine = groups.named("My stickers")
        assertEquals(4, mine.packs.size, "\"My Stickers 20\" is a number on the same pack, not a name")
        assertEquals(1, mine.kept)
        assertEquals("My stickers", mine.nameAt(0), "the spelling most stickers came under")
    }

    @Test fun aPackAloneKeepsItsNameAndNumber() {
        val groups = PackTidy.plan(phone)
        assertEquals("Pack 1", groups.named("Pack").nameAt(0))
        assertEquals("Memoji", groups.named("Memoji").nameAt(0))
        assertEquals("Spicy · 18+", groups.single { it.packs.first().rating == Rating.ADULT.name }.nameAt(0))
    }

    @Test fun summaryCountsRenamesAndFoldsAndAnEmptyPlanSaysSo() {
        val summary = PackTidy.summary(PackTidy.plan(phone))
        assertEquals(PackTidy.Summary(renamed = 5, folded = 4), summary)
        assertEquals("Clean 5 pack names and fold 4 repeated packs into full ones.", PackTidy.describe(summary))
        val tidy = PackTidy.summary(PackTidy.plan(listOf(row("Memoji", 12), row("From WhatsApp", 30, created = 1),
            row("From WhatsApp 2", 4, created = 2))))
        assertTrue(tidy.isEmpty)
        assertEquals("Your packs were already tidy", PackTidy.done(tidy))
    }
}
