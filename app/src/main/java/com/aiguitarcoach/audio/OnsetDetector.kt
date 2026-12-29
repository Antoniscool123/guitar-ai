package com.aiguitarcoach.audio

import kotlin.math.abs

/**
 * Energibaseret onset-detektion: sporer korttids-RMS og markerer stigninger
 * (angreb) over adaptiv tærskel. Bruges til timing-måling (tidlig/præcis/sen).
 */
class OnsetDetector(
    private val hopSize: Int = 256,
    private val sensitivity: Float = 1.6f
) {
    private var previousRms = 0f
    private var smoothedRms = 0f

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
        smoothedRms = 0.85f * smoothedRms + 0.15f * rms
        val flux = if (previousRms > 1e-6f) rms / previousRms else 0f
        previousRms = rms
        return if (flux > sensitivity && rms > smoothedRms * 1.35f && rms > 0.01f) {
            Onset(sampleIndex, flux)
        } else null
    }

    fun reset() {
        previousRms = 0f
        smoothedRms = 0f
    }

    companion object {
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
