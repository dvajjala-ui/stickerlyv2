package app.stickerdock

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import app.stickerdock.ui.StickerDockTheme
import app.stickerdock.ui.StickerTile
import app.stickerdock.ui.TileBadges
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Screen review 9 Dec: the word "Moving" covered half the top of a small tile, so moving and saved are round icons now.
 * TalkBack still hears both, after the sticker's own name, and a plain tile says neither.
 */
@OptIn(ExperimentalTestApi::class)
class TileBadgesTest {
    @Test fun aMovingSavedTileSaysSoWithoutWordsOverTheArt() = runDesktopComposeUiTest(300, 400) {
        // A real picture, so no retry mark joins what the tile says.
        val picture = Surface.makeRasterN32Premul(16, 16).run {
            canvas.clear(0xFF2E7D32.toInt())
            makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
        }
        setContent {
            StickerDockTheme(dark = false) {
                Column {
                    StickerTile(picture, "Arre yaar", Modifier.size(80.dp), animated = true, favorite = true, onClick = {})
                    StickerTile(picture, "Kya baat hai", Modifier.size(80.dp), onClick = {})
                }
            }
        }
        val badges = setOf(TileBadges.MOVING, TileBadges.LIKED)
        fun said(name: String) = onNode(hasContentDescription(name) and hasClickAction()).fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription]

        val moving = said("Arre yaar")
        assertEquals("Arre yaar", moving.first(), "the sticker's name comes first")
        assertEquals(listOf(TileBadges.MOVING, TileBadges.LIKED), moving.filter { it in badges })
        assertEquals(emptyList(), said("Kya baat hai").filter { it in badges }, "a still, unsaved tile says neither")
        assertTrue(onAllNodes(hasText("Moving") or hasText("★")).fetchSemanticsNodes().isEmpty(), "no badge words over the art")
    }
}
