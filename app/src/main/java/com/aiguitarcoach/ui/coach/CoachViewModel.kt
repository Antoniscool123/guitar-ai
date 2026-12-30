package com.aiguitarcoach.ui.coach

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aiguitarcoach.ai.CloudProviderPreset
import com.aiguitarcoach.ai.LlmEvent
import com.aiguitarcoach.ai.LlmMessage
import com.aiguitarcoach.ai.PromptBuilder
import com.aiguitarcoach.data.AppSettings
import com.aiguitarcoach.data.ChatMessage
import com.aiguitarcoach.data.CoachPayload
import com.aiguitarcoach.data.Exercise
import com.aiguitarcoach.data.PracticeSession
import com.aiguitarcoach.di.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

data class CoachUiState(
    val messages: List<ChatMessage> = emptyList(),
    val input: String = "",
    val isStreaming: Boolean = false,
    val streamingText: String = "",
    val settings: AppSettings = AppSettings(),
    val modelName: String? = null,
    val cloudReady: Boolean = false,
    val primaryProviderId: String = CloudProviderPreset.GEMINI.id,
    val lastSession: PracticeSession? = null,
    val todaysExercise: Exercise? = null,
    val todaysTargetBpm: Int = 0,
    val todaysLastBpm: Int? = null,
    val attachLastSession: Boolean = false,
    val debugLine: String? = null,
    val pendingExerciseWish: String? = null
)

class CoachViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(CoachUiState(cloudReady = container.cloudLlmEngine.cloudReady.value))
    val state: StateFlow<CoachUiState> = _state.asStateFlow()

    private var generationJob: kotlinx.coroutines.Job? = null

    init {
        viewModelScope.launch {
            container.settingsRepository.settingsFlow.collect { settings ->
                _state.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            container.cloudLlmEngine.activeModelLabel.collect { label ->
                _state.update { it.copy(modelName = label, cloudReady = label != null) }
            }
        }
        viewModelScope.launch {
            container.cloudConfigRepository.state.collect { cloud ->
                _state.update { it.copy(primaryProviderId = cloud.primaryProviderId) }
            }
        }
        refreshFromDb()
    }

    fun refreshFromDb() {
        viewModelScope.launch {
            val messages = container.database.recentChatMessages()
            val sessions = container.database.recentSessions(5)
            val exercises = container.exerciseRepository.loadStarterPack()
            // "Dagens pas": øvelsen bag seneste session, ellers Power Chord Fundament / første.
            val todays = sessions.firstOrNull()?.let { s -> exercises.firstOrNull { it.id == s.exerciseId } }
                ?: exercises.firstOrNull { it.id == "power_chord_fundament" }
                ?: exercises.firstOrNull()
            val record = todays?.let { container.database.recordFor(it.id) }
            _state.update {
                it.copy(
                    messages = messages,
                    lastSession = sessions.firstOrNull(),
                    todaysExercise = todays,
                    todaysTargetBpm = todays?.targetBpm ?: 0,
                    todaysLastBpm = record?.maxCleanBpm
                )
            }
        }
    }

    fun onInputChange(value: String) = _state.update { it.copy(input = value) }

    fun toggleAttachLastSession() =
        _state.update { it.copy(attachLastSession = !it.attachLastSession) }

    fun sendSuggestion(text: String) {
        _state.update { it.copy(input = text) }
        send()
    }

    fun askAboutSession(session: PracticeSession) {
        val payload = PromptBuilder.payloadFromSession(session)
        send(text = "Giv mig coaching på min sidste session: ${session.exerciseTitle}.", payload = payload)
    }

    fun send() {
        val current = _state.value
        val text = current.input.trim()
        if (text.isEmpty() || current.isStreaming) return
        val payload = if (current.attachLastSession) current.lastSession?.let { PromptBuilder.payloadFromSession(it) } else null
        send(text = text, payload = payload)
    }

    private fun send(text: String, payload: CoachPayload?) {
        val userMsg = ChatMessage(id = UUID.randomUUID().toString(), isUser = true, content = text)
        _state.update {
            it.copy(
                messages = it.messages + userMsg,
                input = "",
                isStreaming = true,
                streamingText = "",
                attachLastSession = false,
                debugLine = null
            )
        }
        container.database.insertChatMessage(userMsg)

        // "Lav en øvelse ..." → åbn AI-øvelsesgeneratoren i stedet for et chat-svar.
        if (payload == null && isExerciseRequest(text)) {
            _state.update { it.copy(pendingExerciseWish = text, isStreaming = false) }
            return
        }

        val settings = _state.value.settings
        val recent = container.database.recentSessions(5)
        // Seneste chat-turer med til provideren (max 8 håndhæves i PromptBuilder).
        // Brugerens netop indsendte besked ligger sidst i state og udelades her —
        // den tilføjes som aktuel bruger-besked i PromptBuilder.
        val history = _state.value.messages.dropLast(1).takeLast(8).map { msg ->
            LlmMessage(role = if (msg.isUser) "user" else "assistant", content = msg.content)
        }
        generationJob?.cancel()
        generationJob = viewModelScope.launch {
            val builder = StringBuilder()
            var doneText: String? = null
            var usedFallback = true
            var tps = 0.0
            try {
                container.cloudLlmEngine.generate(text, settings.coachLanguage, payload, recent, settings, history)
                    .collect { event ->
                        when (event) {
                            is LlmEvent.Token -> {
                                builder.append(event.text)
                                _state.update { it.copy(streamingText = builder.toString()) }
                            }
                            is LlmEvent.Done -> {
                                doneText = event.fullText
                                usedFallback = event.usedFallback
                                tps = event.tokensPerSecond
                            }
                            is LlmEvent.Error -> { /* afsluttes med fallback-tekst nedenfor */ }
                        }
                    }
            } catch (_: Exception) {
                // Annulleret eller fejl → brug det vi nåede at streame.
            }
            // Tom Done (0 tegn fra skyen) må aldrig blive en tom boble:
            // brug det streamede, og ellers den lokale basis-coach som sidste udvej.
            val finalText = doneText?.takeIf { it.isNotBlank() }
                ?: builder.toString().takeIf { it.isNotBlank() }
                ?: container.coachFallbackEngine.respond(text, payload, recent, settings.coachLanguage)
            val debug = if (settings.showDebugStats) buildDebugLine(tps, usedFallback, settings) else null
            val aiMsg = ChatMessage(
                id = UUID.randomUUID().toString(),
                isUser = false,
                content = finalText,
                debug = debug
            )
            container.database.insertChatMessage(aiMsg)
            _state.update {
                it.copy(
                    messages = it.messages + aiMsg,
                    isStreaming = false,
                    streamingText = "",
                    debugLine = debug
                )
            }
        }
    }

    private fun buildDebugLine(tps: Double, usedFallback: Boolean, settings: AppSettings): String {
        val da = Locale("da", "DK")
        fun fmt(v: Double): String = String.format(da, "%.1f", v).replace(".", ",")
        val tpsText = if (tps > 0) fmt(tps) else "—"
        val ramText = try {
            val info = container.modelManager.deviceInfo()
            fmt(info.availableRamGb) + " GB RAM"
        } catch (_: Exception) { "— GB RAM" }
        // Hastighedsdetaljer fra seneste cloud-generering (TTFT + tok/s).
        val stats = if (usedFallback) null else try {
            container.cloudLlmEngine.runtimeStats()
        } catch (_: Exception) { null }
        val mode = if (usedFallback) "basis" else (stats?.providerName ?: "skyen")
        val base = "$tpsText tok/s · $ramText · $mode"
        val speed = if (stats != null && stats.ttftMs > 0) {
            " · TTFT ${fmt(stats.ttftMs / 1000.0)}s"
        } else ""
        return base + speed
    }

    fun stopStreaming() {
        generationJob?.cancel()
        container.cloudLlmEngine.cancel()
        _state.update { it.copy(isStreaming = false, streamingText = "") }
    }

    override fun onCleared() {
        container.cloudLlmEngine.cancel()
        super.onCleared()
    }

    fun consumePendingExerciseWish() = _state.update { it.copy(pendingExerciseWish = null) }

    companion object {
        private val exerciseRequestRegex =
            Regex("""(?i)(lav|make|create|generer|generate|byg|build).{0,60}(øvelse|exercise|drill|opgave)""")

        fun isExerciseRequest(text: String): Boolean =
            exerciseRequestRegex.containsMatchIn(text)
    }
}
