package com.localvault.ui

import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Record the scroll surface once. Only the strip behind the title gets
// a second, blurred draw. Text and tools never enter the sampling layer.
@Composable
internal fun FrostedPage(
    title: String,
    actions: @Composable RowScope.() -> Unit,
    body: @Composable (Dp) -> Unit,
) {
    val density = LocalDensity.current
    val top = WindowInsets.safeDrawing.only(WindowInsetsSides.Top)
    val surface = MaterialTheme.colorScheme.surface
    val night = subNight
    val source = if (Build.VERSION.SDK_INT >= 31) rememberGraphicsLayer() else null
    val effect = remember(density, source) {
        val radius = with(density) { 5.5.dp.toPx() }
        if (source == null) null else BlurEffect(radius, radius, TileMode.Clamp)
    }
    var measured by remember { mutableIntStateOf(0) }
    val inset = if (measured > 0) with(density) { measured.toDp() }
        else top.asPaddingValues().calculateTopPadding() + 59.dp
    Box(Modifier.fillMaxSize()) {
        val capture = if (source == null) Modifier else Modifier.drawWithContent {
            source.record { this@drawWithContent.drawContent() }
            drawLayer(source)
        }
        Box(Modifier.fillMaxSize().then(capture).padding(horizontal = 18.dp)) { body(inset) }
        Box(Modifier.fillMaxWidth().onSizeChanged { measured = it.height }
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }) {
            Box(Modifier.matchParentSize().graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
            }.drawWithCache {
                val tint = if (source == null) .94f else if (night) .48f else .61f
                val veil = Brush.verticalGradient(listOf(
                    surface.copy(alpha = (tint + .18f).coerceAtMost(1f)),
                    surface.copy(alpha = tint),
                    surface.copy(alpha = tint - .07f),
                ))
                val fade = Brush.verticalGradient(listOf(Color.White, Color.Transparent),
                    startY = (size.height - 11.dp.toPx()).coerceAtLeast(0f), endY = size.height)
                onDrawWithContent {
                    drawContent()
                    drawRect(veil)
                    drawRect(fade, blendMode = BlendMode.DstIn)
                }
            }) {
                if (source != null) Spacer(Modifier.matchParentSize().graphicsLayer {
                    renderEffect = effect
                    clip = true
                }.drawBehind {
                    drawRect(surface)
                    drawLayer(source)
                })
            }
            Row(Modifier.fillMaxWidth().windowInsetsPadding(top)
                .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(title, Modifier.weight(1f).semantics { heading() }, fontSize = 32.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = (-1).sp, maxLines = 1)
                actions()
            }
        }
    }
}
