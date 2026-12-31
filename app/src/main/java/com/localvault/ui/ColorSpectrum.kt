package com.localvault.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.localvault.ui.theme.ContinuousCorners
import kotlin.math.roundToInt

internal data class PickerHsv(val hue: Float, val saturation: Float, val value: Float) {
    val color get() = Color.hsv(hue, saturation, value)

    // A round-trip through six-digit RGB loses precision near black, and loses
    // the hue entirely on greys. Keep the cursor until another control edits RGB.
    fun matching(rgb: Color): PickerHsv = if (rgb == color) this else from(rgb, this)

    fun onPlane(x: Float, y: Float) = copy(saturation = x.coerceIn(0f,1f), value = 1f - y.coerceIn(0f,1f))
    fun onRail(y: Float) = copy(hue = (1f - y.coerceIn(0f,1f)) * 360f)

    companion object {
        fun from(color: Color, prior: PickerHsv? = null): PickerHsv {
            val r = color.red
            val g = color.green
            val b = color.blue
            val high = maxOf(r,g,b)
            val delta = high - minOf(r,g,b)
            if (delta == 0f) return PickerHsv(prior?.hue ?: 0f,
                if (high == 0f) prior?.saturation ?: 0f else 0f, high)
            val sector = when (high) {
                r -> (g - b) / delta
                g -> (b - r) / delta + 2f
                else -> (r - g) / delta + 4f
            }
            return PickerHsv((if (sector < 0f) sector + 6f else sector) * 60f, delta / high, high)
        }
    }
}

private val rainbow = Brush.verticalGradient(listOf(Color.Red,Color.Magenta,Color.Blue,
    Color.Cyan,Color.Green,Color.Yellow,Color.Red))
private val shade = Brush.verticalGradient(listOf(Color.Transparent,Color.Black))

@Composable
internal fun Spectrum(hsv: PickerHsv, change: (PickerHsv) -> Unit) {
    val hue = remember(hsv.hue) { Color.hsv(hsv.hue,1f,1f) }
    val paint = remember(hue) { Brush.horizontalGradient(listOf(Color.White,hue)) }
    val shape = remember { ContinuousCorners(10.dp) }
    val frameColor = subDim.copy(alpha=.20f)
    val focusColor = subBlue
    var planeFocused by remember { mutableStateOf(false) }
    var hueFocused by remember { mutableStateOf(false) }
    fun Modifier.frame(focused: Boolean) =
        if (focused) border(2.dp,focusColor,shape) else border(.5.dp,frameColor,shape)
    fun adjust(dx: Float, dy: Float): Boolean {
        change(hsv.onPlane(hsv.saturation + dx, 1f - hsv.value - dy))
        return true
    }
    Row(Modifier.fillMaxWidth().height(180.dp).padding(start=16.dp,end=4.dp,top=16.dp,bottom=16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Canvas(Modifier.weight(1f).fillMaxHeight()
            .background(paint,shape).background(shade,shape).frame(planeFocused)
            .pickColor { x,y -> change(hsv.onPlane(x,y)) }
            .semantics {
                contentDescription = "饱和度和明度"
                stateDescription = "饱和度 ${(hsv.saturation * 100).roundToInt()}%，明度 ${(hsv.value * 100).roundToInt()}%"
                customActions = listOf(
                    CustomAccessibilityAction("增加饱和度") { adjust(.05f,0f) },
                    CustomAccessibilityAction("降低饱和度") { adjust(-.05f,0f) },
                    CustomAccessibilityAction("增加明度") { adjust(0f,.05f) },
                    CustomAccessibilityAction("降低明度") { adjust(0f,-.05f) },
                )
            }.onKeyEvent { event ->
                event.type == KeyEventType.KeyDown && when (event.key) {
                    Key.DirectionLeft -> adjust(-.01f,0f)
                    Key.DirectionRight -> adjust(.01f,0f)
                    Key.DirectionUp -> adjust(0f,.01f)
                    Key.DirectionDown -> adjust(0f,-.01f)
                    else -> false
                }
            }.onFocusChanged { planeFocused = it.isFocused }.focusable()) {
            marker(Offset(size.width * hsv.saturation,size.height * (1f - hsv.value)),hsv.color)
        }
        Canvas(Modifier.width(48.dp).fillMaxHeight()
            .pickColor { _,y -> change(hsv.onRail(y)) }
            .semantics {
                contentDescription = "色相"
                stateDescription = "${hsv.hue.roundToInt()} 度"
                progressBarRangeInfo = ProgressBarRangeInfo(hsv.hue,0f..360f)
                setProgress { target ->
                    change(hsv.copy(hue = target.coerceIn(0f,360f)))
                    true
                }
            }.onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val step = when (event.key) {
                    Key.DirectionUp -> 1f
                    Key.DirectionDown -> -1f
                    else -> return@onKeyEvent false
                }
                change(hsv.copy(hue = (hsv.hue + step).coerceIn(0f,360f)))
                true
            }.onFocusChanged { hueFocused = it.isFocused }.focusable().padding(horizontal=12.dp)
            .background(rainbow,shape).frame(hueFocused)) {
            marker(Offset(center.x,size.height * (1f - hsv.hue / 360f)),hue)
        }
    }
}

private fun DrawScope.marker(at: Offset, color: Color) {
    drawCircle(color,10.dp.toPx(),at)
    drawCircle(Color.Black.copy(alpha=.40f),10.dp.toPx(),at,style=Stroke(4.dp.toPx()))
    drawCircle(Color.White,10.dp.toPx(),at,style=Stroke(2.dp.toPx()))
}

// Take the drag from the first contact so vertical gestures stay on the palette
// inside the scrollable sheet. Never restart the gesture on a colour change.
@Composable
private fun Modifier.pickColor(pick: (Float,Float) -> Unit): Modifier {
    val current by rememberUpdatedState(pick)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            var pointer = down
            while (!pointer.isConsumed) {
                current(pointer.position.x / size.width.coerceAtLeast(1),pointer.position.y / size.height.coerceAtLeast(1))
                pointer.consume()
                if (!pointer.pressed) break
                pointer = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            }
        }
    }
}
