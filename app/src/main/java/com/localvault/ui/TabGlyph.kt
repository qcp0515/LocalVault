package com.localvault.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// The lens samples these monochrome pixels. Holes reveal the actual glass beneath.
@Composable
internal fun TabGlyph(glyph: Glyph, modifier: Modifier = Modifier.size(25.dp), progress: () -> Float) {
    val ink = LocalContentColor.current
    val shape = remember(glyph) {
        Path().apply {
            fillType = PathFillType.EvenOdd
            when (glyph) {
                Glyph.VAULT -> {
                    moveTo(1f, 17f)
                    lineTo(9.1f, 8.9f)
                    cubicTo(8.5f, 4f, 11.8f, .9f, 16.1f, .9f)
                    cubicTo(20.1f, .9f, 23.3f, 4f, 23.3f, 8f)
                    cubicTo(23.3f, 12.5f, 19.7f, 15.5f, 15.3f, 15.1f)
                    lineTo(12.1f, 18.3f)
                    lineTo(9f, 18.3f)
                    lineTo(9f, 21f)
                    lineTo(6.4f, 21f)
                    lineTo(6.4f, 23f)
                    lineTo(1f, 23f)
                    close()
                    addOval(Rect(15.4f, 4.5f, 19.5f, 8.6f))
                }
                Glyph.CARD -> {
                    addRoundRect(RoundRect(Rect(.3f, 3.1f, 23.7f, 20.9f), CornerRadius(3.2f)))
                    addOval(Rect(4.9f, 6.2f, 10.5f, 11.8f))
                    moveTo(3.1f, 17.5f)
                    cubicTo(3.1f, 11.6f, 12.3f, 11.6f, 12.3f, 17.5f)
                    close()
                    addRoundRect(RoundRect(Rect(13.8f, 8.5f, 21f, 10.4f), CornerRadius(.6f)))
                    addRoundRect(RoundRect(Rect(13.8f, 12.7f, 19.2f, 14.6f), CornerRadius(.6f)))
                }
                Glyph.SETTINGS -> {
                    repeat(8) { tooth ->
                        fun point(degrees: Double, radius: Float): Offset {
                            val angle = (tooth * 45 + degrees) * PI / 180.0
                            return Offset(12f + radius * cos(angle).toFloat(), 12f + radius * sin(angle).toFloat())
                        }
                        val root = point(-15.0, 9.1f)
                        if (tooth == 0) moveTo(root.x, root.y) else lineTo(root.x, root.y)
                        val start = point(-9.0, 11.6f)
                        val end = point(9.0, 11.6f)
                        val base = point(15.0, 9.1f)
                        lineTo(start.x, start.y)
                        lineTo(end.x, end.y)
                        lineTo(base.x, base.y)
                    }
                    close()
                    addOval(Rect(7.7f, 7.7f, 16.3f, 16.3f))
                }
                else -> Unit
            }
        }
    }
    Canvas(modifier) {
        val t = progress()
        val wave = sin(PI * t).toFloat()
        val kick = wave * (1f - 1.4f * t)
        val hub = Offset(12f, 12f)
        scale(size.width / 24f, pivot = Offset.Zero) {
            when (glyph) {
                Glyph.VAULT -> rotate(-41f * kick, pivot = Offset(16f, 8f)) { drawPath(shape, ink) }
                Glyph.CARD -> rotate(-16f * kick, hub) {
                    translate(0f, -3f * kick) { drawPath(shape, ink) }
                }
                Glyph.BOX -> {
                    drawRoundRect(ink, Offset(5f, .8f - 3.6f * kick), Size(14f, 1.7f), CornerRadius(1f))
                    drawRoundRect(ink, Offset(2.8f, 4.1f - 1.4f * kick), Size(18.4f, 1.9f), CornerRadius(1f))
                    drawRoundRect(ink, Offset(.4f, 7.7f + 1.1f * kick), Size(23.2f, 14.6f), CornerRadius(3.7f))
                }
                Glyph.SETTINGS -> {
                    val turn = 1f - (1f - t) * (1f - t) * cos(PI * t).toFloat()
                    rotate(90f * turn, pivot = hub) { drawPath(shape, ink) }
                }
                else -> error("Missing tab icon for $glyph")
            }
        }
    }
}
