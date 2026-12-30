package com.aiguitarcoach.ui.coach

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aiguitarcoach.R
import com.aiguitarcoach.data.ChatMessage
import com.aiguitarcoach.data.Exercise
import com.aiguitarcoach.ui.components.AiGlowCard
import com.aiguitarcoach.ui.components.AiSparkIcon
import com.aiguitarcoach.ui.components.FilterChipPill
import com.aiguitarcoach.ui.components.MarkdownText
import com.aiguitarcoach.ui.components.StatusKind
import com.aiguitarcoach.ui.components.StatusPill
import com.aiguitarcoach.ui.components.TonalPillButton
import com.aiguitarcoach.ui.components.glassPressScale
import com.aiguitarcoach.ui.components.glassSpecularBorder
import com.aiguitarcoach.ui.exercises.ExerciseGeneratorSheet
import com.aiguitarcoach.ui.exercises.ExerciseGeneratorViewModel
import com.aiguitarcoach.ui.navigation.rememberIsKeyboardOpen
import androidx.compose.foundation.shape.RoundedCornerShape
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme
import com.aiguitarcoach.ui.theme.tabularStyle

@Composable
fun CoachScreen(
    viewModel: CoachViewModel,
    generatorViewModel: ExerciseGeneratorViewModel,
    onOpenSettings: () -> Unit,
    onStartExercise: () -> Unit,
    onPracticeExercise: (Exercise) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    val spacing = GuitarTheme.spacing
    val scheme = MaterialTheme.colorScheme
    val keyboardOpen = rememberIsKeyboardOpen()

    val suggestions = listOf(
        stringResource(R.string.coach_suggestion_1),
        stringResource(R.string.coach_suggestion_2),
        stringResource(R.string.coach_suggestion_3),
        stringResource(R.string.coach_suggestion_4)
    )

    // "Lav en øvelse ..."-besked → åbn generator-sheetet med ønsket forudfyldt.
    LaunchedEffect(state.pendingExerciseWish) {
        val wish = state.pendingExerciseWish
        if (wish != null) {
            generatorViewModel.open(wish)
            viewModel.consumePendingExerciseWish()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Topbar (60dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(spacing.topBarHeight)
                    .padding(horizontal = spacing.screenHorizontal),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AiSparkIcon(size = 24.dp, isGlowing = state.isStreaming)
                Text(
                    text = stringResource(R.string.coach_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = scheme.onSurface,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.weight(1f))
                // Ægte tilstand, kort tekst der passer ved siden af titlen:
                // Online → "Online · Gemini"; ingen nøgle/fallback → "Offline · Basis".
                val modelLabel = state.modelName
                val pillText = if (modelLabel != null) {
                    // modelName er fx "Google Gemini · gemini-3.5-flash-lite" — vis kun det korte providernavn.
                    val shortProvider = modelLabel
                        .substringBefore(" · ")
                        .removePrefix("Google ")
                        .substringBefore(" ")
                    "${stringResource(R.string.coach_online)} · $shortProvider"
                } else {
                    stringResource(R.string.coach_offline_basis)
                }
                StatusPill(
                    text = pillText,
                    status = if (state.modelName != null) StatusKind.HIT else StatusKind.NEUTRAL,
                    onClick = onOpenSettings
                )
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.nav_settings), tint = scheme.onSurfaceVariant)
                }
            }

            // Indhold: velkomst eller chat
            if (state.messages.isEmpty() && !state.isStreaming) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = spacing.screenHorizontal),
                    verticalArrangement = Arrangement.Top
                ) {
                    Spacer(modifier = Modifier.height(24.dp))
                    Text(
                        text = stringResource(R.string.coach_welcome),
                        style = MaterialTheme.typography.headlineLarge,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.coach_welcome_sub),
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    AiGlowCard(isGlowing = state.modelName != null, modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = "Dagens 10-min pas",
                                style = MaterialTheme.typography.titleLarge,
                                color = scheme.onSurface
                            )
                            Text(
                                text = state.todaysExercise?.title ?: "Power Chord Fundament",
                                style = MaterialTheme.typography.bodyLarge,
                                color = scheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                                Column {
                                    Text(stringResource(R.string.metric_maal), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                                    Text(
                                        text = "${state.todaysTargetBpm} BPM",
                                        style = tabularStyle(MaterialTheme.typography.titleMedium),
                                        color = scheme.onSurface
                                    )
                                }
                                Column {
                                    Text(stringResource(R.string.metric_sidst), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                                    Text(
                                        text = state.todaysLastBpm?.let { "$it BPM" } ?: "—",
                                        style = tabularStyle(MaterialTheme.typography.titleMedium),
                                        color = scheme.onSurface
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TonalPillButton(text = stringResource(R.string.coach_start_exercise), onClick = onStartExercise)
                                Text(
                                    text = stringResource(R.string.coach_ask_advice),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = scheme.primary,
                                    modifier = Modifier
                                        .clip(GuitarShapes.Pill)
                                        .clickable { viewModel.sendSuggestion(suggestions[0]) }
                                        .padding(horizontal = 12.dp, vertical = 14.dp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AiSparkIcon(size = 16.dp)
                        Text(
                            text = stringResource(R.string.coach_privacy),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                val density = LocalDensity.current
                val systemNavBottom = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(
                        start = spacing.screenHorizontal,
                        end = spacing.screenHorizontal,
                        top = spacing.md,
                        bottom = spacing.coachBottomClearance + systemNavBottom
                    ),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(state.messages, key = { it.id }) { message ->
                        ChatBubble(message)
                    }
                    if (state.isStreaming) {
                        item(key = "streaming") {
                            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                AiSparkIcon(size = 22.dp, isGlowing = true)
                                Column(modifier = Modifier.weight(1f)) {
                                    if (state.streamingText.isEmpty()) {
                                        ThinkingDots()
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(20.dp))
                                                .background(
                                                    Brush.verticalGradient(
                                                        listOf(
                                                            scheme.surfaceContainer.copy(alpha = if (GuitarTheme.colors.isDark) 0.8f else 0.85f),
                                                            scheme.surfaceContainer.copy(alpha = if (GuitarTheme.colors.isDark) 0.58f else 0.65f)
                                                        )
                                                    )
                                                )
                                                .glassSpecularBorder(
                                                    20.dp,
                                                    Color.White.copy(alpha = if (GuitarTheme.colors.isDark) 0.28f else 0.5f),
                                                    scheme.outlineVariant.copy(alpha = 0.55f)
                                                )
                                                .padding(horizontal = 14.dp, vertical = 12.dp)
                                        ) {
                                            MarkdownText(text = state.streamingText)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Sticky dock over FloatingNavBar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(
                        start = spacing.screenHorizontal,
                        end = spacing.screenHorizontal,
                        bottom = if (keyboardOpen) spacing.md else spacing.floatingNavHeight + spacing.xl
                    ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(suggestions) { suggestion ->
                        FilterChipPill(
                            label = suggestion,
                            selected = false,
                            onClick = { viewModel.sendSuggestion(suggestion) }
                        )
                    }
                    item {
                        FilterChipPill(
                            label = stringResource(R.string.coach_make_exercise),
                            selected = false,
                            onClick = { generatorViewModel.open() }
                        )
                    }
                }
                if (state.attachLastSession && state.lastSession != null) {
                    StatusPill(
                        text = "Seneste session vedhæftet",
                        status = StatusKind.HIT,
                        onClick = { viewModel.toggleAttachLastSession() }
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(GuitarShapes.Composer)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    scheme.surfaceContainerHigh.copy(alpha = if (GuitarTheme.colors.isDark) 0.82f else 0.9f),
                                    scheme.surfaceContainerHigh.copy(alpha = if (GuitarTheme.colors.isDark) 0.62f else 0.72f)
                                )
                            )
                        )
                        .glassSpecularBorder(
                            28.dp,
                            Color.White.copy(alpha = if (GuitarTheme.colors.isDark) 0.26f else 0.5f),
                            scheme.outlineVariant.copy(alpha = 0.55f)
                        )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { viewModel.toggleAttachLastSession() }, modifier = Modifier.size(48.dp)) {
                            Icon(
                                Icons.Rounded.AttachFile,
                                contentDescription = stringResource(R.string.coach_attach_session),
                                tint = if (state.attachLastSession) scheme.onSurface else scheme.onSurfaceVariant
                            )
                        }
                        TextField(
                            value = state.input,
                            onValueChange = viewModel::onInputChange,
                            modifier = Modifier.weight(1f),
                            placeholder = {
                                Text(stringResource(R.string.coach_placeholder), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                disabledIndicatorColor = Color.Transparent
                            ),
                            maxLines = 4
                        )
                        val canSend = state.input.isNotBlank() || state.isStreaming
                        val sendSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .glassPressScale(sendSource, pressedScale = 0.9f)
                                .clip(CircleShape)
                                .background(if (canSend || state.isStreaming) scheme.primary else scheme.surfaceContainerHighest)
                                .clickable(interactionSource = sendSource, indication = null, enabled = canSend) {
                                    if (state.isStreaming) viewModel.stopStreaming() else viewModel.send()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (state.isStreaming) Icons.Rounded.Stop else Icons.Rounded.Send,
                                contentDescription = stringResource(if (state.isStreaming) R.string.action_stop else R.string.action_send),
                                tint = if (canSend || state.isStreaming) scheme.onPrimary else scheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                }
            }
        }

        // AI-øvelsesgenerator (bottom sheet) — gem & øv går direkte til Øv-skærmen.
        ExerciseGeneratorSheet(
            viewModel = generatorViewModel,
            onSaveAndPractice = { exercise -> onPracticeExercise(exercise) },
            onOpenSettings = onOpenSettings
        )
    }
}

@Composable
private fun ChatBubble(message: ChatMessage) {
    val scheme = MaterialTheme.colorScheme
    val extended = GuitarTheme.colors
    var entered by remember(message.id) { mutableStateOf(false) }
    LaunchedEffect(message.id) { entered = true }
    AnimatedVisibility(
        visible = entered,
        enter = fadeIn(animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)) +
            slideInVertically(
                animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                initialOffsetY = { it / 3 }
            )
    ) {
        if (message.isUser) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box(
                    modifier = Modifier
                        .widthIn(max = 320.dp)
                        .clip(GuitarShapes.UserBubble)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    scheme.primaryContainer.copy(alpha = 0.92f),
                                    scheme.primaryContainer.copy(alpha = 0.72f)
                                )
                            )
                        )
                        .glassSpecularBorder(
                            22.dp,
                            Color.White.copy(alpha = if (extended.isDark) 0.3f else 0.5f),
                            scheme.outlineVariant.copy(alpha = 0.45f)
                        )
                ) {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurface,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }
            }
        } else {
            Column {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AiSparkIcon(size = 22.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        scheme.surfaceContainer.copy(alpha = if (extended.isDark) 0.8f else 0.85f),
                                        scheme.surfaceContainer.copy(alpha = if (extended.isDark) 0.58f else 0.65f)
                                    )
                                )
                            )
                            .glassSpecularBorder(
                                20.dp,
                                Color.White.copy(alpha = if (extended.isDark) 0.28f else 0.5f),
                                scheme.outlineVariant.copy(alpha = 0.55f)
                            )
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        MarkdownText(text = message.content)
                    }
                }
                if (!message.debug.isNullOrBlank()) {
                    Text(
                        text = message.debug,
                        style = tabularStyle(MaterialTheme.typography.labelSmall),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 32.dp, top = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ThinkingDots() {
    val transition = rememberInfiniteTransition(label = "thinking_dots")
    val scheme = MaterialTheme.colorScheme
    val extended = GuitarTheme.colors
    Row(
        modifier = Modifier
            .clip(GuitarShapes.Pill)
            .background(
                Brush.verticalGradient(
                    listOf(
                        scheme.surfaceContainer.copy(alpha = if (extended.isDark) 0.8f else 0.85f),
                        scheme.surfaceContainer.copy(alpha = if (extended.isDark) 0.58f else 0.65f)
                    )
                )
            )
            .glassSpecularBorder(
                24.dp,
                Color.White.copy(alpha = if (extended.isDark) 0.28f else 0.5f),
                scheme.outlineVariant.copy(alpha = 0.55f)
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { index ->
            val pulse by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 700, delayMillis = index * 160, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "liquid_dot_$index"
            )
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .graphicsLayer {
                        scaleX = 0.7f + pulse * 0.5f
                        scaleY = 0.7f + pulse * 0.5f
                        alpha = 0.35f + pulse * 0.65f
                    }
                    .clip(CircleShape)
                    .background(if (index == 1) extended.aiGradient[0] else scheme.onSurfaceVariant)
            )
        }
    }
}
