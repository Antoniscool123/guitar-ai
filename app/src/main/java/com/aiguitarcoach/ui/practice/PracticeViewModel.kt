package com.aiguitarcoach.ui.practice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aiguitarcoach.audio.AudioFrame
import com.aiguitarcoach.audio.ChordMatcher
import com.aiguitarcoach.audio.MetronomeEngine
import com.aiguitarcoach.audio.MetronomeConfig
import com.aiguitarcoach.audio.OnsetDetector
import com.aiguitarcoach.audio.YinPitchDetector
import com.aiguitarcoach.data.AppSettings
import com.aiguitarcoach.data.Exercise
import com.aiguitarcoach.data.ExerciseCategory
import com.aiguitarcoach.data.ExerciseRecord
import com.aiguitarcoach.data.PracticeSession
import com.aiguitarcoach.data.TimingBias
import com.aiguitarcoach.di.AppContainer
import com.aiguitarcoach.domain.DetectedNote
import com.aiguitarcoach.domain.PitchMath
import com.aiguitarcoach.domain.PracticeSessionEngine
import com.aiguitarcoach.domain.SpeedRampController
import com.aiguitarcoach.ui.components.NoteVisualState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class PracticeMode { LIBRARY, LIVE }

data class PracticeUiState(
    val mode: PracticeMode = PracticeMode.LIBRARY,
    val exercises: List<Exercise> = emptyList(),
    val records: Map<String, ExerciseRecord> = emptyMap(),
    val selectedCategory: ExerciseCategory = ExerciseCategory.ALL,
    val currentExercise: Exercise? = null,
    val bpm: Int = 80,
    val isPlaying: Boolean = false,
    val autoBpmEnabled: Boolean = true,
    val loopWeakEnabled: Boolean = false,
    val currentBeat: Float = 0f,
    val activeNoteIndex: Int = 0,
    val noteStates: Map<Int, NoteVisualState> = emptyMap(),
    val accuracyPct: Double = 0.0,
    val avgTimingMs: Double = 0.0,
    val timingBias: TimingBias = TimingBias.PRECISE,
    val lastPitchLabel: String? = null,
    val lastConfidencePct: Int = 0,
    val levelDb: Double = -120.0,
    val micGranted: Boolean = false,
    val suggestion: String? = null,
    val completedSession: PracticeSession? = null,
    val settings: AppSettings = AppSettings(),
    val customIds: Set<String> = emptySet(),
    val isLoading: Boolean = true
)

class PracticeViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(PracticeUiState())
    val state: StateFlow<PracticeUiState> = _state.asStateFlow()

    private val ramp = SpeedRampController()
    private val detectedNotes = mutableListOf<DetectedNote>()
    private var yin: YinPitchDetector? = null
    private var yinSampleRate: Int = -1
    private var onset: OnsetDetector? = null
    private var chordMatcher: ChordMatcher? = null

    private var tickerJob: Job? = null
    private var libraryJob: Job? = null
    private var sessionStartElapsedMs: Long = 0L
    private var accumulatedBeforePauseMs: Long = 0L
    private var lastMidi: Int = -1
    private var lastOnsetTimeMs: Long = -1_000L

    init {
        viewModelScope.launch {
            container.settingsRepository.settingsFlow.collect { settings ->
                _state.update { it.copy(settings = settings) }
            }
        }
        loadLibrary()
    }

    fun loadLibrary() {
        libraryJob?.cancel()
        libraryJob = viewModelScope.launch {
            _state.update { it.copy(isLoading = true) }
            container.exerciseRepository.refreshCustomExercises()
            val starter = container.exerciseRepository.loadStarterPack()
            // Reaktiv katalog-fletning: indbyggede + brugerens egne (custom_exercises).
            container.exerciseRepository.customExercisesFlow.collect { customs ->
                val exercises = (starter + customs).distinctBy { it.id }
                val records = exercises.mapNotNull { ex ->
                    container.database.recordFor(ex.id)?.let { ex.id to it }
                }.toMap()
                _state.update {
                    it.copy(
                        exercises = exercises,
                        records = records,
                        customIds = customs.map { c -> c.id }.toSet(),
                        isLoading = false
                    )
                }
            }
        }
    }

    /** Sletter en af brugerens egne øvelser (flowet opdaterer listen automatisk). */
    fun deleteCustomExercise(exercise: Exercise) {
        viewModelScope.launch {
            container.exerciseRepository.deleteCustomExercise(exercise.id)
        }
    }

    fun selectCategory(category: ExerciseCategory) =
        _state.update { it.copy(selectedCategory = category) }

    fun setMicGranted(granted: Boolean) {
        _state.update { it.copy(micGranted = granted) }
        if (granted && _state.value.mode == PracticeMode.LIVE && !_state.value.isPlaying && _state.value.currentExercise != null) {
            startPlayback()
        }
    }

    /** Start en øvelse direkte (fra bibliotek eller Coach "Start øvelse"). */
    fun startExercise(exercise: Exercise) {
        stopEngines()
        detectedNotes.clear()
        accumulatedBeforePauseMs = 0L
        lastMidi = -1
        val saved = container.database.recordFor(exercise.id)?.maxCleanBpm
        ramp.reset(exercise.targetBpm, saved)
        _state.update {
            it.copy(
                mode = PracticeMode.LIVE,
                currentExercise = exercise,
                bpm = ramp.currentBpm,
                currentBeat = 0f,
                activeNoteIndex = 0,
                noteStates = emptyMap(),
                accuracyPct = 0.0,
                avgTimingMs = 0.0,
                timingBias = TimingBias.PRECISE,
                lastPitchLabel = null,
                lastConfidencePct = 0,
                completedSession = null,
                suggestion = null,
                isPlaying = false
            )
        }
        if (_state.value.micGranted) startPlayback()
    }

    fun backToLibrary() {
        stopEngines()
        _state.update { it.copy(mode = PracticeMode.LIBRARY, isPlaying = false, completedSession = null) }
        loadLibrary()
    }

    fun togglePlayPause() {
        if (_state.value.isPlaying) pausePlayback() else startPlayback()
    }

    fun setBpmManual(bpm: Int) {
        val ex = _state.value.currentExercise ?: return
        ramp.setBpm(bpm, ex.targetBpm)
        _state.update { it.copy(bpm = ramp.currentBpm) }
        if (_state.value.isPlaying) restartMetronome()
    }

    fun adjustBpm(delta: Int) {
        val ex = _state.value.currentExercise ?: return
        ramp.adjust(delta, ex.targetBpm)
        _state.update { it.copy(bpm = ramp.currentBpm) }
        if (_state.value.isPlaying) restartMetronome()
    }

    fun setAutoBpm(enabled: Boolean) = _state.update { it.copy(autoBpmEnabled = enabled) }
    fun setLoopWeak(enabled: Boolean) = _state.update { it.copy(loopWeakEnabled = enabled) }

    fun pauseFromLifecycle() {
        if (_state.value.isPlaying) pausePlayback()
    }

    fun dismissCompleted() = _state.update { it.copy(completedSession = null) }

    fun repeatExercise() {
        val ex = _state.value.currentExercise ?: return
        startExercise(ex)
    }

    // ---------- Playback / audio ----------

    private fun startPlayback() {
        val ex = _state.value.currentExercise ?: return
        val totalBeats = ex.totalBeats.coerceAtLeast(1f)
        sessionStartElapsedMs = System.currentTimeMillis() - accumulatedBeforePauseMs
        container.audioCaptureEngine.start { frame -> onAudioFrame(frame) }
        // Detektorer oprettes EFTER start(), så de bruger engine'ens faktiske
        // (native) sample rate — ellers ville frekvensestimater være ~9 % forkerte
        // på 48 kHz-enheder, hvis standarden 44100 blev brugt.
        val actualRate = container.audioCaptureEngine.sampleRate.takeIf { it > 0 } ?: 44100
        yin = YinPitchDetector(sampleRate = actualRate)
        onset = OnsetDetector(sampleRate = actualRate)
        chordMatcher = ChordMatcher(sampleRate = actualRate)
        _state.value.settings.let { /* indstillinger læses live fra state ved frames */ }
        restartMetronome()

        _state.update { it.copy(isPlaying = true) }
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            var lastEvalAt = 0L
            while (true) {
                delay(50)
                if (!_state.value.isPlaying) break
                val now = System.currentTimeMillis()
                val elapsedMs = now - sessionStartElapsedMs
                val bpm = _state.value.bpm.coerceAtLeast(1)
                var beat = (elapsedMs * bpm / 60_000f)
                val loop = _state.value.loopWeakEnabled
                if (beat >= totalBeats) {
                    if (loop) {
                        // Loop de to svageste takter: genstart fra beat 0 i praksis.
                        sessionStartElapsedMs = now
                        beat = 0f
                    } else {
                        finishSession()
                        break
                    }
                }
                val activeIdx = ex.notes.indexOfFirst { it.beat >= beat - 0.01f }.takeIf { it >= 0 } ?: ex.notes.lastIndex
                _state.update { it.copy(currentBeat = beat, activeNoteIndex = activeIdx) }
                if (now - lastEvalAt > 400) {
                    lastEvalAt = now
                    refreshLiveMetrics(ex, beat)
                }
            }
        }
    }

    private fun restartMetronome() {
        val bpm = _state.value.bpm
        container.metronomeEngine.start(
            MetronomeConfig(
                bpm = bpm,
                beatsPerBar = 4,
                soundEnabled = true
            )
        )
    }

    private fun pausePlayback() {
        accumulatedBeforePauseMs = System.currentTimeMillis() - sessionStartElapsedMs
        stopEngines()
    }

    private fun stopEngines() {
        tickerJob?.cancel()
        tickerJob = null
        container.audioCaptureEngine.stop()
        container.metronomeEngine.stop()
        _state.update { it.copy(isPlaying = false) }
    }

    private fun onAudioFrame(frame: AudioFrame) {
        val settings = _state.value.settings
        val level = frame.rmsDb + (settingsLevelBoost(settings.inputSensitivity))
        _state.update { it.copy(levelDb = level) }
        if (frame.rmsDb < settings.noiseGateDb) return

        val sampleRate = container.audioCaptureEngine.sampleRate.takeIf { it > 0 } ?: 44100
        val y = yin ?: YinPitchDetector(sampleRate = sampleRate).also { yin = it }
        val result = y.detect(frame.samples, 0, frame.length)
        val relativeMs = System.currentTimeMillis() - sessionStartElapsedMs + settings.latencyCalibrationMs

        if (result.isVoiced && result.frequencyHz > 0) {
            val midi = PitchMath.freqToMidi(result.frequencyHz)
            _state.update {
                it.copy(
                    lastPitchLabel = PitchMath.noteName(result.frequencyHz),
                    lastConfidencePct = (result.confidence * 100).toInt().coerceIn(0, 100)
                )
            }
            val ons = onset?.process(frame.samples, 0, frame.length, frame.sampleIndex.toInt())
            val isAttack = ons != null || midi != lastMidi
            if (isAttack && relativeMs - lastOnsetTimeMs > 90) {
                lastOnsetTimeMs = relativeMs
                lastMidi = midi
                synchronized(detectedNotes) {
                    detectedNotes.add(DetectedNote(midi, relativeMs, result.confidence))
                }
            }
        }
    }

    private fun settingsLevelBoost(sensitivity: Float): Double =
        if (sensitivity <= 0f) 0.0 else 20.0 * kotlin.math.log10(sensitivity.toDouble())

    private fun refreshLiveMetrics(exercise: Exercise, beat: Float) {
        val partial = exercise.notes.filter { it.beat <= beat + 0.01f }
        if (partial.isEmpty()) return
        val snapshot = synchronized(detectedNotes) { detectedNotes.toList() }
        val evaluation = PracticeSessionEngine.evaluate(
            notes = partial,
            detected = snapshot,
            bpm = _state.value.bpm,
            tuning = exercise.tuning,
            sessionStartMs = 0L
        )
        val states = computeNoteStates(exercise, beat, snapshot)
        _state.update {
            it.copy(
                accuracyPct = evaluation.accuracyPct,
                avgTimingMs = evaluation.avgTimingMs,
                timingBias = evaluation.timingBias,
                noteStates = states,
                lastPitchLabel = evaluation.lastPitchLabel ?: it.lastPitchLabel,
                lastConfidencePct = if (evaluation.lastPitchLabel != null) evaluation.lastConfidencePct else it.lastConfidencePct
            )
        }
    }

    private fun computeNoteStates(
        exercise: Exercise,
        currentBeat: Float,
        detected: List<DetectedNote>
    ): Map<Int, NoteVisualState> {
        val bpm = _state.value.bpm
        return exercise.notes.mapIndexed { index, note ->
            val expectedMs = PracticeSessionEngine.expectedTimeMs(note.beat, bpm)
            val targetMidi = PitchMath.midiForFret(note.string, note.fret, exercise.tuning)
            val match = detected.firstOrNull { abs(it.timeMs - expectedMs) <= 220 && it.midi == targetMidi }
            val state = when {
                match != null -> {
                    val offset = abs(match.timeMs - expectedMs)
                    if (offset <= 80) NoteVisualState.HIT else NoteVisualState.WARN
                }
                note.beat < currentBeat - 0.5f -> NoteVisualState.MISS
                note.beat in (currentBeat - 0.25f)..(currentBeat + 0.5f) -> NoteVisualState.ACTIVE
                else -> NoteVisualState.UPCOMING
            }
            index to state
        }.toMap()
    }

    private fun finishSession() {
        val ex = _state.value.currentExercise ?: return
        tickerJob?.cancel()
        container.audioCaptureEngine.stop()
        container.metronomeEngine.stop()
        val snapshot = synchronized(detectedNotes) { detectedNotes.toList() }
        val evaluation = PracticeSessionEngine.evaluate(
            notes = ex.notes,
            detected = snapshot,
            bpm = _state.value.bpm,
            tuning = ex.tuning,
            sessionStartMs = 0L
        )
        val achievedBpm = _state.value.bpm
        val isRecord = if (evaluation.accuracyPct >= ramp.accuracyThresholdPct) {
            container.exerciseRepository.saveRecordIfHigher(ex.id, achievedBpm)
        } else false

        val decision = if (_state.value.autoBpmEnabled) {
            ramp.onRunComplete(evaluation.accuracyPct, ex.targetBpm)
        } else null

        val session = PracticeSessionEngine.toSession(
            exerciseId = ex.id,
            exerciseTitle = ex.title,
            targetBpm = ex.targetBpm,
            achievedBpm = achievedBpm,
            evaluation = evaluation,
            isNewRecord = isRecord
        )
        container.database.insertSession(session)

        val suggestion = when {
            decision?.suggestSlower == true ->
                "Nøjagtigheden var under 60% — sænk tempoet lidt, eller loop de to svageste takter."
            decision?.bpmIncreased == true ->
                "Rent gennemspil — BPM øget til ${decision.newBpm}."
            evaluation.accuracyPct >= 85 ->
                "Stærkt pas ved ${achievedBpm} BPM. Næste gang: +5 BPM."
            else -> null
        }

        _state.update {
            it.copy(
                isPlaying = false,
                accuracyPct = evaluation.accuracyPct,
                avgTimingMs = evaluation.avgTimingMs,
                timingBias = evaluation.timingBias,
                noteStates = computeNoteStates(ex, ex.totalBeats, snapshot),
                bpm = decision?.newBpm ?: it.bpm,
                suggestion = suggestion,
                completedSession = session
            )
        }
    }

    override fun onCleared() {
        stopEngines()
        container.metronomeEngine.release()
        super.onCleared()
    }
}
