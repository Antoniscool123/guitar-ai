package com.aiguitarcoach.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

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
    val value: Float,
    /** Kort forklaring på hvorfor denne værdi ("Hvorfor denne indstilling?"). Tom = ingen AI-forklaring. */
    val reason: String = ""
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

/** Standard-guitar-knopper til nye profiler og ældre rækker uden kolonnen (DB v5). */
fun defaultGuitarKnobLabels(): List<String> = listOf("Volume", "Tone")

/** Fornuftig standardværdi for en guitar-knop uden AI-forslag (0..10). */
fun defaultGuitarKnobValue(label: String): Float {
    val l = label.lowercase()
    return when {
        l.contains("vol") -> 8f
        l.contains("gain") || l.contains("drive") || l.contains("preamp") -> 6f
        l.contains("tone") || l.contains("klang") -> 7f
        else -> 5f
    }
}

/** JSON-encoding af en streng-liste (fx guitar-knop-labels til DB). */
fun encodeStringListJson(items: List<String>): String = JSONArray(items).toString()

/** Dekodér streng-liste fra JSON — tolerant: ugyldig/tom JSON giver tom liste. */
fun decodeStringListJson(json: String): List<String> = runCatching {
    if (json.isBlank()) return@runCatching emptyList()
    val arr = JSONArray(json)
    (0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotEmpty() }
}.getOrDefault(emptyList())

/** JSON-encoding af amp-knapper: [{"label":"Gain","value":7.5}] — bruges til DB-lagring. */
fun encodeAmpKnobsJson(knobs: List<AmpKnobSetting>): String {
    val arr = JSONArray()
    for (knob in knobs) {
        val obj = JSONObject().put("label", knob.label).put("value", knob.value.toDouble())
        if (knob.reason.isNotBlank()) obj.put("reason", knob.reason)
        arr.put(obj)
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
            value = obj.optDouble("value", 5.0).toFloat().coerceIn(0f, 10f),
            reason = obj.optString("reason").trim()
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
    /** Guitarens egne knopper (labels, fx Volume/Tone) — kun dem indstiller AI'en på guitaren. */
    val guitarKnobs: List<String> = defaultGuitarKnobLabels(),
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
    /** Guitar-indstillinger (Volume/Tone...) — tom for ældre presets uden feltet. */
    val guitarKnobs: List<AmpKnobSetting> = emptyList(),
    val pedalSettings: List<PedalSetting> = emptyList(),
    val vibe: String = "",
    /** Sektioner i sangen (Intro/Verse/Solo...). Tom = ét samlet preset som før. */
    val sections: List<ToneSection> = emptyList(),
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * Én sang-sektion i et preset (fx Intro/Clean, Solo/Lead) med egne overrides.
 * knobOverrides indeholder kun de knapper der skal ændres i sektionen;
 * activePedals er den fuldt afstemte pedal-tilstand for sektionen.
 */
data class ToneSection(
    val label: String,
    val ampChannel: String = "",
    val knobOverrides: List<AmpKnobSetting> = emptyList(),
    /** Guitar-knop-overrides i sektionen (fx Volume op i solo) — kun egne guitar-knopper. */
    val guitarKnobOverrides: List<AmpKnobSetting> = emptyList(),
    val activePedals: List<PedalSetting> = emptyList(),
    val tip: String = ""
)

/** JSON-encoding af preset-sektioner (til DB-kolonnen sections_json). */
fun encodeToneSectionsJson(sections: List<ToneSection>): String {
    val arr = JSONArray()
    for (section in sections) {
        val knobs = JSONArray()
        for (knob in section.knobOverrides) {
            val obj = JSONObject().put("label", knob.label).put("value", knob.value.toDouble())
            if (knob.reason.isNotBlank()) obj.put("reason", knob.reason)
            knobs.put(obj)
        }
        val guitarKnobsArr = JSONArray()
        for (knob in section.guitarKnobOverrides) {
            val obj = JSONObject().put("label", knob.label).put("value", knob.value.toDouble())
            if (knob.reason.isNotBlank()) obj.put("reason", knob.reason)
            guitarKnobsArr.put(obj)
        }
        val pedals = JSONArray()
        for (pedal in section.activePedals) {
            pedals.put(
                JSONObject()
                    .put("pedalName", pedal.pedalName)
                    .put("enabled", pedal.enabled)
                    .put("settings", pedal.settings)
            )
        }
        arr.put(
            JSONObject()
                .put("label", section.label)
                .put("ampChannel", section.ampChannel)
                .put("knobOverrides", knobs)
                .put("guitarKnobOverrides", guitarKnobsArr)
                .put("activePedals", pedals)
                .put("tip", section.tip)
        )
    }
    return arr.toString()
}

/**
 * Dekodér sektioner fra JSON — tolerant mod gamle/manglende felter:
 * ugyldig eller tom JSON giver tom liste (bagudkompatibelt med presets fra før sektioner).
 */
fun decodeToneSectionsJson(json: String): List<ToneSection> = runCatching {
    if (json.isBlank()) return@runCatching emptyList()
    val arr = JSONArray(json)
    (0 until arr.length()).mapNotNull { i ->
        val obj = arr.optJSONObject(i) ?: return@mapNotNull null
        val label = obj.optString("label").trim()
        if (label.isBlank()) return@mapNotNull null
        ToneSection(
            label = label,
            ampChannel = obj.optString("ampChannel").trim(),
            knobOverrides = decodeAmpKnobsJson(obj.optJSONArray("knobOverrides")?.toString() ?: "[]"),
            guitarKnobOverrides = decodeAmpKnobsJson(obj.optJSONArray("guitarKnobOverrides")?.toString() ?: "[]"),
            activePedals = decodeSectionPedals(obj.optJSONArray("activePedals")),
            tip = obj.optString("tip").trim()
        )
    }
}.getOrDefault(emptyList())

private fun decodeSectionPedals(arr: JSONArray?): List<PedalSetting> {
    if (arr == null) return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val obj = arr.optJSONObject(i) ?: return@mapNotNull null
        val name = obj.optString("pedalName").trim()
        if (name.isBlank()) return@mapNotNull null
        PedalSetting(name, obj.optBoolean("enabled", false), obj.optString("settings"))
    }
}

/**
 * Effektivt preset for en sektion: kanal, knob-overrides og pedal-tilstande
 * flettes ind over hoved-presettet. Null-sektion → presetet uændret.
 */
fun TonePreset.withSection(section: ToneSection?): TonePreset {
    if (section == null) return this
    val mergedKnobs = if (section.knobOverrides.isEmpty()) {
        ampKnobs
    } else {
        ampKnobs.map { knob ->
            val override = section.knobOverrides.firstOrNull {
                it.label.equals(knob.label, ignoreCase = true)
            }
            if (override != null) {
                AmpKnobSetting(
                    knob.label,
                    override.value.coerceIn(0f, 10f),
                    override.reason.ifBlank { knob.reason }
                )
            } else {
                knob
            }
        }
    }
    val mergedGuitarKnobs = if (section.guitarKnobOverrides.isEmpty()) {
        guitarKnobs
    } else {
        guitarKnobs.map { knob ->
            val override = section.guitarKnobOverrides.firstOrNull {
                it.label.equals(knob.label, ignoreCase = true)
            }
            if (override != null) {
                AmpKnobSetting(
                    knob.label,
                    override.value.coerceIn(0f, 10f),
                    override.reason.ifBlank { knob.reason }
                )
            } else {
                knob
            }
        }
    }
    return copy(
        ampChannel = section.ampChannel.ifBlank { ampChannel },
        ampKnobs = mergedKnobs,
        guitarKnobs = mergedGuitarKnobs,
        pedalSettings = if (section.activePedals.isNotEmpty()) section.activePedals else pedalSettings
    )
}

// ---------- A/B-sammenligning ----------

/** Delta for én amp-knap mellem preset A og B. delta er null, hvis knappen mangler i det ene preset. */
data class KnobDelta(
    val label: String,
    val aValue: Float?,
    val bValue: Float?,
    val delta: Float?,
    val changed: Boolean
)

/** Union af knapper fra A og B (A-rækkefølge først); changed = værdierne er forskellige (inkl. manglende). */
fun knobDeltasBetween(a: TonePreset, b: TonePreset): List<KnobDelta> =
    knobDeltasForLists(a.ampKnobs, b.ampKnobs)

/** Samme delta-logik for guitar-knopper (A/B-diff på guitarens Volume/Tone...). */
fun guitarKnobDeltasBetween(a: TonePreset, b: TonePreset): List<KnobDelta> =
    knobDeltasForLists(a.guitarKnobs, b.guitarKnobs)

fun knobDeltasForLists(aKnobs: List<AmpKnobSetting>, bKnobs: List<AmpKnobSetting>): List<KnobDelta> {
    val labels = aKnobs.map { it.label } + bKnobs.map { it.label }.filter { bLabel ->
        aKnobs.none { it.label.equals(bLabel, ignoreCase = true) }
    }
    return labels.map { label ->
        val aValue = aKnobs.firstOrNull { it.label.equals(label, ignoreCase = true) }?.value
        val bValue = bKnobs.firstOrNull { it.label.equals(label, ignoreCase = true) }?.value
        KnobDelta(
            label = label,
            aValue = aValue,
            bValue = bValue,
            delta = if (aValue != null && bValue != null) bValue - aValue else null,
            changed = aValue != bValue
        )
    }
}

/** Delta for én pedal mellem preset A og B (manglende pedal = OFF). */
data class PedalDelta(
    val pedalName: String,
    val aEnabled: Boolean,
    val bEnabled: Boolean
) {
    val changed: Boolean get() = aEnabled != bEnabled
}

fun pedalDeltasBetween(a: TonePreset, b: TonePreset): List<PedalDelta> {
    fun enabledIn(preset: TonePreset, name: String): Boolean =
        preset.pedalSettings.firstOrNull { it.pedalName.equals(name, ignoreCase = true) }?.enabled ?: false

    val names = a.pedalSettings.map { it.pedalName } + b.pedalSettings.map { it.pedalName }.filter { bName ->
        a.pedalSettings.none { it.pedalName.equals(bName, ignoreCase = true) }
    }
    return names.map { name -> PedalDelta(name, enabledIn(a, name), enabledIn(b, name)) }
}

/** Formater et knob-delta med fortegn: "+2.5", "-1.5", "0". */
fun formatKnobDelta(delta: Float): String {
    fun trim(v: Float): String {
        val s = String.format(Locale.US, "%.1f", v)
        return if (s.endsWith(".0")) s.dropLast(2) else s
    }
    return when {
        delta == 0f -> "0"
        delta > 0f -> "+" + trim(delta)
        else -> trim(delta)
    }
}

/** Generisk forklaring pr. knapnavn til presets uden AI-reason (ældre presets og offline-fallback). */
fun fallbackKnobReason(label: String, value: Float, da: Boolean): String {
    val v = if (value % 1f == 0f) value.toInt().toString() else String.format(Locale.US, "%.1f", value)
    val l = label.lowercase()
    return when {
        l.contains("gain") || l.contains("drive") -> if (da) {
            "Gain $v styrer mængden af forvrængning — lavt er blødt og rent, højt er tungt og mættet."
        } else {
            "Gain $v controls the amount of distortion — low is soft and clean, high is heavy and saturated."
        }
        l.contains("bass") || l.contains("bas") -> if (da) {
            "Bas $v giver dybde og krop. For meget mudrer lyden, for lidt gør den tynd."
        } else {
            "Bass $v adds depth and body. Too much muddies the sound, too little makes it thin."
        }
        l.contains("mid") -> if (da) {
            "Mid $v former kernen i tonen — her ligger guitarsens 'ansigt' i mixet."
        } else {
            "Mid $v shapes the core of the tone — where the guitar's 'face' sits in the mix."
        }
        l.contains("treb") || l.contains("disk") -> if (da) {
            "Diskant $v giver klarhed og bid. For meget kan blive skarpt og stikkende."
        } else {
            "Treble $v adds clarity and bite. Too much can get sharp and piercing."
        }
        l.contains("pres") -> if (da) {
            "Presence $v fremhæver de øverste frekvenser — mere attack og luft i lyden."
        } else {
            "Presence $v emphasizes the top frequencies — more attack and air in the sound."
        }
        l.contains("rev") || l.contains("rum") -> if (da) {
            "Reverb $v giver rumklang og dybde — som at spille i et større lokale."
        } else {
            "Reverb $v adds space and depth — like playing in a bigger room."
        }
        l.contains("tone") || l.contains("klang") -> if (da) {
            "Tone $v skærer de lyse frekvenser fra — ned giver rund og varm lyd, op giver klarhed og bid."
        } else {
            "Tone $v rolls off the high frequencies — down is rounder and warmer, up adds clarity and bite."
        }
        l.contains("mast") -> if (da) {
            "Master $v er sluttrinets lydstyrke; den ændrer ikke klangen, bare hvor højt det spiller."
        } else {
            "Master $v is the power-amp volume; it doesn't change the tone, just how loud it plays."
        }
        l.contains("vol") -> if (da) {
            "Volume $v styrer niveauet — hvordan balancen er mod de andre indstillinger."
        } else {
            "Volume $v controls the level — how it balances against the other settings."
        }
        else -> if (da) {
            "$label står på $v — drej lidt på knappen og lyt efter, hvad der sker med tonen."
        } else {
            "$label is at $v — turn the knob a little and listen to what happens to the tone."
        }
    }
}
