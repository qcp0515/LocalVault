package com.localvault.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

// At normal animation scale the tap peaks at ~170 ms, dips at ~395 ms,
// then returns through the resting size at ~540 ms.
internal const val lensRiseMillis = 170
internal val lensSnap = spring<Float>(dampingRatio = .81f, stiffness = 158f, visibilityThreshold = .002f)
internal val lensRelease = spring<Float>(dampingRatio = .47f, stiffness = 250f, visibilityThreshold = .004f)

internal data class LensFrame(val width: Float, val height: Float, val refraction: Float)

internal fun lensFrame(lift: Float, stretch: Float, squeeze: Float, plateScale: Float): LensFrame {
    // The small rebound moves the rim only. It must never turn the optics back on.
    val optical = ((lift - .08f) / .92f).coerceIn(0f, 1f)
    val heldHeight = minOf(1.48f, plateScale * 1.25f)
    // While held, interpolate strictly between the plate and the slow-drag shell.
    val dragHeight = heldHeight + (plateScale - heldHeight) * squeeze.coerceIn(0f, 1f)
    return LensFrame(
        width = 1f + .27f * lift + .22f * stretch.coerceIn(0f, 1f) * optical,
        height = 1f + (dragHeight - 1f) * lift,
        refraction = optical,
    )
}

@Composable
internal fun animatedLensFrame(lift: Float, preview: TabPreview?, plateScale: Float): LensFrame {
    var speed by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(preview) {
        speed = preview?.speed ?: 0f
        // A stationary pointer stops sending samples. Relax without a reverse impulse.
        if (speed > 0f) {
            delay(72)
            speed = 0f
        }
    }
    val stretch by animateFloatAsState(speed, spring(1f, 1150f, .002f), label = "lensWidth")
    val squeeze by animateFloatAsState(speed, spring(1f, 760f, .002f), label = "lensHeight")
    return lensFrame(lift, stretch, squeeze, plateScale)
}
