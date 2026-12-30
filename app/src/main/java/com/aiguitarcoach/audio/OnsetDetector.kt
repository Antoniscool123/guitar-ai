package com.aiguitarcoach.audio

import kotlin.math.abs

/**
 * Energibaseret onset-detektion med adaptivt støjgulv, energy-flux og
 * refractory-tid: sporer korttids-RMS og markerer stigninger (angreb)
 * relativt til et løbende estimeret støjgulv (rumtilpasset: hurtigt ned,
 * langsomt op), så både stille fingerspil og kraftige power chords fanges,
 * og én anslået streng med lidt buzz aldrig dobbelt-trigges
 * (refractory 80 ms mellem onsets).
 * Bruges til timing-måling (tidlig/præcis/sen). Allokeringsfri hot path.
 */
class OnsetDetector(
    private val hopSize: Int = 256,
    private val sensitivity: Float = 1.6f,
    private val sampleRate: Int = 44100
) {
    private var previousRms = 0f
    private var smoothedRms = 0f
    private var noiseFloor = 0f
    private var floorInitialized = false
    private var lastOnsetSample: Long = -1_000_000_000L
    private val refractorySamples: Long = (sampleRate * REFRACTORY_SECONDS).toLong().coerceAtLeast(1L)

    data class Onset(val sampleIndex: Int, val strength: Float)

    /** Analysér én blok. Returnerer onset-styrke (>1 = angreb) eller 0. */
    fun process(block: FloatArray, offset: Int, length: Int, sampleIndex: Int): Onset? {
        var sum = 0.0
        var i = offset
        val end = offset + length
        while (i < end) {
            val v = block[i].toDouble()
            sum += v * v
            i++
        }
        val rms = kotlin.math.sqrt(sum / maxOf(1, length)).toFloat()

        // Dynamisk støjgulv: følg straks nedad ved stille perioder, tilpas
        // langsomt opad (ca. 500 blokke) ved vedvarende højere rumstøj.
        if (!floorInitialized) {
            noiseFloor = rms
            floorInitialized = true
        } else if (rms < noiseFloor) {
            noiseFloor = rms
        } else {
            noiseFloor += (rms - noiseFloor) * 0.002f
        }

        smoothedRms = 0.85f * smoothedRms + 0.15f * rms

        // Adaptiv gate: klart over støjgulvet (x3) og over et lille absolut
        // minimum, så digital nul-støj ikke kan trigge.
        val gate = maxOf(noiseFloor * 3f, MIN_RMS_GATE)

        // Energy-flux mod forrige blok. Ved (næsten-)digital stilhed efterfulgt
        // af et anslag er previousRms ~0, og forholdet ville blive 0 — her
        // tæller selve overskridelsen af gaten som et klart angreb i stedet.
        val flux = if (previousRms > 1e-6f) {
            rms / previousRms
        } else if (rms > gate) {
            SILENCE_ATTACK_FLUX
        } else {
            0f
        }
        previousRms = rms
        val idx = sampleIndex.toLong()
        val refractoryOk = idx - lastOnsetSample >= refractorySamples
        return if (flux > sensitivity && rms > smoothedRms * 1.35f && rms > gate && refractoryOk) {
            lastOnsetSample = idx
            Onset(sampleIndex, flux)
        } else null
    }

    fun reset() {
        previousRms = 0f
        smoothedRms = 0f
        noiseFloor = 0f
        floorInitialized = false
        lastOnsetSample = -1_000_000_000L
    }

    companion object {
        /** Refractory/debounce efter et detekteret anslag (~80 ms ved enhver sample rate). */
        const val REFRACTORY_SECONDS = 0.08

        private const val MIN_RMS_GATE = 0.0025f

        /** Flux-værdi for et anslag direkte fra (næsten-)stilhed, hvor forholdet
         *  mod forrige blok er ubestemt. Over sensitivity, så gaten afgør. */
        private const val SILENCE_ATTACK_FLUX = 10f

        /** Offline-variant til tests: find alle onset-indeks i et signal. */
        fun detectAll(samples: FloatArray, hopSize: Int = 256, sensitivity: Float = 1.6f): List<Int> {
            val detector = OnsetDetector(hopSize, sensitivity)
            val out = mutableListOf<Int>()
            var pos = 0
            while (pos + hopSize <= samples.size) {
                detector.process(samples, pos, hopSize, pos)?.let { out.add(it.sampleIndex) }
                pos += hopSize
            }
            return out
        }

        fun energyChange(samples: FloatArray, index: Int, window: Int = 128): Float {
            val before = samples.sliceArray(maxOf(0, index - window) until index)
            val after = samples.sliceArray(index until minOf(samples.size, index + window))
            fun rms(a: FloatArray) = if (a.isEmpty()) 0f else
                kotlin.math.sqrt(a.map { abs(it.toDouble()) }.sum() / a.size).toFloat()
            val b = rms(before); val a = rms(after)
            return if (b > 1e-6f) a / b else 0f
        }
    }
}
