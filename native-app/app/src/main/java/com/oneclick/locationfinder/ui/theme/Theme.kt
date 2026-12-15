package com.oneclick.locationfinder.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsControllerCompat
import com.oneclick.locationfinder.core.preferences.ThemeMode

private val LightColors = lightColorScheme(
    primary = EmeraldPrimary,
    onPrimary = EmeraldOnPrimary,
    primaryContainer = EmeraldPrimaryContainer,
    onPrimaryContainer = EmeraldOnPrimaryContainer,
    secondary = Color(0xFF3D6B5C),
    onSecondary = Color.White,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = AmberTertiary,
    onTertiary = Color.White,
    tertiaryContainer = LightTertiaryContainer,
    onTertiaryContainer = LightOnTertiaryContainer,
    background = LightBackground,
    onBackground = Color(0xFF14231C),
    surface = LightSurface,
    onSurface = Color(0xFF14231C),
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = Color(0xFF44564C),
    surfaceContainerLowest = LightSurfaceContainerLowest,
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightSurfaceContainerHighest,
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    scrim = Color(0xFF000000),
    surfaceTint = EmeraldPrimary,
    inverseSurface = Color(0xFF22312A),
    inverseOnSurface = Color(0xFFEFF6F1),
    inversePrimary = DarkPrimary,
)

private val DarkColors = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = Color(0xFF9CC9B6),
    onSecondary = Color(0xFF0B2E22),
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = Color(0xFFFFC25E),
    onTertiary = Color(0xFF3A2800),
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    background = DarkBackground,
    onBackground = Color(0xFFE2EFE6),
    surface = DarkSurface,
    onSurface = Color(0xFFE2EFE6),
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = Color(0xFFB8CBC0),
    surfaceContainerLowest = DarkSurfaceContainerLowest,
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHighest,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    scrim = Color(0xFF000000),
    surfaceTint = DarkPrimary,
    inverseSurface = LightSurface,
    inverseOnSurface = Color(0xFF14231C),
    inversePrimary = EmeraldPrimary,
)

// System typeface stack: Android resolves Bengali glyphs through the same
// default family, so Bangla text needs no bundled font download.
// v3.2.2: the full scale is explicit with generous line heights (>= ~1.35x)
// so Bangla matra/diacritics never clip vertically, especially in the
// small label/body styles used for metadata on narrow screens.
private fun appTextStyle(
    fontWeight: FontWeight = FontWeight.Normal,
    fontSize: Int,
    lineHeight: Int,
) = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = fontWeight,
    fontSize = fontSize.sp,
    lineHeight = lineHeight.sp,
)

private val AppTypography = Typography(
    headlineLarge = appTextStyle(FontWeight.SemiBold, 28, 36),
    headlineMedium = appTextStyle(FontWeight.SemiBold, 24, 32),
    headlineSmall = appTextStyle(FontWeight.SemiBold, 22, 30),
    titleLarge = appTextStyle(FontWeight.SemiBold, 20, 28),
    titleMedium = appTextStyle(FontWeight.SemiBold, 16, 24),
    titleSmall = appTextStyle(FontWeight.SemiBold, 14, 20),
    bodyLarge = appTextStyle(fontSize = 16, lineHeight = 24),
    bodyMedium = appTextStyle(fontSize = 14, lineHeight = 21),
    bodySmall = appTextStyle(fontSize = 12, lineHeight = 18),
    labelLarge = appTextStyle(FontWeight.Medium, 14, 20),
    labelMedium = appTextStyle(FontWeight.Medium, 12, 18),
    labelSmall = appTextStyle(FontWeight.Medium, 11, 16),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * Resolves [ThemeMode.SYSTEM] (the default) from the device setting, so a
 * fresh install follows the phone's Light/Dark mode out of the box, and
 * applies the matching status/navigation-bar icon contrast for edge-to-edge
 * on every change — including manual Light/Dark overrides that disagree
 * with the system setting.
 */
@Composable
fun PlusnetTheme(themeMode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.Transparent.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.Transparent.toArgb()
            val controller = WindowInsetsControllerCompat(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
