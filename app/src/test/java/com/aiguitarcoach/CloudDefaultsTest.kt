package com.aiguitarcoach

import com.aiguitarcoach.ai.CloudConfigData
import com.aiguitarcoach.ai.CloudProviderPreset
import com.aiguitarcoach.ai.LlmMessage
import com.aiguitarcoach.ai.ProviderUiConfig
import com.aiguitarcoach.ai.buildChatBodyJson
import com.aiguitarcoach.ai.effectiveConfig
import com.aiguitarcoach.ai.isGeminiGenerativeHost
import com.aiguitarcoach.ai.resolveProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Standardmodel-garanti: Google Gemini + gemini-3.5-flash-lite er altid
 * forvalgt (friske indstillinger, tomme felter og migrering af den
 * udfasede gemini-3.5-flash) — uden at overskrive bevidste valg.
 */
class CloudDefaultsTest {

    private val geminiUrl = "https://generativelanguage.googleapis.com/v1beta/openai"

    @Test
    fun freshSettingsDefaultToGeminiFlashLite() {
        val data = CloudConfigData()
        assertEquals(CloudProviderPreset.GEMINI.id, data.primaryProviderId)
        val gemini = data.configs[CloudProviderPreset.GEMINI.id]!!
        assertEquals("gemini-3.5-flash-lite", gemini.model)
        assertEquals(geminiUrl, gemini.baseUrl)
    }

    @Test
    fun emptyConfigResolvesToGeminiDefaults() {
        val resolved = resolveProvider(CloudProviderPreset.GEMINI, ProviderUiConfig(), "test-key")!!
        assertEquals("gemini-3.5-flash-lite", resolved.model)
        assertEquals(geminiUrl, resolved.baseUrl)
        assertEquals("Google Gemini · gemini-3.5-flash-lite", resolved.label)
    }

    @Test
    fun deprecatedFlashMigratesToFlashLite() {
        val effective = effectiveConfig(
            CloudProviderPreset.GEMINI,
            ProviderUiConfig(model = "gemini-3.5-flash")
        )
        assertEquals("gemini-3.5-flash-lite", effective.model)

        val resolved = resolveProvider(
            CloudProviderPreset.GEMINI,
            ProviderUiConfig(model = "gemini-3.5-flash"),
            "test-key"
        )!!
        assertEquals("gemini-3.5-flash-lite", resolved.model)
    }

    @Test
    fun deliberateModelIsPreserved() {
        val gemini36 = resolveProvider(
            CloudProviderPreset.GEMINI,
            ProviderUiConfig(model = "gemini-3.6-flash"),
            "test-key"
        )!!
        assertEquals("gemini-3.6-flash", gemini36.model)

        val groq = resolveProvider(
            CloudProviderPreset.GROQ,
            ProviderUiConfig(model = "llama-3.3-70b-versatile"),
            "test-key"
        )!!
        assertEquals("llama-3.3-70b-versatile", groq.model)
    }

    @Test
    fun blankBaseUrlFallsBackButCustomPreserved() {
        val blank = resolveProvider(
            CloudProviderPreset.GEMINI,
            ProviderUiConfig(model = "gemini-3.5-flash-lite", baseUrl = "   "),
            "test-key"
        )!!
        assertEquals(geminiUrl, blank.baseUrl)

        val custom = resolveProvider(
            CloudProviderPreset.GEMINI,
            ProviderUiConfig(model = "gemini-3.5-flash-lite", baseUrl = "https://example.com/v1"),
            "test-key"
        )!!
        assertEquals("https://example.com/v1", custom.baseUrl)
    }

    @Test
    fun groqBlankUsesGroqDefaultNotGemini() {
        val resolved = resolveProvider(CloudProviderPreset.GROQ, ProviderUiConfig(), "test-key")!!
        assertEquals(CloudProviderPreset.GROQ.defaultModel, resolved.model)
        assertEquals("https://api.groq.com/openai/v1", resolved.baseUrl)
    }

    @Test
    fun geminiHostOmitsSamplingParamsInBody() {
        val messages = listOf(LlmMessage("user", "hej"))
        val geminiBody = buildChatBodyJson(
            model = "gemini-3.5-flash-lite",
            messages = messages,
            temperature = 0.6f,
            maxTokens = 256,
            stream = true,
            responseFormat = null,
            omitSamplingParams = isGeminiGenerativeHost(geminiUrl)
        )
        assertFalse(geminiBody.has("temperature"))
        assertFalse(geminiBody.has("top_p"))
        assertFalse(geminiBody.has("top_k"))
        assertEquals("gemini-3.5-flash-lite", geminiBody.optString("model"))

        val groqBody = buildChatBodyJson(
            model = "openai/gpt-oss-20b",
            messages = messages,
            temperature = 0.6f,
            maxTokens = 256,
            stream = true,
            responseFormat = null,
            omitSamplingParams = isGeminiGenerativeHost("https://api.groq.com/openai/v1")
        )
        assertTrue(groqBody.has("temperature"))
    }

    @Test
    fun geminiHostDetection() {
        assertTrue(isGeminiGenerativeHost(geminiUrl))
        assertFalse(isGeminiGenerativeHost("https://api.groq.com/openai/v1"))
        assertFalse(isGeminiGenerativeHost("https://example.com/v1"))
        assertFalse(isGeminiGenerativeHost("ikke en url"))
        assertFalse(isGeminiGenerativeHost(""))
    }

    @Test
    fun emptyModelNeverReachesRequest() {
        // CUSTOM uden model/baseUrl kan ikke resolvere → intet kald muligt.
        assertNull(resolveProvider(CloudProviderPreset.CUSTOM, ProviderUiConfig(), "test-key"))
        // Body-byggeren afviser blank model direkte.
        assertThrows(IllegalArgumentException::class.java) {
            buildChatBodyJson(
                model = "   ",
                messages = listOf(LlmMessage("user", "hej")),
                temperature = 0.6f,
                maxTokens = 256,
                stream = true,
                responseFormat = null,
                omitSamplingParams = false
            )
        }
    }
}
