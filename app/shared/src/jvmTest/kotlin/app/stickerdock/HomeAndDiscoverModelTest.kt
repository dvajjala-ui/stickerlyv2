package app.stickerdock

import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.discover.RemotePack
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.host.TargetKind
import app.stickerdock.host.WhatsAppState
import app.stickerdock.host.WhatsAppTarget
import app.stickerdock.library.PackInfo
import app.stickerdock.library.StickerItem
import app.stickerdock.ui.BlockShape
import app.stickerdock.ui.DiscoverItem
import app.stickerdock.ui.HERO_STICKERS
import app.stickerdock.ui.HomeSection
import app.stickerdock.ui.HomeShelf
import app.stickerdock.ui.LikeText
import app.stickerdock.ui.PackStep
import app.stickerdock.ui.creditLine
import app.stickerdock.ui.discoverItems
import app.stickerdock.ui.featuredPack
import app.stickerdock.ui.homeColumns
import app.stickerdock.ui.homeGridSize
import app.stickerdock.ui.homeHero
import app.stickerdock.ui.homeSections
import app.stickerdock.ui.homeShelf
import app.stickerdock.ui.homeShelves
import app.stickerdock.ui.moodFaces
import app.stickerdock.ui.packStep
import app.stickerdock.ui.playingIds
import app.stickerdock.ui.stickerBlocks
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull

/** What Home and Discover show and in what order, so the two keep their different jobs. */
class HomeAndDiscoverModelTest {
    private fun sections(stickers: Boolean? = true, searching: Boolean = false, found: Boolean = false, shelves: Int = 3,
                         discover: Boolean = true, week: Boolean = false, packs: Boolean = true, whatsApp: Boolean = true, hero: Boolean = true) =
        homeSections(stickers, searching, found, shelves, discover, week, packs, whatsApp, hero)

    private fun stickers(count: Int) = (1..count).map { RemoteSticker("s$it", filePath = "$it.webp") }
    private fun pack(id: String, count: Int = 12, rating: String = "general") = RemotePack(id, id, stickerCount = count, rating = rating)

    @Test fun homeWithStickersIsAboutThemAndNeverPointsAtDiscover() {
        assertEquals(listOf(HomeSection.SEARCH, HomeSection.MOODS, HomeSection.HERO, HomeSection.REPLY, HomeSection.SHELVES,
            HomeSection.STICKERS, HomeSection.PACKS,
            HomeSection.WHATSAPP), sections())
        assertEquals(HomeSection.WEEK, sections(week = true)[6], "the weekly recap follows the grid")
        assertFalse(HomeSection.SHELVES in sections(shelves = 1), "one shelf needs no tabs")
    }

    @Test fun homeOffersDiscoverOnlyWhereYourOwnStickersFallShort() {
        assertEquals(listOf(HomeSection.SEARCH, HomeSection.MOODS, HomeSection.START, HomeSection.DISCOVER, HomeSection.REPLY),
            sections(stickers = false, shelves = 0, packs = false, whatsApp = false))
        assertEquals(listOf(HomeSection.SEARCH, HomeSection.MOODS, HomeSection.SHELVES, HomeSection.RESULTS, HomeSection.DISCOVER,
            HomeSection.REPLY),
            sections(searching = true, found = true))
        assertFalse(HomeSection.DISCOVER in sections(searching = true, found = false), "the nothing-found card has the button")
        assertFalse(HomeSection.DISCOVER in sections(stickers = false, discover = false))
    }

    @Test fun homeWaitsForTheLibraryInsteadOfCallingItEmpty() {
        val waiting = sections(stickers = null, shelves = 0, packs = false)
        assertEquals(HomeSection.WAITING, waiting[2])
        assertFalse(HomeSection.START in waiting)
        assertFalse(HomeSection.HERO in waiting)
    }

    @Test fun homeOpensOnTheFirstShelfThatFillsARow() {
        assertEquals(listOf(HomeShelf.RECENT, HomeShelf.LIKED, HomeShelf.NEW), homeShelves(1, 1, 1))
        assertEquals(HomeShelf.RECENT, homeShelf(null, 3, 9, 9))
        assertEquals(HomeShelf.LIKED, homeShelf(null, 2, 3, 9))
        assertEquals(HomeShelf.NEW, homeShelf(null, 1, 0, 9), "one sent sticker does not empty the screen")
        assertEquals(HomeShelf.LIKED, homeShelf(HomeShelf.LIKED, 9, 1, 9), "a picked tab stays")
        assertEquals(HomeShelf.RECENT, homeShelf(HomeShelf.LIKED, 9, 0, 9), "unless its last sticker is gone")
        assertNull(homeShelf(null, 0, 0, 0))
    }

    private fun own(id: String, moving: Boolean = false, label: String = id, tags: String = "") = StickerItem(id, id,
        if (moving) StickerKind.ANIMATED else StickerKind.STATIC, Rating.GENERAL, false, 1, 1, label, tags, "", "IMPORT", null, false, 0)

    @Test fun theBigRowLeadsWithMovingStickersAndLeavesSmallLibrariesToTheGrid() {
        val still = (1..9).map { own("s$it") }
        val moving = listOf(own("m1", moving = true), own("m2", moving = true))
        val hero = homeHero(recent = still.take(2), liked = listOf(still[4]), moving = moving, newest = still)
        assertEquals(listOf("m1", "m2", "s5", "s1", "s2"), hero.map { it.id }, "moving first, then a turn from each source, none twice")
        assertEquals(listOf("m2", "m1", "s5"), homeHero(still.take(2), listOf(still[4]), moving, still, below = setOf("m1", "s1", "s2")).take(3).map { it.id },
            "not the ones the grid below starts with")
        assertEquals(emptyList(), homeHero(emptyList(), emptyList(), moving, still.take(3)), "five stickers are the grid's job")
        assertEquals(HERO_STICKERS, homeHero(emptyList(), emptyList(), emptyList(), (1..40).map { own("n$it") }).size)
    }

    @Test fun aMoodIsShownByTheStickerThatSaysItBest() {
        val packOnly = own("pack", moving = true, label = "Holi")
        val inside = own("inside", moving = true, label = "Lollipop")
        val word = own("word", label = "Itna lol")
        val moving = own("moving", moving = true, tags = "sad lol")
        val faces = moodFaces(listOf("lol", "sad", "party"), mapOf("lol" to listOf(packOnly, inside, word, moving), "sad" to listOf(moving)))
        assertEquals(mapOf("lol" to moving), faces, "one sticker stands for one mood; the others keep their emoji")
        assertEquals(word, moodFaces(listOf("lol"), mapOf("lol" to listOf(packOnly, inside, word)))["lol"])
        assertEquals(inside, moodFaces(listOf("lol"), mapOf("lol" to listOf(packOnly, inside)))["lol"])
    }

    @Test fun aPackOffersWhatsAppOnlyWhenItCanGoThere() {
        fun pack(count: Int) = PackInfo("p", "P", "", StickerKind.STATIC, Rating.GENERAL, false, count, false, 1, null, "USER", null, false, 0)
        val on = WhatsAppState(listOf(WhatsAppTarget("a", "WhatsApp", "com.whatsapp", 0, TargetKind.WHATSAPP, ready = true)))
        assertEquals(PackStep.ADD, packStep(pack(3), on, true))
        assertEquals(PackStep.NONE, packStep(pack(2), on, true))
        assertEquals(PackStep.NONE, packStep(pack(31), on, true))
        assertEquals(PackStep.NONE, packStep(pack(3), WhatsAppState(), true), "no WhatsApp found")
        assertEquals(PackStep.ADDED, packStep(pack(3), on.copy(added = mapOf("p" to setOf("a"))), true))
        assertEquals(PackStep.SEND, packStep(pack(3), on.copy(added = mapOf("p" to setOf("a"))), false), "the iPhone never claims it")
    }

    @Test fun theGridFillsItsRows() {
        assertEquals(listOf(2, 2, 3, 3, 5), listOf(homeColumns(1, false), homeColumns(4, false), homeColumns(5, false), homeColumns(24, false), homeColumns(2, true)))
        assertEquals(listOf(10, 9, 10), listOf(2, 3, 5).map(::homeGridSize))
        assertEquals(setOf("a", "c"), playingIds(listOf(own("a", true), own("b"), own("c", true), own("d", true)), 2))
    }

    @Test fun theWallMixesSizesAndKeepsItsShapeWhenMoreLoads() {
        val wall = stickerBlocks(stickers(14), mixed = true)
        assertEquals(listOf(BlockShape.BIG_LEFT, BlockShape.ROW, BlockShape.BIG_RIGHT, BlockShape.ROW, BlockShape.ROW), wall.map { it.shape })
        assertEquals(stickers(14), wall.flatMap { it.stickers }, "every sticker once, best first")
        assertEquals(wall.take(4), stickerBlocks(stickers(40), mixed = true).take(4))
        assertEquals(setOf(BlockShape.ROW), stickerBlocks(stickers(12), mixed = false).map { it.shape }.toSet())
    }

    @Test fun browseLeadsWithOnePackAndPutsTheRestInsideTheWall() {
        val packs = listOf(pack("a"), pack("b"), pack("c"))
        val items = discoverItems(packs, stickers(12), searching = false, featured = packs[1], forYou = true)
        assertEquals(listOf("featured", "for-you", "stickers-title", "block-s1", "block-s4", "packs", "block-s7", "block-s10"), items.map { it.key })
        assertEquals(listOf("a", "c"), assertIs<DiscoverItem.Packs>(items[5]).packs.map { it.id }, "the featured pack is not repeated")
        // Only packs, or only stickers, is still a page.
        assertEquals(listOf("featured", "packs"), discoverItems(packs, emptyList(), false, packs[0], false).map { it.key })
        assertEquals(listOf("stickers-title", "block-s1"), discoverItems(emptyList(), stickers(2), false, null, false).map { it.key })
    }

    @Test fun rankingsStandOnThePageOnlyWhenThereAreSome() {
        val packs = listOf(pack("a"), pack("b"))
        val items = discoverItems(packs, stickers(9), searching = false, featured = packs[0], forYou = true, topStickers = true, topPacks = true)
        assertEquals(listOf("featured", "for-you", "top-stickers", "stickers-title", "block-s1", "block-s4", "packs", "top-packs", "block-s7"),
            items.map { it.key })
        assertFalse(discoverItems(packs, stickers(9), searching = true, featured = null, forYou = false, topStickers = true, topPacks = true)
            .any { it.key.startsWith("top-") }, "a search answers the search")
    }

    @Test fun likeCountsAreShortAndHiddenWhileLow() {
        assertNull(LikeText.count(null))
        assertNull(LikeText.count(2))
        assertEquals(listOf("3", "999", "1k", "1.2k", "9.9k", "12k"), listOf(3, 999, 1_050, 1_234, 9_999, 12_345).map(LikeText::count))
    }

    @Test fun aSearchListsFoundPacksThenStickersInEqualSizes() {
        val items = discoverItems(listOf(pack("a")), stickers(6), searching = true, featured = null, forYou = false)
        assertEquals(listOf("packs", "stickers-title", "block-s1", "block-s4"), items.map { it.key })
        assertEquals(BlockShape.ROW, assertIs<DiscoverItem.Wall>(items[2]).block.shape)
    }

    @Test fun theFeaturedPackIsNewToYouAndAnAdultOneOnlyLeadsItsOwnTopic() {
        val packs = listOf(pack("adult", rating = "adult"), pack("mine"), pack("small", count = 3), pack("full"))
        assertEquals("full", featuredPack(packs, null) { it.id == "mine" }?.id)
        assertEquals("adult", featuredPack(packs, "adult") { false }?.id)
        assertEquals("small", featuredPack(packs.take(3), null) { it.id == "mine" }?.id)
        assertNull(featuredPack(packs, null) { true })
    }

    @Test fun aBigStickerNamesItsMakerOrItsSource() {
        assertEquals("By maker_0123456789ab", creditLine(buildJsonObject { put("site", "community"); put("author", "maker_0123456789ab") }))
        assertEquals("From Pinterest", creditLine(buildJsonObject { put("site", "Pinterest") }))
        assertNull(creditLine(null))
    }
}
