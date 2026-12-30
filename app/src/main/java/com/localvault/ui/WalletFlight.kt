package com.localvault.ui

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.runtime.*
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

// Typically a single flight is in progress. If the user catches a different
// card before the deck lands, let the old and new flights share the same clock.
// This preserves the positions of the intervening cards as well as the hero.
@Stable
internal class WalletFlight(initial: String, reduced: Boolean) {
    private val positions = mutableStateMapOf(initial to if (reduced) 1f else 0f)
    private val velocities = mutableMapOf<String, Float>()
    var target by mutableStateOf<String?>(initial)
        private set
    var holding by mutableStateOf(false)
    var pulling by mutableStateOf(false)
        private set
    var settled by mutableStateOf(reduced)
        private set
    // Switching cards can overlap two springs. Normalize their shares so an
    // intervening surface cannot jump past the top or bottom of the window.
    val total get() = positions.values.sum()
    operator fun get(id: String) = positions[id] ?: 0f

    fun retarget(id: String?) {
        settled = false
        if (target != id) {
            // Retain momentum, but cap the braking distance on abrupt reversal.
            velocities.replaceAll { _, v -> v.coerceIn(-1.8f, 1.8f) }
        }
        target = id
        holding = false
        pulling = false
    }

    fun page(id: String) {
        retarget(id)
        positions.clear()
        velocities.clear()
        positions[id] = 1f
        settled = true
    }

    fun pull(id: String, amount: Float) {
        pulling = true
        settled = false
        positions[id] = amount
        velocities[id] = 0f
    }

    fun release(id: String, close: Boolean, velocity: Float) {
        retarget(if (close) null else id)
        velocities[id] = velocity
    }

    suspend fun run(reduced: Boolean, dismiss: () -> Unit) {
        if (pulling || settled) return
        val destination = target
        val braking = holding
        if (!reduced) coroutineScope {
            val ids = positions.keys.toMutableSet()
            if (destination != null) ids.add(destination)
            for (id in ids) launch {
                val start = get(id)
                val speed = velocities[id] ?: 0f
                if (braking) {
                    // Catch a moving surface without freezing it on DOWN. Only
                    // coast a short distance; UP may reverse the destination.
                    val stop = (start + speed * .022f).coerceIn(0f, 1f)
                    AnimationState(start, speed).animateTo(stop, spring(1f, 2000f, .001f)) {
                        positions[id] = value.coerceIn(0f, 1.018f)
                        velocities[id] = velocity
                    }
                    return@launch
                }
                val end = if (id == destination) 1f else 0f
                val returning = destination == null
                val stiffness = if (returning) 190f else 295f
                AnimationState(start, speed).animateTo(end,
                    spring(if (returning) .84f else .835f, stiffness, .001f)) {
                    positions[id] = value.coerceIn(0f, 1.018f)
                    velocities[id] = velocity
                    if (end == 0f && (value <= 0f || value < .001f && abs(velocity) < .05f)) {
                        positions.remove(id)
                        velocities.remove(id)
                        cancelAnimation()
                    }
                }
            }
        }
        if (braking || target != destination || pulling || holding) return
        if (destination == null) dismiss() else page(destination)
    }
}
