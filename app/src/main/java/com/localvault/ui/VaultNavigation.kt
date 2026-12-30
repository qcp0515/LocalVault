package com.localvault.ui

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.ui.graphics.lerp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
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
import androidx.compose.ui.unit.sp

private val destinations = listOf("密码" to Glyph.VAULT, "证件" to Glyph.CARD,
    "订阅" to Glyph.BOX, "设置" to Glyph.SETTINGS)
internal val dockSideMargin = 18.dp
internal val dockBottomMargin = 14.dp
private val inset = 4.dp
// Share a little of the space between adjacent labels. The first and last
// capsules still sit exactly one inset away from the rounded ends.
private val rowInset = inset + 4.dp

@Composable
internal fun VaultNavigation(tab: Int, select: (Int) -> Unit, feedback: VaultFeedback, backdrop: GraphicsLayer,
    sourceOrigin: () -> Offset, modifier: Modifier = Modifier, reduced: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val selectCurrent by rememberUpdatedState(select)
    val destination by rememberUpdatedState(tab)
    var held by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<TabPreview?>(null) }
    var confirmation by remember { mutableIntStateOf(0) }
    val confirm: (Int) -> Unit = { index ->
        confirmation++
        selectCurrent(index)
    }
    val target = preview?.position ?: tab.toFloat()
    val travel = animateFloatAsState(target, when {
        reduced -> snap()
        preview == null -> lensSnap
        else -> spring(1f, 6500f, .002f)
    }, label = "lensPosition")
    // Carry a little spring overshoot, but don't let a fast fling push the
    // lens beyond the screen or squeeze it flat against the end of the dock.
    val position by remember(travel) {
        derivedStateOf { travel.value.coerceIn(-.045f, destinations.lastIndex + .045f) }
    }
    val lift = remember { Animatable(0f) }
    val icon = remember { Animatable(1f) }
    var played by remember { mutableIntStateOf(0) }
    LaunchedEffect(held, confirmation, reduced) {
        if (reduced) {
            played = confirmation
            lift.snapTo(0f)
            icon.snapTo(1f)
            return@LaunchedEffect
        }
        val confirmed = !held && played != confirmation
        if (held) icon.snapTo(1f)
        if (confirmed) {
            // A drag back to the same tab also counts as a single confirmation.
            played = confirmation
            launch {
                // Animate the confirmed icon as the lens enters its cell.
                // Fast repeated taps cancel this wait with the old gesture.
                icon.snapTo(1f)
                snapshotFlow { abs(position - destination) }.first { it <= .42f }
                icon.snapTo(0f)
                icon.animateTo(1f, tween(480, easing = LinearEasing))
            }
        }
        if ((held || confirmed) && lift.value < 1f) {
            // A short tap completes the rise already started on DOWN. Continue at
            // speed if the finger came up midway, without another slow start.
            val remaining = 1f - lift.value.coerceAtLeast(0f)
            val ease = if (remaining > .94f) CubicBezierEasing(.34f, .04f, .50f, 1f)
                else CubicBezierEasing(.34f, .46f, .61f, 1f)
            lift.animateTo(1f, tween((lensRiseMillis * remaining).roundToInt(), easing = ease))
        }
        if (!held) {
            // A long press can finish lifting before navigation starts. Keep
            // the full lens until arrival, including jumps across three cells.
            if (confirmed) snapshotFlow { abs(position - destination) }.first { it <= .18f }
            lift.animateTo(0f, lensRelease, initialVelocity = 0f)
        }
    }
    val plate = rememberGraphicsLayer()
    var plateOrigin by remember { mutableStateOf(Offset.Zero) }
    var lightX by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(modifier
        .tabDrag(destinations.size, with(density) { rowInset.toPx() }, direction,
            onTick = feedback::tick,
            onLightPosition = { lightX = it },
            onPress = { held = it }, onPreview = { preview = it }, onSelect = { confirm(it) })) {
        val cell = (maxWidth - rowInset * 2) / destinations.size
        val lensWidth = cell + (rowInset - inset) * 2
        val top = with(density) { inset.roundToPx() }
        var bounds by remember { mutableStateOf(IntSize.Zero) }
        val plateScale = 1f + 2f * top / bounds.height.coerceAtLeast(1)
        val frame = animatedLensFrame(lift.value, if (reduced) null else preview, plateScale)
        val edgeDistance = minOf(position, destinations.lastIndex - position)
        val maxScale = 1f + 2f * ((cell * edgeDistance + dockSideMargin + inset - 1.dp) / lensWidth)
        val width = minOf(frame.width, maxScale.coerceAtLeast(1f))
        val bottomRoom = with(density) { (dockBottomMargin + inset - 1.dp).toPx() }
        val shiftY = minOf(0f, bottomRoom - bounds.height * (frame.height - 1f) / 2f)
        // Both the backing behind the ink and the optical layer in front
        // follow this transform. Refraction ends before the inward dip, but
        // the tinted silhouette must remain visible throughout the rebound.
        val capsule = Modifier.offset { IntOffset((cell.toPx() * position).roundToInt(), 0) }
            .width(lensWidth).fillMaxHeight().graphicsLayer {
                scaleX = width
                scaleY = frame.height
                translationY = shiftY
            }
        // Record just the plate and the real icon/label row. The lens is a sibling,
        // so sampling this layer cannot feed its own pixels back into the next frame.
        Box(Modifier.fillMaxWidth().onGloballyPositioned { plateOrigin = it.positionInRoot() }
            .drawWithContent {
            plate.record { this@drawWithContent.drawContent() }
            drawLayer(plate)
        }) {
            GlassPlate(backdrop, { sourceOrigin() - plateOrigin }, { lightX }, { lift.value },
                destinations.size, rowInset, Modifier.matchParentSize())
            // Keep the resting capsule behind the labels, so the ink stays full contrast.
            Box(Modifier.matchParentSize().padding(inset)) {
                val tint = if (dark) Color(0xDE171719) else Color(0x1B34343A)
                Spacer(capsule.background(tint.copy(alpha = tint.alpha * (1f - .74f * frame.refraction)), CircleShape))
            }
            Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = rowInset, vertical = inset)) {
                destinations.forEachIndexed { index, (label, glyph) ->
                    val selected = index == tab
                    val proximity = (1f - abs(index - position)).coerceIn(0f, 1f)
                    val ink = lerp(colors.onSurface.copy(alpha = .94f), colors.primary, proximity)
                    var focused by remember { mutableStateOf(false) }
                    val focusRing = if (focused) Modifier.border(2.dp, colors.primary, CircleShape) else Modifier
                    // The lens supplies press feedback. A separate ripple would stay behind during a drag.
                    Column(Modifier.weight(1f).then(focusRing).onFocusChanged { focused = it.isFocused }
                        .selectable(selected, role = Role.Tab, interactionSource = null, indication = null,
                            onClick = { feedback.tick(); confirm(index) })
                        .heightIn(min = 52.dp).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        CompositionLocalProvider(LocalContentColor provides ink) {
                            TabGlyph(glyph) { if (selected && !held) icon.value else 1f }
                            Text(label, style = MaterialTheme.typography.labelMedium,
                                fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1,
                                fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
        val dockWidth = constraints.maxWidth
        Box(Modifier.matchParentSize().padding(inset)) {
            val physicalPosition = if (direction == LayoutDirection.Ltr) position else destinations.lastIndex - position
            val left = with(density) { inset.roundToPx() + (cell.toPx() * physicalPosition).roundToInt() }
            MovingLens(plate, backdrop, { sourceOrigin() - plateOrigin }, left, top, dockWidth,
                bounds, frame, width, shiftY, capsule.onSizeChanged { bounds = it })
        }
    }
}

@Composable
private fun MovingLens(plate: GraphicsLayer, page: GraphicsLayer, pageOffset: () -> Offset,
    left: Int, top: Int, dockWidth: Int, bounds: IntSize, frame: LensFrame, width: Float, shiftY: Float, modifier: Modifier) {
    val density = LocalDensity.current
    val dockHeight = bounds.height + 2 * top
    val lens = remember(bounds, dockWidth, dockHeight, density) {
        if (Build.VERSION.SDK_INT >= 33 && bounds != IntSize.Zero)
            movingLensFilter(bounds, density.density, dockWidth, dockHeight) else null
    }
    val lift = frame.refraction
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val highlight = Brush.linearGradient(listOf(Color.White.copy(alpha = .42f * lift),
        Color.White.copy(alpha = .04f * lift), Color.White.copy(alpha = .23f * lift)))
    Box(modifier.clip(CircleShape)) {
        // At rest the tinted backing alone is visible beneath the original row.
        if (lift > 0f) {
            val effect = remember(lens, lift, left, top, shiftY, width, frame.height) {
                lens?.invoke(lift, left.toFloat(), top + shiftY, width, frame.height)
            }
            val dockClip = remember(dockWidth, dockHeight, effect == null) {
                if (effect != null) null else Path().apply {
                    addRoundRect(RoundRect(0f, 0f, dockWidth.toFloat(), dockHeight.toFloat(),
                        dockHeight * .5f, dockHeight * .5f))
                }
            }
            Spacer(Modifier.matchParentSize().graphicsLayer { renderEffect = effect; clip = true }.drawBehind {
                drawRect(colors.surface)
                // Undo the shell's non-uniform scale and shift before sampling both live layers.
                scale(1f / width, 1f / frame.height, pivot = center) {
                    val offset = pageOffset()
                    val zoom = if (effect == null) 1f + lift * .075f else 1f
                    scale(zoom, pivot = center) {
                        translate(offset.x - left, offset.y - top - shiftY) { drawLayer(page) }
                    }
                    translate(-left.toFloat(), -top - shiftY) {
                        if (dockClip == null) drawLayer(plate) else clipPath(dockClip) {
                            scale(zoom, pivot = center + Offset(left.toFloat(), top + shiftY)) { drawLayer(plate) }
                        }
                    }
                }
            })
        }
        if (lift > 0f) Spacer(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
            Color.White.copy(alpha = (if (dark) .15f else .22f) * lift),
            Color.Gray.copy(alpha = .07f * lift), Color.White.copy(alpha = .12f * lift))))
            .border(.8.dp, highlight, CircleShape))
    }
}

@RequiresApi(33)
private fun movingLensFilter(size: IntSize, density: Float, dockWidth: Int, dockHeight: Int):
    (Float, Float, Float, Float, Float) -> RenderEffect {
    val shader = android.graphics.RuntimeShader(MovingCapsuleShader).apply {
        setFloatUniform("extent", size.width.toFloat(), size.height.toFloat())
        setFloatUniform("rimWidth", 8f * density)
        setFloatUniform("dockExtent", dockWidth.toFloat(), dockHeight.toFloat())
    }
    return { strength, x, y, scaleX, scaleY ->
        shader.setFloatUniform("lensTransform", x, y, scaleX, scaleY)
        shader.setFloatUniform("strength", strength)
        android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "scene").asComposeRenderEffect()
    }
}
