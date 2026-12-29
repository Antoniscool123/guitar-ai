package com.aiguitarcoach.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM
}

val LocalGuitarColors = staticCompositionLocalOf { DarkGuitarColors }
val LocalGuitarSpacing = staticCompositionLocalOf { DefaultGuitarSpacing }

private val DarkColorScheme = darkColorScheme(
    primary = DarkOnSurface,
    onPrimary = DarkBackground,
    primaryContainer = DarkSecondaryContainer,
    onPrimaryContainer = DarkOnSecondaryContainer,
    inversePrimary = LightBackground,
    secondary = AiGradientMid,
    onSecondary = DarkBackground,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = AiGradientEnd,
    onTertiary = DarkBackground,
    tertiaryContainer = DarkSurfaceContainerHigh,
    onTertiaryContainer = DarkOnSurface,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkBackground,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceContainerHigh,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceTint = Color.Transparent,
    inverseSurface = LightSurfaceContainer,
    inverseOnSurface = LightOnSurface,
    error = DarkError,
    onError = DarkBackground,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkError,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    scrim = Color(0x99000000),
    surfaceBright = DarkSurfaceContainerHighest,
    surfaceDim = DarkBackground,
    surfaceContainerLowest = DarkBackground,
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHighest
)

private val LightColorScheme = lightColorScheme(
    primary = LightOnSurface,
    onPrimary = LightBackground,
    primaryContainer = LightSecondaryContainer,
    onPrimaryContainer = LightOnSecondaryContainer,
    inversePrimary = DarkOnSurface,
    secondary = Color(0xFF5A67D8),
    onSecondary = LightBackground,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = Color(0xFF7C4DFF),
    onTertiary = LightBackground,
    tertiaryContainer = LightSurfaceContainerHigh,
    onTertiaryContainer = LightOnSurface,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightBackground,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceContainerHigh,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceTint = Color.Transparent,
    inverseSurface = DarkSurfaceContainer,
    inverseOnSurface = DarkOnSurface,
    error = LightError,
    onError = LightBackground,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightError,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    scrim = Color(0x66000000),
    surfaceBright = LightBackground,
    surfaceDim = LightSurfaceContainerHighest,
    surfaceContainerLowest = LightBackground,
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightSurfaceContainerHighest
)

object GuitarTheme {
    val colors: GuitarExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalGuitarColors.current

    val spacing: GuitarSpacing
        @Composable
        @ReadOnlyComposable
        get() = LocalGuitarSpacing.current
}

/**
 * Hovedtema for AI Guitar Coach.
 * dynamicColor er som standard slået fra (false), så den nøjagtige Gemini-inspirerede
 * farvepalette altid vises uafhængigt af brugerens baggrundsbillede.
 */
@Composable
fun GuitarCoachTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        isDark -> DarkColorScheme
        else -> LightColorScheme
    }

    val extendedColors = if (isDark) DarkGuitarColors else LightGuitarColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    CompositionLocalProvider(
        LocalGuitarColors provides extendedColors,
        LocalGuitarSpacing provides DefaultGuitarSpacing
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = GuitarTypography,
            shapes = GuitarMaterialShapes,
            content = content
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
