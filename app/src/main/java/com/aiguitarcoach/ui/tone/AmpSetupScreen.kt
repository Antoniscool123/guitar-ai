package com.aiguitarcoach.ui.tone

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aiguitarcoach.data.AmpKnobSetting
import com.aiguitarcoach.data.GearProfile
import com.aiguitarcoach.data.PedalSetting
import com.aiguitarcoach.data.TonePreset
import com.aiguitarcoach.ui.components.AiSparkButton
import com.aiguitarcoach.ui.components.FilterChipPill
import com.aiguitarcoach.ui.components.LiquidGlassCard
import com.aiguitarcoach.ui.components.TonalPillButton
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme
import com.aiguitarcoach.ui.theme.tabularStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Amp & Tone: brugerens gear-profil (guitar, pickupper, forstærker, pedalkæde),
 * AI-genererede tone-presets baseret på sang/vibe og brugerens gear, samt
 * gemme/liste/slet af presets. Fane-opdeling: Mit Gear | AI Preset | Gemte.
 */
@Composable
fun AmpSetupScreen(
    viewModel: AmpToneViewModel,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 124.dp)
    ) {
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Amp & Tone",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onOpenSettings) {
                Icon(
                    Icons.Rounded.Settings,
                    contentDescription = "Indstillinger",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        SegmentedTabs(
            selected = state.tab,
            onSelect = viewModel::selectTab,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Spacer(modifier = Modifier.height(16.dp))
        when (state.tab) {
            AmpTab.GEAR -> GearTab(
                gear = state.gear,
                savedMessage = state.gearSavedMessage,
                viewModel = viewModel,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            AmpTab.AI -> AiPresetTab(
                state = state,
                viewModel = viewModel,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            AmpTab.SAVED -> SavedPresetsTab(
                presets = state.presets,
                onSelect = viewModel::selectPreset,
                onDeleteRequest = viewModel::requestDeletePreset,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }
        Spacer(modifier = Modifier.height(32.dp))
    }

    // Bekræftelse før sletning af et gemt preset.
    state.pendingDeletePreset?.let { preset ->
        AlertDialog(
            onDismissRequest = { viewModel.cancelDeletePreset() },
            title = { Text("Slet preset?") },
            text = {
                Text("\"${preset.title}\" slettes permanent. Det kan ikke fortrydes.")
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmDeletePreset() }) {
                    Text("Slet")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelDeletePreset() }) {
                    Text("Annuller")
                }
            }
        )
    }
}

@Composable
private fun SegmentedTabs(
    selected: AmpTab,
    onSelect: (AmpTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(GuitarShapes.Pill)
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.65f))
            .border(BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)), GuitarShapes.Pill)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        AmpTab.entries.forEach { tab ->
            val label = when (tab) {
                AmpTab.GEAR -> "Mit Gear"
                AmpTab.AI -> "AI Preset"
                AmpTab.SAVED -> "Gemte"
            }
            val isSelected = selected == tab
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(GuitarShapes.Pill)
                    .background(
                        if (isSelected) scheme.surfaceContainerHighest else Color.Transparent
                    )
                    .clickable { onSelect(tab) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) scheme.onSurface else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun GearTab(
    gear: GearProfile,
    savedMessage: String?,
    viewModel: AmpToneViewModel,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionLabel("Guitar & forstærker")
        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GearField(
                    label = "Guitar",
                    value = gear.guitarName,
                    placeholder = "Fx Fender Player Stratocaster",
                    onValueChange = { v -> viewModel.updateGear { it.copy(guitarName = v) } }
                )
                GearField(
                    label = "Pickupper",
                    value = gear.pickups,
                    placeholder = "Fx HSS — 2x humbucker, 1x single-coil",
                    onValueChange = { v -> viewModel.updateGear { it.copy(pickups = v) } }
                )
                GearField(
                    label = "Forstærker",
                    value = gear.ampName,
                    placeholder = "Fx Fender Blues Junior / Boss Katana 50",
                    onValueChange = { v -> viewModel.updateGear { it.copy(ampName = v) } }
                )
                GearField(
                    label = "Kanaler (kommasepareret)",
                    value = gear.ampChannels,
                    placeholder = "Clean, Crunch, Lead",
                    onValueChange = { v -> viewModel.updateGear { it.copy(ampChannels = v) } }
                )
            }
        }

        SectionLabel("Amplifier-knapper (0–10)")
        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                gear.ampKnobs.forEach { knob ->
                    AmpKnobRow(
                        knob = knob,
                        onValueChange = { v -> viewModel.updateKnob(knob.label, v) }
                    )
                }
                Text(
                    text = "Knappernes standardværdier bruges til offline-presets og til at udfylde huller i AI-svar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }

        SectionLabel("Pedalkæde")
        if (gear.pedals.isEmpty()) {
            LiquidGlassCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(16.dp)
            ) {
                Text(
                    text = "Ingen pedaler endnu. Tilføj dine pedaler, så AI-presets kun bruger dem, du ejer.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant
                )
            }
        } else {
            gear.pedals.forEachIndexed { index, pedal ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${index + 1}",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.width(20.dp),
                        textAlign = TextAlign.Center
                    )
                    LiquidGlassCard(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Column {
                            Text(
                                text = listOf(pedal.name, pedal.type)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" · "),
                                style = MaterialTheme.typography.titleSmall,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (pedal.knobs.isNotEmpty()) {
                                Text(
                                    text = "Knapper: ${pedal.knobs.joinToString(", ")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    IconButton(onClick = { viewModel.removePedal(pedal.id) }) {
                        Icon(
                            Icons.Rounded.Delete,
                            contentDescription = "Fjern pedal",
                            tint = scheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        AddPedalForm(viewModel)

        Spacer(modifier = Modifier.height(4.dp))
        AiSparkButton(
            text = "Gem udstyr",
            onClick = { viewModel.saveGear() },
            modifier = Modifier.fillMaxWidth()
        )
        if (savedMessage != null) {
            Row(
                modifier = Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = savedMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.primary
                )
            }
        }
        Text(
            text = "Ændringer gemmes automatisk lokalt på telefonen.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

@Composable
private fun AddPedalForm(viewModel: AmpToneViewModel) {
    val scheme = MaterialTheme.colorScheme
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("Overdrive") }
    var knobsText by remember { mutableStateOf("") }
    val types = listOf(
        "Overdrive", "Distortion", "Fuzz", "Delay", "Reverb", "Chorus", "Noise Gate"
    )

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Tilføj pedal",
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurface
            )
            GearField(
                label = "Navn",
                value = name,
                placeholder = "Fx Ibanez Tube Screamer",
                onValueChange = { name = it }
            )
            Text(
                text = "Type",
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurface
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                types.forEach { pedalType ->
                    FilterChipPill(
                        label = pedalType,
                        selected = type == pedalType,
                        onClick = { type = pedalType }
                    )
                }
            }
            GearField(
                label = "Knapper (kommasepareret, valgfrit)",
                value = knobsText,
                placeholder = "Fx Drive, Tone, Level",
                onValueChange = { knobsText = it }
            )
            TonalPillButton(
                text = "Tilføj pedal",
                onClick = {
                    if (name.isNotBlank()) {
                        viewModel.addPedal(name, type, knobsText)
                        name = ""
                        knobsText = ""
                    }
                }
            )
        }
    }
}

@Composable
private fun AiPresetTab(
    state: AmpToneUiState,
    viewModel: AmpToneViewModel,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val vibes = listOf("Clean", "Blues", "Classic Rock", "Metal", "Indie")
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionLabel("AI Song Preset")
        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GearField(
                    label = "Sang & artist",
                    value = state.songInput,
                    placeholder = "Fx Enter Sandman – Metallica",
                    onValueChange = viewModel::onSongChange,
                    imeAction = ImeAction.Done,
                    onDone = { viewModel.generate() }
                )
                Text(
                    text = "Vibe",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurface
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    vibes.forEach { vibe ->
                        FilterChipPill(
                            label = vibe,
                            selected = state.vibeInput == vibe,
                            onClick = { viewModel.onVibeChange(vibe) }
                        )
                    }
                }
                AiSparkButton(
                    text = "Lav indstillinger",
                    onClick = { viewModel.generate() },
                    loading = state.generating,
                    enabled = !state.generating,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        val preset = state.currentPreset
        if (preset != null) {
            PresetView(
                preset = preset,
                showKnobDials = state.showKnobDials,
                onShowKnobDialsChange = viewModel::setShowKnobDials,
                onKnobChange = viewModel::updateCurrentPresetKnob
            )
            if (state.offlineUsed) {
                Text(
                    text = state.warning ?: "Offline-preset",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TonalPillButton(
                    text = "Lav ny variant",
                    onClick = { viewModel.newVariant() },
                    modifier = Modifier.weight(1f)
                )
                AiSparkButton(
                    text = "Gem preset",
                    onClick = { viewModel.saveCurrentPreset() },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun PresetView(
    preset: TonePreset,
    showKnobDials: Boolean,
    onShowKnobDialsChange: (Boolean) -> Unit,
    onKnobChange: (String, Float) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Toggle øverst på preset-visningen: drejeknapper eller kompakt liste.
        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Vis som drejeknapper",
                    style = MaterialTheme.typography.bodyLarge,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1
                )
                Switch(
                    checked = showKnobDials,
                    onCheckedChange = onShowKnobDialsChange
                )
            }
        }
        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = preset.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val songLine = listOf(preset.songName, preset.artist)
                    .filter { it.isNotBlank() }.joinToString(" · ")
                if (songLine.isNotBlank()) {
                    Text(
                        text = songLine,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (preset.notes.isNotBlank()) {
                    Text(
                        text = preset.notes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetaPill(
                        label = preset.guitarPickup.ifBlank { "—" },
                        modifier = Modifier.weight(1f)
                    )
                    MetaPill(
                        label = preset.ampChannel,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        SectionLabel("Forstærker")
        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                AmpFaceplate(preset = preset, showDials = showKnobDials, onKnobChange = onKnobChange)
                Text(
                    text = "Træk i knapperne for at finjustere — værdier 0–10.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }

        if (preset.pedalSettings.isNotEmpty()) {
            SectionLabel("Pedalkæde")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                preset.pedalSettings.forEachIndexed { index, setting ->
                    PedalSettingRow(index = index, setting = setting)
                }
            }
        }
    }
}

@Composable
private fun PedalSettingRow(index: Int, setting: PedalSetting) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "${index + 1}",
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.width(20.dp),
            textAlign = TextAlign.Center
        )
        LiquidGlassCard(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = setting.pedalName,
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (setting.settings.isBlank()) "—" else setting.settings,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                OnOffBadge(enabled = setting.enabled)
            }
        }
    }
}

@Composable
private fun OnOffBadge(enabled: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(GuitarShapes.Pill)
            .background(
                if (enabled) scheme.primary.copy(alpha = 0.22f)
                else scheme.surfaceContainerHigh.copy(alpha = 0.7f)
            )
            .border(
                BorderStroke(
                    1.dp,
                    if (enabled) scheme.primary.copy(alpha = 0.6f)
                    else scheme.outlineVariant.copy(alpha = 0.55f)
                ),
                GuitarShapes.Pill
            )
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = if (enabled) "ON" else "OFF",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = if (enabled) scheme.primary else scheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun MetaPill(label: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val colors = GuitarTheme.colors
    Box(
        modifier = modifier
            .clip(GuitarShapes.Pill)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        colors.aiGradient[0].copy(alpha = 0.14f),
                        colors.aiGradient[1].copy(alpha = 0.14f)
                    )
                )
            )
            .border(BorderStroke(1.dp, colors.aiGradient[1].copy(alpha = 0.45f)), GuitarShapes.Pill)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
/** Kompakt liste-række til amp-indstillinger (når drejeknapper er slået fra). */
@Composable
private fun AmpKnobBarRow(knob: AmpKnobSetting) {
    val scheme = MaterialTheme.colorScheme
    val colors = GuitarTheme.colors
    val safe = knob.value.coerceIn(0f, 10f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = knob.label,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurface,
            modifier = Modifier.width(92.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(GuitarShapes.Pill)
                .background(scheme.surfaceContainerHigh)
        ) {
            if (safe > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(safe / 10f)
                        .height(6.dp)
                        .clip(GuitarShapes.Pill)
                        .background(Brush.horizontalGradient(colors.aiGradient))
                )
            }
        }
        Text(
            text = "${formatKnobValue(safe)} / 10",
            style = tabularStyle(MaterialTheme.typography.bodyMedium),
            color = scheme.onSurface,
            modifier = Modifier.width(58.dp),
            textAlign = TextAlign.End,
            maxLines = 1
        )
    }
}

private fun AmpFaceplate(
    preset: TonePreset,
    showDials: Boolean,
    onKnobChange: (String, Float) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    if (preset.ampKnobs.isEmpty()) {
        Text(
            text = "Ingen amp-knapper i presetet.",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
        return
    }
    if (!showDials) {
        // Liste-visning: label + slank bjælke + præcis værdi (fx "7.5 / 10").
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            preset.ampKnobs.forEach { knob -> AmpKnobBarRow(knob) }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        preset.ampKnobs.chunked(4).forEach { rowKnobs ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                rowKnobs.forEach { knob ->
                    AmpKnobDial(
                        label = knob.label,
                        value = knob.value,
                        onValueChange = { v -> onKnobChange(knob.label, v) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AmpKnobRow(
    knob: AmpKnobSetting,
    onValueChange: (Float) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val colors = GuitarTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = knob.label,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurface,
            modifier = Modifier.width(92.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Box(modifier = Modifier.weight(1f)) {
            // Diskret spor bag slideren
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(GuitarShapes.Pill)
                    .background(scheme.surfaceContainerHigh)
                    .align(Alignment.Center)
            )
            AmpKnobSlider(
                value = knob.value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Text(
            text = formatKnobValue(knob.value),
            style = tabularStyle(MaterialTheme.typography.bodyMedium),
            color = scheme.onSurface,
            modifier = Modifier.width(36.dp),
            textAlign = TextAlign.End,
            maxLines = 1
        )
    }
}

private fun formatKnobValue(value: Float): String =
    if (value % 1f == 0f) value.toInt().toString()
    else String.format(Locale.US, "%.1f", value)

/** Startvinkel for amp-drejeknap (Canvas: 0° = kl. 3, positiv = med uret). 135° = kl. ~7. */
internal const val KNOB_START_ANGLE = 135f

/** Samlet sweep for amp-drejeknap: 270° med uret fra kl. ~7 (0) til kl. ~5 (10). */
internal const val KNOB_SWEEP_ANGLE = 270f

/**
 * Vinkel i grader for en drejeknap-værdi 0..10 — i præcis samme Canvas-konvention
 * som drawArc/start-sweep: 0 → 135° (bund-venstre), 5 → 270° (op), 10 → 405° (bund-højre).
 * Værdier uden for 0..10 clampes.
 */
internal fun knobAngleDegrees(value: Float): Float {
    val norm = (value / 10f).coerceIn(0f, 1f)
    return KNOB_START_ANGLE + KNOB_SWEEP_ANGLE * norm
}

/** Drejeknap på amp-faceplate: Canvas-cirkel med pointer + værdilabel nedenunder. */
@Composable
private fun AmpKnobDial(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val colors = GuitarTheme.colors
    val safe = value.coerceIn(0f, 10f)
    val norm = (safe / 10f).coerceIn(0f, 1f)

    val currentOnValueChange by rememberUpdatedState(onValueChange)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .padding(2.dp)
                .pointerInput(label) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            val newValue = dialValueFromOffset(offset, size.width.toFloat())
                            currentOnValueChange(newValue)
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val newValue = dialValueFromOffset(change.position, size.width.toFloat())
                            currentOnValueChange(newValue)
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = size.minDimension / 2f
                val center = Offset(size.width / 2f, size.height / 2f)
                val arcRadius = radius - 4.dp.toPx()
                // Baggrundsbue (skala)
                drawArc(
                    color = scheme.surfaceContainerHigh,
                    startAngle = KNOB_START_ANGLE,
                    sweepAngle = KNOB_SWEEP_ANGLE,
                    useCenter = false,
                    topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                    size = Size(arcRadius * 2, arcRadius * 2),
                    style = Stroke(width = 3.dp.toPx())
                )
                // Værdi-bue (accent-gradient som to lag)
                drawArc(
                    color = colors.aiGradient[0].copy(alpha = 0.55f),
                    startAngle = KNOB_START_ANGLE,
                    sweepAngle = KNOB_SWEEP_ANGLE * norm,
                    useCenter = false,
                    topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                    size = Size(arcRadius * 2, arcRadius * 2),
                    style = Stroke(width = 3.dp.toPx())
                )
                // Knap-krop
                drawCircle(
                    color = scheme.surfaceContainerHighest,
                    radius = radius - 12.dp.toPx(),
                    center = center
                )
                drawCircle(
                    color = scheme.outlineVariant.copy(alpha = 0.6f),
                    radius = radius - 12.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
                // Markørstrejke: direkte cos/sin ved knob-vinklen — præcis samme
                // konvention som buerne (135° = kl. ~7 ved 0, 270° = op ved 5,
                // 405° = kl. ~5 ved 10). Tidligere blev en opad-pegende streg
                // roteret med den absolutte vinkel og pegede derved 270° forkert.
                val knobRad = Math.toRadians(knobAngleDegrees(safe).toDouble())
                val pointerCos = kotlin.math.cos(knobRad).toFloat()
                val pointerSin = kotlin.math.sin(knobRad).toFloat()
                val knobRadius = radius - 12.dp.toPx()
                drawLine(
                    color = colors.aiGradient[1],
                    start = Offset(
                        center.x + knobRadius * 0.35f * pointerCos,
                        center.y + knobRadius * 0.35f * pointerSin
                    ),
                    end = Offset(
                        center.x + knobRadius * 0.85f * pointerCos,
                        center.y + knobRadius * 0.85f * pointerSin
                    ),
                    strokeWidth = 3.dp.toPx()
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(72.dp),
            textAlign = TextAlign.Center
        )
        Text(
            text = formatKnobValue(safe),
            style = tabularStyle(MaterialTheme.typography.labelMedium),
            color = scheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

private fun dialValueFromOffset(offset: Offset, sizePx: Float): Float {
    val center = sizePx / 2f
    val dx = offset.x - center
    val dy = offset.y - center
    if (dx == 0f && dy == 0f) return 5f
    // Vinkel fra lodret opad (0 = top), positiv med uret. Min = -135 (nordvest), max = +135 (nordøst).
    val fromTop = Math.toDegrees(kotlin.math.atan2(dx.toDouble(), -dy.toDouble())).toFloat()
    val clamped = fromTop.coerceIn(-135f, 135f)
    return ((clamped + 135f) / 270f * 10f).coerceIn(0f, 10f)
}

@Composable
private fun AmpKnobSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val colors = GuitarTheme.colors
    val density = LocalDensity.current
    val thumbSize = 24.dp
    BoxWithConstraints(
        modifier = modifier.height(36.dp)
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val fraction = (value.coerceIn(0f, 10f) / 10f)
        val thumbPx = with(density) { thumbSize.toPx() }
        fun valueAt(xPx: Float): Float {
            val usable = (widthPx - thumbPx).coerceAtLeast(1f)
            return ((xPx - thumbPx / 2f) / usable).coerceIn(0f, 1f) * 10f
        }
        val currentOnValueChange by rememberUpdatedState(onValueChange)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { offset -> currentOnValueChange(valueAt(offset.x)) },
                        onDrag = { change, _ ->
                            change.consume()
                            currentOnValueChange(valueAt(change.position.x))
                        }
                    )
                }
        ) {
            // Spor
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(GuitarShapes.Pill)
                    .background(scheme.surfaceContainerHigh)
                    .align(Alignment.Center)
            )
            // Fyld
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .height(6.dp)
                    .clip(GuitarShapes.Pill)
                    .background(Brush.horizontalGradient(colors.aiGradient))
                    .align(Alignment.CenterStart)
            )
        }
        // Thumb
        Box(
            modifier = Modifier
                .size(thumbSize)
                .offset(x = with(density) { ((widthPx - thumbPx) * fraction).toDp() })
                .align(Alignment.CenterStart)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(Color.White)
                .border(BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)), androidx.compose.foundation.shape.CircleShape)
        )
    }
}

@Composable
private fun SavedPresetsTab(
    presets: List<TonePreset>,
    onSelect: (TonePreset) -> Unit,
    onDeleteRequest: (TonePreset) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionLabel("Gemte presets")
        if (presets.isEmpty()) {
            LiquidGlassCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Ingen gemte presets endnu",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface
                    )
                    Text(
                        text = "Generér et preset i AI-fanen og tryk \"Gem preset\".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
        } else {
            presets.forEach { preset ->
                SavedPresetCard(
                    preset = preset,
                    onClick = { onSelect(preset) },
                    onDelete = { onDeleteRequest(preset) }
                )
            }
        }
    }
}

@Composable
private fun SavedPresetCard(
    preset: TonePreset,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val dateText = remember(preset.createdAt) {
        SimpleDateFormat("d. MMM yyyy", Locale("da", "DK")).format(Date(preset.createdAt))
    }
    LiquidGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = preset.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sub = listOf(
                    listOf(preset.songName, preset.artist).filter { it.isNotBlank() }
                        .joinToString(" · "),
                    preset.ampChannel,
                    dateText
                ).filter { it.isNotBlank() }.joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Rounded.Delete,
                    contentDescription = "Slet preset",
                    tint = scheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun GearField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Next,
    onDone: (() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = scheme.onSurface)
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text(placeholder, color = scheme.onSurfaceVariant) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = GuitarShapes.MetricTile,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = scheme.primary.copy(alpha = 0.6f),
                unfocusedBorderColor = scheme.outlineVariant.copy(alpha = 0.55f),
                focusedContainerColor = scheme.surfaceContainerHigh.copy(alpha = 0.55f),
                unfocusedContainerColor = scheme.surfaceContainerHigh.copy(alpha = 0.5f),
                focusedTextColor = scheme.onSurface,
                unfocusedTextColor = scheme.onSurface
            ),
            keyboardOptions = KeyboardOptions(imeAction = imeAction),
            keyboardActions = KeyboardActions(
                onDone = { onDone?.invoke() }
            )
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = scheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}
