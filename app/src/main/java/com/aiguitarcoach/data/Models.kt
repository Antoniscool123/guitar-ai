package com.aiguitarcoach.data

import org.json.JSONArray
import org.json.JSONObject

/** Hvor mange strenge guitaren har (standard 6-strengs). */
const val GUITAR_STRING_COUNT = 6

/** Åbne strengenotes (MIDI) for Standard stemming, streng 6 (lav E) → 1 (høj e). */
val STANDARD_OPEN_MIDI = intArrayOf(40, 45, 50, 55, 59, 64) // E2 A2 D3 G3 B3 E4

/** Tuning-presets: forskydning i halvtoner relativt til Standard. */
enum class Tuning(val label: String, val offsetSemitones: Int) {
    STANDARD("Standard", 0),
    DROP_D("Drop D", -2), // kun lav E sænkes en hel tone
    EB_STANDARD("Eb Standard", -1) // alle strenge -1
}

enum class ExerciseCategory(val label: String) {
    ALL("Alle"),
    POWER("Power Chords"),
    SINGLE("Single-Note"),
    SPEED("Speed Drills"),
    OPEN("Open Chords"),
    RHYTHM("Rhythm"),
    CUSTOM("Egne");

    fun toJson(): String = name
    companion object {
        fun fromJson(value: String?): ExerciseCategory =
            entries.firstOrNull { it.name == value } ?: SINGLE
    }
}

data class NoteEvent(
    val beat: Float,
    val string: Int,        // 1 = høj e, 6 = lav E
    val fret: Int,
    val finger: Int,        // 0 = ukendt
    val durationBeats: Float
)

data class Exercise(
    val id: String,
    val title: String,
    val category: ExerciseCategory,
    val difficulty: Int,    // 1..5
    val tuning: Tuning,
    val startBpm: Int,
    val targetBpm: Int,
    val description: String,
    val notes: List<NoteEvent>,
    val coachNote: String = "" // kort AI-coaching-note (kun AI-genererede øvelser)
) {
    val totalBeats: Float get() =
        notes.maxOfOrNull { it.beat + it.durationBeats } ?: 0f
}

data class ExerciseRecord(
    val exerciseId: String,
    val maxCleanBpm: Int,
    val updatedAt: Long = System.currentTimeMillis()
)

/** En fuldført øvesession — grundlaget for coaching og statistik. */
data class PracticeSession(
    val id: Long = System.currentTimeMillis(),
    val exerciseId: String,
    val exerciseTitle: String,
    val timestamp: Long = System.currentTimeMillis(),
    val targetBpm: Int,
    val achievedBpm: Int,
    val accuracyPct: Double,
    val avgTimingMs: Double,
    val timingBias: TimingBias,   // tidlig / præcis / sen
    val weakTransitions: List<WeakTransition>,
    val pitchNote: String,        // f.eks. "E5" eller "—"
    val isNewRecord: Boolean = false
)

enum class TimingBias { EARLY, PRECISE, LATE }

data class WeakTransition(
    val fromFret: Int,
    val toFret: Int,
    val fromString: Int,
    val toString: Int,
    val misses: Int
)

enum class CoachLanguage(val code: String) {
    DANSK("da"),
    ENGLISH("en")
}

data class ChatMessage(
    val id: String,
    val isUser: Boolean,
    val content: String,
    val timestamp: Long = System.currentTimeMillis(),
    val debug: String? = null
)

/** Kompakt, hallucination-sikker payload til den lokale LLM. */
data class CoachPayload(
    val exercise: String,
    val targetBpm: Int,
    val achievedBpm: Int,
    val accuracyPct: Double,
    val avgTimingMs: Double,
    val timingBias: String,
    val weakTransitions: List<WeakTransition>,
    val pitchNote: String
)

// ---------- Amp & Tone ----------

/** Én forstærker-knap med værdi 0..10. */
data class AmpKnobSetting(
    val label: String,
    val value: Float
)

/** Standard forstærker-knapper på en typisk guitar-amp. */
fun defaultAmpKnobs(): List<AmpKnobSetting> = listOf(
    AmpKnobSetting("Gain", 5f),
    AmpKnobSetting("Bass", 5f),
    AmpKnobSetting("Mid", 5f),
    AmpKnobSetting("Treble", 6f),
    AmpKnobSetting("Presence", 5f),
    AmpKnobSetting("Reverb", 3f),
    AmpKnobSetting("Master", 6f)
)

/** JSON-encoding af amp-knapper: [{"label":"Gain","value":7.5}] — bruges til DB-lagring. */
fun encodeAmpKnobsJson(knobs: List<AmpKnobSetting>): String {
    val arr = JSONArray()
    for (knob in knobs) {
        arr.put(JSONObject().put("label", knob.label).put("value", knob.value.toDouble()))
    }
    return arr.toString()
}

/**
 * Dekodér amp-knapper fra JSON (fx DB-kolonne amp_knobs_json).
 * Ugyldige entries droppes, værdier clampes til 0..10; ugyldig JSON giver tom liste.
 */
fun decodeAmpKnobsJson(json: String): List<AmpKnobSetting> = runCatching {
    val arr = JSONArray(json)
    (0 until arr.length()).map { i ->
        val obj = arr.getJSONObject(i)
        AmpKnobSetting(
            label = obj.optString("label").trim(),
            value = obj.optDouble("value", 5.0).toFloat().coerceIn(0f, 10f)
        )
    }.filter { it.label.isNotBlank() }
}.getOrDefault(emptyList())

/** Én pedal i brugerens kæde. knobs = pedalens drejeknapper (navne). */
data class PedalItem(
    val id: Long = 0,
    val name: String,
    val type: String = "",
    val knobs: List<String> = emptyList(),
    val sortOrder: Int = 0
)

/** Brugerens guitar-gear: guitar, pickupper, forstærker + pedalkæde. */
data class GearProfile(
    val guitarName: String = "",
    val pickups: String = "",
    val ampName: String = "",
    val ampChannels: String = "Clean, Crunch, Lead",
    val ampKnobs: List<AmpKnobSetting> = defaultAmpKnobs(),
    val pedals: List<PedalItem> = emptyList()
) {
    /** Kanaler som liste (trimmet, uden tomme entries). */
    val channels: List<String>
        get() = ampChannels.split(",").map { it.trim() }.filter { it.isNotEmpty() }
}

/** Én pedal-indstilling i et preset. settings = fri tekst med knap-positioner. */
data class PedalSetting(
    val pedalName: String,
    val enabled: Boolean,
    val settings: String = ""
)

/** Gemt tone-preset (AI-genereret eller offline-fallback). */
data class TonePreset(
    val id: Long = 0,
    val title: String,
    val songName: String = "",
    val artist: String = "",
    val notes: String = "",
    val guitarPickup: String = "",
    val ampChannel: String = "Clean",
    val ampKnobs: List<AmpKnobSetting> = emptyList(),
    val pedalSettings: List<PedalSetting> = emptyList(),
    val vibe: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
