package com.aiguitarcoach.ai

import com.aiguitarcoach.data.CoachLanguage
import com.aiguitarcoach.data.Exercise
import com.aiguitarcoach.data.ExerciseCategory
import com.aiguitarcoach.data.NoteEvent
import java.util.UUID

/**
 * Deterministisk offline-øvelse uden API-nøgle/forbindelse:
 * kromatisk opvarmning (1-2-3-4 på alle strenge) eller power-chord-skift,
 * afhængigt af fokus/ønske. Bruges når AI-generering ikke er mulig.
 */
object FallbackExerciseBuilder {

    fun build(request: ExerciseRequest, language: CoachLanguage): Exercise {
        val da = language == CoachLanguage.DANSK
        val wishLower = request.wish.lowercase()
        val power = request.focus == ExerciseCategory.POWER ||
            wishLower.contains("power") || wishLower.contains("5") && wishLower.contains("skift")

        val notes = if (power) powerChordNotes(request.bars) else chromaticNotes(request.bars)
        val category = request.focus ?: if (power) ExerciseCategory.POWER else ExerciseCategory.SINGLE
        val title = when {
            power && da -> "Power Chord Skift (offline)"
            power -> "Power Chord Shifts (offline)"
            da -> "Kromatisk Opvarmning (offline)"
            else -> "Chromatic Warm-Up (offline)"
        }
        val description = if (power) {
            if (da) {
                "Lav øvelse offline: skift mellem E5, G5 og A5 — én akkord pr. 2 beats. Hold fingrene kompakte (1+3)."
            } else {
                "Offline exercise: shift between E5, G5 and A5 — one chord per 2 beats. Keep fingers compact (1+3)."
            }
        } else {
            if (da) {
                "Lav øvelse offline: 1-2-3-4 på hver streng fra lav E til høj e. Roligt håndled, én finger pr. bånd."
            } else {
                "Offline exercise: 1-2-3-4 on every string from low E to high e. Relaxed wrist, one finger per fret."
            }
        }
        val startBpm = request.startBpm.coerceIn(40, 220)
        return Exercise(
            id = "offline_" + UUID.randomUUID().toString().take(8),
            title = title,
            category = category,
            difficulty = request.difficulty.coerceIn(1, 5),
            tuning = request.tuning,
            startBpm = startBpm,
            targetBpm = (startBpm + 30).coerceAtMost(220),
            description = description,
            notes = notes,
            coachNote = if (da) {
                "Denne øvelse blev lavet offline på enheden (ingen API-nøgle/forbindelse)."
            } else {
                "This exercise was built offline on-device (no API key/connection)."
            }
        )
    }

    /** E5 → G5 → A5 → G5 … som 2-beats slag (strenge 6+5). */
    private fun powerChordNotes(bars: Int): List<NoteEvent> {
        val totalBeats = bars * 4
        val frets = listOf(2, 3, 5, 3)
        val notes = mutableListOf<NoteEvent>()
        var beat = 0f
        var i = 0
        while (beat < totalBeats) {
            val fret = frets[i % frets.size]
            notes += NoteEvent(beat = beat, string = 6, fret = fret, finger = 1, durationBeats = 2f)
            notes += NoteEvent(beat = beat, string = 5, fret = fret, finger = 3, durationBeats = 2f)
            beat += 2f
            i++
        }
        return notes
    }

    /** Kromatisk 1-2-3-4 ned over alle strenge (6 → 1), kvartslag. */
    private fun chromaticNotes(bars: Int): List<NoteEvent> {
        val totalBeats = bars * 4
        val notes = mutableListOf<NoteEvent>()
        var beat = 0f
        var string = 6
        while (beat < totalBeats) {
            for (fret in 1..4) {
                if (beat >= totalBeats) break
                notes += NoteEvent(beat = beat, string = string, fret = fret, finger = fret, durationBeats = 1f)
                beat += 1f
            }
            string = if (string == 1) 6 else string - 1
        }
        return notes
    }
}
