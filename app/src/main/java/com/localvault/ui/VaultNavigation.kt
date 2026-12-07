package com.localvault.ui

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

private val destinations = listOf("密码库" to Glyph.VAULT, "生成器" to Glyph.SPARK, "设置" to Glyph.SETTINGS)

@Composable
internal fun VaultNavigation(tab: Int, select: (Int) -> Unit, backdrop: GraphicsLayer?,
    sourceOrigin: () -> Offset, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val rim = Brush.linearGradient(listOf(Color.White.copy(alpha = if (dark) .50f else .92f),
        colors.outlineVariant.copy(alpha = .54f), colors.primary.copy(alpha = .30f)))
    BoxWithConstraints(modifier.shadow(5.dp, CircleShape).clip(CircleShape).border(1.dp, rim, CircleShape)) {
        if (backdrop != null) NavigationBackdrop(backdrop, sourceOrigin, Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
            colors.surfaceContainerLow.copy(alpha = if (dark) .86f else .87f),
            colors.surfaceContainerHigh.copy(alpha = if (dark) .80f else .73f)))))
        val inset = 5.dp
        val cell = (maxWidth - inset * 2) / destinations.size
        val position by animateDpAsState(cell * tab, spring(dampingRatio = .83f, stiffness = 480f), label = "tabLens")
        Box(Modifier.matchParentSize().padding(inset)) {
            Box(Modifier.offset { IntOffset(position.roundToPx(), 0) }.width(cell).fillMaxHeight().clip(CircleShape)
                .background(Brush.verticalGradient(listOf(colors.primaryContainer, colors.primaryContainer.copy(alpha = .90f))))
                .border(1.dp, colors.primary.copy(alpha = .21f), CircleShape))
        }
        Row(Modifier.fillMaxWidth().selectableGroup().padding(inset)) {
            destinations.forEachIndexed { index, (label, glyph) ->
                val selected = index == tab
                val ink = if (selected) colors.onPrimaryContainer else lerp(colors.onSurface, colors.onSurfaceVariant, .22f)
                Column(Modifier.weight(1f).clip(CircleShape)
                    .selectable(selected, role = Role.Tab, onClick = { select(index) })
                    .heightIn(min = 52.dp).padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    CompositionLocalProvider(LocalContentColor provides ink) {
                        VaultIcon(glyph, modifier = Modifier.size(20.dp))
                        Text(label, style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
        }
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
    return android.graphics.RenderEffect.createChainEffect(
        android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"),
        android.graphics.RenderEffect.createBlurEffect(density * 1.8f, density * 1.8f,
            android.graphics.Shader.TileMode.CLAMP)).asComposeRenderEffect()
}
