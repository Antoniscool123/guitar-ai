package com.aiguitarcoach

import com.aiguitarcoach.ai.ToneGenerator
import com.aiguitarcoach.ai.ToneRequest
import com.aiguitarcoach.data.AmpKnobSetting
import com.aiguitarcoach.data.CoachLanguage
import com.aiguitarcoach.data.GearProfile
import com.aiguitarcoach.data.PedalItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for TonePreset-parsing: JSON udtrækning (også fra markdown-fences),
 * knob-clamping 0..10, afstemning mod brugerens gear (kun egne knapper/pedaler),
 * kanal-normalisering og deterministisk offline-fallback pr. vibe.
 */
class TonePresetTest {

    private fun gearWithPedals() = GearProfile(
        guitarName = "Fender Player Strat",
        pickups = "HSS",
        ampName = "Boss Katana 50",
        ampChannels = "Clean, Crunch, Lead",
        ampKnobs = listOf(
            AmpKnobSetting("Gain", 5f),
            AmpKnobSetting("Bass", 5f),
            AmpKnobSetting("Mid", 5f),
            AmpKnobSetting("Treble", 6f),
            AmpKnobSetting("Reverb", 3f)
        ),
        pedals = listOf(
            PedalItem(id = 1, name = "Tube Screamer", type = "Overdrive", knobs = listOf("Drive", "Tone", "Level")),
            PedalItem(id = 2, name = "Boss DD-8", type = "Delay", knobs = listOf("Time", "Mix"))
        )
    )

    @Test
    fun `parse plain JSON clamps knobs and reconciles gear`() {
        val json = """
        {"title":"Enter Sandman","songName":"Enter Sandman","artist":"Metallica",
         "notes":"Tung lead med stram bas.","guitarPickup":"Bridge Humbucker","ampChannel":"Lead",
         "ampKnobs":[{"label":"Gain","value":12.5},{"label":"Bass","value":-3},{"label":"Mid","value":4},
                     {"label":"Treble","value":7.5},{"label":"Presence","value":8}],
         "pedalSettings":[{"pedalName":"Tube Screamer","enabled":true,"settings":"Drive 7, Tone 5"},
                          {"pedalName":"Klon Centaur","enabled":true,"settings":"Gain 6"}],
         "vibe":"Metal"}
        """.trimIndent()
        val preset = ToneGenerator.parseTonePreset(json, ToneRequest(gear = gearWithPedals()))
        assertNotNull(preset)
        preset!!
        assertEquals("Enter Sandman", preset.title)
        assertEquals("Lead", preset.ampChannel)
        // KOnly user's knobs, clamped 0..10; Presence (not owned) dropped; Reverb default kept.
        assertEquals(listOf("Gain", "Bass", "Mid", "Treble", "Reverb"), preset.ampKnobs.map { it.label })
        assertEquals(10f, preset.ampKnobs[0].value, 0.001f)
        assertEquals(0f, preset.ampKnobs[1].value, 0.001f)
        assertEquals(4f, preset.ampKnobs[2].value, 0.001f)
        assertEquals(7.5f, preset.ampKnobs[3].value, 0.001f)
        assertEquals(3f, preset.ampKnobs[4].value, 0.001f)
        // Only owned pedals; Klon (not owned) dropped; DD-8 inserted OFF.
        assertEquals(listOf("Tube Screamer", "Boss DD-8"), preset.pedalSettings.map { it.pedalName })
        assertTrue(preset.pedalSettings[0].enabled)
        assertEquals("Drive 7, Tone 5", preset.pedalSettings[0].settings)
        assertFalse(preset.pedalSettings[1].enabled)
        assertEquals("Metal", preset.vibe)
    }

    @Test
    fun `parse JSON inside markdown fences`() {
        val text = "Her er dit preset:\n```json\n{\"title\":\"X\",\"ampChannel\":\"Clean\",\"ampKnobs\":[],\"pedalSettings\":[]}\n```\nGod fornøjelse!"
        val preset = ToneGenerator.parseTonePreset(text, ToneRequest(gear = gearWithPedals()))
        assertNotNull(preset)
        assertEquals("X", preset!!.title)
        // Tom AI-liste: gear-standarder bruges stadig.
        assertEquals(5, preset.ampKnobs.size)
        assertEquals(2, preset.pedalSettings.size)
        assertTrue(preset.pedalSettings.all { !it.enabled })
    }

    @Test
    fun `invalid JSON returns null`() {
        assertNull(ToneGenerator.parseTonePreset("helt almindelig tekst uden json", ToneRequest()))
        assertNull(ToneGenerator.parseTonePreset("{forkert json", ToneRequest()))
        assertNull(ToneGenerator.parseTonePreset("", ToneRequest()))
    }

    @Test
    fun `channel normalized to user's channels`() {
        val gear = gearWithPedals()
        assertEquals("Lead", ToneGenerator.normalizeChannel("lead", gear))
        assertEquals("Clean", ToneGenerator.normalizeChannel("Ukendt kanal", gear))
        assertEquals("Clean", ToneGenerator.normalizeChannel("", gear))
        val noChannels = GearProfile(ampChannels = "")
        // Uden definerede kanaler bruges standardlisten Clean/Crunch/Lead.
        assertEquals("Lead", ToneGenerator.normalizeChannel("Lead", noChannels))
        assertEquals("Clean", ToneGenerator.normalizeChannel("Ukendt", noChannels))
    }

    @Test
    fun `offline fallback per vibe`() {
        val gear = gearWithPedals()
        val metal = ToneGenerator.fallbackPreset(
            ToneRequest(songName = "Enter Sandman", artist = "Metallica", vibe = "Metal", gear = gear),
            CoachLanguage.DANSK
        )
        assertEquals("Metal", metal.vibe)
        assertEquals("Lead", metal.ampChannel)
        assertEquals(8.5f, metal.ampKnobs.first { it.label == "Gain" }.value, 0.001f)
        assertEquals(2f, metal.ampKnobs.first { it.label == "Reverb" }.value, 0.001f)
        // Overdrive tændt ved Metal, delay slukket.
        assertTrue(metal.pedalSettings.first { it.pedalName == "Tube Screamer" }.enabled)
        assertFalse(metal.pedalSettings.first { it.pedalName == "Boss DD-8" }.enabled)
        assertTrue(metal.notes.isNotBlank())

        val clean = ToneGenerator.fallbackPreset(
            ToneRequest(vibe = "Clean", gear = gear), CoachLanguage.DANSK
        )
        assertEquals("Clean", clean.vibe)
        assertEquals("Clean", clean.ampChannel)
        assertEquals(2f, clean.ampKnobs.first { it.label == "Gain" }.value, 0.001f)
        assertEquals(4f, clean.ampKnobs.first { it.label == "Reverb" }.value, 0.001f)

        val blues = ToneGenerator.fallbackPreset(
            ToneRequest(vibe = "Blues", gear = gear), CoachLanguage.DANSK
        )
        assertEquals("Blues", blues.vibe)
        assertEquals("Crunch", blues.ampChannel)
        assertEquals(5.5f, blues.ampKnobs.first { it.label == "Gain" }.value, 0.001f)
        assertTrue(blues.pedalSettings.first { it.pedalName == "Tube Screamer" }.enabled)
    }

    @Test
    fun `vibe normalization falls back to Classic Rock`() {
        assertEquals("Metal", ToneGenerator.normalizeVibe("Heavy Metal"))
        assertEquals("Blues", ToneGenerator.normalizeVibe("slow blues"))
        assertEquals("Clean", ToneGenerator.normalizeVibe("clean ballad"))
        assertEquals("Classic Rock", ToneGenerator.normalizeVibe("noget helt andet"))
        assertEquals("Classic Rock", ToneGenerator.normalizeVibe(""))
    }

    @Test
    fun `schema response format is strict flat json`() {
        val format = ToneGenerator.buildSchemaResponseFormat()
        assertEquals("json_schema", format.getString("type"))
        val schema = format.getJSONObject("json_schema").getJSONObject("schema")
        val required = schema.getJSONArray("required")
        val names = (0 until required.length()).map { required.getString(it) }
        assertTrue(names.containsAll(listOf("title", "ampKnobs", "pedalSettings", "ampChannel", "guitarPickup")))
        assertEquals("json_object", ToneGenerator.buildJsonObjectResponseFormat().getString("type"))
    }

    @Test
    fun `gear summary lists only owned gear`() {
        val summary = ToneGenerator.gearSummary(gearWithPedals())
        assertTrue(summary.contains("Tube Screamer"))
        assertTrue(summary.contains("Gain"))
        assertTrue(summary.contains("0-10"))
    }
}
