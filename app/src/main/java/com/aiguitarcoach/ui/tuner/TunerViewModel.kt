package com.aiguitarcoach.ui.tuner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aiguitarcoach.audio.AudioFrame
import com.aiguitarcoach.audio.MetronomeConfig
import com.aiguitarcoach.audio.MetronomeEngine
import com.aiguitarcoach.audio.Subdivision
import com.aiguitarcoach.audio.YinPitchDetector
import com.aiguitarcoach.data.AppSettings
import com.aiguitarcoach.data.Tuning
import com.aiguitarcoach.di.AppContainer
import com.aiguitarcoach.domain.PitchMath
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TunerTab { TUNER, METRONOME }

data class TunerUiState(
    val tab: TunerTab = TunerTab.TUNER,
    val settings: AppSettings = AppSettings(),
    val isListening: Boolean = false,
    val micGranted: Boolean = false,
    val noteName: String = "—",
    val cents: Float = 0f,
    val frequencyHz: Double = 0.0,
    val isLocked: Boolean = false,
    val lockedString: Int? = null,
    val levelDb: Double = -120.0,
    val nearestString: Int? = null,
    // Metronom
    val bpm: Int = 96,
    val beatsPerBar: Int = 4,
    val subdivision: Subdivision = Subdivision.QUARTER,
    val soundEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val metronomePlaying: Boolean = false,
    val currentBeat: Int = 0,
    val currentSubdivision: Int = 0,
    val tapTimesMs: List<Long> = emptyList()
)

class TunerViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(TunerUiState())
    val state: StateFlow<TunerUiState> = _state.asStateFlow()

    private var yin: YinPitchDetector? = null
    private var yinSampleRate: Int = -1

    init {
        viewModelScope.launch {
            container.settingsRepository.settingsFlow.collect { settings ->
                _state.update {
                    it.copy(
                        settings = settings,
                        bpm = settings.metronomeBpm,
                        hapticsEnabled = settings.hapticsEnabled
                    )
                }
            }
        }
        viewModelScope.launch {
            container.metronomeEngine.currentBeat.collect { beat ->
                _state.update { it.copy(currentBeat = beat) }
            }
        }
        viewModelScope.launch {
            container.metronomeEngine.currentSubdivision.collect { sub ->
                _state.update { it.copy(currentSubdivision = sub) }
            }
        }
        viewModelScope.launch {
            container.metronomeEngine.isPlaying.collect { playing ->
                _state.update { it.copy(metronomePlaying = playing) }
            }
        }
    }

    fun selectTab(tab: TunerTab) {
        _state.update { it.copy(tab = tab) }
        if (tab == TunerTab.TUNER) startListeningIfGranted() else stopListening()
    }

    fun setMicGranted(granted: Boolean) {
        _state.update { it.copy(micGranted = granted) }
        if (granted && _state.value.tab == TunerTab.TUNER) startListeningIfGranted()
    }

    fun startListeningIfGranted() {
        if (!_state.value.micGranted || _state.value.isListening) return
        yin = YinPitchDetector(sampleRate = container.audioCaptureEngine.sampleRate.takeIf { it > 0 } ?: 44100)
        container.audioCaptureEngine.start { frame -> onFrame(frame) }
        _state.update { it.copy(isListening = true) }
    }

    fun stopListening() {
        container.audioCaptureEngine.stop()
        _state.update { it.copy(isListening = false, noteName = "—", frequencyHz = 0.0, cents = 0f, isLocked = false) }
    }

    fun pauseFromLifecycle() {
        if (_state.value.isListening) stopListening()
        if (_state.value.metronomePlaying) stopMetronome()
    }

    fun selectPreset(tuning: Tuning) {
        viewModelScope.launch {
            container.settingsRepository.update { it.copy(tunerPreset = tuning) }
        }
        _state.update { it.copy(lockedString = null) }
    }

    fun lockString(string: Int) {
        val current = _state.value.lockedString
        _state.update { it.copy(lockedString = if (current == string) null else string) }
    }

    private fun onFrame(frame: AudioFrame) {
        val settings = _state.value.settings
        _state.update { it.copy(levelDb = frame.rmsDb) }
        if (frame.rmsDb < settings.noiseGateDb) return
        val sampleRate = container.audioCaptureEngine.sampleRate.takeIf { it > 0 } ?: 44100
        if (yin == null || yinSampleRate != sampleRate) {
            yin = YinPitchDetector(sampleRate = sampleRate)
            yinSampleRate = sampleRate
        }
        val detector = yin!!
        val result = detector.detect(frame.samples, 0, frame.length)
        if (!result.isVoiced || result.frequencyHz <= 0) return

        val tuning = settings.tunerPreset
        val refHz = settings.referencePitchHz.toDouble()
        val targetMidiForLocked = _state.value.lockedString?.let { s ->
            PitchMath.openMidi(s, tuning)
        }
        val measuredMidiFloat = PitchMath.freqToMidiFloat(result.frequencyHz)
        // Vist tone = nærmeste kromatiske tone (med korrekt afrunding til nærmeste midi).
        // Tidligere blev strengnummeret (1..6) fra minByOrNull brugt som MIDI-værdi,
        // så fx 117,6 Hz (A#2) blev vist som "F-1".
        val targetMidi = targetMidiForLocked ?: PitchMath.freqToMidi(result.frequencyHz)
        val targetHz = PitchMath.midiToFreq(targetMidi) * (refHz / 440.0)
        val cents = PitchMath.centsOffset(result.frequencyHz, targetHz).toFloat()
        val isLocked = kotlin.math.abs(cents) <= 5f
        val nearestString = (1..6).minByOrNull {
            kotlin.math.abs(PitchMath.openMidi(it, tuning) - measuredMidiFloat)
        }

        _state.update {
            it.copy(
                noteName = PitchMath.noteName(targetMidi),
                cents = cents,
                frequencyHz = result.frequencyHz,
                isLocked = isLocked,
                nearestString = nearestString
            )
        }
    }

    // ---------- Metronom ----------

    fun setBpm(bpm: Int) {
        val clamped = bpm.coerceIn(30, 300)
        _state.update { it.copy(bpm = clamped) }
        container.metronomeEngine.setBpm(clamped)
        viewModelScope.launch {
            container.settingsRepository.update { it.copy(metronomeBpm = clamped) }
        }
    }

    fun adjustBpm(delta: Int) = setBpm(_state.value.bpm + delta)

    fun tapTempo() {
        val now = System.currentTimeMillis()
        val times = (_state.value.tapTimesMs + now).takeLast(6)
        _state.update { it.copy(tapTimesMs = times) }
        if (times.size >= 2) {
            val intervals = times.zipWithNext { a, b -> b - a }.filter { it in 150..2000 }
            if (intervals.isNotEmpty()) {
                setBpm(MetronomeEngine.tapTempoBpm(intervals))
            }
        }
    }

    fun setBeatsPerBar(beats: Int) {
        _state.update { it.copy(beatsPerBar = beats) }
        if (_state.value.metronomePlaying) restartMetronome()
    }

    fun setSubdivision(sub: Subdivision) {
        _state.update { it.copy(subdivision = sub) }
        if (_state.value.metronomePlaying) restartMetronome()
    }

    fun setSoundEnabled(enabled: Boolean) {
        _state.update { it.copy(soundEnabled = enabled) }
        if (_state.value.metronomePlaying) restartMetronome()
    }

    fun setHapticsEnabled(enabled: Boolean) {
        _state.update { it.copy(hapticsEnabled = enabled) }
        viewModelScope.launch {
            container.settingsRepository.update { it.copy(hapticsEnabled = enabled) }
        }
    }

    fun toggleMetronome() {
        if (_state.value.metronomePlaying) stopMetronome() else startMetronome()
    }

    fun startMetronome() {
        val s = _state.value
        container.metronomeEngine.start(
            MetronomeConfig(
                bpm = s.bpm,
                beatsPerBar = s.beatsPerBar,
                subdivision = s.subdivision,
                soundEnabled = s.soundEnabled
            )
        )
    }

    fun stopMetronome() {
        container.metronomeEngine.stop()
    }

    private fun restartMetronome() = startMetronome()

    override fun onCleared() {
        stopListening()
        container.metronomeEngine.stop()
        super.onCleared()
    }
}
