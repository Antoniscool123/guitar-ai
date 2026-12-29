package com.aiguitarcoach

import com.aiguitarcoach.domain.TabParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TabParserTest {

    private val simpleTab = """
        e|--0--2--|
        B|--1--3--|
        G|--0--2--|
        D|--2--0--|
        A|--2--2--|
        E|--0--3--|
    """.trimIndent()

    @Test
    fun parsesNotesFromAsciiTab() {
        val notes = TabParser.parse(simpleTab)
        assertTrue("Forventede noter fra tab, fik ${notes.size}", notes.isNotEmpty())
        // Første akkords bånd pr. streng (e..E): første note pr. streng i takt 0
        val firstMeasure = notes.filter { it.beat < 4f }
        val fretsByString = firstMeasure.groupBy { it.string }
            .mapValues { (_, stringNotes) -> stringNotes.first().fret }
        assertEquals(0, fretsByString[1])
        assertEquals(1, fretsByString[2])
        assertEquals(0, fretsByString[3])
        assertEquals(2, fretsByString[4])
    }

    @Test
    fun ignoresMuteXAndDashes() {
        val withMutes = """
            e|--x--|
            B|--x--|
            G|--0--|
            D|--2--|
            A|--2--|
            E|--0--|
        """.trimIndent()
        val notes = TabParser.parse(withMutes)
        assertTrue(notes.none { it.fret < 0 })
        assertEquals(4, notes.size)
    }

    @Test
    fun emptyInputReturnsEmpty() {
        assertTrue(TabParser.parse("").isEmpty())
        assertTrue(TabParser.parse("ingen tab her").isEmpty())
    }

    @Test
    fun buildsExerciseFromTab() {
        val exercise = TabParser.parseToExercise(simpleTab, "Testriff")
        assertTrue(exercise != null)
        assertEquals("Testriff", exercise!!.title)
        assertTrue(exercise.notes.isNotEmpty())
    }
}
