package com.aiguitarcoach.ai

/**
 * Præcise, menneskelæsbare fejltekster til Cloud AI-forbindelsestest.
 *
 * Tidligere blev enhver fejl (også "ingen nøgle") vist som den generiske
 * streng "Ingen forbindelse — tjek netværk og indstillinger". Her får hver
 * fejlkategori sin egen besked med HTTP-kode, kort uddrag af serverens
 * fejl-RESPONS og eksakt exception-type ved netværksfejl.
 *
 * API-nøglen maskeres ALTID i alle tekster (også inde i serverens
 * fejl-uddrag), og der logges/vises aldrig hele nøglen.
 */
internal object CloudTestMessages {

    fun noKey(): String = "Indsæt en API-nøgle først"

    fun keyUnreadable(): String =
        "Den gemte nøgle kunne ikke læses (enhedens nøglebeskyttelse/Keystore fejlede) — gem nøglen igen"

    fun missingAccountId(): String = "Udfyld Cloudflare Account ID først"

    fun missingConfig(): String = "Udfyld Base-URL og modelnavn først"

    /**
     * HTTP-fejl med kode og (hvis tilgængelig) kort uddrag af fejl-body.
     * [chatUrl]/[model] bruges til 404-diagnostik. [apiKey] maskeres overalt.
     */
    fun http(
        code: Int,
        errorBody: String?,
        retryAfterSec: Long?,
        chatUrl: String,
        model: String,
        apiKey: String
    ): String {
        val detail = snippet(errorBody, apiKey)
        val suffix = if (detail.isEmpty()) "" else ": $detail"
        return when (code) {
            400 -> "HTTP 400 – afvist request$suffix"
            401, 403 -> "HTTP $code – ugyldig eller manglende API-nøgle"
            402 -> "HTTP 402 – ingen kreditter/kvote hos udbyderen$suffix"
            404 -> "HTTP 404 – forkert URL eller modelnavn (${maskSecrets(chatUrl, apiKey)} / ${maskSecrets(model, apiKey)})"
            429 -> {
                val retry = retryAfterSec?.let { " (Retry-After: ${it}s)" } ?: ""
                "HTTP 429 – rate limit nået$retry$suffix"
            }
            in 500..599 -> "HTTP $code – serverfejl hos udbyderen$suffix"
            else -> "HTTP $code – fejl fra udbyderen$suffix"
        }
    }

    /** Netværksfejl med eksakt exception-type (+ kort besked), maskeret for nøgler. */
    fun network(errorType: String, message: String?, apiKey: String): String {
        val msg = maskSecrets(message.orEmpty(), apiKey).trim()
        val withMsg = if (msg.isEmpty()) "" else ": $msg"
        return when (errorType) {
            "UnknownHostException" ->
                "Ingen internetforbindelse / DNS-fejl (UnknownHostException$withMsg)"
            "SocketTimeoutException" ->
                "Timeout – serveren svarede ikke (SocketTimeoutException$withMsg)"
            "ConnectException" ->
                "Kunne ikke forbinde til serveren (ConnectException$withMsg)"
            "SecurityException" ->
                "Mangler INTERNET-tilladelse (SecurityException)"
            "SSLException", "SSLHandshakeException", "SSLPeerUnverifiedException" ->
                "SSL-fejl ved forbindelse ($errorType$withMsg)"
            "ProviderStreamException" ->
                "Fejl i svarstrømmen fra udbyderen$withMsg"
            else -> if (msg.isEmpty()) errorType else "$errorType: $msg"
        }
    }

    /** Kort, maskeret uddrag af en fejl-body (max [MAX_SNIPPET] tegn, whitespace normaliseret). */
    internal fun snippet(errorBody: String?, apiKey: String): String {
        if (errorBody.isNullOrBlank()) return ""
        val cleaned = maskSecrets(errorBody, apiKey).replace(WHITESPACE_RUN, " ").trim()
        return if (cleaned.length <= MAX_SNIPPET) cleaned else cleaned.take(MAX_SNIPPET) + "…"
    }

    /** Erstat nøglen og Bearer-tokens med "***" — bruges på alle feltekster før visning og log. */
    internal fun maskSecrets(text: String, apiKey: String): String {
        var result = text
        val key = apiKey.trim()
        if (key.isNotEmpty()) result = result.replace(key, "***")
        result = BEARER_REGEX.replace(result, "Bearer ***")
        return result
    }

    private val WHITESPACE_RUN = Regex("\\s+")
    private val BEARER_REGEX = Regex("Bearer\\s+\\S+")

    private const val MAX_SNIPPET = 120
}
