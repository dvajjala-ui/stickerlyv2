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

object Brand {
    val Ink = Color(0xFF19342A)
    val Pine = Color(0xFF224737)
    val Leaf = Color(0xFFDBE8C4)
    val Paper = Color(0xFFFBF6EB)
    val Oat = Color(0xFFEFE8D8)
    val Rust = Color(0xFF913E2B)
    val Adult = Color(0xFF9F2D5B)
}

private val Light = lightColorScheme(
    primary = Brand.Pine, onPrimary = Brand.Paper,
    primaryContainer = Brand.Leaf, onPrimaryContainer = Brand.Ink,
    secondary = Color(0xFF4E6048), onSecondary = Color.White,
    secondaryContainer = Brand.Oat, onSecondaryContainer = Brand.Ink,
    tertiary = Brand.Rust, onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF4DED2), onTertiaryContainer = Color(0xFF522518),
    background = Brand.Paper, onBackground = Brand.Ink,
    surface = Brand.Paper, onSurface = Brand.Ink,
    surfaceVariant = Brand.Oat, onSurfaceVariant = Color(0xFF526054),
    surfaceContainerLow = Color(0xFFF6EFE2), surfaceContainer = Brand.Oat,
    surfaceContainerHigh = Color(0xFFEAE2D1), surfaceContainerHighest = Color(0xFFE4DBC8),
    outline = Color(0xFF687465), outlineVariant = Color(0xFFD9D0BD),
    error = Color(0xFF9C322B),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFD2E9B8), onPrimary = Brand.Ink,
    primaryContainer = Color(0xFF374E3D), onPrimaryContainer = Color(0xFFE3EFCF),
    secondary = Color(0xFFC8D6BD), onSecondary = Brand.Ink,
    secondaryContainer = Color(0xFF3A4C3F), onSecondaryContainer = Brand.Paper,
    tertiary = Color(0xFFFFB9A2), onTertiary = Color(0xFF522518),
    tertiaryContainer = Color(0xFF57362B), onTertiaryContainer = Color(0xFFF6DACE),
    background = Color(0xFF1E2B24), onBackground = Brand.Paper,
    surface = Color(0xFF1E2B24), onSurface = Brand.Paper,
    surfaceVariant = Color(0xFF36453A), onSurfaceVariant = Color(0xFFC3CCBA),
    surfaceContainerLow = Color(0xFF25332C), surfaceContainer = Color(0xFF2C3C33),
    surfaceContainerHigh = Color(0xFF34453A), surfaceContainerHighest = Color(0xFF3B4D41),
    outline = Color(0xFF9EAE9A), outlineVariant = Color(0xFF4C5E50),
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
        shapes = Shapes(small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(22.dp)),
        content = content,
    )
}
