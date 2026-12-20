package app.stickerdock.android.imports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LooseArchiveLayoutTest {
    @Test fun anOpaqueFileUriCanUseTheShareMimeType() {
        assertTrue(isSharedArchive("992", null, "application/x-wastickers"))
        assertTrue(isSharedArchive("REACTIONS.WASTICKERS", null, null))
        assertFalse(isSharedArchive("992", "image/webp", "application/octet-stream"))
    }

    @Test fun aPackUsesItsOwnTitleAndPublisherAcrossFolders() {
        val layout = LooseArchiveLayout("example.wastickers", "Chai Replies", "Pack Author")
        assertTrue(layout.singlePack)
        assertEquals("Pack Author", layout.publisher)
        assertEquals("Chai Replies", layout.group("folder1/sticker.png", "An older pack"))
        assertEquals("Chai Replies", layout.group("folder2/sticker.webp", null))
    }

    @Test fun onlyTheDesignatedTrayPathCanBeSkipped() {
        val pack = LooseArchiveLayout("example.wastickers", null, null)
        assertTrue(pack.isTrayPath("TRAY.PNG"))
        assertFalse(pack.isTrayPath("smile.png"))
        assertFalse(pack.isTrayPath("stickers/tray.png"))
        assertFalse(LooseArchiveLayout("example.zip", null, null).isTrayPath("tray.png"))
    }

    @Test fun aLooseZipKeepsItsExistingGrouping() {
        val layout = LooseArchiveLayout("example.zip", null, null)
        assertFalse(layout.singlePack)
        assertEquals("Different pack", layout.group("folder/sticker.png", "Different pack"))
        assertEquals("folder", layout.group("folder/sticker.png", null))
        assertEquals("example", layout.group("sticker.png", null))
    }
}
