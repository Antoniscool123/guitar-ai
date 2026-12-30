package com.aiguitarcoach.ui.tuner

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aiguitarcoach.R
import com.aiguitarcoach.audio.MetronomeEngine
import com.aiguitarcoach.audio.Subdivision
import com.aiguitarcoach.ui.components.GlassSlider
import com.aiguitarcoach.ui.components.LiquidGlassChip
import com.aiguitarcoach.ui.components.glassPressScale
import com.aiguitarcoach.ui.components.glassSpecularBorder
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme
import com.aiguitarcoach.ui.theme.tabularStyle

@Composable
fun MetronomeContent(state: TunerUiState, viewModel: TunerViewModel, modifier: Modifier = Modifier) {
    val spacing = GuitarTheme.spacing
    val scheme = MaterialTheme.colorScheme
    val colors = GuitarTheme.colors
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(state.currentBeat, state.currentSubdivision) {
        if (state.metronomePlaying && state.hapticsEnabled && state.currentSubdivision == 0) {
            if (state.currentBeat == 0) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            else haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    Column(
        modifier = modifier.padding(horizontal = spacing.screenHorizontal),
        verticalArrangement = Arrangement.spacedBy(spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Stor BPM + tempo-navn
        Text(
            text = "${state.bpm}",
            style = tabularStyle(MaterialTheme.typography.displayLarge),
            color = scheme.onSurface
        )
        Text(
            text = "${MetronomeEngine.tempoName(state.bpm)} · BPM",
            style = tabularStyle(MaterialTheme.typography.labelLarge),
            color = scheme.onSurfaceVariant
        )

        // Beat-prikker (accent på beat 1, gradient)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(state.beatsPerBar) { beat ->
                val active = state.currentBeat == beat && state.metronomePlaying
                val beatScale by animateFloatAsState(
                    targetValue = if (active) 1.45f else 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "beat_dot_scale_$beat"
                )
                val dotColor = when {
                    active && beat == 0 -> colors.aiGradient[1]
                    active -> scheme.onSurface
                    else -> scheme.surfaceContainerHighest
                }
                Box(
                    modifier = Modifier
                        .size(if (beat == 0) 14.dp else 11.dp)
                        .graphicsLayer {
                            scaleX = beatScale
                            scaleY = beatScale
                        }
                        .drawBehind {
                            if (active) {
                                // Blød lysende glød omkring det aktive slag.
                                drawCircle(
                                    color = dotColor.copy(alpha = 0.42f),
                                    radius = size.minDimension * 1.45f
                                )
                                if (beat == 0) {
                                    // Ekstra fremhævelse på slag 1: bred halo + tynd ring.
                                    drawCircle(
                                        color = dotColor.copy(alpha = 0.16f),
                                        radius = size.minDimension * 2.1f
                                    )
                                    drawCircle(
                                        color = dotColor.copy(alpha = 0.55f),
                                        radius = size.minDimension * 1.05f,
                                        style = Stroke(width = 1.5.dp.toPx())
                                    )
                                }
                            }
                        }
                        .clip(GuitarShapes.Pill)
                        .background(
                            Brush.verticalGradient(
                                listOf(dotColor, dotColor.copy(alpha = dotColor.alpha * 0.85f))
                            )
                        )
                )
            }
        }

        // Kontroller: -5 / -1 / Play / +1 / +5
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StepButton("-5") { viewModel.adjustBpm(-5) }
            StepButton("-1") { viewModel.adjustBpm(-1) }
            val playSource = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .glassPressScale(playSource, pressedScale = 0.94f)
                    .clip(GuitarShapes.Pill)
                    .background(
                        Brush.verticalGradient(
                            listOf(scheme.primary, scheme.primary.copy(alpha = 0.92f))
                        )
                    )
                    .glassSpecularBorder(
                        32.dp,
                        androidx.compose.ui.graphics.Color.White.copy(alpha = 0.35f),
                        scheme.primary.copy(alpha = 0.25f)
                    )
                    .clickable(interactionSource = playSource, indication = null) { viewModel.toggleMetronome() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (state.metronomePlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (state.metronomePlaying) "Pause" else "Afspil",
                    tint = scheme.onPrimary,
                    modifier = Modifier.size(30.dp)
                )
            }
            StepButton("+1") { viewModel.adjustBpm(1) }
            StepButton("+5") { viewModel.adjustBpm(5) }
        }

        // Slider 40–240 + Tap
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            GlassSlider(
                value = state.bpm.toFloat(),
                minValue = 40f,
                maxValue = 240f,
                onValueChange = { viewModel.setBpm(it.toInt()) }
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("40", style = tabularStyle(MaterialTheme.typography.labelSmall), color = scheme.onSurfaceVariant)
                Spacer(modifier = Modifier.weight(1f))
                val tapSource = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .height(48.dp)
                        .glassPressScale(tapSource, pressedScale = 0.96f)
                        .clip(GuitarShapes.Pill)
                        .background(scheme.surfaceContainerHigh)
                        .border(BorderStroke(1.dp, scheme.outlineVariant), GuitarShapes.Pill)
                        .clickable(interactionSource = tapSource, indication = null) { viewModel.tapTempo() }
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(stringResource(R.string.tuner_tap_tempo), style = MaterialTheme.typography.labelLarge, color = scheme.onSurface, maxLines = 1)
                }
                Spacer(modifier = Modifier.weight(1f))
                Text("240", style = tabularStyle(MaterialTheme.typography.labelSmall), color = scheme.onSurfaceVariant)
            }
        }

        // Taktart
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TimeSigChip(stringResource(R.string.tuner_beat_4), state.beatsPerBar == 4) { viewModel.setBeatsPerBar(4) }
            TimeSigChip(stringResource(R.string.tuner_beat_3), state.beatsPerBar == 3) { viewModel.setBeatsPerBar(3) }
            TimeSigChip(stringResource(R.string.tuner_beat_6), state.beatsPerBar == 6) { viewModel.setBeatsPerBar(6) }
        }

        // Underinddeling
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SubdivisionChip(stringResource(R.string.tuner_sub_4), state.subdivision == Subdivision.QUARTER) {
                viewModel.setSubdivision(Subdivision.QUARTER)
            }
            SubdivisionChip(stringResource(R.string.tuner_sub_8), state.subdivision == Subdivision.EIGHTH) {
                viewModel.setSubdivision(Subdivision.EIGHTH)
            }
            SubdivisionChip(stringResource(R.string.tuner_sub_triplet), state.subdivision == Subdivision.TRIPLET) {
                viewModel.setSubdivision(Subdivision.TRIPLET)
            }
            SubdivisionChip(stringResource(R.string.tuner_sub_16), state.subdivision == Subdivision.SIXTEENTH) {
                viewModel.setSubdivision(Subdivision.SIXTEENTH)
            }
        }

        // Lyd / Haptik toggles
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ToggleRow(stringResource(R.string.tuner_sound), state.soundEnabled) { viewModel.setSoundEnabled(it) }
            ToggleRow(stringResource(R.string.tuner_haptic), state.hapticsEnabled) { viewModel.setHapticsEnabled(it) }
        }
    }
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val stepSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(48.dp)
            .glassPressScale(stepSource, pressedScale = 0.93f)
            .clip(GuitarShapes.Pill)
            .background(scheme.surfaceContainerHigh)
            .border(BorderStroke(1.dp, scheme.outlineVariant), GuitarShapes.Pill)
            .clickable(interactionSource = stepSource, indication = null) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = tabularStyle(MaterialTheme.typography.labelLarge), color = scheme.onSurface, maxLines = 1)
    }
}

@Composable
private fun TimeSigChip(label: String, selected: Boolean, onClick: () -> Unit) =
    SelectableChip(label, selected, onClick)

@Composable
private fun SubdivisionChip(label: String, selected: Boolean, onClick: () -> Unit) =
    SelectableChip(label, selected, onClick)

@Composable
private fun SelectableChip(label: String, selected: Boolean, onClick: () -> Unit) {
    LiquidGlassChip(label = label, selected = selected, onClick = onClick)
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().height(48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface, modifier = Modifier.weight(1f), maxLines = 1)
        GlassToggle(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** Slank glas-toggle: smalt afdæmpet spor med accent-gradient ved tilstand
 *  og en lille hvid thumb — erstatter den store hvide Material-switch. */
@Composable
private fun GlassToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val colors = GuitarTheme.colors
    val toggleSource = remember { MutableInteractionSource() }
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "glass_toggle_thumb"
    )
    Box(
        modifier = Modifier
            .size(width = 46.dp, height = 26.dp)
            .clip(GuitarShapes.Pill)
            .background(
                if (checked) Brush.horizontalGradient(colors.aiGradient)
                else Brush.verticalGradient(
                    listOf(
                        scheme.surfaceContainerHigh,
                        scheme.surfaceContainerHigh.copy(alpha = 0.8f)
                    )
                )
            )
            .border(
                BorderStroke(
                    1.dp,
                    if (checked) colors.aiGradient[1].copy(alpha = 0.55f)
                    else scheme.outlineVariant.copy(alpha = 0.6f)
                ),
                GuitarShapes.Pill
            )
            .glassSpecularBorder(
                13.dp,
                Color.White.copy(alpha = 0.3f),
                scheme.outlineVariant.copy(alpha = 0.4f)
            )
            .clickable(interactionSource = toggleSource, indication = null, role = Role.Switch) {
                onCheckedChange(!checked)
            }
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(20.dp)
                .clip(CircleShape)
                .background(Color.White)
                .border(BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)), CircleShape)
        )
    }
}
