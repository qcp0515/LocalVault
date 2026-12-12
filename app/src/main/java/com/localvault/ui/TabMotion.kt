package com.localvault.ui

import kotlin.math.abs
import kotlin.math.exp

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
