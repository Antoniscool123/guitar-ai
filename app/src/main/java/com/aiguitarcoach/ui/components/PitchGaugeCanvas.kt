package com.aiguitarcoach.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.aiguitarcoach.ui.theme.GuitarTheme
import com.aiguitarcoach.ui.theme.tabularStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Tuner-bue: 200° bue (-50..+50 cents), 10dp spor, ticks pr. 10 cents,
 * aktiv bue fra center farvet efter afstand (hit ±5 / warn ±15 / miss >15).
 * Fjeder-animeret markør (dampingRatio 0,85) + stor note + StatusPill i midten.
 */
@Composable
fun PitchGaugeCanvas(
    noteName: String,
    cents: Float,
    frequencyHz: Double,
    isLocked: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = GuitarTheme.colors
    val scheme = MaterialTheme.colorScheme
    val textMeasurer = rememberTextMeasurer()
    val tickStyle = tabularStyle(MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant))

    val target = cents.coerceIn(-50f, 50f)
    val animatedCents by animateFloatAsState(
        targetValue = target,
        animationSpec = spring(
            dampingRatio = 0.85f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "pitch_cents"
    )

    val absCents = abs(animatedCents)
    val arcColor = when {
        absCents <= 5f -> colors.statusHit
        absCents <= 15f -> colors.statusWarn
        else -> colors.statusMiss
    }

    Box(modifier = modifier.fillMaxWidth().height(220.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp)
        ) {
            val strokeW = 10.dp.toPx()
            val inset = strokeW / 2 + 8.dp.toPx()
            val arcSize = Size(size.width - inset * 2, size.width - inset * 2)
            val topLeft = Offset(inset, inset)
            val radius = arcSize.width / 2f
            val center = Offset(inset + radius, inset + radius)

            fun angleFor(c: Float): Float = 170f + ((c.coerceIn(-50f, 50f) + 50f) / 100f) * 200f
            fun pointOnArc(c: Float, r: Float): Offset {
                val rad = Math.toRadians(angleFor(c).toDouble())
                return Offset(center.x + (r * cos(rad)).toFloat(), center.y + (r * sin(rad)).toFloat())
            }

            // Spor
            drawArc(
                color = scheme.surfaceContainerHigh,
                startAngle = 170f,
                sweepAngle = 200f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )

            // Aktiv bue fra center (0 cents = 270°) til aktuel værdi
            val centerAngle = angleFor(0f)
            val sweep = angleFor(animatedCents) - centerAngle
            if (abs(sweep) > 0.5f) {
                drawArc(
                    color = arcColor,
                    startAngle = if (sweep > 0) centerAngle else centerAngle + sweep,
                    sweepAngle = abs(sweep),
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
            }

            // Ticks hver 10 cents + skarp center-0 tick
            for (c in -50..50 step 10) {
                val isCenter = c == 0
                val tickLen = if (isCenter) 12.dp.toPx() else 7.dp.toPx()
                val outer = pointOnArc(c.toFloat(), radius + 10.dp.toPx())
                val inner = pointOnArc(c.toFloat(), radius + 10.dp.toPx() + tickLen)
                drawLine(
                    color = if (isCenter) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.55f),
                    start = outer,
                    end = inner,
                    strokeWidth = if (isCenter) 2.dp.toPx() else 1.dp.toPx()
                )
                if (c % 50 == 0 || isCenter) {
                    val label = c.toString()
                    val result = textMeasurer.measure(label, tickStyle)
                    val labelPos = pointOnArc(c.toFloat(), radius + 26.dp.toPx() + tickLen)
                    drawText(
                        textLayoutResult = result,
                        topLeft = Offset(labelPos.x - result.size.width / 2f, labelPos.y - result.size.height / 2f)
                    )
                }
            }

            // Markør-prik + blid grøn glød ved præcis tone (<=5 cents)
            val marker = pointOnArc(animatedCents, radius)
            if (absCents <= 5f) {
                drawCircle(color = colors.statusHit.copy(alpha = 0.16f), radius = 17.dp.toPx(), center = marker)
                drawCircle(color = colors.statusHit.copy(alpha = 0.22f), radius = 12.dp.toPx(), center = marker)
            }
            drawCircle(color = arcColor, radius = 7.dp.toPx(), center = marker)
            drawCircle(color = scheme.background, radius = 3.dp.toPx(), center = marker)
            if (isLocked) {
                drawCircle(
                    color = arcColor.copy(alpha = 0.35f),
                    radius = 13.dp.toPx(),
                    center = marker,
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
        }

        Column(
            modifier = Modifier.align(Alignment.Center).padding(top = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = noteName,
                style = tabularStyle(MaterialTheme.typography.displayLarge),
                color = scheme.onSurface
            )
            val hzText = if (frequencyHz > 0) {
                val hz = String.format(Locale("da", "DK"), "%.1f", frequencyHz)
                val centsText = if (target >= 0) "+${target.toInt()}" else "${target.toInt()}"
                "$hz Hz · $centsText cents"
            } else "— Hz · — cents"
            StatusPill(
                text = hzText,
                status = when {
                    !isLocked -> StatusKind.NEUTRAL
                    absCents <= 5f -> StatusKind.HIT
                    absCents <= 15f -> StatusKind.WARN
                    else -> StatusKind.MISS
                },
                glowWhenHit = isLocked
            )
        }
    }
}
