package com.aiguitarcoach.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.State
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aiguitarcoach.ui.theme.AiGradientColors
import com.aiguitarcoach.ui.theme.AiGradientMid
import kotlin.math.min

object AiSparkDefaults {
    val InlineSize: Dp = 18.dp
    val ChatSize: Dp = 22.dp
    val HeroSize: Dp = 28.dp
}

/**
 * 4-takket Gemini-inspireret spark-ikon tegnet med symmetriske cubic Bézier-kurver.
 * Bruger drawWithCache så Path og Brush ikke allokeres pr. animation-frame.
 *
 * @param size Ikonets bredde og højde.
 * @param isGlowing Aktiverer blid puls + baggrundsglød når AI'en tænker eller lytter.
 * @param tint Valgfri ensfarvet tint (f.eks. inaktiv nav-tab); null = AI-gradient.
 * @param contentDescription Tilgængelighedstekst; sæt null hvis et tekstlabel allerede beskriver elementet.
 */
@Composable
fun AiSparkIcon(
    modifier: Modifier = Modifier,
    size: Dp = AiSparkDefaults.ChatSize,
    isGlowing: Boolean = false,
    tint: Color? = null,
    contentDescription: String? = null
) {
    val transition = if (isGlowing) {
        rememberInfiniteTransition(label = "ai_spark_pulse")
    } else {
        null
    }

    val scaleState: State<Float>? = transition?.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ai_spark_scale"
    )

    val rotationState: State<Float>? = transition?.animateFloat(
        initialValue = -5f,
        targetValue = 5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ai_spark_rotation"
    )

    val glowAlphaState: State<Float>? = transition?.animateFloat(
        initialValue = 0.22f,
        targetValue = 0.48f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ai_spark_glow_alpha"
    )

    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics {
            this.contentDescription = contentDescription
            this.role = Role.Image
        }
    } else {
        Modifier
    }

    Spacer(
        modifier = modifier
            .size(size)
            .then(semanticsModifier)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height
                val cx = w * 0.5f
                val cy = h * 0.5f
                val radius = min(w, h) * 0.48f
                val inner = radius * 0.24f
                val tip = radius * 0.04f

                val sparkPath = Path().apply {
                    moveTo(cx, cy - radius)
                    cubicTo(
                        x1 = cx + tip, y1 = cy - inner,
                        x2 = cx + inner, y2 = cy - tip,
                        x3 = cx + radius, y3 = cy
                    )
                    cubicTo(
                        x1 = cx + inner, y1 = cy + tip,
                        x2 = cx + tip, y2 = cy + inner,
                        x3 = cx, y3 = cy + radius
                    )
                    cubicTo(
                        x1 = cx - tip, y1 = cy + inner,
                        x2 = cx - inner, y2 = cy + tip,
                        x3 = cx - radius, y3 = cy
                    )
                    cubicTo(
                        x1 = cx - inner, y1 = cy - tip,
                        x2 = cx - tip, y2 = cy - inner,
                        x3 = cx, y3 = cy - radius
                    )
                    close()
                }

                val fillBrush: Brush = if (tint != null) {
                    SolidColor(tint)
                } else {
                    Brush.linearGradient(
                        colors = AiGradientColors,
                        start = Offset.Zero,
                        end = Offset(w, h)
                    )
                }

                val glowRadius = min(w, h) * 0.72f
                val glowBrush = if (glowRadius > 0f) {
                    Brush.radialGradient(
                        colors = listOf(
                            tint ?: AiGradientMid,
                            Color.Transparent
                        ),
                        center = Offset(cx, cy),
                        radius = glowRadius
                    )
                } else {
                    null
                }

                onDrawBehind {
                    val centerOffset = Offset(cx, cy)
                    val glowAlpha = glowAlphaState?.value ?: 0f
                    if (isGlowing && glowBrush != null && glowRadius > 0f) {
                        drawCircle(
                            brush = glowBrush,
                            radius = glowRadius,
                            center = centerOffset,
                            alpha = glowAlpha
                        )
                    }

                    val currentScale = scaleState?.value ?: 1f
                    val currentRotation = rotationState?.value ?: 0f

                    withTransform({
                        scale(
                            scaleX = currentScale,
                            scaleY = currentScale,
                            pivot = centerOffset
                        )
                        rotate(
                            degrees = currentRotation,
                            pivot = centerOffset
                        )
                    }) {
                        drawPath(path = sparkPath, brush = fillBrush)
                    }
                }
            }
    )
}
