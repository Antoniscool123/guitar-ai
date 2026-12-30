package com.aiguitarcoach

import com.aiguitarcoach.ai.GearVisionScanner
import com.aiguitarcoach.ai.ToneGenerator
import com.aiguitarcoach.ai.ToneRequest
import com.aiguitarcoach.data.AmpKnobSetting
import com.aiguitarcoach.data.GearProfile
import com.aiguitarcoach.data.PedalSetting
import com.aiguitarcoach.data.TonePreset
import com.aiguitarcoach.data.decodeAmpKnobsJson
import com.aiguitarcoach.data.decodeToneSectionsJson
import com.aiguitarcoach.data.encodeAmpKnobsJson
import com.aiguitarcoach.data.encodeToneSectionsJson
import com.aiguitarcoach.data.knobDeltasBetween
import com.aiguitarcoach.data.pedalDeltasBetween
import com.aiguitarcoach.data.withSection
import java.io.File
import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for Amp & Tone 4 features:
 * 1) Vision-gear parsing (markdown-fences, missing fields), 2) sections + reason
 *    parsing incl. back-compat for old presets, 3) A/B deltas (knobs + pedal ON/OFF).
 */
class AmpToneFeaturesTest {

    // ---------- 1) Vision scan parsing ----------

    @Test
    fun `vision - parses full gear JSON`() {
        val json = """{"guitarName":"Fender Stratocaster","pickupConfig":"HSS","ampName":"Boss Katana 50","ampChannels":["Clean","Crunch","Lead"],"ampKnobs":[{"label":"Gain","value":7},{"label":"Bass","value":6.5}],"pedals":[{"name":"Ibanez Tube Screamer","type":"Overdrive","knobs":["Drive","Tone","Level"]}]}"""
        val gear = GearVisionScanner.parseScannedGear(json)
        assertNotNull(gear)
        assertEquals("Fender Stratocaster", gear!!.guitarName)
        assertEquals("HSS", gear.pickupConfig)
        assertEquals("Boss Katana 50", gear.ampName)
        assertEquals(listOf("Clean", "Crunch", "Lead"), gear.ampChannels)
        assertEquals(2, gear.ampKnobs.size)
        assertEquals("Gain", gear.ampKnobs[0].label)
        assertEquals(7f, gear.ampKnobs[0].value, 0.001f)
        assertEquals(1, gear.pedals.size)
        assertEquals("Ibanez Tube Screamer", gear.pedals[0].name)
        assertEquals("Overdrive", gear.pedals[0].type)
        assertEquals(listOf("Drive", "Tone", "Level"), gear.pedals[0].knobs)
    }

    @Test
    fun `vision - parses JSON inside markdown fences`() {
        val text = "Her er resultatet:\n```json\n{\"guitarName\":\"PRS SE\",\"ampKnobs\":[{\"label\":\"Volume\",\"value\":8}]}\n```\nDet var det."
        val gear = GearVisionScanner.parseScannedGear(text)
        assertNotNull(gear)
        assertEquals("PRS SE", gear!!.guitarName)
        assertEquals(1, gear.ampKnobs.size)
        assertEquals("Volume", gear.ampKnobs[0].label)
    }

    @Test
    fun `vision - tolerates missing fields`() {
        val gear = GearVisionScanner.parseScannedGear("""{"ampName":"Vox AC30"}""")
        assertNotNull(gear)
        assertEquals("Vox AC30", gear!!.ampName)
        assertEquals("", gear.guitarName)
        assertTrue(gear.pedals.isEmpty())
        assertTrue(gear.ampKnobs.isEmpty())

        val empty = GearVisionScanner.parseScannedGear("""{}""")
        assertNotNull(empty)
        assertTrue(empty!!.isEmpty)
    }

    @Test
    fun `vision - clamps knob values and skips blank entries`() {
        val json = """{"ampKnobs":[{"label":"Gain","value":15},{"label":"Bass","value":-3},{"label":"","value":5},{"value":4}],"pedals":[{"name":""},{"type":"Reverb"}]}"""
        val gear = GearVisionScanner.parseScannedGear(json)
        assertNotNull(gear)
        assertEquals(2, gear!!.ampKnobs.size)
        assertEquals(10f, gear.ampKnobs[0].value, 0.001f)
        assertEquals(0f, gear.ampKnobs[1].value, 0.001f)
        assertTrue(gear.pedals.isEmpty())
    }

    @Test
    fun `vision - returns null for garbage`() {
        assertEquals(null, GearVisionScanner.parseScannedGear("ikke json overhovedet"))
        assertEquals(null, GearVisionScanner.parseScannedGear(""))
        assertEquals(null, GearVisionScanner.parseScannedGear("```json\n{{{ ødelagt\n```"))
    }

    // ---------- 2) Sections + reason + back-compat ----------

    @Test
    fun `sections-json - round trip preserves label channel overrides pedals tip`() {
        val preset = TonePreset(
            title = "Test",
            sections = listOf(
                com.aiguitarcoach.data.ToneSection(
                    label = "Solo",
                    ampChannel = "Lead",
                    knobOverrides = listOf(AmpKnobSetting("Gain", 8f, "Mere drive")),
                    activePedals = listOf(PedalSetting("TS-9", enabled = true, settings = "Drive 7")),
                    tip = "Træd på TS-9"
                )
            )
        )
        val json = encodeToneSectionsJson(preset.sections)
        val decoded = decodeToneSectionsJson(json)
        assertEquals(1, decoded.size)
        assertEquals("Solo", decoded[0].label)
        assertEquals("Lead", decoded[0].ampChannel)
        assertEquals("Gain", decoded[0].knobOverrides[0].label)
        assertEquals(8f, decoded[0].knobOverrides[0].value, 0.001f)
        assertEquals("Mere drive", decoded[0].knobOverrides[0].reason)
        assertEquals(1, decoded[0].activePedals.size)
        assertEquals("TS-9", decoded[0].activePedals[0].pedalName)
        assertTrue(decoded[0].activePedals[0].enabled)
        assertEquals("Drive 7", decoded[0].activePedals[0].settings)
        assertEquals("Træd på TS-9", decoded[0].tip)
    }

    @Test
    fun `sections-json - old rows without sections decode to empty list`() {
        assertTrue(decodeToneSectionsJson("[]").isEmpty())
        assertTrue(decodeToneSectionsJson("").isEmpty())
        assertTrue(decodeToneSectionsJson("ikke-json").isEmpty())
    }

    @Test
    fun `knob-json - old rows without reason still decode`() {
        val oldJson = """[{"label":"Gain","value":7}]"""
        val knobs = decodeAmpKnobsJson(oldJson)
        assertEquals(1, knobs.size)
        assertEquals("Gain", knobs[0].label)
        assertEquals("", knobs[0].reason)
    }

    @Test
    fun `knob-json - reason round trips`() {
        val knobs = listOf(AmpKnobSetting("Reverb", 6f, "Giver live-rum følelse"))
        val json = encodeAmpKnobsJson(knobs)
        assertTrue(json.contains("Giver live-rum følelse"))
        val decoded = decodeAmpKnobsJson(json)
        assertEquals("Giver live-rum følelse", decoded[0].reason)
    }

    @Test
    fun `withSection - merges overrides pedals and channel only for own gear`() {
        val base = TonePreset(
            title = "Hoved",
            ampChannel = "Clean",
            ampKnobs = listOf(AmpKnobSetting("Gain", 5f), AmpKnobSetting("Bass", 6f)),
            pedalSettings = listOf(
                PedalSetting("TS-9", enabled = false, settings = "Drive 6"),
                PedalSetting("Chorus", enabled = false, settings = "Rate 5")
            ),
            sections = listOf(
                com.aiguitarcoach.data.ToneSection(
                    label = "Solo",
                    ampChannel = "Lead",
                    knobOverrides = listOf(
                        AmpKnobSetting("Gain", 8.5f),
                        AmpKnobSetting("UkendtKnap", 9f)
                    ),
                    activePedals = listOf(
                        PedalSetting("TS-9", enabled = true, settings = "Drive 6"),
                        PedalSetting("Chorus", enabled = false, settings = "Rate 5")
                    ),
                    tip = ""
                )
            )
        )
        val merged = base.withSection(base.sections[0])
        assertEquals("Lead", merged.ampChannel)
        assertEquals(8.5f, merged.ampKnobs.first { it.label == "Gain" }.value, 0.001f)
        assertEquals(6f, merged.ampKnobs.first { it.label == "Bass" }.value, 0.001f)
        val ts9 = merged.pedalSettings.first { it.pedalName == "TS-9" }
        val chorus = merged.pedalSettings.first { it.pedalName == "Chorus" }
        assertTrue(ts9.enabled)
        assertFalse(chorus.enabled)
        assertEquals(2, merged.pedalSettings.size)
        assertEquals(2, merged.ampKnobs.size)

        val plain = base.withSection(null)
        assertEquals(base.ampChannel, plain.ampChannel)
        assertEquals(base.pedalSettings, plain.pedalSettings)
    }

    @Test
    fun `generator - parses sections and reason`() {
        val gear = GearProfile(
            guitarName = "Strat",
            ampName = "Katana",
            ampKnobs = listOf(AmpKnobSetting("Gain", 5f)),
            pedals = listOf(
                com.aiguitarcoach.data.PedalItem(name = "TS-9", type = "Overdrive", knobs = listOf("Drive"))
            )
        )
        val json = """
            {"title":"Test","ampChannel":"Clean","ampKnobs":[{"label":"Gain","value":7,"reason":"Varme"}],"pedalSettings":[{"pedalName":"TS-9","enabled":false,"settings":""}],"sections":[{"label":"Solo","ampChannel":"Lead","knobOverrides":[{"label":"Gain","value":9,"reason":"Mere"}],"activePedals":[{"pedalName":"TS-9","enabled":true}],"tip":"Giv den gas"}]}
        """.trimIndent()
        val preset = ToneGenerator.parseTonePreset(json, ToneRequest(gear = gear))
        assertNotNull(preset)
        assertEquals("Varme", preset!!.ampKnobs[0].reason)
        assertEquals(1, preset.sections.size)
        assertEquals("Solo", preset.sections[0].label)
        assertEquals("Lead", preset.sections[0].ampChannel)
        assertEquals("Mere", preset.sections[0].knobOverrides[0].reason)
        assertTrue(
            preset.sections[0].activePedals
                .firstOrNull { it.pedalName.equals("TS-9", ignoreCase = true) }?.enabled == true
        )
    }

    @Test
    fun `generator - old preset without sections or reason still parses`() {
        val gear = GearProfile(
            guitarName = "Strat",
            ampName = "Katana",
            ampKnobs = listOf(AmpKnobSetting("Gain", 5f))
        )
        val json = """{"title":"Gammel","ampChannel":"Clean","ampKnobs":[{"label":"Gain","value":6}],"pedalSettings":[]}"""
        val preset = ToneGenerator.parseTonePreset(json, ToneRequest(gear = gear))
        assertNotNull(preset)
        assertEquals("", preset!!.ampKnobs[0].reason)
        assertTrue(preset.sections.isEmpty())
    }

    @Test
    fun `generator - schema carries reason and sections`() {
        val file = File("src/main/java/com/aiguitarcoach/ai/ToneGenerator.kt")
        if (!file.exists()) return
        val source = file.readText(Charset.forName("UTF-8"))
        assertTrue(source.contains("reason"))
        assertTrue(source.contains("sections"))
        assertTrue(source.contains("knobOverrides"))
    }

    // ---------- 3) A/B deltas ----------

    @Test
    fun `ab - knob deltas detect changed and added knobs`() {
        val a = TonePreset(
            title = "A",
            ampKnobs = listOf(AmpKnobSetting("Gain", 5f), AmpKnobSetting("Bass", 6f))
        )
        val b = TonePreset(
            title = "B",
            ampKnobs = listOf(AmpKnobSetting("Gain", 7.5f), AmpKnobSetting("Bass", 6f), AmpKnobSetting("Reverb", 4f))
        )
        val deltas = knobDeltasBetween(a, b)
        val byLabel = deltas.associateBy { it.label }
        assertTrue(byLabel.getValue("Gain").changed)
        assertEquals(2.5f, byLabel.getValue("Gain").delta!!, 0.001f)
        assertFalse(byLabel.getValue("Bass").changed)
        assertEquals(0f, byLabel.getValue("Bass").delta!!, 0.001f)
        assertTrue(byLabel.getValue("Reverb").changed)
        assertEquals(null, byLabel.getValue("Reverb").delta)
    }

    @Test
    fun `ab - pedal deltas detect ON OFF flips`() {
        val a = TonePreset(
            title = "A",
            pedalSettings = listOf(
                PedalSetting("TS-9", enabled = false, settings = ""),
                PedalSetting("Delay", enabled = true, settings = "")
            )
        )
        val b = TonePreset(
            title = "B",
            pedalSettings = listOf(
                PedalSetting("TS-9", enabled = true, settings = ""),
                PedalSetting("Chorus", enabled = true, settings = "")
            )
        )
        val deltas = pedalDeltasBetween(a, b)
        val byName = deltas.associateBy { it.pedalName }
        assertTrue(byName.getValue("TS-9").changed)
        assertFalse(byName.getValue("TS-9").aEnabled)
        assertTrue(byName.getValue("TS-9").bEnabled)
        assertTrue(byName.getValue("Delay").changed)
        assertTrue(byName.getValue("Delay").aEnabled)
        assertFalse(byName.getValue("Delay").bEnabled)
        assertTrue(byName.getValue("Chorus").changed)
        assertFalse(byName.getValue("Chorus").aEnabled)
        assertTrue(byName.getValue("Chorus").bEnabled)
    }

    @Test
    fun `ab - identical presets have no changes`() {
        val a = TonePreset(
            title = "Ens",
            ampKnobs = listOf(AmpKnobSetting("Gain", 5f)),
            pedalSettings = listOf(PedalSetting("TS-9", enabled = true, settings = ""))
        )
        val b = a.copy(title = "Ens kopi")
        assertTrue(knobDeltasBetween(a, b).none { it.changed })
        assertTrue(pedalDeltasBetween(a, b).none { it.changed })
    }
}
