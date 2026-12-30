package com.aiguitarcoach.ai

import com.aiguitarcoach.data.AppSettings
import com.aiguitarcoach.data.CoachLanguage
import com.aiguitarcoach.data.CoachPayload
import com.aiguitarcoach.data.PracticeSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/** Én chat-besked til provideren (system/user/assistant). */
data class LlmMessage(val role: String, val content: String)

sealed interface LlmEvent {
    data class Token(val text: String) : LlmEvent
    data class Done(val fullText: String, val tokensPerSecond: Double, val usedFallback: Boolean) : LlmEvent
    data class Error(val message: String) : LlmEvent
}

/** Aktuelle motor-stats til debug-linje/indstillinger (cloud-udgave af den tidligere native statsmodel). */
data class LlmRuntimeStats(
    val configured: Boolean,
    val providerId: String,
    val providerName: String,
    val modelName: String,
    val tokensPerSec: Double,
    val ttftMs: Double,
    val prefillTokensPerSec: Double = 0.0,
    val lastError: String? = null
)

sealed interface CloudTestResult {
    data class Ok(val elapsedMs: Long) : CloudTestResult

    /** Ingen nøgle hverken i feltet eller gemt — sig det direkte, ikke "Ingen forbindelse". */
    data object NotConfigured : CloudTestResult

    /** Nøglepost findes, men kunne ikke dekrypteres (Keystore-fejl) — brugeren skal gemme igen. */
    data object KeyUnreadable : CloudTestResult

    data object MissingAccountId : CloudTestResult
    data object MissingConfig : CloudTestResult

    data class HttpError(
        val code: Int,
        val retryAfterSec: Long? = null,
        val errorBody: String? = null
    ) : CloudTestResult

    data class NetworkError(
        val message: String,
        val errorType: String = "NetworkError"
    ) : CloudTestResult
}

/** Resultat af ét ikke-streamende chat-kald (chatOnce). */
sealed interface ChatOnceResult {
    data class Success(val text: String, val finishReason: String?) : ChatOnceResult
    data class HttpFailure(val code: Int, val retryAfterSec: Long?) : ChatOnceResult
    data class NetworkFailure(val message: String) : ChatOnceResult
    data object NotConfigured : ChatOnceResult
    data object Cancelled : ChatOnceResult
}

// ─────────────────────────────────────────────────────────────────────────────
// SSE-parsing (OpenAI-kompatible providers). Ren og JVM-testbar.
// ─────────────────────────────────────────────────────────────────────────────

internal object SseParser {

    sealed interface Event {
        data class Delta(val text: String) : Event
        data object Done : Event
        data object Ignore : Event
        data class Error(val message: String) : Event
    }

    fun parseLine(line: String): Event {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith(":")) return Event.Ignore
        if (!trimmed.startsWith("data:")) return Event.Ignore
        val data = trimmed.substring(5).trim()
        if (data == "[DONE]") return Event.Done
        if (data.isEmpty()) return Event.Ignore
        return try {
            val obj = JSONObject(data)
            if (obj.has("error") && !obj.isNull("error")) {
                val errObj = obj.optJSONObject("error")
                val message = errObj?.optString("message").orEmpty()
                    .ifBlank { obj.optString("error") }
                    .ifBlank { "Ukendt provider-fejl" }
                return Event.Error(message)
            }
            val choices = obj.optJSONArray("choices") ?: return Event.Ignore
            if (choices.length() == 0) return Event.Ignore
            val first = choices.optJSONObject(0) ?: return Event.Ignore
            val deltaContent = first.optJSONObject("delta")?.optString("content").orEmpty()
            val content = if (deltaContent.isNotEmpty()) {
                deltaContent
            } else {
                first.optJSONObject("message")?.optString("content").orEmpty()
            }
            if (content.isEmpty()) Event.Ignore else Event.Delta(content)
        } catch (_: Exception) {
            Event.Ignore
        }
    }

    /** finish_reason fra et JSON-svar/-chunk (fx "length" ved afskåret output), eller null. */
    fun parseFinishReason(jsonText: String): String? = try {
        val obj = JSONObject(jsonText)
        val choices = obj.optJSONArray("choices")
        if (choices == null || choices.length() == 0) {
            null
        } else {
            choices.optJSONObject(0)?.optString("finish_reason")
                ?.takeIf { it.isNotEmpty() && it != "null" }
        }
    } catch (_: Exception) {
        null
    }

    /** Ikke-streamende svar (nogle endpoints ignorerer stream=true): choices[0].message.content. */
    fun parseSingleResponse(body: String): String? {
        return try {
            val obj = JSONObject(body)
            val choices = obj.optJSONArray("choices") ?: return null
            if (choices.length() == 0) return null
            val first = choices.optJSONObject(0) ?: return null
            first.optJSONObject("message")?.optString("content")?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
/** True hvis base-URL'en peger på Gemini (generativelanguage.googleapis.com). */
internal fun isGeminiGenerativeHost(baseUrl: String): Boolean =
    runCatching { URL(baseUrl.trim()).host }.getOrNull() == "generativelanguage.googleapis.com"

/**
 * Byg chat-completions-body.
 * - Validerer at model aldrig er tom (fejler højt i stedet for at sende "model": "").
 * - Udelader temperature/top_p/top_k for Gemini-hosts: sampling-params er
 *   udfasede på Gemini 3.5 Flash-Lite / 3.6 Flash og kan give HTTP 400.
 *   (top_p/top_k sendes aldrig af denne klient — kun temperature var i spil.)
 */
internal fun buildChatBodyJson(
    model: String,
    messages: List<LlmMessage>,
    temperature: Float,
    maxTokens: Int,
    stream: Boolean,
    responseFormat: JSONObject?,
    omitSamplingParams: Boolean
): JSONObject {
    require(model.isNotBlank()) { "model må ikke være tom" }
    val jsonMessages = JSONArray()
    messages.forEach { msg ->
        jsonMessages.put(
            JSONObject()
                .put("role", msg.role)
                .put("content", msg.content)
        )
    }
    val request = JSONObject()
        .put("model", model)
        .put("messages", jsonMessages)
        .put("stream", stream)
        .put("max_tokens", maxTokens)
    if (!omitSamplingParams) {
        request.put("temperature", temperature.toDouble())
    }
    if (responseFormat != null) {
        request.put("response_format", responseFormat)
    }
    return request
}

// Fallback-orkestrering (ren logik — drives af CloudLlmEngine med ægte HTTP,
// og unit-testes med falske attempt-kald).
// ─────────────────────────────────────────────────────────────────────────────

internal sealed interface AttemptResult {
    data class Success(val text: String, val finishReason: String? = null) : AttemptResult

    data class HttpFailure(
        val code: Int,
        val retryAfterSec: Long?,
        val errorBody: String? = null
    ) : AttemptResult

    data class NetworkFailure(
        val message: String,
        val errorType: String = "Exception"
    ) : AttemptResult

    data object Cancelled : AttemptResult
}

internal sealed interface GenerationOutcome {
    data class Success(
        val provider: ResolvedProvider,
        val text: String,
        val finishReason: String? = null
    ) : GenerationOutcome
    data class AllFailed(val lastError: String?, val lastHttpCode: Int? = null) : GenerationOutcome
    data object Cancelled : GenerationOutcome
}

/** Cooldown-længde efter en fejl: 429 følger Retry-After (default 60 s), 402 = 1 t, 401/403 = 10 min, 5xx/netværk = 30 s. */
internal fun cooldownMsFor(result: AttemptResult): Long = when (result) {
    is AttemptResult.HttpFailure -> when (result.code) {
        429 -> ((result.retryAfterSec ?: 60L).coerceIn(0L, 3600L)) * 1000L
        402 -> 3_600_000L
        401, 403 -> 600_000L
        400, 422 -> 0L // fx afvist response_format — provideren fejler ikke, formatet gør
        in 500..599 -> 30_000L
        else -> 60_000L
    }
    is AttemptResult.NetworkFailure -> 30_000L
    else -> 0L
}

internal fun executeGeneration(
    providers: List<ResolvedProvider>,
    cooldowns: MutableMap<String, Long>,
    nowMs: Long,
    attempt: (ResolvedProvider, (String) -> Unit) -> AttemptResult,
    onDelta: (String) -> Unit,
    isCancelled: () -> Boolean
): GenerationOutcome {
    var lastError: String? = null
    var lastHttpCode: Int? = null
    for (provider in providers) {
        if (isCancelled()) return GenerationOutcome.Cancelled
        val coolingUntil = cooldowns[provider.providerId] ?: 0L
        if (coolingUntil > nowMs) {
            lastError = "cooldown"
            continue
        }
        when (val result = attempt(provider, onDelta)) {
            is AttemptResult.Success -> {
                cooldowns.remove(provider.providerId)
                return GenerationOutcome.Success(provider, result.text, result.finishReason)
            }
            AttemptResult.Cancelled -> return GenerationOutcome.Cancelled
            is AttemptResult.HttpFailure -> {
                cooldowns[provider.providerId] = nowMs + cooldownMsFor(result)
                lastError = "HTTP ${result.code}"
                lastHttpCode = result.code
            }
            is AttemptResult.NetworkFailure -> {
                cooldowns[provider.providerId] = nowMs + cooldownMsFor(result)
                lastError = result.message
                lastHttpCode = null
            }
        }
    }
    return GenerationOutcome.AllFailed(lastError, lastHttpCode)
}

// ─────────────────────────────────────────────────────────────────────────────
// Selve motoren
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Letvægts OpenAI-kompatibel cloud-klient (HttpURLConnection, ingen tunge SDK'er):
 * - SSE-streaming med øjeblikkelige svar og korrekt UTF-8 for æøå
 * - Automatisk fallback-kæde mellem konfigurerede providers ved 429/402/5xx/timeout
 * - Lokal cooldown ved rate-limit + daglig forbrugstæller pr. provider
 * - Til sidst [CoachFallbackEngine], så coachen virker offline/uden nøgle
 */
class CloudLlmEngine(
    private val configRepository: CloudConfigRepository,
    private val fallback: CoachFallbackEngine = CoachFallbackEngine()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _activeModelLabel = MutableStateFlow<String?>(null)
    val activeModelLabel: StateFlow<String?> = _activeModelLabel.asStateFlow()

    private val _cloudReady = MutableStateFlow(false)
    val cloudReady: StateFlow<Boolean> = _cloudReady.asStateFlow()

    private val cooldowns = ConcurrentHashMap<String, Long>()

    @Volatile
    private var cancelled: Boolean = false

    @Volatile
    private var currentConnection: HttpURLConnection? = null

    @Volatile
    private var lastTtftMs: Double = 0.0

    @Volatile
    private var lastTokensPerSec: Double = 0.0

    @Volatile
    private var lastError: String? = null

    @Volatile
    private var lastProviderLabel: String? = null

    init {
        scope.launch {
            configRepository.state.collect { data ->
                val chain = resolveChain(data)
                _cloudReady.value = chain.isNotEmpty()
                _activeModelLabel.value = chain.firstOrNull()?.label
            }
        }
    }

    fun cancel() = cancelGeneration()

    fun cancelGeneration() {
        cancelled = true
        try {
            currentConnection?.disconnect()
        } catch (_: Exception) {
            // Ignorér — disconnect er best effort.
        }
    }

    fun runtimeStats(): LlmRuntimeStats {
        val data = configRepository.state.value
        val primary = CloudProviderPreset.byId(data.primaryProviderId)
        val primaryConfig = data.configs[primary.id] ?: ProviderUiConfig()
        val primaryModel = effectiveConfig(primary, primaryConfig).model
        return LlmRuntimeStats(
            configured = _cloudReady.value,
            providerId = primary.id,
            providerName = lastProviderLabel?.substringBefore(" · ") ?: primary.displayName,
            modelName = primaryModel,
            tokensPerSec = lastTokensPerSec,
            ttftMs = lastTtftMs,
            prefillTokensPerSec = 0.0,
            lastError = lastError
        )
    }

    /**
     * Generér coach-svar som Flow. Prøver primær provider først, derefter
     * fallback-kæden (hvis slået til), og til sidst den lokale basis-coach.
     */
    fun generate(
        userText: String,
        language: CoachLanguage,
        payload: CoachPayload?,
        recentSessions: List<PracticeSession>,
        settings: AppSettings,
        history: List<LlmMessage> = emptyList()
    ): Flow<LlmEvent> {
        val messages = PromptBuilder.buildLlmMessages(language, userText, payload, recentSessions, history)
        val providers = resolveChain(configRepository.state.value)

        if (providers.isEmpty()) {
            // Basis-mode (virker fra første installering, også uden API-nøgle/offline).
            return kotlinx.coroutines.flow.flow {
                val text = fallback.respond(userText, payload, recentSessions, language)
                text.split(Regex("(?<=\\s)")).filter { it.isNotEmpty() }.forEach { chunk ->
                    emit(LlmEvent.Token(chunk))
                }
                emit(LlmEvent.Done(text, 0.0, usedFallback = true))
            }.flowOn(Dispatchers.Default)
        }

        val inputEstimate = messages.sumOf { CloudConfigRepository.estimateTokens(it.content) }

        return callbackFlow {
            // Buffer små stykker og send videre til UI ved linjeskift / ≥96 tegn /
            // ≥40 ms, så hurtig streaming ikke recomposer chat-boblen pr. token.
            val pending = StringBuilder()
            var lastFlushMs = System.nanoTime() / 1_000_000
            val startedAtMs = System.currentTimeMillis()
            var firstDeltaAtMs = 0L

            val job = launch(Dispatchers.IO) {
                cancelled = false
                lastTtftMs = 0.0
                val attempt = { provider: ResolvedProvider, delta: (String) -> Unit ->
                    configRepository.recordCall(provider.providerId)
                    val result = httpAttempt(
                        provider = provider,
                        messages = messages,
                        temperature = settings.temperature,
                        maxTokens = settings.maxTokens,
                        stream = true,
                        onDelta = { piece ->
                            if (firstDeltaAtMs == 0L) {
                                firstDeltaAtMs = System.currentTimeMillis()
                                lastTtftMs = (firstDeltaAtMs - startedAtMs).toDouble()
                            }
                            delta(piece)
                        }
                    )
                    if (result is AttemptResult.Success) {
                        configRepository.recordTokens(
                            provider.providerId,
                            inputEstimate,
                            CloudConfigRepository.estimateTokens(result.text)
                        )
                    }
                    result
                }

                val outcome = executeGeneration(
                    providers = providers,
                    cooldowns = cooldowns,
                    nowMs = System.currentTimeMillis(),
                    attempt = attempt,
                    onDelta = { piece ->
                        pending.append(piece)
                        val nowMs = System.nanoTime() / 1_000_000
                        if (piece.endsWith("\n") || pending.length >= 96 || nowMs - lastFlushMs >= 40) {
                            val out = pending.toString()
                            pending.setLength(0)
                            lastFlushMs = nowMs
                            if (out.isNotEmpty()) trySend(LlmEvent.Token(out))
                        }
                    },
                    isCancelled = { cancelled }
                )

                if (pending.isNotEmpty()) {
                    trySend(LlmEvent.Token(pending.toString()))
                    pending.setLength(0)
                }

                when (outcome) {
                    is GenerationOutcome.Success -> {
                        val full = outcome.text
                        lastProviderLabel = outcome.provider.label
                        lastError = null
                        val decodeMs = if (firstDeltaAtMs > 0L) {
                            (System.currentTimeMillis() - firstDeltaAtMs).coerceAtLeast(1)
                        } else {
                            0L
                        }
                        val tps = if (decodeMs > 0L) {
                            CloudConfigRepository.estimateTokens(full) / (decodeMs / 1000.0)
                        } else {
                            0.0
                        }
                        lastTokensPerSec = tps
                        trySend(LlmEvent.Done(full, tps, usedFallback = false))
                    }
                    GenerationOutcome.Cancelled -> {
                        // UI bruger det allerede streamede (builder) som svar.
                    }
                    is GenerationOutcome.AllFailed -> {
                        lastError = outcome.lastError
                        // Alle cloud-providere fejlede/afkølet/offline → lokal basis-coach.
                        val text = fallback.respond(userText, payload, recentSessions, language)
                        text.split(Regex("(?<=\\s)")).filter { it.isNotEmpty() }.forEach { chunk ->
                            trySend(LlmEvent.Token(chunk))
                        }
                        trySend(LlmEvent.Done(text, 0.0, usedFallback = true))
                    }
                }
                close()
            }
            awaitClose {
                job.cancel()
                cancelGeneration()
            }
        }.flowOn(Dispatchers.Default)
    }

    /**
     * Test forbindelsen til en provider med ét minimalt kald (springer cooldown over).
     * [apiKeyOverride] (fx nøglen der lige står i indstillingsfeltet) vinder over
     * den gemte nøgle; [configOverride] (fx aktuelle felter før debounce-gemning)
     * vinder over den gemte konfiguration. Fejl bevares detaljeret (HTTP-kode,
     * fejl-body-uddrag, exception-type) i stedet for at blive til "Ingen forbindelse".
     */
    suspend fun testConnection(
        providerId: String,
        apiKeyOverride: String? = null,
        configOverride: ProviderUiConfig? = null
    ): CloudTestResult = withContext(Dispatchers.IO) {
        val preset = CloudProviderPreset.byId(providerId)
        val data = configRepository.state.value
        val config = configOverride ?: data.configs[preset.id] ?: ProviderUiConfig()
        val overrideKey = apiKeyOverride?.let { normalizeApiKey(it) }.orEmpty()
        val hasStoredEntry = configRepository.hasKeyEntry(preset.id)
        val apiKey = overrideKey.ifEmpty { configRepository.apiKeyFor(preset.id) }
        val resolved = resolveProvider(preset = preset, config = config, apiKey = apiKey)
        if (resolved == null) {
            return@withContext when {
                apiKey.isNullOrBlank() && !hasStoredEntry -> CloudTestResult.NotConfigured
                apiKey.isNullOrBlank() && hasStoredEntry -> CloudTestResult.KeyUnreadable
                preset.needsAccountId && config.accountId.isBlank() -> CloudTestResult.MissingAccountId
                else -> CloudTestResult.MissingConfig
            }
        }

        cancelled = false
        val startedNs = System.nanoTime()
        configRepository.recordCall(preset.id)
        val result = httpAttempt(
            provider = resolved,
            messages = listOf(LlmMessage(role = "user", content = "ping")),
            temperature = 0.0f,
            maxTokens = 1,
            stream = false,
            onDelta = {},
            readTimeoutMs = 20_000
        )
        val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000
        when (result) {
            is AttemptResult.Success -> {
                configRepository.recordTokens(
                    preset.id,
                    CloudConfigRepository.estimateTokens("ping"),
                    CloudConfigRepository.estimateTokens(result.text)
                )
                CloudTestResult.Ok(elapsedMs)
            }
            is AttemptResult.HttpFailure ->
                CloudTestResult.HttpError(result.code, result.retryAfterSec, result.errorBody)
            is AttemptResult.NetworkFailure ->
                CloudTestResult.NetworkError(result.message, result.errorType)
            AttemptResult.Cancelled -> CloudTestResult.NetworkError("Annulleret", "Cancelled")
        }
    }

    /**
     * Ét ikke-streamende kald gennem hele fallback-kæden (bruges til
     * struktureret JSON-output, fx øvelsesgenerering). Returnerer også
     * finish_reason, så afskårede svar (fx "length") kan opdages.
     */
    suspend fun chatOnce(
        messages: List<LlmMessage>,
        temperature: Float,
        maxTokens: Int,
        responseFormat: JSONObject? = null
    ): ChatOnceResult = withContext(Dispatchers.IO) {
        val providers = resolveChain(configRepository.state.value)
        if (providers.isEmpty()) return@withContext ChatOnceResult.NotConfigured
        val inputEstimate = messages.sumOf { CloudConfigRepository.estimateTokens(it.content) }
        cancelled = false
        val outcome = executeGeneration(
            providers = providers,
            cooldowns = cooldowns,
            nowMs = System.currentTimeMillis(),
            attempt = { provider, _ ->
                configRepository.recordCall(provider.providerId)
                val result = httpAttempt(
                    provider = provider,
                    messages = messages,
                    temperature = temperature,
                    maxTokens = maxTokens,
                    stream = false,
                    onDelta = {},
                    responseFormat = responseFormat
                )
                if (result is AttemptResult.Success) {
                    configRepository.recordTokens(
                        provider.providerId,
                        inputEstimate,
                        CloudConfigRepository.estimateTokens(result.text)
                    )
                }
                result
            },
            onDelta = {},
            isCancelled = { cancelled }
        )
        when (outcome) {
            is GenerationOutcome.Success -> ChatOnceResult.Success(outcome.text, outcome.finishReason)
            GenerationOutcome.Cancelled -> ChatOnceResult.Cancelled
            is GenerationOutcome.AllFailed -> {
                val code = outcome.lastHttpCode
                if (code != null) {
                    ChatOnceResult.HttpFailure(code, null)
                } else {
                    ChatOnceResult.NetworkFailure(outcome.lastError ?: "Ukendt netv\u00e6rksfejl")
                }
            }
        }
    }

    private fun resolveChain(data: CloudConfigData): List<ResolvedProvider> {
        val primary = CloudProviderPreset.byId(data.primaryProviderId)
        val ordered = mutableListOf(primary)
        if (data.fallbackEnabled) {
            ordered += CloudProviderPreset.entries.filter { it != primary }
        }
        return ordered.mapNotNull { preset ->
            resolveProvider(
                preset = preset,
                config = data.configs[preset.id] ?: ProviderUiConfig(),
                apiKey = configRepository.apiKeyFor(preset.id)
            )
        }
    }

    private fun buildRequestJson(
        model: String,
        messages: List<LlmMessage>,
        temperature: Float,
        maxTokens: Int,
        stream: Boolean,
        baseUrl: String,
        responseFormat: JSONObject? = null
    ): JSONObject = buildChatBodyJson(
        model = model,
        messages = messages,
        temperature = temperature,
        maxTokens = maxTokens,
        stream = stream,
        responseFormat = responseFormat,
        omitSamplingParams = isGeminiGenerativeHost(baseUrl)
    )

    private class StreamCancelledException : RuntimeException("cancelled")
    private class ProviderStreamException(message: String) : RuntimeException(message)

    private fun httpAttempt(
        provider: ResolvedProvider,
        messages: List<LlmMessage>,
        temperature: Float,
        maxTokens: Int,
        stream: Boolean,
        onDelta: (String) -> Unit,
        responseFormat: JSONObject? = null,
        readTimeoutMs: Int = 90_000
    ): AttemptResult {
        var connection: HttpURLConnection? = null
        try {
            val url = URL(provider.preset.chatUrl(provider.baseUrl))
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = readTimeoutMs
                doOutput = true
                useCaches = false
                setRequestProperty("Authorization", "Bearer ${provider.apiKey}")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", if (stream) "text/event-stream" else "application/json")
            }
            currentConnection = connection

            val body = buildRequestJson(
                model = provider.model,
                messages = messages,
                temperature = temperature,
                maxTokens = maxTokens,
                stream = stream,
                baseUrl = provider.baseUrl,
                responseFormat = responseFormat
            ).toString()
            connection.outputStream.use { out ->
                out.write(body.toByteArray(Charsets.UTF_8))
            }

            val code = connection.responseCode
            if (code !in 200..299) {
                val retryAfter = connection.getHeaderField("Retry-After")?.trim()?.toLongOrNull()
                // Læs fejl-body (begrænset) så UI kan vise fx "HTTP 400 – afvist request: <uddrag>".
                val errorBody = runCatching {
                    connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(4096) }
                }.getOrNull()
                return AttemptResult.HttpFailure(code, retryAfter, errorBody)
            }

            val text = StringBuilder()
            val rawBody = StringBuilder()
            var streamDetected = false
            var doneSeen = false
            var finishReason: String? = null
            InputStreamReader(connection.inputStream, Charsets.UTF_8).buffered().use { reader ->
                reader.forEachLine { line ->
                    if (cancelled) throw StreamCancelledException()
                    if (doneSeen) return@forEachLine
                    val trimmed = line.trim()
                    if (trimmed.isEmpty()) return@forEachLine
                    if (trimmed.startsWith("data:")) {
                        streamDetected = true
                        SseParser.parseFinishReason(trimmed.removePrefix("data:").trim())
                            ?.let { finishReason = it }
                        when (val event = SseParser.parseLine(trimmed)) {
                            is SseParser.Event.Delta -> {
                                text.append(event.text)
                                onDelta(event.text)
                            }
                            SseParser.Event.Done -> doneSeen = true
                            is SseParser.Event.Error -> throw ProviderStreamException(event.message)
                            SseParser.Event.Ignore -> Unit
                        }
                    } else {
                        rawBody.append(line).append('\n')
                    }
                }
            }

            if (cancelled) return AttemptResult.Cancelled
            if (!streamDetected) {
                // Endpoint ignorerede stream=true og returnerede ét JSON-svar.
                finishReason = SseParser.parseFinishReason(rawBody.toString()) ?: finishReason
                val content = SseParser.parseSingleResponse(rawBody.toString())
                if (content != null) {
                    text.append(content)
                    onDelta(content)
                }
            }
            return AttemptResult.Success(text.toString(), finishReason)
        } catch (_: StreamCancelledException) {
            return AttemptResult.Cancelled
        } catch (e: ProviderStreamException) {
            return AttemptResult.NetworkFailure(e.message ?: "Stream-fejl", "ProviderStreamException")
        } catch (_: SocketTimeoutException) {
            return if (cancelled) {
                AttemptResult.Cancelled
            } else {
                AttemptResult.NetworkFailure("Timeout", "SocketTimeoutException")
            }
        } catch (e: IOException) {
            return if (cancelled) {
                AttemptResult.Cancelled
            } else {
                AttemptResult.NetworkFailure(e.message ?: e.javaClass.simpleName, e.javaClass.simpleName)
            }
        } catch (e: Exception) {
            return if (cancelled) {
                AttemptResult.Cancelled
            } else {
                AttemptResult.NetworkFailure(e.message ?: e.javaClass.simpleName, e.javaClass.simpleName)
            }
        } finally {
            if (currentConnection === connection) currentConnection = null
            try {
                connection?.disconnect()
            } catch (_: Exception) {
                // Best effort.
            }
        }
    }
}
