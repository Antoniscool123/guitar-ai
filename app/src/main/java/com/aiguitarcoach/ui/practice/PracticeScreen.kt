package com.aiguitarcoach.ui.practice

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner as ComposeLifecycleOwner
import com.aiguitarcoach.R
import com.aiguitarcoach.data.PracticeSession
import com.aiguitarcoach.data.TimingBias
import com.aiguitarcoach.di.AppContainer
import com.aiguitarcoach.ui.components.AiSparkIcon
import com.aiguitarcoach.ui.components.FretboardCanvas
import com.aiguitarcoach.ui.components.PermissionCard
import com.aiguitarcoach.ui.components.StatusKind
import com.aiguitarcoach.ui.components.StatusPill
import com.aiguitarcoach.ui.components.LiquidGlassCard
import com.aiguitarcoach.ui.components.TabStripCanvas
import com.aiguitarcoach.ui.components.TonalPillButton
import com.aiguitarcoach.ui.exercises.ExerciseGeneratorSheet
import com.aiguitarcoach.ui.exercises.ExerciseGeneratorViewModel
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme
import com.aiguitarcoach.ui.theme.tabularStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun PracticeScreen(
    viewModel: PracticeViewModel,
    generatorViewModel: ExerciseGeneratorViewModel,
    container: AppContainer,
    onGetCoaching: (PracticeSession) -> Unit,
    onOpenProgressImport: () -> Unit,
    modifier: Modifier = Modifier
) {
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
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        micGranted = granted
        viewModel.setMicGranted(granted)
    }

    LaunchedEffect(Unit) {
        viewModel.setMicGranted(micGranted)
    }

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

    Box(modifier = modifier.fillMaxSize()) {
        if (state.mode == PracticeMode.LIBRARY) {
            PracticeLibraryContent(
                exercises = state.exercises,
                records = state.records,
                selectedCategory = state.selectedCategory,
                onSelectCategory = viewModel::selectCategory,
                onExerciseClick = { exercise -> viewModel.startExercise(exercise) },
                onImportClick = onOpenProgressImport,
                isLoading = state.isLoading,
                customIds = state.customIds,
                onNewAiExercise = { generatorViewModel.open() },
                onDeleteCustom = viewModel::deleteCustomExercise
            )
        } else {
            val exercise = state.currentExercise
            if (exercise == null) {
                Text(
                    text = stringResource(R.string.progress_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(spacing.screenHorizontal)
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = spacing.listBottomClearance)
                ) {
                    // Top bar: Afslut + titel + tuning pill
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .height(spacing.topBarHeight)
                            .padding(horizontal = spacing.screenHorizontal),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(onClick = { viewModel.backToLibrary() }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.ArrowBack, contentDescription = stringResource(R.string.practice_exit), tint = scheme.onSurface)
                        }
                        Text(
                            text = exercise.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(text = exercise.tuning.label, status = StatusKind.NEUTRAL)
                    }

                    if (!micGranted) {
                        PermissionCard(
                            onRequestPermission = {
                                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            modifier = Modifier.padding(spacing.screenHorizontal)
                        )
                        Spacer(modifier = Modifier.height(spacing.md))
                    }

                    // 3-tile metric strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.screenHorizontal),
                        horizontalArrangement = Arrangement.spacedBy(spacing.cardGap)
                    ) {
                        MetricTile(
                            modifier = Modifier.weight(1f),
                            label = stringResource(R.string.metric_bpm),
                            value = "${state.bpm}",
                            onMinus = { viewModel.adjustBpm(-5) },
                            onPlus = { viewModel.adjustBpm(5) }
                        )
                        MetricTile(
                            modifier = Modifier.weight(1f),
                            label = stringResource(R.string.metric_accuracy),
                            value = "${state.accuracyPct.toInt()}%"
                        )
                        MetricTile(
                            modifier = Modifier.weight(1f),
                            label = stringResource(R.string.metric_timing),
                            value = timingText(state.avgTimingMs, state.timingBias),
                            subLabel = when (state.timingBias) {
                                TimingBias.EARLY -> stringResource(R.string.metric_early)
                                TimingBias.LATE -> stringResource(R.string.metric_late)
                                TimingBias.PRECISE -> stringResource(R.string.metric_precise)
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(spacing.md))

                    TabStripCanvas(
                        notes = exercise.notes,
                        currentBeat = state.currentBeat,
                        noteStates = state.noteStates,
                        modifier = Modifier.padding(horizontal = spacing.screenHorizontal)
                    )

                    Spacer(modifier = Modifier.height(spacing.md))

                    FretboardCanvas(
                        notes = exercise.notes,
                        activeIndex = state.activeNoteIndex,
                        nextIndex = state.activeNoteIndex + 1,
                        noteStates = state.noteStates,
                        modifier = Modifier.padding(horizontal = spacing.screenHorizontal)
                    )

                    Spacer(modifier = Modifier.height(spacing.md))

                    // Confidence pill
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.screenHorizontal),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        val pitchLabel = state.lastPitchLabel
                        if (state.levelDb > state.settings.noiseGateDb && pitchLabel != null) {
                            StatusPill(
                                text = stringResource(R.string.practice_hears, pitchLabel, state.lastConfidencePct),
                                status = if (state.lastConfidencePct >= 80) StatusKind.HIT else StatusKind.WARN
                            )
                        } else {
                            StatusPill(
                                text = stringResource(R.string.practice_low_signal),
                                status = StatusKind.WARN
                            )
                        }
                    }

                    state.suggestion?.let { suggestion ->
                        Text(
                            text = suggestion,
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = spacing.screenHorizontal, vertical = spacing.sm)
                        )
                    }

                    Spacer(modifier = Modifier.height(spacing.md))

                    // Kontrol-række
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.screenHorizontal),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column {
                            Text(stringResource(R.string.practice_auto_bpm), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                            Text(stringResource(R.string.practice_auto_bpm_hint), style = tabularStyle(MaterialTheme.typography.labelSmall), color = scheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = state.autoBpmEnabled,
                            onCheckedChange = viewModel::setAutoBpm,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(scheme.primary)
                                .clickable { viewModel.togglePlayPause() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (state.isPlaying) "Pause" else "Afspil",
                                tint = scheme.onPrimary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        Column(horizontalAlignment = Alignment.End) {
                            Text(stringResource(R.string.practice_loop), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                            Switch(
                                checked = state.loopWeakEnabled,
                                onCheckedChange = viewModel::setLoopWeak,
                                modifier = Modifier.size(48.dp)
                            )
                        }
                    }
                }
            }
        }

        // Post-session bundark
        state.completedSession?.let { session ->
            SessionCompleteSheet(
                session = session,
                onDismiss = { viewModel.dismissCompleted() },
                onGetCoaching = {
                    viewModel.dismissCompleted()
                    onGetCoaching(session)
                },
                onAgain = { viewModel.repeatExercise() }
            )
        }

        // AI-øvelsesgenerator (bottom sheet)
        ExerciseGeneratorSheet(
            viewModel = generatorViewModel,
            onSaveAndPractice = { exercise -> viewModel.startExercise(exercise) }
        )
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    subLabel: String? = null,
    onMinus: (() -> Unit)? = null,
    onPlus: (() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    LiquidGlassCard(
        modifier = modifier,
        shape = GuitarShapes.MetricTile,
        cornerRadius = 18.dp
    ) {
        Box(modifier = Modifier.padding(12.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (onMinus != null) {
                        Text(
                            text = "−",
                            style = MaterialTheme.typography.titleLarge,
                            color = scheme.onSurface,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable { onMinus() }
                                .padding(top = 2.dp),
                            maxLines = 1
                        )
                    }
                    Text(
                        text = value,
                        style = tabularStyle(MaterialTheme.typography.titleLarge),
                        color = scheme.onSurface,
                        maxLines = 1
                    )
                    if (onPlus != null) {
                        Text(
                            text = "+",
                            style = MaterialTheme.typography.titleLarge,
                            color = scheme.onSurface,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable { onPlus() }
                                .padding(top = 2.dp),
                            maxLines = 1
                        )
                    }
                }
                if (subLabel != null) {
                    Text(subLabel, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}

private fun timingText(avgMs: Double, bias: TimingBias): String {
    val signed = if (avgMs > 0) "+${avgMs.toInt()}" else "${avgMs.toInt()}"
    return "$signed ms"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionCompleteSheet(
    session: PracticeSession,
    onDismiss: () -> Unit,
    onGetCoaching: () -> Unit,
    onAgain: () -> Unit
) {
    val colors = GuitarTheme.colors
    val scheme = MaterialTheme.colorScheme
    val spacing = GuitarTheme.spacing

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = GuitarShapes.BottomSheet,
        containerColor = scheme.surfaceContainer.copy(alpha = 0.97f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.screenHorizontal, vertical = spacing.lg)
                .padding(bottom = spacing.listBottomClearance / 2),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.practice_completed),
                    style = MaterialTheme.typography.headlineSmall,
                    color = scheme.onSurface
                )
                if (session.isNewRecord) {
                    StatusPill(text = stringResource(R.string.practice_new_record), status = StatusKind.HIT)
                }
            }
            Text(
                text = session.exerciseTitle,
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // 2×2 stat-grid
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AnimatedStatTile(stringResource(R.string.stat_target_bpm), session.targetBpm.toFloat(), Modifier.weight(1f)) { "${it.toInt()}" }
                    AnimatedStatTile(stringResource(R.string.stat_achieved_bpm), session.achievedBpm.toFloat(), Modifier.weight(1f)) { "${it.toInt()}" }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AnimatedStatTile(stringResource(R.string.stat_accuracy), session.accuracyPct.toFloat(), Modifier.weight(1f)) { "${it.toInt()}%" }
                    StatTile(stringResource(R.string.stat_timing), timingText(session.avgTimingMs, session.timingBias), Modifier.weight(1f))
                }
            }

            session.weakTransitions.firstOrNull()?.let { weak ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.practice_weak), style = MaterialTheme.typography.labelLarge, color = scheme.onSurface)
                    Text(
                        text = "Streng ${weak.fromString} bånd ${weak.fromFret} → streng ${weak.toString} bånd ${weak.toFret} (${weak.misses}×)",
                        style = tabularStyle(MaterialTheme.typography.bodyMedium),
                        color = scheme.onSurfaceVariant
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AiSparkIcon(size = 22.dp)
                TonalPillButton(
                    text = stringResource(R.string.practice_get_coaching),
                    onClick = onGetCoaching,
                    modifier = Modifier.weight(1f)
                )
            }
            TonalPillButton(
                text = stringResource(R.string.practice_again),
                onClick = onAgain,
                visual = com.aiguitarcoach.ui.components.PillVisual.SECONDARY,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    LiquidGlassCard(
        modifier = modifier,
        shape = GuitarShapes.MetricTile,
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(14.dp)
    ) {
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1)
            Spacer(modifier = Modifier.height(4.dp))
            Text(value, style = tabularStyle(MaterialTheme.typography.headlineSmall), color = scheme.onSurface, maxLines = 1)
        }
    }
}

/** Resultat-flise med blødt optællende tal (fjeder mod målværdien ved visning). */
@Composable
private fun AnimatedStatTile(
    label: String,
    targetValue: Float,
    modifier: Modifier = Modifier,
    format: (Float) -> String
) {
    val animated = remember { Animatable(0f) }
    LaunchedEffect(targetValue) {
        animated.animateTo(
            targetValue = targetValue,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessLow
            )
        )
    }
    StatTile(label = label, value = format(animated.value), modifier = modifier)
}
