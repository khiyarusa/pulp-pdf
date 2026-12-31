package dev.pumpkinlabs.pulp.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.pumpkinlabs.pulp.core.data.AppLanguage
import dev.pumpkinlabs.pulp.core.data.ReaderThemeName
import dev.pumpkinlabs.pulp.core.ui.R

/** Warm paper-and-ink palette with the pumpkin accent. */
@Immutable
data class PulpColors(
    val paper: Color,
    val paperRaised: Color,
    val ink: Color,
    val inkMuted: Color,
    val pumpkin: Color,
    val amber: Color,
    val berry: Color,
    val teal: Color,
    val violet: Color,
    val hairline: Color,
    val isDark: Boolean,
) {
    val blobPumpkin: Color get() = pumpkin.copy(alpha = if (isDark) 0.16f else 0.13f)
    val blobAmber: Color get() = amber.copy(alpha = if (isDark) 0.13f else 0.16f)
    val blobBerry: Color get() = berry.copy(alpha = if (isDark) 0.12f else 0.10f)
    val heroStart: Color get() = if (isDark) Color(0xFF8A3D10) else pumpkin
    val heroEnd: Color get() = if (isDark) Color(0xFFB96A18) else Color(0xFFF2A541)
    val glass: Color get() = paperRaised.copy(alpha = 0.92f)
    val scrim: Color get() = Color(0x00000000)
}

val LightPulpColors = PulpColors(
    paper = Color(0xFFFAF3E7),
    paperRaised = Color(0xFFFFFBF4),
    ink = Color(0xFF241A10),
    inkMuted = Color(0xFF7A6A58),
    pumpkin = Color(0xFFE0661B),
    amber = Color(0xFFF2A541),
    berry = Color(0xFFC2456A),
    teal = Color(0xFF1F7A6D),
    violet = Color(0xFF6C4BD9),
    hairline = Color(0xFFE7DAC6),
    isDark = false,
)

val DarkPulpColors = PulpColors(
    paper = Color(0xFF14110E),
    paperRaised = Color(0xFF1E1915),
    ink = Color(0xFFF3E9DA),
    inkMuted = Color(0xFFB3A390),
    pumpkin = Color(0xFFFF8A3D),
    amber = Color(0xFFFFC46B),
    berry = Color(0xFFF27A9A),
    teal = Color(0xFF4FC3B0),
    violet = Color(0xFFA28BFF),
    hairline = Color(0xFF2E2721),
    isDark = true,
)

val LocalPulpColors = staticCompositionLocalOf { LightPulpColors }

val PulpFontFamily = FontFamily(
    Font(R.font.noto_sans_regular, FontWeight.Normal),
    Font(R.font.noto_sans_arabic, FontWeight.Normal),
    Font(R.font.noto_sans_regular, FontWeight.Medium),
    Font(R.font.noto_sans_arabic, FontWeight.Medium),
    Font(R.font.noto_sans_regular, FontWeight.SemiBold),
    Font(R.font.noto_sans_arabic, FontWeight.SemiBold),
    Font(R.font.noto_sans_regular, FontWeight.Bold),
    Font(R.font.noto_sans_arabic, FontWeight.Bold),
)

val PulpTypography = androidx.compose.material3.Typography(
    displayLarge = TextStyle(fontFamily = PulpFontFamily, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 44.sp),
    displayMedium = TextStyle(fontFamily = PulpFontFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 38.sp),
    headlineLarge = TextStyle(fontFamily = PulpFontFamily, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 34.sp),
    headlineMedium = TextStyle(fontFamily = PulpFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 31.sp),
    headlineSmall = TextStyle(fontFamily = PulpFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 29.sp),
    titleLarge = TextStyle(fontFamily = PulpFontFamily, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 29.sp),
    titleMedium = TextStyle(fontFamily = PulpFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 25.sp),
    titleSmall = TextStyle(fontFamily = PulpFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = PulpFontFamily, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontFamily = PulpFontFamily, fontWeight = FontWeight.Normal, fontSize = 13.5.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontFamily = PulpFontFamily, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontFamily = PulpFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = PulpFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, lineHeight = 18.sp),
    labelSmall = TextStyle(fontFamily = PulpFontFamily, fontWeight = FontWeight.Medium, fontSize = 11.5.sp, lineHeight = 16.sp),
)

/** Colours of the reader surface for each reading theme. */
@Immutable
data class ReadingPalette(
    val background: Color,
    val sheet: Color,
    val sheetShadow: Color,
    val ink: Color,
    val inkMuted: Color,
    val chrome: Color,
    val chromeInk: Color,
    val accent: Color,
    val isDark: Boolean,
)

fun readingPalette(theme: ReaderThemeName): ReadingPalette = when (theme) {
    ReaderThemeName.PAPER -> ReadingPalette(
        background = Color(0xFFF1E7D6),
        sheet = Color(0xFFFFFDF8),
        sheetShadow = Color(0x33241A10),
        ink = Color(0xFF241A10),
        inkMuted = Color(0xFF7A6A58),
        chrome = Color(0xFFFFFBF4).copy(alpha = 0.94f),
        chromeInk = Color(0xFF241A10),
        accent = Color(0xFFE0661B),
        isDark = false,
    )
    ReaderThemeName.SEPIA -> ReadingPalette(
        background = Color(0xFFE9D8BC),
        sheet = Color(0xFFF7EBD4),
        sheetShadow = Color(0x33241A10),
        ink = Color(0xFF3A2A18),
        inkMuted = Color(0xFF8A7458),
        chrome = Color(0xFFFBF0DC).copy(alpha = 0.94f),
        chromeInk = Color(0xFF3A2A18),
        accent = Color(0xFFB66A1E),
        isDark = false,
    )
    ReaderThemeName.NIGHT -> ReadingPalette(
        background = Color(0xFF15120F),
        sheet = Color(0xFF1E1A16),
        sheetShadow = Color(0x66000000),
        ink = Color(0xFFF3E9DA),
        inkMuted = Color(0xFFB3A390),
        chrome = Color(0xFF241F1A).copy(alpha = 0.95f),
        chromeInk = Color(0xFFF3E9DA),
        accent = Color(0xFFFF8A3D),
        isDark = true,
    )
    ReaderThemeName.AMOLED -> ReadingPalette(
        background = Color(0xFF000000),
        sheet = Color(0xFF0B0A09),
        sheetShadow = Color(0x00000000),
        ink = Color(0xFFF3E9DA),
        inkMuted = Color(0xFFA99A88),
        chrome = Color(0xFF12100E).copy(alpha = 0.96f),
        chromeInk = Color(0xFFF3E9DA),
        accent = Color(0xFFFF8A3D),
        isDark = true,
    )
}

/** Root theme: colours, typography and material colour scheme for one appearance. */
@Composable
fun PulpTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (darkTheme) DarkPulpColors else LightPulpColors
    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = colors.pumpkin,
            onPrimary = Color.White,
            secondary = colors.amber,
            onSecondary = Color(0xFF241A10),
            tertiary = colors.violet,
            background = colors.paper,
            onBackground = colors.ink,
            surface = colors.paperRaised,
            onSurface = colors.ink,
            surfaceVariant = colors.paperRaised,
            onSurfaceVariant = colors.inkMuted,
            outline = colors.hairline,
            error = colors.berry,
        )
    } else {
        lightColorScheme(
            primary = colors.pumpkin,
            onPrimary = Color.White,
            secondary = colors.amber,
            onSecondary = Color(0xFF241A10),
            tertiary = colors.violet,
            background = colors.paper,
            onBackground = colors.ink,
            surface = colors.paperRaised,
            onSurface = colors.ink,
            surfaceVariant = colors.paperRaised,
            onSurfaceVariant = colors.inkMuted,
            outline = colors.hairline,
            error = colors.berry,
        )
    }
    CompositionLocalProvider(LocalPulpColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = PulpTypography, content = content)
    }
}

/** Font family suited to the active language (Persian first for Persian text). */
fun fontFamilyFor(language: AppLanguage): FontFamily = when (language) {
    AppLanguage.FA -> FontFamily(
        Font(R.font.noto_sans_arabic, FontWeight.Normal),
        Font(R.font.noto_sans_regular, FontWeight.Normal),
        Font(R.font.noto_sans_arabic, FontWeight.Medium),
        Font(R.font.noto_sans_regular, FontWeight.Medium),
        Font(R.font.noto_sans_arabic, FontWeight.SemiBold),
        Font(R.font.noto_sans_regular, FontWeight.SemiBold),
        Font(R.font.noto_sans_arabic, FontWeight.Bold),
        Font(R.font.noto_sans_regular, FontWeight.Bold),
    )
    AppLanguage.EN -> PulpFontFamily
}
