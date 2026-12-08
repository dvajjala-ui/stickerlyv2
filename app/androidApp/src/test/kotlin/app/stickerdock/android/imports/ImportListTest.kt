package app.stickerdock.android.imports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** How the list of picked files reaches the import worker without tripping WorkManager's 10 KB input limit. */
class ImportListTest {
    private fun pickerUri(i: Int) = "content://media/picker/0/com.android.providers.media.photopicker/media/10000${10_000 + i}"

    @Test fun aFewPickedFilesTravelInsideTheRequest() {
        assertTrue(ImportList.fitsInline(emptyList()))
        assertTrue(ImportList.fitsInline(List(30) { pickerUri(it) }))
    }

    @Test fun aLongListIsTooBigForTheRequest() {
        // About a hundred picker URIs is where WorkManager used to throw; the budget stops well short of that.
        val many = List(150) { pickerUri(it) }
        assertFalse(ImportList.fitsInline(many))
        val inlineBytes = List(30) { pickerUri(it) }.sumOf { it.toByteArray().size + 8 }
        assertTrue(inlineBytes <= ImportList.INLINE_BUDGET_BYTES)
        assertTrue(ImportList.INLINE_BUDGET_BYTES < 10_240)
        // One enormous URI alone is also too much, and non-ASCII names are counted in bytes, not characters.
        assertFalse(ImportList.fitsInline(listOf("content://x/" + "a".repeat(9_000))))
        assertFalse(ImportList.fitsInline(listOf("content://x/" + "चाय".repeat(1_000))))
    }

    @Test fun aLongListSurvivesTheTripThroughAFile() {
        val dir = Files.createTempDirectory("import-lists").toFile()
        try {
            val uris = List(500) { pickerUri(it) }
            val file = ImportList.write(dir, uris)
            assertTrue(file.isFile)
            assertEquals(uris, ImportList.read(file))
            // No half-written temp file is left beside it.
            assertEquals(listOf(file.name), dir.list()!!.toList())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun aMissingListReadsAsNullSoTheUserIsAskedToPickAgain() {
        assertNull(ImportList.read(File("does-not-exist-${System.nanoTime()}.uris")))
    }

    @Test fun onlyOldListFilesAreSwept() {
        val dir = Files.createTempDirectory("import-lists").toFile()
        try {
            val now = 1_800_000_000_000L
            val fresh = ImportList.write(dir, listOf(pickerUri(1))).apply { setLastModified(now - 60_000) }
            val stale = ImportList.write(dir, listOf(pickerUri(2))).apply { setLastModified(now - ImportList.STALE_MS - 1_000) }
            // Anything that isn't one of our list files is left alone, however old.
            val other = File(dir, "notes.txt").apply { writeText("keep"); setLastModified(now - 10 * ImportList.STALE_MS) }
            assertEquals(1, ImportList.sweep(dir, now))
            assertTrue(fresh.isFile)
            assertFalse(stale.exists())
            assertTrue(other.isFile)
            // A folder that doesn't exist yet is fine.
            assertEquals(0, ImportList.sweep(File(dir, "missing"), now))
        } finally {
            dir.deleteRecursively()
        }
    }
}
