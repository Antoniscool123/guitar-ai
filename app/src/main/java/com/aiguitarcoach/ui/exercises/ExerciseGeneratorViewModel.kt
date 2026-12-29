package com.aiguitarcoach.ui.exercises

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aiguitarcoach.ai.ExerciseGenerateResult
import com.aiguitarcoach.ai.ExerciseRequest
import com.aiguitarcoach.ai.FallbackExerciseBuilder
import com.aiguitarcoach.data.CoachLanguage
import com.aiguitarcoach.data.Exercise
import com.aiguitarcoach.data.ExerciseCategory
import com.aiguitarcoach.data.Tuning
import com.aiguitarcoach.di.AppContainer
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class GeneratorPhase { FORM, GENERATING, PREVIEW, ERROR }

data class GeneratorUiState(
    val sheetOpen: Boolean = false,
    val wish: String = "",
    val focus: ExerciseCategory? = null,
    val difficulty: Int = 2,
    val bars: Int = 4,
    val startBpm: Int = 80,
    val baseOnLastSession: Boolean = false,
    val hasLastSession: Boolean = false,
    val phase: GeneratorPhase = GeneratorPhase.FORM,
    val generated: Exercise? = null,
    val isOffline: Boolean = false,
    val errorMessage: String? = null,
    val hasKeyHint: Boolean = false
)

/**
 * Delt state for AI-øvelsesgeneratoren (Øv-skærmen + Coach-chatten).
 * Genererer via AppContainer.exerciseGenerator (cloud, ikke-streamende) og
 * kan til enhver tid falde tilbage til en deterministisk offline-øvelse.
 */
class ExerciseGeneratorViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(GeneratorUiState())
    val state: StateFlow<GeneratorUiState> = _state.asStateFlow()

    private var generateJob: Job? = null
    private var language: CoachLanguage = CoachLanguage.DANSK

    init {
        viewModelScope.launch {
            container.settingsRepository.settingsFlow.collect { settings ->
                language = settings.coachLanguage
            }
        }
    }

    fun open(wish: String? = null) {
        val hasSession = container.database.recentSessions(1).isNotEmpty()
        val last = if (hasSession) container.database.recentSessions(1).firstOrNull() else null
        val suggestedBpm = last?.achievedBpm?.coerceIn(40, 220) ?: _state.value.startBpm
        _state.update { current ->
            current.copy(
                sheetOpen = true,
                phase = GeneratorPhase.FORM,
                generated = null,
                isOffline = false,
                errorMessage = null,
                wish = wish?.takeIf { it.isNotBlank() } ?: current.wish,
                hasLastSession = hasSession,
                baseOnLastSession = hasSession && current.baseOnLastSession,
                startBpm = suggestedBpm
            )
        }
    }

    fun close() {
        cancelGeneration()
        _state.update { it.copy(sheetOpen = false, phase = GeneratorPhase.FORM, generated = null, errorMessage = null) }
    }

    fun onWishChange(value: String) = _state.update { it.copy(wish = value) }
    fun selectFocus(category: ExerciseCategory?) = _state.update { it.copy(focus = category) }
    fun selectDifficulty(value: Int) = _state.update { it.copy(difficulty = value.coerceIn(1, 5)) }
    fun selectBars(value: Int) = _state.update { it.copy(bars = value) }
    fun selectStartBpm(value: Int) = _state.update { it.copy(startBpm = value.coerceIn(40, 220)) }
    fun setBaseOnLastSession(enabled: Boolean) = _state.update { it.copy(baseOnLastSession = enabled) }

    private fun currentRequest(): ExerciseRequest {
        val s = _state.value
        return ExerciseRequest(
            wish = s.wish.trim(),
            focus = s.focus,
            difficulty = s.difficulty,
            bars = s.bars,
            startBpm = s.startBpm,
            tuning = Tuning.STANDARD
        )
    }

    fun generate() {
        if (_state.value.phase == GeneratorPhase.GENERATING) return
        val request = currentRequest()
        _state.update { it.copy(phase = GeneratorPhase.GENERATING, errorMessage = null) }
        generateJob?.cancel()
        generateJob = viewModelScope.launch {
            val lastSession = if (_state.value.baseOnLastSession) {
                container.database.recentSessions(1).firstOrNull()
            } else {
                null
            }
            when (val result = container.exerciseGenerator.generate(request, language, lastSession)) {
                is ExerciseGenerateResult.Success -> {
                    _state.update {
                        it.copy(
                            phase = GeneratorPhase.PREVIEW,
                            generated = result.exercise,
                            isOffline = false,
                            errorMessage = null
                        )
                    }
                }
                ExerciseGenerateResult.NotConfigured -> {
                    _state.update {
                        it.copy(
                            phase = GeneratorPhase.ERROR,
                            errorMessage = "NO_KEY",
                            hasKeyHint = true
                        )
                    }
                }
                is ExerciseGenerateResult.Failed -> {
                    _state.update {
                        it.copy(
                            phase = GeneratorPhase.ERROR,
                            errorMessage = result.message,
                            hasKeyHint = false
                        )
                    }
                }
                ExerciseGenerateResult.Cancelled -> {
                    _state.update { it.copy(phase = GeneratorPhase.FORM, errorMessage = null) }
                }
            }
        }
    }

    fun cancelGeneration() {
        generateJob?.cancel()
        generateJob = null
        container.cloudLlmEngine.cancelGeneration()
        if (_state.value.phase == GeneratorPhase.GENERATING) {
            _state.update { it.copy(phase = GeneratorPhase.FORM, errorMessage = null) }
        }
    }

    fun useOfflineFallback() {
        val exercise = FallbackExerciseBuilder.build(currentRequest(), language)
        _state.update {
            it.copy(
                phase = GeneratorPhase.PREVIEW,
                generated = exercise,
                isOffline = true,
                errorMessage = null
            )
        }
    }

    fun regenerate() {
        _state.update { it.copy(generated = null, isOffline = false, errorMessage = null) }
        generate()
    }

    /** Gemmer den genererede øvelse i custom_exercises og kalder onDone (åbn i Øv). */
    fun saveAndPractice(onDone: (Exercise) -> Unit) {
        val exercise = _state.value.generated ?: return
        viewModelScope.launch {
            container.exerciseRepository.addCustomExercise(exercise)
            _state.update { it.copy(sheetOpen = false, phase = GeneratorPhase.FORM, generated = null, isOffline = false) }
            onDone(exercise)
        }
    }

    override fun onCleared() {
        cancelGeneration()
        super.onCleared()
    }
}

/** Fejl-nøgle der oversættes i UI'et (så ViewModel'en ikke behøver Context). */
const val GENERATOR_ERROR_NO_KEY = "NO_KEY"

object GeneratorStrings {
    const val NO_KEY_RES = R.string.gen_error_no_key
}
