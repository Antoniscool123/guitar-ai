package com.aiguitarcoach.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme

/**
 * Hero-kort med valgfri "AI-glød": når [isGlowing] er true tegnes en blødt
 * roterende sweep-gradient-kant (1,5dp) i AI-farverne med pulserende alpha.
 * Idle: diskret 1dp outlineVariant-kant på #1E1F20-overflade.
 */
@Composable
fun AiGlowCard(
    isGlowing: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val colors = GuitarTheme.colors
    val scheme = MaterialTheme.colorScheme

    val border = if (isGlowing) {
        val transition = rememberInfiniteTransition(label = "ai_glow")
        val alpha by transition.animateFloat(
            initialValue = 0.4f,
            targetValue = 0.9f,
            animationSpec = infiniteRepeatable(
                animationSpec = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "ai_glow_alpha"
        )
        val gradientColors = colors.aiGradient + listOf(Color.Transparent)
        BorderStroke(
            width = 1.5.dp,
            brush = Brush.sweepGradient(
                colors = gradientColors.map { it.copy(alpha = alpha) }
            )
        )
    } else {
        BorderStroke(1.dp, scheme.outlineVariant)
    }

    Surface(
        modifier = modifier,
        shape = GuitarShapes.HeroCard,
        color = scheme.surfaceContainer,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Box(modifier = Modifier.padding(GuitarTheme.spacing.heroCardPadding)) {
            content()
        }
    }
}
