package app.stickerdock.imports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LooseArchiveLayoutTest {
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
