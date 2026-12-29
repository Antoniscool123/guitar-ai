package com.aiguitarcoach.ai

import com.aiguitarcoach.data.CoachLanguage
import com.aiguitarcoach.data.CoachPayload
import com.aiguitarcoach.data.PracticeSession
import org.json.JSONArray
import org.json.JSONObject

/**
 * Bygger kompakte, hallucination-sikre prompts til den lokale LLM.
 * Reglen: modellen må KUN citere metrikker der findes i JSON-payloaden.
 */
object PromptBuilder {

    const val SYSTEM_PROMPT_DA =
        "Du er en erfaren guitar-coach. Svar på dansk med maks 3-4 korte, konkrete tips. " +
            "Citér KUN tal og navne der står i den medfølgende JSON. " +
            "Opfind ikke BPM, procenter, akkorder eller sessioner. " +
            "Hvis data mangler, så sig det ærligt og giv ét generelt råd."

    const val SYSTEM_PROMPT_EN =
        "You are an experienced guitar coach. Reply in English with at most 3-4 short, concrete tips. " +
            "Cite ONLY numbers and names present in the JSON payload. " +
            "Do not invent BPM, percentages, chords or sessions. " +
            "If data is missing, say so honestly and give one general tip."

    fun systemPrompt(language: CoachLanguage): String =
        if (language == CoachLanguage.ENGLISH) SYSTEM_PROMPT_EN else SYSTEM_PROMPT_DA

    /** Kompakt session-JSON (≤ ~400 tegn) — sendes ALDRIG med rå lyd. */
    fun payloadJson(payload: CoachPayload): String {
        val weak = JSONArray()
        payload.weakTransitions.take(3).forEach { w ->
            weak.put(
                JSONObject()
                    .put("from", "streng ${w.fromString} bånd ${w.fromFret}")
                    .put("to", "streng ${w.toString} bånd ${w.toFret}")
                    .put("misses", w.misses)
            )
        }
        return JSONObject()
            .put("exercise", payload.exercise)
            .put("target_bpm", payload.targetBpm)
            .put("achieved_bpm", payload.achievedBpm)
            .put("accuracy_pct", payload.accuracyPct.toInt())
            .put("avg_timing_ms", payload.avgTimingMs.toInt())
            .put("timing_bias", payload.timingBias)
            .put("weak_transitions", weak)
            .put("pitch_note", payload.pitchNote)
            .toString()
    }

    fun payloadFromSession(session: PracticeSession): CoachPayload = CoachPayload(
        exercise = session.exerciseTitle,
        targetBpm = session.targetBpm,
        achievedBpm = session.achievedBpm,
        accuracyPct = session.accuracyPct,
        avgTimingMs = session.avgTimingMs,
        timingBias = when (session.timingBias) {
            com.aiguitarcoach.data.TimingBias.EARLY -> "tidlig"
            com.aiguitarcoach.data.TimingBias.LATE -> "sen"
            com.aiguitarcoach.data.TimingBias.PRECISE -> "præcis"
        },
        weakTransitions = session.weakTransitions,
        pitchNote = session.pitchNote
    )

    /** Byg komplette chat-beskeder (system + historie + aktuel bruger). */
    fun buildMessages(
        language: CoachLanguage,
        userText: String,
        payload: CoachPayload? = null,
        recentSessions: List<PracticeSession> = emptyList(),
        history: List<LlmMessage> = emptyList()
    ): List<Pair<String, String>> {
        val messages = mutableListOf<Pair<String, String>>()
        messages.add("system" to systemPrompt(language))
        if (recentSessions.isNotEmpty()) {
            // Kompakt linjeformat (færre tokens = lavere TTFT): "- Em 92/100bpm 92% tidlig -18ms"
            val summary = recentSessions.take(5).joinToString("\n") { s ->
                "- ${s.exerciseTitle} ${s.achievedBpm}/${s.targetBpm}bpm " +
                    "${s.accuracyPct.toInt()}% ${biasDa(s)} ${s.avgTimingMs.toInt()}ms"
            }
            messages.add("system" to "Seneste sessioner:\n$summary")
        }
        // Kun seneste få chat-turer sendes med (max 8 beskeder) — hele historikken
        // hver gang ville være dyrt i input-tokens og ødelægge prompt-cache-hits.
        history.filter { it.role == "user" || it.role == "assistant" }
            .takeLast(8)
            .forEach { messages.add(it.role to it.content) }
        val userWithData = if (payload != null) {
            "$userText\n\nSessiondata (JSON):\n${payloadJson(payload)}"
        } else userText
        messages.add("user" to userWithData)
        return messages
    }

    fun buildPromptString(
        language: CoachLanguage,
        userText: String,
        payload: CoachPayload? = null,
        recentSessions: List<PracticeSession> = emptyList(),
        history: List<LlmMessage> = emptyList()
    ): String = buildMessages(language, userText, payload, recentSessions, history)
        .joinToString("\n\n") { (role, content) -> "[$role]\n$content" }

    /** Typede beskeder til cloud-motoren (samme indhold som [buildMessages]). */
    fun buildLlmMessages(
        language: CoachLanguage,
        userText: String,
        payload: CoachPayload? = null,
        recentSessions: List<PracticeSession> = emptyList(),
        history: List<LlmMessage> = emptyList()
    ): List<LlmMessage> = buildMessages(language, userText, payload, recentSessions, history)
        .map { (role, content) -> LlmMessage(role, content) }

    private fun biasDa(s: PracticeSession): String = when (s.timingBias) {
        com.aiguitarcoach.data.TimingBias.EARLY -> "tidlig"
        com.aiguitarcoach.data.TimingBias.LATE -> "sen"
        com.aiguitarcoach.data.TimingBias.PRECISE -> "præcis"
    }
}
