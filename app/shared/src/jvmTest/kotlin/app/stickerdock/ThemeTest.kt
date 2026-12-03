package app.stickerdock

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.stickerdock.ui.StickerDockTheme
import app.stickerdock.ui.sd
import kotlin.test.Test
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
}
