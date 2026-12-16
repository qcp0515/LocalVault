package com.localvault.ui

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

internal data class TabPreview(val position: Float, val speed: Float)

// Track the signed velocity in tab widths per second. At a reversal the smoothed
// signal passes through zero, so there is no separate kick or braking timer.
internal class TabMotion(private var position: Float, private var time: Long) {
    private var velocity = 0f

    fun sample(next: Float, millis: Long): TabPreview {
        val elapsed = millis - time
        if (elapsed > 0L) {
            val speed = (next - position) * 1000f / elapsed
            val blend = 1f - exp(-elapsed / 38f)
            velocity = if (elapsed > 100L) 0f else velocity + (speed - velocity) * blend
            position = next
            time = millis
        }
        val t = ((abs(velocity) - 1.8f) / 4.8f).coerceIn(0f, 1f)
        return TabPreview(next, t * t * (3f - 2f * t))
    }
}

/** One tick at drag start and per destination crossed. Hysteresis filters boundary
 * jitter; the final sample uses the same nearest-tab rule as navigation. */
internal class TabTicks(private var last: Int) {
    private var started = false

    fun advance(position: Float, released: Boolean): Int {
        val initial = if (started) 0 else 1
        started = true
        if (!released && abs(position - last) < .55f) return initial
        val target = position.roundToInt()
        val count = abs(target - last)
        last = target
        return initial + count
    }
}
