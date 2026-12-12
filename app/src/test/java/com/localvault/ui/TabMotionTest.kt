package com.localvault.ui

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.VectorConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TabMotionTest {
    private val plate = 64f / 52f

    @Test fun slowDragsAndPointerJitterKeepTheHeldShape() {
        val drag = TabMotion(0f, 0)
        repeat(60) { i ->
            val step = i + 1
            val preview = drag.sample(step / 60f + if (step % 2 == 0) .003f else -.003f, step * 16L)
            assertEquals(0f, preview.speed, .001f)
        }
    }

    @Test fun fastSwipeHasTheSameResponseInBothDirectionsAndAcrossSampleRates() {
        for (direction in listOf(-1, 1)) {
            for (dt in listOf(4, 8, 16, 32)) {
                val motion = TabMotion(1f, 0)
                var intensity = 0f
                for (time in dt..128 step dt) {
                    val sample = motion.sample(1f + direction * time * .0075f, time.toLong())
                    assertTrue(sample.speed >= intensity)
                    intensity = sample.speed
                }
                assertEquals(1f, intensity, .001f)
            }
        }
    }

    @Test fun aReversalSlowsThroughZeroAndNeverAddsAReverseImpulse() {
        val motion = TabMotion(0f, 0)
        repeat(8) { motion.sample((it + 1) * .12f, (it + 1) * 16L) }
        val after = (1..8).map { motion.sample(.96f - it * .12f, 128L + it * 16L).speed }
        assertTrue(after.all { it in 0f..1f })
        assertTrue(after[0] < .3f && after[1] < .05f)
        assertTrue(after.last() > .9f)
        assertEquals(0f, motion.sample(0f, 420).speed, .001f)
    }

    @Test fun anEndpointAndDuplicateTimestampsDoNotProduceExtraMotion() {
        val motion = TabMotion(1.4f, 0)
        motion.sample(1.7f, 32)
        val last = motion.sample(2f, 64)
        assertTrue(last.speed > .95f)
        assertEquals(last.speed, motion.sample(2f, 64).speed, 0f)
        var previous = last.speed
        for (time in 80L..240L step 16) {
            val speed = motion.sample(2f, time).speed
            assertTrue(speed <= previous)
            previous = speed
        }
        assertEquals(0f, previous, .001f)
    }

    @Test fun dragHeightStaysBetweenActualPlateAndSlowDragEvenForLargeFonts() {
        for (height in listOf(52f, 64f, 80f, 104f)) {
            val frameScale = (height + 12f) / height
            val held = lensFrame(1f, 0f, 0f, frameScale)
            val fast = lensFrame(1f, 1f, 1f, frameScale)
            assertEquals(height + 12f, fast.height * height, .001f)
            assertTrue(held.height <= frameScale * 1.25f)
            assertTrue(fast.width > held.width)
            for (i in -2..12) {
                val frame = lensFrame(1f, i / 10f, i / 10f, frameScale)
                assertTrue(frame.height in frameScale..held.height)
                assertTrue(frame.width in held.width..1.5f)
            }
        }
    }

    private fun sample(spec: FiniteAnimationSpec<Float>, from: Float, to: Float, ms: Long): Float {
        val converter = Float.VectorConverter
        val spring = spec.vectorize(converter)
        return converter.convertFromVector(spring.getValueFromNanos(ms * 1_000_000L,
            converter.convertToVector(from), converter.convertToVector(to), converter.convertToVector(0f)))
    }

    @Test fun aTapMovesWhileRisingAndReachesTheTargetBeforeTheDip() {
        assertTrue(lensRiseMillis in 150..190)
        assertTrue(sample(lensSnap, 0f, 1f, 100) in .3f.. .55f)
        assertTrue(sample(lensSnap, 0f, 1f, 170) in .64f.. .81f)
        assertTrue(sample(lensSnap, 0f, 1f, 290) in .94f..1.02f)
    }

    @Test fun releaseDipsGentlyAndDoesNotReactivateRefraction() {
        fun at(ms: Long) = lensFrame(sample(lensRelease, 1f, 0f, ms), 0f, 0f, plate)
        assertTrue(at(95).height > 1.1f)
        val trough = at(225)
        assertTrue(trough.width in .90f.. .96f)
        assertTrue(trough.height in .90f.. .95f)
        assertEquals(1f, at(370).height, .01f)
        assertTrue(at(450).width > 1f)
        for (ms in 150L..800L step 4) assertEquals(0f, at(ms).refraction, 0f)
        assertEquals(LensFrame(1f, 1f, 0f), lensFrame(0f, .8f, .6f, plate))
    }
}
