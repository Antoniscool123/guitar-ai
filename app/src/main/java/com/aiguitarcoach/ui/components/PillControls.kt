package com.aiguitarcoach.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme

enum class PillVisual { PRIMARY, SECONDARY, DESTRUCTIVE }

/** Lille status-pille: 30dp høj, farvet prik + enkeltlinje-tekst med ellipsis. */
@Composable
fun StatusPill(
    text: String,
    modifier: Modifier = Modifier,
    status: StatusKind = StatusKind.NEUTRAL,
    onClick: (() -> Unit)? = null,
    glowWhenHit: Boolean = false
) {
    val colors = GuitarTheme.colors
    val scheme = MaterialTheme.colorScheme
    val dotColor = when (status) {
        StatusKind.HIT -> colors.statusHit
        StatusKind.WARN -> colors.statusWarn
        StatusKind.MISS -> colors.statusMiss
        StatusKind.NEUTRAL -> scheme.onSurfaceVariant
    }
    val pressSource = remember { MutableInteractionSource() }
    val glassAlphaTop = if (colors.isDark) 0.85f else 0.9f
    val glassAlphaBottom = if (colors.isDark) 0.62f else 0.7f
    val borderDark = if (glowWhenHit && status == StatusKind.HIT) colors.statusHit
        else scheme.outlineVariant.copy(alpha = 0.6f)
    val borderLight = Color.White.copy(alpha = if (colors.isDark) 0.2f else 0.45f)
    var rowModifier = modifier
        .height(30.dp)
        .clip(GuitarShapes.Pill)
        .background(
            Brush.verticalGradient(
                listOf(
                    scheme.surfaceContainerHigh.copy(alpha = glassAlphaTop),
                    scheme.surfaceContainerHigh.copy(alpha = glassAlphaBottom)
                )
            )
        )
        .glassSpecularBorder(15.dp, borderLight, borderDark)
        .padding(horizontal = 12.dp)
    if (onClick != null) {
        rowModifier = rowModifier
            .glassPressScale(pressSource, pressedScale = 0.95f)
            .clickable(interactionSource = pressSource, indication = null) { onClick() }
    }

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

enum class StatusKind { HIT, WARN, MISS, NEUTRAL }

/** Primær/sekundær knap-pille, min. 48dp touch-target (Liquid Glass). */
@Composable
fun TonalPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    visual: PillVisual = PillVisual.PRIMARY,
    enabled: Boolean = true
) {
    LiquidGlassButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        visual = visual,
        enabled = enabled
    )
}

/** Filter-chip: 38dp visuel pille inde i 48dp touch-target (Liquid Glass). */
@Composable
fun FilterChipPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    LiquidGlassChip(
        label = label,
        selected = selected,
        onClick = onClick,
        modifier = modifier
    )
}

/**
 * AI-handlingsknap: frostet accent-glas (AI-gradient ved lav alpha over
 * glasfyld) med tynd lyskant og Gemini-stjerne foran teksten — bevidst
 * lettere end den massive PRIMARY-pille. Bruges til "Ny AI-øvelse" og
 * tone-generering. Viser spinner i stedet for stjerne ved loading.
 */
@Composable
fun AiSparkButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false
) {
    val colors = GuitarTheme.colors
    val scheme = MaterialTheme.colorScheme
    val isDark = colors.isDark
    val interactionSource = remember { MutableInteractionSource() }
    val haptic = LocalHapticFeedback.current
    val clickableEnabled = enabled && !loading

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .then(if (clickableEnabled) Modifier.glassPressScale(interactionSource) else Modifier)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .clip(GuitarShapes.Pill)
            .background(
                Brush.verticalGradient(
                    listOf(
                        scheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.85f else 0.9f),
                        scheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.62f else 0.7f)
                    )
                )
            )
            .background(
                Brush.horizontalGradient(
                    listOf(
                        colors.aiGradient[0].copy(alpha = 0.30f),
                        colors.aiGradient[1].copy(alpha = 0.30f)
                    )
                )
            )
            .glassSpecularBorder(
                24.dp,
                Color.White.copy(alpha = if (isDark) 0.35f else 0.6f),
                colors.aiGradient[1].copy(alpha = 0.55f)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                enabled = clickableEnabled
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = scheme.onSurface
                )
            } else {
                AiSparkIcon(size = 18.dp)
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Slank glas-slider: tyndt afrundet spor med diskret AI-gradient-fyld og
 * en rund glødende thumb (halo + lys kant). Håndterer både tap og drag.
 */
@Composable
fun GlassSlider(
    value: Float,
    valueRange: ClosedFloatingRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val colors = GuitarTheme.colors
    val min = valueRange.start
    val max = valueRange.endInclusive
    val fraction = if (max > min) ((value - min) / (max - min)).coerceIn(0f, 1f) else 0f

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        // Diskret spor med accent-fyld ud til aktuel værdi.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(GuitarShapes.Pill)
                .background(scheme.surfaceContainerHigh)
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .background(Brush.horizontalGradient(colors.aiGradient))
                )
            }
        }

        // Glødende thumb: blød halo bag en rund knop med lys kant.
        val thumbSize = 22.dp
        Box(
            modifier = Modifier
                .offset(x = (maxWidth - thumbSize) * fraction)
                .size(34.dp)
                .clip(CircleShape)
                .background(colors.aiGradient[1].copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(thumbSize)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(
                                colors.aiGradient[1],
                                colors.aiGradient[1].copy(alpha = 0.85f)
                            )
                        )
                    )
                    .border(1.5.dp, Color.White.copy(alpha = 0.65f), CircleShape)
            )
        }

        // Gestuslag: tryk/drag mappes lineært til værdien.
        Box(
            modifier = Modifier
                .matchParentSize()
                .pointerInput(min, max) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: continue
                            if (change.pressed && size.width > 0) {
                                val f = (change.position.x / size.width).coerceIn(0f, 1f)
                                onValueChange(min + f * (max - min))
                                change.consume()
                            }
                        }
                    }
                }
        )
    }
}
