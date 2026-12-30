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
 *
 * Omarbejdet til streaming-hot-pathen:
 * - Alle frekvenstabeller og akkord-skabeloner er forudberegnet ved
 *   konstruktion — ingen FloatArray/IntArray/List-allokeringer pr. kald
 *   ud over selve resultatet (og det caller-ejede chroma-array).
 * - Overtoner vægtes ned med oktaven (1.0 / 0.6 / 0.35), så fundamentalen
 *   dominerer og oktav-overlap mellem akkordtoner ikke forvrænger scoren.
 * - Et HIT kræver, at frame-energien klart overstiger stilhedsgulvet,
 *   og at akkordtonernes andel af kroma-energien er substantiel —
 *   volumen alene kan ikke vælte matchingen (normaliseret score).
 */
class ChordMatcher(private val sampleRate: Int = 44100) {

    // Referencetone: C3 ≈ 130.81 Hz (pitch class 0). Tre oktaver pr. pitch-class.
    private val baseFreq = 130.81

    // [pitchClass][oktave] → frekvens (forudberegnet én gang).
    private val freqTable: Array<DoubleArray> = Array(12) { pc ->
        DoubleArray(OCTAVE_WEIGHTS.size) { oct ->
            baseFreq * 2.0.pow(pc / 12.0) * (1 shl oct)
        }
    }

    fun chromagram(samples: FloatArray, offset: Int = 0, length: Int = samples.size - offset): FloatArray {
        val out = FloatArray(12)
        val n = minOf(length, 4096)
        for (pc in 0 until 12) {
            var energy = 0.0
            for (oct in 0 until OCTAVE_WEIGHTS.size) {
                val freq = freqTable[pc][oct]
                if (freq > sampleRate / 2.0) continue
                energy += goertzel(samples, offset, n, freq) * OCTAVE_WEIGHTS[oct]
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
        val n = minOf(length, 4096)
        if (n <= 0) return null

        // Energi-gate: (næsten-)stilhed kan aldrig registreres som et HIT.
        var sumSq = 0.0
        for (i in 0 until n) {
            val v = samples[offset + i].toDouble()
            sumSq += v * v
        }
        val frameRms = sqrt(sumSq / n)
        if (frameRms < SILENCE_RMS_GATE) return null

        val chroma = chromagram(samples, offset, length)
        val total = chroma.sumOf { it.toDouble() }
        if (total <= 1e-9) return null

        var best: ChordMatch? = null
        for (template in POWER_TEMPLATES) {
            var score = 0.0
            for (pc in template.tones) score += chroma[pc]
            val confidence = score / total
            if (best == null || confidence > best.confidence) {
                best = ChordMatch(template.name, midiForPc(template.rootPc), confidence)
            }
        }
        for (template in OPEN_TEMPLATES) {
            var score = 0.0
            for (pc in template.tones) score += chroma[pc]
            val confidence = score / total
            if (best == null || confidence > best.confidence) {
                best = ChordMatch(template.name, midiForPc(template.rootPc), confidence)
            }
        }
        // Kræv, at akkordtonerne klart dominerer ikke-akkordtonerne.
        return if (best != null && best.confidence >= MIN_CONFIDENCE) best else null
    }

    private fun midiForPc(pc: Int): Int = 48 + pc // C3-oktav som reference

    private data class Template(val tones: IntArray, val name: String, val rootPc: Int)

    companion object {
        // Fundamental vægtes højest; overtoner lavere (spec: vindue af overtoner).
        private val OCTAVE_WEIGHTS = doubleArrayOf(1.0, 0.6, 0.35)

        /** Frame-RMS under dette (~-46 dBFS) betragtes som stilhed — intet HIT. */
        const val SILENCE_RMS_GATE = 0.005

        /** Mindste andel af kroma-energi på akkordtonerne for et HIT. */
        const val MIN_CONFIDENCE = 0.30

        private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

        // Power chords: root + kvint (+ oktav via kromaens oktav-summering).
        private val POWER_TEMPLATES: List<Template> = List(12) { root ->
            Template(intArrayOf(root, (root + 7) % 12), "${NOTE_NAMES[root]}5", root)
        }

        // Åbne/mol akkorder som alternativ tolkning (tones er pitch-classes).
        private val OPEN_TEMPLATES: List<Template> = listOf(
            Template(intArrayOf(4, 7, 11), "Em", 4),
            Template(intArrayOf(7, 11, 2), "G", 7),
            Template(intArrayOf(0, 4, 7), "C", 0),
            Template(intArrayOf(2, 6, 9), "D", 2),
            Template(intArrayOf(9, 1, 4), "A", 9),
            Template(intArrayOf(9, 0, 4), "Am", 9),
            Template(intArrayOf(2, 5, 9), "Dm", 2)
        )
    }
}
