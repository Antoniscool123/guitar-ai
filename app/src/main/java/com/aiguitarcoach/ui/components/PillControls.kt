package com.aiguitarcoach.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
