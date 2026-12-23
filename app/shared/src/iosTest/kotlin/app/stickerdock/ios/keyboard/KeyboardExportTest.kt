package app.stickerdock.ios.keyboard

import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.ios.Dirs
import app.stickerdock.ios.MemoryFiles
import app.stickerdock.ios.TestWebp
import app.stickerdock.ios.addTestSticker
import app.stickerdock.ios.newTestLibrary
import app.stickerdock.ios.toNSData
import app.stickerdock.library.AddResult
import app.stickerdock.library.Library
import app.stickerdock.library.Origin
import platform.Foundation.writeToFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The iPhone keyboard's index: what may be in it, what must leave it, and how big it can get. */
class KeyboardExportTest {
    private val setup = newTestLibrary()
    private val library: Library = setup.first
    private val files: MemoryFiles = setup.second
    private val root = Dirs.freshTemp("keyboard-test")
    private val sources = Dirs.freshTemp("keyboard-test-sources")

    /** The test library keeps its bytes in memory; the store copies files, so put them on disk first. */
    private val store = KeyboardStore(root) { id ->
        val path = "$sources/$id.webp"
        files.data[id]?.toNSData()?.writeToFile(path, true)
        path
    }

    private var salt = 0
    private fun add(label: String, rating: Rating = Rating.GENERAL, vault: Boolean = false, extraBytes: Int = 64): String =
        (library.addSticker(TestWebp.vp8(salt = ++salt, extraBytes = extraBytes), Origin.IMPORT, label = label, rating = rating,
            vault = vault) as AddResult.Added).id

    private fun export(adult: Boolean = false) = store.apply(KeyboardIndexBuilder.build(library, adult))

    @Test
    fun vaultStickersAreNeverExported() {
        val shown = add("chai time")
        val secret = add("secret words", vault = true)
        library.addToPack(library.createPack("Hidden pack", StickerKind.STATIC, vault = true), listOf(secret))
        library.setFavorite(secret, true)
        library.markUsed(secret)

        listOf(false, true).forEach { adult ->
            assertEquals(1, export(adult))
            assertEquals(listOf("$shown.webp"), store.names())
            val index = store.indexText().orEmpty()
            assertFalse("secret" in index || secret in index, index)
            assertFalse("Hidden pack" in index, index)
        }
    }

    @Test
    fun movingToTheVaultOrDeletingRemovesTheFileAndItsWords() {
        val kept = add("kept one")
        val moved = add("moved words")
        val deleted = add("deleted words")
        val pack = library.createPack("Office", StickerKind.STATIC)
        library.addToPack(pack, listOf(moved, kept, deleted))
        assertEquals(3, export())

        library.setVault(listOf(moved), true)
        library.deleteStickers(listOf(deleted))
        assertEquals(1, export())
        assertEquals(listOf("$kept.webp"), store.names())
        val index = store.indexText().orEmpty()
        assertFalse("moved" in index || "deleted" in index, index)
        assertEquals(listOf(kept), KeyboardIndexBuilder.build(library, false).packs.single().stickers)
    }

    @Test
    fun adultStickersFollowTheSetting() {
        val general = add("general")
        val adult = add("spicy", rating = Rating.ADULT)
        assertEquals(1, export(adult = false))
        assertEquals(2, export(adult = true))
        assertTrue("$adult.webp" in store.names())
        assertEquals(1, export(adult = false))
        assertEquals(listOf("$general.webp"), store.names())
        assertFalse("spicy" in store.indexText().orEmpty())
    }

    @Test
    fun countAndSizeAreBoundedAndTheMostUsefulStickersComeFirst() {
        val old = add("old favourite")
        val used = add("used one")
        repeat(6) { add("filler $it") }
        library.setFavorite(old, true)
        library.markUsed(used)

        val byCount = KeyboardIndexBuilder.build(library, false, maxStickers = 3)
        assertEquals(listOf(used, old), byCount.stickers.map { it.id }.take(2))
        assertEquals(3, byCount.stickers.size)

        val each = library.sticker(old)!!.bytes
        val bySize = KeyboardIndexBuilder.build(library, false, maxBytes = each * 2 + 1)
        assertEquals(listOf(used, old), bySize.stickers.map { it.id })

        assertEquals(8, export())
        assertEquals(3, store.apply(byCount))
        assertEquals(3, store.names().size)
    }

    @Test
    fun aMissingStickerFileIsLeftOutOfTheIndex() {
        val here = add("here")
        val gone = add("gone")
        files.data.remove(gone)
        assertEquals(1, export())
        assertTrue(here in store.indexText().orEmpty())
        assertFalse(gone in store.indexText().orEmpty())
    }

    @Test
    fun searchWordsCoverNameTagsAndPack() {
        val id = library.addTestSticker(TestWebp.animated(salt = 99), "Kya Baat")
        library.updateMeta(id, "Kya Baat", "wow praise", "")
        library.addToPack(library.createPack("Bollywood", StickerKind.ANIMATED), listOf(id))
        val entry = KeyboardIndexBuilder.build(library, false).stickers.single()
        assertTrue(entry.animated)
        listOf("kya", "praise", "bollywood").forEach { assertTrue(it in entry.words, entry.words) }
    }

    @Test
    fun stickersCopiedFromTheKeyboardCountAsUsedOnce() {
        val first = add("first")
        val second = add("second")
        export()
        "$first\n$second\nnot-a-sticker\n".encodeToByteArray().toNSData().writeToFile("$root/keyboard/used.txt", true)
        KeyboardExport.applyUsed(library, store.takeUsed())
        assertEquals(listOf(second, first), library.recent().map { it.id })
        assertEquals(emptyList(), store.takeUsed())
    }

    @Test
    fun refreshWithoutAnAppGroupDoesNothing() {
        // The test program has no App Group; asking must not crash.
        if (!KeyboardExport.available()) KeyboardExport.refresh(library)
    }
}
