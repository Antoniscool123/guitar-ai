package com.aiguitarcoach

import com.aiguitarcoach.data.AmpKnobSetting
import com.aiguitarcoach.data.GearProfile
import com.aiguitarcoach.data.decodeAmpKnobsJson
import com.aiguitarcoach.data.encodeAmpKnobsJson
import com.aiguitarcoach.ui.tone.knobAngleDegrees
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * Tests for Amp & Tone-rettelserne:
 * - Drejeknap-vinkel: 0 → 135° (kl. ~7), 5 → 270° (op), 10 → 405° (kl. ~5)
 * - Gear-lagring/mapping: JSON round-trip for amp-knapper med clamping 0..10
 */
class AmpKnobAndGearTest {

    @Test
    fun `knobAngleDegrees maps endpoints and middle`() {
        assertEquals(135f, knobAngleDegrees(0f), 0.001f)
        assertEquals(270f, knobAngleDegrees(5f), 0.001f)
        assertEquals(405f, knobAngleDegrees(10f), 0.001f)
        assertEquals(202.5f, knobAngleDegrees(2.5f), 0.001f)
        assertEquals(337.5f, knobAngleDegrees(7.5f), 0.001f)
    }

    @Test
    fun `knobAngleDegrees clamps outside range`() {
        assertEquals(135f, knobAngleDegrees(-4f), 0.001f)
        assertEquals(405f, knobAngleDegrees(14f), 0.001f)
    }

    @Test
    fun `pointer direction matches dial positions`() {
        fun dir(value: Float): Pair<Double, Double> {
            val rad = Math.toRadians(knobAngleDegrees(value).toDouble())
            return cos(rad) to sin(rad)
        }
        val (x0, y0) = dir(0f)
        // 0: bund-venstre (canvas: x negativ, y positiv nedad)
        assertTrue("0 x<0", x0 < 0)
        assertTrue("0 y>0", y0 > 0)
        val (x5, y5) = dir(5f)
        // 5: lige op (x ≈ 0, y negativ)
        assertTrue("5 x≈0", kotlin.math.abs(x5) < 0.001)
        assertTrue("5 y<0", y5 < -0.99)
        val (x10, y10) = dir(10f)
        // 10: bund-højre (x positiv, y positiv nedad)
        assertTrue("10 x>0", x10 > 0)
        assertTrue("10 y>0", y10 > 0)
    }

    @Test
    fun `amp knobs JSON round-trip preserves labels and values`() {
        val knobs = listOf(
            AmpKnobSetting("Gain", 7.5f),
            AmpKnobSetting("Bass", 6f),
            AmpKnobSetting("Reverb", 2f)
        )
        val decoded = decodeAmpKnobsJson(encodeAmpKnobsJson(knobs))
        assertEquals(knobs.size, decoded.size)
        assertEquals("Gain", decoded[0].label)
        assertEquals(7.5f, decoded[0].value, 0.001f)
        assertEquals(6f, decoded[1].value, 0.001f)
        assertEquals(2f, decoded[2].value, 0.001f)
    }

    @Test
    fun `amp knobs JSON decode clamps values into range`() {
        val json = """[{"label":"Gain","value":12.5},{"label":"Bass","value":-3},{"label":"Mid","value":4}]"""
        val decoded = decodeAmpKnobsJson(json)
        assertEquals(3, decoded.size)
        assertEquals(10f, decoded[0].value, 0.001f)
        assertEquals(0f, decoded[1].value, 0.001f)
        assertEquals(4f, decoded[2].value, 0.001f)
    }

    @Test
    fun `amp knobs JSON decode drops blanks and tolerates bad input`() {
        assertTrue(decodeAmpKnobsJson("").isEmpty())
        assertTrue(decodeAmpKnobsJson("ikke json").isEmpty())
        assertTrue(decodeAmpKnobsJson("[]").isEmpty())
        val withBlank = decodeAmpKnobsJson("""[{"label":"  ","value":5},{"label":"Gain","value":5}]""")
        assertEquals(listOf("Gain"), withBlank.map { it.label })
        // Manglende value → standard 5.
        val missing = decodeAmpKnobsJson("""[{"label":"Gain"}]""")
        assertEquals(5f, missing[0].value, 0.001f)
    }

    @Test
    fun `gear profile channels parse comma list`() {
        assertEquals(
            listOf("Clean", "Crunch", "Lead"),
            GearProfile(ampChannels = "Clean, Crunch, Lead").channels
        )
        assertEquals(
            listOf("Clean", "Lead"),
            GearProfile(ampChannels = " Clean ,, Lead ").channels
        )
        assertTrue(GearProfile(ampChannels = "").channels.isEmpty())
    }
}
