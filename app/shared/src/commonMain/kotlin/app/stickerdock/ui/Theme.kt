package app.stickerdock.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stickerdock.resources.Res
import app.stickerdock.resources.dm_sans_regular
import app.stickerdock.resources.dm_sans_semibold
import app.stickerdock.resources.fraunces_semibold
import org.jetbrains.compose.resources.Font

/**
 * StickerDock design system — the "Sticker Press" identity from docs/flows/mobile-design-exploration.md:
 * warm cream paper, ink text, a vermilion/coral accent, with a soft sage for "done" and amber for "heads-up".
 *
 * Everything visual flows from here. Screens read semantic tokens — never raw hex — through two channels:
 *  - [MaterialTheme.colorScheme] for the Material primitives (Button, Card, TextField, NavigationBar …), and
 *  - [MaterialTheme.sd] for StickerDock's own tokens (accentPressed, success, warning, the 18+ plum, the paper
 *    sleeve) that Material's scheme has no slot for.
 * Spacing, [Radius] and [Elevation] are deliberate scales so every screen keeps the same rhythm.
 */

// ---------------------------------------------------------------------------------------------------------------------
// Raw palette — the only place literal colours live. Named by hue so the semantic tokens below read clearly.
// ---------------------------------------------------------------------------------------------------------------------
private object Ink {
    val Darkest = Color(0xFF241B11)   // headlines on paper
    val Deep = Color(0xFF2C2217)      // body ink
    val Muted = Color(0xFF7C6E58)     // secondary text on paper
    val Faint = Color(0xFFB7A88E)     // outlines, hairlines
}

private object Paper {
    val White = Color(0xFFFFFBF3)     // lifted surfaces
    val Base = Color(0xFFFBF4E7)      // the cream ground
    val Sand = Color(0xFFF4EAD7)      // low containers / cards
    val Sand2 = Color(0xFFEEE2CC)     // containers
    val Sand3 = Color(0xFFE8D9BF)     // high containers
    val Sand4 = Color(0xFFE1D0B2)     // highest containers
    val Sleeve = Color(0xFFCD8E63)    // the printed-sticker paper sleeve motif
    val OnSleeve = Color(0xFF32200F)
}

private object Vermilion {
    val Base = Color(0xFFE04A28)      // the accent
    val Pressed = Color(0xFFBE3A1C)
    val OnBase = Color(0xFFFFF7EF)
    val Soft = Color(0xFFFBD8C9)      // accent container (soft coral)
    val OnSoft = Color(0xFF5C1D0C)
}

private object Sage {
    val Base = Color(0xFF3F7A4E)      // success / "added to WhatsApp"
    val Soft = Color(0xFFD7E8CE)
    val OnSoft = Color(0xFF203A26)
}

private object Amber {
    val Base = Color(0xFFBE7A1C)      // warning / "needs setup"
    val Soft = Color(0xFFF6E3BE)
    val OnSoft = Color(0xFF4A3410)
}

private object Plum {
    val Base = Color(0xFF9F2D5B)      // the 18+ lane
    val OnBase = Color(0xFFFFF2F6)
}

// Dark counterparts (warm charcoal paper so the identity survives at night).
private object InkD {
    val Cream = Color(0xFFF3E9D7)
    val Muted = Color(0xFFC6B7A0)
    val Faint = Color(0xFF574B3C)
}

private object PaperD {
    val Base = Color(0xFF201A12)
    val Low = Color(0xFF272019)
    val Container = Color(0xFF2F271D)
    val High = Color(0xFF392F23)
    val Highest = Color(0xFF42372A)
    val Sleeve = Color(0xFFCD8E63)
    val OnSleeve = Color(0xFF32200F)
}

private object VermilionD {
    val Base = Color(0xFFFF8A66)
    val Pressed = Color(0xFFE5663F)
    val OnBase = Color(0xFF511806)
    val Soft = Color(0xFF7C3220)
    val OnSoft = Color(0xFFFFDBCD)
}

private object SageD {
    val Base = Color(0xFFA7D29A)
    val Soft = Color(0xFF32492F)
    val OnSoft = Color(0xFFD7E8CE)
}

private object AmberD {
    val Base = Color(0xFFECC274)
    val Soft = Color(0xFF4A3912)
    val OnSoft = Color(0xFFF6E3BE)
}

private object PlumD {
    val Base = Color(0xFFE784A8)
    val OnBase = Color(0xFF3C0C22)
}

// ---------------------------------------------------------------------------------------------------------------------
// Semantic tokens that Material's ColorScheme has no slot for.
// ---------------------------------------------------------------------------------------------------------------------
@Immutable
data class SdColors(
    val accentPressed: Color,
    val accentSoft: Color,
    val onAccentSoft: Color,
    val success: Color,
    val successSoft: Color,
    val onSuccessSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val onWarningSoft: Color,
    val adult: Color,
    val onAdult: Color,
    val sleeve: Color,
    val onSleeve: Color,
    val hairline: Color,
)

internal val LightSdColors = SdColors(
    accentPressed = Vermilion.Pressed,
    accentSoft = Vermilion.Soft, onAccentSoft = Vermilion.OnSoft,
    success = Sage.Base, successSoft = Sage.Soft, onSuccessSoft = Sage.OnSoft,
    warning = Amber.Base, warningSoft = Amber.Soft, onWarningSoft = Amber.OnSoft,
    adult = Plum.Base, onAdult = Plum.OnBase,
    sleeve = Paper.Sleeve, onSleeve = Paper.OnSleeve,
    hairline = Ink.Faint,
)

internal val DarkSdColors = SdColors(
    accentPressed = VermilionD.Pressed,
    accentSoft = VermilionD.Soft, onAccentSoft = VermilionD.OnSoft,
    success = SageD.Base, successSoft = SageD.Soft, onSuccessSoft = SageD.OnSoft,
    warning = AmberD.Base, warningSoft = AmberD.Soft, onWarningSoft = AmberD.OnSoft,
    adult = PlumD.Base, onAdult = PlumD.OnBase,
    sleeve = PaperD.Sleeve, onSleeve = PaperD.OnSleeve,
    hairline = InkD.Faint,
)

private val LocalSdColors = staticCompositionLocalOf { LightSdColors }

/** StickerDock's own semantic colours, alongside [MaterialTheme.colorScheme]. */
val MaterialTheme.sd: SdColors
    @Composable @ReadOnlyComposable get() = LocalSdColors.current

// ---------------------------------------------------------------------------------------------------------------------
// Spacing, radius and elevation scales — one source of rhythm for every screen.
// ---------------------------------------------------------------------------------------------------------------------
/** 4dp-based spacing scale. [gutter] is the standard screen side margin. */
object Spacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 28.dp
    val gutter = 16.dp
}

object Radius {
    val sm = 10.dp
    val md = 14.dp
    val lg = 20.dp
    val xl = 28.dp
    val pill = 50.dp
}

object Elevation {
    val none = 0.dp
    val card = 1.dp
    val raised = 3.dp
    val sheet = 6.dp
}

// ---------------------------------------------------------------------------------------------------------------------
// Material colour schemes, driven entirely by the palette above.
// ---------------------------------------------------------------------------------------------------------------------
private val Light = lightColorScheme(
    primary = Vermilion.Base, onPrimary = Vermilion.OnBase,
    primaryContainer = Vermilion.Soft, onPrimaryContainer = Vermilion.OnSoft,
    secondary = Color(0xFFA2542F), onSecondary = Color(0xFFFFF4EC),
    secondaryContainer = Paper.Sand2, onSecondaryContainer = Ink.Deep,
    tertiary = Sage.Base, onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Sage.Soft, onTertiaryContainer = Sage.OnSoft,
    background = Paper.Base, onBackground = Ink.Deep,
    surface = Paper.Base, onSurface = Ink.Deep,
    surfaceVariant = Paper.Sand, onSurfaceVariant = Ink.Muted,
    surfaceContainerLowest = Paper.White, surfaceContainerLow = Color(0xFFF7EEDE),
    surfaceContainer = Paper.Sand2, surfaceContainerHigh = Paper.Sand3, surfaceContainerHighest = Paper.Sand4,
    surfaceTint = Vermilion.Base,
    outline = Ink.Faint, outlineVariant = Color(0xFFDBCCB2),
    error = Color(0xFFB3261E), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF7D9D1), onErrorContainer = Color(0xFF5A160F),
    scrim = Color(0xFF000000),
)

private val Dark = darkColorScheme(
    primary = VermilionD.Base, onPrimary = VermilionD.OnBase,
    primaryContainer = VermilionD.Soft, onPrimaryContainer = VermilionD.OnSoft,
    secondary = Color(0xFFE6B596), onSecondary = Color(0xFF462309),
    secondaryContainer = PaperD.High, onSecondaryContainer = InkD.Cream,
    tertiary = SageD.Base, onTertiary = Color(0xFF123218),
    tertiaryContainer = SageD.Soft, onTertiaryContainer = SageD.OnSoft,
    background = PaperD.Base, onBackground = InkD.Cream,
    surface = PaperD.Base, onSurface = InkD.Cream,
    surfaceVariant = PaperD.Container, onSurfaceVariant = InkD.Muted,
    surfaceContainerLowest = Color(0xFF191309), surfaceContainerLow = PaperD.Low,
    surfaceContainer = PaperD.Container, surfaceContainerHigh = PaperD.High, surfaceContainerHighest = PaperD.Highest,
    surfaceTint = VermilionD.Base,
    outline = Color(0xFF9A8B74), outlineVariant = PaperD.High,
    error = Color(0xFFFFB4AB), onError = Color(0xFF5A160F),
    errorContainer = Color(0xFF5A160F), onErrorContainer = Color(0xFFF7D9D1),
    scrim = Color(0xFF000000),
)

// ---------------------------------------------------------------------------------------------------------------------
// Type scale — Fraunces for display/titles (the printed-letterform voice), DM Sans for body/labels.
// ---------------------------------------------------------------------------------------------------------------------
@Composable
private fun stickerTypography(): Typography {
    val display = FontFamily(Font(Res.font.fraunces_semibold, FontWeight.SemiBold))
    val body = FontFamily(
        Font(Res.font.dm_sans_regular, FontWeight.Normal),
        Font(Res.font.dm_sans_semibold, FontWeight.SemiBold),
    )
    fun serif(size: Int, line: Int, spacing: Double = (-0.3)) = TextStyle(
        fontFamily = display, fontWeight = FontWeight.SemiBold, fontSize = size.sp,
        lineHeight = line.sp, letterSpacing = spacing.sp,
    )
    fun sans(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, spacing: Double = 0.0) = TextStyle(
        fontFamily = body, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.sp,
    )
    return Typography(
        displayLarge = serif(40, 46, -0.5), displayMedium = serif(34, 40, -0.4), displaySmall = serif(30, 36),
        headlineLarge = serif(28, 34), headlineMedium = serif(24, 30), headlineSmall = serif(21, 27),
        titleLarge = serif(20, 26, -0.2),
        titleMedium = sans(16, 22, FontWeight.SemiBold), titleSmall = sans(14, 20, FontWeight.SemiBold, 0.1),
        bodyLarge = sans(16, 24), bodyMedium = sans(14, 20, spacing = 0.1), bodySmall = sans(13, 18, spacing = 0.1),
        labelLarge = sans(14, 18, FontWeight.SemiBold, 0.1),
        labelMedium = sans(12, 16, FontWeight.SemiBold, 0.3), labelSmall = sans(11, 14, FontWeight.SemiBold, 0.4),
    )
}

@Composable
fun StickerDockTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSdColors provides if (dark) DarkSdColors else LightSdColors) {
        MaterialTheme(
            colorScheme = if (dark) Dark else Light,
            typography = stickerTypography(),
            shapes = Shapes(
                extraSmall = RoundedCornerShape(Radius.sm),
                small = RoundedCornerShape(Radius.sm),
                medium = RoundedCornerShape(Radius.md),
                large = RoundedCornerShape(Radius.lg),
                extraLarge = RoundedCornerShape(Radius.xl),
            ),
            content = content,
        )
    }
}
