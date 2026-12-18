package dev.pumpkinlabs.pulp.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Pulp design tokens — restrained pumpkin orange, warm paper surfaces, calm typography. */
object PulpTokens {
    val Pumpkin = Color(0xFFD96B1F)
    val PumpkinDeep = Color(0xFFB85412)
    val PumpkinSoft = Color(0xFFFFE3D1)
    val Ink = Color(0xFF1F1B16)
    val Paper = Color(0xFFFBF8F3)
    val WarmWhite = Color(0xFFFFFDF9)

    // Spacing scale
    val SpaceXXS: Dp = 4.dp
    val SpaceXS: Dp = 8.dp
    val SpaceSM: Dp = 12.dp
    val SpaceMD: Dp = 16.dp
    val SpaceLG: Dp = 24.dp
    val SpaceXL: Dp = 32.dp
    val TouchTarget: Dp = 48.dp

    // Responsive breakpoints
    val CompactWidth: Dp = 600.dp
    val MediumWidth: Dp = 840.dp
}

private val LightColors = lightColorScheme(
    primary = Color(0xFFC25A12),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE3D1),
    onPrimaryContainer = Color(0xFF3E1A00),
    secondary = Color(0xFF6F5B4B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF3E3D6),
    onSecondaryContainer = Color(0xFF28190D),
    tertiary = Color(0xFF3D6658),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFBFEAD8),
    onTertiaryContainer = Color(0xFF002117),
    background = Color(0xFFFBF8F3),
    onBackground = Color(0xFF1F1B16),
    surface = Color(0xFFFFFDF9),
    onSurface = Color(0xFF1F1B16),
    surfaceVariant = Color(0xFFF1E9DF),
    onSurfaceVariant = Color(0xFF50463C),
    outline = Color(0xFF837568),
    outlineVariant = Color(0xFFD6C8BA),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    surfaceContainerLowest = Color(0xFFFFFDF9),
    surfaceContainerLow = Color(0xFFF8F2EA),
    surfaceContainer = Color(0xFFF3ECE3),
    surfaceContainerHigh = Color(0xFFEDE6DD),
    surfaceContainerHighest = Color(0xFFE8E0D7),
    inverseSurface = Color(0xFF342F2A),
    inverseOnSurface = Color(0xFFF8EFE6),
    scrim = Color(0xFF000000),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB27F),
    onPrimary = Color(0xFF4B2000),
    primaryContainer = Color(0xFF6B3407),
    onPrimaryContainer = Color(0xFFFFDBC6),
    secondary = Color(0xFFDDC2B0),
    onSecondary = Color(0xFF3E2D20),
    secondaryContainer = Color(0xFF564335),
    onSecondaryContainer = Color(0xFFFADDCB),
    tertiary = Color(0xFFA4CDBD),
    onTertiary = Color(0xFF0B372A),
    tertiaryContainer = Color(0xFF254E40),
    onTertiaryContainer = Color(0xFFBFEAD8),
    background = Color(0xFF15120F),
    onBackground = Color(0xFFEDE0D4),
    surface = Color(0xFF1C1814),
    onSurface = Color(0xFFEDE0D4),
    surfaceVariant = Color(0xFF2B241E),
    onSurfaceVariant = Color(0xFFD4C4B6),
    outline = Color(0xFF9C8D80),
    outlineVariant = Color(0xFF4D433A),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    surfaceContainerLowest = Color(0xFF100D0A),
    surfaceContainerLow = Color(0xFF1F1B17),
    surfaceContainer = Color(0xFF241F1A),
    surfaceContainerHigh = Color(0xFF2E2823),
    surfaceContainerHighest = Color(0xFF39322C),
    inverseSurface = Color(0xFFEDE0D4),
    inverseOnSurface = Color(0xFF342F2A),
    scrim = Color(0xFF000000),
)

private val PulpTypography = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 34.sp, lineHeight = 42.sp, letterSpacing = (-0.4).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 27.sp, lineHeight = 34.sp, letterSpacing = (-0.2).sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.2.sp),
)

private val PulpShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun PulpTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = PulpTypography,
        shapes = PulpShapes,
        content = content,
    )
}

fun readingBackgroundColor(themeName: String, customArgb: Long): Color = when (themeName) {
    "SEPIA" -> Color(0xFFF1E3C3)
    "NIGHT" -> Color(0xFF1B1A18)
    "BLACK" -> Color(0xFF000000)
    "CUSTOM" -> Color(customArgb.toInt())
    else -> Color(0xFFF4EFE7)
}
