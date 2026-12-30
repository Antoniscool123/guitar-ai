package com.aiguitarcoach

import com.aiguitarcoach.ai.CloudProviderPreset
import com.aiguitarcoach.ai.CloudTestMessages
import com.aiguitarcoach.ai.LlmMessage
import com.aiguitarcoach.ai.ProviderUiConfig
import com.aiguitarcoach.ai.buildChatBodyJson
import com.aiguitarcoach.ai.fallbackDecode
import com.aiguitarcoach.ai.fallbackEncode
import com.aiguitarcoach.ai.maskApiKey
import com.aiguitarcoach.ai.normalizeApiKey
import com.aiguitarcoach.ai.resolveProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regressionstests for den kritiske Cloud AI-bug på rigtig telefon:
 * "Gem" tømte/tabs nøglen, og "Test" sagde altid "Ingen forbindelse".
 * Dækker URL-opbygning (ingen dobbelt `/`), nøgle-trim/maskering/fallback
 * samt præcis fejlformatering (401/404/429/400/ingen nøgle/DNS/timeout)
 * inkl. garanti for at API-nøglen aldrig lækker ind i fejltekster.
 */
class CloudConnectionFixTest {

    private val geminiChatUrl = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"
    private val secret = "AIzaSySECRETKEY1234567890"

    // ───────────────────────── URL-opbygning ─────────────────────────

    @Test
    fun geminiChatUrlIsExactOpenAiCompatEndpoint() {
        assertEquals(
            geminiChatUrl,
            CloudProviderPreset.GEMINI.chatUrl(CloudProviderPreset.GEMINI.defaultBaseUrl)
        )
    }

    @Test
    fun chatUrlNeverProducesDoubleSlash() {
        assertEquals(
            geminiChatUrl,
            CloudProviderPreset.GEMINI.chatUrl("https://generativelanguage.googleapis.com/v1beta/openai///")
        )
        assertEquals(
            "https://api.groq.com/openai/v1/chat/completions",
            CloudProviderPreset.GROQ.chatUrl("  https://api.groq.com/openai/v1/  ")
        )
        assertEquals(
            "https://api.deepseek.com/chat/completions",
            CloudProviderPreset.DEEPSEEK.chatUrl("https://api.deepseek.com")
        )
    }

    @Test
    fun cloudflareAccountIdSubstitutedAndRequired() {
        val resolved = resolveProvider(
            preset = CloudProviderPreset.CLOUDFLARE,
            config = ProviderUiConfig(accountId = "abc123"),
            apiKey = "test-key"
        )
        assertEquals(
            "https://api.cloudflare.com/client/v4/accounts/abc123/ai/v1/chat/completions",
            resolved?.preset?.chatUrl(resolved.baseUrl)
        )
        // Manglende Account ID → kan ikke resolvere (ingen kald med {ACCOUNT_ID} i URL'en).
        assertNull(
            resolveProvider(
                preset = CloudProviderPreset.CLOUDFLARE,
                config = ProviderUiConfig(accountId = "  "),
                apiKey = "test-key"
            )
        )
    }

    // ───────────────────────── Request-body ─────────────────────────

    @Test
    fun geminiBodyOmitsSamplingParamsAndHasLiteModel() {
        val body = buildChatBodyJson(
            model = "gemini-3.5-flash-lite",
            messages = listOf(LlmMessage("user", "ping")),
            temperature = 0.0f,
            maxTokens = 1,
            stream = false,
            responseFormat = null,
            omitSamplingParams = true
        )
        assertEquals("gemini-3.5-flash-lite", body.optString("model"))
        assertFalse(body.has("temperature"))
        assertFalse(body.has("top_p"))
        assertFalse(body.has("top_k"))
    }

    // ───────────────────────── Nøgle-håndtering ─────────────────────────

    @Test
    fun normalizeStripsAllWhitespaceIncludingNewlinesFromPaste() {
        assertEquals("AIzaSyD123xYz", normalizeApiKey("  AIzaSyD123 \n\t xYz \n"))
        assertEquals("", normalizeApiKey("  \n\t  "))
    }

    @Test
    fun blankKeyNeverResolves() {
        assertNull(resolveProvider(CloudProviderPreset.GEMINI, ProviderUiConfig(), "   "))
        assertNull(resolveProvider(CloudProviderPreset.GEMINI, ProviderUiConfig(), null))
        assertNull(resolveProvider(CloudProviderPreset.GEMINI, ProviderUiConfig(), ""))
    }

    @Test
    fun resolvedProviderTrimsKeyEdges() {
        val resolved = resolveProvider(
            CloudProviderPreset.GEMINI,
            ProviderUiConfig(),
            "  ${secret.substring(0, 10)}  "
        )
        assertEquals(secret.substring(0, 10), resolved?.apiKey)
        // Effektiv model er altid standarden ved tomme felter.
        assertEquals("gemini-3.5-flash-lite", resolved?.model)
    }

    @Test
    fun maskShowsOnlyFirstAndLastFour() {
        assertEquals("AIza…wxyz", maskApiKey("AIzaSyABC123wxyz"))
        assertEquals("••••••••", maskApiKey("abc"))
        assertEquals("••••••••", maskApiKey("12345678"))
        assertFalse(maskApiKey(secret).contains(secret))
    }

    @Test
    fun fallbackCodecRoundTripsAndHidesPlaintext() {
        val encoded = fallbackEncode(secret)
        assertTrue(encoded.startsWith("fb1:"))
        assertFalse(encoded.contains(secret))
        assertEquals(secret, fallbackDecode(encoded))
        assertEquals(null, fallbackDecode("fb1:%%ikke-base64%%"))
    }

    // ───────────────────────── Fejlformatering: HTTP ─────────────────────────

    @Test
    fun noKeyMessageIsDirectNotNetworkError() {
        val message = CloudTestMessages.noKey()
        assertEquals("Indsæt en API-nøgle først", message)
        assertFalse(message.contains("Ingen forbindelse"))
    }

    @Test
    fun http401And403SayInvalidKeyAndMaskSecret() {
        val body = "{\"error\":{\"message\":\"API key not valid. $secret\"}}"
        val m401 = CloudTestMessages.http(401, body, null, geminiChatUrl, "gemini-3.5-flash-lite", secret)
        assertTrue(m401.contains("401"))
        assertTrue(m401.contains("ugyldig"))
        assertFalse(m401.contains(secret))

        val m403 = CloudTestMessages.http(403, body, null, geminiChatUrl, "gemini-3.5-flash-lite", secret)
        assertTrue(m403.contains("403"))
        assertFalse(m403.contains(secret))
    }

    @Test
    fun http404ShowsUrlAndModel() {
        val message = CloudTestMessages.http(
            404, "not found", null, geminiChatUrl, "gemini-3.5-flash-lite", secret
        )
        assertTrue(message.contains("404"))
        assertTrue(message.contains(geminiChatUrl))
        assertTrue(message.contains("gemini-3.5-flash-lite"))
    }

    @Test
    fun http429ShowsRetryAfter() {
        val message = CloudTestMessages.http(429, null, 30L, geminiChatUrl, "gemini-3.5-flash-lite", secret)
        assertTrue(message.contains("429"))
        assertTrue(message.contains("rate limit"))
        assertTrue(message.contains("30s"))
    }

    @Test
    fun http400ShowsMaskedTruncatedSnippet() {
        val longBody = "fejl " + "x".repeat(400) + " nøgle: $secret slut"
        val message = CloudTestMessages.http(
            400, longBody, null, geminiChatUrl, "gemini-3.5-flash-lite", secret
        )
        assertTrue(message.contains("HTTP 400"))
        assertTrue(message.contains("afvist request"))
        assertFalse(message.contains(secret))
        // Uddraget trunkeres til 120 tegn (+ ellipsis) efter præfiksen.
        assertTrue(message.length <= "HTTP 400 – afvist request: ".length + 121)
    }

    @Test
    fun http500IsServerError() {
        val message = CloudTestMessages.http(503, "upstream nede", null, geminiChatUrl, "gemini-3.5-flash-lite", "")
        assertTrue(message.contains("503"))
        assertTrue(message.contains("serverfejl"))
    }

    // ───────────────────────── Fejlformatering: netværk ─────────────────────────

    @Test
    fun unknownHostIsDnsErrorNotGeneric() {
        val message = CloudTestMessages.network(
            "UnknownHostException", "generativelanguage.googleapis.com", ""
        )
        assertTrue(message.contains("DNS"))
        assertTrue(message.contains("UnknownHostException"))
        assertFalse(message.contains("tjek netværk og indstillinger"))
    }

    @Test
    fun timeoutIsNamedPrecisely() {
        val message = CloudTestMessages.network("SocketTimeoutException", "Timeout", "")
        assertTrue(message.contains("Timeout"))
        assertTrue(message.contains("SocketTimeoutException"))
    }

    @Test
    fun connectExceptionIsNamedPrecisely() {
        val message = CloudTestMessages.network("ConnectException", "Connection refused", "")
        assertTrue(message.contains("ConnectException"))
    }

    @Test
    fun securityExceptionReportsMissingInternetPermission() {
        val message = CloudTestMessages.network("SecurityException", "blocked", "")
        assertTrue(message.contains("INTERNET"))
        assertTrue(message.contains("SecurityException"))
    }

    @Test
    fun genericNetworkErrorShowsTypeAndMaskedMessage() {
        val message = CloudTestMessages.network(
            "SocketException", "nøglen $secret blev afvist", secret
        )
        assertTrue(message.startsWith("SocketException: "))
        assertFalse(message.contains(secret))

        val bearer = CloudTestMessages.network(
            "IOException", "Authorization: Bearer abcdef123456 afvist", ""
        )
        assertFalse(bearer.contains("abcdef123456"))
        assertTrue(bearer.contains("Bearer ***"))
    }

    @Test
    fun keyUnreadableAndMissingConfigMessagesAreConcrete() {
        assertTrue(CloudTestMessages.keyUnreadable().contains("gem nøglen igen"))
        assertTrue(CloudTestMessages.missingAccountId().contains("Account ID"))
        assertTrue(CloudTestMessages.missingConfig().contains("Base-URL"))
    }
}
