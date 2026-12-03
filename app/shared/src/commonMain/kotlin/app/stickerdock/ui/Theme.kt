package app.stickerdock.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.stickerdock.resources.Res
import app.stickerdock.resources.dm_sans_regular
import app.stickerdock.resources.dm_sans_semibold
import app.stickerdock.resources.fraunces_semibold
import org.jetbrains.compose.resources.Font

/**
 * StickerDock brand, 2026-12 refresh: content-forward like the big sticker apps —
 * near-white paper surfaces so stickers carry the colour, one vivid green-teal accent,
 * coral for warmth. Fraunces stays as the display voice.
 */
object Brand {
    val Ink = Color(0xFF14241C)
    val Pine = Color(0xFF0A9D74) // vivid green-teal: the accent everything keys off
    val Leaf = Color(0xFFC3F2DC)
    val Paper = Color(0xFFFDFBF5)
    val Oat = Color(0xFFF2EFE5)
    val Rust = Color(0xFFE0502F) // coral accent
    val Adult = Color(0xFFC92D63)
}

private val Light = lightColorScheme(
    primary = Brand.Pine, onPrimary = Color.White,
    primaryContainer = Brand.Leaf, onPrimaryContainer = Color(0xFF07301F),
    secondary = Color(0xFF3F5C4E), onSecondary = Color.White,
    secondaryContainer = Brand.Oat, onSecondaryContainer = Brand.Ink,
    tertiary = Brand.Rust, onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDBCE), onTertiaryContainer = Color(0xFF541F10),
    background = Brand.Paper, onBackground = Brand.Ink,
    surface = Brand.Paper, onSurface = Brand.Ink,
    surfaceVariant = Color(0xFFECE9DD), onSurfaceVariant = Color(0xFF4C564F),
    surfaceContainerLow = Color.White, surfaceContainer = Brand.Oat,
    surfaceContainerHigh = Color(0xFFEBE8DA), surfaceContainerHighest = Color(0xFFE4E0D0),
    outline = Color(0xFF6C7A70), outlineVariant = Color(0xFFD8D5C6),
    error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF5CE0AE), onPrimary = Color(0xFF003824),
    primaryContainer = Color(0xFF0E5138), onPrimaryContainer = Color(0xFFBFF5DC),
    secondary = Color(0xFFB5CCBE), onSecondary = Color(0xFF21352A),
    secondaryContainer = Color(0xFF37493D), onSecondaryContainer = Color(0xFFE8F2E6),
    tertiary = Color(0xFFFFB59C), onTertiary = Color(0xFF55200D),
    tertiaryContainer = Color(0xFF6E3220), onTertiaryContainer = Color(0xFFFFDBCE),
    background = Color(0xFF111815), onBackground = Color(0xFFE5EFE6),
    surface = Color(0xFF111815), onSurface = Color(0xFFE5EFE6),
    surfaceVariant = Color(0xFF3A463E), onSurfaceVariant = Color(0xFFBEC9BF),
    surfaceContainerLow = Color(0xFF1A231E), surfaceContainer = Color(0xFF202A24),
    surfaceContainerHigh = Color(0xFF28332C), surfaceContainerHighest = Color(0xFF303C34),
    outline = Color(0xFF8A978C), outlineVariant = Color(0xFF45524A),
    error = Color(0xFFFFB4AB),
)

@Composable
fun StickerDockTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val display = FontFamily(Font(Res.font.fraunces_semibold, FontWeight.SemiBold))
    val body = FontFamily(
        Font(Res.font.dm_sans_regular, FontWeight.Normal),
        Font(Res.font.dm_sans_semibold, FontWeight.SemiBold),
    )
    val default = Typography()
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        typography = default.copy(
            headlineLarge = default.headlineLarge.copy(fontFamily = display, fontWeight = FontWeight.SemiBold),
            headlineMedium = default.headlineMedium.copy(fontFamily = display, fontWeight = FontWeight.SemiBold),
            headlineSmall = default.headlineSmall.copy(fontFamily = display, fontWeight = FontWeight.SemiBold),
            titleLarge = default.titleLarge.copy(fontFamily = display, fontWeight = FontWeight.SemiBold),
            titleMedium = default.titleMedium.copy(fontFamily = body, fontWeight = FontWeight.SemiBold),
            titleSmall = default.titleSmall.copy(fontFamily = body, fontWeight = FontWeight.SemiBold),
            bodyLarge = default.bodyLarge.copy(fontFamily = body),
            bodyMedium = default.bodyMedium.copy(fontFamily = body),
            bodySmall = default.bodySmall.copy(fontFamily = body),
            labelLarge = default.labelLarge.copy(fontFamily = body, fontWeight = FontWeight.SemiBold),
            labelMedium = default.labelMedium.copy(fontFamily = body, fontWeight = FontWeight.SemiBold),
            labelSmall = default.labelSmall.copy(fontFamily = body, fontWeight = FontWeight.SemiBold),
        ),
        shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(26.dp)),
        content = content,
    )
}
