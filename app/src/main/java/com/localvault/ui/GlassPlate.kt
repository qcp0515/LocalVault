package com.localvault.ui

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

// The dock never changes its outline. The finger moves the glint, and the
// separate lens can extend beyond the rim without resizing its sampling source.
@Composable
internal fun GlassPlate(page: GraphicsLayer, pageOffset: () -> Offset, lightX: () -> Float,
    lift: () -> Float, tabs: Int, inset: Dp, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val density = LocalDensity.current.density
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    val effect = remember(bounds, density) {
        when {
            bounds == IntSize.Zero -> null
            Build.VERSION.SDK_INT >= 33 -> plateLens(bounds, density)
            Build.VERSION.SDK_INT >= 31 -> plateBlur(density).asComposeRenderEffect()
            else -> null
        }
    }
    Box(modifier.onSizeChanged { bounds = it }.graphicsLayer {
        shadowElevation = 5.dp.toPx()
        shape = CircleShape
        clip = true
    }.background(colors.surface)) {
        if (effect != null) {
            Spacer(Modifier.matchParentSize().graphicsLayer { renderEffect = effect; clip = true }
                .drawBehind {
                    // The captured page can be transparent between cards. Supply an
                    // opaque source before separating RGB.
                    drawRect(colors.surface)
                    val delta = pageOffset()
                    translate(delta.x, delta.y) { drawLayer(page) }
                })
        }
        Spacer(Modifier.matchParentSize().drawWithCache {
            val tint = Brush.verticalGradient(listOf(
                if (dark) Color(0xAF444448) else Color(0xC7FFFFFF),
                if (dark) Color(0xA537373A) else Color(0xBDF9F9FB)))
            // Protect the ink, not the entire plate. Leave the perimeter and
            // the spaces between destinations open to the refracted page.
            val cell = (size.width - 2f * inset.toPx()) / tabs
            val shields = List(tabs) { index ->
                Brush.radialGradient(
                    0f to colors.surfaceContainerHigh.copy(alpha = .44f),
                    .45f to colors.surfaceContainerHigh.copy(alpha = .37f),
                    1f to colors.surfaceContainerHigh.copy(alpha = 0f),
                    center = Offset(inset.toPx() + cell * (index + .5f), size.height * .53f),
                    radius = minOf(cell * .46f, size.height * .69f))
            }
            val shine = Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (dark) .07f else .35f),
                .10f to Color.White.copy(alpha = if (dark) .012f else .06f),
                .38f to Color.Transparent, .84f to Color.Transparent,
                .98f to Color.Gray.copy(alpha = .03f),
                1f to Color.White.copy(alpha = .06f))
            val rim = Brush.linearGradient(
                0f to Color.White.copy(alpha = if (dark) .10f else .50f),
                .3f to Color.Transparent, .75f to Color.Transparent,
                1f to Color.White.copy(alpha = if (dark) .07f else .25f))
            val line = .7.dp.toPx()
            val edge = Stroke(line)
            val origin = Offset(line / 2f, line / 2f)
            val extent = Size(size.width - line, size.height - line)
            val radius = CornerRadius(extent.height / 2f)
            onDrawBehind {
                drawRect(tint)
                if (effect != null) {
                    scale(1f, .72f, pivot = center) {
                        shields.forEach { drawRect(it) }
                    }
                }
                drawRect(shine)
                drawRoundRect(rim, origin, extent, radius, style = edge)
                val power = lift().coerceIn(0f, 1f)
                if (power > 0f) {
                    val x = lightX().coerceIn(0f, size.width)
                    val light = Brush.radialGradient(listOf(Color.White, Color.Transparent),
                        center = Offset(x, 0f), radius = size.height * 1.58f)
                    drawRect(light, alpha = power * if (dark) .15f else .38f)
                    drawRoundRect(light, origin, extent, radius, alpha = power, style = edge)
                }
            }
        })
    }
}

@RequiresApi(31)
private fun plateBlur(density: Float, radius: Float = 2.6f) = android.graphics.RenderEffect.createBlurEffect(
    radius * density, radius * density, android.graphics.Shader.TileMode.CLAMP)

@RequiresApi(33)
private fun plateLens(size: IntSize, density: Float): RenderEffect {
    val radius = size.height / 2f
    val shader = android.graphics.RuntimeShader(RoundedRectRefractionShaderString).apply {
        setFloatUniform("size", size.width.toFloat(), size.height.toFloat())
        setFloatUniform("cornerRadii", radius, radius, radius, radius)
        // Keep displacement proportional to band width even on short docks.
        val band = minOf(18f * density, radius)
        setFloatUniform("refractionHeight", band)
        setFloatUniform("refractionAmount", -.26f * band)
        setFloatUniform("dispersion", .35f * density)
    }
    return android.graphics.RenderEffect.createChainEffect(
        android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"),
        plateBlur(density, 1.65f)).asComposeRenderEffect()
}
