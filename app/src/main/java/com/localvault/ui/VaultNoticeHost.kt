package com.localvault.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

@Composable
internal fun BoxScope.VaultNoticeHost(model: VaultContentViewModel, clearance: Dp = 20.dp) {
    val notice by model.message.collectAsStateWithLifecycle()
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(notice) {
        val message = notice ?: return@LaunchedEffect
        val duration = if (message.extended) 5000L else 1550L
        delay(accessibility?.calculateRecommendedTimeoutMillis(duration, containsIcons = message.success,
            containsText = true, containsControls = false) ?: duration)
        model.clearMessage(message)
    }
    NoticeSurface(notice, clearance)
}

// Sheets and wallet details own separate Android windows. Only the focused
// window renders and announces notices. The activity owns the single timeout.
@Composable
internal fun BoxScope.DialogNoticeHost() {
    val notice by LocalContent.current.message.collectAsStateWithLifecycle()
    val inset = WindowInsets.ime.union(WindowInsets.navigationBars).asPaddingValues()
    NoticeSurface(notice, inset.calculateBottomPadding() + 20.dp)
}

@Composable
private fun BoxScope.NoticeSurface(notice: VaultNotice?, clearance: Dp) {
    if (!LocalWindowInfo.current.isWindowFocused) return
    AnimatedContent(notice, label = "notice", contentAlignment = Alignment.BottomCenter,
        contentKey = { it?.text },
        modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp).padding(bottom = clearance),
        transitionSpec = {
            (fadeIn(tween(130)) + slideInVertically(tween(180)) { it / 3 })
                .togetherWith(fadeOut(tween(110)) + slideOutVertically(tween(130)) { it / 5 })
                .using(null)
        }) { message ->
        if (message != null) {
            val colors = MaterialTheme.colorScheme
            Surface(
                modifier = Modifier.widthIn(max = 400.dp).semantics { liveRegion = LiveRegionMode.Polite },
                shape = MaterialTheme.shapes.medium,
                color = colors.surfaceContainerLow.copy(alpha = .97f),
                border = BorderStroke(1.dp, colors.primary.copy(alpha = .18f)),
                shadowElevation = 5.dp,
            ) {
                Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (message.success) AnimatedCheck()
                    Text(message.text, style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}

@Composable
private fun AnimatedCheck() {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(260)) }
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.size(20.dp)) {
        drawCircle(colors.primary)
        val start = Offset(size.width * .25f, center.y)
        val joint = Offset(size.width * .43f, size.height * .68f)
        val end = Offset(size.width * .76f, size.height * .34f)
        val phase = progress.value
        drawLine(colors.onPrimary, start, lerp(start, joint, (phase / .35f).coerceAtMost(1f)),
            2.dp.toPx(), StrokeCap.Round)
        if (phase > .35f) drawLine(colors.onPrimary, joint, lerp(joint, end, (phase - .35f) / .65f),
            2.dp.toPx(), StrokeCap.Round)
    }
}
