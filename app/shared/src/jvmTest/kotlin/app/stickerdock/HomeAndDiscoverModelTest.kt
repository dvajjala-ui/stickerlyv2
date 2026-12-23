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
import app.stickerdock.ui.wallColumns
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
        assertEquals(stickers(14).toSet(), wall.flatMap { it.stickers }.toSet(), "every sticker once")
        assertEquals(listOf("s1", "s7"), listOf(wall[0], wall[2]).map { it.stickers[it.bigIndex].id }, "the group's best is the big one")
        assertEquals(wall.take(4), stickerBlocks(stickers(40), mixed = true).take(4))
        assertEquals(setOf(BlockShape.ROW), stickerBlocks(stickers(12), mixed = false).map { it.shape }.toSet())
    }

    @Test fun aMovingStickerTakesTheBigPlaceAndTheRestKeepTheirOrder() {
        val list = stickers(12).map { if (it.id in listOf("s4", "s6", "s11")) it.copy(kind = "animated") else it }
        val wall = stickerBlocks(list, mixed = true)
        fun ids(i: Int) = wall[i].stickers.map { it.id }
        assertEquals(listOf("s4", "s1", "s2"), ids(0), "the first moving one of the group")
        assertEquals(listOf("s3", "s5", "s6"), ids(1))
        assertEquals(listOf("s7", "s11", "s8"), ids(2), "on the right, in reading order: upper small, big, lower small")
        assertEquals(1, wall[2].bigIndex)
        assertEquals(list.toSet(), wall.flatMap { it.stickers }.toSet())
    }

    @Test fun nothingAlreadyOnTheWallMovesWhenAnotherPageArrives() {
        // 58 left of a page of 60, and the 59th, which arrives later, is a moving one: it must not take a place already given.
        val list = stickers(120).map { if (it.id == "s59") it.copy(kind = "animated") else it }
        val first = stickerBlocks(list.take(58), mixed = true, more = true)
        assertEquals(54, first.sumOf { it.stickers.size }, "a group that is not full waits")
        assertEquals(first, stickerBlocks(list, mixed = true).take(first.size))
        assertEquals(58, stickerBlocks(list.take(58), mixed = true, more = false).sumOf { it.stickers.size }, "at the end everything is shown")
        assertEquals(4, stickerBlocks(stickers(4), mixed = true, more = true).sumOf { it.stickers.size }, "and a lone short page is never hidden")
    }

    @Test fun aWiderScreenGetsMoreColumnsNotGiantTiles() {
        assertEquals(listOf(3, 3, 4, 4, 6), listOf(320f, 430f, 540f, 620f, 1200f).map(::wallColumns))
        val wall = stickerBlocks(stickers(18), mixed = true, columns = 4)
        assertEquals(listOf(5, 4, 5, 4), wall.map { it.stickers.size }, "beside a big one, two rows of two")
        assertEquals("s10", wall[2].stickers[wall[2].bigIndex].id)
    }

    private fun keys(packs: List<RemotePack>, count: Int, forYou: Boolean = false, topStickers: Boolean = false, topPacks: List<RemotePack> = emptyList(),
                     featured: RemotePack? = null, hint: Boolean = false, more: Boolean = false) =
        discoverItems(packs, stickers(count), false, featured, forYou, topStickers, topPacks, hint, more = more).map { it.key }

    @Test fun browseStartsWithTheWallAndPutsOneStripAfterEveryTwelveStickers() {
        val packs = listOf(pack("a"), pack("b"), pack("c"))
        assertEquals(listOf("wall", "wall", "hint", "wall", "wall", "for-you", "wall", "wall", "wall", "wall", "pack-b", "pack-a", "pack-c"),
            keys(packs, 24, forYou = true, featured = packs[1], hint = true).map { if (it.startsWith("block")) "wall" else it }, "the fresh pack leads, once")
        // While more stickers are on their way, a strip waits for its place in the wall.
        assertEquals(listOf("pack-a"), keys(packs, 30, more = true).filterNot { it.startsWith("block") })
        // Only packs, or only stickers, is still a page.
        assertEquals(listOf("pack-a", "pack-b", "pack-c"), keys(packs, 0, featured = packs[0]))
        assertEquals(listOf("block-s1"), keys(emptyList(), 2))
    }

    @Test fun aStripThatArrivesLateMovesNoOtherStrip() {
        val packs = (1..8).map { pack("p$it") }
        fun places(forYou: Boolean, top: Boolean) = keys(packs, 120, forYou, top, if (top) listOf(pack("p2"), pack("x"), pack("y")) else emptyList(), more = true)
            .let { all -> all.filter { it.startsWith("pack") }.associateWith { key -> all.takeWhile { it != key }.count { it.startsWith("block") } } }
        assertEquals(8, places(forYou = false, top = false)["pack-p1"])
        assertEquals(places(forYou = false, top = false), places(forYou = true, top = true))
    }

    @Test fun rankedPacksTheListLacksGetTheirOwnPlace() {
        val all = keys(listOf(pack("a")), 9, forYou = true, topStickers = true, topPacks = listOf(pack("a"), pack("x"), pack("y")))
        assertEquals(listOf("for-you", "pack-a", "top-stickers", "top-pack-x", "top-pack-y"), all.filterNot { it.startsWith("block") })
        assertFalse(discoverItems(listOf(pack("a")), stickers(9), searching = true, featured = null, forYou = false, topStickers = true, topPacks = listOf(pack("x")))
            .any { it.key.startsWith("top-") }, "a search answers the search")
    }

    @Test fun likeCountsAreShortAndHiddenWhileLow() {
        assertNull(LikeText.count(null))
        assertNull(LikeText.count(2))
        assertEquals(listOf("3", "999", "1k", "1.2k", "9.9k", "12k"), listOf(3, 999, 1_050, 1_234, 9_999, 12_345).map(LikeText::count))
    }

    @Test fun aSearchListsFoundPacksThenStickersInEqualSizes() {
        val items = discoverItems(listOf(pack("a")), stickers(6), searching = true, featured = null, forYou = false)
        assertEquals(listOf("pack-a", "block-s1", "block-s4"), items.map { it.key })
        assertEquals(BlockShape.ROW, assertIs<DiscoverItem.Wall>(items[1]).block.shape)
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
