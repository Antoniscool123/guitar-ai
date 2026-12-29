package com.aiguitarcoach.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sqrt

data class ChordMatch(
    val name: String,          // fx "E5", "Em", "G"
    val rootMidi: Int,
    val confidence: Double     // 0..1
)

/**
 * Letvægts chromagram via Goertzel ved hver pitch-class (12 frekvenser).
 * Matcher power chords (root + kvint + oktav) og almindelige åbne akkorder.
 * Ærlig confidence: andel af total kroma-energi på akkordens toner.
 */
class ChordMatcher(private val sampleRate: Int = 44100) {

    // Referencetone: C3 ≈ 130.81 Hz (pitch class 0)
    private val baseFreq = 130.81

    fun chromagram(samples: FloatArray, offset: Int = 0, length: Int = samples.size - offset): FloatArray {
        val out = FloatArray(12)
        val n = minOf(length, 4096)
        val centerOctaveFreqs = FloatArray(12) { i ->
            (baseFreq * 2.0.pow(i / 12.0)).toFloat()
        }
        for (pc in 0 until 12) {
            var energy = 0.0
            // Summer også over 3 oktaver for robusthed.
            for (oct in 0..2) {
                val freq = centerOctaveFreqs[pc] * (1 shl oct)
                if (freq > sampleRate / 2.0) continue
                energy += goertzel(samples, offset, n, freq.toDouble())
            }
            out[pc] = sqrt(energy).toFloat()
        }
        return out
    }

    private fun goertzel(samples: FloatArray, offset: Int, n: Int, freq: Double): Double {
        val omega = 2.0 * PI * freq / sampleRate
        val coeff = 2.0 * cos(omega)
        var s0 = 0.0; var s1 = 0.0; var s2 = 0.0
        var i = 0
        while (i < n) {
            s0 = samples[offset + i].toDouble() + coeff * s1 - s2
            s2 = s1; s1 = s0
            i++
        }
        val power = s1 * s1 + s2 * s2 - coeff * s1 * s2
        return if (power >= 0) power / (n * n) else 0.0
    }

    fun match(samples: FloatArray, offset: Int = 0, length: Int = samples.size - offset): ChordMatch? {
        val chroma = chromagram(samples, offset, length)
        val total = chroma.sumOf { it.toDouble() }
        if (total <= 1e-9) return null

        var best: ChordMatch? = null
        // Power chords: root + kvint (pitch-klasser root, root+7)
        for (rootPc in 0 until 12) {
            val tones = intArrayOf(rootPc, (rootPc + 7) % 12)
            val score = tones.sumOf { chroma[it].toDouble() } / total
            val candidate = ChordMatch("${NOTE_NAMES[rootPc]}5", midiForPc(rootPc), score)
            if (best == null || candidate.confidence > best.confidence) best = candidate
        }
        // Åbne/mol akkorder som alternativ tolkning.
        for ((rootPc, intervals, suffix) in OPEN_CHORDS) {
            val tones = intervals.map { (rootPc + it) % 12 }
            val score = tones.sumOf { chroma[it].toDouble() } / total
            val name = "${NOTE_NAMES[rootPc]}$suffix"
            if (best == null || score > best.confidence) {
                best = ChordMatch(name, midiForPc(rootPc), score)
            }
        }
        return best
    }

    private fun midiForPc(pc: Int): Int = 48 + pc // C3-oktav som reference

    companion object {
        private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

        // (root pitch class, intervaller, suffix)
        private val OPEN_CHORDS: List<Triple<Int, IntArray, String>> = listOf(
            Triple(4, intArrayOf(0, 3, 7), "m"),      // Em
            Triple(7, intArrayOf(0, 4, 7), ""),       // G
            Triple(0, intArrayOf(0, 4, 7), ""),       // C
            Triple(2, intArrayOf(0, 4, 7), ""),       // D
            Triple(9, intArrayOf(0, 4, 7), ""),       // A
            Triple(9, intArrayOf(0, 3, 7), "m"),      // Am
            Triple(2, intArrayOf(0, 3, 7), "m")       // Dm
        )
    }
}
