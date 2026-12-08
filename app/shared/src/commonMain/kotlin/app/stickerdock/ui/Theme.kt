package app.stickerdock.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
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
import org.jetbrains.compose.resources.Font

/**
 * StickerDock design system — "Volt". The app now looks like its launcher icon: a volt-lime sticker with a peeled
 * corner on ink black, on off-white paper. Ink and volt carry the brand; one electric violet marks the AI features
 * (Find a reply, made-for-you); WhatsApp green means "added"; magenta is the 18+ lane.
 *
 * Screens read semantic tokens — never raw hex — through [MaterialTheme.colorScheme] for Material primitives and
 * [MaterialTheme.sd] for StickerDock's own (volt, pop, success, adult …). Spacing, [Radius] and [Elevation] keep one
 * compact rhythm: the old type scale was a serif editorial one (40/34/28 sp heads) that made every screen feel big
 * and slow; this one is a tight sans scale sized for a phone held in one hand.
 */

// ---------------------------------------------------------------------------------------------------------------------
// Raw palette — the only place literal colours live. Ink, Volt and Paper are the launcher icon's own colours.
// ---------------------------------------------------------------------------------------------------------------------
private object Ink {
    val Black = Color(0xFF12130F)     // the icon's ink: headlines, primary buttons in light mode
    val Body = Color(0xFF1D1E19)
    val Muted = Color(0xFF63655A)     // secondary text
    val Faint = Color(0xFFC9CABF)     // hairlines, outlines
}

private object Paper {
    val Base = Color(0xFFF7F6F1)      // the icon's paper: app background
    val White = Color(0xFFFFFFFF)     // cards
    val Low = Color(0xFFFBFAF6)
    val Container = Color(0xFFEFEEE7)
    val High = Color(0xFFE8E7DF)
    val Highest = Color(0xFFDFDED5)
}

private object Volt {
    val Base = Color(0xFFD9FF6A)      // the icon's lime — fills, never text on light paper
    val Deep = Color(0xFFB8E03C)
    val Ink = Color(0xFF12130F)
    val Soft = Color(0xFFEEFFC2)
    val Shadow = Color(0xFF3C4A12)    // dark-mode volt container
    val OnShadow = Color(0xFFEAFFB0)
}

private object Pop {                  // electric violet — AI and "made for you"
    val Base = Color(0xFF6A4CFF)
    val Light = Color(0xFFB5A6FF)
    val Soft = Color(0xFFE9E4FF)
    val OnSoft = Color(0xFF241466)
    val SoftDark = Color(0xFF2D2263)
    val OnSoftDark = Color(0xFFE3DDFF)
}

private object Green {                // "added to WhatsApp"
    val Base = Color(0xFF0F8450)   // white on it 4.7:1 (was #14915A, 4.0:1: below 4.5:1 for button-size text)
    val Light = Color(0xFF5EDB9B)
    val Soft = Color(0xFFD5F5E3)
    val OnSoft = Color(0xFF0A3D25)
    val SoftDark = Color(0xFF173B2A)
    val OnSoftDark = Color(0xFFC8F2DA)
}

private object Amber {
    val Base = Color(0xFFB86E00)
    val Light = Color(0xFFFFC266)
    val Soft = Color(0xFFFFEBC7)
    val OnSoft = Color(0xFF462A00)
    val SoftDark = Color(0xFF4A3410)
    val OnSoftDark = Color(0xFFFFE3B3)
}

private object Magenta {              // the 18+ lane
    val Base = Color(0xFFC8246E)
    val Light = Color(0xFFFF8AC0)
    val OnBase = Color(0xFFFFF0F6)
    val OnLight = Color(0xFF4A0626)
}

// Dark counterparts — ink paper, so the icon's black ground carries into the app at night.
private object InkD {
    val Base = Color(0xFF0E0F0B)
    val Low = Color(0xFF151612)
    val Container = Color(0xFF1C1D18)
    val High = Color(0xFF25261F)
    val Highest = Color(0xFF2E2F28)
    val Text = Color(0xFFF2F2EA)
    val Muted = Color(0xFFA3A598)
    val Faint = Color(0xFF3A3C33)
}

// ---------------------------------------------------------------------------------------------------------------------
// Semantic tokens that Material's ColorScheme has no slot for.
// ---------------------------------------------------------------------------------------------------------------------
@Immutable
data class SdColors(
    /** Brand lime fill and the ink that sits on it (both modes). */
    val volt: Color,
    val onVolt: Color,
    /** The strongest neutral: ink in light mode, near-white in dark. For the wordmark and bold chips. */
    val ink: Color,
    val onInk: Color,
    /** Electric violet for AI features. */
    val pop: Color,
    /** Text and icons on [pop]: white on the light theme's violet, dark violet on the dark theme's lighter one. */
    val onPop: Color,
    val popSoft: Color,
    val onPopSoft: Color,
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
    /** Kept for the pack-saved moment: the sleeve the sticker lands in. */
    val sleeve: Color,
    val onSleeve: Color,
    val hairline: Color,
)

internal val LightSdColors = SdColors(
    volt = Volt.Base, onVolt = Volt.Ink,
    ink = Ink.Black, onInk = Paper.White,
    pop = Pop.Base, onPop = Paper.White, popSoft = Pop.Soft, onPopSoft = Pop.OnSoft,
    accentPressed = Volt.Deep, accentSoft = Volt.Soft, onAccentSoft = Volt.Ink,
    success = Green.Base, successSoft = Green.Soft, onSuccessSoft = Green.OnSoft,
    warning = Amber.Base, warningSoft = Amber.Soft, onWarningSoft = Amber.OnSoft,
    adult = Magenta.Base, onAdult = Magenta.OnBase,
    sleeve = Ink.Black, onSleeve = Volt.Base,
    hairline = Ink.Faint,
)

internal val DarkSdColors = SdColors(
    volt = Volt.Base, onVolt = Volt.Ink,
    ink = InkD.Text, onInk = InkD.Base,
    // White on Pop.Light was 2.1:1 (screen review 9 Dec); Pop.OnSoft on it is 7.2:1.
    pop = Pop.Light, onPop = Pop.OnSoft, popSoft = Pop.SoftDark, onPopSoft = Pop.OnSoftDark,
    accentPressed = Volt.Deep, accentSoft = Volt.Shadow, onAccentSoft = Volt.OnShadow,
    success = Green.Light, successSoft = Green.SoftDark, onSuccessSoft = Green.OnSoftDark,
    warning = Amber.Light, warningSoft = Amber.SoftDark, onWarningSoft = Amber.OnSoftDark,
    adult = Magenta.Light, onAdult = Magenta.OnLight,
    sleeve = Volt.Base, onSleeve = Volt.Ink,
    hairline = InkD.Faint,
)

private val LocalSdColors = staticCompositionLocalOf { LightSdColors }

/** StickerDock's own semantic colours, alongside [MaterialTheme.colorScheme]. */
val MaterialTheme.sd: SdColors
    @Composable @ReadOnlyComposable get() = LocalSdColors.current

// ---------------------------------------------------------------------------------------------------------------------
// Spacing, radius and elevation scales — one compact rhythm for every screen.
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
// Material colour schemes. Light: ink is the primary (black buttons with volt-free white text read instantly), volt is
// the container (selected tab, chips, highlights). Dark: volt is the primary on ink.
// ---------------------------------------------------------------------------------------------------------------------
private val Light = lightColorScheme(
    primary = Ink.Black, onPrimary = Paper.White,
    primaryContainer = Volt.Base, onPrimaryContainer = Volt.Ink,
    secondary = Pop.Base, onSecondary = Paper.White,
    secondaryContainer = Pop.Soft, onSecondaryContainer = Pop.OnSoft,
    tertiary = Green.Base, onTertiary = Paper.White,
    tertiaryContainer = Green.Soft, onTertiaryContainer = Green.OnSoft,
    background = Paper.Base, onBackground = Ink.Body,
    surface = Paper.Base, onSurface = Ink.Body,
    surfaceVariant = Paper.Container, onSurfaceVariant = Ink.Muted,
    surfaceContainerLowest = Paper.White, surfaceContainerLow = Paper.White,
    surfaceContainer = Paper.Container, surfaceContainerHigh = Paper.High, surfaceContainerHighest = Paper.Highest,
    surfaceTint = Ink.Black,
    inverseSurface = Ink.Black, inverseOnSurface = Paper.Base, inversePrimary = Volt.Base,
    outline = Ink.Faint, outlineVariant = Color(0xFFE2E1D8),
    error = Color(0xFFC0261C), onError = Paper.White,
    errorContainer = Color(0xFFFCDCD7), onErrorContainer = Color(0xFF5A110B),
    scrim = Color(0xFF000000),
)

private val Dark = darkColorScheme(
    primary = Volt.Base, onPrimary = Volt.Ink,
    primaryContainer = Volt.Shadow, onPrimaryContainer = Volt.OnShadow,
    secondary = Pop.Light, onSecondary = Color(0xFF1C0F5C),
    secondaryContainer = Pop.SoftDark, onSecondaryContainer = Pop.OnSoftDark,
    tertiary = Green.Light, onTertiary = Color(0xFF00391F),
    tertiaryContainer = Green.SoftDark, onTertiaryContainer = Green.OnSoftDark,
    background = InkD.Base, onBackground = InkD.Text,
    surface = InkD.Base, onSurface = InkD.Text,
    surfaceVariant = InkD.Container, onSurfaceVariant = InkD.Muted,
    surfaceContainerLowest = Color(0xFF0A0B08), surfaceContainerLow = InkD.Low,
    surfaceContainer = InkD.Container, surfaceContainerHigh = InkD.High, surfaceContainerHighest = InkD.Highest,
    surfaceTint = Volt.Base,
    inverseSurface = InkD.Text, inverseOnSurface = InkD.Base, inversePrimary = Ink.Black,
    outline = Color(0xFF5C5E53), outlineVariant = InkD.High,
    error = Color(0xFFFFB4AB), onError = Color(0xFF5A110B),
    errorContainer = Color(0xFF5A110B), onErrorContainer = Color(0xFFFCDCD7),
    scrim = Color(0xFF000000),
)

// ---------------------------------------------------------------------------------------------------------------------
// Type scale — DM Sans only, tight tracking on heads. Sized for a phone: screen titles are 22 sp, not 28–40.
// ---------------------------------------------------------------------------------------------------------------------
@Composable
private fun stickerTypography(): Typography {
    val sans = FontFamily(
        Font(Res.font.dm_sans_regular, FontWeight.Normal),
        Font(Res.font.dm_sans_semibold, FontWeight.SemiBold),
        Font(Res.font.dm_sans_semibold, FontWeight.Bold),
    )
    fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, spacing: Double = 0.0) = TextStyle(
        fontFamily = sans, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.sp,
    )
    val head = FontWeight.SemiBold
    return Typography(
        displayLarge = style(34, 38, head, -1.2), displayMedium = style(30, 34, head, -1.0), displaySmall = style(26, 30, head, -0.8),
        headlineLarge = style(24, 28, head, -0.7), headlineMedium = style(22, 26, head, -0.6), headlineSmall = style(20, 24, head, -0.5),
        titleLarge = style(18, 22, head, -0.3),
        titleMedium = style(15, 20, head, -0.1), titleSmall = style(13, 18, head),
        bodyLarge = style(15, 21), bodyMedium = style(14, 19), bodySmall = style(12, 16, spacing = 0.1),
        labelLarge = style(14, 18, head), labelMedium = style(12, 16, head, 0.1), labelSmall = style(11, 13, head, 0.2),
    )
}

/** How the app picks light or dark. Stored in prefs under [KEY]. */
enum class ThemeMode(val label: String) {
    SYSTEM("Match phone"), LIGHT("Light"), DARK("Dark");

    fun isDark(systemDark: Boolean) = when (this) { SYSTEM -> systemDark; LIGHT -> false; DARK -> true }

    companion object {
        const val KEY = "theme_mode"
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

/**
 * The user's choice for the whole process — the main app, the creators and the companion all read it, so a sticker
 * creator opened from the app matches it. [StickerDockRoot] loads it from prefs; Settings changes it.
 */
object ThemeModeState {
    var mode by mutableStateOf(ThemeMode.SYSTEM)
}

/** True inside a dark [StickerDockTheme]. */
@Composable @ReadOnlyComposable
fun isDarkSd(): Boolean = LocalSdColors.current === DarkSdColors

@Composable
fun StickerDockTheme(dark: Boolean = ThemeModeState.mode.isDark(isSystemInDarkTheme()), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSdColors provides if (dark) DarkSdColors else LightSdColors) {
        MaterialTheme(
            colorScheme = if (dark) Dark else Light,
            typography = stickerTypography(),
            shapes = Shapes(
                extraSmall = RoundedCornerShape(8.dp),
                small = RoundedCornerShape(Radius.sm),
                medium = RoundedCornerShape(Radius.md),
                large = RoundedCornerShape(Radius.lg),
                extraLarge = RoundedCornerShape(Radius.xl),
            ),
            content = content,
        )
    }
}
