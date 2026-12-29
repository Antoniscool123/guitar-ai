package com.aiguitarcoach.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aiguitarcoach.R
import com.aiguitarcoach.ai.PromptBuilder
import com.aiguitarcoach.data.CoachLanguage
import com.aiguitarcoach.ui.components.AiGlowCard
import com.aiguitarcoach.ui.components.PillVisual
import com.aiguitarcoach.ui.components.StatusKind
import com.aiguitarcoach.ui.components.StatusPill
import com.aiguitarcoach.ui.components.TonalPillButton
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme
import com.aiguitarcoach.ui.theme.ThemeMode
import com.aiguitarcoach.ui.theme.tabularStyle
import java.util.Locale

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    val spacing = GuitarTheme.spacing
    val scheme = MaterialTheme.colorScheme
    val colors = GuitarTheme.colors
    val settings = state.settings

    val openDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importGguf(uri)
    }

    DisposableEffect(Unit) {
        viewModel.startLevelMeter()
        onDispose { viewModel.stopLevelMeter() }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(scheme.background)
            .verticalScroll(rememberScrollState())
            .padding(bottom = spacing.listBottomClearance)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(spacing.topBarHeight)
                .padding(horizontal = spacing.screenHorizontal),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = scheme.onSurface)
            }
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.titleLarge,
                color = scheme.onSurface,
                maxLines = 1
            )
        }

        Column(
            modifier = Modifier.padding(horizontal = spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionGap)
        ) {
            // 1) LOKAL AI-MODEL
            SectionTitle(stringResource(R.string.settings_ai_model))
            val modelActive = state.loadedModelName != null || state.isDownloading
            AiGlowCard(isGlowing = modelActive, modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    state.deviceInfo?.let { info ->
                        Text(
                            text = "${stringResource(R.string.settings_ram)}: ${formatGb(info.availableRamGb)} GB " +
                                "(${formatGb(info.totalRamGb)} GB) · ${stringResource(R.string.settings_storage)}: ${formatGb(info.freeStorageGb)} GB",
                            style = tabularStyle(MaterialTheme.typography.bodyMedium),
                            color = scheme.onSurface
                        )
                    }
                    Text(
                        text = "${stringResource(R.string.settings_recommended)}: ${state.recommendedTier}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                    StatusPill(
                        text = when {
                            state.loadedModelName != null -> "${stringResource(R.string.settings_loaded)} · ${state.loadedModelName}"
                            state.isDownloading -> stringResource(R.string.settings_downloading)
                            else -> stringResource(R.string.settings_none)
                        },
                        status = if (state.loadedModelName != null || state.isDownloading) StatusKind.HIT else StatusKind.NEUTRAL
                    )
                    TonalPillButton(
                        text = stringResource(R.string.settings_import_gguf),
                        onClick = { openDocumentLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    // Indlæste modeller
                    state.models.forEach { model ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = GuitarShapes.MetricTile,
                            color = scheme.surfaceContainerHigh,
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(model.name, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "${formatGb(model.sizeMb / 1024.0)} GB" + if (model.isGguf) "" else " · ugyldig .gguf",
                                        style = tabularStyle(MaterialTheme.typography.bodySmall),
                                        color = scheme.onSurfaceVariant
                                    )
                                }
                                if (settings.modelPath == model.path) {
                                    TonalPillButton(
                                        text = stringResource(R.string.settings_remove),
                                        onClick = { viewModel.removeModel(model.path) },
                                        visual = PillVisual.DESTRUCTIVE
                                    )
                                } else if (model.isGguf) {
                                    TonalPillButton(
                                        text = stringResource(R.string.settings_load),
                                        onClick = { viewModel.loadSelectedModel(model.path) }
                                    )
                                }
                            }
                        }
                    }

                    // URL-download (sammenfoldelig)
                    Text(
                        text = stringResource(R.string.settings_download_url),
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.primary,
                        modifier = Modifier
                            .clip(GuitarShapes.Pill)
                            .clickable { viewModel.toggleUrlSection() }
                            .padding(vertical = 12.dp, horizontal = 4.dp)
                    )
                    if (state.showUrlSection) {
                        OutlinedTextField(
                            value = state.downloadUrl,
                            onValueChange = viewModel::onDownloadUrlChange,
                            label = { Text(".gguf URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!state.isDownloading) {
                                TonalPillButton(
                                    text = if (state.downloadProgress > 0f) "Fortsæt" else stringResource(R.string.settings_downloading),
                                    onClick = {
                                        if (state.downloadProgress > 0f) viewModel.resumeDownload() else viewModel.startDownload()
                                    }
                                )
                            } else if (state.downloadPaused) {
                                TonalPillButton(text = "Fortsæt", onClick = { viewModel.resumeDownload() })
                            } else {
                                TonalPillButton(text = stringResource(R.string.settings_pause), onClick = { viewModel.pauseDownload() })
                            }
                            if (state.isDownloading || state.downloadProgress > 0f) {
                                TonalPillButton(
                                    text = stringResource(R.string.settings_cancel),
                                    onClick = { viewModel.cancelDownload() },
                                    visual = PillVisual.DESTRUCTIVE
                                )
                            }
                        }
                        if (state.isDownloading || state.downloadProgress > 0f) {
                            val pct = (state.downloadProgress * 100).toInt()
                            Text(
                                text = "$pct% · ${formatMb(state.downloadBytes)} / ${formatMb(state.downloadTotal)}",
                                style = tabularStyle(MaterialTheme.typography.labelMedium),
                                color = scheme.onSurfaceVariant
                            )
                            LinearProgressIndicator(
                                progress = { state.downloadProgress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(GuitarShapes.Pill),
                                color = colors.aiGradient[1],
                                trackColor = scheme.surfaceContainerHigh
                            )
                        }
                        state.downloadError?.let { error ->
                            Text(error, style = MaterialTheme.typography.bodySmall, color = colors.statusMiss)
                        }
                    }
                }
            }

            // 2) COACH & SPROG
            SectionTitle(stringResource(R.string.settings_coach_lang))
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SegmentChip(stringResource(R.string.settings_language_da), settings.coachLanguage == CoachLanguage.DANSK) {
                        viewModel.setCoachLanguage(CoachLanguage.DANSK)
                    }
                    SegmentChip(stringResource(R.string.settings_language_en), settings.coachLanguage == CoachLanguage.ENGLISH) {
                        viewModel.setCoachLanguage(CoachLanguage.ENGLISH)
                    }
                }
                ToggleRow(stringResource(R.string.settings_debug), settings.showDebugStats) { viewModel.setShowDebug(it) }
            }

            // 3) LYD & MIKROFON
            SectionTitle(stringResource(R.string.settings_audio))
            SettingsCard {
                SliderRow(
                    label = stringResource(R.string.settings_noise_gate),
                    valueText = "${settings.noiseGateDb.toInt()} dB",
                    value = settings.noiseGateDb,
                    range = -60f..-20f,
                    onChange = { viewModel.setNoiseGate(it) }
                )
                // Live dB-meter
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Live: ${state.levelDb.toInt()} dB",
                        style = tabularStyle(MaterialTheme.typography.labelMedium),
                        color = scheme.onSurfaceVariant
                    )
                    Box(
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(GuitarShapes.Pill).background(scheme.surfaceContainerHigh)
                    ) {
                        val fraction = ((state.levelDb + 60.0) / 60.0).coerceIn(0.0, 1.0).toFloat()
                        if (fraction > 0f) {
                            Box(modifier = Modifier.fillMaxWidth(fraction).height(8.dp).clip(GuitarShapes.Pill).background(colors.aiGradient[1]))
                        }
                    }
                }
                SliderRow(
                    label = stringResource(R.string.settings_sensitivity),
                    valueText = String.format(Locale("da", "DK"), "%.1f", settings.inputSensitivity).replace(".", ",") + "×",
                    value = settings.inputSensitivity,
                    range = 0.5f..2.0f,
                    onChange = { viewModel.setSensitivity(it) }
                )
                SliderRow(
                    label = stringResource(R.string.settings_latency),
                    valueText = "${settings.latencyCalibrationMs} ms",
                    value = settings.latencyCalibrationMs.toFloat(),
                    range = -100f..100f,
                    steps = 39,
                    onChange = { viewModel.setLatency(it.toInt()) }
                )
            }

            // 4) UDSEENDE & FEEDBACK
            SectionTitle(stringResource(R.string.settings_appearance))
            SettingsCard {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SegmentChip(stringResource(R.string.settings_theme_dark), settings.themeMode == ThemeMode.DARK) {
                        viewModel.setThemeMode(ThemeMode.DARK)
                    }
                    SegmentChip(stringResource(R.string.settings_theme_light), settings.themeMode == ThemeMode.LIGHT) {
                        viewModel.setThemeMode(ThemeMode.LIGHT)
                    }
                    SegmentChip(stringResource(R.string.settings_theme_system), settings.themeMode == ThemeMode.SYSTEM) {
                        viewModel.setThemeMode(ThemeMode.SYSTEM)
                    }
                }
                ToggleRow(stringResource(R.string.settings_haptic), settings.hapticsEnabled) { viewModel.setHaptics(it) }
            }

            // 5) AVANCERET (LLM)
            SectionTitle(stringResource(R.string.settings_advanced))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = GuitarShapes.Card,
                color = scheme.surfaceContainer,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                border = BorderStroke(1.dp, scheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(spacing.cardPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = if (state.advancedExpanded) "Skjul avanceret" else "Vis avanceret",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.primary,
                        modifier = Modifier
                            .clip(GuitarShapes.Pill)
                            .clickable { viewModel.toggleAdvanced() }
                            .padding(vertical = 10.dp)
                    )
                    if (state.advancedExpanded) {
                        Text(stringResource(R.string.settings_cpu_threads), style = MaterialTheme.typography.labelLarge, color = scheme.onSurface)
                        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                SegmentChip(stringResource(R.string.settings_auto), settings.cpuThreads == 0) { viewModel.setCpuThreads(0) }
                            }
                            items((1..8).toList()) { threads ->
                                SegmentChip("$threads", settings.cpuThreads == threads) { viewModel.setCpuThreads(threads) }
                            }
                        }
                        Text(stringResource(R.string.settings_context), style = MaterialTheme.typography.labelLarge, color = scheme.onSurface)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1024, 2048, 4096).forEach { size ->
                                SegmentChip("$size", settings.contextSize == size) { viewModel.setContextSize(size) }
                            }
                        }
                        SliderRow(
                            label = stringResource(R.string.settings_temperature),
                            valueText = String.format(Locale("da", "DK"), "%.1f", settings.temperature).replace(".", ","),
                            value = settings.temperature,
                            range = 0.1f..1.2f,
                            onChange = { viewModel.setTemperature(it) }
                        )
                        Text(stringResource(R.string.settings_max_tokens), style = MaterialTheme.typography.labelLarge, color = scheme.onSurface)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(128, 256, 512).forEach { tokens ->
                                SegmentChip("$tokens", settings.maxTokens == tokens) { viewModel.setMaxTokens(tokens) }
                            }
                        }
                        Text(stringResource(R.string.settings_system_prompt), style = MaterialTheme.typography.labelLarge, color = scheme.onSurface)
                        Surface(
                            shape = GuitarShapes.CodeBlock,
                            color = scheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = PromptBuilder.systemPrompt(settings.coachLanguage),
                                style = com.aiguitarcoach.ui.theme.MonospaceTabTextStyle,
                                color = scheme.onSurface,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            }
        }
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
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = tabularStyle(MaterialTheme.typography.labelLarge),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val spacing = GuitarTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = GuitarShapes.Card,
        color = scheme.surfaceContainer,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, scheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardPadding),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) { content() }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    steps: Int = 0
) {
    val scheme = MaterialTheme.colorScheme
    val colors = GuitarTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(valueText, style = tabularStyle(MaterialTheme.typography.labelLarge), color = scheme.onSurfaceVariant)
        }
        Slider(
            value = value.coerceIn(range),
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = colors.aiGradient[1],
                activeTrackColor = colors.aiGradient[1],
                inactiveTrackColor = scheme.surfaceContainerHigh
            )
        )
    }
}

@Composable
private fun SegmentChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .height(38.dp)
            .clip(GuitarShapes.Pill)
            .background(if (selected) scheme.secondaryContainer else scheme.surfaceContainerHigh)
            .clickable { onClick() }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatGb(gb: Double): String =
    String.format(Locale("da", "DK"), "%.1f", gb).replace(".", ",")

private fun formatMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale("da", "DK"), "%.1f", mb).replace(".", ",") + " MB"
}
