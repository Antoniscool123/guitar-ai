package com.aiguitarcoach.ui.practice

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aiguitarcoach.R
import com.aiguitarcoach.data.Exercise
import com.aiguitarcoach.data.ExerciseCategory
import com.aiguitarcoach.data.ExerciseRecord
import com.aiguitarcoach.ui.components.AiSparkButton
import com.aiguitarcoach.ui.components.FilterChipPill
import com.aiguitarcoach.ui.components.PillVisual
import com.aiguitarcoach.ui.components.TonalPillButton
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme
import com.aiguitarcoach.ui.theme.tabularStyle

@Composable
fun PracticeLibraryContent(
    exercises: List<Exercise>,
    records: Map<String, ExerciseRecord>,
    selectedCategory: ExerciseCategory,
    onSelectCategory: (ExerciseCategory) -> Unit,
    onExerciseClick: (Exercise) -> Unit,
    onImportClick: () -> Unit,
    isLoading: Boolean,
    customIds: Set<String> = emptySet(),
    onNewAiExercise: () -> Unit = {},
    onDeleteCustom: (Exercise) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val spacing = GuitarTheme.spacing
    val scheme = MaterialTheme.colorScheme

    val filtered = when (selectedCategory) {
        ExerciseCategory.ALL -> exercises
        // "Egne" viser alle brugerens gemte øvelser (AI + importerede).
        ExerciseCategory.CUSTOM -> exercises.filter { it.id in customIds }
        else -> exercises.filter { it.category == selectedCategory }
    }
    var pendingDelete by remember { mutableStateOf<Exercise?>(null) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(spacing.topBarHeight)
                .padding(horizontal = spacing.screenHorizontal),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.practice_title),
                style = MaterialTheme.typography.titleLarge,
                color = scheme.onSurface,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            AiSparkButton(
                text = stringResource(R.string.practice_new_ai),
                onClick = onNewAiExercise
            )
            Spacer(modifier = Modifier.width(8.dp))
            TonalPillButton(
                text = stringResource(R.string.practice_import),
                onClick = onImportClick,
                visual = PillVisual.SECONDARY
            )
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = spacing.screenHorizontal),
            modifier = Modifier.padding(vertical = spacing.sm)
        ) {
            items(ExerciseCategory.entries.toList()) { category ->
                val label = when (category) {
                    ExerciseCategory.ALL -> stringResource(R.string.cat_all)
                    ExerciseCategory.POWER -> stringResource(R.string.cat_power)
                    ExerciseCategory.SINGLE -> stringResource(R.string.cat_single)
                    ExerciseCategory.SPEED -> stringResource(R.string.cat_speed)
                    ExerciseCategory.OPEN -> stringResource(R.string.cat_open)
                    ExerciseCategory.RHYTHM -> stringResource(R.string.cat_rhythm)
                    ExerciseCategory.CUSTOM -> stringResource(R.string.cat_custom)
                }
                FilterChipPill(
                    label = label,
                    selected = category == selectedCategory,
                    onClick = { onSelectCategory(category) }
                )
            }
        }

        pendingDelete?.let { exercise ->
            AlertDialog(
                onDismissRequest = { pendingDelete = null },
                title = { Text(stringResource(R.string.ai_delete_title)) },
                text = { Text(stringResource(R.string.ai_delete_msg, exercise.title)) },
                confirmButton = {
                    TonalPillButton(
                        text = stringResource(R.string.ai_delete),
                        onClick = {
                            onDeleteCustom(exercise)
                            pendingDelete = null
                        },
                        visual = com.aiguitarcoach.ui.components.PillVisual.DESTRUCTIVE
                    )
                },
                dismissButton = {
                    TonalPillButton(
                        text = stringResource(R.string.action_cancel),
                        onClick = { pendingDelete = null }
                    )
                }
            )
        }

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = scheme.onSurfaceVariant)
            }
        } else {
            val density = LocalDensity.current
            val systemNavBottom = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
            LazyColumn(
                contentPadding = PaddingValues(
                    start = spacing.screenHorizontal,
                    end = spacing.screenHorizontal,
                    top = spacing.sm,
                    bottom = spacing.listBottomClearance + systemNavBottom
                ),
                verticalArrangement = Arrangement.spacedBy(spacing.cardGap)
            ) {
                items(filtered, key = { it.id }) { exercise ->
                    val isCustom = exercise.id in customIds
                    ExerciseCard(
                        exercise = exercise,
                        record = records[exercise.id],
                        isCustom = isCustom,
                        onClick = { onExerciseClick(exercise) },
                        onDelete = if (isCustom) { { pendingDelete = exercise } } else null
                    )
                }
                if (filtered.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.progress_empty),
                            style = MaterialTheme.typography.bodyLarge,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 32.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExerciseCard(
    exercise: Exercise,
    record: ExerciseRecord?,
    isCustom: Boolean = false,
    onClick: () -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val colors = GuitarTheme.colors
    val scheme = MaterialTheme.colorScheme
    val spacing = GuitarTheme.spacing

    Surface(
        modifier = Modifier.fillMaxWidth().clickable { onClick() },
        shape = GuitarShapes.Card,
        color = scheme.surfaceContainer,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, scheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = exercise.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                if (isCustom) {
                    Surface(
                        shape = GuitarShapes.Pill,
                        color = colors.aiGradient[1].copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, colors.aiGradient[1])
                    ) {
                        Text(
                            text = stringResource(R.string.ai_badge),
                            style = tabularStyle(MaterialTheme.typography.labelSmall),
                            color = colors.aiGradient[1],
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }
                DifficultyDots(difficulty = exercise.difficulty)
            }
            Text(
                text = exercise.description,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "${exercise.startBpm}–${exercise.targetBpm} BPM",
                    style = tabularStyle(MaterialTheme.typography.labelMedium),
                    color = scheme.onSurfaceVariant
                )
                record?.let { rec ->
                    Text(
                        text = "${stringResource(R.string.practice_personal_best)}: ${rec.maxCleanBpm} BPM",
                        style = tabularStyle(MaterialTheme.typography.labelMedium),
                        color = colors.statusHit
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                if (onDelete != null) {
                    IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = stringResource(R.string.ai_delete),
                            tint = colors.statusMiss,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.FileUpload,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            // Progress bar: achieved / target
            val progress = if (exercise.targetBpm > 0) {
                ((record?.maxCleanBpm ?: 0).toFloat() / exercise.targetBpm.toFloat()).coerceIn(0f, 1f)
            } else 0f
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(GuitarShapes.Pill)
                    .background(scheme.surfaceContainerHigh)
                    .border(BorderStroke(1.dp, scheme.outlineVariant), GuitarShapes.Pill)
            ) {
                if (progress > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .height(6.dp)
                            .clip(GuitarShapes.Pill)
                            .background(colors.aiGradient[1])
                    )
                }
            }
        }
    }
}

@Composable
private fun DifficultyDots(difficulty: Int) {
    val colors = GuitarTheme.colors
    val scheme = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(5) { index ->
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(GuitarShapes.Pill)
                    .background(if (index < difficulty) colors.aiGradient[1] else scheme.surfaceContainerHighest)
            )
        }
    }
}
