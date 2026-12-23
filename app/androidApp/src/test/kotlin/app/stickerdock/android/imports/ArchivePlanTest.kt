package app.stickerdock.android.imports

import app.stickerdock.host.OutsideSticker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchivePlanTest {
    private fun plan(name: String, vararg files: Triple<String, String, String?>, title: String? = null) =
        ArchivePlan(LooseArchiveLayout(name, title, null)).apply { files.forEach { (path, sha, pack) -> add(path, sha, pack) } }.packs()

    private fun flat(n: Int) = Array(n) { Triple("Cats-$it.webm", "sha$it", null as String?) }

    @Test fun aFlatTelegramZipIsOnePackNamedLikeTheZip() {
        val pack = plan("Cats-original.zip", *flat(119)).single()
        assertEquals("Cats-original", pack.name)
        assertEquals(119, pack.files.size)
    }

    @Test fun theSameFilesAreTheSamePackWhateverTheZipIsCalled() {
        val first = plan("Cats.zip", *flat(5)).single()
        assertEquals(first.key, plan("Cats (1).zip", *flat(5).reversedArray()).single().key)
        assertFalse(first.key == plan("Cats.zip", *flat(6)).single().key)
    }

    @Test fun foldersOfThreeGetTheirOwnPackAndTheRestShareOne() {
        val files = arrayOf(Triple("a/1.webp", "1", null as String?), Triple("a/2.webm", "2", null), Triple("a/3.tgs", "3", null),
            Triple("b/4.webp", "4", null), Triple("5.webp", "5", "Named [x_1]"), Triple("6.webp", "6", "named"), Triple("7.webp", "7", "named"))
        val packs = plan("mix.zip", *files)
        assertEquals(listOf("a" to 3, "named" to 3, "mix" to 1), packs.map { it.name to it.files.size })
        assertEquals(3, packs.map { it.key }.distinct().size)
        assertEquals(7, plan("mix.wastickers", *files).single().files.size)
    }

    @Test fun everyFileIsConvertedOrCountedOrANote() {
        assertEquals(OutsideSticker.VIDEO, StickerFileTypes.format("x/A.WEBM"))
        assertEquals(OutsideSticker.LOTTIE, StickerFileTypes.format("a.tgs"))
        assertEquals(OutsideSticker.STILL, StickerFileTypes.format("a.webp"))
        assertNull(StickerFileTypes.format("a.mp4"))
        assertTrue(StickerFileTypes.missed("a.mp4"))
        listOf("title.txt", "a.webm", "x.y/README", "contents.json").forEach { assertFalse(it, StickerFileTypes.missed(it)) }
    }

    @Test fun theSummarySaysHowManyCouldNotComeIn() {
        assertEquals("Done: 116 added · 3 couldn't be brought in · 5 packs", ImportSummary(5, 116, 0, 3).describe())
    }
}
