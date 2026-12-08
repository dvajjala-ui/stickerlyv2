package app.stickerdock

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import app.stickerdock.ui.StickerDockTheme
import app.stickerdock.ui.StickerGestures
import app.stickerdock.ui.StickerTile
import app.stickerdock.ui.holdToShare
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Owner decision 9 Dec 2026: a tap on a sticker opens it and a long press shares it. The tile tells TalkBack which
 * gesture does what and buzzes on the long press. Which screen does what with the two is tested where the screens are
 * (UiSnapshotTest, DiscoverFlowTest).
 */
@OptIn(ExperimentalTestApi::class)
class StickerGesturesTest {
    @Test fun aTileNamesItsTwoGesturesForTalkBackAndBuzzesOnTheLongPress() = runDesktopComposeUiTest(300, 300) {
        var opened = 0
        var shared = 0
        val buzzes = mutableListOf<HapticFeedbackType>()
        val haptics = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) { buzzes += hapticFeedbackType }
        }
        // A real picture, so the tile never puts its retry mark over itself while it is pressed.
        val picture = Surface.makeRasterN32Premul(16, 16).run {
            canvas.clear(0xFF2E7D32.toInt())
            makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
        }
        setContent {
            StickerDockTheme(dark = false) {
                CompositionLocalProvider(LocalHapticFeedback provides haptics) {
                    StickerTile(picture, "Arre yaar", Modifier.size(120.dp),
                        onClickLabel = StickerGestures.OPEN, onLongClickLabel = StickerGestures.SHARE,
                        onClick = { opened++ }, onLongClick = { shared++ })
                }
            }
        }
        val tile = onNode(hasContentDescription("Arre yaar") and hasClickAction())
        val actions = tile.fetchSemanticsNode().config
        assertEquals("Open sticker", actions[SemanticsActions.OnClick].label)
        assertEquals("Share sticker", actions[SemanticsActions.OnLongClick].label)

        tile.performClick()
        assertEquals(1 to 0, opened to shared, "a tap opens")
        assertFalse(HapticFeedbackType.LongPress in buzzes)

        tile.performTouchInput { longClick() }
        assertEquals(1 to 1, opened to shared, "a long press shares, and does not open as well")
        assertTrue(HapticFeedbackType.LongPress in buzzes, "the long press buzzes")
    }

    @Test fun selectingNamesThePickInsteadAndATileWithoutALongPressNamesNone() = runDesktopComposeUiTest(300, 300) {
        setContent {
            StickerDockTheme(dark = false) {
                androidx.compose.foundation.layout.Column {
                    StickerTile(ByteArray(0), "Picked", Modifier.size(80.dp), selected = true,
                        onClickLabel = StickerGestures.select(true), onLongClickLabel = StickerGestures.select(true),
                        onClick = {}, onLongClick = {})
                    // A picker (duplicates, adding to a pack) only taps; it must not offer a long press it doesn't have.
                    StickerTile(ByteArray(0), "Choice", Modifier.size(80.dp), onLongClickLabel = StickerGestures.SHARE, onClick = {})
                }
            }
        }
        val picked = onNode(hasContentDescription("Picked") and hasClickAction()).fetchSemanticsNode().config
        assertEquals("Deselect sticker", picked[SemanticsActions.OnClick].label)
        assertEquals("Deselect sticker", picked[SemanticsActions.OnLongClick].label)
        assertEquals("Select sticker", StickerGestures.select(false))
        val choice = onNode(hasContentDescription("Choice") and hasClickAction()).fetchSemanticsNode().config
        assertFalse(SemanticsActions.OnLongClick in choice, "no long press without an action for it")
    }

    /** The big sticker on a Discover sticker's page: nothing more to open, so a tap does nothing and a hold shares. */
    @Test fun theBigStickerOnItsPageSharesOnAHoldAndIgnoresATap() = runDesktopComposeUiTest(300, 300) {
        var shared = 0
        val buzzes = mutableListOf<HapticFeedbackType>()
        val haptics = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) { buzzes += hapticFeedbackType }
        }
        setContent {
            StickerDockTheme(dark = false) {
                CompositionLocalProvider(LocalHapticFeedback provides haptics) {
                    Box(Modifier.size(200.dp).holdToShare { shared++ }, contentAlignment = Alignment.Center) {
                        Image(ColorPainter(Color(0xFF2E7D32)), "Monday mood", Modifier.size(160.dp))
                    }
                }
            }
        }
        val big = onNode(hasContentDescription("Monday mood") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))
        val config = big.fetchSemanticsNode().config
        assertEquals("Share sticker", config[SemanticsActions.OnLongClick].label)
        assertFalse(SemanticsActions.OnClick in config, "no tap action to announce")

        big.performClick()
        assertEquals(0, shared, "a tap does nothing here")
        big.performTouchInput { longClick() }
        assertEquals(1, shared, "a hold shares")
        assertTrue(HapticFeedbackType.LongPress in buzzes, "the hold buzzes")
        big.performSemanticsAction(SemanticsActions.OnLongClick)
        assertEquals(2, shared, "TalkBack's long press shares too")
    }
}
