package com.aiguitarcoach

import com.aiguitarcoach.ai.PromptBuilder
import com.aiguitarcoach.data.CoachLanguage
import com.aiguitarcoach.data.CoachPayload
import com.aiguitarcoach.data.PracticeSession
import com.aiguitarcoach.data.TimingBias
import com.aiguitarcoach.data.WeakTransition
import org.junit.Assert.assertEquals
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
        // Sessionsanalyse: kun faktiske tal fra JSON/sessiondata.
        assertTrue(promptDa.contains("Citér KUN", ignoreCase = true))
        // Generelle spørgsmål har egen, direkte vejledning (ny prompt).
        assertTrue(promptDa.contains("Generelle spørgsmål", ignoreCase = true))
        // Den gamle stive regel "giv ét generelt råd" er fjernet.
        assertFalse(promptDa.contains("giv ét generelt råd"))
        assertTrue(promptDa.contains("Hvordan går det?"))
        assertTrue(promptDa.contains("JSON"))
    }

    @Test
    fun generalQuestionWithoutSessionUsesGeneralGuidance() {
        // Fx "Hvorfor buzzer min E5?" uden gemt øvepas: modellen skal svare
        // direkte med guitar-råd — aldrig "Dataen mangler", aldrig ét-råd-format.
        val messages = PromptBuilder.buildMessages(
            language = CoachLanguage.DANSK,
            userText = "Hvorfor buzzer min E5?",
            payload = null,
            recentSessions = emptyList()
        )
        val joined = messages.joinToString("\n") { it.second }
        assertTrue(joined.contains("Generelle spørgsmål"))
        assertTrue(joined.contains("ALDRIG"))
        assertFalse(joined.contains("giv ét generelt råd"))
        // Ingen opdigtet sessiondata vedhæftes et almindeligt spørgsmål.
        assertEquals("Hvorfor buzzer min E5?", messages.last().second)
        assertFalse(messages.last().second.contains("Sessiondata (JSON)"))
    }

    @Test
    fun sessionAnalysisCitesOnlyRealSessionData() {
        // Med gemt øvepas: VM sender payload + seneste sessioner med,
        // og prompten kræver kun faktiske tal herfra.
        val session = PracticeSession(
            exerciseId = "power-chord-fundament",
            exerciseTitle = "Power Chord Fundament",
            targetBpm = 120,
            achievedBpm = 95,
            accuracyPct = 82.0,
            avgTimingMs = -18.0,
            timingBias = TimingBias.EARLY,
            weakTransitions = payload.weakTransitions,
            pitchNote = "E5"
        )
        val messages = PromptBuilder.buildMessages(
            language = CoachLanguage.DANSK,
            userText = "Hvordan gik mit seneste øvepas?",
            payload = payload,
            recentSessions = listOf(session)
        )
        val joined = messages.joinToString("\n") { it.second }
        assertTrue(joined.contains("Citér KUN"))
        assertTrue(joined.contains("Power Chord Fundament 95/120bpm 82%"))
        val userMessage = messages.last().second
        assertTrue(userMessage.contains("Sessiondata (JSON)"))
        assertTrue(userMessage.contains("\"achieved_bpm\":95"))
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
