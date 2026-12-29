package com.aiguitarcoach.ai

import com.aiguitarcoach.data.AppSettings
import com.aiguitarcoach.data.CoachLanguage
import com.aiguitarcoach.data.CoachPayload
import com.aiguitarcoach.data.PracticeSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface LlmEvent {
    data class Token(val text: String) : LlmEvent
    data class Done(val fullText: String, val tokensPerSecond: Double, val usedFallback: Boolean) : LlmEvent
    data class Error(val message: String) : LlmEvent
}

/**
 * Højniveau LLM-facade til UI:
 * - bruger llama.cpp via JNI når model er indlæst, med ægte token-streaming
 * - falder automatisk tilbage til CoachFallbackEngine ellers
 * - emitter tokens som Flow
 */
class LocalLlmEngine(
    private val fallback: CoachFallbackEngine = CoachFallbackEngine()
) {
    @Volatile
    private var loadedPath: String? = null

    private val _loadedModelName = MutableStateFlow<String?>(null)
    val loadedModelName: StateFlow<String?> = _loadedModelName.asStateFlow()

    val isModelLoaded: Boolean get() = loadedPath != null && File(loadedPath!!).exists()
    val bridgeAvailable: Boolean get() = NativeLlamaBridge.isAvailable()

    suspend fun loadModel(path: String, settings: AppSettings): Result<Unit> =
        withContext(Dispatchers.IO) {
            val file = File(path)
            if (!file.exists()) return@withContext Result.failure(IllegalStateException("Modelfil findes ikke: $path"))
            if (!NativeLlamaBridge.isAvailable()) {
                return@withContext Result.failure(IllegalStateException("Native bibliotek libguitar_llm.so ikke tilgængelig"))
            }
            // 0 = auto: native vælger performance-kerner til decode + alle kerner til prefill.
            val threads = settings.cpuThreads.coerceIn(0, 16)
            val code = NativeLlamaBridge.loadModel(path, settings.contextSize, threads)
            if (code != 0) {
                Result.failure(IllegalStateException("llama.cpp afviste modellen (kode $code)."))
            } else {
                loadedPath = path
                _loadedModelName.value = file.name
                Result.success(Unit)
            }
        }

    fun unloadModel() {
        NativeLlamaBridge.cancelGeneration()
        NativeLlamaBridge.unloadModel()
        loadedPath = null
        _loadedModelName.value = null
    }

    fun cancel() = NativeLlamaBridge.cancelGeneration()

    fun generate(
        userText: String,
        language: CoachLanguage,
        payload: CoachPayload?,
        recentSessions: List<PracticeSession>,
        settings: AppSettings
    ): Flow<LlmEvent> {
        if (isModelLoaded && NativeLlamaBridge.isAvailable()) {
            return callbackFlow {
                val prompt = PromptBuilder.buildPromptString(language, userText, payload, recentSessions)
                val startedAt = System.currentTimeMillis()
                val builder = StringBuilder()
                var tokenCount = 0
                // Buffer små stykker og send videre til UI ved linjeskift / ≥96 tegn /
                // ≥40 ms, så hurtig native streaming ikke recomposer chat-boblen pr. token.
                val pending = StringBuilder()
                var lastFlushMs = System.nanoTime() / 1_000_000
                val job = launch(Dispatchers.IO) {
                    val code = NativeLlamaBridge.generate(prompt, settings.maxTokens, settings.temperature) { piece ->
                        synchronized(builder) { builder.append(piece) }
                        tokenCount++
                        pending.append(piece)
                        val nowMs = System.nanoTime() / 1_000_000
                        if (piece.endsWith("\n") || pending.length >= 96 || nowMs - lastFlushMs >= 40) {
                            val out = pending.toString()
                            pending.setLength(0)
                            lastFlushMs = nowMs
                            if (out.isNotEmpty()) trySend(LlmEvent.Token(out))
                        }
                    }
                    if (pending.isNotEmpty()) {
                        trySend(LlmEvent.Token(pending.toString()))
                        pending.setLength(0)
                    }
                    val full: String
                    synchronized(builder) { full = builder.toString() }
                    if (code >= 0 && full.isNotBlank()) {
                        val elapsedSec = ((System.currentTimeMillis() - startedAt) / 1000.0).coerceAtLeast(0.1)
                        val tps = NativeLlamaBridge.tokensPerSecond().takeIf { it > 0 } ?: (tokenCount / elapsedSec)
                        trySend(LlmEvent.Done(full, tps, usedFallback = false))
                    } else {
                        // Native fejl → regel-baseret fallback.
                        val text = fallback.respond(userText, payload, recentSessions, language)
                        text.split(Regex("(?<=\\s)")).filter { it.isNotEmpty() }.forEach { chunk ->
                            trySend(LlmEvent.Token(chunk))
                        }
                        trySend(LlmEvent.Done(text, 0.0, usedFallback = true))
                    }
                    close()
                }
                awaitClose {
                    job.cancel()
                    NativeLlamaBridge.cancelGeneration()
                }
            }.flowOn(Dispatchers.Default)
        }
        // Basis-mode (virker fra første installering, også uden model).
        return kotlinx.coroutines.flow.flow {
            val text = fallback.respond(userText, payload, recentSessions, language)
            text.split(Regex("(?<=\\s)")).filter { it.isNotEmpty() }.forEach { chunk ->
                emit(LlmEvent.Token(chunk))
            }
            emit(LlmEvent.Done(text, 0.0, usedFallback = true))
        }.flowOn(Dispatchers.Default)
    }

    fun runtimeInfo(): String = NativeLlamaBridge.runtimeInfo()

    fun runtimeStats(): LlmRuntimeStats? = NativeLlamaBridge.runtimeStats()
}
