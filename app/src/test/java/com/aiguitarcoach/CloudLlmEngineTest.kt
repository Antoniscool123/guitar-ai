package com.aiguitarcoach

import com.aiguitarcoach.ai.AttemptResult
import com.aiguitarcoach.ai.CloudProviderPreset
import com.aiguitarcoach.ai.GenerationOutcome
import com.aiguitarcoach.ai.ResolvedProvider
import com.aiguitarcoach.ai.SseParser
import com.aiguitarcoach.ai.cooldownMsFor
import com.aiguitarcoach.ai.executeGeneration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudLlmEngineTest {

    // ───────────────────────── SSE-parsing ─────────────────────────

    @Test
    fun sseDeltaWithDanishCharacters() {
        val line = """data: {"choices":[{"delta":{"content":"Øvelsen går bedre nu, ÆØÅ!"}}]}"""
        val event = SseParser.parseLine(line)
        assertTrue(event is SseParser.Event.Delta)
        assertEquals("Øvelsen går bedre nu, ÆØÅ!", (event as SseParser.Event.Delta).text)
    }

    @Test
    fun sseDoneMarker() {
        assertEquals(SseParser.Event.Done, SseParser.parseLine("data: [DONE]"))
        assertEquals(SseParser.Event.Done, SseParser.parseLine("data:[DONE]"))
    }

    @Test
    fun sseIgnoresHeartbeatsAndEmptyLines() {
        assertEquals(SseParser.Event.Ignore, SseParser.parseLine(""))
        assertEquals(SseParser.Event.Ignore, SseParser.parseLine(": ping"))
        assertEquals(SseParser.Event.Ignore, SseParser.parseLine("event: message"))
        assertEquals(SseParser.Event.Ignore, SseParser.parseLine("data:"))
    }

    @Test
    fun sseErrorPayloadYieldsErrorEvent() {
        val line = """data: {"error":{"message":"Rate limit exceeded"}}"""
        val event = SseParser.parseLine(line)
        assertTrue(event is SseParser.Event.Error)
        assertEquals("Rate limit exceeded", (event as SseParser.Event.Error).message)
    }

    @Test
    fun sseRoleOnlyChunkIsIgnored() {
        val line = """data: {"choices":[{"delta":{"role":"assistant"}}]}"""
        assertEquals(SseParser.Event.Ignore, SseParser.parseLine(line))
    }

    @Test
    fun sseMessageContentFallback() {
        val line = """data: {"choices":[{"message":{"content":"Ikke-streamet svar"}}]}"""
        val event = SseParser.parseLine(line)
        assertTrue(event is SseParser.Event.Delta)
        assertEquals("Ikke-streamet svar", (event as SseParser.Event.Delta).text)
    }

    @Test
    fun singleResponseParsing() {
        val body = """{"choices":[{"message":{"content":"Hej med dig, æøå"}}]}"""
        assertEquals("Hej med dig, æøå", SseParser.parseSingleResponse(body))
        assertNull(SseParser.parseSingleResponse("""{"error":"bad"}"""))
        assertNull(SseParser.parseSingleResponse("ikke json"))
    }

    // ───────────────────────── Cooldown-regler ─────────────────────────

    @Test
    fun cooldownRules() {
        assertEquals(60_000L, cooldownMsFor(AttemptResult.HttpFailure(429, null)))
        assertEquals(120_000L, cooldownMsFor(AttemptResult.HttpFailure(429, 120)))
        assertEquals(3_600_000L, cooldownMsFor(AttemptResult.HttpFailure(402, null)))
        assertEquals(600_000L, cooldownMsFor(AttemptResult.HttpFailure(401, null)))
        assertEquals(30_000L, cooldownMsFor(AttemptResult.HttpFailure(503, null)))
        assertEquals(30_000L, cooldownMsFor(AttemptResult.NetworkFailure("timeout")))
        assertEquals(0L, cooldownMsFor(AttemptResult.Success("x")))
    }

    // ───────────────────────── Fallback-kæde ─────────────────────────

    private fun provider(preset: CloudProviderPreset) = ResolvedProvider(
        preset = preset,
        apiKey = "test-key-${preset.id}",
        model = preset.defaultModel.ifBlank { "custom-model" },
        baseUrl = preset.defaultBaseUrl.ifBlank { "https://example.invalid/v1" }
    )

    @Test
    fun fallback429ThenNextProviderThenLocalFallback() {
        val primary = provider(CloudProviderPreset.GEMINI)
        val secondary = provider(CloudProviderPreset.GROQ)
        val providers = listOf(primary, secondary)
        val cooldowns = mutableMapOf<String, Long>()
        val seen = mutableListOf<String>()

        val outcome = executeGeneration(
            providers = providers,
            cooldowns = cooldowns,
            nowMs = 1_000_000L,
            attempt = { resolved, _ ->
                seen.add(resolved.providerId)
                when (resolved.providerId) {
                    "gemini" -> AttemptResult.HttpFailure(429, null)
                    else -> AttemptResult.HttpFailure(503, null)
                }
            },
            onDelta = {},
            isCancelled = { false }
        )

        // Gemini fik 429, Groq fik 503 — begge fejlede, så motoren bruger
        // CoachFallbackEngine (GenerationOutcome.AllFailed).
        assertEquals(listOf("gemini", "groq"), seen)
        assertTrue(outcome is GenerationOutcome.AllFailed)
        // 429-cooldown på 60 s er registreret for Gemini.
        assertEquals(1_060_000L, cooldowns["gemini"])
        assertTrue(cooldowns.containsKey("groq"))
    }

    @Test
    fun fallbackSucceedsOnSecondProvider() {
        val primary = provider(CloudProviderPreset.GEMINI)
        val secondary = provider(CloudProviderPreset.GROQ)
        val cooldowns = mutableMapOf<String, Long>()
        val streamed = mutableListOf<String>()

        val outcome = executeGeneration(
            providers = listOf(primary, secondary),
            cooldowns = cooldowns,
            nowMs = 2_000_000L,
            attempt = { resolved, onDelta ->
                if (resolved.providerId == "gemini") {
                    AttemptResult.HttpFailure(429, 30)
                } else {
                    onDelta("Svar ")
                    onDelta("fra Groq")
                    AttemptResult.Success("Svar fra Groq")
                }
            },
            onDelta = { streamed.add(it) },
            isCancelled = { false }
        )

        assertTrue(outcome is GenerationOutcome.Success)
        val success = outcome as GenerationOutcome.Success
        assertEquals("groq", success.provider.providerId)
        assertEquals("Svar fra Groq", success.text)
        assertEquals(listOf("Svar ", "fra Groq"), streamed)
        assertEquals(2_030_000L, cooldowns["gemini"])
        assertNull(cooldowns["groq"])
    }

    @Test
    fun coolingDownProviderIsSkipped() {
        val primary = provider(CloudProviderPreset.GEMINI)
        val secondary = provider(CloudProviderPreset.GROQ)
        val cooldowns = mutableMapOf("gemini" to 5_000_000L) // stadig afkølet ved nowMs
        var primaryAttempted = false

        val outcome = executeGeneration(
            providers = listOf(primary, secondary),
            cooldowns = cooldowns,
            nowMs = 4_000_000L,
            attempt = { resolved, _ ->
                if (resolved.providerId == "gemini") primaryAttempted = true
                AttemptResult.Success("ok")
            },
            onDelta = {},
            isCancelled = { false }
        )

        assertTrue(outcome is GenerationOutcome.Success)
        assertEquals(false, primaryAttempted)
    }

    @Test
    fun cancellationStopsChainImmediately() {
        val primary = provider(CloudProviderPreset.GEMINI)
        val secondary = provider(CloudProviderPreset.GROQ)
        var attempts = 0

        val outcome = executeGeneration(
            providers = listOf(primary, secondary),
            cooldowns = mutableMapOf(),
            nowMs = 0L,
            attempt = { _, _ ->
                attempts++
                AttemptResult.Cancelled
            },
            onDelta = {},
            isCancelled = { false }
        )

        assertEquals(GenerationOutcome.Cancelled, outcome)
        assertEquals(1, attempts)
    }
}
