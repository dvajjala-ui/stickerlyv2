package app.stickerdock

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import app.stickerdock.ui.StickerDockTheme
import app.stickerdock.ui.StickerTile
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A tile whose picture can't be loaded (8 Dec: a weak mobile connection left blank Discover tiles) tries once more by
 * itself, then shows a retry mark; tapping the mark asks again and never sends the sticker.
 */
@OptIn(ExperimentalTestApi::class)
class StickerTileRetryTest {
    private val retryMark = "Couldn't load. Tap to try again."

    @Test fun aPictureThatWillNotLoadOffersARetryInsteadOfABlankTile() = runDesktopComposeUiTest(300, 300) {
        val missing = File(System.getProperty("java.io.tmpdir"), "stickerdock-missing-${System.nanoTime()}.webp")
        var sends = 0
        setContent {
            StickerDockTheme(dark = false) {
                StickerTile(missing.toURI().toString(), "A sticker", Modifier.size(120.dp), onClick = { sends++ })
            }
        }
        // First failure → one automatic retry → second failure → the mark.
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithContentDescription(retryMark).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithContentDescription(retryMark).performClick()
        // The tap asked again (the mark goes, then comes back as the file is still missing) and sent nothing.
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithContentDescription(retryMark).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, sends)
    }
}
