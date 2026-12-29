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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    var rowModifier = modifier
        .height(30.dp)
        .clip(GuitarShapes.Pill)
        .background(scheme.surfaceContainerHigh)
        .border(
            BorderStroke(1.dp, if (glowWhenHit && status == StatusKind.HIT) colors.statusHit else scheme.outlineVariant),
            GuitarShapes.Pill
        )
        .padding(horizontal = 12.dp)
    if (onClick != null) rowModifier = rowModifier.clickable { onClick() }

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

/** Primær/sekundær knap-pille, min. 48dp touch-target. */
@Composable
fun TonalPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    visual: PillVisual = PillVisual.PRIMARY,
    enabled: Boolean = true
) {
    val colors = GuitarTheme.colors
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (visual) {
        PillVisual.PRIMARY -> scheme.primary to scheme.onPrimary
        PillVisual.SECONDARY -> scheme.surfaceContainerHigh to scheme.onSurface
        PillVisual.DESTRUCTIVE -> colors.statusMissContainer to colors.statusMiss
    }
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minHeight = 48.dp),
        shape = GuitarShapes.Pill,
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = scheme.surfaceContainerHigh,
            disabledContentColor = scheme.onSurfaceVariant
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        border = if (visual == PillVisual.SECONDARY) BorderStroke(1.dp, scheme.outlineVariant) else null,
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Filter-chip: 38dp visuel pille inde i 48dp touch-target (LazyRow af caller). */
@Composable
fun FilterChipPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val container = if (selected) scheme.secondaryContainer else scheme.surfaceContainerHigh
    val content = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp, minWidth = 48.dp)
            .clickable { onClick() }
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .height(38.dp)
                .clip(GuitarShapes.Pill)
                .background(container)
                .border(
                    BorderStroke(1.dp, if (selected) Color.Transparent else scheme.outlineVariant),
                    GuitarShapes.Pill
                )
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
