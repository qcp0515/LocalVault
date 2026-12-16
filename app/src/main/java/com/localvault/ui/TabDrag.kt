package com.localvault.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.math.roundToInt

/** Children own taps, keyboard clicks and accessibility. The bar owns horizontal drags. */
internal fun Modifier.tabDrag(
    count: Int,
    insetPx: Float,
    direction: LayoutDirection,
    onTick: () -> Unit,
    onLightPosition: (Float) -> Unit,
    onPress: (Boolean) -> Unit,
    onPreview: (TabPreview?) -> Unit,
    onSelect: (Int) -> Unit,
): Modifier = pointerInput(count, insetPx, direction) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val width = ((size.width - 2 * insetPx) / count).coerceAtLeast(1f)
        fun logical(x: Float): Float {
            val physical = (x - insetPx) / width - .5f
            return if (direction == LayoutDirection.Ltr) physical else count - 1f - physical
        }
        val start = logical(down.position.x)
        val anchor = start.roundToInt().coerceIn(0, count - 1)
        val motion = TabMotion(anchor.toFloat(), down.uptimeMillis)
        val ticks = TabTicks(anchor)
        var dragging = false
        // Physical x tracks the highlight, independently of RTL and the drag anchor.
        onLightPosition(down.position.x)
        onPress(true)
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                if (pointer.isConsumed || event.changes.any { it.id != down.id && it.pressed }) break
                onLightPosition(pointer.position.x)
                val delta: Offset = pointer.position - down.position
                if (!dragging) {
                    if (abs(delta.y) > viewConfiguration.touchSlop && abs(delta.y) >= abs(delta.x)) break
                    dragging = abs(delta.x) > viewConfiguration.touchSlop
                }
                if (dragging) {
                    val target = (anchor + logical(pointer.position.x) - start).coerceIn(0f, count - 1f)
                    val released = pointer.changedToUp()
                    pointer.consume()
                    onPreview(motion.sample(target, pointer.uptimeMillis))
                    if (pointer.position.y in 0f..size.height.toFloat()) {
                        repeat(ticks.advance(target, released)) { onTick() }
                        if (released) onSelect(target.roundToInt())
                    }
                }
                if (!pointer.pressed) break
            }
        } finally {
            onPreview(null)
            onPress(false)
        }
    }
}
