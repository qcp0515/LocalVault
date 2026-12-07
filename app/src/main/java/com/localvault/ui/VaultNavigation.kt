package com.localvault.ui

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

private val destinations = listOf("密码库" to Glyph.VAULT, "生成器" to Glyph.SPARK, "设置" to Glyph.SETTINGS)

@Composable
internal fun VaultNavigation(tab: Int, select: (Int) -> Unit, backdrop: GraphicsLayer,
    sourceOrigin: () -> Offset, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val inset = 6.dp
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val selectCurrent by rememberUpdatedState(select)
    var held by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Float?>(null) }
    val target = preview ?: tab.toFloat()
    val position by animateFloatAsState(target, spring(
        dampingRatio = if (preview == null) .74f else 1f,
        stiffness = if (preview == null) 430f else 2400f), label = "lensPosition")
    val active = held || abs(position - target) > .018f
    val lift by animateFloatAsState(if (active) 1f else 0f,
        tween(if (active) 85 else 190), label = "lensLift")
    val plate = rememberGraphicsLayer()
    var plateOrigin by remember { mutableStateOf(Offset.Zero) }
    val rim = Brush.linearGradient(listOf(Color.White.copy(alpha = if (dark) .46f else .95f),
        colors.outlineVariant.copy(alpha = .48f), colors.primary.copy(alpha = .30f)))

    BoxWithConstraints(modifier
        .tabDrag(destinations.size, with(density) { inset.toPx() }, direction,
            onPress = { held = it }, onPreview = { preview = it }, onSelect = { selectCurrent(it) })) {
        val cell = (maxWidth - inset * 2) / destinations.size
        // Record just the plate and the real icon/label row. The lens is a sibling,
        // so sampling this layer cannot feed its own pixels back into the next frame.
        Box(Modifier.fillMaxWidth().onGloballyPositioned { plateOrigin = it.positionInRoot() }
            .shadow(5.dp, CircleShape, clip = false).drawWithContent {
            plate.record { this@drawWithContent.drawContent() }
            drawLayer(plate)
        }.clip(CircleShape).border(1.dp, rim, CircleShape).background(colors.surface)) {
            if (Build.VERSION.SDK_INT >= 31) NavigationBackdrop(backdrop, sourceOrigin, Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
                colors.surfaceContainerLow.copy(alpha = .81f), colors.surfaceContainerHigh.copy(alpha = .68f)))))
            Row(Modifier.fillMaxWidth().selectableGroup().padding(inset)) {
                destinations.forEachIndexed { index, (label, glyph) ->
                    val selected = index == tab
                    val ink = if (selected) colors.primary else colors.onSurface
                    Column(Modifier.weight(1f).clip(CircleShape)
                        .selectable(selected, role = Role.Tab, onClick = { selectCurrent(index) })
                        .heightIn(min = 52.dp).padding(vertical = 4.dp), verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        CompositionLocalProvider(LocalContentColor provides ink) {
                            VaultIcon(glyph, modifier = Modifier.size(20.dp))
                            Text(label, style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                        }
                    }
                }
            }
        }
        Box(Modifier.matchParentSize().padding(inset)) {
            val physicalPosition = if (direction == LayoutDirection.Ltr) position else destinations.lastIndex - position
            val left = with(density) { inset.roundToPx() + (cell.toPx() * physicalPosition).roundToInt() }
            val top = with(density) { inset.roundToPx() }
            MovingLens(plate, backdrop, { sourceOrigin() - plateOrigin }, left, top, lift, position - target, Modifier
                .offset { IntOffset((cell.toPx() * position).roundToInt(), 0) }
                .width(cell).fillMaxHeight())
        }
    }
}

@Composable
private fun MovingLens(plate: GraphicsLayer, page: GraphicsLayer, pageOffset: () -> Offset,
    left: Int, top: Int, lift: Float, lag: Float, modifier: Modifier) {
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current.density
    val effect = remember(bounds, density) {
        if (Build.VERSION.SDK_INT >= 33 && bounds != IntSize.Zero) movingLensEffect(bounds, density) else null
    }
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val highlight = Brush.linearGradient(listOf(Color.White.copy(alpha = .55f + .40f * lift),
        colors.primary.copy(alpha = .30f), Color.White.copy(alpha = .32f + .35f * lift)))
    val stretchX = 1f + lift * .27f + abs(lag).coerceAtMost(1f) * .065f
    val stretchY = 1f + lift * .50f
    val surface = colors.surface
    Box(modifier.onSizeChanged { bounds = it }.graphicsLayer {
        scaleX = stretchX
        scaleY = stretchY
    }.clip(CircleShape)) {
        Spacer(Modifier.matchParentSize().graphicsLayer { renderEffect = effect; clip = true }.drawBehind {
            drawRect(surface)
            // Map both source layers into the physically expanded footprint before refraction.
            // The plate has transparent corners. Beyond it the lens sees the live page itself.
            val zoom = if (effect == null) 1.02f + lift * .075f else 1f
            scale(zoom / stretchX, zoom / stretchY, pivot = center) {
                val offset = pageOffset()
                translate(offset.x - left, offset.y - top) { drawLayer(page) }
                translate(-left.toFloat(), -top.toFloat()) { drawLayer(plate) }
            }
        })
        Spacer(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
            Color.White.copy(alpha = (if (dark) .10f else .20f) + .06f * lift),
            colors.primary.copy(alpha = .10f), colors.primary.copy(alpha = .18f))))
            .border(1.dp, highlight, CircleShape))
    }
}

@Composable
private fun NavigationBackdrop(layer: GraphicsLayer, sourceOrigin: () -> Offset, modifier: Modifier) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current.density
    val effect = remember(size, density) {
        when {
            size == IntSize.Zero -> null
            Build.VERSION.SDK_INT >= 33 -> lensEffect(size, density)
            Build.VERSION.SDK_INT >= 31 -> blurEffect(density)
            else -> null
        }
    }
    Spacer(modifier.onGloballyPositioned { origin = it.positionInRoot() }.onSizeChanged { size = it }
        .graphicsLayer { renderEffect = effect; clip = true }.drawBehind {
            val delta = sourceOrigin() - origin
            translate(delta.x, delta.y) { drawLayer(layer) }
        })
}

@RequiresApi(31)
private fun blurEffect(density: Float) = android.graphics.RenderEffect.createBlurEffect(
    2f * density, 2f * density, android.graphics.Shader.TileMode.CLAMP).asComposeRenderEffect()

@RequiresApi(33)
private fun lensEffect(size: IntSize, density: Float): androidx.compose.ui.graphics.RenderEffect {
    val radius = size.height / 2f
    val shader = android.graphics.RuntimeShader(RoundedRectRefractionShaderString).apply {
        setFloatUniform("size", size.width.toFloat(), size.height.toFloat())
        setFloatUniform("offset", 0f, 0f)
        setFloatUniform("cornerRadii", radius, radius, radius, radius)
        setFloatUniform("refractionHeight", minOf(10f * density, radius))
        setFloatUniform("refractionAmount", -12f * density)
        setFloatUniform("depthEffect", 0f)
    }
    val refraction = android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content")
    return android.graphics.RenderEffect.createChainEffect(
        refraction,
        android.graphics.RenderEffect.createBlurEffect(density * 1.8f, density * 1.8f,
            android.graphics.Shader.TileMode.CLAMP)).asComposeRenderEffect()
}

@RequiresApi(33)
private fun movingLensEffect(size: IntSize, density: Float): androidx.compose.ui.graphics.RenderEffect {
    val shader = android.graphics.RuntimeShader(MovingCapsuleShader).apply {
        setFloatUniform("extent", size.width.toFloat(), size.height.toFloat())
        setFloatUniform("rimWidth", 8f * density)
    }
    return android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "scene").asComposeRenderEffect()
}
