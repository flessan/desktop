package io.github.flessan.desktop

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

val LocalAppPreferences = compositionLocalOf { AppPreferences() }

private val accents = mapOf(
    "BLUE" to Color(0xFF356AE6),
    "GREEN" to Color(0xFF237A57),
    "PURPLE" to Color(0xFF7952B3),
    "ORANGE" to Color(0xFFB25B16),
    "PINK" to Color(0xFFB03A67),
    "TEAL" to Color(0xFF147D82),
)

/** Whether the app renders dark. Shared by the theme and the status bar icons, so they always agree. */
fun AppPreferences.isDarkTheme(systemDark: Boolean): Boolean {
    themeMode.colors(customTheme)?.let { return it.background.toComposeColor().isDarkBackground() }
    return when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        else -> true
    }
}

/** `#RRGGBB` to an opaque Compose colour. Call only on a validated value. */
fun String.toComposeColor(): Color = Color(("FF" + drop(1)).toLong(16))

/** True when white text reads better than black on this colour, judged by WCAG contrast. */
fun Color.isDarkBackground(): Boolean {
    val lum = relativeLuminance()
    val againstWhite = 1.05f / (lum + 0.05f)
    val againstBlack = (lum + 0.05f) / 0.05f
    return againstWhite > againstBlack
}

/** WCAG relative luminance, 0 for black to 1 for white, from the sRGB channels. */
private fun Color.relativeLuminance(): Float {
    fun linear(channel: Float): Float =
        if (channel <= 0.03928f) channel / 12.92f else Math.pow(((channel + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
    return 0.2126f * linear(red) + 0.7152f * linear(green) + 0.0722f * linear(blue)
}

/** The Material scheme for a named theme: the fixed palette, with Material's base for dark or light. */
private fun themedScheme(colors: ThemeColors, dark: Boolean): ColorScheme {
    val background = colors.background.toComposeColor()
    val surface = colors.surface.toComposeColor()
    val text = colors.text.toComposeColor()
    val primary = colors.primary.toComposeColor()
    val accent = colors.accent.toComposeColor()
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = primary,
        onPrimary = if (primary.isDarkBackground()) Color.White else Color.Black,
        secondary = accent,
        onSecondary = if (accent.isDarkBackground()) Color.White else Color.Black,
        background = background,
        onBackground = text,
        surface = surface,
        onSurface = text,
        surfaceVariant = surface,
        onSurfaceVariant = text.copy(alpha = 0.75f),
        outline = text.copy(alpha = 0.45f),
    )
}

@Composable
fun FlessanTheme(preferences: AppPreferences, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val named = preferences.themeMode.colors(preferences.customTheme)
    val dark = preferences.isDarkTheme(isSystemInDarkTheme())
    val accent = accents[preferences.accentColor] ?: accents.getValue("BLUE")
    val colorScheme = when {
        named != null -> themedScheme(named, dark)
        preferences.dynamicColor && Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(context).copy(
            primary = if (preferences.highContrast) Color.White else accent,
            onPrimary = if (preferences.highContrast) Color.Black else Color.White,
            secondary = if (preferences.highContrast) Color.White else accent.copy(alpha = 0.75f),
        )
        preferences.dynamicColor && Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context).copy(
            primary = if (preferences.highContrast) Color.Black else accent,
            onPrimary = Color.White,
            secondary = if (preferences.highContrast) Color.Black else accent.copy(alpha = 0.75f),
        )
        dark -> darkColorScheme(
            primary = if (preferences.highContrast) Color.White else accent,
            onPrimary = if (preferences.highContrast) Color.Black else Color.White,
            secondary = if (preferences.highContrast) Color.White else accent.copy(alpha = 0.75f),
            background = if (preferences.highContrast) Color.Black else Color(0xFF111518),
            surface = if (preferences.highContrast) Color.Black else Color(0xFF191E22),
            onBackground = Color.White,
            onSurface = Color.White,
        )
        else -> lightColorScheme(
            primary = if (preferences.highContrast) Color.Black else accent,
            onPrimary = Color.White,
            secondary = if (preferences.highContrast) Color.Black else accent.copy(alpha = 0.75f),
            background = if (preferences.highContrast) Color.White else Color(0xFFF7F9FB),
            surface = if (preferences.highContrast) Color.White else Color.White,
            onBackground = Color.Black,
            onSurface = Color.Black,
        )
    }
    val baseTypography = MaterialTheme.typography
    val typography = remember(baseTypography, preferences.textScale) { scaledTypography(baseTypography, preferences.textScale) }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(
        if (preferences.compactDensity) 8.dp else 16.dp,
    )
    MaterialTheme(colorScheme = colorScheme, typography = typography, shapes = androidx.compose.material3.Shapes(
        extraSmall = shape,
        small = shape,
        medium = shape,
        large = shape,
        extraLarge = shape,
    )) {
        CompositionLocalProvider(LocalAppPreferences provides preferences, content = content)
    }
}

private fun scaledTypography(base: Typography, scale: Float): Typography {
    fun scale(size: androidx.compose.ui.unit.TextUnit): androidx.compose.ui.unit.TextUnit =
        size * scale.coerceIn(0.85f, 1.30f)
    return base.copy(
        displayLarge = base.displayLarge.copy(fontSize = scale(base.displayLarge.fontSize)),
        displayMedium = base.displayMedium.copy(fontSize = scale(base.displayMedium.fontSize)),
        headlineLarge = base.headlineLarge.copy(fontSize = scale(base.headlineLarge.fontSize)),
        headlineMedium = base.headlineMedium.copy(fontSize = scale(base.headlineMedium.fontSize)),
        titleLarge = base.titleLarge.copy(fontSize = scale(base.titleLarge.fontSize)),
        titleMedium = base.titleMedium.copy(fontSize = scale(base.titleMedium.fontSize)),
        bodyLarge = base.bodyLarge.copy(fontSize = scale(base.bodyLarge.fontSize)),
        bodyMedium = base.bodyMedium.copy(fontSize = scale(base.bodyMedium.fontSize)),
        bodySmall = base.bodySmall.copy(fontSize = scale(base.bodySmall.fontSize)),
        labelLarge = base.labelLarge.copy(fontSize = scale(base.labelLarge.fontSize)),
        labelMedium = base.labelMedium.copy(fontSize = scale(base.labelMedium.fontSize)),
    )
}
