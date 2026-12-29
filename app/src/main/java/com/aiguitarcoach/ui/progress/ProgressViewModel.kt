package com.aiguitarcoach.ui.progress

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aiguitarcoach.data.Exercise
import com.aiguitarcoach.data.PracticeSession
import com.aiguitarcoach.data.WeakTransition
import com.aiguitarcoach.di.AppContainer
import com.aiguitarcoach.domain.TabParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar

data class WeakPoint(
    val exerciseId: String,
    val exerciseTitle: String,
    val transition: WeakTransition,
    val totalMisses: Int
)

data class ProgressUiState(
    val sessions: List<PracticeSession> = emptyList(),
    val exercises: List<Exercise> = emptyList(),
    val selectedExerciseId: String? = null,
    val chartValues: List<Int> = emptyList(),
    val weekMinutes: Int = 0,
    val streakDays: Int = 0,
    val totalSessions: Int = 0,
    val weakPoints: List<WeakPoint> = emptyList(),
    val showImportSheet: Boolean = false,
    val exportJson: String? = null,
    val statusMessage: String? = null,
    val isLoading: Boolean = true
)

class ProgressViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(ProgressUiState())
    val state: StateFlow<ProgressUiState> = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true) }
            val sessions = container.database.recentSessions(200)
            val exercises = container.exerciseRepository.allExercises()
            val selected = _state.value.selectedExerciseId
                ?: sessions.firstOrNull()?.exerciseId
                ?: exercises.firstOrNull()?.id
            val chart = if (selected != null) {
                container.database.sessionsForExercise(selected, 100)
                    .sortedBy { it.timestamp }
                    .map { it.achievedBpm }
            } else emptyList()
            _state.update {
                it.copy(
                    sessions = sessions.take(10),
                    exercises = exercises,
                    selectedExerciseId = selected,
                    chartValues = chart,
                    weekMinutes = weekMinutes(sessions),
                    streakDays = streak(sessions),
                    totalSessions = sessions.size,
                    weakPoints = aggregateWeak(sessions),
                    isLoading = false
                )
            }
        }
    }

    fun selectExercise(id: String) {
        _state.update { it.copy(selectedExerciseId = id) }
        viewModelScope.launch {
            val chart = container.database.sessionsForExercise(id, 100)
                .sortedBy { it.timestamp }.map { it.achievedBpm }
            _state.update { it.copy(chartValues = chart) }
        }
    }

    fun setShowImport(show: Boolean) = _state.update { it.copy(showImportSheet = show) }

    fun importTabText(text: String, title: String) {
        viewModelScope.launch {
            val exercise = TabParser.parseToExercise(text, title)
            if (exercise == null) {
                _state.update { it.copy(statusMessage = "Kunne ikke læse tab-teksten. Tjek formatet (e B G D A E).") }
                return@launch
            }
            container.exerciseRepository.addCustomExercise(exercise)
            _state.update { it.copy(showImportSheet = false, statusMessage = "Øvelse importeret: ${exercise.title}") }
            refresh()
        }
    }

    fun importJsonText(text: String) {
        viewModelScope.launch {
            try {
                val trimmed = text.trim()
                val exercises = if (trimmed.startsWith("{")) {
                    runCatching { container.exerciseRepository.parsePack(trimmed) }
                        .getOrElse { listOf(container.exerciseRepository.parseExercise(org.json.JSONObject(trimmed))) }
                } else emptyList()
                if (exercises.isEmpty()) {
                    _state.update { it.copy(statusMessage = "JSON indeholdt ingen øvelser.") }
                    return@launch
                }
                exercises.forEach { container.exerciseRepository.addCustomExercise(it) }
                _state.update { it.copy(showImportSheet = false, statusMessage = "${exercises.size} øvelse(r) importeret.") }
                refresh()
            } catch (e: Exception) {
                _state.update { it.copy(statusMessage = "Import fejlede: ${e.message}") }
            }
        }
    }

    fun buildExport() {
        viewModelScope.launch {
            val all = container.exerciseRepository.allExercises()
            _state.update { it.copy(exportJson = container.exerciseRepository.exportAllJson(all)) }
        }
    }

    fun clearExport() = _state.update { it.copy(exportJson = null) }

    fun resetHistory() {
        viewModelScope.launch {
            container.database.deleteAllSessions()
            _state.update { it.copy(statusMessage = "Historik nulstillet.") }
            refresh()
        }
    }

    fun clearStatus() = _state.update { it.copy(statusMessage = null) }

    private fun weekMinutes(sessions: List<PracticeSession>): Int {
        val weekAgo = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
        val count = sessions.count { it.timestamp >= weekAgo }
        // Et pas estimeres til 10 minutter (dagens pas-format).
        return count * 10
    }

    private fun streak(sessions: List<PracticeSession>): Int {
        if (sessions.isEmpty()) return 0
        val days = sessions.map { dayStart(it.timestamp) }.toSortedSet(compareByDescending { it })
        var streak = 0
        var expected = dayStart(System.currentTimeMillis())
        // Tillad at streak starter i går, hvis intet pas endnu i dag.
        if (expected !in days) expected -= 24L * 60 * 60 * 1000
        for (day in days) {
            if (day == expected) {
                streak++
                expected -= 24L * 60 * 60 * 1000
            } else break
        }
        return streak
    }

    private fun dayStart(timeMs: Long): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = timeMs }
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun aggregateWeak(sessions: List<PracticeSession>): List<WeakPoint> {
        data class Key(val exerciseId: String, val title: String, val t: WeakTransition)
        val map = linkedMapOf<String, Pair<Key, Int>>()
        sessions.forEach { s ->
            s.weakTransitions.forEach { t ->
                val key = "${s.exerciseId}:${t.fromString}:${t.fromFret}>${t.toString}:${t.toFret}"
                val existing = map[key]
                map[key] = Key(s.exerciseId, s.exerciseTitle, t) to ((existing?.second ?: 0) + t.misses)
            }
        }
        return map.values.sortedByDescending { it.second }.take(5).map { (key, total) ->
            WeakPoint(key.exerciseId, key.title, key.t, total)
        }
    }
}
