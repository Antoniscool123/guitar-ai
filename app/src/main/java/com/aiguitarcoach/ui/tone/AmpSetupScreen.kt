package com.aiguitarcoach.ui.tone

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aiguitarcoach.ai.ScannedGear
import com.aiguitarcoach.data.AmpKnobSetting
import com.aiguitarcoach.data.CoachLanguage
import com.aiguitarcoach.data.GearProfile
import com.aiguitarcoach.data.PedalSetting
import com.aiguitarcoach.data.ToneSection
import com.aiguitarcoach.data.TonePreset
import com.aiguitarcoach.data.fallbackKnobReason
import com.aiguitarcoach.data.formatKnobDelta
import com.aiguitarcoach.data.guitarKnobDeltasBetween
import com.aiguitarcoach.data.knobDeltasBetween
import com.aiguitarcoach.data.pedalDeltasBetween
import com.aiguitarcoach.data.withSection
import com.aiguitarcoach.ui.components.AiSparkButton
import com.aiguitarcoach.ui.components.AiSparkIcon
import com.aiguitarcoach.ui.components.FilterChipPill
import com.aiguitarcoach.ui.components.LiquidGlassCard
import com.aiguitarcoach.ui.components.PillVisual
import com.aiguitarcoach.ui.components.TonalPillButton
import com.aiguitarcoach.ui.theme.GuitarShapes
import com.aiguitarcoach.ui.theme.GuitarTheme
import com.aiguitarcoach.ui.theme.tabularStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Amp & Tone: brugerens gear-profil (guitar, pickupper, forstærker, pedalkæde),
 * AI-genererede tone-presets baseret på sang/vibe og brugerens gear, samt
 * gemme/liste/slet af presets. Fane-opdeling: Mit Gear | AI Preset | Gemte.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
            .navigationBarsPadding()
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
                scanning = state.scanningGear,
                scanError = state.scanError,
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
                compareMode = state.compareMode,
                compareA = state.presets.firstOrNull { it.id == state.compareAId },
                compareB = state.presets.firstOrNull { it.id == state.compareBId },
                compareSideIsB = state.compareSideIsB,
                onlyDifferences = state.compareOnlyDifferences,
                showKnobDials = state.showKnobDials,
                language = state.language,
                onToggleCompareMode = viewModel::setCompareMode,
                onAssignCompareSlot = viewModel::setCompareSlot,
                onSideChange = viewModel::setCompareSide,
                onOnlyDifferencesChange = viewModel::setCompareOnlyDifferences,
                onSelect = viewModel::selectPreset,
                onDeleteRequest = viewModel::requestDeletePreset,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }
        Spacer(modifier = Modifier.height(32.dp))
    }

    // Preview-sheet efter foto-scan: brugeren krydser af, før noget overføres til Mit Gear.
    state.scanResult?.let { scanned ->
        GearScanSheet(
            scan = scanned,
            onDismiss = { viewModel.dismissGearScan() },
            onApply = { filtered -> viewModel.applyScannedGear(filtered) }
        )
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
    scanning: Boolean,
    scanError: String?,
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
                // Guitar-knopper: labels på guitarens egne knopper (AI'en indstiller kun dem).
                var customGuitarKnob by remember { mutableStateOf("") }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Guitar-knopper",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurface
                    )
                    if (gear.guitarKnobs.isEmpty()) {
                        Text(
                            text = "Ingen endnu — tilføj fx Volume og Tone herunder.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    } else {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            gear.guitarKnobs.forEach { label ->
                                GuitarKnobChip(
                                    label = label,
                                    onRemove = { viewModel.removeGuitarKnob(label) }
                                )
                            }
                        }
                    }
                    val suggestions = listOf(
                        "Volume", "Tone", "Neck Tone", "Bridge Tone", "Tone 1", "Tone 2"
                    ).filter { suggestion ->
                        gear.guitarKnobs.none { it.equals(suggestion, ignoreCase = true) }
                    }
                    if (suggestions.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            suggestions.forEach { suggestion ->
                                FilterChipPill(
                                    label = "+ $suggestion",
                                    selected = false,
                                    onClick = { viewModel.addGuitarKnob(suggestion) }
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customGuitarKnob,
                            onValueChange = { customGuitarKnob = it },
                            placeholder = { Text("Ny knop, fx Coil Split") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            shape = GuitarShapes.MetricTile,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = scheme.primary.copy(alpha = 0.6f),
                                unfocusedBorderColor = scheme.outlineVariant.copy(alpha = 0.55f),
                                focusedContainerColor = scheme.surfaceContainerHigh.copy(alpha = 0.55f),
                                unfocusedContainerColor = scheme.surfaceContainerHigh.copy(alpha = 0.5f),
                                focusedTextColor = scheme.onSurface,
                                unfocusedTextColor = scheme.onSurface
                            )
                        )
                        TonalPillButton(
                            text = "Tilføj",
                            onClick = {
                                viewModel.addGuitarKnob(customGuitarKnob)
                                customGuitarKnob = ""
                            },
                            enabled = customGuitarKnob.isNotBlank()
                        )
                    }
                }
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

        // Scan foto: genkend gear på et billede (Photo Picker — ingen runtime-tilladelser).
        // Billedet nedskaleres i memory og sendes til vision; preview-sheet bekræfter før lagring.
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val photoPicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia()
        ) { uri ->
            if (uri != null) {
                scope.launch {
                    val dataUri = withContext(Dispatchers.IO) {
                        downscaleImageToDataUri(context, uri)
                    }
                    if (dataUri != null) viewModel.onGearPhotoReady(dataUri)
                }
            }
        }
        AiSparkButton(
            text = "Scan foto af mit gear",
            onClick = {
                photoPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            enabled = !scanning,
            loading = scanning,
            modifier = Modifier.fillMaxWidth()
        )
        if (scanError != null) {
            Text(
                text = scanError,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.error
            )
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
                onKnobChange = viewModel::updateCurrentPresetKnob,
                onGuitarKnobChange = viewModel::updateCurrentPresetGuitarKnob,
                language = state.language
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
    onKnobChange: (String, Float) -> Unit,
    onGuitarKnobChange: (String, Float) -> Unit,
    language: CoachLanguage
) {
    val scheme = MaterialTheme.colorScheme
    // Aktiv sektion (null = hoved-preset). Fletter sektionens overrides ind over presetet.
    var selectedSectionLabel by remember(preset.id, preset.createdAt, preset.title) {
        mutableStateOf<String?>(null)
    }
    val selectedSection = preset.sections.firstOrNull { it.label == selectedSectionLabel }
    val displayPreset = preset.withSection(selectedSection)
    var selectedKnobLabel by remember(preset.id, preset.createdAt, preset.title) {
        mutableStateOf<String?>(null)
    }
    var selectedGuitarKnobLabel by remember(preset.id, preset.createdAt, preset.title) {
        mutableStateOf<String?>(null)
    }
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
                        label = displayPreset.ampChannel,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Sektion-chips (Intro/Verse/Solo...) — kun når presetet har sektioner.
        if (preset.sections.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChipPill(
                    label = "Hoved",
                    selected = selectedSection == null,
                    onClick = { selectedSectionLabel = null }
                )
                preset.sections.forEach { section ->
                    FilterChipPill(
                        label = section.label,
                        selected = selectedSection?.label == section.label,
                        onClick = { selectedSectionLabel = section.label }
                    )
                }
            }
        }

        // Guitar-indstillinger: samme drejeknapper/bjælker og forklaring som amp'en.
        if (displayPreset.guitarKnobs.isNotEmpty()) {
            SectionLabel("Guitar")
            LiquidGlassCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    AmpFaceplate(
                        knobs = displayPreset.guitarKnobs,
                        showDials = showKnobDials,
                        onKnobChange = onGuitarKnobChange,
                        selectedKnobLabel = selectedGuitarKnobLabel,
                        onKnobTap = { knob -> selectedGuitarKnobLabel = knob.label }
                    )
                    val guitarReasonKnob = displayPreset.guitarKnobs
                        .firstOrNull { it.label == selectedGuitarKnobLabel }
                    if (guitarReasonKnob != null) {
                        KnobReasonBanner(
                            knob = guitarReasonKnob,
                            language = language,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }
        }

        SectionLabel("Forstærker")
        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                AmpFaceplate(
                    knobs = displayPreset.ampKnobs,
                    showDials = showKnobDials,
                    onKnobChange = onKnobChange,
                    selectedKnobLabel = selectedKnobLabel,
                    onKnobTap = { knob -> selectedKnobLabel = knob.label }
                )
                val reasonKnob = displayPreset.ampKnobs.firstOrNull { it.label == selectedKnobLabel }
                if (reasonKnob != null) {
                    KnobReasonBanner(
                        knob = reasonKnob,
                        language = language,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                selectedSection?.tip?.takeIf { it.isNotBlank() }?.let { tip ->
                    Text(
                        text = tip,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.primary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                Text(
                    text = "Træk i knapperne for at finjustere — værdier 0–10.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }

        if (displayPreset.pedalSettings.isNotEmpty()) {
            SectionLabel("Pedalkæde")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                displayPreset.pedalSettings.forEachIndexed { index, setting ->
                    PedalSettingRow(index = index, setting = setting)
                }
            }
        }
    }
}

/** Banner under knopperne: forklaring på den valgte knops værdi ("Hvorfor denne indstilling?"). */
@Composable
private fun KnobReasonBanner(
    knob: AmpKnobSetting,
    language: CoachLanguage,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val colors = GuitarTheme.colors
    val reason = knob.reason.ifBlank {
        fallbackKnobReason(knob.label, knob.value, language == CoachLanguage.DANSK)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(GuitarShapes.MetricTile)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        colors.aiGradient[0].copy(alpha = 0.16f),
                        colors.aiGradient[1].copy(alpha = 0.16f)
                    )
                )
            )
            .border(BorderStroke(1.dp, colors.aiGradient[1].copy(alpha = 0.5f)), GuitarShapes.MetricTile)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AiSparkIcon(modifier = Modifier.size(20.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${knob.label} · ${formatKnobValue(knob.value)} / 10",
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurface,
                maxLines = 1
            )
            Text(
                text = reason,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PedalSettingRow(
    index: Int,
    setting: PedalSetting,
    deltaText: String? = null,
    highlighted: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    val colors = GuitarTheme.colors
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
            modifier = Modifier
                .weight(1f)
                .border(
                    BorderStroke(
                        1.5.dp,
                        if (highlighted) colors.aiGradient[1] else Color.Transparent
                    ),
                    GuitarShapes.Card
                ),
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
                OnOffBadge(enabled = setting.enabled, deltaText = deltaText)
            }
        }
    }
}

@Composable
private fun OnOffBadge(enabled: Boolean, deltaText: String? = null) {
    val scheme = MaterialTheme.colorScheme
    // Blød farveovergang, når sektion/A-B skifter pedalens ON/OFF-tilstand.
    val bgColor by animateColorAsState(
        targetValue = if (enabled) scheme.primary.copy(alpha = 0.22f)
        else scheme.surfaceContainerHigh.copy(alpha = 0.7f),
        label = "badge_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (enabled) scheme.primary.copy(alpha = 0.6f)
        else scheme.outlineVariant.copy(alpha = 0.55f),
        label = "badge_border"
    )
    val textColor by animateColorAsState(
        targetValue = if (enabled) scheme.primary else scheme.onSurfaceVariant,
        label = "badge_text"
    )
    Box(
        modifier = Modifier
            .clip(GuitarShapes.Pill)
            .background(bgColor)
            .border(BorderStroke(1.dp, borderColor), GuitarShapes.Pill)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = deltaText ?: if (enabled) "ON" else "OFF",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = if (deltaText != null) scheme.primary else textColor,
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

/** Kompakt liste-række til amp-indstillinger (når drejeknapper er slået fra). */
@Composable
private fun AmpKnobBarRow(
    knob: AmpKnobSetting,
    highlighted: Boolean = false,
    deltaLabel: String? = null,
    onTap: (() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val colors = GuitarTheme.colors
    val safe = knob.value.coerceIn(0f, 10f)
    // Blød animation, når sektion/A-B skifter værdien.
    val animatedFraction by animateFloatAsState(
        targetValue = safe / 10f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "bar_${knob.label}"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(GuitarShapes.MetricTile)
            .background(
                if (highlighted) colors.aiGradient[1].copy(alpha = 0.10f) else Color.Transparent
            )
            .then(if (onTap != null) Modifier.clickable { onTap() } else Modifier)
            .padding(horizontal = 6.dp, vertical = 4.dp),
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
            if (animatedFraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedFraction.coerceIn(0f, 1f))
                        .height(6.dp)
                        .clip(GuitarShapes.Pill)
                        .background(Brush.horizontalGradient(colors.aiGradient))
                )
            }
        }
        Text(
            text = "${formatKnobValue(safe)} / 10" + (deltaLabel?.let { " ($it)" } ?: ""),
            style = tabularStyle(MaterialTheme.typography.bodyMedium),
            color = if (highlighted) colors.aiGradient[1] else scheme.onSurface,
            modifier = Modifier.width(84.dp),
            textAlign = TextAlign.End,
            maxLines = 1
        )
    }
}

@Composable
private fun AmpFaceplate(
    knobs: List<AmpKnobSetting>,
    showDials: Boolean,
    onKnobChange: (String, Float) -> Unit,
    selectedKnobLabel: String? = null,
    onKnobTap: ((AmpKnobSetting) -> Unit)? = null,
    highlightedLabels: Set<String> = emptySet(),
    deltaByLabel: Map<String, Float> = emptyMap(),
    onlyDifferences: Boolean = false,
    emptyText: String = "Ingen knapper i presetet."
) {
    val scheme = MaterialTheme.colorScheme
    if (knobs.isEmpty()) {
        Text(
            text = emptyText,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
        return
    }
    val visibleKnobs = if (onlyDifferences) {
        knobs.filter { it.label in highlightedLabels }
    } else {
        knobs
    }
    if (visibleKnobs.isEmpty()) {
        Text(
            text = "Ingen forskelle mellem A og B.",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
        return
    }
    if (!showDials) {
        // Liste-visning: label + slank bjælke + præcis værdi (fx "7.5 / 10").
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            visibleKnobs.forEach { knob ->
                AmpKnobBarRow(
                    knob = knob,
                    highlighted = knob.label in highlightedLabels || knob.label == selectedKnobLabel,
                    deltaLabel = deltaByLabel[knob.label]?.let { formatKnobDelta(it) },
                    onTap = onKnobTap?.let { handler -> { handler(knob) } }
                )
            }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        visibleKnobs.chunked(4).forEach { rowKnobs ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                rowKnobs.forEach { knob ->
                    AmpKnobDial(
                        label = knob.label,
                        value = knob.value,
                        onValueChange = { v -> onKnobChange(knob.label, v) },
                        highlighted = knob.label in highlightedLabels || knob.label == selectedKnobLabel,
                        deltaLabel = deltaByLabel[knob.label]?.let { formatKnobDelta(it) },
                        onTap = onKnobTap?.let { handler -> { handler(knob) } }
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
    onValueChange: (Float) -> Unit,
    highlighted: Boolean = false,
    deltaLabel: String? = null,
    onTap: (() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val colors = GuitarTheme.colors
    val safe = value.coerceIn(0f, 10f)
    // Blød overgang, når sektion/A-B skifter værdien (135°→405°-konventionen er urørt).
    val animatedValue by animateFloatAsState(
        targetValue = safe,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "dial_$label"
    )
    val animatedSafe = animatedValue.coerceIn(0f, 10f)
    val norm = (animatedSafe / 10f).coerceIn(0f, 1f)

    val currentOnValueChange by rememberUpdatedState(onValueChange)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .padding(2.dp)
                .pointerInput(label) {
                    detectTapGestures(onTap = { onTap?.invoke() })
                }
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
                // Fremhævningsring (valgt knop / ændret værdi mellem A og B)
                if (highlighted) {
                    drawArc(
                        color = colors.aiGradient[1].copy(alpha = 0.35f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                        size = Size(arcRadius * 2, arcRadius * 2),
                        style = Stroke(width = 5.dp.toPx())
                    )
                    drawArc(
                        color = colors.aiGradient[1].copy(alpha = 0.95f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                        size = Size(arcRadius * 2, arcRadius * 2),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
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
                val knobRad = Math.toRadians(knobAngleDegrees(animatedSafe).toDouble())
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
        if (deltaLabel != null) {
            Text(
                text = deltaLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.aiGradient[1],
                maxLines = 1
            )
        }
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

/** A/B-sammenligning: skift mellem to gemte presets med animerede knopper og delta-markeringer. */
@Composable
private fun CompareView(
    presetA: TonePreset,
    presetB: TonePreset,
    sideIsB: Boolean,
    onlyDifferences: Boolean,
    showKnobDials: Boolean,
    language: CoachLanguage,
    onSideChange: (Boolean) -> Unit,
    onOnlyDifferencesChange: (Boolean) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val knobDeltas = remember(presetA, presetB) { knobDeltasBetween(presetA, presetB) }
    val pedalDeltas = remember(presetA, presetB) { pedalDeltasBetween(presetA, presetB) }
    val guitarDeltas = remember(presetA, presetB) { guitarKnobDeltasBetween(presetA, presetB) }
    val side = if (sideIsB) presetB else presetA
    val other = if (sideIsB) presetA else presetB
    val otherLabel = if (sideIsB) "A" else "B"
    val highlightedKnobs = knobDeltas.filter { it.changed }.map { it.label }.toSet()
    // Delta vises i forhold til den viste side (B−A på B-siden, A−B på A-siden).
    val deltaByLabel = knobDeltas.mapNotNull { delta ->
        delta.delta?.let { value -> delta.label to if (sideIsB) value else -value }
    }.toMap()
    val highlightedGuitarKnobs = guitarDeltas.filter { it.changed }.map { it.label }.toSet()
    val guitarDeltaByLabel = guitarDeltas.mapNotNull { delta ->
        delta.delta?.let { value -> delta.label to if (sideIsB) value else -value }
    }.toMap()
    var selectedKnobLabel by remember(presetA.id, presetB.id) { mutableStateOf<String?>(null) }
    var selectedGuitarKnobLabel by remember(presetA.id, presetB.id) { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CompareSideToggle(
            aName = presetA.title,
            bName = presetB.title,
            sideIsB = sideIsB,
            onSideChange = onSideChange
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Kun forskelle",
                style = MaterialTheme.typography.bodyLarge,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1
            )
            Switch(checked = onlyDifferences, onCheckedChange = onOnlyDifferencesChange)
        }
        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = side.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val songLine = listOf(side.songName, side.artist)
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
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetaPill(label = side.guitarPickup.ifBlank { "—" }, modifier = Modifier.weight(1f))
                    MetaPill(label = side.ampChannel, modifier = Modifier.weight(1f))
                }
                if (other.ampChannel != side.ampChannel) {
                    Text(
                        text = "Kanal på $otherLabel: ${other.ampChannel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.primary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }

        if (presetA.guitarKnobs.isNotEmpty() || presetB.guitarKnobs.isNotEmpty()) {
            SectionLabel("Guitar")
            LiquidGlassCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    AmpFaceplate(
                        knobs = side.guitarKnobs,
                        showDials = showKnobDials,
                        onKnobChange = { _, _ -> },
                        selectedKnobLabel = selectedGuitarKnobLabel,
                        onKnobTap = { knob -> selectedGuitarKnobLabel = knob.label },
                        highlightedLabels = highlightedGuitarKnobs,
                        deltaByLabel = guitarDeltaByLabel,
                        onlyDifferences = onlyDifferences,
                        emptyText = "Ingen guitar-knopper på denne side."
                    )
                    val guitarReasonKnob = side.guitarKnobs
                        .firstOrNull { it.label == selectedGuitarKnobLabel }
                    if (guitarReasonKnob != null) {
                        KnobReasonBanner(
                            knob = guitarReasonKnob,
                            language = language,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }
        }

        SectionLabel("Forstærker")
        LiquidGlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                AmpFaceplate(
                    knobs = side.ampKnobs,
                    showDials = showKnobDials,
                    onKnobChange = { _, _ -> },
                    selectedKnobLabel = selectedKnobLabel,
                    onKnobTap = { knob -> selectedKnobLabel = knob.label },
                    highlightedLabels = highlightedKnobs,
                    deltaByLabel = deltaByLabel,
                    onlyDifferences = onlyDifferences
                )
                val reasonKnob = side.ampKnobs.firstOrNull { it.label == selectedKnobLabel }
                if (reasonKnob != null) {
                    KnobReasonBanner(
                        knob = reasonKnob,
                        language = language,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        }

        val visiblePedalDeltas = if (onlyDifferences) pedalDeltas.filter { it.changed } else pedalDeltas
        if (visiblePedalDeltas.isNotEmpty()) {
            SectionLabel("Pedalkæde")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                visiblePedalDeltas.forEachIndexed { index, delta ->
                    val setting = side.pedalSettings.firstOrNull {
                        it.pedalName.equals(delta.pedalName, ignoreCase = true)
                    } ?: PedalSetting(
                        pedalName = delta.pedalName,
                        enabled = if (sideIsB) delta.bEnabled else delta.aEnabled,
                        settings = ""
                    )
                    val deltaText = if (delta.changed) {
                        if (setting.enabled) "OFF → ON" else "ON → OFF"
                    } else {
                        null
                    }
                    PedalSettingRow(
                        index = index,
                        setting = setting,
                        deltaText = deltaText,
                        highlighted = delta.changed
                    )
                }
            }
        }
    }
}

@Composable
private fun CompareSideToggle(
    aName: String,
    bName: String,
    sideIsB: Boolean,
    onSideChange: (Boolean) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(GuitarShapes.Pill)
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.65f))
            .border(BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)), GuitarShapes.Pill)
    ) {
        val halfWidth = maxWidth / 2
        // Glidende spring-indikator bag den valgte side.
        val indicatorOffset by animateDpAsState(
            targetValue = if (sideIsB) halfWidth else 0.dp,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMedium
            ),
            label = "compare_indicator"
        )
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(halfWidth)
                .fillMaxHeight()
                .padding(4.dp)
                .clip(GuitarShapes.Pill)
                .background(scheme.surfaceContainerHighest)
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSideChange(false) }
                    .padding(vertical = 11.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "A: $aName",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (!sideIsB) scheme.onSurface else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSideChange(true) }
                    .padding(vertical = 11.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "B: $bName",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (sideIsB) scheme.onSurface else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun SavedPresetsTab(
    presets: List<TonePreset>,
    compareMode: Boolean,
    compareA: TonePreset?,
    compareB: TonePreset?,
    compareSideIsB: Boolean,
    onlyDifferences: Boolean,
    showKnobDials: Boolean,
    language: CoachLanguage,
    onToggleCompareMode: (Boolean) -> Unit,
    onAssignCompareSlot: (TonePreset, Boolean) -> Unit,
    onSideChange: (Boolean) -> Unit,
    onOnlyDifferencesChange: (Boolean) -> Unit,
    onSelect: (TonePreset) -> Unit,
    onDeleteRequest: (TonePreset) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Gemte presets",
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            TonalPillButton(
                text = "Sammenlign (A/B)",
                onClick = { onToggleCompareMode(!compareMode) },
                visual = if (compareMode) PillVisual.PRIMARY else PillVisual.SECONDARY
            )
        }
        if (compareMode && compareA != null && compareB != null) {
            CompareView(
                presetA = compareA,
                presetB = compareB,
                sideIsB = compareSideIsB,
                onlyDifferences = onlyDifferences,
                showKnobDials = showKnobDials,
                language = language,
                onSideChange = onSideChange,
                onOnlyDifferencesChange = onOnlyDifferencesChange
            )
        } else if (compareMode) {
            LiquidGlassCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(16.dp)
            ) {
                Text(
                    text = "Vælg to presets: tryk A på det ene og B på det andet herunder.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant
                )
            }
        }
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
                    onClick = {
                        if (compareMode) {
                            when {
                                compareA == null -> onAssignCompareSlot(preset, false)
                                compareB == null -> onAssignCompareSlot(preset, true)
                                else -> onAssignCompareSlot(preset, false)
                            }
                        } else {
                            onSelect(preset)
                        }
                    },
                    onDelete = { onDeleteRequest(preset) },
                    compareMode = compareMode,
                    isCompareA = compareA?.id == preset.id,
                    isCompareB = compareB?.id == preset.id,
                    onAssignA = { onAssignCompareSlot(preset, false) },
                    onAssignB = { onAssignCompareSlot(preset, true) }
                )
            }
        }
    }
}

@Composable
private fun SavedPresetCard(
    preset: TonePreset,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    compareMode: Boolean = false,
    isCompareA: Boolean = false,
    isCompareB: Boolean = false,
    onAssignA: (() -> Unit)? = null,
    onAssignB: (() -> Unit)? = null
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
            if (compareMode) {
                FilterChipPill(
                    label = "A",
                    selected = isCompareA,
                    onClick = { onAssignA?.invoke() }
                )
                Spacer(modifier = Modifier.width(6.dp))
                FilterChipPill(
                    label = "B",
                    selected = isCompareB,
                    onClick = { onAssignB?.invoke() }
                )
                Spacer(modifier = Modifier.width(6.dp))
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
/** Fjernbar chip for én guitar-knop i Mit Gear-editoren. */
@Composable
private fun GuitarKnobChip(label: String, onRemove: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(GuitarShapes.Pill)
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.7f))
            .border(BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.55f)), GuitarShapes.Pill)
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurface,
            maxLines = 1
        )
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            Icons.Rounded.Close,
            contentDescription = "Fjern $label",
            tint = scheme.onSurfaceVariant,
            modifier = Modifier
                .size(16.dp)
                .clickable { onRemove() }
        )
    }
}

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

/** Nedskaler billedet til maks. 1024px på længste side, JPEG 80 %, og returnér data-URI til vision-kald. */
private fun downscaleImageToDataUri(context: android.content.Context, uri: Uri): String? {
    val contentResolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val sourceWidth = bounds.outWidth
    val sourceHeight = bounds.outHeight
    if (sourceWidth <= 0 || sourceHeight <= 0) return null

    var sampleSize = 1
    while (sourceWidth / (sampleSize * 2) >= 1024 || sourceHeight / (sampleSize * 2) >= 1024) {
        sampleSize *= 2
    }
    val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val decoded = contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, decodeOptions)
    } ?: return null

    val longest = maxOf(decoded.width, decoded.height)
    val scaled = if (longest > 1024) {
        val scale = 1024f / longest
        Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * scale).toInt().coerceAtLeast(1),
            (decoded.height * scale).toInt().coerceAtLeast(1),
            true
        )
    } else {
        decoded
    }
    val out = ByteArrayOutputStream()
    val compressed = scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
    if (scaled !== decoded) scaled.recycle()
    decoded.recycle()
    if (!compressed) return null
    return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GearScanSheet(
    scan: ScannedGear,
    onDismiss: () -> Unit,
    onApply: (ScannedGear) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var guitarChecked by remember(scan) { mutableStateOf(scan.guitarName.isNotBlank()) }
    var pickupChecked by remember(scan) { mutableStateOf(scan.pickupConfig.isNotBlank()) }
    var ampChecked by remember(scan) { mutableStateOf(scan.ampName.isNotBlank()) }
    var channelsChecked by remember(scan) { mutableStateOf(scan.ampChannels.isNotEmpty()) }
    var checkedGuitarKnobs by remember(scan) { mutableStateOf(scan.guitarKnobs.toSet()) }
    var checkedKnobs by remember(scan) { mutableStateOf(scan.ampKnobs.map { it.label }.toSet()) }
    var checkedPedals by remember(scan) { mutableStateOf(scan.pedals.map { it.name }.toSet()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "Genkendt gear",
                style = MaterialTheme.typography.headlineSmall,
                color = scheme.onSurface
            )
            Text(
                text = "Kryds af, hvad der skal overføres til Mit Gear. Intet overskrives uden din godkendelse.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (scan.guitarName.isNotBlank()) {
                ScanCheckRow(
                    checked = guitarChecked,
                    onCheckedChange = { guitarChecked = it },
                    title = scan.guitarName,
                    subtitle = "Guitar"
                )
            }
            if (scan.pickupConfig.isNotBlank()) {
                ScanCheckRow(
                    checked = pickupChecked,
                    onCheckedChange = { pickupChecked = it },
                    title = scan.pickupConfig,
                    subtitle = "Pickupper"
                )
            }
            if (scan.ampName.isNotBlank()) {
                ScanCheckRow(
                    checked = ampChecked,
                    onCheckedChange = { ampChecked = it },
                    title = scan.ampName,
                    subtitle = "Forstærker"
                )
            }
            if (scan.ampChannels.isNotEmpty()) {
                ScanCheckRow(
                    checked = channelsChecked,
                    onCheckedChange = { channelsChecked = it },
                    title = scan.ampChannels.joinToString(", "),
                    subtitle = "Amp-kanaler"
                )
            }
            if (scan.guitarKnobs.isNotEmpty()) {
                ScanCheckRow(
                    checked = scan.guitarKnobs.all { it in checkedGuitarKnobs },
                    onCheckedChange = { isChecked ->
                        checkedGuitarKnobs = if (isChecked) {
                            scan.guitarKnobs.toSet()
                        } else {
                            emptySet()
                        }
                    },
                    title = scan.guitarKnobs.joinToString(", "),
                    subtitle = "Guitar-knopper"
                )
            }
            if (scan.ampKnobs.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Amplifier-knapper",
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface
                )
                scan.ampKnobs.forEach { knob ->
                    ScanCheckRow(
                        checked = knob.label in checkedKnobs,
                        onCheckedChange = { isChecked ->
                            checkedKnobs = if (isChecked) {
                                checkedKnobs + knob.label
                            } else {
                                checkedKnobs - knob.label
                            }
                        },
                        title = knob.label,
                        subtitle = "Estimat: ${formatKnobValue(knob.value)} / 10"
                    )
                }
            }
            if (scan.pedals.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Pedaler",
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface
                )
                scan.pedals.forEach { pedal ->
                    val subtitle = listOf(pedal.type, pedal.knobs.joinToString(", "))
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    ScanCheckRow(
                        checked = pedal.name in checkedPedals,
                        onCheckedChange = { isChecked ->
                            checkedPedals = if (isChecked) {
                                checkedPedals + pedal.name
                            } else {
                                checkedPedals - pedal.name
                            }
                        },
                        title = pedal.name,
                        subtitle = subtitle.ifBlank { null }
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TonalPillButton(
                    text = "Annuller",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                AiSparkButton(
                    text = "Tilføj til Mit Gear",
                    onClick = {
                        onApply(
                            ScannedGear(
                                guitarName = if (guitarChecked) scan.guitarName else "",
                                pickupConfig = if (pickupChecked) scan.pickupConfig else "",
                                ampName = if (ampChecked) scan.ampName else "",
                                guitarKnobs = scan.guitarKnobs.filter { it in checkedGuitarKnobs },
                                ampChannels = if (channelsChecked) scan.ampChannels else emptyList(),
                                ampKnobs = scan.ampKnobs.filter { it.label in checkedKnobs },
                                pedals = scan.pedals.filter { it.name in checkedPedals }
                            )
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ScanCheckRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String,
    subtitle: String?
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
