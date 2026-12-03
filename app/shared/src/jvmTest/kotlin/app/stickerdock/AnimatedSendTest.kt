package app.stickerdock

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules
import app.stickerdock.core.Webp
import app.stickerdock.db.StickerDatabase
import app.stickerdock.discover.DiscoverSaver
import app.stickerdock.library.AddResult
import app.stickerdock.library.Library
import app.stickerdock.library.Origin
import app.stickerdock.library.StickerFiles
import app.stickerdock.library.StickerFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.Properties
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Real multi-frame animated stickers through the library, the Discover repair, and the A25 query batching. */
class AnimatedSendTest {
    private class MemoryFiles : StickerFiles {
        val data = mutableMapOf<String, ByteArray>()
        override fun write(id: String, bytes: ByteArray) { data[id] = bytes }
        override fun read(id: String) = data[id]
        override fun delete(id: String) { data.remove(id) }
        override fun path(id: String) = "/mem/$id.webp"
    }

    private lateinit var lib: Library
    private var clock = 1_000L
    private var seq = 0

    @BeforeTest fun setUp() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties().apply { put("foreign_keys", "true") })
        StickerDatabase.Schema.create(driver)
        lib = Library(StickerDatabase(driver), MemoryFiles(), now = { clock++ }, newId = { "id-${++seq}" })
    }

    private fun problem(bytes: ByteArray) = StickerRules.problem(StickerKind.ANIMATED, Webp.inspect(bytes), bytes.size)

    @Test fun aGenuineMultiFrameAnimationIsAcceptedAndPacksAsAnimated() {
        val ids = (1..3).map { n ->
            val bytes = TestWebp.animated(frames = 6 + n, frameMs = 40)
            assertNull(problem(bytes))
            val added = lib.addSticker(bytes, Origin.DISCOVER)
            assertIs<AddResult.Added>(added)
            assertEquals(StickerKind.ANIMATED, lib.sticker(added.id)!!.kind)
            added.id
        }
        val pack = lib.savedPack(StickerKind.ANIMATED, Rating.GENERAL)
        assertEquals(ids, lib.addToPack(pack, ids).added)
        lib.setShelf(pack, true)
        assertEquals(listOf(pack), lib.shelfPacks().map { it.id }, "three animations make a WhatsApp-ready animated pack")
        // ...and a static sticker never lands in it.
        val static = (lib.addSticker(TestWebp.vp8(salt = 9), Origin.IMPORT) as AddResult.Added).id
        assertTrue(lib.addToPack(pack, listOf(static)).skipped.containsKey(static))
    }

    @Test fun repairFixesNearMissesWithoutReencoding() {
        val zeroMs = TestWebp.animated(frames = 4, frameMs = 0)
        assertNotNull(problem(zeroMs))
        assertNull(problem(DiscoverSaver.repairAnimated(zeroMs)))

        val tooLong = TestWebp.animated(frames = 3, frameMs = 4_000)
        assertNotNull(problem(tooLong))
        val trimmed = DiscoverSaver.repairAnimated(tooLong)
        assertNull(problem(trimmed))
        assertTrue(Webp.inspect(trimmed)!!.durationMs <= StickerRules.MAX_ANIMATION_MS)

        val heavy = TestWebp.animated(frames = 4, extraBytes = 160_000)
        assertTrue(heavy.size > StickerRules.ANIMATED_MAX_BYTES)
        val lighter = DiscoverSaver.repairAnimated(heavy)
        assertNull(problem(lighter))
        assertTrue(Webp.inspect(lighter)!!.frames >= 2)
    }

    @Test fun repairLeavesValidAndNonAnimatedBytesAlone() {
        val ok = TestWebp.animated(frames = 5, frameMs = 60)
        assertSame(ok, DiscoverSaver.repairAnimated(ok))
        val still = TestWebp.vp8(salt = 3)
        assertSame(still, DiscoverSaver.repairAnimated(still))
        val garbage = byteArrayOf(1, 2, 3)
        assertSame(garbage, DiscoverSaver.repairAnimated(garbage))
    }

    @Test fun gridQueriesCollapseABurstOfWrites() = runBlocking(Dispatchers.Default) {
        var emissions = 0
        val last = withTimeout(20_000) { coroutineScope {
            val flow = lib.stickersFlow(StickerFilter(limit = 100)).onEach { emissions++ }
            val firstSeen = flow.first()
            assertTrue(firstSeen.isEmpty(), "the first result is not delayed")
            val writer = async { (1..30).forEach { lib.addSticker(TestWebp.vp8(salt = it), Origin.IMPORT) } }
            emissions = 0
            val settled = flow.first { it.size == 30 }
            writer.await()
            settled }
        }
        assertEquals(30, last.size)
        assertTrue(emissions < 30, "30 row writes re-ran the grid query $emissions times")
    }
}
