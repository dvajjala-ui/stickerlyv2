package app.stickerdock

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.db.StickerDatabase
import app.stickerdock.library.AddResult
import app.stickerdock.library.Library
import app.stickerdock.library.Origin
import app.stickerdock.library.PackChangeListener
import app.stickerdock.library.SavedTray
import app.stickerdock.library.StickerFiles
import app.stickerdock.library.StickerFilter
import app.stickerdock.library.StickerItem
import java.util.Properties
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * ★ Saved → "Add to WhatsApp": which saved stickers go (the newest 30, still and moving apart, 18+ apart, at least 3)
 * and how the pack that carries them is built and refreshed.
 */
class SavedTrayTest {
    private fun saved(id: String, at: Long, kind: StickerKind = StickerKind.STATIC, rating: Rating = Rating.GENERAL,
                      vault: Boolean = false, favorite: Boolean = true) =
        StickerItem(id = id, sha256 = id, kind = kind, rating = rating, vault = vault, bytes = 1, frames = 1, label = "", tags = "",
            emojis = "", origin = "IMPORT", originRef = null, favorite = favorite, createdAt = at)

    @Test fun planTakesTheNewestThirtyOfEachKindAndKeepsEighteenPlusApart() {
        val still = (1..35).map { saved("s$it", at = it.toLong()) }
        val moving = (1..2).map { saved("m$it", at = 100L + it, kind = StickerKind.ANIMATED) }
        val adult = (1..4).map { saved("a$it", at = 200L + it, rating = Rating.ADULT) }
        val others = listOf(saved("vault", at = 999, vault = true), saved("plain", at = 998, favorite = false))

        val lanes = SavedTray.plan((still + moving + adult + others).shuffled(kotlin.random.Random(7)))

        // Still before moving, general before 18+.
        assertEquals(listOf(StickerKind.STATIC to Rating.GENERAL, StickerKind.STATIC to Rating.ADULT, StickerKind.ANIMATED to Rating.GENERAL),
            lanes.map { it.kind to it.rating })
        val general = lanes[0]
        assertEquals((35 downTo 6).map { "s$it" }, general.stickerIds)      // the newest 30, newest first
        assertEquals(35, general.saved)
        assertEquals(5, general.leftOut)
        assertTrue(general.ready)
        assertEquals(listOf("a4", "a3", "a2", "a1"), lanes[1].stickerIds)
        assertTrue(lanes[1].ready)
        // Two moving stickers are not a WhatsApp pack yet: kept in the plan so the screen can say what is missing.
        assertEquals(listOf("m2", "m1"), lanes[2].stickerIds)
        assertFalse(lanes[2].ready)
        assertEquals(1, lanes[2].missing)
        // Vault stickers and ones that are not saved never go.
        assertTrue(lanes.none { lane -> "vault" in lane.stickerIds || "plain" in lane.stickerIds })
    }

    @Test fun planNeedsThreeAndIsEmptyWithoutSavedStickers() {
        assertTrue(SavedTray.plan(emptyList()).isEmpty())
        assertFalse(SavedTray.plan((1..2).map { saved("s$it", it.toLong()) }).single().ready)
        assertTrue(SavedTray.plan((1..3).map { saved("s$it", it.toLong()) }).single().ready)
        // The same sticker twice is one sticker.
        assertEquals(listOf("s1"), SavedTray.plan(listOf(saved("s1", 1), saved("s1", 1))).single().stickerIds)
    }

    @Test fun summarySaysWhichOnesGoAndWhichWait() {
        val still = (1..35).map { saved("s$it", it.toLong()) }
        val moving = (1..2).map { saved("m$it", 100L + it, kind = StickerKind.ANIMATED) }
        val adult = (1..4).map { saved("a$it", 200L + it, rating = Rating.ADULT) }
        assertEquals(
            "Goes to WhatsApp: the newest 30 of 35 still stickers and 4 18+ still stickers. 18+ stickers get their own pack. " +
                "2 moving stickers wait: a WhatsApp pack needs 3, so like 1 more in your library.",
            SavedTray.summary(SavedTray.plan(still + moving + adult)))
        assertEquals("Goes to WhatsApp: 5 still stickers and 3 moving stickers. Still and moving go in separate packs.",
            SavedTray.summary(SavedTray.plan(still.take(5) + (1..3).map { saved("m$it", 100L + it, kind = StickerKind.ANIMATED) })))
        assertEquals("1 still sticker waits: a WhatsApp pack needs 3, so like 2 more in your library.", SavedTray.summary(SavedTray.plan(still.take(1))))
        assertEquals("", SavedTray.summary(emptyList()))
    }

    @Test fun packNamesTellTheLanesApart() {
        assertEquals("Newest saved", SavedTray.packName(StickerKind.STATIC, Rating.GENERAL))
        assertEquals("Newest saved · moving", SavedTray.packName(StickerKind.ANIMATED, Rating.GENERAL))
        assertEquals("Newest saved 18+", SavedTray.packName(StickerKind.STATIC, Rating.ADULT))
        assertEquals("Newest saved 18+ · moving", SavedTray.packName(StickerKind.ANIMATED, Rating.ADULT))
    }

    // ---------------- the pack in the library ----------------

    private class MemoryFiles : StickerFiles {
        val data = mutableMapOf<String, ByteArray>()
        override fun write(id: String, bytes: ByteArray) { data[id] = bytes }
        override fun read(id: String) = data[id]
        override fun delete(id: String) { data.remove(id) }
        override fun path(id: String) = "/mem/$id.webp"
    }

    private lateinit var lib: Library
    private val changed = mutableListOf<String>()
    private var clock = 1_000L
    private var seq = 0

    @BeforeTest fun setUp() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties().apply { put("foreign_keys", "true") })
        StickerDatabase.Schema.create(driver)
        lib = Library(StickerDatabase(driver), MemoryFiles(), now = { clock++ }, newId = { "id-${++seq}" })
        lib.listener = PackChangeListener { changed += it }
    }

    private fun addSaved(salt: Int, rating: Rating = Rating.GENERAL): String {
        val id = (lib.addSticker(TestWebp.vp8(salt = salt), Origin.IMPORT, rating = rating) as AddResult.Added).id
        lib.setFavorite(id, true)
        return id
    }

    @Test fun syncBuildsThePackOnceAndOnlyWritesWhenTheSavedStickersChanged() {
        val (a, b, c, d) = (1..4).map { addSaved(it) }
        val packId = lib.syncSavedTray(StickerKind.STATIC, Rating.GENERAL, listOf(d, c, b))
        val pack = lib.pack(packId)!!
        assertEquals("Newest saved", pack.name)
        assertEquals(Library.STARRED, pack.origin)
        assertTrue(pack.onShelf, "the pack must be on the shelf for WhatsApp to read it")
        assertTrue(pack.whatsAppReady)
        assertEquals(listOf(d, c, b), lib.packStickers(packId).map { it.id })

        // Nothing new saved: same pack, not a byte written, so WhatsApp is not told to reload it.
        changed.clear()
        assertEquals(packId, lib.syncSavedTray(StickerKind.STATIC, Rating.GENERAL, listOf(d, c, b)))
        assertEquals(pack.dataVersion, lib.pack(packId)!!.dataVersion)
        assertTrue(changed.isEmpty())

        // One more saved and one un-saved: the same pack is refreshed, newest first.
        assertEquals(packId, lib.syncSavedTray(StickerKind.STATIC, Rating.GENERAL, listOf(a, d, c)))
        assertEquals(listOf(a, d, c), lib.packStickers(packId).map { it.id })
        assertNotEquals(pack.dataVersion, lib.pack(packId)!!.dataVersion)
        assertTrue(packId in changed)
        assertEquals(1, lib.packs().count { it.origin == Library.STARRED })
    }

    @Test fun syncKeepsEighteenPlusAndTheUsersOwnPacksApart() {
        val own = lib.createPack("Newest saved", StickerKind.STATIC)       // the user's pack with the same name
        val general = (1..3).map { addSaved(it) }
        val adult = (4..6).map { addSaved(it, rating = Rating.ADULT) }

        val generalPack = lib.syncSavedTray(StickerKind.STATIC, Rating.GENERAL, general)
        val adultPack = lib.syncSavedTray(StickerKind.STATIC, Rating.ADULT, adult)

        assertNotEquals(own, generalPack)
        assertTrue(lib.packStickers(own).isEmpty())
        assertNotEquals(generalPack, adultPack)
        assertEquals(Rating.GENERAL, lib.pack(generalPack)!!.rating)
        assertEquals(Rating.ADULT, lib.pack(adultPack)!!.rating)
        assertEquals("Newest saved 18+", lib.pack(adultPack)!!.name)
        // With 18+ off, the 18+ pack is not listed.
        assertTrue(lib.packs(includeAdult = false).none { it.id == adultPack })
    }

    @Test fun syncNeverPutsMoreThanThirtyInThePack() {
        val ids = (1..33).map { addSaved(it) }
        val packId = lib.syncSavedTray(StickerKind.STATIC, Rating.GENERAL, ids)
        assertEquals(ids.take(30), lib.packStickers(packId).map { it.id })
    }

    @Test fun planAndSyncTogetherMirrorTheSavedView() {
        val still = (1..4).map { addSaved(it) }
        val moving = (1..3).map { n ->
            (lib.addSticker(TestWebp.animated(extraBytes = 64 + n), Origin.IMPORT) as AddResult.Added).id.also { lib.setFavorite(it, true) }
        }
        lib.addSticker(TestWebp.vp8(salt = 50), Origin.IMPORT)      // in the library, not saved

        val lanes = SavedTray.plan(lib.stickers(StickerFilter(favoritesOnly = true, includeAdult = true, limit = 2000)))
        assertEquals(listOf(StickerKind.STATIC, StickerKind.ANIMATED), lanes.map { it.kind })
        val packs = lanes.filter { it.ready }.associate { it.kind to lib.syncSavedTray(it.kind, it.rating, it.stickerIds) }

        assertEquals(still.reversed(), lib.packStickers(packs.getValue(StickerKind.STATIC)).map { it.id })
        assertEquals(moving.reversed(), lib.packStickers(packs.getValue(StickerKind.ANIMATED)).map { it.id })
        assertEquals(StickerKind.ANIMATED, lib.pack(packs.getValue(StickerKind.ANIMATED))!!.kind)
        assertEquals(2, lib.shelfPacks().size)
    }
}
