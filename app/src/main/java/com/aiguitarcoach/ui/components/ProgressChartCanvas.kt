package com.aiguitarcoach.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aiguitarcoach.R
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme
import com.aiguitarcoach.ui.theme.tabularStyle

/**
 * Fremskridtsgraf over maxCleanBpm historik.
 * 3 dashed gitterlinjer med venstre BPM-akse (11sp tnum), glat 2,5dp gradient-linje,
 * lodret fyld-gradient 22% → 0%, dataknuder med indre ring.
 * Varm dansk tom-tilstand ved < 2 sessioner.
 */
@Composable
fun ProgressChartCanvas(
    values: List<Int>,
    modifier: Modifier = Modifier
) {
    val colors = GuitarTheme.colors
    val scheme = MaterialTheme.colorScheme
    val textMeasurer = rememberTextMeasurer()
    val axisLabelStyle = tabularStyle(
        MaterialTheme.typography.labelSmall.copy(
            fontSize = 11.sp,
            color = scheme.onSurfaceVariant
        )
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = GuitarShapes.Card,
        color = scheme.surfaceContainer,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Box(modifier = Modifier.height(200.dp)) {
            if (values.size < 2) {
                Text(
                    text = stringResource(R.string.progress_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                )
            } else {
                Canvas(modifier = Modifier.fillMaxWidth().height(200.dp).padding(16.dp)) {
                    val axisW = 34.dp.toPx()
                    val chartW = size.width - axisW
                    val chartH = size.height
                    val minV = values.minOrNull() ?: 0
                    val maxV = values.maxOrNull() ?: 1
                    val range = maxOf(1, maxV - minV)
                    val padV = (range * 0.18f).coerceAtLeast(4f)

                    fun yFor(v: Int): Float {
                        val fraction = (v - (minV - padV)).toFloat() / (range + padV * 2)
                        return chartH - fraction * chartH
                    }
                    fun xFor(i: Int): Float = axisW + chartW * (i.toFloat() / (values.size - 1))

                    // 3 dashed gitterlinjer + akse-labels
                    val labelStyle = axisLabelStyle
                    for (f in listOf(0f, 0.5f, 1f)) {
                        val y = chartH * (1f - f)
                        drawLine(
                            color = scheme.outlineVariant,
                            start = Offset(axisW, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                        )
                        val bpmAtLine = (minV - padV + (range + padV * 2) * f).toInt()
                        val result = textMeasurer.measure(bpmAtLine.toString(), labelStyle)
                        drawText(
                            textLayoutResult = result,
                            topLeft = Offset(0f, y - result.size.height / 2f)
                        )
                    }

                    // Glat kurve (midtpunkts-quadratic)
                    val points = values.mapIndexed { i, v -> Offset(xFor(i), yFor(v)) }
                    val linePath = Path().apply {
                        moveTo(points.first().x, points.first().y)
                        for (i in 1 until points.size) {
                            val prev = points[i - 1]
                            val curr = points[i]
                            val mid = Offset((prev.x + curr.x) / 2, (prev.y + curr.y) / 2)
                            if (i == 1) lineTo(mid.x, mid.y) else {
                                val prevMid = Offset((points[i - 2].x + prev.x) / 2, (points[i - 2].y + prev.y) / 2)
                                quadraticTo(prev.x, prev.y, mid.x, mid.y)
                                if (i == points.size - 1) lineTo(curr.x, curr.y)
                            }
                        }
                        lineTo(points.last().x, points.last().y)
                    }

                    // Fyld under kurven: 22% → 0%
                    val fillPath = Path().apply {
                        addPath(linePath)
                        lineTo(points.last().x, chartH)
                        lineTo(points.first().x, chartH)
                        close()
                    }
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                colors.aiGradient[1].copy(alpha = 0.22f),
                                colors.aiGradient[1].copy(alpha = 0f)
                            ),
                            startY = 0f,
                            endY = chartH
                        )
                    )

                    // Linje: 2,5dp gradient-stroke
                    drawPath(
                        path = linePath,
                        brush = Brush.horizontalGradient(colors.aiGradient),
                        style = Stroke(width = 2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    )

                    // Dataknuder: 4dp med #1E1F20-indre ring
                    points.forEach { p ->
                        drawCircle(color = colors.aiGradient[1], radius = 4.dp.toPx(), center = p)
                        drawCircle(color = scheme.surfaceContainer, radius = 1.8.dp.toPx(), center = p)
                    }
                }
            }
        }
    }
}
