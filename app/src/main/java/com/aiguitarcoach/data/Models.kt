package com.aiguitarcoach.data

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
