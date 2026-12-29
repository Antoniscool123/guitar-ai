package com.aiguitarcoach

import com.aiguitarcoach.audio.YinPitchDetector
import com.aiguitarcoach.domain.PitchMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

class YinPitchDetectorTest {

    private fun sine(freqHz: Double, sampleRate: Int = 44100, seconds: Double = 0.25): FloatArray {
        val n = (sampleRate * seconds).toInt()
        return FloatArray(n) { i ->
            (0.5 * sin(2 * PI * freqHz * i / sampleRate)).toFloat()
        }
    }

    private fun freqClose(expected: Double, actual: Double, tolerancePct: Double = 2.0): Boolean {
        if (actual <= 0) return false
        val err = kotlin.math.abs(actual - expected) / expected * 100
        return err <= tolerancePct
    }

    @Test
    fun detectsOpenStringFrequencies() {
        // E2 A2 D3 G3 B3 E4 (standard stemming)
        val cases = listOf(
            82.41 to "E2",
            110.00 to "A2",
            146.83 to "D3",
            196.00 to "G3",
            246.94 to "B3",
            329.63 to "E4"
        )
        for ((freq, expectedName) in cases) {
            val detector = YinPitchDetector(sampleRate = 44100)
            val result = detector.detect(sine(freq))
            assertTrue("Forventede stemt detektion ved $expectedName ($freq Hz), fik ${result.frequencyHz} Hz",
                freqClose(freq, result.frequencyHz))
            assertEquals(expectedName, PitchMath.noteName(result.frequencyHz))
        }
    }

    @Test
    fun highE4Around1318Hz() {
        val detector = YinPitchDetector(sampleRate = 44100)
        val result = detector.detect(sine(1318.5))
        assertTrue(freqClose(1318.5, result.frequencyHz, 3.0))
    }

    @Test
    fun silenceIsNotVoiced() {
        val detector = YinPitchDetector(sampleRate = 44100)
        val result = detector.detect(FloatArray(4096))
        assertTrue("Tavshed må ikke rapporteres som stemt tone", !result.isVoiced || result.confidence < 0.9)
    }

    @Test
    fun centsOffsetIsAccurate() {
        // 445 Hz mod A4 440 ≈ +19,6 cents
        val cents = PitchMath.centsOffset(445.0, 440.0)
        assertEquals(19.6, cents, 0.6)
        val negative = PitchMath.centsOffset(110.0 * 2.0.pow(-10.0 / 1200.0), 110.0)
        assertEquals(-10.0, negative, 0.5)
    }
}
