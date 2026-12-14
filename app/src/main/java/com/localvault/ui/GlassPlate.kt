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

// This layer expands inside the recorded plate. The label row, hit targets and
// moving lens all stay in the original coordinate system.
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
    // Read animation state during drawing only. Allow the small release undershoot.
    fun stretch(width: Float) = 1f + lift().coerceIn(-.18f, 1f) * 8f * density / width.coerceAtLeast(1f)
    fun rise() = 1f + lift().coerceIn(-.18f, 1f) * .025f
    Box(modifier.onSizeChanged { bounds = it }.graphicsLayer {
        scaleX = stretch(size.width)
        scaleY = rise()
        shadowElevation = 5.dp.toPx()
        shape = CircleShape
        clip = true
    }.background(colors.surface)) {
        if (effect != null) {
            Spacer(Modifier.matchParentSize().graphicsLayer { renderEffect = effect; clip = true }
                .drawBehind {
                    // The captured page can be transparent between cards. Supply an
                    // opaque source before separating RGB and undo the shell scale.
                    drawRect(colors.surface)
                    val delta = pageOffset()
                    scale(1f / stretch(size.width), 1f / rise(), pivot = center) {
                        translate(delta.x, delta.y) { drawLayer(page) }
                    }
                })
        }
        Spacer(Modifier.matchParentSize().drawWithCache {
            val tint = Brush.verticalGradient(listOf(
                colors.surfaceContainerLow.copy(alpha = if (dark) .45f else .41f),
                colors.surfaceContainerHigh.copy(alpha = if (dark) .39f else .35f)))
            // Protect the ink, not the entire plate. Leave the perimeter and
            // the spaces between destinations open to the refracted page.
            val cell = (size.width - 2f * inset.toPx()) / tabs
            val shields = List(tabs) { index ->
                Brush.radialGradient(
                    0f to colors.surface.copy(alpha = .56f),
                    .45f to colors.surface.copy(alpha = .44f),
                    1f to colors.surface.copy(alpha = 0f),
                    center = Offset(inset.toPx() + cell * (index + .5f), size.height * .53f),
                    radius = minOf(cell * .46f, size.height * .69f))
            }
            val shine = Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (dark) .16f else .68f),
                .10f to Color.White.copy(alpha = if (dark) .025f else .10f),
                .38f to Color.Transparent, .84f to Color.Transparent,
                .98f to colors.primary.copy(alpha = if (dark) .14f else .10f),
                1f to Color.White.copy(alpha = .34f))
            val rim = Brush.linearGradient(
                0f to Color.White.copy(alpha = if (dark) .68f else .98f),
                .30f to colors.primary.copy(alpha = .18f),
                .62f to Color.White.copy(alpha = if (dark) .22f else .87f),
                .85f to colors.primary.copy(alpha = .28f),
                1f to Color.White.copy(alpha = .86f))
            val line = 1.dp.toPx()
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
                    val x = center.x + (lightX().coerceIn(0f, size.width) - center.x) / stretch(size.width)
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
        setFloatUniform("refractionHeight", minOf(23f * density, radius))
        setFloatUniform("refractionAmount", -22f * density)
        setFloatUniform("dispersion", .85f * density)
    }
    return android.graphics.RenderEffect.createChainEffect(
        android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"),
        plateBlur(density, 1.65f)).asComposeRenderEffect()
}
