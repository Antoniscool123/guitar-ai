package com.aiguitarcoach.domain

import com.aiguitarcoach.data.STANDARD_OPEN_MIDI
import com.aiguitarcoach.data.Tuning
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** Ren pitch-matematik — bruges af tuner, YIN og chord-matcher. */
object PitchMath {
    const val A4_MIDI = 69
    const val A4_HZ = 440.0

    private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    fun midiToFreq(midi: Int): Double = A4_HZ * 2.0.pow((midi - A4_MIDI) / 12.0)
    fun midiToFreq(midi: Float): Double = A4_HZ * 2.0.pow((midi - A4_MIDI) / 12.0)
    fun freqToMidiFloat(freq: Double): Double =
        A4_MIDI + 12.0 * (ln(freq / A4_HZ) / ln(2.0))

    fun freqToMidi(freq: Double): Int = freqToMidiFloat(freq).roundToInt()

    /** Afstand i cents mellem målt frekvens og nærmeste ligesvævende tone. */
    fun centsFromNearest(freq: Double): Double {
        if (freq <= 0.0) return 0.0
        val exact = freqToMidiFloat(freq)
        return (exact - exact.roundToInt()) * 100.0
    }

    fun nearestMidi(freq: Double): Int = freqToMidi(freq)

    fun noteName(midi: Int): String {
        val name = NOTE_NAMES[((midi % 12) + 12) % 12]
        // floorDiv (ikke trunkering mod nul), så oktaven også er korrekt for midi < 0.
        val octave = Math.floorDiv(midi, 12) - 1
        return "$name$octave"
    }

    fun noteName(freq: Double): String = noteName(freqToMidi(freq))

    /** Kort navn uden oktav, fx "E", "A#". */
    fun pitchClassName(midi: Int): String = NOTE_NAMES[((midi % 12) + 12) % 12]

    /** Åben streng-MIDI for en given tuning. string: 1 = høj e … 6 = lav E. */
    fun openMidi(string: Int, tuning: Tuning): Int {
        require(string in 1..6) { "Streng skal være 1..6, var $string" }
        val base = STANDARD_OPEN_MIDI[6 - string]
        return when (tuning) {
            Tuning.STANDARD -> base
            Tuning.EB_STANDARD -> base - 1
            Tuning.DROP_D -> if (string == 6) base - 2 else base
        }
    }

    fun midiForFret(string: Int, fret: Int, tuning: Tuning): Int =
        openMidi(string, tuning) + fret

    /** Frekvens for streng+fret i en tuning. */
    fun freqFor(string: Int, fret: Int, tuning: Tuning): Double =
        midiToFreq(midiForFret(string, fret, tuning))

    /** Cents-forskydning af målt frekvens i forhold til mål-frekvens. */
    fun centsOffset(measuredHz: Double, targetHz: Double): Double {
        if (measuredHz <= 0.0 || targetHz <= 0.0) return 0.0
        return 1200.0 * (ln(measuredHz / targetHz) / ln(2.0))
    }
}
