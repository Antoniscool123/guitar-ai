package com.aiguitarcoach.ui.tone

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aiguitarcoach.ai.GearScanResult
import com.aiguitarcoach.ai.ScannedGear
import com.aiguitarcoach.ai.ToneGenerateResult
import com.aiguitarcoach.ai.ToneRequest
import com.aiguitarcoach.data.AmpKnobSetting
import com.aiguitarcoach.data.CoachLanguage
import com.aiguitarcoach.data.GearProfile
import com.aiguitarcoach.data.PedalItem
import com.aiguitarcoach.data.TonePreset
import com.aiguitarcoach.di.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class AmpTab { GEAR, AI, SAVED }

data class AmpToneUiState(
    val gear: GearProfile = GearProfile(),
    val presets: List<TonePreset> = emptyList(),
    val tab: AmpTab = AmpTab.AI,
    /** Fri tekst "Sang & artist" — splittes til sang/artist ved generering. */
    val songInput: String = "",
    val vibeInput: String = "Classic Rock",
    val generating: Boolean = false,
    val currentPreset: TonePreset? = null,
    val offlineUsed: Boolean = false,
    val warning: String? = null,
    val pendingDeletePreset: TonePreset? = null,
    /** Sandt efter en gear-redigering, indtil ændringerne er persistéret. */
    val gearDirty: Boolean = false,
    /** Kort bekræftelse efter lagring af udstyr, fx "Udstyr gemt". */
    val gearSavedMessage: String? = null,
    /** Vis amp-indstillinger som cirkulære drejeknapper (ellers som liste med bjælker). */
    val showKnobDials: Boolean = true,
    val language: CoachLanguage = CoachLanguage.DANSK,
    // Scan foto (vision)
    val scanningGear: Boolean = false,
    val scanResult: ScannedGear? = null,
    val scanError: String? = null,
    // A/B-sammenligning
    val compareMode: Boolean = false,
    val compareAId: Long? = null,
    val compareBId: Long? = null,
    val compareSideIsB: Boolean = false,
    val compareOnlyDifferences: Boolean = false
)

class AmpToneViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(AmpToneUiState())
    val state: StateFlow<AmpToneUiState> = _state.asStateFlow()

    @Volatile
    private var language: CoachLanguage = CoachLanguage.DANSK

    private var gearAutosaveJob: Job? = null

    init {
        viewModelScope.launch { container.ampToneRepository.load() }
        viewModelScope.launch {
            container.ampToneRepository.gearFlow.collect { flowGear ->
                _state.update { state ->
                    if (state.gearDirty) {
                        // Brugeren er midt i en redigering: bevar lokal tekst/knapper og
                        // tag kun pedalerne fra flowet (ellers mistes guitar/pickupper/amp
                        // ved fx pedal-tilføjelse — det var bug 1's rodårsag).
                        state.copy(gear = state.gear.copy(pedals = flowGear.pedals))
                    } else {
                        state.copy(gear = flowGear)
                    }
                }
            }
        }
        viewModelScope.launch {
            container.ampToneRepository.presetsFlow.collect { presets ->
                _state.update { it.copy(presets = presets) }
            }
        }
        viewModelScope.launch {
            container.settingsRepository.settingsFlow.collect { settings ->
                language = settings.coachLanguage
                _state.update {
                    it.copy(
                        language = settings.coachLanguage,
                        showKnobDials = settings.showAmpKnobsAsDials
                    )
                }
            }
        }
    }

    fun selectTab(tab: AmpTab) {
        _state.update { it.copy(tab = tab) }
    }

    fun onSongChange(value: String) {
        _state.update { it.copy(songInput = value) }
    }

    fun onVibeChange(vibe: String) {
        _state.update { it.copy(vibeInput = vibe) }
    }

    // ---------- Gear ----------

    /** Lokal gear-redigering. Autosaver debounced efter 600 ms uden tastetryk. */
    fun updateGear(transform: (GearProfile) -> GearProfile) {
        _state.update {
            it.copy(gear = transform(it.gear), gearDirty = true, gearSavedMessage = null)
        }
        scheduleGearAutosave()
    }

    private fun scheduleGearAutosave() {
        gearAutosaveJob?.cancel()
        gearAutosaveJob = viewModelScope.launch {
            delay(600)
            persistGear()
        }
    }

    /** Persistér hele gear-profilen (guitar, pickupper, forstærker, kanaler, knapper). */
    private suspend fun persistGear() {
        val gearToSave = _state.value.gear
        container.ampToneRepository.saveGear(gearToSave)
        _state.update { state ->
            state.copy(
                gearDirty = state.gear != gearToSave,
                gearSavedMessage = "Udstyr gemt"
            )
        }
    }

    fun updateKnob(label: String, value: Float) {
        updateGear { gear ->
            gear.copy(
                ampKnobs = gear.ampKnobs.map { knob ->
                    if (knob.label == label) knob.copy(value = value.coerceIn(0f, 10f)) else knob
                }
            )
        }
    }

/** "Gem udstyr"-knappen: lag straks og annullér evt. ventende autosave. */
    fun saveGear() {
        gearAutosaveJob?.cancel()
        viewModelScope.launch { persistGear() }
    }

    /** Toggle for drejeknap-visning — persistéres i AppSettings, så appen husker valget. */
    fun setShowKnobDials(enabled: Boolean) {
        _state.update { it.copy(showKnobDials = enabled) }
        viewModelScope.launch {
            container.settingsRepository.update { it.copy(showAmpKnobsAsDials = enabled) }
        }
    }

    // ---------- Scan foto (vision) ----------

    fun onGearPhotoReady(imageDataUri: String) {
        if (_state.value.scanningGear) return
        _state.update { it.copy(scanningGear = true, scanError = null) }
        viewModelScope.launch {
            when (val result = container.gearVisionScanner.scan(imageDataUri, language)) {
                is GearScanResult.Success -> _state.update {
                    it.copy(scanningGear = false, scanResult = result.gear, scanError = null)
                }
                is GearScanResult.Failure -> _state.update {
                    it.copy(scanningGear = false, scanError = result.message)
                }
                GearScanResult.Cancelled -> _state.update { it.copy(scanningGear = false) }
            }
        }
    }

    fun dismissGearScan() {
        _state.update { it.copy(scanResult = null, scanError = null) }
    }

    /**
     * Flet bekræftet (afkrydset) scan ind i gear-profilen. Tekst/kanaler/knapper
     * opdateres via [updateGear] (autosave), nye pedaler indsættes i pedals-tabellen
     * via repository — intet overskrives, som brugeren ikke har godkendt i preview.
     */
    fun applyScannedGear(scanned: ScannedGear) {
        val current = _state.value.gear
        val pedalsToAdd = scanned.pedals.filter { scannedPedal ->
            current.pedals.none { it.name.equals(scannedPedal.name, ignoreCase = true) }
        }
        updateGear { gear ->
            val mergedKnobs = gear.ampKnobs.map { knob ->
                val found = scanned.ampKnobs.firstOrNull { it.label.equals(knob.label, ignoreCase = true) }
                if (found != null) knob.copy(value = found.value.coerceIn(0f, 10f)) else knob
            } + scanned.ampKnobs
                .filter { found -> gear.ampKnobs.none { it.label.equals(found.label, ignoreCase = true) } }
                .map { AmpKnobSetting(it.label, it.value.coerceIn(0f, 10f)) }
            gear.copy(
                guitarName = scanned.guitarName.ifBlank { gear.guitarName },
                pickups = scanned.pickupConfig.ifBlank { gear.pickups },
                ampName = scanned.ampName.ifBlank { gear.ampName },
                ampChannels = if (scanned.ampChannels.isNotEmpty()) {
                    scanned.ampChannels.joinToString(", ")
                } else {
                    gear.ampChannels
                },
                ampKnobs = mergedKnobs,
                guitarKnobs = gear.guitarKnobs +
                    scanned.guitarKnobs.filter { scannedLabel ->
                        gear.guitarKnobs.none { it.equals(scannedLabel, ignoreCase = true) }
                    }
            )
        }
        if (pedalsToAdd.isNotEmpty()) {
            viewModelScope.launch {
                for (pedal in pedalsToAdd) {
                    container.ampToneRepository.addPedal(
                        PedalItem(name = pedal.name, type = pedal.type, knobs = pedal.knobs)
                    )
                }
            }
        }
        _state.update { it.copy(scanResult = null, scanError = null) }
    }

    // ---------- A/B-sammenligning ----------

    fun setCompareMode(enabled: Boolean) {
        _state.update { state ->
            if (enabled) {
                state.copy(compareMode = true)
            } else {
                state.copy(
                    compareMode = false,
                    compareAId = null,
                    compareBId = null,
                    compareSideIsB = false
                )
            }
        }
    }

    fun setCompareSlot(preset: TonePreset, slotIsB: Boolean) {
        _state.update { state ->
            if (slotIsB) state.copy(compareBId = preset.id) else state.copy(compareAId = preset.id)
        }
    }

    fun setCompareSide(isB: Boolean) {
        _state.update { it.copy(compareSideIsB = isB) }
    }

    fun setCompareOnlyDifferences(onlyDifferences: Boolean) {
        _state.update { it.copy(compareOnlyDifferences = onlyDifferences) }
    }

    // ---------- Guitar-knopper (Mit Gear) ----------

    /** Tilføj en guitar-knop (label); ignorerer tomme/dubletter (case-insensitivt), maks 8. */
    fun addGuitarKnob(label: String) {
        val clean = label.trim().take(30)
        if (clean.isBlank()) return
        updateGear { gear ->
            if (gear.guitarKnobs.size >= 8 ||
                gear.guitarKnobs.any { it.equals(clean, ignoreCase = true) }
            ) {
                gear
            } else {
                gear.copy(guitarKnobs = gear.guitarKnobs + clean)
            }
        }
    }

    fun removeGuitarKnob(label: String) {
        updateGear { gear ->
            gear.copy(guitarKnobs = gear.guitarKnobs.filterNot { it.equals(label, ignoreCase = true) })
        }
    }

    /** Lokal finjustering af guitar-knopper på det viste preset (gemmes med Gem preset). */
    fun updateCurrentPresetGuitarKnob(label: String, value: Float) {
        _state.update { state ->
            val preset = state.currentPreset ?: return@update state
            state.copy(
                currentPreset = preset.copy(
                    guitarKnobs = preset.guitarKnobs.map { knob ->
                        if (knob.label.equals(label, ignoreCase = true)) {
                            knob.copy(value = value.coerceIn(0f, 10f))
                        } else {
                            knob
                        }
                    }
                )
            )
        }
    }

    fun addPedal(name: String, type: String, knobsText: String) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return
        val knobs = knobsText.split(",").map { it.trim() }.filter { it.isNotBlank() }
        val pedal = PedalItem(name = cleanName, type = type.trim(), knobs = knobs)
        viewModelScope.launch { container.ampToneRepository.addPedal(pedal) }
    }

    fun removePedal(id: Long) {
        viewModelScope.launch { container.ampToneRepository.deletePedal(id) }
    }

    // ---------- AI-generering ----------

    fun generate() {
        val current = _state.value
        if (current.generating) return
        _state.update { it.copy(generating = true, warning = null) }

        // "Sang & artist" splittes på tankestreg, fx "Enter Sandman – Metallica".
        val raw = current.songInput.trim()
        val parts = listOf(" – ", " — ", " - ").firstNotNullOfOrNull { separator ->
            if (raw.contains(separator)) raw.split(separator, limit = 2) else null
        }
        val songName = parts?.getOrNull(0)?.trim().orEmpty().ifBlank { raw }
        val artist = parts?.getOrNull(1)?.trim().orEmpty()

        val request = ToneRequest(
            songName = songName,
            artist = artist,
            vibe = current.vibeInput,
            gear = current.gear
        )
        viewModelScope.launch {
            when (val result = container.toneGenerator.generate(request, language)) {
                is ToneGenerateResult.Success -> _state.update {
                    it.copy(
                        generating = false,
                        currentPreset = result.preset,
                        offlineUsed = result.offline,
                        warning = result.warning
                    )
                }
                ToneGenerateResult.Cancelled -> _state.update { it.copy(generating = false) }
            }
        }
    }

    /** "Lav ny variant": samme sang/vibe genereres igen. */
    fun newVariant() = generate()

    /** Lokal finjustering af det viste preset (gemmes først med Gem preset). */
    fun updateCurrentPresetKnob(label: String, value: Float) {
        _state.update { state ->
            val preset = state.currentPreset ?: return@update state
            state.copy(
                currentPreset = preset.copy(
                    ampKnobs = preset.ampKnobs.map { knob ->
                        if (knob.label == label) knob.copy(value = value.coerceIn(0f, 10f)) else knob
                    }
                )
            )
        }
    }

    fun saveCurrentPreset() {
        val preset = _state.value.currentPreset ?: return
        viewModelScope.launch {
            container.ampToneRepository.savePreset(preset)
            _state.update { it.copy(tab = AmpTab.SAVED) }
        }
    }

    // ---------- Gemte presets ----------

    fun selectPreset(preset: TonePreset) {
        _state.update {
            it.copy(
                currentPreset = preset,
                offlineUsed = false,
                warning = null,
                tab = AmpTab.AI
            )
        }
    }

    fun requestDeletePreset(preset: TonePreset) {
        _state.update { it.copy(pendingDeletePreset = preset) }
    }

    fun cancelDeletePreset() {
        _state.update { it.copy(pendingDeletePreset = null) }
    }

    fun confirmDeletePreset() {
        val preset = _state.value.pendingDeletePreset ?: return
        _state.update { it.copy(pendingDeletePreset = null) }
        viewModelScope.launch { container.ampToneRepository.deletePreset(preset.id) }
    }
}
