package com.aiguitarcoach.ui.tuner

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.aiguitarcoach.R
import com.aiguitarcoach.data.Tuning
import com.aiguitarcoach.ui.components.PermissionCard
import com.aiguitarcoach.ui.components.PitchGaugeCanvas
import com.aiguitarcoach.ui.components.StatusKind
import com.aiguitarcoach.ui.components.StatusPill
import com.aiguitarcoach.ui.components.LiquidGlassChip
import com.aiguitarcoach.ui.components.glassPressScale
import com.aiguitarcoach.ui.components.glassSpecularBorder
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme
import com.aiguitarcoach.ui.theme.tabularStyle

@Composable
fun TunerScreen(viewModel: TunerViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val spacing = GuitarTheme.spacing
    val scheme = MaterialTheme.colorScheme

    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micGranted = granted
        viewModel.setMicGranted(granted)
    }
    LaunchedEffect(Unit) { viewModel.setMicGranted(micGranted) }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                viewModel.pauseFromLifecycle()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = spacing.listBottomClearance)
    ) {
        // Segmenteret pille-toggle Tuner | Metronom
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(spacing.topBarHeight)
                .padding(horizontal = spacing.screenHorizontal),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .clip(GuitarShapes.Pill)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                scheme.surfaceContainerHigh.copy(alpha = if (GuitarTheme.colors.isDark) 0.85f else 0.9f),
                                scheme.surfaceContainerHigh.copy(alpha = if (GuitarTheme.colors.isDark) 0.62f else 0.72f)
                            )
                        )
                    )
                    .glassSpecularBorder(
                        24.dp,
                        Color.White.copy(alpha = if (GuitarTheme.colors.isDark) 0.24f else 0.5f),
                        scheme.outlineVariant.copy(alpha = 0.55f)
                    )
            ) {
                Row(modifier = Modifier.padding(4.dp)) {
                    SegmentItem(
                        label = stringResource(R.string.tuner_tab),
                        selected = state.tab == TunerTab.TUNER,
                        onClick = { viewModel.selectTab(TunerTab.TUNER) }
                    )
                    SegmentItem(
                        label = stringResource(R.string.metronome_tab),
                        selected = state.tab == TunerTab.METRONOME,
                        onClick = { viewModel.selectTab(TunerTab.METRONOME) }
                    )
                }
            }
        }

        if (state.tab == TunerTab.TUNER) {
            if (!micGranted) {
                PermissionCard(
                    onRequestPermission = { launcher.launch(Manifest.permission.RECORD_AUDIO) },
                    modifier = Modifier.padding(spacing.screenHorizontal)
                )
            } else {
                TunerContent(state = state, viewModel = viewModel)
            }
        } else {
            MetronomeContent(state = state, viewModel = viewModel)
        }
    }
}

@Composable
private fun SegmentItem(label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val pressSource = remember { MutableInteractionSource() }
    val container by animateColorAsState(
        targetValue = if (selected) scheme.secondaryContainer else Color.Transparent,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "segment_container"
    )
    val content by animateColorAsState(
        targetValue = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "segment_content"
    )
    Box(
        modifier = Modifier
            .height(40.dp)
            .glassPressScale(pressSource, pressedScale = 0.95f)
            .clip(GuitarShapes.Pill)
            .background(
                Brush.verticalGradient(
                    listOf(container, container.copy(alpha = container.alpha * 0.85f))
                )
            )
            .clickable(interactionSource = pressSource, indication = null) { onClick() }
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TunerContent(state: TunerUiState, viewModel: TunerViewModel) {
    val spacing = GuitarTheme.spacing
    val scheme = MaterialTheme.colorScheme
    val colors = GuitarTheme.colors
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(state.isLocked) {
        if (state.isLocked && state.hapticsEnabled) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    Column(
        modifier = Modifier.padding(horizontal = spacing.screenHorizontal),
        verticalArrangement = Arrangement.spacedBy(spacing.md)
    ) {
        // Presets + reference
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PresetChip(stringResource(R.string.tuner_standard), state.settings.tunerPreset == Tuning.STANDARD) {
                viewModel.selectPreset(Tuning.STANDARD)
            }
            PresetChip(stringResource(R.string.tuner_dropd), state.settings.tunerPreset == Tuning.DROP_D) {
                viewModel.selectPreset(Tuning.DROP_D)
            }
            PresetChip(stringResource(R.string.tuner_eb), state.settings.tunerPreset == Tuning.EB_STANDARD) {
                viewModel.selectPreset(Tuning.EB_STANDARD)
            }
            Spacer(modifier = Modifier.weight(1f))
            // Reference-pitch som lille glas-pill — altid én linje, aldrig wrap.
            Surface(
                shape = GuitarShapes.Pill,
                color = scheme.surfaceContainerHigh.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.55f))
            ) {
                Text(
                    text = "${state.settings.referencePitchHz} Hz",
                    style = tabularStyle(MaterialTheme.typography.labelMedium),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        PitchGaugeCanvas(
            noteName = state.noteName,
            cents = state.cents,
            frequencyHz = state.frequencyHz,
            isLocked = state.isLocked,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp)
        )

        // Status-cue
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            val (text, kind) = when {
                state.frequencyHz <= 0 -> stringResource(R.string.practice_low_signal) to StatusKind.NEUTRAL
                state.isLocked -> stringResource(R.string.tuner_perfect) to StatusKind.HIT
                state.cents < 0 -> stringResource(R.string.tuner_down) to StatusKind.WARN
                else -> stringResource(R.string.tuner_up) to StatusKind.WARN
            }
            StatusPill(text = text, status = kind, glowWhenHit = state.isLocked)
        }

        // 6 streng-chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val stringLabels = listOf(6 to "E", 5 to "A", 4 to "D", 3 to "G", 2 to "B", 1 to "e")
            stringLabels.forEach { (string, label) ->
                val isLockedString = state.lockedString == string
                val isNearest = state.nearestString == string
                val chipSource = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .size(48.dp)
                        .glassPressScale(chipSource, pressedScale = 0.93f)
                        .clip(CircleShape)
                        .background(if (isNearest || isLockedString) colors.statusHitContainer else scheme.surfaceContainerHigh)
                        .border(
                            BorderStroke(1.5.dp, if (isNearest || isLockedString) colors.statusHit else scheme.outlineVariant),
                            CircleShape
                        )
                        .clickable(interactionSource = chipSource, indication = null) { viewModel.lockString(string) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = tabularStyle(MaterialTheme.typography.titleMedium),
                        color = scheme.onSurface
                    )
                }
            }
        }

        // Input-niveau med gate-markør
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.tuner_input_level), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(GuitarShapes.Pill)
                    .background(scheme.surfaceContainerHigh)
                    .glassSpecularBorder(
                        5.dp,
                        Color.White.copy(alpha = if (colors.isDark) 0.22f else 0.45f),
                        scheme.outlineVariant.copy(alpha = 0.5f)
                    )
            ) {
                val fraction = ((state.levelDb + 60.0) / 60.0).coerceIn(0.0, 1.0).toFloat()
                if (fraction > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .height(10.dp)
                            .clip(GuitarShapes.Pill)
                            .background(Brush.horizontalGradient(colors.aiGradient))
                    )
                }
                // Gate-markør placeret efter noiseGateDb-skalaen — liggende i
                // selve sporet (ingen lodret bjælke der stikker udenfor).
                val gateFraction = ((state.settings.noiseGateDb + 60f) / 60f).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth(gateFraction)
                        .height(10.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 3.dp, height = 10.dp)
                            .clip(GuitarShapes.Pill)
                            .background(scheme.onSurface)
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetChip(label: String, selected: Boolean, onClick: () -> Unit) {
    LiquidGlassChip(label = label, selected = selected, onClick = onClick)
}
