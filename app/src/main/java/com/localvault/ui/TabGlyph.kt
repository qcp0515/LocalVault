package com.localvault.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// The icon animation is separate from magnification. The lens samples these same pixels.
@Composable
internal fun TabGlyph(glyph: Glyph, progress: () -> Float) {
    val ink = LocalContentColor.current
    val outline = remember(glyph) {
        when (glyph) {
            Glyph.SETTINGS -> gearPath()
            Glyph.SPARK -> Path().apply {
                moveTo(10f, 3f)
                quadraticTo(11f, 11f, 19f, 12f)
                quadraticTo(11f, 13f, 10f, 21f)
                quadraticTo(9f, 13f, 1f, 12f)
                quadraticTo(9f, 11f, 10f, 3f)
                close()
            }
            else -> null
        }
    }
    Canvas(Modifier.size(22.dp)) {
        val t = progress()
        val wave = sin(PI * t).toFloat()
        val stroke = Stroke(1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        scale(size.width / 24f, pivot = Offset.Zero) {
            when (glyph) {
                Glyph.VAULT -> {
                    drawRoundRect(ink, Offset(2.5f, 3.5f), Size(19f, 17f), CornerRadius(4f), style = stroke)
                    drawLine(ink, Offset(2.5f, 10f), Offset(2.5f, 14f), 3.5f, StrokeCap.Round)
                    val hub = Offset(12.5f, 12f)
                    drawCircle(ink, 4.8f, hub, style = stroke)
                    rotate(-102f * wave * (1f - 1.4f * t), pivot = hub) {
                        drawLine(ink, hub - Offset(0f, 2f), hub + Offset(0f, 2f), 2f, StrokeCap.Round)
                    }
                }
                Glyph.SPARK -> {
                    val hub = Offset(10f, 12f)
                    val flash = sin(PI * (t * 1.55f).coerceAtMost(1f)).toFloat()
                    rotate(12f * flash, pivot = hub) {
                        scale(1f + .15f * flash, pivot = hub) { drawPath(checkNotNull(outline), ink, style = stroke) }
                    }
                    val star = Offset(19.5f, 4.5f)
                    val twinkle = sin(PI * ((t - .25f) / .75f).coerceIn(0f, 1f)).toFloat()
                    scale(1f + .45f * twinkle, pivot = star) {
                        rotate(90f * t, pivot = star) {
                            drawLine(ink, star - Offset(2f, 0f), star + Offset(2f, 0f), 1.8f, StrokeCap.Round)
                            drawLine(ink, star - Offset(0f, 2f), star + Offset(0f, 2f), 1.8f, StrokeCap.Round)
                        }
                    }
                }
                Glyph.SETTINGS -> {
                    val hub = Offset(12f, 12f)
                    val turn = 1f - (1f - t) * (1f - t) * cos(PI * t).toFloat()
                    rotate(90f * turn, pivot = hub) { drawPath(checkNotNull(outline), ink, style = stroke) }
                    drawCircle(ink, 3.3f, hub, style = stroke)
                }
                else -> error("Missing tab icon for $glyph")
            }
        }
    }
}

private fun gearPath() = Path().apply {
    repeat(8) { tooth ->
        fun point(degrees: Double, radius: Float): Offset {
            val angle = (tooth * 45 + degrees) * PI / 180.0
            return Offset(12f + radius * cos(angle).toFloat(), 12f + radius * sin(angle).toFloat())
        }
        val root = point(-13.0, 8f)
        if (tooth == 0) moveTo(root.x, root.y) else lineTo(root.x, root.y)
        val start = point(-8.0, 10f)
        val end = point(8.0, 10f)
        val base = point(13.0, 8f)
        lineTo(start.x, start.y)
        lineTo(end.x, end.y)
        lineTo(base.x, base.y)
    }
    close()
}
