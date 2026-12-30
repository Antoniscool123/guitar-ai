package com.aiguitarcoach

import com.aiguitarcoach.domain.PitchMath
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Regressionstests for tunerens pitch→note-mapping.
 * Baggrund: TunerViewModel brugte tidligere nærmeste-strengs INDEX (1..6)
 * som targetMidi, så 117,6 Hz viste "F-1 (+50 cents)". Mappingen skal være:
 * 82,4→E2, 110,0→A2, 116,5/117,6→A#2, 146,8→D3, 196,0→G3, 246,9→B3, 329,6→E4.
 */
class PitchMathTest {

    @Test
    fun `open string frequencies map to correct notes`() {
        val cases = listOf(
            82.4 to "E2",
            110.0 to "A2",
            116.5 to "A#2",
            117.6 to "A#2",
            146.8 to "D3",
            196.0 to "G3",
            246.9 to "B3",
            329.6 to "E4"
        )
        for ((freq, expected) in cases) {
            assertEquals("freq=$freq", expected, PitchMath.noteName(freq))
        }
    }

    @Test
    fun `freqToMidi rounds to nearest chromatic note`() {
        assertEquals(40, PitchMath.freqToMidi(82.4))   // E2
        assertEquals(45, PitchMath.freqToMidi(110.0))  // A2
        assertEquals(46, PitchMath.freqToMidi(117.6))  // A#2 (ikke F-1!)
        assertEquals(50, PitchMath.freqToMidi(146.8))  // D3
        assertEquals(55, PitchMath.freqToMidi(196.0))  // G3
        assertEquals(59, PitchMath.freqToMidi(246.9))  // B3
        assertEquals(64, PitchMath.freqToMidi(329.6))  // E4
    }

    @Test
    fun `noteName octave correct also below midi 0`() {
        assertEquals("C4", PitchMath.noteName(60))
        assertEquals("A4", PitchMath.noteName(69))
        assertEquals("C-1", PitchMath.noteName(0))
        assertEquals("F-1", PitchMath.noteName(5)) // den legitime F-1 — kun for midi 5
        assertEquals("B-3", PitchMath.noteName(-13))
    }

    @Test
    fun `roundtrip midi to freq to note`() {
        for (midi in 36..76) {
            val freq = PitchMath.midiToFreq(midi)
            assertEquals("midi=$midi", midi, PitchMath.freqToMidi(freq))
        }
    }
}
