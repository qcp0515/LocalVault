package com.localvault.ui

import androidx.compose.runtime.compositionLocalOf
import kotlin.math.abs

// The neighbouring layer is display-only. Never open its encrypted password
// or preview an attachment in response to a pager prefetch or a passing fling.
internal val LocalWalletPreview = compositionLocalOf { false }

internal fun detailPages(current: Int, offset: Float, last: Int, reduced: Boolean): IntRange {
    if (current !in 0..last) return IntRange.EMPTY
    return when {
        reduced || offset == 0f -> current..current
        offset > 0f -> current..minOf(current + 1, last)
        else -> maxOf(current - 1, 0)..current
    }
}

// Pager renormalizes its fractional offset at half a page. Subtract the
// integer indices first so even a long deck stays continuous on reversal.
internal fun detailDistance(page: Int, current: Int, offset: Float): Float =
    (page - current) - offset

internal fun detailWeight(distance: Float): Float {
    val t = 1f - abs(distance).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal fun detailReady(active: Int, current: Int, settled: Int, scrolling: Boolean): Boolean =
    !scrolling && active == current && current == settled
