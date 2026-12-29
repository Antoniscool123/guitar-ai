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

/**
 * Gribebræt med dynamisk 6-bånds vindue centreret om aktiv frase.
 * Bånd 0 viser tyk nut-bar; forskudte vinduer viser startbånd-label ("5. bånd").
 * Inlays ved 3/5/7/9 og dobbelt ved 12. Aktive noter: solid cirkel + finger-tal.
 * Næste note: pulserende hul ring.
 */
@Composable
fun FretboardCanvas(
    notes: List<NoteEvent>,
    activeIndex: Int,
    nextIndex: Int = activeIndex + 1,
    noteStates: Map<Int, NoteVisualState> = emptyMap(),
    modifier: Modifier = Modifier
) {
    val colors = GuitarTheme.colors
    val scheme = MaterialTheme.colorScheme
    val textMeasurer = rememberTextMeasurer()
    val startLabelStyle = tabularStyle(MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant))

    val activeNote = notes.getOrNull(activeIndex)
    val focusFret = activeNote?.fret ?: notes.firstOrNull()?.fret ?: 0
    val startFret = (focusFret - 2).coerceAtLeast(0)
    val endFret = startFret + 6

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = GuitarShapes.Card,
        color = scheme.surfaceContainer,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Box(modifier = Modifier.height(148.dp)) {
            Canvas(modifier = Modifier.fillMaxWidth().height(148.dp)) {
                val padX = 16.dp.toPx()
                val padTop = 26.dp.toPx()
                val padBottom = 14.dp.toPx()
                val boardW = size.width - padX * 2
                val boardH = size.height - padTop - padBottom
                val fretW = boardW / 6f

                fun xForFret(fret: Int): Float = padX + (fret - startFret) * fretW
                fun yForString(string: Int): Float {
                    val idx = (string - 1).coerceIn(0, 5) // 1=e øverst
                    return padTop + boardH * (idx / 5f)
                }

                // Bræt-baggrund
                drawRoundRect(
                    color = scheme.surfaceContainerHigh,
                    topLeft = Offset(padX, padTop),
                    size = Size(boardW, boardH),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                )

                // Strenge (1=e tynd → 6=E tyk)
                for (s in 1..6) {
                    val thickness = (0.8.dp + (s - 1) * 0.25.dp).toPx()
                    drawLine(
                        color = colors.canvasStringLine,
                        start = Offset(padX, yForString(s)),
                        end = Offset(padX + boardW, yForString(s)),
                        strokeWidth = thickness
                    )
                }

                // Båndtråde: 7 linjer; første er nut hvis startFret==0
                for (i in 0..6) {
                    val fret = startFret + i
                    val x = padX + i * fretW
                    val isNut = fret == 0
                    drawLine(
                        color = if (isNut) colors.canvasNutBar else colors.canvasFretWire,
                        start = Offset(x, padTop),
                        end = Offset(x, padTop + boardH),
                        strokeWidth = if (isNut) 3.2.dp.toPx() else 1.5.dp.toPx()
                    )
                }

                // Inlays
                fun inlay(fret: Int, double: Boolean) {
                    if (fret !in startFret until endFret) return
                    val cx = xForFret(fret) - fretW / 2
                    val offsets = if (double) listOf(padTop + boardH * 0.33f, padTop + boardH * 0.66f)
                    else listOf(padTop + boardH * 0.5f)
                    for (cy in offsets) {
                        drawCircle(color = colors.canvasFretInlay, radius = 2.dp.toPx(), center = Offset(cx, cy))
                    }
                }
                inlay(3, false); inlay(5, false); inlay(7, false); inlay(9, false); inlay(12, true)

                // Synlige noter i vinduet
                notes.forEachIndexed { index, note ->
                    if (note.fret !in startFret until endFret) return@forEachIndexed
                    val cx = xForFret(note.fret) - fretW / 2
                    val cy = yForString(note.string)
                    val state = noteStates[index]
                    val isActive = index == activeIndex
                    val isNext = index == nextIndex
                    if (isNext && !isActive) {
                        drawCircle(
                            color = colors.aiGradient[1].copy(alpha = 0.6f),
                            radius = 11.dp.toPx(),
                            center = Offset(cx, cy),
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                    }
                    if (isActive || state == NoteVisualState.HIT || state == NoteVisualState.WARN || state == NoteVisualState.MISS) {
                        val fill = when {
                            state == NoteVisualState.MISS -> colors.statusMiss
                            state == NoteVisualState.WARN -> colors.statusWarn
                            state == NoteVisualState.HIT -> colors.statusHit
                            else -> colors.aiGradient[1]
                        }
                        drawCircle(color = fill, radius = 11.dp.toPx(), center = Offset(cx, cy))
                        val label = if (note.finger in 1..4) note.finger.toString() else note.fret.toString()
                        val style = TextStyle(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (fill == colors.statusHit || fill == colors.statusWarn) {
                                scheme.onPrimary
                            } else scheme.onPrimary,
                            fontFeatureSettings = "tnum"
                        )
                        val result = textMeasurer.measure(label, style)
                        drawText(
                            textLayoutResult = result,
                            topLeft = Offset(cx - result.size.width / 2f, cy - result.size.height / 2f)
                        )
                    }
                }

                // Startbånd-label
                if (startFret > 0) {
                    val label = "$startFret. bånd"
                    val style = startLabelStyle
                    val result = textMeasurer.measure(label, style)
                    drawText(result, topLeft = Offset(padX, 6.dp.toPx()))
                }
            }
            if (notes.isEmpty()) {
                Text(
                    text = "Ingen noter at vise",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
    }
}
