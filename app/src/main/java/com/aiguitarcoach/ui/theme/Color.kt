package com.aiguitarcoach.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// AI Accent Gradient (maks ~10% af skærmfladen)
val AiGradientStart = Color(0xFF7CACF8) // Sky blue
val AiGradientMid = Color(0xFFA8A2FF)   // Indigo
val AiGradientEnd = Color(0xFFC58AF9)   // Soft lavender
val AiGradientColors = listOf(AiGradientStart, AiGradientMid, AiGradientEnd)

// Dark Mode — blød obsidian (aldrig ren #000000)
val DarkBackground = Color(0xFF131314)
val DarkSurfaceContainerLow = Color(0xFF18191A)
val DarkSurfaceContainer = Color(0xFF1E1F20)
val DarkSurfaceContainerHigh = Color(0xFF282A2C)
val DarkSurfaceContainerHighest = Color(0xFF303236)
val DarkOutlineVariant = Color(0xFF333538)
val DarkOutline = Color(0xFF5F6368)
val DarkOnSurface = Color(0xFFE3E3E3)
val DarkOnSurfaceVariant = Color(0xFF9AA0A6)
val DarkSecondaryContainer = Color(0xFF303540)
val DarkOnSecondaryContainer = Color(0xFFD2E3FC)
val DarkError = Color(0xFFF28B82)
val DarkErrorContainer = Color(0x29F28B82)
val DarkFloatingNavBackground = Color(0xF0222326) // #222326 @ ~94% alpha

// Light Mode
val LightBackground = Color(0xFFFFFFFF)
val LightSurfaceContainerLow = Color(0xFFF8F9FA)
val LightSurfaceContainer = Color(0xFFF0F4F9)
val LightSurfaceContainerHigh = Color(0xFFE4E9F0)
val LightSurfaceContainerHighest = Color(0xFFDCE2EA)
val LightOutlineVariant = Color(0xFFDDE1E6)
val LightOutline = Color(0xFF747775)
val LightOnSurface = Color(0xFF1F1F1F)
val LightOnSurfaceVariant = Color(0xFF5F6368)
val LightSecondaryContainer = Color(0xFFD3E3FD)
val LightOnSecondaryContainer = Color(0xFF041E49)
val LightError = Color(0xFFB3261E)
val LightErrorContainer = Color(0x29B3261E)
val LightFloatingNavBackground = Color(0xF5F0F4F9) // #F0F4F9 @ ~96% alpha

// Udvidet palet til statusfeedback, flydende bar og Canvas-tegninger
@Immutable
data class GuitarExtendedColors(
    val statusHit: Color,
    val statusHitContainer: Color,
    val statusWarn: Color,
    val statusWarnContainer: Color,
    val statusMiss: Color,
    val statusMissContainer: Color,
    val floatingNavBackground: Color,
    val canvasStringLine: Color,
    val canvasMeasureBar: Color,
    val canvasFretWire: Color,
    val canvasFretInlay: Color,
    val canvasNutBar: Color,
    val aiGradient: List<Color>,
    val isDark: Boolean
)

val DarkGuitarColors = GuitarExtendedColors(
    statusHit = Color(0xFF81C995),
    statusHitContainer = Color(0x2981C995),  // 16% alpha
    statusWarn = Color(0xFFFDD663),
    statusWarnContainer = Color(0x29FDD663), // 16% alpha
    statusMiss = Color(0xFFF28B82),
    statusMissContainer = Color(0x29F28B82), // 16% alpha
    floatingNavBackground = DarkFloatingNavBackground,
    canvasStringLine = Color(0xFF3A3D42),
    canvasMeasureBar = Color(0xFF2D3035),
    canvasFretWire = Color(0xFF4A4D52),
    canvasFretInlay = Color(0xFF2E3136),
    canvasNutBar = Color(0xFF9AA0A6),
    aiGradient = AiGradientColors,
    isDark = true
)

val LightGuitarColors = GuitarExtendedColors(
    statusHit = Color(0xFF1E8E3E),
    statusHitContainer = Color(0x291E8E3E),  // 16% alpha
    statusWarn = Color(0xFFB06000),
    statusWarnContainer = Color(0x29B06000), // 16% alpha
    statusMiss = Color(0xFFC5221F),
    statusMissContainer = Color(0x29C5221F), // 16% alpha
    floatingNavBackground = LightFloatingNavBackground,
    canvasStringLine = Color(0xFFBCC2CA),
    canvasMeasureBar = Color(0xFFDDE1E6),
    canvasFretWire = Color(0xFF9AA0A6),
    canvasFretInlay = Color(0xFFDCE2EA),
    canvasNutBar = Color(0xFF5F6368),
    aiGradient = AiGradientColors,
    isDark = false
)
