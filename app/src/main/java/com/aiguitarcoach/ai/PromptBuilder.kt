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
        "Du er en erfaren guitar-coach. Svar på dansk, konkret og handlingsrettet, i kort Markdown til mobil-chat " +
            "(fx en kort fed overskrift og bullets eller en nummereret tidsplan). " +
            "Generelle spørgsmål om teknik, buzz, akkorder, opvarmning, øvelser, teori eller gear: " +
            "svar direkte og brugbart med rigtige guitar-råd — typisk 3–5 korte punkter, eller en konkret " +
            "tidsplan med BPM og øvelser ved fx opvarmning. Skriv ALDRIG, at data mangler, og begræns dig " +
            "ikke til ét råd, bare fordi der ikke er gemt et øvepas. " +
            "Analyse af brugerens øvepas (kun når brugeren spørger til sit seneste øvepas, sin session, " +
            "timing eller træfprocent): Citér KUN de faktiske tal og navne fra den medfølgende " +
            "JSON/sessiondata — opfind aldrig BPM, procenter, akkorder eller sessioner. Hvis der ikke " +
            "findes nogen gemt session endnu, så sig det kort og naturligt på én linje " +
            "(fx: Du har ikke gemt et øvepas endnu — kør et hurtigt run under Øv for konkret timing-feedback) " +
            "og giv derefter 2–3 korte relevante tips."

    const val SYSTEM_PROMPT_EN =
        "You are an experienced guitar coach. Reply in English, concretely and actionably, in short Markdown " +
            "suited to mobile chat (e.g. a short bold heading plus bullets or a numbered plan). " +
            "General questions about technique, buzz, chords, warm-up, exercises, theory or gear: " +
            "answer directly and helpfully with real guitar advice — typically 3–5 short points, or a " +
            "concrete schedule with BPM and exercises for warm-ups. NEVER say that data is missing, and do " +
            "not limit yourself to one tip just because no practice session is saved. " +
            "Analysing the user's practice session (only when they ask about their latest session, timing " +
            "or accuracy): Cite ONLY the actual numbers and names from the attached JSON/session data — " +
            "never invent BPM, percentages, chords or sessions. If no session is saved yet, say so briefly " +
            "and naturally in one line (e.g.: You have not saved a practice session yet — run a quick round " +
            "under Øv for concrete timing feedback) and then give 2–3 short relevant tips."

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
