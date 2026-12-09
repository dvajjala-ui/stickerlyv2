package app.stickerdock

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import app.stickerdock.ui.CollageCoral
import app.stickerdock.ui.OnCollageCoral
import app.stickerdock.ui.StickerDockTheme
import app.stickerdock.ui.contrastRatio
import app.stickerdock.ui.sd
import app.stickerdock.ui.whatsAppButtonColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Guards the design system's contract: the Sticker Press palette defines distinct, deliberate semantic tokens
 * for both light and dark, so screens that read [MaterialTheme.sd] / [MaterialTheme.colorScheme] stay coherent.
 */
@OptIn(ExperimentalTestApi::class)
class ThemeTest {
    @Test fun lightAndDarkDefineDistinctSemanticTokens() = runDesktopComposeUiTest(200, 200) {
        var lightAccent = Color.Unspecified
        var lightAccentPressed = Color.Unspecified
        var lightSurface = Color.Unspecified
        var lightSuccess = Color.Unspecified
        var lightWarning = Color.Unspecified
        var lightAdult = Color.Unspecified
        var darkAccent = Color.Unspecified
        var darkSurface = Color.Unspecified
        setContent {
            StickerDockTheme(dark = false) {
                lightAccent = MaterialTheme.colorScheme.primary
                lightAccentPressed = MaterialTheme.sd.accentPressed
                lightSurface = MaterialTheme.colorScheme.surface
                lightSuccess = MaterialTheme.sd.success
                lightWarning = MaterialTheme.sd.warning
                lightAdult = MaterialTheme.sd.adult
            }
            StickerDockTheme(dark = true) {
                darkAccent = MaterialTheme.colorScheme.primary
                darkSurface = MaterialTheme.colorScheme.surface
            }
        }
        // Accent is its own hue, separate from the paper ground, and has a distinct pressed shade.
        assertNotEquals(lightAccent, lightSurface, "accent must stand apart from the surface")
        assertNotEquals(lightAccent, lightAccentPressed, "accent needs a pressed state")
        // The three status tokens are each distinct so meaning reads at a glance.
        assertTrue(setOf(lightSuccess, lightWarning, lightAdult).size == 3, "success/warning/18+ must differ")
        // The palette genuinely adapts between light and dark rather than reusing one set.
        assertNotEquals(lightAccent, darkAccent, "accent must adapt to dark mode")
        assertNotEquals(lightSurface, darkSurface, "surface must adapt to dark mode")
    }

    /**
     * The keyboard card's "Switch to it" (phone check 8 Dec: its outline could hardly be seen). CardOutlinedButton
     * draws the outline and the label in the card's content colour, so both must stand out from the card's fill:
     * 3:1 for the outline, 4.5:1 for the text, in light and dark.
     */
    @Test fun outlinedButtonOnTheKeyboardCardIsReadableInBothThemes() = runDesktopComposeUiTest(200, 200) {
        val ratios = mutableMapOf<String, Float>()
        setContent {
            listOf(false, true).forEach { dark ->
                StickerDockTheme(dark = dark) {
                    val scheme = MaterialTheme.colorScheme
                    ratios[if (dark) "dark" else "light"] = contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer)
                }
            }
        }
        assertEquals(setOf("light", "dark"), ratios.keys)
        ratios.forEach { (theme, ratio) -> assertTrue(ratio >= 4.5f, "outline and label on the keyboard card, $theme: $ratio") }
    }

    /**
     * Screen review 9 Dec: the 18+ chip and the Video / GIF tile were white on the dark theme's light violet, 2.1:1.
     * Text on the violet and on the 18+ magenta must reach 4.5:1 in both themes.
     */
    @Test fun violetAndMagentaCarryReadableTextInBothThemes() = runDesktopComposeUiTest(200, 200) {
        val ratios = mutableMapOf<String, Float>()
        setContent {
            listOf(false, true).forEach { dark ->
                StickerDockTheme(dark = dark) {
                    val theme = if (dark) "dark" else "light"
                    ratios["violet, $theme"] = contrastRatio(MaterialTheme.sd.onPop, MaterialTheme.sd.pop)
                    ratios["18+, $theme"] = contrastRatio(MaterialTheme.sd.onAdult, MaterialTheme.sd.adult)
                }
            }
        }
        assertEquals(4, ratios.size)
        ratios.forEach { (what, ratio) -> assertTrue(ratio >= 4.5f, "$what: $ratio") }
    }

    /**
     * The welcome collage's coral sticker said "chai pe chalein?" in white, 2.8:1, under the 3:1 even large text needs.
     * Its words, and those on the lime sticker beside it, reach 4.5:1.
     */
    @Test fun theWelcomeCollagesStickersCarryReadableWords() = runDesktopComposeUiTest(200, 200) {
        val ratios = mutableMapOf("coral" to contrastRatio(OnCollageCoral, CollageCoral))
        setContent {
            listOf(false, true).forEach { dark ->
                StickerDockTheme(dark = dark) {
                    ratios["lime, ${if (dark) "dark" else "light"}"] = contrastRatio(MaterialTheme.sd.onVolt, MaterialTheme.sd.volt)
                }
            }
        }
        assertEquals(3, ratios.size)
        ratios.forEach { (what, ratio) -> assertTrue(ratio >= 4.5f, "$what: $ratio") }
        assertTrue(contrastRatio(Color.White, CollageCoral) < 3f, "why the ink changed")
    }

    /** The green "Add to WhatsApp" label: white on the light theme's green, ink on the dark theme's lighter green. */
    @Test fun whatsAppButtonLabelReadsOnItsGreenInBothThemes() = runDesktopComposeUiTest(200, 200) {
        val ratios = mutableMapOf<String, Float>()
        setContent {
            listOf(false, true).forEach { dark ->
                StickerDockTheme(dark = dark) {
                    val colors = whatsAppButtonColors()
                    ratios[if (dark) "dark" else "light"] = contrastRatio(colors.contentColor, colors.containerColor)
                }
            }
        }
        assertEquals(2, ratios.size)
        ratios.forEach { (theme, ratio) -> assertTrue(ratio >= 3f, "WhatsApp button label, $theme: $ratio") }
        assertTrue(ratios.getValue("dark") >= 4.5f, "dark: ${ratios["dark"]}")
        assertEquals(21f, contrastRatio(Color.Black, Color.White), 0.01f)
        assertEquals(1f, contrastRatio(Color.White, Color.White), 0.001f)
    }
}
