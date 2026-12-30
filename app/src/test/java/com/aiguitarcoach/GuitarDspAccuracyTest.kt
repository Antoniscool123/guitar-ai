package com.aiguitarcoach

import com.aiguitarcoach.audio.ChordMatcher
import com.aiguitarcoach.audio.OnsetDetector
import com.aiguitarcoach.audio.YinPitchDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Regressionstests for den forbedrede real-time guitar-DSP:
 * - Live-vinduet er nu 2048 samples med 512 hop (tidligere 1024 uden overlap,
 *   hvor E2 slet ikke kunne måles: maxTau = len/2 gav min.frekvens ~86-94 Hz).
 * - YIN: biquad bandpas (HP 65 Hz + LP 1500 Hz), CMND-første-minimum,
 *   harmonisk oktav-tjek og median-stabilisering over 3 frames.
 * - Onset: adaptivt støjgulv + energy-flux + 80 ms refractory (ingen dobbelt-trig).
 * - Akkord: vægtede overtoner, energi- og konfidens-gate før et HIT.
 */
class GuitarDspAccuracyTest {

    private val sr = 44100

    private fun sine(freqHz: Double, seconds: Double = 0.5, amp: Double = 0.5): FloatArray {
        val n = (seconds * sr).toInt()
        return FloatArray(n) { i -> (amp * sin(2.0 * PI * freqHz * i / sr)).toFloat() }
    }

    private fun harmonics(
        fundamentalHz: Double,
        harmonicAmps: List<Pair<Int, Double>>,
        seconds: Double = 0.5
    ): FloatArray {
        val n = (seconds * sr).toInt()
        return FloatArray(n) { i ->
            var v = 0.0
            for ((h, a) in harmonicAmps) {
                v += a * sin(2.0 * PI * fundamentalHz * h * i / sr)
            }
            v.toFloat()
        }
    }

    private fun freqClose(expected: Double, actual: Double, tolerancePct: Double = 2.0): Boolean =
        actual > 0 && kotlin.math.abs(actual - expected) / expected * 100.0 <= tolerancePct

    // ───────────────────────── YIN: grundlæggende frekvenser ─────────────────────────

    @Test
    fun detectsLowE2() {
        val result = YinPitchDetector(sampleRate = sr).detect(sine(82.41))
        assertTrue("E2 ikke voiced: $result", result.isVoiced)
        assertTrue("E2 fejl: ${result.frequencyHz}", freqClose(82.41, result.frequencyHz))
    }

    @Test
    fun detectsA2AndE4() {
        assertTrue(freqClose(110.0, YinPitchDetector(sr).detect(sine(110.0)).frequencyHz))
        assertTrue(freqClose(329.63, YinPitchDetector(sr).detect(sine(329.63)).frequencyHz))
    }

    // ───────────────────────── YIN: oktavbeskyttelse ─────────────────────────

    @Test
    fun e2WithStrongSecondHarmonicStaysAtE2NotOctaveUp() {
        // Fundamental svagere end 2. harmonisk — klassisk oktav-fælde for dybe strenge.
        val signal = harmonics(82.41, listOf(1 to 0.45, 2 to 0.9, 3 to 0.25))
        val result = YinPitchDetector(sampleRate = sr).detect(signal)
        assertTrue(result.isVoiced)
        assertTrue(
            "Forventede ~82,4 Hz (E2), fik ${result.frequencyHz} Hz",
            freqClose(82.41, result.frequencyHz, 3.0)
        )
        assertTrue("Oktavfejl opad!", result.frequencyHz < 120.0)
    }

    @Test
    fun streamingWindowsAreStableWithoutOctaveJumps() {
        // Simulér live-stien: 2048-vinduer med 512 hop over et langt E2-signal
        // med kraftig 2. harmonisk. Ingen frame må hoppe en oktav.
        val signal = harmonics(82.41, listOf(1 to 0.45, 2 to 0.9, 3 to 0.25), seconds = 1.0)
        val detector = YinPitchDetector(sampleRate = sr)
        var voiced = 0
        var total = 0
        var start = 0
        while (start + 2048 <= signal.size) {
            val result = detector.detect(signal, start, 2048)
            total++
            if (result.isVoiced) {
                voiced++
                assertTrue(
                    "Oktav-hop ved vindue $start: ${result.frequencyHz} Hz",
                    freqClose(82.41, result.frequencyHz, 5.0)
                )
            }
            start += 512
        }
        assertTrue("For få voiced frames: $voiced/$total", voiced >= total * 9 / 10)
    }

    // ───────────────────────── YIN: støjrobusthed ─────────────────────────

    @Test
    fun tableRumbleBelowHighPassDoesNotBreakE2() {
        val e2 = sine(82.41, amp = 0.5)
        // Rumle-styrke holdt under guitarens niveau: ved rumle stærkere end
        // guitaren kombineret med hård clipping ved ±1 opstår intermodulation
        // (fx 82,4 Hz ± 30 Hz), som uundgåeligt flytter den målte periode et
        // par procent — det er signalets fysik, ikke detektoren. HP'en skal
        // fjerne rumlen ved sammenlignelig styrke til guitaren.
        val rumble = sine(30.0, amp = 0.4)
        val mixed = FloatArray(e2.size) { i -> (e2[i] + rumble[i]).coerceIn(-1f, 1f) }
        val result = YinPitchDetector(sampleRate = sr).detect(mixed)
        assertTrue(result.isVoiced)
        assertTrue("Rummel forstyrrede E2: ${result.frequencyHz}", freqClose(82.41, result.frequencyHz, 3.0))
    }

    @Test
    fun highPickClickDoesNotBreakE4() {
        val e4 = sine(329.63, amp = 0.4)
        val click = sine(3000.0, amp = 0.6)
        val mixed = FloatArray(e4.size) { i -> (e4[i] + click[i]).coerceIn(-1f, 1f) }
        val result = YinPitchDetector(sampleRate = sr).detect(mixed)
        assertTrue(result.isVoiced)
        assertTrue("Klik forstyrrede E4: ${result.frequencyHz}", freqClose(329.63, result.frequencyHz, 3.0))
    }

    @Test
    fun silenceAndNoiseAreNotVoiced() {
        assertFalse(YinPitchDetector(sr).detect(FloatArray(4096)).isVoiced)
        val random = Random(42)
        val noise = FloatArray(sr / 2) { (random.nextFloat() * 2f - 1f) * 0.5f }
        assertFalse("Hvid støj må ikke guesses som tone", YinPitchDetector(sr).detect(noise).isVoiced)
    }

    // ───────────────────────── Onset-detektion ─────────────────────────

    private fun bursts(
        bursts: List<Pair<Double, Double>>, // (startSek, varighedSek)
        totalSeconds: Double = 1.2,
        amp: Double = 0.4,
        freqHz: Double = 220.0,
        noiseAmp: Double = 0.0,
        seed: Int = 3
    ): FloatArray {
        val n = (totalSeconds * sr).toInt()
        val out = FloatArray(n)
        val random = Random(seed)
        for (i in 0 until n) {
            var v: Float = if (noiseAmp > 0) (random.nextFloat() * 2f - 1f) * noiseAmp.toFloat() else 0f
            val t = i.toDouble() / sr
            for ((startSec, durSec) in bursts) {
                if (t >= startSec && t < startSec + durSec) {
                    v += (amp * sin(2.0 * PI * freqHz * i / sr)).toFloat()
                }
            }
            out[i] = v.coerceIn(-1f, 1f)
        }
        return out
    }

    @Test
    fun twoBurstsYieldTwoOnsetsNearTrueStarts() {
        val signal = bursts(listOf(0.3 to 0.3, 0.9 to 0.3))
        val onsets = OnsetDetector.detectAll(signal)
        assertEquals("Forventede 2 onsets, fik $onsets", 2, onsets.size)
        assertTrue(kotlin.math.abs(onsets[0] - (0.3 * sr).toInt()) <= 768)
        assertTrue(kotlin.math.abs(onsets[1] - (0.9 * sr).toInt()) <= 768)
    }

    @Test
    fun sustainedToneDoesNotDoubleTrigger() {
        // Vibrato/buzz på én lang tone må kun tælle som ét anslag (refractory).
        val signal = bursts(listOf(0.2 to 1.0), totalSeconds = 1.4)
        val onsets = OnsetDetector.detectAll(signal)
        assertEquals("Forventede præcis 1 onset, fik $onsets", 1, onsets.size)
    }

    @Test
    fun quietFingerstyleAboveQuietRoomIsDetected() {
        val signal = bursts(
            bursts = listOf(0.4 to 0.4), amp = 0.03, noiseAmp = 0.002, seed = 7
        )
        val onsets = OnsetDetector.detectAll(signal)
        assertTrue("Stille anslag ikke fanget: $onsets", onsets.any {
            kotlin.math.abs(it - (0.4 * sr).toInt()) <= 1024
        })
    }

    @Test
    fun loudRoomNoiseDoesNotFalseTriggerButBurstDoes() {
        val signal = bursts(
            bursts = listOf(0.5 to 0.4), amp = 0.5, noiseAmp = 0.03, seed = 3
        )
        val onsets = OnsetDetector.detectAll(signal)
        assertEquals("Forventede præcis 1 onset (selve anslaget), fik $onsets", 1, onsets.size)
        assertTrue(kotlin.math.abs(onsets[0] - (0.5 * sr).toInt()) <= 1024)
    }

    // ───────────────────────── Akkord-matching ─────────────────────────

    private fun chordSignal(freqAmps: List<Pair<Double, Double>>, seconds: Double = 0.5): FloatArray {
        val n = (seconds * sr).toInt()
        return FloatArray(n) { i ->
            var v = 0.0
            for ((f, a) in freqAmps) v += a * sin(2.0 * PI * f * i / sr)
            v.toFloat()
        }
    }

    @Test
    fun powerChordE5Detected() {
        // E2 + B2 + E3 = E5.
        val signal = chordSignal(listOf(82.41 to 0.40, 123.47 to 0.30, 164.81 to 0.25))
        val match = ChordMatcher(sampleRate = sr).match(signal)
        assertEquals("E5", match?.name)
    }

    @Test
    fun openEmChordDetected() {
        // E2 + G2 + B2 + E3 = Em.
        val signal = chordSignal(listOf(82.41 to 0.35, 98.00 to 0.35, 123.47 to 0.35, 164.81 to 0.30))
        val match = ChordMatcher(sampleRate = sr).match(signal)
        assertEquals("Em", match?.name)
    }

    @Test
    fun silenceAndTooQuietNeverMatch() {
        assertNull(ChordMatcher(sr).match(FloatArray(4096)))
        val whisper = chordSignal(listOf(82.41 to 0.002, 123.47 to 0.002, 164.81 to 0.002))
        assertNull("For stille signal må ikke registreres som HIT", ChordMatcher(sr).match(whisper))
    }

    @Test
    fun quietButAudiblePowerChordStillMatches() {
        val signal = chordSignal(listOf(82.41 to 0.020, 123.47 to 0.015, 164.81 to 0.012))
        assertEquals("E5", ChordMatcher(sampleRate = sr).match(signal)?.name)
    }
}
