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
data class LlmMessage(
    val role: String,
    val content: String,
    /** Data-URI med billede (fx "data:image/jpeg;base64,...") — sendes som image_url-del i content-arrayet. */
    val imageDataUri: String? = null
)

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
            val delta = first.optJSONObject("delta")
            // VIGTIGT: ved JSON-null i delta.content må optString IKKE bruges —
            // Androids org.json kan returnere strengen "null" som tekst.
            val deltaContent = if (delta != null && !delta.isNull("content")) {
                extractText(delta.opt("content"))
            } else {
                ""
            }
            val content = if (deltaContent.isNotEmpty()) {
                deltaContent
            } else {
                first.optJSONObject("message")?.let { extractText(it.opt("content")) }.orEmpty()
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
            val message = first.optJSONObject("message") ?: return null
            extractText(message.opt("content")).takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    /** Error-objekt i et ellers "vellykket" JSON-svar (HTTP 200 med fejl indeni), eller null. */
    fun parseSingleError(body: String): String? = try {
        val obj = JSONObject(body)
        if (obj.has("error") && !obj.isNull("error")) {
            val errObj = obj.optJSONObject("error")
            errObj?.optString("message")?.takeIf { it.isNotEmpty() && it != "null" }
                ?: obj.optString("error").takeIf { it.isNotEmpty() && it != "null" }
                ?: "Ukendt provider-fejl"
        } else {
            null
        }
    } catch (_: Exception) {
        null
    }

    /**
     * Udtræk tekst fra et content-felt: streng direkte; array af dele
     * ({"type":"text","text":...} eller rene strenge) sammenkædes;
     * JSON-null giver "" (aldrig strengen "null").
     */
    fun extractText(value: Any?): String = when (value) {
        null, JSONObject.NULL -> ""
        is String -> value
        is JSONArray -> (0 until value.length()).joinToString("") { i -> extractText(value.opt(i)) }
        is JSONObject -> extractText(value.opt("text")).ifEmpty { extractText(value.opt("content")) }
        else -> value.toString()
    }
}

// ─────────────────────────────────────────────────────────────────────────────
/** True hvis base-URL'en peger på Gemini (generativelanguage.googleapis.com). */
/** Gyldige chat-roller — alt andet (fx blanke historik-bobler) filtreres før afsendelse. */
private val VALID_MESSAGE_ROLES = setOf("system", "user", "assistant")

/**
 * Laveste max_tokens-loft for chat. Thinking-modeller (fx
 * gemini-3.5-flash-lite) bruger en stor del af budgettet på skjulte
 * thinking-tokens; med 256 kan hele svaret blive usynligt
 * (finish_reason="length", 0 tegn) selvom forbindelsen virker.
 */
internal const val MIN_CHAT_MAX_TOKENS = 1024

internal fun chatMaxTokens(settingsMaxTokens: Int): Int =
    maxOf(settingsMaxTokens, MIN_CHAT_MAX_TOKENS)

/** Præcis årsag til et tomt (0 tegn) HTTP 200-svar — til diagnose i stedet for uklar fallback. */
internal fun emptyResponseReason(
    finishReason: String?,
    streamDetected: Boolean,
    rawBodyBlank: Boolean
): String = when {
    finishReason == "length" ->
        "finish_reason=length (max_tokens ramt — thinking-tokens brugte budgettet)"
    streamDetected -> "ingen tekst-deltaer i SSE-strømmen"
    rawBodyBlank -> "tom body (ingen data fra serveren)"
    else -> "manglende choices/content i svaret"
}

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
    // Ingen tomme content-strenge og kun gyldige roller ud ad døren
    // (fx tomme historik-bobler fra tidligere fejl må ikke give HTTP 400).
    val validMessages = messages.filter {
        it.content.isNotBlank() && it.role in VALID_MESSAGE_ROLES
    }
    require(validMessages.isNotEmpty()) { "mindst én besked med indhold påkrævet" }
    val jsonMessages = JSONArray()
    validMessages.forEach { msg ->
        // Med billede: OpenAI-kompatibelt content-array (text + image_url).
        // Uden billede: almindelig streng som før (uændret adfærd for alle øvrige kald).
        val contentJson: Any = if (msg.imageDataUri != null) {
            JSONArray()
                .put(JSONObject().put("type", "text").put("text", msg.content))
                .put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", msg.imageDataUri))
                )
        } else {
            msg.content
        }
        jsonMessages.put(
            JSONObject()
                .put("role", msg.role)
                .put("content", contentJson)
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

    /**
     * HTTP 200, men 0 synlige tekst-tegn (fx finish_reason="length" fordi
     * thinking-tokens brugte hele max_tokens-budgettet, tom body, error-objekt
     * eller ingen tekst-deltaer). Behandles som fejl med PRÆCIS diagnose —
     * aldrig som tavs "succes" med tom boble.
     */
    data class EmptyResponse(
        val reason: String,
        val finishReason: String? = null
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
    is AttemptResult.EmptyResponse -> 0L // prøv næste provider/stream=false med det samme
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
            is AttemptResult.EmptyResponse -> {
                // 200 uden synlig tekst: fortsæt kæden i stedet for tom "succes".
                lastError = "Tomt AI-svar (${result.reason})"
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
                    val forwardDelta: (String) -> Unit = { piece ->
                        if (firstDeltaAtMs == 0L) {
                            firstDeltaAtMs = System.currentTimeMillis()
                            lastTtftMs = (firstDeltaAtMs - startedAtMs).toDouble()
                        }
                        delta(piece)
                    }
                    // Chat-loft mindst 1024: thinking-modeller kan ellers ramme
                    // finish_reason=length med 0 synlige tegn (fx ved 256).
                    val chatTokens = chatMaxTokens(settings.maxTokens)
                    var result = httpAttempt(
                        provider = provider,
                        messages = messages,
                        temperature = settings.temperature,
                        maxTokens = chatTokens,
                        stream = true,
                        onDelta = forwardDelta
                    )
                    if (result is AttemptResult.EmptyResponse) {
                        // Streaming gav tomt/ugyldigt (men ingen HTTP-fejl):
                        // ét hurtigt ikke-streamende retry, før kæden går videre.
                        result = httpAttempt(
                            provider = provider,
                            messages = messages,
                            temperature = settings.temperature,
                            maxTokens = chatTokens,
                            stream = false,
                            onDelta = forwardDelta
                        )
                    }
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
            is AttemptResult.EmptyResponse ->
                // HTTP 200 uden indhold ved maxTokens=1 (thinking-modeller kan
                // bruge det ene token på tænkning) beviser stadig forbindelse+nøgle.
                CloudTestResult.Ok(elapsedMs)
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
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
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
                val rawText = rawBody.toString()
                SseParser.parseSingleError(rawText)?.let { errorMessage ->
                    val masked = CloudTestMessages.snippet(errorMessage, provider.apiKey)
                    return AttemptResult.EmptyResponse(
                        reason = "error-objekt i svar: $masked",
                        finishReason = finishReason
                    )
                }
                val content = SseParser.parseSingleResponse(rawText)
                if (content != null) {
                    text.append(content)
                    onDelta(content)
                }
            }
            if (text.isBlank()) {
                // HTTP 200 uden synlig tekst er IKKE en succes. Diagnosticér
                // præcist (length/tom body/ingen deltaer), så kæden kan prøve
                // næste provider eller stream=false-retry i stedet for en tavs
                // tom boble eller uforklaret basis-fallback.
                return AttemptResult.EmptyResponse(
                    reason = emptyResponseReason(
                        finishReason = finishReason,
                        streamDetected = streamDetected,
                        rawBodyBlank = rawBody.isBlank()
                    ),
                    finishReason = finishReason
                )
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
