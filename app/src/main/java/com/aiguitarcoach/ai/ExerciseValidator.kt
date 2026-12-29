package com.aiguitarcoach.ai

import com.aiguitarcoach.data.Exercise
import com.aiguitarcoach.data.ExerciseCategory
import com.aiguitarcoach.data.NoteEvent
import com.aiguitarcoach.data.Tuning
import org.json.JSONObject
import java.util.UUID

/**
 * Klient-side validering/normalisering af AI-genererede øvelser.
 * Skemaet matcher appens eksisterende Exercise/NoteEvent-modeller præcist
 * (feltnavne som i ExerciseRepository.parseExercise), men valideres her
 * defensivt, fordi LLM-output ikke kan stoles på.
 */
object ExerciseValidator {

    const val BEATS_PER_BAR = 4 // appen er 4/4 overalt (metronome + TabStripCanvas)
    const val MIN_NOTES = 4
    const val MAX_FRET_SPAN = 5 // samtidige toner må højst spænde over 5 bånd (ekskl. 0)
    const val MAX_TITLE_LENGTH = 60
    const val MAX_DESCRIPTION_LENGTH = 280
    const val MAX_COACH_NOTE_LENGTH = 200

    sealed interface Result {
        data class Valid(val exercise: Exercise, val warnings: List<String> = emptyList()) : Result
        data class Invalid(val errors: List<String>) : Result
    }

    /** Udtræk JSON fra råtekst: fjerner evt. markdown-fences eller finder første {...}-blok. */
    fun extractJson(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        // ```json ... ``` (eller ``` uden sprog)
        val fenceStart = trimmed.indexOf("```")
        if (fenceStart >= 0) {
            val afterFence = trimmed.substring(fenceStart + 3)
            val firstNewline = afterFence.indexOf('\n')
            val bodyStart = if (firstNewline >= 0) firstNewline + 1 else 0
            val body = afterFence.substring(bodyStart)
            val fenceEnd = body.indexOf("```")
            val jsonText = if (fenceEnd >= 0) body.substring(0, fenceEnd) else body
            val objStart = jsonText.indexOf('{')
            val objEnd = jsonText.lastIndexOf('}')
            if (objStart >= 0 && objEnd > objStart) return jsonText.substring(objStart, objEnd + 1)
            return null
        }
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        return if (start >= 0 && end > start) trimmed.substring(start, end + 1) else null
    }

    fun validate(rawText: String, request: ExerciseRequest): Result {
        val jsonText = extractJson(rawText)
            ?: return Result.Invalid(listOf("Svaret indeholdt ikke gyldig json."))
        return validateJson(jsonText, request)
    }

    fun validateJson(jsonText: String, request: ExerciseRequest): Result {
        val obj = try {
            JSONObject(jsonText)
        } catch (_: Exception) {
            return Result.Invalid(listOf("Svaret indeholdt ikke gyldig json."))
        }
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        val title = obj.optString("title").trim()
        if (title.isBlank()) errors += "title mangler eller er tom."
        val safeTitle = title.take(MAX_TITLE_LENGTH)
        if (title.length > MAX_TITLE_LENGTH) warnings += "Titlen blev afkortet."

        val category = runCatching {
            ExerciseCategory.valueOf(obj.optString("category").trim().uppercase())
        }.getOrDefault(request.focus ?: ExerciseCategory.CUSTOM)

        val difficulty = obj.optInt("difficulty", request.difficulty).coerceIn(1, 5)

        val tuning = runCatching {
            Tuning.valueOf(obj.optString("tuning").trim().uppercase())
        }.getOrDefault(request.tuning)

        var startBpm = obj.optInt("startBpm", request.startBpm)
        var targetBpm = obj.optInt("targetBpm", request.startBpm + 30)
        if (startBpm !in 40..220 || targetBpm !in 40..220) {
            warnings += "BPM lå uden for 40-220 og blev justeret."
        }
        startBpm = startBpm.coerceIn(40, 220)
        targetBpm = targetBpm.coerceIn(40, 220)
        if (targetBpm < startBpm) {
            warnings += "Mål-BPM var lavere end start-BPM og blev sat lig start-BPM."
            targetBpm = startBpm
        }

        val description = obj.optString("description").trim().take(MAX_DESCRIPTION_LENGTH)
        val coachNote = obj.optString("coachNote").trim().take(MAX_COACH_NOTE_LENGTH)

        val notesArr = obj.optJSONArray("notes")
        if (notesArr == null) {
            errors += "notes mangler."
        }
        val maxBeatExclusive = request.bars * BEATS_PER_BAR
        val notes = mutableListOf<NoteEvent>()
        if (notesArr != null) {
            for (i in 0 until notesArr.length()) {
                val n = notesArr.optJSONObject(i)
                if (n == null) {
                    errors += "notes[$i] er ikke et objekt."
                    continue
                }
                val hasString = n.has("string") || n.has("stringNumber")
                var valid = true
                if (!n.has("beat")) {
                    errors += "notes[$i] mangler beat."
                    valid = false
                }
                if (!hasString) {
                    errors += "notes[$i] mangler string."
                    valid = false
                }
                if (!n.has("fret")) {
                    errors += "notes[$i] mangler fret."
                    valid = false
                }
                if (!valid) continue

                val beat = n.optDouble("beat", -1.0).toFloat()
                val string = if (n.has("string")) n.optInt("string", -1) else n.optInt("stringNumber", -1)
                val fret = n.optInt("fret", -1)
                val finger = n.optInt("finger", 0).coerceIn(0, 4)
                val durationBeats = if (n.has("durationBeats")) n.optDouble("durationBeats", 0.0).toFloat() else 1f

                if (beat < 0f) errors += "notes[$i].beat ($beat) skal være >= 0."
                if (string !in 1..6) errors += "notes[$i].string ($string) er ugyldig — skal være 1..6 (1=høj e, 6=lav E)."
                if (fret !in 0..24) errors += "notes[$i].fret ($fret) er ugyldig — skal være 0..24."
                if (durationBeats <= 0f) errors += "notes[$i].durationBeats ($durationBeats) skal være > 0."
                if (beat >= maxBeatExclusive) {
                    errors += "notes[$i].beat ($beat) ligger uden for de ${request.bars} takter (maks ${maxBeatExclusive} beats)."
                }
                if (beat >= 0f && string in 1..6 && fret in 0..24 && durationBeats > 0f && beat < maxBeatExclusive) {
                    notes += NoteEvent(
                        beat = beat,
                        string = string,
                        fret = fret,
                        finger = finger,
                        durationBeats = durationBeats
                    )
                }
            }
        }

        if (notesArr != null && notesArr.length() < MIN_NOTES) {
            errors += "For få noter (${notesArr.length()}) — mindst $MIN_NOTES kræves."
        }

        val sorted = notes.sortedBy { it.beat }

        // Gribestræk: samtidige toner (samme beat) må maks spænde over MAX_FRET_SPAN bånd.
        val groups = mutableListOf<List<NoteEvent>>()
        var currentGroup = mutableListOf<NoteEvent>()
        for (note in sorted) {
            if (currentGroup.isEmpty() || kotlin.math.abs(note.beat - currentGroup.first().beat) < 0.01f) {
                currentGroup += note
            } else {
                groups += currentGroup
                currentGroup = mutableListOf(note)
            }
        }
        if (currentGroup.isNotEmpty()) groups += currentGroup
        for (group in groups) {
            val fretted = group.map { it.fret }.filter { it != 0 }
            if (fretted.size >= 2) {
                val span = fretted.max() - fretted.min()
                if (span > MAX_FRET_SPAN) {
                    errors += "Samtidige toner ved beat ${group.first().beat} spænder over $span bånd (maks $MAX_FRET_SPAN) — umuligt at gribe."
                }
            }
        }

        if (errors.isNotEmpty()) return Result.Invalid(errors)

        return Result.Valid(
            exercise = Exercise(
                id = "ai_" + UUID.randomUUID().toString().take(8),
                title = safeTitle,
                category = category,
                difficulty = difficulty,
                tuning = tuning,
                startBpm = startBpm,
                targetBpm = targetBpm,
                description = description,
                notes = sorted,
                coachNote = coachNote
            ),
            warnings = warnings
        )
    }
}
