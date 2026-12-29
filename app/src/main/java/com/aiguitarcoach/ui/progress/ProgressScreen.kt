package com.aiguitarcoach.ui.progress

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aiguitarcoach.R
import com.aiguitarcoach.data.Exercise
import com.aiguitarcoach.ui.components.PillVisual
import com.aiguitarcoach.ui.components.ProgressChartCanvas
import com.aiguitarcoach.ui.components.StatusKind
import com.aiguitarcoach.ui.components.StatusPill
import com.aiguitarcoach.ui.components.TonalPillButton
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme
import com.aiguitarcoach.ui.theme.tabularStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProgressScreen(
    viewModel: ProgressViewModel,
    onPracticeExercise: (Exercise) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    val spacing = GuitarTheme.spacing
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    var showResetConfirm by remember { mutableStateOf(false) }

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
                text = stringResource(R.string.progress_title),
                style = MaterialTheme.typography.titleLarge,
                color = scheme.onSurface,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onOpenSettings, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.nav_settings), tint = scheme.onSurfaceVariant)
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(
                start = spacing.screenHorizontal,
                end = spacing.screenHorizontal,
                top = spacing.sm,
                bottom = spacing.listBottomClearance
            ),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionGap)
        ) {
            // KPI-kort
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.cardGap)) {
                    KpiCard(
                        label = stringResource(R.string.progress_week_time),
                        value = "${state.weekMinutes} min",
                        modifier = Modifier.weight(1f)
                    )
                    KpiCard(
                        label = stringResource(R.string.progress_streak),
                        value = "${state.streakDays} dage",
                        modifier = Modifier.weight(1f)
                    )
                    KpiCard(
                        label = stringResource(R.string.progress_total),
                        value = "${state.totalSessions}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Øvelse-vælger + graf
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = state.exercises.firstOrNull { it.id == state.selectedExerciseId }?.title ?: "",
                        style = MaterialTheme.typography.titleMedium,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    // Vandret vælger af øvelser med historik
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.exercises) { exercise ->
                            com.aiguitarcoach.ui.components.FilterChipPill(
                                label = exercise.title,
                                selected = exercise.id == state.selectedExerciseId,
                                onClick = { viewModel.selectExercise(exercise.id) }
                            )
                        }
                    }
                    ProgressChartCanvas(values = state.chartValues)
                }
            }

            // Svage punkter
            if (state.weakPoints.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.progress_weak_points),
                        style = MaterialTheme.typography.titleLarge,
                        color = scheme.onSurface
                    )
                }
                items(state.weakPoints, key = { "${it.exerciseId}:${it.transition.fromString}-${it.transition.toFret}" }) { weak ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = GuitarShapes.Card,
                        color = scheme.surfaceContainer,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        border = BorderStroke(1.dp, scheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(spacing.cardPadding),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(weak.exerciseTitle, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = "Streng ${weak.transition.fromString} bånd ${weak.transition.fromFret} → streng ${weak.transition.toString} bånd ${weak.transition.toFret} · ${weak.totalMisses}×",
                                    style = tabularStyle(MaterialTheme.typography.bodySmall),
                                    color = scheme.onSurfaceVariant
                                )
                            }
                            val exercise = state.exercises.firstOrNull { it.id == weak.exerciseId }
                            if (exercise != null) {
                                TonalPillButton(
                                    text = stringResource(R.string.progress_practice_now),
                                    onClick = { onPracticeExercise(exercise) }
                                )
                            }
                        }
                    }
                }
            }

            // Seneste sessioner
            item {
                Text(
                    text = stringResource(R.string.progress_recent),
                    style = MaterialTheme.typography.titleLarge,
                    color = scheme.onSurface
                )
            }
            if (state.sessions.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.progress_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
            items(state.sessions, key = { it.id }) { session ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = GuitarShapes.Card,
                    color = scheme.surfaceContainer,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    border = BorderStroke(1.dp, scheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier.padding(spacing.cardPadding),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(session.exerciseTitle, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val date = SimpleDateFormat("d. MMM HH:mm", Locale("da", "DK")).format(Date(session.timestamp))
                            Text(
                                text = "$date · ${session.achievedBpm}/${session.targetBpm} BPM · ${session.accuracyPct.toInt()}%",
                                style = tabularStyle(MaterialTheme.typography.bodySmall),
                                color = scheme.onSurfaceVariant
                            )
                        }
                        if (session.isNewRecord) {
                            StatusPill(text = stringResource(R.string.practice_new_record), status = StatusKind.HIT)
                        }
                    }
                }
            }

            // Bundhandlinger
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TonalPillButton(
                        text = stringResource(R.string.progress_import),
                        onClick = { viewModel.setShowImport(true) },
                        visual = PillVisual.SECONDARY,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TonalPillButton(
                        text = stringResource(R.string.progress_export),
                        onClick = { viewModel.buildExport() },
                        visual = PillVisual.SECONDARY,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TonalPillButton(
                        text = stringResource(R.string.progress_reset),
                        onClick = { showResetConfirm = true },
                        visual = PillVisual.DESTRUCTIVE,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    if (state.showImportSheet) {
        ImportTabSheet(
            onDismiss = { viewModel.setShowImport(false) },
            onImportTab = { text, title -> viewModel.importTabText(text, title) },
            onImportJson = { text -> viewModel.importJsonText(text) }
        )
    }

    state.exportJson?.let { json ->
        AlertDialog(
            onDismissRequest = { viewModel.clearExport() },
            title = { Text(stringResource(R.string.progress_export)) },
            text = {
                Text(
                    text = json.take(4000),
                    style = com.aiguitarcoach.ui.theme.MonospaceTabTextStyle,
                    maxLines = 20,
                    overflow = TextOverflow.Ellipsis
                )
            },
            confirmButton = {
                TonalPillButton(
                    text = "Del",
                    onClick = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_TEXT, json)
                        }
                        context.startActivity(Intent.createChooser(intent, "Eksportér øvelser"))
                        viewModel.clearExport()
                    }
                )
            },
            dismissButton = {
                TonalPillButton(
                    text = stringResource(R.string.action_close),
                    onClick = { viewModel.clearExport() },
                    visual = PillVisual.SECONDARY
                )
            }
        )
    }

    state.statusMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { viewModel.clearStatus() },
            text = { Text(message) },
            confirmButton = {
                TonalPillButton(text = stringResource(R.string.action_ok), onClick = { viewModel.clearStatus() })
            }
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text(stringResource(R.string.progress_reset)) },
            text = { Text(stringResource(R.string.progress_reset_confirm)) },
            confirmButton = {
                TonalPillButton(
                    text = stringResource(R.string.progress_reset),
                    onClick = {
                        viewModel.resetHistory()
                        showResetConfirm = false
                    },
                    visual = PillVisual.DESTRUCTIVE
                )
            },
            dismissButton = {
                TonalPillButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = { showResetConfirm = false },
                    visual = PillVisual.SECONDARY
                )
            }
        )
    }
}

@Composable
private fun KpiCard(label: String, value: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = GuitarShapes.Card,
        color = scheme.surfaceContainer,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, scheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = tabularStyle(MaterialTheme.typography.headlineSmall), color = scheme.onSurface, maxLines = 1)
        }
    }
}
