package com.aiguitarcoach.ai

import com.aiguitarcoach.data.CoachLanguage
import com.aiguitarcoach.data.Exercise
import com.aiguitarcoach.data.ExerciseCategory
import com.aiguitarcoach.data.PracticeSession
import com.aiguitarcoach.data.Tuning
import org.json.JSONArray
import org.json.JSONObject

/** Brugerens ønsker til en ny øvelse (fra generator-sheetet i UI'en). */
data class ExerciseRequest(
    val wish: String = "",
    val focus: ExerciseCategory? = null, // null = auto
    val difficulty: Int = 2,
    val bars: Int = 4,
    val startBpm: Int = 80,
    val tuning: Tuning = Tuning.STANDARD
)

sealed interface ExerciseGenerateResult {
    data class Success(val exercise: Exercise, val warnings: List<String> = emptyList()) : ExerciseGenerateResult
    data class Failed(val message: String, val errors: List<String> = emptyList()) : ExerciseGenerateResult
    data object NotConfigured : ExerciseGenerateResult
    data object Cancelled : ExerciseGenerateResult
}

/**
 * Genererer spilbare øvelser via cloud-motoren (ikke-streamet), med
 * provider-tilpasset struktureret output:
 * 1) response_format json_schema (hvor understøttet, fx Gemini)
 * 2) ved HTTP 400/422: response_format json_object (fx DeepSeek)
 * 3) ved fortsat afvisning: uden response_format (JSON udtrækkes evt. fra fences)
 * Validering sker lokalt ([ExerciseValidator]); ved fejl laves ét retry med
 * den konkrete fejl i prompten. finish_reason == "length" behandles som fejl,
 * så afskåret JSON aldrig accepteres.
 */
class ExerciseGenerator(
    private val chatOnce: suspend (List<LlmMessage>, JSONObject?) -> ChatOnceResult
) {
    constructor(engine: CloudLlmEngine) : this({ messages, responseFormat ->
        engine.chatOnce(messages, TEMPERATURE, MAX_TOKENS, responseFormat)
    })

    suspend fun generate(
        request: ExerciseRequest,
        language: CoachLanguage,
        lastSession: PracticeSession? = null
    ): ExerciseGenerateResult {
        val da = language == CoachLanguage.DANSK
        var messages = listOf(
            LlmMessage("system", buildSystemPrompt(language, request)),
            LlmMessage("user", buildUserPrompt(language, request, lastSession))
        )
        var lastErrors: List<String> = emptyList()

        // Ét automatisk retry ved valideringsfejl/afskåret svar.
        for (attempt in 0..1) {
            val result = callWithFormatFallback(messages)

            when (result) {
                ChatOnceResult.NotConfigured -> return ExerciseGenerateResult.NotConfigured
                ChatOnceResult.Cancelled -> return ExerciseGenerateResult.Cancelled
                is ChatOnceResult.HttpFailure -> return ExerciseGenerateResult.Failed(
                    message = httpErrorMessage(result.code, da),
                    errors = listOf("HTTP ${result.code}")
                )
                is ChatOnceResult.NetworkFailure -> return ExerciseGenerateResult.Failed(
                    message = if (da) {
                        "Ingen forbindelse — tjek netværk, eller lav en øvelse offline."
                    } else {
                        "No connection — check the network, or build the exercise offline."
                    },
                    errors = listOf(result.message)
                )
                is ChatOnceResult.Success -> {
                    if (result.finishReason == "length") {
                        lastErrors = listOf(
                            if (da) {
                                "Svaret blev afskåret (finish_reason=length) — hold dig til " +
                                    "${request.bars} takter og færre, kortere toner."
                            } else {
                                "The response was cut off (finish_reason=length) — stick to " +
                                    "${request.bars} bars with fewer, shorter notes."
                            }
                        )
                    } else {
                        when (val validation = ExerciseValidator.validate(result.text, request)) {
                            is ExerciseValidator.Result.Valid -> return ExerciseGenerateResult.Success(
                                exercise = validation.exercise,
                                warnings = validation.warnings
                            )
                            is ExerciseValidator.Result.Invalid -> lastErrors = validation.errors
                        }
                    }
                    // Retry med konkret fejl-feedback (assistant = det ugyldige svar).
                    if (attempt < 1) {
                        messages = messages + listOf(
                            LlmMessage("assistant", result.text),
                            LlmMessage("user", buildRetryPrompt(language, request, lastErrors))
                        )
                    }
                }
            }
        }

        return ExerciseGenerateResult.Failed(
            message = if (da) {
                "AI'en kunne ikke lave en gyldig øvelse. Prøv igen med en anden instruks, eller brug offline-øvelsen."
            } else {
                "The AI could not produce a valid exercise. Try again with a different instruction, or use the offline exercise."
            },
            errors = lastErrors
        )
    }

    /** json_schema → json_object → uden format (springer videre ved HTTP 400/422). */
    private suspend fun callWithFormatFallback(messages: List<LlmMessage>): ChatOnceResult {
        var result = chatOnce(messages, buildSchemaResponseFormat())
        if (result.isFormatRejection()) {
            result = chatOnce(messages, buildJsonObjectResponseFormat())
        }
        if (result.isFormatRejection()) {
            result = chatOnce(messages, null)
        }
        return result
    }

    private fun ChatOnceResult.isFormatRejection(): Boolean =
        this is ChatOnceResult.HttpFailure && (code == 400 || code == 422)

    private fun httpErrorMessage(code: Int, da: Boolean): String = when (code) {
        401, 403 -> if (da) {
            "API-nøglen blev afvist (401). Tjek nøglen for denne udbyder i Indstillinger."
        } else {
            "API key rejected (401). Check the key for this provider in Settings."
        }
        402 -> if (da) {
            "Ingen kreditter/kvote tilbage hos udbyderen (402)."
        } else {
            "No credits/quota left at the provider (402)."
        }
        429 -> if (da) {
            "For mange kald (429) — vent et øjeblik og prøv igen."
        } else {
            "Rate limited (429) — wait a moment and try again."
        }
        400, 422 -> if (da) {
            "Udbyderen afviste forespørgslen (HTTP $code)."
        } else {
            "The provider rejected the request (HTTP $code)."
        }
        else -> if (da) {
            "Udbyderen fejlede (HTTP $code). Prøv igen."
        } else {
            "The provider failed (HTTP $code). Please try again."
        }
    }

    companion object {
        const val MAX_TOKENS = 3072 // reasoning/thinking-tokens må ikke klippe JSON'en
        const val TEMPERATURE = 0.6f

        /** response_format med json_schema (strict, flad struktur, ingen min/max i skemaet). */
        fun buildSchemaResponseFormat(): JSONObject {
            val noteSchema = JSONObject()
                .put("type", "object")
                .put("additionalProperties", false)
                .put("required", JSONArray().put("beat").put("string").put("fret").put("finger").put("durationBeats"))
                .put(
                    "properties",
                    JSONObject()
                        .put("beat", JSONObject().put("type", "number"))
                        .put("string", JSONObject().put("type", "integer"))
                        .put("fret", JSONObject().put("type", "integer"))
                        .put("finger", JSONObject().put("type", "integer"))
                        .put("durationBeats", JSONObject().put("type", "number"))
                )
            val schema = JSONObject()
                .put("type", "object")
                .put("additionalProperties", false)
                .put(
                    "required",
                    JSONArray()
                        .put("title").put("category").put("difficulty").put("tuning")
                        .put("startBpm").put("targetBpm").put("description").put("coachNote").put("notes")
                )
                .put(
                    "properties",
                    JSONObject()
                        .put("title", JSONObject().put("type", "string"))
                        .put(
                            "category",
                            JSONObject().put("type", "string")
                                .put("enum", JSONArray().put("POWER").put("SINGLE").put("SPEED").put("OPEN").put("RHYTHM").put("CUSTOM"))
                        )
                        .put("difficulty", JSONObject().put("type", "integer"))
                        .put(
                            "tuning",
                            JSONObject().put("type", "string")
                                .put("enum", JSONArray().put("STANDARD").put("DROP_D").put("EB_STANDARD"))
                        )
                        .put("startBpm", JSONObject().put("type", "integer"))
                        .put("targetBpm", JSONObject().put("type", "integer"))
                        .put("description", JSONObject().put("type", "string"))
                        .put("coachNote", JSONObject().put("type", "string"))
                        .put("notes", JSONObject().put("type", "array").put("items", noteSchema))
                )
            return JSONObject()
                .put("type", "json_schema")
                .put(
                    "json_schema",
                    JSONObject()
                        .put("name", "guitar_exercise")
                        .put("strict", true)
                        .put("schema", schema)
                )
        }

        fun buildJsonObjectResponseFormat(): JSONObject =
            JSONObject().put("type", "json_object")

        fun buildSystemPrompt(language: CoachLanguage, request: ExerciseRequest): String {
            return if (language == CoachLanguage.DANSK) {
                "Du er en guitar-øvelsesgenerator. Svar KUN med json (ingen markdown-fences, ingen forklaring).\n" +
                    "Præcis struktur: {\"title\":\"...\",\"category\":\"POWER\",\"difficulty\":2,\"tuning\":\"STANDARD\",\"startBpm\":80,\"targetBpm\":110,\"description\":\"kort\",\"coachNote\":\"kort tip\",\"notes\":[{\"beat\":0,\"string\":6,\"fret\":2,\"finger\":1,\"durationBeats\":1},{\"beat\":1,\"string\":5,\"fret\":2,\"finger\":3,\"durationBeats\":1}]}\n" +
                    "Regler: 4/4-takt, ${request.bars} takter i alt. string: 1=høj e (tyndeste streng, øverst), 6=lav E (tykeste, nederst).\n" +
                    "Kun realistiske gribebræt-positioner: samtidige toner (samme beat) må højst spænde over 4 bånd — løse strenge (fret 0) tæller ikke med. " +
                    "beat starter ved 0 og er stigende; beat+durationBeats skal være inden for ${request.bars * 4} beats. " +
                    "category skal være POWER, SINGLE, SPEED, OPEN, RHYTHM eller CUSTOM. tuning skal være STANDARD, DROP_D eller EB_STANDARD. " +
                    "Skriv title, description og coachNote på dansk. startBpm/targetBpm er heltal, targetBpm >= startBpm."
            } else {
                "You are a guitar exercise generator. Reply ONLY with json (no markdown fences, no explanation).\n" +
                    "Exact structure: {\"title\":\"...\",\"category\":\"POWER\",\"difficulty\":2,\"tuning\":\"STANDARD\",\"startBpm\":80,\"targetBpm\":110,\"description\":\"short\",\"coachNote\":\"short tip\",\"notes\":[{\"beat\":0,\"string\":6,\"fret\":2,\"finger\":1,\"durationBeats\":1},{\"beat\":1,\"string\":5,\"fret\":2,\"finger\":3,\"durationBeats\":1}]}\n" +
                    "Rules: 4/4 time, ${request.bars} bars in total. string: 1=high e (thinnest, top), 6=low E (thickest, bottom).\n" +
                    "Only realistic fretboard positions: simultaneous notes (same beat) must span at most 4 frets — open strings (fret 0) don't count. " +
                    "beat starts at 0 and increases; beat+durationBeats must stay within ${request.bars * 4} beats. " +
                    "category must be POWER, SINGLE, SPEED, OPEN, RHYTHM or CUSTOM. tuning must be STANDARD, DROP_D or EB_STANDARD. " +
                    "Write title, description and coachNote in English. startBpm/targetBpm are integers, targetBpm >= startBpm."
            }
        }

        fun buildUserPrompt(
            language: CoachLanguage,
            request: ExerciseRequest,
            lastSession: PracticeSession?
        ): String {
            val da = language == CoachLanguage.DANSK
            val wish = request.wish.trim()
            val focusText = request.focus?.let { categoryLabel(it, da) } ?: if (da) "Automatisk" else "Automatic"
            val sb = StringBuilder()
            if (da) {
                sb.append("Lav en guitarøvelse.\n")
                sb.append("Ønske: ${wish.ifBlank { "(brug fokus/længde/niveau)" }}\n")
                sb.append("Fokus: $focusText\n")
                sb.append("Niveau: ${request.difficulty}/5\n")
                sb.append("Længde: ${request.bars} takter (4/4)\n")
                sb.append("Start-BPM: ${request.startBpm} (targetBpm skal være >= startBpm, typisk +20-40)\n")
                sb.append("Stemning: ${request.tuning.label}")
            } else {
                sb.append("Create a guitar exercise.\n")
                sb.append("Wish: ${wish.ifBlank { "(use focus/length/level)" }}\n")
                sb.append("Focus: $focusText\n")
                sb.append("Level: ${request.difficulty}/5\n")
                sb.append("Length: ${request.bars} bars (4/4)\n")
                sb.append("Start BPM: ${request.startBpm} (targetBpm must be >= startBpm, typically +20-40)\n")
                sb.append("Tuning: ${request.tuning.label}")
            }
            if (lastSession != null) {
                val weak = lastSession.weakTransitions.take(3).joinToString(", ") { w ->
                    if (da) {
                        "streng ${w.fromString} bånd ${w.fromFret} → streng ${w.toString} bånd ${w.toFret} (${w.misses} fejl)"
                    } else {
                        "string ${w.fromString} fret ${w.fromFret} -> string ${w.toString} fret ${w.toFret} (${w.misses} misses)"
                    }
                }
                if (da) {
                    sb.append("\nSeneste øvepas: ${lastSession.exerciseTitle} — ${lastSession.achievedBpm}/${lastSession.targetBpm} BPM, ")
                    sb.append("${lastSession.accuracyPct.toInt()}% nøjagtighed.")
                    if (weak.isNotEmpty()) {
                        sb.append("\nSvageste skift: $weak. Lav en målrettet drill der træner netop disse skift.")
                    }
                } else {
                    sb.append("\nLatest session: ${lastSession.exerciseTitle} — ${lastSession.achievedBpm}/${lastSession.targetBpm} BPM, ")
                    sb.append("${lastSession.accuracyPct.toInt()}% accuracy.")
                    if (weak.isNotEmpty()) {
                        sb.append("\nWeakest shifts: $weak. Make a targeted drill training exactly these shifts.")
                    }
                }
            }
            return sb.toString()
        }

        fun buildRetryPrompt(
            language: CoachLanguage,
            request: ExerciseRequest,
            errors: List<String>
        ): String {
            val errorText = errors.joinToString("\n") { "- $it" }
            return if (language == CoachLanguage.DANSK) {
                "Dit sidste svar var ugyldigt:\n$errorText\n" +
                    "Ret fejlene og svar igen KUN med gyldig json i præcis samme struktur. " +
                    "Husk: string 1=høj e, 6=lav E; samtidige toner må højst spænde over 4 bånd (løse strenge 0 undtaget); " +
                    "alle beats skal være inden for ${request.bars * 4} beats (${request.bars} takter)."
            } else {
                "Your last reply was invalid:\n$errorText\n" +
                    "Fix the errors and reply again ONLY with valid json in exactly the same structure. " +
                    "Remember: string 1=high e, 6=low E; simultaneous notes must span at most 4 frets (open strings 0 excluded); " +
                    "all beats must be within ${request.bars * 4} beats (${request.bars} bars)."
            }
        }

        private fun categoryLabel(category: ExerciseCategory, da: Boolean): String = when (category) {
            ExerciseCategory.POWER -> if (da) "Power chords" else "Power chords"
            ExerciseCategory.SINGLE -> if (da) "Single-note" else "Single-note"
            ExerciseCategory.SPEED -> if (da) "Speed drills" else "Speed drills"
            ExerciseCategory.OPEN -> if (da) "Åbne akkorder" else "Open chords"
            ExerciseCategory.RHYTHM -> if (da) "Rytme" else "Rhythm"
            ExerciseCategory.CUSTOM -> if (da) "Egne" else "Custom"
            ExerciseCategory.ALL -> if (da) "Alle" else "All"
        }
    }
}
