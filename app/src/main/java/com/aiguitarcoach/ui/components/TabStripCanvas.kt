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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aiguitarcoach.data.NoteEvent
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme
import com.aiguitarcoach.ui.theme.tabularStyle

enum class NoteVisualState { UPCOMING, ACTIVE, HIT, WARN, MISS }

/**
 * Rullende tab-strip: 6 strenge, fast venstre-gutter (28dp) med strenglabels,
 * vandrette taktsøjler og gradient-playhead ved x=28%.
 * Scroll styres af det monotone audio-ur via [currentBeat] — nul allokering i draw.
 */
@Composable
fun TabStripCanvas(
    notes: List<NoteEvent>,
    currentBeat: Float,
    noteStates: Map<Int, NoteVisualState> = emptyMap(),
    modifier: Modifier = Modifier
) {
    val colors = GuitarTheme.colors
    val scheme = MaterialTheme.colorScheme
    val textMeasurer = rememberTextMeasurer()
    val labelStyle: TextStyle = tabularStyle(MaterialTheme.typography.labelSmall)

    LiquidGlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = GuitarShapes.Card,
        cornerRadius = 24.dp
    ) {
        Box(modifier = Modifier.height(172.dp)) {
            Canvas(modifier = Modifier.fillMaxWidth().height(172.dp)) {
                val gutter = 28.dp.toPx()
                val padV = 18.dp.toPx()
                val usableW = size.width - gutter - 12.dp.toPx()
                val usableH = size.height - padV * 2
                val stringYs = FloatArray(6) { i -> padV + usableH * (i / 5f) }
                // streng 1 (e) øverst … streng 6 (E) nederst
                fun yFor(string: Int): Float = stringYs[(string - 1).coerceIn(0, 5)]

                // Strengelinjer: tynd e4 → tyk E2
                for (s in 1..6) {
                    val thickness = (1.0 + (6 - s) * 0.28).dp.toPx()
                    drawLine(
                        color = colors.canvasStringLine,
                        start = Offset(gutter, yFor(s)),
                        end = Offset(size.width - 8.dp.toPx(), yFor(s)),
                        strokeWidth = thickness
                    )
                }

                val beatsVisible = 8f
                val pxPerBeat = usableW / beatsVisible
                val windowStartBeat = currentBeat - beatsVisible * 0.28f
                fun xFor(beat: Float): Float = gutter + (beat - windowStartBeat) * pxPerBeat

                // Taktstreger hver 4. beat
                val firstBar = kotlin.math.floor(windowStartBeat / 4f).toInt()
                for (bar in firstBar..(firstBar + 4)) {
                    val x = xFor(bar * 4f)
                    if (x in gutter..size.width) {
                        drawLine(
                            color = colors.canvasMeasureBar,
                            start = Offset(x, padV - 6.dp.toPx()),
                            end = Offset(x, size.height - padV + 6.dp.toPx()),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                }

                // Loop-område: subtil gradient over aktuel takt (4 beats)
                val loopStartX = xFor(kotlin.math.floor(currentBeat / 4f) * 4f)
                val loopEndX = xFor(kotlin.math.floor(currentBeat / 4f) * 4f + 4f)
                val washLeft = maxOf(loopStartX, gutter)
                val washRight = minOf(loopEndX, size.width - 8.dp.toPx())
                if (washRight > washLeft) {
                    val washColor = colors.aiGradient[1]
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                washColor.copy(alpha = 0.0f),
                                washColor.copy(alpha = 0.07f),
                                washColor.copy(alpha = 0.0f)
                            ),
                            startX = washLeft,
                            endX = washRight
                        ),
                        topLeft = Offset(washLeft, padV),
                        size = Size(washRight - washLeft, size.height - padV * 2)
                    )
                }

                // Playhead: lodret gradient + blødt radialt wash
                val playheadX = gutter + usableW * 0.28f
                drawLine(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, colors.aiGradient[1].copy(alpha = 0.75f), Color.Transparent),
                        startY = padV - 8.dp.toPx(),
                        endY = size.height - padV + 8.dp.toPx()
                    ),
                    start = Offset(playheadX, padV - 8.dp.toPx()),
                    end = Offset(playheadX, size.height - padV + 8.dp.toPx()),
                    strokeWidth = 2.dp.toPx()
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(colors.aiGradient[1].copy(alpha = 0.14f), Color.Transparent),
                        center = Offset(playheadX, size.height / 2),
                        radius = 46.dp.toPx()
                    ),
                    radius = 46.dp.toPx(),
                    center = Offset(playheadX, size.height / 2)
                )

                // Strenglabels i gutteren
                val labels = listOf("e", "B", "G", "D", "A", "E")
                for (s in 1..6) {
                    val result = textMeasurer.measure(labels[s - 1], labelStyle.copy(color = scheme.onSurfaceVariant))
                    drawText(
                        textLayoutResult = result,
                        topLeft = Offset((gutter - result.size.width) / 2f, yFor(s) - result.size.height / 2f)
                    )
                }

                // Noter: afrundede kapsler 28×20dp med båndtal
                val capsuleW = 28.dp.toPx()
                val capsuleH = 20.dp.toPx()
                notes.forEachIndexed { index, note ->
                    val x = xFor(note.beat)
                    if (x < gutter - capsuleW || x > size.width + capsuleW) return@forEachIndexed
                    val y = yFor(note.string)
                    val state = noteStates[index] ?: NoteVisualState.UPCOMING
                    val fill = when (state) {
                        NoteVisualState.UPCOMING -> scheme.surfaceContainerHighest
                        NoteVisualState.ACTIVE -> colors.aiGradient[1]
                        NoteVisualState.HIT -> colors.statusHitContainer
                        NoteVisualState.WARN -> colors.statusWarnContainer
                        NoteVisualState.MISS -> colors.statusMissContainer
                    }
                    val strokeColor = when (state) {
                        NoteVisualState.UPCOMING -> scheme.outlineVariant
                        NoteVisualState.ACTIVE -> colors.aiGradient[1]
                        NoteVisualState.HIT -> colors.statusHit
                        NoteVisualState.WARN -> colors.statusWarn
                        NoteVisualState.MISS -> colors.statusMiss
                    }
                    val textColor = when (state) {
                        NoteVisualState.UPCOMING -> scheme.onSurfaceVariant
                        NoteVisualState.ACTIVE -> scheme.onPrimary
                        NoteVisualState.HIT -> colors.statusHit
                        NoteVisualState.WARN -> colors.statusWarn
                        NoteVisualState.MISS -> colors.statusMiss
                    }
                    val topLeft = Offset(x - capsuleW / 2, y - capsuleH / 2)
                    if (state != NoteVisualState.UPCOMING) {
                        val haloAlpha = if (state == NoteVisualState.ACTIVE) 0.22f else 0.15f
                        drawCircle(
                            color = strokeColor.copy(alpha = haloAlpha),
                            radius = 19.dp.toPx(),
                            center = Offset(x, y)
                        )
                        drawCircle(
                            color = strokeColor.copy(alpha = haloAlpha * 1.4f),
                            radius = 13.dp.toPx(),
                            center = Offset(x, y)
                        )
                    }
                    drawRoundRect(
                        color = fill,
                        topLeft = topLeft,
                        size = Size(capsuleW, capsuleH),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                    )
                    drawRoundRect(
                        color = strokeColor,
                        topLeft = topLeft,
                        size = Size(capsuleW, capsuleH),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                        style = Stroke(width = 1.dp.toPx())
                    )
                    val fretStyle = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = textColor,
                        fontFeatureSettings = "tnum"
                    )
                    val result = textMeasurer.measure(note.fret.toString(), fretStyle)
                    drawText(
                        textLayoutResult = result,
                        topLeft = Offset(x - result.size.width / 2f, y - result.size.height / 2f)
                    )
                }
            }
            if (notes.isEmpty()) {
                Text(
                    text = "Ingen noter i øvelsen",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
    }
}
