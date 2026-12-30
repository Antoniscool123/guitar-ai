package com.aiguitarcoach

import com.aiguitarcoach.ai.LlmMessage
import com.aiguitarcoach.ai.SseParser
import com.aiguitarcoach.ai.buildChatBodyJson
import com.aiguitarcoach.ai.chatMaxTokens
import com.aiguitarcoach.ai.emptyResponseReason
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regressionstests for chat-buggen efter "Test forbindelsen virker":
 * skyen svarede tomt i chatten (0 tegn) og appen faldt tilbage på
 * basis-coachen med uklar besked. Dækker SSE-parsing med/uden mellemrum
 * efter data:, CRLF, kommentarlinjer, tomme choices, delta.content som
 * JSON-null/manglende, content som dele-array, danske tegn, ikke-streamende
 * JSON-fallback, præcis diagnose ved tomt svar samt chat-max_tokens-loftet.
 */
class CloudStreamingFixTest {

    private fun deltaLine(contentJson: String): String =
        "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":$contentJson},\"finish_reason\":null}]}"

    // ───────────────────────── SSE-linjeformater ─────────────────────────

    @Test
    fun dataPrefixWithAndWithoutSpaceParses() {
        val withSpace = SseParser.parseLine(deltaLine("\"Hej \""))
        assertTrue(withSpace is SseParser.Event.Delta)
        assertEquals("Hej ", (withSpace as SseParser.Event.Delta).text)

        val withoutSpace = SseParser.parseLine(
            "data:{\"choices\":[{\"delta\":{\"content\":\"æøå\"},\"finish_reason\":null}]}"
        )
        assertTrue(withoutSpace is SseParser.Event.Delta)
        assertEquals("æøå", (withoutSpace as SseParser.Event.Delta).text)
    }

    @Test
    fun crlfAndSurroundingWhitespaceTolerated() {
        val event = SseParser.parseLine(deltaLine("\"linje\"") + "\r")
        assertEquals("linje", (event as SseParser.Event.Delta).text)
    }

    @Test
    fun commentKeepAliveAndEmptyLinesIgnored() {
        assertTrue(SseParser.parseLine(": keep-alive") is SseParser.Event.Ignore)
        assertTrue(SseParser.parseLine("") is SseParser.Event.Ignore)
        assertTrue(SseParser.parseLine("   ") is SseParser.Event.Ignore)
        assertTrue(SseParser.parseLine("event: message") is SseParser.Event.Ignore)
    }

    @Test
    fun doneMarkerStopsWithAndWithoutSpace() {
        assertTrue(SseParser.parseLine("data: [DONE]") is SseParser.Event.Done)
        assertTrue(SseParser.parseLine("data:[DONE]") is SseParser.Event.Done)
    }

    // ───────────────────────── Chunk-varianter ─────────────────────────

    @Test
    fun emptyChoicesUsageChunkIgnored() {
        val event = SseParser.parseLine("data: {\"choices\":[],\"usage\":{\"total_tokens\":5}}")
        assertTrue(event is SseParser.Event.Ignore)
    }

    @Test
    fun deltaContentJsonNullIsIgnoredNeverLiteralNullString() {
        val event = SseParser.parseLine(deltaLine("null"))
        assertTrue(event is SseParser.Event.Ignore)
    }

    @Test
    fun roleOnlyDeltaIgnored() {
        val event = SseParser.parseLine(
            "data: {\"choices\":[{\"delta\":{\"role\":\"assistant\"},\"finish_reason\":null}]}"
        )
        assertTrue(event is SseParser.Event.Ignore)
    }

    @Test
    fun missingDeltaFallsBackToMessageContent() {
        val event = SseParser.parseLine(
            "data: {\"choices\":[{\"message\":{\"content\":\"Fra message-felt\"}}]}"
        )
        assertEquals("Fra message-felt", (event as SseParser.Event.Delta).text)
    }

    @Test
    fun contentAsPartsArrayIsJoinedWithDanishChars() {
        val event = SseParser.parseLine(
            deltaLine("[{\"type\":\"text\",\"text\":\"Hej \"},{\"type\":\"text\",\"text\":\"æøå\"}]")
        )
        assertEquals("Hej æøå", (event as SseParser.Event.Delta).text)
    }

    @Test
    fun errorChunkYieldsErrorEvent() {
        val event = SseParser.parseLine("data: {\"error\":{\"message\":\"boom fejl\"}}")
        assertTrue(event is SseParser.Event.Error)
        assertEquals("boom fejl", (event as SseParser.Event.Error).message)
    }

    @Test
    fun finishReasonLengthDetected() {
        val chunk = "{\"choices\":[{\"delta\":{},\"finish_reason\":\"length\"}]}"
        assertEquals("length", SseParser.parseFinishReason(chunk))
        val stopChunk = "{\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}"
        assertEquals("stop", SseParser.parseFinishReason(stopChunk))
        val nullChunk = "{\"choices\":[{\"delta\":{},\"finish_reason\":null}]}"
        assertEquals(null, SseParser.parseFinishReason(nullChunk))
    }

    // ───────────────────────── Ikke-streamende JSON ─────────────────────────

    @Test
    fun singleResponseParsesMessageContent() {
        val body = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"Samlet æøå svar\"},\"finish_reason\":\"stop\"}]}"
        assertEquals("Samlet æøå svar", SseParser.parseSingleResponse(body))
        assertEquals(null, SseParser.parseSingleError(body))
    }

    @Test
    fun singleResponseEmptyChoicesAndNullContentAreNullNotNullString() {
        assertEquals(null, SseParser.parseSingleResponse("{\"choices\":[]}"))
        assertEquals(null, SseParser.parseSingleResponse("{\"choices\":[{\"message\":{\"content\":null}}]}"))
    }

    @Test
    fun singleErrorObjectDetected() {
        val body = "{\"error\":{\"message\":\"Quota fejl hos provider\",\"type\":\"rate_limit\"}}"
        assertEquals("Quota fejl hos provider", SseParser.parseSingleError(body))
        assertEquals(null, SseParser.parseSingleResponse(body))
    }

    @Test
    fun extractTextHandlesNullAndArrays() {
        assertEquals("", SseParser.extractText(null))
        assertEquals("", SseParser.extractText(org.json.JSONObject.NULL))
        val parts = JSONArray()
        parts.put("første ")
        parts.put(org.json.JSONObject().put("text", "æøå"))
        assertEquals("første æøå", SseParser.extractText(parts))
    }

    // ───────────────────────── Tom-svar-diagnose ─────────────────────────

    @Test
    fun emptyResponseReasonIsPrecise() {
        assertTrue(emptyResponseReason("length", true, false).contains("length"))
        assertTrue(emptyResponseReason(null, true, false).contains("ingen tekst-deltaer"))
        assertTrue(emptyResponseReason(null, false, true).contains("tom body"))
        assertTrue(emptyResponseReason(null, false, false).contains("manglende choices"))
    }

    // ───────────────────────── Chat max_tokens-loft ─────────────────────────

    @Test
    fun chatMaxTokensFloorsThinkingBudget() {
        assertEquals(1024, chatMaxTokens(256))
        assertEquals(1024, chatMaxTokens(128))
        assertEquals(1024, chatMaxTokens(0))
        assertEquals(2048, chatMaxTokens(2048))
    }

    // ───────────────────────── Besked-validering før afsendelse ─────────────────────────

    @Test
    fun bodyFiltersBlankAndInvalidRoleMessages() {
        val body = buildChatBodyJson(
            model = "gemini-3.5-flash-lite",
            messages = listOf(
                LlmMessage("user", "  "),
                LlmMessage("assistant", ""),
                LlmMessage("tool", "ugyldig rolle"),
                LlmMessage("user", "hej")
            ),
            temperature = 0.6f,
            maxTokens = 1024,
            stream = true,
            responseFormat = null,
            omitSamplingParams = true
        )
        val sent = body.getJSONArray("messages")
        assertEquals(1, sent.length())
        assertEquals("hej", sent.getJSONObject(0).optString("content"))
        assertEquals("user", sent.getJSONObject(0).optString("role"))
    }

    @Test
    fun bodyRejectsAllBlankMessages() {
        assertThrows(IllegalArgumentException::class.java) {
            buildChatBodyJson(
                model = "gemini-3.5-flash-lite",
                messages = listOf(LlmMessage("user", " "), LlmMessage("assistant", "")),
                temperature = 0.6f,
                maxTokens = 1024,
                stream = true,
                responseFormat = null,
                omitSamplingParams = true
            )
        }
    }
}
