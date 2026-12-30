package com.aiguitarcoach.ui.tone

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aiguitarcoach.ai.ToneGenerateResult
import com.aiguitarcoach.ai.ToneRequest
import com.aiguitarcoach.data.CoachLanguage
import com.aiguitarcoach.data.GearProfile
import com.aiguitarcoach.data.PedalItem
import com.aiguitarcoach.data.TonePreset
import com.aiguitarcoach.di.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
    val pendingDeletePreset: TonePreset? = null
)

class AmpToneViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(AmpToneUiState())
    val state: StateFlow<AmpToneUiState> = _state.asStateFlow()

    @Volatile
    private var language: CoachLanguage = CoachLanguage.DANSK

    init {
        viewModelScope.launch { container.ampToneRepository.load() }
        viewModelScope.launch {
            container.ampToneRepository.gearFlow.collect { gear ->
                _state.update { it.copy(gear = gear) }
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

    /** Lokal gear-redigering (gemmes med [saveGear]). */
    fun updateGear(transform: (GearProfile) -> GearProfile) {
        _state.update { it.copy(gear = transform(it.gear)) }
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

    fun saveGear() {
        val gear = _state.value.gear
        viewModelScope.launch { container.ampToneRepository.saveGear(gear) }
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
