package com.aiguitarcoach.domain

/** Resultat efter en gennemført runde i SpeedRampController. */
data class RampDecision(
    val newBpm: Int,
    val bpmIncreased: Boolean,
    val suggestSlower: Boolean,
    val suggestLoopWeakMeasures: Boolean,
    val consecutiveCleanRuns: Int
)

/**
 * Auto-BPM træner-logik.
 * - Starter ved startPercentage af targetBpm (default 60%).
 * - Efter [requiredCleanRuns] runder i træk med nøjagtighed >= [accuracyThresholdPct]
 *   øges BPM med [stepBpm].
 * - Under 60% nøjagtighed foreslås langsommere tempo / loop af svage takter.
 */
class SpeedRampController(
    private val startPercentage: Int = 60,
    private val stepBpm: Int = 5,
    private val requiredCleanRuns: Int = 2,
    val accuracyThresholdPct: Double = 85.0,
    private val lowAccuracyPct: Double = 60.0
) {
    var currentBpm: Int = 40
        private set
    var consecutiveCleanRuns: Int = 0
        private set

    fun reset(targetBpm: Int, savedBpm: Int? = null) {
        val startFromPct = (targetBpm * startPercentage) / 100
        currentBpm = (savedBpm?.takeIf { it > 0 } ?: startFromPct)
            .coerceIn(30, targetBpm.coerceAtLeast(31))
        consecutiveCleanRuns = 0
    }

    fun setBpm(bpm: Int, targetBpm: Int) {
        currentBpm = bpm.coerceIn(30, maxOf(31, targetBpm))
    }

    fun adjust(delta: Int, targetBpm: Int) {
        currentBpm = (currentBpm + delta).coerceIn(30, maxOf(31, targetBpm))
    }

    fun onRunComplete(accuracyPct: Double, targetBpm: Int): RampDecision {
        val clean = accuracyPct >= accuracyThresholdPct
        if (clean) {
            consecutiveCleanRuns++
        } else {
            consecutiveCleanRuns = 0
        }
        var increased = false
        if (consecutiveCleanRuns >= requiredCleanRuns && currentBpm < targetBpm) {
            currentBpm = (currentBpm + stepBpm).coerceAtMost(targetBpm)
            consecutiveCleanRuns = 0
            increased = true
        }
        return RampDecision(
            newBpm = currentBpm,
            bpmIncreased = increased,
            suggestSlower = accuracyPct < lowAccuracyPct,
            suggestLoopWeakMeasures = accuracyPct < lowAccuracyPct,
            consecutiveCleanRuns = consecutiveCleanRuns
        )
    }
}
