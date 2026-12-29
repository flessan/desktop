package io.github.flessan.desktop

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

val LocalAppPreferences = compositionLocalOf { AppPreferences() }

// Flessan Desktop shares its design language with the desktop Windows build,
// which renders the OpenCode (Rune) theme. These are the same tokens the
// desktop maps through `GitTheme::from_rune`, adapted to the OpenCode v2
// palette (accent `#3B5CF6`, Inter UI + IBM Plex Mono).
private val AccentColorMap = mapOf(
    "BLUE" to Color(0xFF3B5CF6),
    "GREEN" to Color(0xFF198B43),
    "PURPLE" to Color(0xFF8C1896),
    "ORANGE" to Color(0xFFCB9F34),
    "PINK" to Color(0xFFB03A67),
    "TEAL" to Color(0xFF007B80),
)

// OpenCode dark tokens: page #121212, bg base #161616, surface #1C1C1C,
// text #FAFAFA / muted #AEAEAE, borders rgba(255,255,255,.0A/.1A/.33),
// hover #FFFFFF0F, pressed #FFFFFF1A, scrim #00000099, accent #3B5CF6.
private val OpenCodeDark = darkColorScheme(
    primary = Color(0xFF3B5CF6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF14225A),
    onPrimaryContainer = Color(0xFFA2BCFF),
    secondary = Color(0xFF3B5CF6),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF2E2E2E),
    onSecondaryContainer = Color(0xFFDBDBDB),
    tertiary = Color(0xFFA2BCFF),
    onTertiary = Color(0xFF161616),
    tertiaryContainer = Color(0xFF242424),
    onTertiaryContainer = Color(0xFFDBDBDB),
    error = Color(0xFFF17471),
    onError = Color(0xFF161616),
    errorContainer = Color(0xFF461516),
    onErrorContainer = Color(0xFFF17471),
    background = Color(0xFF161616),
    onBackground = Color(0xFFFAFAFA),
    surface = Color(0xFF1C1C1C),
    onSurface = Color(0xFFFAFAFA),
    surfaceVariant = Color(0xFF2E2E2E),
    onSurfaceVariant = Color(0xFFAEAEAE),
    outline = Color(0xFFFFFF1A),
    outlineVariant = Color(0xFFFFFF14),
    surfaceTint = Color(0xFF3B5CF6),
    inverseSurface = Color(0xFFFAFAFA),
    inverseOnSurface = Color(0xFF161616),
    inversePrimary = Color(0xFFA2BCFF),
    scrim = Color(0xFF00000099),
)

// OpenCode light tokens: page #F8F8F8, bg base #FFFFFF, surface #F8F8F8,
// text #161616 / muted #5C5C5C, borders rgba(0,0,0,.0A/.1A/.33),
// hover #0000000A, pressed #00000014, scrim #00000066, accent #3B5CF6.
private val OpenCodeLight = lightColorScheme(
    primary = Color(0xFF3B5CF6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFECF1FE),
    onPrimaryContainer = Color(0xFF3B5CF6),
    secondary = Color(0xFF3B5CF6),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF2F2F2),
    onSecondaryContainer = Color(0xFF161616),
    tertiary = Color(0xFF3B5CF6),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFAFAFA),
    onTertiaryContainer = Color(0xFF161616),
    error = Color(0xFFB82D35),
    onError = Color.White,
    errorContainer = Color(0xFFFCECEB),
    onErrorContainer = Color(0xFFB82D35),
    background = Color(0xFFF8F8F8),
    onBackground = Color(0xFF161616),
    surface = Color(0xFFF8F8F8),
    onSurface = Color(0xFF161616),
    surfaceVariant = Color(0xFFEEEEEE),
    onSurfaceVariant = Color(0xFF5C5C5C),
    outline = Color(0xFF0000001A),
    outlineVariant = Color(0xFF00000014),
    surfaceTint = Color(0xFF3B5CF6),
    inverseSurface = Color(0xFF161616),
    inverseOnSurface = Color(0xFFFAFAFA),
    inversePrimary = Color(0xFF3B5CF6),
    scrim = Color(0xFF00000066),
)

private val OpenCodeHighContrastDark = darkColorScheme(
    primary = Color.White,
    onPrimary = Color.Black,
    primaryContainer = Color.Black,
    onPrimaryContainer = Color.White,
    secondary = Color.White,
    onSecondary = Color.Black,
    secondaryContainer = Color.Black,
    onSecondaryContainer = Color.White,
    tertiary = Color.White,
    onTertiary = Color.Black,
    tertiaryContainer = Color.Black,
    onTertiaryContainer = Color.White,
    error = Color.White,
    onError = Color.Black,
    errorContainer = Color.Black,
    onErrorContainer = Color.White,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    surfaceVariant = Color.White,
    onSurfaceVariant = Color.White,
    outline = Color.White,
    outlineVariant = Color.White,
    surfaceTint = Color.White,
    inverseSurface = Color.Black,
    inverseOnSurface = Color.White,
    inversePrimary = Color.White,
    scrim = Color.Black,
)

private val OpenCodeHighContrastLight = lightColorScheme(
    primary = Color.Black,
    onPrimary = Color.White,
    primaryContainer = Color.White,
    onPrimaryContainer = Color.Black,
    secondary = Color.Black,
    onSecondary = Color.White,
    secondaryContainer = Color.White,
    onSecondaryContainer = Color.Black,
    tertiary = Color.Black,
    onTertiary = Color.White,
    tertiaryContainer = Color.White,
    onTertiaryContainer = Color.Black,
    error = Color.Black,
    onError = Color.White,
    errorContainer = Color.White,
    onErrorContainer = Color.Black,
    background = Color.White,
    onBackground = Color.Black,
    surface = Color.White,
    onSurface = Color.Black,
    surfaceVariant = Color.Black,
    onSurfaceVariant = Color.Black,
    outline = Color.Black,
    outlineVariant = Color.Black,
    surfaceTint = Color.Black,
    inverseSurface = Color.White,
    inverseOnSurface = Color.Black,
    inversePrimary = Color.Black,
    scrim = Color.Black,
)

@Composable
fun FlessanTheme(
    preferences: AppPreferences,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val darkTheme = when (preferences.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val accent = AccentColorMap[preferences.accentColor.uppercase()] ?: AccentColorMap.getValue("BLUE")
    val highContrast = preferences.highContrast

    // Dynamic (Material You) color is an explicit opt-in; otherwise the app
    // renders the OpenCode (Rune) palette the desktop Windows build uses.
    val baseScheme = when {
        preferences.dynamicColor && Build.VERSION.SDK_INT >= 31 && darkTheme -> dynamicDarkColorScheme(context)
        preferences.dynamicColor && Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
        highContrast && darkTheme -> OpenCodeHighContrastDark
        highContrast && !darkTheme -> OpenCodeHighContrastLight
        darkTheme -> OpenCodeDark
        else -> OpenCodeLight
    }

    // The accent preference recolors the identity colors (keeping the token
    // surfaces/text/borders from OpenCode); high-contrast keeps pure black/white.
    val colorScheme = if (highContrast || (preferences.dynamicColor && Build.VERSION.SDK_INT >= 31)) {
        baseScheme
    } else {
        baseScheme.copy(
            primary = accent,
            onPrimary = Color.White,
            primaryContainer = if (darkTheme) Color(0xFF14225A) else Color(0xFFECF1FE),
            onPrimaryContainer = if (darkTheme) Color(0xFFA2BCFF) else accent,
            secondary = accent,
            onSecondary = Color.White,
            tertiary = if (darkTheme) Color(0xFFA2BCFF) else accent,
            onTertiary = if (darkTheme) Color(0xFF161616) else Color.White,
            surfaceTint = accent,
            inversePrimary = if (darkTheme) Color(0xFFA2BCFF) else accent,
        )
    }

    // Touch-friendly sizing: larger control/padding density than the desktop's
    // 28px titlebar / 26px controls, while keeping the same palette & identity.
    val baseTypography = MaterialTheme.typography
    val typography = remember(baseTypography, preferences.textScale) {
        scaledTypography(baseTypography, preferences.textScale)
    }
    val shape = RoundedCornerShape(if (preferences.compactDensity) 8.dp else 16.dp)
    val shapes = Shapes(
        extraSmall = shape,
        small = shape,
        medium = shape,
        large = shape,
        extraLarge = shape,
    )
    MaterialTheme(colorScheme = colorScheme, typography = typography, shapes = shapes) {
        CompositionLocalProvider(LocalAppPreferences provides preferences, content = content)
    }
}

private fun scaledTypography(base: Typography, scale: Float): Typography {
    fun scale(size: TextUnit): TextUnit = size * scale.coerceIn(0.85f, 1.30f)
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
