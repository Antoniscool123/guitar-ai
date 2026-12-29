package com.aiguitarcoach

import com.aiguitarcoach.domain.SpeedRampController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedRampControllerTest {

    @Test
    fun startsAt60PercentOfTarget() {
        val ramp = SpeedRampController()
        ramp.reset(targetBpm = 120)
        assertEquals(72, ramp.currentBpm) // 60% af 120
    }

    @Test
    fun bumpsAfterTwoCleanRuns() {
        val ramp = SpeedRampController(requiredCleanRuns = 2)
        ramp.reset(targetBpm = 120) // starter 72
        val first = ramp.onRunComplete(accuracyPct = 90.0, targetBpm = 120)
        assertFalse(first.bpmIncreased)
        val second = ramp.onRunComplete(accuracyPct = 88.0, targetBpm = 120)
        assertTrue(second.bpmIncreased)
        assertEquals(77, second.newBpm) // +5
    }

    @Test
    fun dirtyRunResetsStreak() {
        val ramp = SpeedRampController(requiredCleanRuns = 2)
        ramp.reset(targetBpm = 120)
        ramp.onRunComplete(90.0, 120)
        val dirty = ramp.onRunComplete(70.0, 120) // under 85% tærsklen
        assertEquals(0, dirty.consecutiveCleanRuns)
        assertFalse(dirty.bpmIncreased)
    }

    @Test
    fun lowAccuracySuggestsSlower() {
        val ramp = SpeedRampController()
        ramp.reset(targetBpm = 120)
        val decision = ramp.onRunComplete(45.0, 120)
        assertTrue(decision.suggestSlower)
        assertTrue(decision.suggestLoopWeakMeasures)
    }

    @Test
    fun neverExceedsTarget() {
        val ramp = SpeedRampController(requiredCleanRuns = 1)
        ramp.reset(targetBpm = 100, savedBpm = 99)
        val decision = ramp.onRunComplete(95.0, 100)
        assertEquals(100, decision.newBpm)
    }
}
