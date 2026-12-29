package com.aiguitarcoach.audio

import kotlin.math.abs
import kotlin.math.sqrt

data class PitchResult(
    val frequencyHz: Double,
    val confidence: Double, // 0..1
    val isVoiced: Boolean
) {
    val midiFloat: Double =
        if (frequencyHz > 0) 69.0 + 12.0 * (kotlin.math.ln(frequencyHz / 440.0) / kotlin.math.ln(2.0)) else 0.0
}

/**
 * Allokeringsfri YIN pitch-detektion (forenklet, men korrekt kerne):
 * differensfunktion → kumulativ middelnormalisering → absolut tærskel →
 * parabolsk interpolation. Buffere genbruges mellem kald.
 * Gyldigt område: E2 (~82 Hz) til E6 (~1318 Hz).
 */
class YinPitchDetector(
    private val sampleRate: Int = 44100,
    private val minFreqHz: Double = 50.0,
    private val maxFreqHz: Double = 1600.0,
    private val frameSize: Int = 2048
) {
    private val difference = FloatArray(frameSize)
    private val cmnd = FloatArray(frameSize)
    private var lastFreq = 0.0

    fun detect(samples: FloatArray, offset: Int = 0, length: Int = samples.size - offset): PitchResult {
        val len = minOf(length, frameSize, samples.size - offset)
        if (len < 512) return PitchResult(0.0, 0.0, false)

        val minTau = (sampleRate / maxFreqHz).toInt().coerceAtLeast(1)
        val maxTau = (sampleRate / minFreqHz).toInt().coerceAtMost(len / 2 - 1)
        if (maxTau <= minTau) return PitchResult(0.0, 0.0, false)

        // Differensfunktion d(tau) = sum (x[j] - x[j+tau])^2
        for (tau in 0..maxTau) {
            var sum = 0.0
            val limit = len - tau
            var j = 0
            while (j < limit) {
                val diff = (samples[offset + j] - samples[offset + j + tau]).toDouble()
                sum += diff * diff
                j++
            }
            difference[tau] = sum.toFloat()
        }

        // Kumulativ middelnormalisering (CMND)
        cmnd[0] = 1f
        var runningSum = 0.0
        for (tau in 1..maxTau) {
            runningSum += difference[tau].toDouble()
            cmnd[tau] = if (runningSum > 0.0) (difference[tau] * tau / runningSum).toFloat() else 1f
        }

        // Absolut tærskel: første tau under 0.15, derefter lokalt minimum.
        val threshold = 0.15f
        var tauEstimate = -1
        var tau = minTau
        while (tau <= maxTau) {
            if (cmnd[tau] < threshold) {
                while (tau + 1 <= maxTau && cmnd[tau + 1] < cmnd[tau]) tau++
                tauEstimate = tau
                break
            }
            tau++
        }
        if (tauEstimate < 0) {
            // Fald tilbage til globalt minimum i området.
            var best = cmnd[minTau]
            var bestTau = minTau
            for (t in minTau..maxTau) if (cmnd[t] < best) { best = cmnd[t]; bestTau = t }
            tauEstimate = bestTau
        }

        val confidence = (1.0 - cmnd[tauEstimate].toDouble()).coerceIn(0.0, 1.0)

        // Parabolsk interpolation omkring minimum.
        val refinedTau = parabolicInterpolation(cmnd, tauEstimate)
        var freq = sampleRate / refinedTau
        if (freq in minFreqHz..maxFreqHz && confidence > 0.55) {
            // Let smoothing (2-3 frames) mod oktav-hop.
            if (lastFreq > 0) {
                val ratio = freq / lastFreq
                if (ratio > 1.9 && ratio < 2.1) freq = lastFreq // sandsynlig oktavfejl opad
            }
            lastFreq = freq
            return PitchResult(freq, confidence, true)
        }
        lastFreq = 0.0
        return PitchResult(freq.coerceIn(0.0, maxFreqHz), confidence, false)
    }

    private fun parabolicInterpolation(values: FloatArray, index: Int): Double {
        if (index <= 0 || index >= values.size - 1) return index.toDouble()
        val a = values[index - 1].toDouble()
        val b = values[index].toDouble()
        val c = values[index + 1].toDouble()
        val denom = a - 2.0 * b + c
        if (abs(denom) < 1e-12) return index.toDouble()
        val shift = 0.5 * (a - c) / denom
        if (abs(shift) > 1.0) return index.toDouble()
        return index + shift
    }

    fun reset() { lastFreq = 0.0 }

    companion object {
        fun rmsDbfs(samples: FloatArray, offset: Int = 0, length: Int = samples.size - offset): Double {
            if (length <= 0) return -120.0
            var sum = 0.0
            var i = offset
            val end = offset + length
            while (i < end) {
                val v = samples[i].toDouble()
                sum += v * v
                i++
            }
            val rms = sqrt(sum / length)
            if (rms <= 1e-9) return -120.0
            return 20.0 * kotlin.math.log10(rms)
        }
    }
}
