package com.aiguitarcoach

import com.aiguitarcoach.ai.GearVisionScanner
import com.aiguitarcoach.ai.ToneGenerator
import com.aiguitarcoach.ai.ToneRequest
import com.aiguitarcoach.data.AmpKnobSetting
import com.aiguitarcoach.data.CoachLanguage
import com.aiguitarcoach.data.GearProfile
import com.aiguitarcoach.data.TonePreset
import com.aiguitarcoach.data.ToneSection
import com.aiguitarcoach.data.decodeAmpKnobsJson
import com.aiguitarcoach.data.decodeStringListJson
import com.aiguitarcoach.data.decodeToneSectionsJson
import com.aiguitarcoach.data.defaultGuitarKnobLabels
import com.aiguitarcoach.data.defaultGuitarKnobValue
import com.aiguitarcoach.data.encodeAmpKnobsJson
import com.aiguitarcoach.data.encodeStringListJson
import com.aiguitarcoach.data.encodeToneSectionsJson
import com.aiguitarcoach.data.guitarKnobDeltasBetween
import com.aiguitarcoach.data.withSection
import java.io.File
import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for guitar-knopper i Amp & Tone:
 * GearProfile-labels + JSON, TonePreset-guitarKnobs (parsing, clamp 0..10,
 * bagudkompatibilitet), sektion-overrides, offline-fallback, vision og A/B-diff.
 */
class GuitarKnobsTest {

    private fun gearWithGuitarKnobs(): GearProfile = GearProfile(
        guitarName = "Strat",
        ampName = "Katana",
        ampKnobs = listOf(AmpKnobSetting("Gain", 5f)),
        guitarKnobs = listOf("Volume", "Tone")
    )

    // ---------- GearProfile labels + string-list JSON ----------

    @Test
    fun `gear - default guitar knobs are Volume and Tone`() {
        assertEquals(listOf("Volume", "Tone"), GearProfile().guitarKnobs)
        assertEquals(listOf("Volume", "Tone"), defaultGuitarKnobLabels())
        assertEquals(8f, defaultGuitarKnobValue("Volume"), 0.001f)
        assertEquals(7f, defaultGuitarKnobValue("Tone"), 0.001f)
        assertEquals(7f, defaultGuitarKnobValue("Neck Tone"), 0.001f)
        assertEquals(6f, defaultGuitarKnobValue("Gain"), 0.001f)
    }

    @Test
    fun `string-list json - round trips guitar knob labels`() {
        val json = encodeStringListJson(listOf("Volume", "Tone", "Neck Tone"))
        assertEquals(listOf("Volume", "Tone", "Neck Tone"), decodeStringListJson(json))
    }

    @Test
    fun `string-list json - tolerant decode`() {
        assertTrue(decodeStringListJson("").isEmpty())
        assertTrue(decodeStringListJson("[]").isEmpty())
        assertTrue(decodeStringListJson("ikke json").isEmpty())
        assertEquals(listOf("Volume"), decodeStringListJson("[\"Volume\", \"\", \"  \"]"))
    }

    // ---------- TonePreset guitarKnobs JSON ----------

    @Test
    fun `preset guitarKnobs json - round trips value and reason`() {
        val knobs = listOf(
            AmpKnobSetting("Volume", 8.5f, "Plads til drive-pedal"),
            AmpKnobSetting("Tone", 6.5f)
        )
        val decoded = decodeAmpKnobsJson(encodeAmpKnobsJson(knobs))
        assertEquals(2, decoded.size)
        assertEquals(8.5f, decoded[0].value, 0.001f)
        assertEquals("Plads til drive-pedal", decoded[0].reason)
        assertEquals("", decoded[1].reason)
    }

    @Test
    fun `preset guitarKnobs json - old data without field decodes empty`() {
        assertTrue(decodeAmpKnobsJson("[]").isEmpty())
        assertTrue(decodeAmpKnobsJson("").isEmpty())
    }

    // ---------- Generator: parsing, clamp, bagudkompatibilitet ----------

    @Test
    fun `generator - parses guitarKnobs clamped and drops unknown labels`() {
        val json = """{"title":"T","ampChannel":"Clean","ampKnobs":[{"label":"Gain","value":6}],"guitarKnobs":[{"label":"Volume","value":15,"reason":"Maks volumen"},{"label":"Tone","value":-2},{"label":"Killswitch","value":5}],"pedalSettings":[]}"""
        val preset = ToneGenerator.parseTonePreset(json, ToneRequest(gear = gearWithGuitarKnobs()))
        assertNotNull(preset)
        assertEquals(2, preset!!.guitarKnobs.size)
        val volume = preset.guitarKnobs.first { it.label == "Volume" }
        val tone = preset.guitarKnobs.first { it.label == "Tone" }
        assertEquals(10f, volume.value, 0.001f)
        assertEquals("Maks volumen", volume.reason)
        assertEquals(0f, tone.value, 0.001f)
    }

    @Test
    fun `generator - old preset json without guitarKnobs gets owned defaults`() {
        val json = """{"title":"Gammel","ampChannel":"Clean","ampKnobs":[{"label":"Gain","value":6}],"pedalSettings":[]}"""
        val preset = ToneGenerator.parseTonePreset(json, ToneRequest(gear = gearWithGuitarKnobs()))
        assertNotNull(preset)
        assertEquals(listOf("Volume", "Tone"), preset!!.guitarKnobs.map { it.label })
        assertEquals(8f, preset.guitarKnobs[0].value, 0.001f)
        assertEquals(7f, preset.guitarKnobs[1].value, 0.001f)
        assertTrue(preset.guitarKnobs.all { it.reason.isEmpty() })
    }

    @Test
    fun `generator - guitar without knobs yields empty guitarKnobs`() {
        val gear = gearWithGuitarKnobs().copy(guitarKnobs = emptyList())
        val json = """{"title":"T","ampChannel":"Clean","ampKnobs":[{"label":"Gain","value":6}],"guitarKnobs":[{"label":"Volume","value":9}],"pedalSettings":[]}"""
        val preset = ToneGenerator.parseTonePreset(json, ToneRequest(gear = gear))
        assertNotNull(preset)
        assertTrue(preset!!.guitarKnobs.isEmpty())
    }

    @Test
    fun `generator - parses section guitarKnobOverrides only for owned knobs`() {
        val json = """{"title":"T","ampChannel":"Clean","ampKnobs":[{"label":"Gain","value":6}],"guitarKnobs":[{"label":"Volume","value":8}],"pedalSettings":[],"sections":[{"label":"Vers","guitarKnobOverrides":[{"label":"Volume","value":6}]},{"label":"Solo","guitarKnobOverrides":[{"label":"Ukendt","value":10},{"label":"Volume","value":99,"reason":"Op i solo"}]}]}"""
        val preset = ToneGenerator.parseTonePreset(json, ToneRequest(gear = gearWithGuitarKnobs()))
        assertNotNull(preset)
        assertEquals(2, preset!!.sections.size)
        val vers = preset.sections[0].guitarKnobOverrides
        assertEquals(1, vers.size)
        assertEquals(6f, vers[0].value, 0.001f)
        val solo = preset.sections[1].guitarKnobOverrides
        assertEquals(1, solo.size)
        assertEquals("Volume", solo[0].label)
        assertEquals(10f, solo[0].value, 0.001f)
        assertEquals("Op i solo", solo[0].reason)
    }

    @Test
    fun `generator - schema carries guitarKnobs and guitarKnobOverrides`() {
        val file = File("src/main/java/com/aiguitarcoach/ai/ToneGenerator.kt")
        if (!file.exists()) return
        val source = file.readText(Charset.forName("UTF-8"))
        assertTrue(source.contains("guitarKnobs"))
        assertTrue(source.contains("guitarKnobOverrides"))
    }

    // ---------- Sections JSON + withSection ----------

    @Test
    fun `sections json - guitarKnobOverrides round trip`() {
        val sections = listOf(
            ToneSection(
                label = "Solo",
                guitarKnobOverrides = listOf(AmpKnobSetting("Volume", 10f, "Hele vejen"))
            )
        )
        val decoded = decodeToneSectionsJson(encodeToneSectionsJson(sections))
        assertEquals(1, decoded.size)
        assertEquals(1, decoded[0].guitarKnobOverrides.size)
        assertEquals("Volume", decoded[0].guitarKnobOverrides[0].label)
        assertEquals(10f, decoded[0].guitarKnobOverrides[0].value, 0.001f)
        assertEquals("Hele vejen", decoded[0].guitarKnobOverrides[0].reason)
    }

    @Test
    fun `sections json - old rows without guitarKnobOverrides decode empty`() {
        val oldJson = """[{"label":"Solo","ampChannel":"Lead","knobOverrides":[],"activePedals":[],"tip":""}]"""
        val decoded = decodeToneSectionsJson(oldJson)
        assertEquals(1, decoded.size)
        assertTrue(decoded[0].guitarKnobOverrides.isEmpty())
    }

    @Test
    fun `withSection - guitar overrides merge only own knobs`() {
        val base = TonePreset(
            title = "Hoved",
            guitarKnobs = listOf(AmpKnobSetting("Volume", 8f), AmpKnobSetting("Tone", 6f)),
            sections = listOf(
                ToneSection(
                    label = "Solo",
                    guitarKnobOverrides = listOf(
                        AmpKnobSetting("Volume", 10f),
                        AmpKnobSetting("UkendtKnap", 3f)
                    )
                )
            )
        )
        val merged = base.withSection(base.sections[0])
        assertEquals(10f, merged.guitarKnobs.first { it.label == "Volume" }.value, 0.001f)
        assertEquals(6f, merged.guitarKnobs.first { it.label == "Tone" }.value, 0.001f)
        assertEquals(2, merged.guitarKnobs.size)

        val plain = base.withSection(null)
        assertEquals(base.guitarKnobs, plain.guitarKnobs)
    }

    // ---------- Offline fallback ----------

    @Test
    fun `fallback - offline preset sets guitar knob defaults from gear`() {
        val preset = ToneGenerator.fallbackPreset(
            ToneRequest(vibe = "Metal", gear = gearWithGuitarKnobs()),
            CoachLanguage.DANSK
        )
        assertEquals(listOf("Volume", "Tone"), preset.guitarKnobs.map { it.label })
        assertEquals(8.5f, preset.guitarKnobs[0].value, 0.001f)
        assertEquals(7f, preset.guitarKnobs[1].value, 0.001f)
    }

    // ---------- Vision ----------

    @Test
    fun `vision - parses guitarKnobs labels`() {
        val json = """{"guitarName":"Strat","guitarKnobs":["Volume","Tone","Neck Tone"],"ampName":"Katana"}"""
        val gear = GearVisionScanner.parseScannedGear(json)
        assertNotNull(gear)
        assertEquals(listOf("Volume", "Tone", "Neck Tone"), gear!!.guitarKnobs)
    }

    @Test
    fun `vision - missing guitarKnobs field tolerated`() {
        val gear = GearVisionScanner.parseScannedGear("""{"ampName":"Katana"}""")
        assertNotNull(gear)
        assertTrue(gear!!.guitarKnobs.isEmpty())
        assertFalse(gear.isEmpty)
    }

    // ---------- A/B-diff ----------

    @Test
    fun `ab - guitar knob deltas detect changed and added knobs`() {
        val a = TonePreset(
            title = "A",
            guitarKnobs = listOf(AmpKnobSetting("Volume", 8f), AmpKnobSetting("Tone", 6f))
        )
        val b = TonePreset(
            title = "B",
            guitarKnobs = listOf(
                AmpKnobSetting("Volume", 10f),
                AmpKnobSetting("Tone", 6f),
                AmpKnobSetting("Neck Tone", 7f)
            )
        )
        val deltas = guitarKnobDeltasBetween(a, b)
        val byLabel = deltas.associateBy { it.label }
        assertTrue(byLabel.getValue("Volume").changed)
        assertEquals(2f, byLabel.getValue("Volume").delta!!, 0.001f)
        assertFalse(byLabel.getValue("Tone").changed)
        assertEquals(0f, byLabel.getValue("Tone").delta!!, 0.001f)
        assertTrue(byLabel.getValue("Neck Tone").changed)
        assertEquals(null, byLabel.getValue("Neck Tone").delta)
    }

    @Test
    fun `ab - identical guitar knobs have no changes`() {
        val a = TonePreset(
            title = "Ens",
            guitarKnobs = listOf(AmpKnobSetting("Volume", 8f))
        )
        val b = a.copy(title = "Ens kopi")
        assertTrue(guitarKnobDeltasBetween(a, b).none { it.changed })
    }
}
