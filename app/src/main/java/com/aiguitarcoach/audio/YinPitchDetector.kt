package com.aiguitarcoach.audio

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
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
 * biquad bandpas-forfilter → differensfunktion → kumulativ middelnormalisering
 * → absolut tærskel (første minimum) → harmonisk oktav-tjek → parabolsk
 * interpolation → kort median-/hysterese-stabilisering over 3 frames.
 * Buffere og filtertilstand genbruges mellem kald (ingen allokering i hot path).
 * Gyldigt område: E2 (~82 Hz) til E6 (~1318 Hz).
 *
 * Live-forbrugeren leverer 2048-sample vinduer med 512 hop (se
 * AudioCaptureEngine), så selv E2 får ~3,8 hele perioder i vinduet.
 * Offline/tests kan kalde detect() med længere buffer direkte.
 */
class YinPitchDetector(
    private val sampleRate: Int = 44100,
    private val minFreqHz: Double = 50.0,
    private val maxFreqHz: Double = 1600.0,
    private val frameSize: Int = 2048
) {
    private val difference = FloatArray(frameSize)
    private val cmnd = FloatArray(frameSize)
    private val filtered = FloatArray(frameSize)

    // 2. ordens Butterworth bandpas: HP 65 Hz (bordrumlen væk) + LP 1500 Hz
    // (plekter-klik/harsk diskant ned). Koefficienter (a0 normaliseret til 1).
    private val hpB0: Double
    private val hpB1: Double
    private val hpB2: Double
    private val hpA1: Double
    private val hpA2: Double
    private val lpB0: Double
    private val lpB1: Double
    private val lpB2: Double
    private val lpA1: Double
    private val lpA2: Double

    // Filtertilstand (bevares på tværs af frames ved streaming).
    // HP'en køres i kaskade (2× samme biquad = stejlere flanke): rumlen ved
    // fx 30 Hz dæmpes ~5× mere end med én sektion, og 50 Hz brum fra nettet
    // halveres — stadig med 65 Hz knækfrekvens, så E2 (82,4 Hz) er intakt.
    private var hpX1 = 0.0
    private var hpX2 = 0.0
    private var hpY1 = 0.0
    private var hpY2 = 0.0
    private var hp2X1 = 0.0
    private var hp2X2 = 0.0
    private var hp2Y1 = 0.0
    private var hp2Y2 = 0.0
    private var lpX1 = 0.0
    private var lpX2 = 0.0
    private var lpY1 = 0.0
    private var lpY2 = 0.0

    // Stabilisering: ringbuffer med seneste 3 voiced frekvenser + sidste output.
    private val freqHistory = DoubleArray(3)
    private var historyCount = 0
    private var historyIndex = 0
    private var lastFreq = 0.0

    init {
        val hp = biquadCoefficients(65.0, highPass = true)
        hpB0 = hp.first[0]; hpB1 = hp.first[1]; hpB2 = hp.first[2]
        hpA1 = hp.second[0]; hpA2 = hp.second[1]
        val lp = biquadCoefficients(1500.0, highPass = false)
        lpB0 = lp.first[0]; lpB1 = lp.first[1]; lpB2 = lp.first[2]
        lpA1 = lp.second[0]; lpA2 = lp.second[1]
    }

    /** RBJ-cookbook biquad (Q = 0.7071 ⇒ Butterworth). Returnerer ([b0,b1,b2], [a1,a2]). */
    private fun biquadCoefficients(cutoffHz: Double, highPass: Boolean): Pair<DoubleArray, DoubleArray> {
        val w0 = 2.0 * Math.PI * cutoffHz / sampleRate
        val alpha = kotlin.math.sin(w0) / (2.0 * 0.7071067811865476)
        val cosW = kotlin.math.cos(w0)
        val b0: Double
        val b1: Double
        val b2: Double
        if (highPass) {
            b0 = (1.0 + cosW) / 2.0
            b1 = -(1.0 + cosW)
            b2 = (1.0 + cosW) / 2.0
        } else {
            b0 = (1.0 - cosW) / 2.0
            b1 = 1.0 - cosW
            b2 = (1.0 - cosW) / 2.0
        }
        val a0 = 1.0 + alpha
        return Pair(
            doubleArrayOf(b0 / a0, b1 / a0, b2 / a0),
            doubleArrayOf(-2.0 * cosW / a0, (1.0 - alpha) / a0)
        )
    }

    fun detect(samples: FloatArray, offset: Int = 0, length: Int = samples.size - offset): PitchResult {
        val len = minOf(length, frameSize, samples.size - offset)
        if (len < 512) return PitchResult(0.0, 0.0, false)

        val minTau = (sampleRate / maxFreqHz).toInt().coerceAtLeast(1)
        val maxTau = (sampleRate / minFreqHz).toInt().coerceAtMost(len / 2 - 1)
        if (maxTau <= minTau) return PitchResult(0.0, 0.0, false)

        // Forfilter: HP 65 Hz (×2 i kaskade) + LP 1500 Hz; tilstand er persistent ved streaming.
        for (i in 0 until len) {
            val x = samples[offset + i].toDouble()
            val hpOut = hpB0 * x + hpB1 * hpX1 + hpB2 * hpX2 - hpA1 * hpY1 - hpA2 * hpY2
            hpX2 = hpX1; hpX1 = x; hpY2 = hpY1; hpY1 = hpOut
            val hp2Out = hpB0 * hpOut + hpB1 * hp2X1 + hpB2 * hp2X2 - hpA1 * hp2Y1 - hpA2 * hp2Y2
            hp2X2 = hp2X1; hp2X1 = hpOut; hp2Y2 = hp2Y1; hp2Y1 = hp2Out
            val lpOut = lpB0 * hp2Out + lpB1 * lpX1 + lpB2 * lpX2 - lpA1 * lpY1 - lpA2 * lpY2
            lpX2 = lpX1; lpX1 = hp2Out; lpY2 = lpY1; lpY1 = lpOut
            filtered[i] = lpOut.toFloat()
        }

        // Differensfunktion d(tau) = sum (x[j] - x[j+tau])^2 på filtreret signal.
        for (tau in 0..maxTau) {
            var sum = 0.0
            val limit = len - tau
            var j = 0
            while (j < limit) {
                val diff = (filtered[j] - filtered[j + tau]).toDouble()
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

        // Harmonisk oktav-tjek (dybe strenge): hvis perioden 2*tau har MARKANT
        // lavere CMND, er grundtonen en oktav dybere end det første dyk —
        // fx E2 med kraftig 2. harmonisk, der ellers læses som E3.
        // Guard: første dyk mistros kun, hvis det ikke allerede er dybt
        // (cmnd > 0,10). Ved en ren tone er cmnd[tau] og cmnd[2*tau] begge ~0,
        // og et rent forholdstjek (< 0,75×) ville fejlagtigt oktav-nedgradere
        // (fx E6 1318 Hz → 659 Hz) — mens en ægte oktav-fejl (svag fundamental)
        // efterlader cmnd[tau] klart over grænsen.
        val doubled = tauEstimate * 2
        if (doubled <= maxTau && cmnd[tauEstimate] > OCTAVE_GUARD_CMND) {
            val lo = maxOf(minTau, (doubled * 0.97).toInt())
            val hi = minOf(maxTau, maxOf(doubled, (doubled * 1.03).toInt()))
            var bestDouble = doubled
            var bestDoubleVal = cmnd[doubled]
            for (t in lo..hi) if (cmnd[t] < bestDoubleVal) { bestDoubleVal = cmnd[t]; bestDouble = t }
            if (bestDoubleVal < cmnd[tauEstimate] * 0.75f) {
                tauEstimate = bestDouble
            }
        }

        val confidence = (1.0 - cmnd[tauEstimate].toDouble()).coerceIn(0.0, 1.0)

        // Parabolsk interpolation omkring minimum (sub-sample-præcision).
        val refinedTau = if (tauEstimate in 1 until maxTau) {
            parabolicInterpolation(cmnd, tauEstimate)
        } else {
            tauEstimate.toDouble()
        }
        val freq = sampleRate / refinedTau
        if (freq in minFreqHz..maxFreqHz && confidence > 0.55) {
            var candidate = freq
            // Oktav-hopp-hold: ved tvetydig (lav) konfidens fastholdes sidste
            // tone ved præcis oktav-hop, så anslaget ikke flakrer en oktav op.
            if (lastFreq > 0 && confidence < 0.85) {
                val ratio = candidate / lastFreq
                if (ratio in 1.9..2.1) candidate = lastFreq
            }
            // Median-stabilisering over seneste 3 voiced frames (ingen allokering).
            freqHistory[historyIndex] = candidate
            historyIndex = (historyIndex + 1) % 3
            if (historyCount < 3) historyCount++
            val outputFreq = if (historyCount >= 3) medianOfHistory() else candidate
            lastFreq = outputFreq
            return PitchResult(outputFreq, confidence, true)
        }
        lastFreq = 0.0
        historyCount = 0
        historyIndex = 0
        return PitchResult(freq.coerceIn(0.0, maxFreqHz), confidence, false)
    }

    private fun medianOfHistory(): Double {
        val a = freqHistory[0]
        val b = freqHistory[1]
        val c = freqHistory[2]
        return maxOf(minOf(a, b), minOf(maxOf(a, b), c))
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

    fun reset() {
        lastFreq = 0.0
        historyCount = 0
        historyIndex = 0
        hpX1 = 0.0; hpX2 = 0.0; hpY1 = 0.0; hpY2 = 0.0
        hp2X1 = 0.0; hp2X2 = 0.0; hp2Y1 = 0.0; hp2Y2 = 0.0
        lpX1 = 0.0; lpX2 = 0.0; lpY1 = 0.0; lpY2 = 0.0
    }

    companion object {
        /** Første CMND-dyk mistros (oktav-tjek) kun, hvis dets værdi er over denne grænse. */
        private const val OCTAVE_GUARD_CMND = 0.10f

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
