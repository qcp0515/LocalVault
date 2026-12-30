package com.localvault.ui

import org.junit.Assert.*
import org.junit.Test

class WalletDetailMotionTest {
    @Test fun fractionalOffsetResetAtHalfwayDoesNotJoltEitherLayer() {
        for (first in listOf(0, 15, 100000)) {
            for (page in first..first + 1) {
                val before = detailDistance(page, first, .5f)
                val after = detailDistance(page, first + 1, -.5f)
                assertEquals(before, after, 0f)
                assertEquals(.5f, detailWeight(before), 0f)
            }
            assertEquals(detailPages(first, .5f, first + 2, false),
                detailPages(first + 1, -.5f, first + 2, false))
        }
    }

    @Test fun repeatedReversalsAndSkippedPagesOnlyShowTheCurrentPair() {
        val sequence = listOf(
            0 to 0f, 0 to .42f, 1 to -.25f, 0 to .42f, 1 to .22f, 2 to .38f,
            4 to -.1f, 4 to .29f, 3 to -.2f, 1 to .14f, 0 to .42f, 0 to 0f,
        )
        val layers = sequence.map { (current, fraction) -> detailPages(current, fraction, 5, false) }
        assertEquals(listOf(0..0, 0..1, 0..1, 0..1, 1..2, 2..3, 3..4, 4..5, 2..3, 1..2, 0..1, 0..0), layers)
        sequence.zip(layers).forEach { (frame, pages) ->
            val weights = pages.map { detailWeight(detailDistance(it, frame.first, frame.second)) }
            assertEquals(1f, weights.sum(), .00001f)
        }
    }

    @Test fun oldPageAndPassingPagesCannotBeEditedOrLoadSecrets() {
        assertFalse(detailReady(active = 0, current = 0, settled = 0, scrolling = true))
        assertFalse(detailReady(active = 0, current = 2, settled = 0, scrolling = true))
        assertFalse(detailReady(active = 0, current = 2, settled = 2, scrolling = false))
        assertFalse(detailReady(active = 2, current = 2, settled = 0, scrolling = false))
        assertTrue(detailReady(active = 2, current = 2, settled = 2, scrolling = false))
    }

    @Test fun edgesAndReducedMotionNeverRequestAnExtraLayer() {
        assertEquals(0..0, detailPages(0, -.4f, 0, false))
        assertEquals(0..0, detailPages(0, -.25f, 3, false))
        assertEquals(3..3, detailPages(3, .25f, 3, false))
        assertTrue(detailPages(3, .3f, 1, false).isEmpty())
        for (fraction in listOf(-.49f, 0f, .49f)) {
            assertEquals(2..2, detailPages(2, fraction, 3, true))
        }
        assertEquals(0f, detailWeight(-3f), 0f)
        assertEquals(1f, detailWeight(0f), 0f)
    }
}
