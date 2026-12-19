package dev.pumpkinlabs.pulp.core.ui.theme

import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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

/** Curated reading backdrop tones (opaque ARGB) shared by reader and settings. */
val ReadingBackdropPresets: List<Long> = listOf(
    0xFFF4EFE7, // warm paper
    0xFFF2E4C8, // sepia cream
    0xFFE3EFE6, // sage mist
    0xFFE6ECF5, // sky tint
    0xFFF3E4E8, // blush paper
    0xFFEFE6F7, // soft lavender
    0xFFF5EBDD, // linen
    0xFF2A2724, // charcoal
    0xFF1B1A18, // night
    0xFF121212, // near-black
)

private fun argb(value: Long): Color = Color(value.toInt())

private val BaseLightColors = lightColorScheme(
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

private val BaseDarkColors = darkColorScheme(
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

private data class ToneSet(val main: Long, val onMain: Long, val container: Long, val onContainer: Long)

private data class AccentRoles(
    val lightPrimary: ToneSet,
    val lightSecondary: ToneSet,
    val lightTertiary: ToneSet,
    val darkPrimary: ToneSet,
    val darkSecondary: ToneSet,
    val darkTertiary: ToneSet,
)

private fun ColorScheme.withRoles(light: Boolean, roles: AccentRoles): ColorScheme {
    val primary = if (light) roles.lightPrimary else roles.darkPrimary
    val secondary = if (light) roles.lightSecondary else roles.darkSecondary
    val tertiary = if (light) roles.lightTertiary else roles.darkTertiary
    return copy(
        primary = argb(primary.main),
        onPrimary = argb(primary.onMain),
        primaryContainer = argb(primary.container),
        onPrimaryContainer = argb(primary.onContainer),
        secondary = argb(secondary.main),
        onSecondary = argb(secondary.onMain),
        secondaryContainer = argb(secondary.container),
        onSecondaryContainer = argb(secondary.onContainer),
        tertiary = argb(tertiary.main),
        onTertiary = argb(tertiary.onMain),
        tertiaryContainer = argb(tertiary.container),
        onTertiaryContainer = argb(tertiary.onContainer),
    )
}

/**
 * Personalisation engine: six curated accent families in light/dark, optional dynamic wallpaper
 * colours on Android 12+, and an optional pure-black AMOLED dark surface set.
 */
object PulpAccents {
    data class PulpAccent(val key: String, val labelKey: String, val swatch: Long)

    val all: List<PulpAccent> = listOf(
        PulpAccent("pumpkin", "Pumpkin", 0xFFD96B1F),
        PulpAccent("ocean", "Ocean", 0xFF1E88E5),
        PulpAccent("forest", "Forest", 0xFF2E7D32),
        PulpAccent("berry", "Berry", 0xFFD81B60),
        PulpAccent("violet", "Violet", 0xFF7E57C2),
        PulpAccent("graphite", "Graphite", 0xFF546E7A),
    )

    fun byKey(key: String): PulpAccent = all.firstOrNull { it.key == key } ?: all.first()

    private fun rolesFor(key: String): AccentRoles = when (byKey(key).key) {
        "ocean" -> AccentRoles(
            lightPrimary = ToneSet(0xFF0061A4, 0xFFFFFFFF, 0xFFD1E4FF, 0xFF001D36),
            lightSecondary = ToneSet(0xFF535F70, 0xFFFFFFFF, 0xFFD7E3F7, 0xFF101C2B),
            lightTertiary = ToneSet(0xFF6B5778, 0xFFFFFFFF, 0xFFF2DAFF, 0xFF251431),
            darkPrimary = ToneSet(0xFF9ECAFF, 0xFF003258, 0xFF00497D, 0xFFD1E4FF),
            darkSecondary = ToneSet(0xFFBBC7DB, 0xFF253140, 0xFF3B4858, 0xFFD7E3F7),
            darkTertiary = ToneSet(0xFFD6BEE4, 0xFF3B2948, 0xFF523F5F, 0xFFF2DAFF),
        )
        "forest" -> AccentRoles(
            lightPrimary = ToneSet(0xFF2E6B35, 0xFFFFFFFF, 0xFFB1F2B4, 0xFF002108),
            lightSecondary = ToneSet(0xFF52634F, 0xFFFFFFFF, 0xFFD5E8CF, 0xFF101F0F),
            lightTertiary = ToneSet(0xFF39656B, 0xFFFFFFFF, 0xFFBCEBF1, 0xFF002023),
            darkPrimary = ToneSet(0xFF96D598, 0xFF003912, 0xFF145222, 0xFFB1F2B4),
            darkSecondary = ToneSet(0xFFB9CCB4, 0xFF243423, 0xFF3A4B39, 0xFFD5E8CF),
            darkTertiary = ToneSet(0xFFA0CFD5, 0xFF00373C, 0xFF1F4E54, 0xFFBCEBF1),
        )
        "berry" -> AccentRoles(
            lightPrimary = ToneSet(0xFFB3245A, 0xFFFFFFFF, 0xFFFFD9E0, 0xFF3F0019),
            lightSecondary = ToneSet(0xFF74565F, 0xFFFFFFFF, 0xFFFFD9E2, 0xFF2B151C),
            lightTertiary = ToneSet(0xFF7B5635, 0xFFFFFFFF, 0xFFFFDDB8, 0xFF2C1600),
            darkPrimary = ToneSet(0xFFFFB1C4, 0xFF65002A, 0xFF8F0E41, 0xFFFFD9E0),
            darkSecondary = ToneSet(0xFFE3BDC5, 0xFF422931, 0xFF5B3F48, 0xFFFFD9E2),
            darkTertiary = ToneSet(0xFFEDBD90, 0xFF442B0D, 0xFF5D4122, 0xFFFFDDB8),
        )
        "violet" -> AccentRoles(
            lightPrimary = ToneSet(0xFF6750A4, 0xFFFFFFFF, 0xFFEADDFF, 0xFF21005D),
            lightSecondary = ToneSet(0xFF625B71, 0xFFFFFFFF, 0xFFE8DEF8, 0xFF1D192B),
            lightTertiary = ToneSet(0xFF7D5260, 0xFFFFFFFF, 0xFFFFD8E4, 0xFF31111D),
            darkPrimary = ToneSet(0xFFD0BCFF, 0xFF381E72, 0xFF4F378B, 0xFFEADDFF),
            darkSecondary = ToneSet(0xFFCCC2DC, 0xFF332D41, 0xFF4A4458, 0xFFE8DEF8),
            darkTertiary = ToneSet(0xFFEFB8C8, 0xFF492532, 0xFF633B48, 0xFFFFD8E4),
        )
        "graphite" -> AccentRoles(
            lightPrimary = ToneSet(0xFF4F5B66, 0xFFFFFFFF, 0xFFD3E4F2, 0xFF0B1D29),
            lightSecondary = ToneSet(0xFF5A5F65, 0xFFFFFFFF, 0xFFDFE3E8, 0xFF171C20),
            lightTertiary = ToneSet(0xFF6E5A7E, 0xFFFFFFFF, 0xFFF3DAFF, 0xFF271432),
            darkPrimary = ToneSet(0xFFB7C9D9, 0xFF21323F, 0xFF374856, 0xFFD3E4F2),
            darkSecondary = ToneSet(0xFFC2C7CC, 0xFF2C3135, 0xFF43474C, 0xFFDFE3E8),
            darkTertiary = ToneSet(0xFFD7BFE9, 0xFF3D2B4D, 0xFF554264, 0xFFF3DAFF),
        )
        else -> AccentRoles(
            lightPrimary = ToneSet(0xFFC25A12, 0xFFFFFFFF, 0xFFFFE3D1, 0xFF3E1A00),
            lightSecondary = ToneSet(0xFF6F5B4B, 0xFFFFFFFF, 0xFFF3E3D6, 0xFF28190D),
            lightTertiary = ToneSet(0xFF3D6658, 0xFFFFFFFF, 0xFFBFEAD8, 0xFF002117),
            darkPrimary = ToneSet(0xFFFFB27F, 0xFF4B2000, 0xFF6B3407, 0xFFFFDBC6),
            darkSecondary = ToneSet(0xFFDDC2B0, 0xFF3E2D20, 0xFF564335, 0xFFFADDCB),
            darkTertiary = ToneSet(0xFFA4CDBD, 0xFF0B372A, 0xFF254E40, 0xFFBFEAD8),
        )
    }

    fun scheme(accentKey: String, dark: Boolean, amoled: Boolean = false): ColorScheme {
        val roles = rolesFor(accentKey)
        val base = if (dark) BaseDarkColors.withRoles(false, roles) else BaseLightColors.withRoles(true, roles)
        return if (dark && amoled) {
            base.copy(
                background = Color.Black,
                surface = Color(0xFF070707),
                surfaceContainerLowest = Color.Black,
                surfaceContainerLow = Color(0xFF0E0E0E),
                surfaceContainer = Color(0xFF141414),
                surfaceContainerHigh = Color(0xFF1C1C1C),
                surfaceContainerHighest = Color(0xFF252525),
            )
        } else base
    }
}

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

@RequiresApi(Build.VERSION_CODES.S)
private fun dynamicScheme(context: Context, dark: Boolean): ColorScheme =
    if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

@Composable
fun PulpTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    accentTheme: String = "pumpkin",
    dynamicColor: Boolean = false,
    amoledDark: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = remember(darkTheme, accentTheme, dynamicColor, amoledDark, context) {
        val useDynamic = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val base = if (useDynamic) {
            dynamicScheme(context, darkTheme)
        } else {
            PulpAccents.scheme(accentTheme, darkTheme, amoled = false)
        }
        if (darkTheme && amoledDark) {
            base.copy(
                background = Color.Black,
                surface = Color(0xFF070707),
                surfaceContainerLowest = Color.Black,
                surfaceContainerLow = Color(0xFF0E0E0E),
                surfaceContainer = Color(0xFF141414),
                surfaceContainerHigh = Color(0xFF1C1C1C),
                surfaceContainerHighest = Color(0xFF252525),
            )
        } else base
    }
    MaterialTheme(
        colorScheme = colorScheme,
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
