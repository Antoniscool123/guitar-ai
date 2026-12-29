package com.aiguitarcoach.domain

import com.aiguitarcoach.data.NoteEvent
import com.aiguitarcoach.data.PracticeSession
import com.aiguitarcoach.data.TimingBias
import com.aiguitarcoach.data.Tuning
import com.aiguitarcoach.data.WeakTransition
import kotlin.math.abs

/** En detekteret note fra audio-motoren (monotonisk klokke i ms). */
data class DetectedNote(
    val midi: Int,
    val timeMs: Long,
    val confidence: Double // 0..1
)

/** Resultat af at evaluere en øvelse mod detekterede noter ved et givet BPM. */
data class SessionEvaluation(
    val accuracyPct: Double,
    val avgTimingMs: Double,
    val timingBias: TimingBias,
    val weakTransitions: List<WeakTransition>,
    val lastPitchLabel: String?,
    val lastConfidencePct: Int,
    val hitCount: Int,
    val expectedCount: Int
)

/**
 * Ren, enhedstestbar sammenligningslogik mellem forventede NoteEvents
 * (fra øvelsen) og noter detekteret i realtid.
 */
object PracticeSessionEngine {

    /** Forventet spilletidspunkt (ms) for et event ved et BPM-tempo. */
    fun expectedTimeMs(beat: Float, bpm: Int): Long =
        (beat * 60_000.0 / bpm).toLong()

    fun evaluate(
        notes: List<NoteEvent>,
        detected: List<DetectedNote>,
        bpm: Int,
        tuning: Tuning,
        sessionStartMs: Long = 0L,
        windowMs: Long = 220L
    ): SessionEvaluation {
        if (notes.isEmpty()) {
            return SessionEvaluation(0.0, 0.0, TimingBias.PRECISE, emptyList(), null, 0, 0, 0)
        }
        val usedDetected = BooleanArray(detected.size)
        var hits = 0
        val timingOffsets = mutableListOf<Double>()
        val missByTransition = mutableMapOf<Pair<NoteEvent, NoteEvent>, Int>()
        val expectedMidis = notes.map { PitchMath.midiForFret(it.string, it.fret, tuning) }

        // Svage overgange: par af på hinanden følgende events der misses.
        val transitions = notes.zipWithNext()

        notes.forEachIndexed { index, note ->
            val targetMidi = expectedMidis[index]
            val targetTime = sessionStartMs + expectedTimeMs(note.beat, bpm)
            var bestIndex = -1
            var bestDelta = Long.MAX_VALUE
            detected.forEachIndexed { di, det ->
                if (usedDetected[di]) return@forEachIndexed
                if (det.midi != targetMidi) return@forEachIndexed
                val delta = abs(det.timeMs - targetTime)
                if (delta <= windowMs && delta < bestDelta) {
                    bestDelta = delta
                    bestIndex = di
                }
            }
            if (bestIndex >= 0) {
                usedDetected[bestIndex] = true
                hits++
                timingOffsets.add((detected[bestIndex].timeMs - targetTime).toDouble())
            } else if (index > 0) {
                val pair = notes[index - 1] to note
                if (pair in transitions) {
                    missByTransition[pair] = (missByTransition[pair] ?: 0) + 1
                }
            }
        }

        val accuracy = hits * 100.0 / notes.size
        val avgTiming = if (timingOffsets.isEmpty()) 0.0 else timingOffsets.average()
        val bias = when {
            avgTiming < -25.0 -> TimingBias.EARLY
            avgTiming > 25.0 -> TimingBias.LATE
            else -> TimingBias.PRECISE
        }
        val weak = missByTransition.entries
            .sortedByDescending { it.value }
            .take(3)
            .map { (pair, misses) ->
                WeakTransition(
                    fromFret = pair.first.fret,
                    toFret = pair.second.fret,
                    fromString = pair.first.string,
                    toString = pair.second.string,
                    misses = misses
                )
            }
        val last = detected.lastOrNull()
        return SessionEvaluation(
            accuracyPct = accuracy,
            avgTimingMs = avgTiming,
            timingBias = bias,
            weakTransitions = weak,
            lastPitchLabel = last?.let { PitchMath.noteName(it.midi) },
            lastConfidencePct = ((last?.confidence ?: 0.0) * 100).toInt().coerceIn(0, 100),
            hitCount = hits,
            expectedCount = notes.size
        )
    }

    fun toSession(
        exerciseId: String,
        exerciseTitle: String,
        targetBpm: Int,
        achievedBpm: Int,
        evaluation: SessionEvaluation,
        isNewRecord: Boolean
    ): PracticeSession = PracticeSession(
        exerciseId = exerciseId,
        exerciseTitle = exerciseTitle,
        targetBpm = targetBpm,
        achievedBpm = achievedBpm,
        accuracyPct = evaluation.accuracyPct,
        avgTimingMs = evaluation.avgTimingMs,
        timingBias = evaluation.timingBias,
        weakTransitions = evaluation.weakTransitions,
        pitchNote = evaluation.lastPitchLabel ?: "—",
        isNewRecord = isNewRecord
    )
}
