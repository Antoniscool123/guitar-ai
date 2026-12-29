package com.aiguitarcoach.ui.exercises

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aiguitarcoach.R
import com.aiguitarcoach.data.Exercise
import com.aiguitarcoach.data.ExerciseCategory
import com.aiguitarcoach.ui.components.FilterChipPill
import com.aiguitarcoach.ui.components.NoteVisualState
import com.aiguitarcoach.ui.components.PillVisual
import com.aiguitarcoach.ui.components.TabStripCanvas
import com.aiguitarcoach.ui.components.TonalPillButton
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme
import com.aiguitarcoach.ui.theme.tabularStyle
import kotlinx.coroutines.delay

/**
 * Bottom sheet til AI-øvelsesgenerering: form → genererer → live preview
 * (TabStripCanvas med bevægelig playhead) → gem & øv.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseGeneratorSheet(
    viewModel: ExerciseGeneratorViewModel,
    onSaveAndPractice: (Exercise) -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    if (!state.sheetOpen) return

    val scheme = MaterialTheme.colorScheme
    val spacing = GuitarTheme.spacing

    ModalBottomSheet(
        onDismissRequest = { viewModel.close() },
        shape = GuitarShapes.BottomSheet,
        containerColor = scheme.surfaceContainer.copy(alpha = 0.97f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.screenHorizontal, vertical = spacing.lg)
                .padding(bottom = spacing.lg),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.gen_title),
                style = MaterialTheme.typography.headlineSmall,
                color = scheme.onSurface
            )

            when (state.phase) {
                GeneratorPhase.FORM -> GeneratorForm(
                    state = state,
                    viewModel = viewModel,
                    onGenerate = { viewModel.generate() },
                    onCancel = { viewModel.close() }
                )
                GeneratorPhase.GENERATING -> Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    GeneratingSkeleton(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = stringResource(R.string.gen_generating),
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurface
                    )
                    TonalPillButton(
                        text = stringResource(R.string.action_cancel),
                        onClick = { viewModel.cancelGeneration() },
                        visual = PillVisual.DESTRUCTIVE
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                }
                GeneratorPhase.PREVIEW -> {
                    val exercise = state.generated
                    if (exercise != null) {
                        GeneratorPreview(
                            exercise = exercise,
                            isOffline = state.isOffline,
                            onSaveAndPractice = { viewModel.saveAndPractice(onSaveAndPractice) },
                            onRegenerate = { viewModel.regenerate() },
                            onCancel = { viewModel.close() }
                        )
                    }
                }
                GeneratorPhase.ERROR -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.gen_error_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = GuitarTheme.colors.statusMiss
                    )
                    Text(
                        text = if (state.hasKeyHint) {
                            stringResource(R.string.gen_error_no_key)
                        } else {
                            state.errorMessage ?: stringResource(R.string.gen_error_failed)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                    if (state.hasKeyHint && onOpenSettings != null) {
                        TonalPillButton(
                            text = stringResource(R.string.gen_open_settings),
                            onClick = onOpenSettings,
                            visual = PillVisual.SECONDARY,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    TonalPillButton(
                        text = stringResource(R.string.gen_retry),
                        onClick = { viewModel.generate() },
                        modifier = Modifier.fillMaxWidth()
                    )
                    TonalPillButton(
                        text = stringResource(R.string.gen_offline),
                        onClick = { viewModel.useOfflineFallback() },
                        visual = PillVisual.SECONDARY,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TonalPillButton(
                        text = stringResource(R.string.action_cancel),
                        onClick = { viewModel.close() },
                        visual = PillVisual.DESTRUCTIVE,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun GeneratorForm(
    state: GeneratorUiState,
    viewModel: ExerciseGeneratorViewModel,
    onGenerate: () -> Unit,
    onCancel: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        OutlinedTextField(
            value = state.wish,
            onValueChange = { viewModel.onWishChange(it) },
            label = { Text(stringResource(R.string.gen_wish_label)) },
            placeholder = { Text(stringResource(R.string.gen_wish_hint)) },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth()
        )

        Text(
            text = stringResource(R.string.gen_focus),
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurface
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChipPill(
                    label = stringResource(R.string.gen_focus_auto),
                    selected = state.focus == null,
                    onClick = { viewModel.selectFocus(null) }
                )
            }
            items(ExerciseCategory.entries.filter { it != ExerciseCategory.ALL }) { category ->
                FilterChipPill(
                    label = categoryLabel(category),
                    selected = state.focus == category,
                    onClick = { viewModel.selectFocus(category) }
                )
            }
        }

        Text(
            text = stringResource(R.string.gen_level),
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurface
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..5).forEach { level ->
                FilterChipPill(
                    label = "$level",
                    selected = state.difficulty == level,
                    onClick = { viewModel.selectDifficulty(level) }
                )
            }
        }

        Text(
            text = stringResource(R.string.gen_bars),
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurface
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(2, 4, 8).forEach { bars ->
                FilterChipPill(
                    label = "$bars",
                    selected = state.bars == bars,
                    onClick = { viewModel.selectBars(bars) }
                )
            }
        }

        Text(
            text = stringResource(R.string.gen_start_bpm),
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurface
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(60, 80, 100, 120).forEach { bpm ->
                FilterChipPill(
                    label = "$bpm",
                    selected = state.startBpm == bpm,
                    onClick = { viewModel.selectStartBpm(bpm) }
                )
            }
        }

        if (state.hasLastSession) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.gen_from_session),
                    style = MaterialTheme.typography.bodyLarge,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Switch(
                    checked = state.baseOnLastSession,
                    onCheckedChange = { viewModel.setBaseOnLastSession(it) }
                )
            }
        }

        TonalPillButton(
            text = stringResource(R.string.gen_generate),
            onClick = onGenerate,
            modifier = Modifier.fillMaxWidth()
        )
        TonalPillButton(
            text = stringResource(R.string.action_cancel),
            onClick = onCancel,
            visual = PillVisual.SECONDARY,
            modifier = Modifier.fillMaxWidth()
        )
    }
}


@Composable
private fun categoryLabel(category: ExerciseCategory): String = when (category) {
    ExerciseCategory.POWER -> stringResource(R.string.cat_power)
    ExerciseCategory.SINGLE -> stringResource(R.string.cat_single)
    ExerciseCategory.SPEED -> stringResource(R.string.cat_speed)
    ExerciseCategory.OPEN -> stringResource(R.string.cat_open)
    ExerciseCategory.RHYTHM -> stringResource(R.string.cat_rhythm)
    ExerciseCategory.CUSTOM -> stringResource(R.string.cat_custom)
    ExerciseCategory.ALL -> stringResource(R.string.cat_all)
}

@Composable
private fun GeneratorPreview(
    exercise: Exercise,
    isOffline: Boolean,
    onSaveAndPractice: () -> Unit,
    onRegenerate: () -> Unit,
    onCancel: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val colors = GuitarTheme.colors

    var playBeat by remember(exercise.id) { mutableFloatStateOf(0f) }
    LaunchedEffect(exercise.id) {
        val total = exercise.totalBeats.coerceAtLeast(1f)
        val beatsPerSecond = (exercise.startBpm.coerceAtLeast(20) / 60f)
        while (true) {
            delay(50)
            playBeat += beatsPerSecond * 0.05f
            if (playBeat > total + 1f) playBeat = 0f
        }
    }
    val noteStates = remember(exercise, playBeat) {
        exercise.notes.mapIndexed { index, note ->
            val state = when {
                kotlin.math.abs(note.beat - playBeat) < 0.26f -> NoteVisualState.ACTIVE
                note.beat < playBeat - 0.26f -> NoteVisualState.HIT
                else -> NoteVisualState.UPCOMING
            }
            index to state
        }.toMap()
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = exercise.title,
            style = MaterialTheme.typography.titleLarge,
            color = scheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (exercise.coachNote.isNotBlank()) {
            Text(
                text = exercise.coachNote,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.aiGradient[1]
            )
        }
        if (exercise.description.isNotBlank()) {
            Text(
                text = exercise.description,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(
                    R.string.gen_meta,
                    exercise.startBpm,
                    exercise.targetBpm,
                    exercise.difficulty
                ),
                style = tabularStyle(MaterialTheme.typography.labelMedium),
                color = scheme.onSurfaceVariant
            )
            Text(
                text = if (isOffline) stringResource(R.string.gen_badge_offline) else stringResource(R.string.ai_badge),
                style = tabularStyle(MaterialTheme.typography.labelMedium),
                color = colors.aiGradient[1]
            )
        }
        TabStripCanvas(
            notes = exercise.notes,
            currentBeat = playBeat,
            noteStates = noteStates,
            modifier = Modifier.fillMaxWidth()
        )
        TonalPillButton(
            text = stringResource(R.string.gen_save_and_practice),
            onClick = onSaveAndPractice,
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TonalPillButton(
                text = stringResource(R.string.gen_again),
                onClick = onRegenerate,
                visual = PillVisual.SECONDARY,
                modifier = Modifier.weight(1f)
            )
            TonalPillButton(
                text = stringResource(R.string.action_cancel),
                onClick = onCancel,
                visual = PillVisual.DESTRUCTIVE,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/**
 * Blød shimmer/skeleton mens AI'en genererer: frostede blokke med
 * vandrende lysstribe (diagonal gradient) — ingen blur, kun alpha/offset.
 */
@Composable
private fun GeneratingSkeleton(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val transition = rememberInfiniteTransition(label = "gen_shimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_sweep"
    )
    val sweep = with(density) { (progress * 560f - 120f).dp.toPx() }
    val base = scheme.surfaceContainerHigh.copy(alpha = 0.75f)
    val shimmerBrush = Brush.linearGradient(
        colors = listOf(
            Color.Transparent,
            Color.White.copy(alpha = if (GuitarTheme.colors.isDark) 0.14f else 0.45f),
            Color.Transparent
        ),
        start = Offset(sweep, 0f),
        end = Offset(sweep + with(density) { 180.dp.toPx() }, 0f)
    )
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.55f)
                .height(22.dp)
                .clip(GuitarShapes.Pill)
                .background(base)
                .background(shimmerBrush)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(172.dp)
                .clip(GuitarShapes.Card)
                .background(base)
                .background(shimmerBrush)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(GuitarShapes.Pill)
                    .background(base)
                    .background(shimmerBrush)
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(GuitarShapes.Pill)
                    .background(base)
                    .background(shimmerBrush)
            )
        }
    }
}
