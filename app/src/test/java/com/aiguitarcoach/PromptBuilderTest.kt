package com.aiguitarcoach

import com.aiguitarcoach.ai.PromptBuilder
import com.aiguitarcoach.data.CoachLanguage
import com.aiguitarcoach.data.CoachPayload
import com.aiguitarcoach.data.WeakTransition
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptBuilderTest {

    private val payload = CoachPayload(
        exercise = "Power Chord Fundament",
        targetBpm = 120,
        achievedBpm = 95,
        accuracyPct = 82.0,
        avgTimingMs = -18.0,
        timingBias = "tidlig",
        weakTransitions = listOf(WeakTransition(fromFret = 3, toFret = 5, fromString = 6, toString = 5, misses = 4)),
        pitchNote = "E5"
    )

    @Test
    fun payloadJsonContainsOnlyRealMetrics() {
        val json = PromptBuilder.payloadJson(payload)
        assertTrue(json.contains("Power Chord Fundament"))
        assertTrue(json.contains("95"))
        assertTrue(json.contains("E5"))
        assertTrue(json.contains("tidlig"))
    }

    @Test
    fun promptIncludesAntiHallucinationRule() {
        val promptDa = PromptBuilder.buildPromptString(CoachLanguage.DANSK, "Hvordan går det?", payload)
        assertTrue(promptDa.contains("Citér KUN", ignoreCase = true) || promptDa.contains("data mangler", ignoreCase = true))
        assertTrue(promptDa.contains("Hvordan går det?"))
        assertTrue(promptDa.contains("JSON"))
    }

    @Test
    fun danishSystemPromptByDefault() {
        val system = PromptBuilder.systemPrompt(CoachLanguage.DANSK)
        assertTrue(system.contains("guitar-coach"))
        assertFalse(system.contains("Respond in English"))
    }

    @Test
    fun englishSystemPromptWhenSelected() {
        val system = PromptBuilder.systemPrompt(CoachLanguage.ENGLISH)
        assertTrue(system.contains("English"))
    }
}
