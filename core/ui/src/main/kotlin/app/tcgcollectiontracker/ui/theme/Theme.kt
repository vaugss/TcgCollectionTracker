package app.tcgcollectiontracker.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Dark-first palette in the spirit of deck-builder sites: deep slate surfaces, one blue accent. */
object VaultColors {
    val Ink = Color(0xFF0E1116)
    val Surface = Color(0xFF161A22)
    val SurfaceRaised = Color(0xFF1E2430)
    val Outline = Color(0xFF2C3442)
    val TextPrimary = Color(0xFFE6EAF2)
    val TextSecondary = Color(0xFF9AA4B5)
    val Accent = Color(0xFF4C8DFF)
    val AccentMuted = Color(0xFF1D3A6B)
    val Positive = Color(0xFF3CCB7F)
    val Warning = Color(0xFFF2B84B)
    val Foil = Color(0xFFB98CFF)

    // Rarity colours used for set-symbol tints.
    val Common = Color(0xFFBFC6D2)
    val Uncommon = Color(0xFF9FC3D9)
    val Rare = Color(0xFFE2C26D)
    val Mythic = Color(0xFFF0773A)
}

private val DarkScheme = darkColorScheme(
    primary = VaultColors.Accent,
    onPrimary = Color.White,
    primaryContainer = VaultColors.AccentMuted,
    onPrimaryContainer = VaultColors.TextPrimary,
    secondary = VaultColors.Foil,
    background = VaultColors.Ink,
    onBackground = VaultColors.TextPrimary,
    surface = VaultColors.Surface,
    onSurface = VaultColors.TextPrimary,
    surfaceVariant = VaultColors.SurfaceRaised,
    onSurfaceVariant = VaultColors.TextSecondary,
    surfaceContainer = VaultColors.Surface,
    surfaceContainerHigh = VaultColors.SurfaceRaised,
    outline = VaultColors.Outline,
    outlineVariant = VaultColors.Outline,
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF2563EB),
    background = Color(0xFFF6F7FA),
    surface = Color.White,
    surfaceVariant = Color(0xFFEEF1F6),
    outline = Color(0xFFD5DAE3),
)

private val VaultTypography = Typography(
    titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyMedium = TextStyle(fontSize = 14.sp),
    bodySmall = TextStyle(fontSize = 12.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
)

private val VaultShapes = Shapes(
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(16.dp),
)

@Composable
/** Dark by default, like the deck-builder sites the design follows; light is kept for a later setting. */
fun TcgCollectionTrackerTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
        typography = VaultTypography,
        shapes = VaultShapes,
        content = content,
    )
}
