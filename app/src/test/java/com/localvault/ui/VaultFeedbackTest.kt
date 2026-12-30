package com.localvault.ui

import android.view.HapticFeedbackConstants
import org.junit.Assert.*
import org.junit.Test

class VaultFeedbackTest {
    @Test fun sweepAndReverseTickAtEachTabWithoutAnExtraRelease() {
        val ticks = TabTicks(0)
        val positions = listOf(.08f, .3f, .6f, 1f, 1.7f, 2f, 1f, 0f)
        assertEquals(listOf(1, 0, 1, 0, 1, 0, 1, 1), positions.map { ticks.advance(it, false) })
        assertEquals(0, ticks.advance(0f, true))
    }

    @Test fun singleSampleCrossingIncludesSkippedTabInBothDirections() {
        for (start in listOf(0, 2)) {
            val ticks = TabTicks(start)
            assertEquals(1, ticks.advance(start.toFloat(), false))
            assertEquals(2, ticks.advance(2f - start, false))
            assertEquals(0, ticks.advance(2f - start, true))
        }
    }

    @Test fun boundaryJitterDoesNotRepeatButReleaseMatchesDestination() {
        val ticks = TabTicks(1)
        assertEquals(1, ticks.advance(1.05f, false))
        for (x in listOf(1.49f, 1.51f, 1.48f, 1.53f)) assertEquals(0, ticks.advance(x, false))
        assertEquals(1, ticks.advance(1.51f, true))
    }

    @Test fun recentBiometricPromptSuppressesExtraConfirmation() {
        assertFalse(needsAppConfirmation(0))
        assertFalse(needsAppConfirmation(349))
        assertTrue(needsAppConfirmation(350))
    }

    @Test fun distinctResultsAndVersionSpecificTick() {
        for (sdk in 28..36) assertEquals(HapticFeedbackConstants.KEYBOARD_TAP, Cue.PIN.effect(sdk))
        for (sdk in 28..36) assertNotEquals(Cue.SUCCESS.effect(sdk), Cue.FAILURE.effect(sdk))
        assertEquals(HapticFeedbackConstants.VIRTUAL_KEY, Cue.SUCCESS.effect(28))
        assertEquals(HapticFeedbackConstants.LONG_PRESS, Cue.FAILURE.effect(29))
        assertEquals(HapticFeedbackConstants.CONFIRM, Cue.SUCCESS.effect(30))
        assertEquals(HapticFeedbackConstants.REJECT, Cue.FAILURE.effect(30))
        assertEquals(HapticFeedbackConstants.CLOCK_TICK, Cue.TAB.effect(33))
        assertEquals(HapticFeedbackConstants.SEGMENT_TICK, Cue.TAB.effect(34))
    }
}
