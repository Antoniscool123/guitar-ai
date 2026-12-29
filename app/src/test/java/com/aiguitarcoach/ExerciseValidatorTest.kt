package com.aiguitarcoach

import com.aiguitarcoach.ai.ExerciseRequest
import com.aiguitarcoach.ai.ExerciseValidator
import com.aiguitarcoach.data.ExerciseCategory
import com.aiguitarcoach.data.Tuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseValidatorTest {

    private val request = ExerciseRequest(
        wish = "hurtige skift mellem E5, G5 og A5",
        focus = ExerciseCategory.POWER,
        difficulty = 2,
        bars = 4,
        startBpm = 80,
        tuning = Tuning.STANDARD
    )

    private fun note(beat: Double, string: Int, fret: Int, dur: Double = 1.0): String =
        """{"beat":$beat,"string":$string,"fret":$fret,"finger":1,"durationBeats":$dur}"""

    private fun exerciseJson(
        notes: List<String>,
        title: String = "Power Chord Skift",
        category: String = "POWER",
        difficulty: Int = 2,
        startBpm: Int = 80,
        targetBpm: Int = 110
    ): String =
        """{"title":"$title","category":"$category","difficulty":$difficulty,"tuning":"STANDARD",""" +
            """"startBpm":$startBpm,"targetBpm":$targetBpm,"description":"beskrivelse","coachNote":"tip",""" +
            """"notes":[${notes.joinToString(",")}]}"""

    private val validNotes = listOf(
        note(0.0, 6, 2, 2.0),
        note(0.0, 5, 2, 2.0),
        note(2.0, 6, 3, 2.0),
        note(2.0, 5, 3, 2.0)
    )

    @Test
    fun validJsonAcceptedAndNormalized() {
        val result = ExerciseValidator.validate(exerciseJson(validNotes), request)
        assertTrue(result is ExerciseValidator.Result.Valid)
        val valid = result as ExerciseValidator.Result.Valid
        assertEquals("Power Chord Skift", valid.exercise.title)
        assertEquals(ExerciseCategory.POWER, valid.exercise.category)
        assertEquals(80, valid.exercise.startBpm)
        assertEquals(110, valid.exercise.targetBpm)
        assertEquals(4, valid.exercise.notes.size)
        assertTrue(valid.exercise.id.startsWith("ai_"))
        assertEquals("tip", valid.exercise.coachNote)
    }

    @Test
    fun fencedJsonExtracted() {
        val fenced = "```json\n" + exerciseJson(validNotes) + "\n```"
        val result = ExerciseValidator.validate(fenced, request)
        assertTrue(result is ExerciseValidator.Result.Valid)
    }

    @Test
    fun textAroundJsonExtracted() {
        val wrapped = "Her er øvelsen:\n" + exerciseJson(validNotes) + "\nHeld og lykke!"
        val result = ExerciseValidator.validate(wrapped, request)
        assertTrue(result is ExerciseValidator.Result.Valid)
    }

    @Test
    fun invalidStringRejected() {
        for (bad in listOf(0, 7, -1)) {
            val notes = validNotes + note(4.0, bad, 2)
            val result = ExerciseValidator.validate(exerciseJson(notes), request)
            assertTrue("string=$bad skulle afvises", result is ExerciseValidator.Result.Invalid)
            val errors = (result as ExerciseValidator.Result.Invalid).errors.joinToString()
            assertTrue(errors.contains("string"))
        }
    }

    @Test
    fun invalidFretRejected() {
        val notes = validNotes + note(4.0, 6, 25)
        val result = ExerciseValidator.validate(exerciseJson(notes), request)
        assertTrue(result is ExerciseValidator.Result.Invalid)
        assertTrue((result as ExerciseValidator.Result.Invalid).errors.joinToString().contains("fret"))
    }

    @Test
    fun zeroDurationRejected() {
        val notes = validNotes + note(4.0, 6, 2, 0.0)
        val result = ExerciseValidator.validate(exerciseJson(notes), request)
        assertTrue(result is ExerciseValidator.Result.Invalid)
    }

    @Test
    fun tooFewNotesRejected() {
        val result = ExerciseValidator.validate(exerciseJson(validNotes.take(3)), request)
        assertTrue(result is ExerciseValidator.Result.Invalid)
    }

    @Test
    fun tooWideStretchRejected() {
        // Samme beat: bånd 1 og 7 → spænd 6 > 5.
        val notes = listOf(note(0.0, 6, 1), note(0.0, 5, 7), note(1.0, 6, 2), note(2.0, 6, 3))
        val result = ExerciseValidator.validate(exerciseJson(notes), request)
        assertTrue(result is ExerciseValidator.Result.Invalid)
        assertTrue((result as ExerciseValidator.Result.Invalid).errors.joinToString().contains("bånd"))
    }

    @Test
    fun stretchOfFiveAndOpenStringsAllowed() {
        // Samme beat: bånd 1 og 6 → spænd 5 (ok). Løs streng (0) tæller ikke med.
        val notes = listOf(note(0.0, 6, 1), note(0.0, 5, 6), note(0.0, 4, 0), note(1.0, 6, 2), note(2.0, 6, 3))
        val result = ExerciseValidator.validate(exerciseJson(notes), request)
        assertTrue(result is ExerciseValidator.Result.Valid)
    }

    @Test
    fun bpmClampedAndTargetRaised() {
        val json = exerciseJson(validNotes, startBpm = 10, targetBpm = 5)
        val result = ExerciseValidator.validate(json, request)
        assertTrue(result is ExerciseValidator.Result.Valid)
        val ex = (result as ExerciseValidator.Result.Valid).exercise
        assertEquals(40, ex.startBpm)
        assertEquals(40, ex.targetBpm)
    }

    @Test
    fun notesSortedByBeat() {
        val shuffled = listOf(note(2.0, 6, 3), note(0.0, 6, 2), note(1.0, 6, 2), note(3.0, 6, 4))
        val result = ExerciseValidator.validate(exerciseJson(shuffled), request)
        assertTrue(result is ExerciseValidator.Result.Valid)
        val beats = (result as ExerciseValidator.Result.Valid).exercise.notes.map { it.beat }
        assertEquals(listOf(0f, 1f, 2f, 3f), beats)
    }

    @Test
    fun longTitleTruncated() {
        val longTitle = "A".repeat(100)
        val result = ExerciseValidator.validate(exerciseJson(validNotes, title = longTitle), request)
        assertTrue(result is ExerciseValidator.Result.Valid)
        assertEquals(60, (result as ExerciseValidator.Result.Valid).exercise.title.length)
    }

    @Test
    fun missingTitleRejected() {
        val json = """{"category":"POWER","notes":[${validNotes.joinToString(",")}]}"""
        val result = ExerciseValidator.validate(json, request)
        assertTrue(result is ExerciseValidator.Result.Invalid)
    }

    @Test
    fun beatBeyondBarsRejected() {
        val shortRequest = request.copy(bars = 2) // maks 8 beats
        val notes = validNotes + note(8.0, 6, 2)
        val result = ExerciseValidator.validate(exerciseJson(notes), shortRequest)
        assertTrue(result is ExerciseValidator.Result.Invalid)
    }

    @Test
    fun garbageRejected() {
        val result = ExerciseValidator.validate("Dette er ikke json overhovedet.", request)
        assertTrue(result is ExerciseValidator.Result.Invalid)
    }
}
