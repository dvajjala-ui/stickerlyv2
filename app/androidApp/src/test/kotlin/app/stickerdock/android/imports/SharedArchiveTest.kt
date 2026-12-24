package app.stickerdock.android.imports

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedArchiveTest {
    @Test fun anOpaqueFileUriCanUseTheShareMimeType() {
        assertTrue(isSharedArchive("992", null, "application/x-wastickers"))
        assertTrue(isSharedArchive("REACTIONS.WASTICKERS", null, null))
        assertFalse(isSharedArchive("992", "image/webp", "application/octet-stream"))
    }
}
