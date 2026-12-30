package com.localvault.ui

import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

// Most of the travel of the following cards happens near the collapsed
// position. Reversing near the top only exposes a sliver of the next card.
private fun deckDisplacement(share: Float, available: Float): Float {
    if (share <= 0f || available <= 0f) return 0f
    val rest = 1f - (share / available).coerceIn(0f, 1f)
    val squared = rest * rest
    return available * (1f - squared * squared)
}

// Use the same envelope in either direction. A reversal must not switch
// between two sets of text, even for a single frame.
private fun fadeBetween(value: Float, start: Float, end: Float): Float {
    val t = ((value - start) / (end - start)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private data class Plane(
    val index: Int, val y: Dp, val height: Dp,
    val opacity: Float, val scale: Float, val info: Float,
) {
    fun modifier(x: Dp, width: Dp) = Modifier.offset(x, y).width(width)
        .height(height).clearAndSetSemantics { }.graphicsLayer {
            alpha = opacity
            scaleX = scale
            scaleY = scale
        }
}

@Composable
internal fun WalletOverlay(
    cards: List<WalletCard>,
    active: WalletCard,
    documents: Boolean,
    tiled: Boolean,
    reduced: Boolean,
    origin: Offset,
    deckWidth: Dp,
    faceHeight: Dp,
    step: Dp,
    homeInset: Dp,
    logo: @Composable (WalletCard, Modifier) -> Unit,
    details: @Composable (WalletCard) -> Unit,
    choose: (String) -> Unit,
    dismiss: () -> Unit,
    edit: () -> Unit,
) {
    val ids = cards.map { it.id }
    val index = ids.indexOf(active.id).coerceAtLeast(0)
    val scope = rememberCoroutineScope()
    val flight = remember { WalletFlight(active.id, reduced) }
    val closeAction by rememberUpdatedState(dismiss)
    val onChoose by rememberUpdatedState(choose)
    var redirect by remember { mutableIntStateOf(0) }
    // A tap on a travelling neighbour creates a fresh pager at the chosen id.
    // Ordinary horizontal swipes keep their current pager and fling velocity.
    val pager = key(ids, redirect) {
        val destination = ids.indexOf(flight.target ?: active.id).takeIf { it >= 0 } ?: index
        rememberPagerState(initialPage = destination) { cards.size }
    }
    val close: () -> Unit = { flight.retarget(null) }
    // Inherit FLAG_SECURE from the host activity. Do not use an independent unsecured window.
    CaptureDialog(onDismissRequest = close, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        securePolicy = SecureFlagPolicy.Inherit, dismissOnClickOutside = false,
    )) {
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window?.setWindowAnimations(0)
            onDispose { }
        }
        val palette = MaterialTheme.colorScheme
        val density = LocalDensity.current
        val pageDirection = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
        val closing = flight.target == null
        val total = flight.total
        val normalization = total.coerceAtLeast(1f)
        val ratio = if (flight.settled) 1f else flight[active.id] / normalization
        val fraction = total.coerceIn(0f, 1f)
        // Reveal the list only in the final part of the return flight, after
        // all detail ink has faded away. Card position and velocity stay live.
        val background = fadeBetween(fraction, 0f, .135f)
        val fields = fadeBetween(ratio, .135f, .68f)
        // Keep the detail content mounted through interruptions. Its focus
        // arrives after the card and reverses continuously with the gesture.
        val softness = ((1f - ratio) / .68f).coerceIn(0f, 1f)
        val blurRadius = if (!reduced && Build.VERSION.SDK_INT >= 31)
            with(density) { (4.5.dp.toPx() * softness).roundToInt() } else 0
        val detailBlur = remember(blurRadius) {
            if (blurRadius == 0) null
            else BlurEffect(blurRadius.toFloat(), blurRadius.toFloat(), TileMode.Decal)
        }
        val safe = WindowInsets.safeDrawing.asPaddingValues()
        val top = safe.calculateTopPadding()
        val bottom = safe.calculateBottomPadding()
        var windowOrigin by remember { mutableStateOf(Offset.Zero) }
        var positioned by remember { mutableStateOf(false) }
        LaunchedEffect(positioned, flight.target, flight.holding, flight.pulling, flight.settled, reduced) {
            if (positioned) flight.run(reduced) { closeAction() }
        }
        LaunchedEffect(pager, pager.settledPage, ids, flight.settled, pager.isScrollInProgress, active.id) {
            if (flight.target == active.id && ids.getOrNull(index) == active.id &&
                flight.settled && !pager.isScrollInProgress && pager.settledPage != index) {
                ids.getOrNull(pager.settledPage)?.let {
                    flight.page(it)
                    onChoose(it)
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned {
            windowOrigin = it.positionInWindow()
            positioned = true
        }.background(palette.background.copy(alpha = background))) {
            val short = maxHeight - top - bottom < 450.dp
            val bar = if (short) 50.dp else 60.dp
            val landing = top + bar
            // A partly scrolled deck lives underneath the frosted header.
            // Keep the same boundary until the detail backdrop takes over.
            val homeEdge = homeInset - with(density) { windowOrigin.y.toDp() }
            val edge = homeEdge + (landing - 9.dp - homeEdge) * background
            val clippedDeck = Modifier.fillMaxSize().drawWithContent {
                clipRect(top = edge.toPx().coerceAtLeast(0f)) { this@drawWithContent.drawContent() }
            }
            val margin = ((maxWidth - deckWidth) / 2).coerceAtLeast(0.dp)
            val expanded = if (short || documents) faceHeight else
                (deckWidth * .59f).coerceAtMost(maxHeight * .35f).coerceAtLeast(faceHeight)
            val delta = origin - windowOrigin
            val deckY = with(density) { delta.y.toDp() }
            val startY = deckY + step * index
            val travel = with(density) { (startY - landing).coerceAtLeast(260.dp).toPx() }
            val horizontal = with(density) { delta.x.toDp() }
            val x = horizontal + (margin - horizontal) * fraction
            val moving = !flight.settled
            // A tiny residual bounce must not delay tapping details or paging.
            val ready = !closing && !flight.pulling && !flight.holding && (flight.settled || ratio >= .99f)
            val aligned = detailReady(index, pager.currentPage, pager.settledPage, pager.isScrollInProgress)
            val interactive = ready && aligned
            val pages by remember(pager, reduced, ids) {
                derivedStateOf {
                    detailPages(pager.currentPage, pager.currentPageOffsetFraction, ids.lastIndex,
                        reduced || !pager.isScrollInProgress)
                }
            }
            fun distance(page: Int): Float = detailDistance(page, pager.currentPage,
                if (reduced || !pager.isScrollInProgress) 0f else pager.currentPageOffsetFraction)
            val extrasScroll = key(active.id) { rememberScrollState() }
            val scrollShift = with(density) {
                if (short && extrasScroll.value > 0) extrasScroll.value.toDp() * detailWeight(distance(index)) else 0.dp
            }
            val weights = if (moving) ids.indices.filter { flight[ids[it]] > 0f } else listOf(index)
            fun plane(i: Int): Plane {
                val from = deckY + step * i
                val focus = if (flight.settled && i == index) 1f else flight[ids[i]] / normalization
                var above = 0f
                var below = 0f
                var cascade = 0f
                for (other in weights) {
                    val share = flight[ids[other]] / normalization
                    if (i < other) above += share
                    if (i > other) {
                        val depth = i - other - 1
                        below += share
                        cascade += depth * share
                    }
                }
                val depth = if (below > 0f) cascade / below else 0f
                below = deckDisplacement(below, 1f - above - focus)
                val upper = if (tiled) -faceHeight else landing - 8.dp
                val lower = maxHeight + 18.dp + 22.dp * depth
                // Only the selected face gets the small spring overshoot.
                val bounce = (flight[ids[i]] - 1f).coerceAtLeast(0f)
                val pos = from + (landing - from - scrollShift) * (focus + bounce) +
                    (upper - from) * above + (lower - from) * below
                val alpha = (1.6f - 1.9f * above).coerceIn(0f, 1f)
                val info = if (tiled || i == ids.lastIndex) 1f else (focus * 2.5f).coerceAtMost(1f)
                return Plane(i, pos, faceHeight + (expanded - faceHeight) * focus.coerceAtMost(1f),
                    alpha, 1f - .055f * above, info)
            }
            val front = plane(index)
            val others = if (moving && positioned) buildList {
                for (i in ids.indices) {
                    if (i == index) continue
                    val from = deckY + step * i
                    if (i !in weights && (from + faceHeight < 0.dp || from > maxHeight)) continue
                    val p = plane(i)
                    if (p.opacity > 0f && p.y + p.height >= 0.dp && p.y <= maxHeight) add(p)
                }
            } else emptyList<Plane>()
            if (moving && positioned) Box(clippedDeck) {
                // Mask the real deck even if the lazy item is taller than the window.
                val maskTop = deckY.coerceAtLeast(0.dp)
                val maskBottom = (deckY + faceHeight + step * ids.lastIndex).coerceAtMost(this@BoxWithConstraints.maxHeight)
                Spacer(Modifier.offset(x = horizontal, y = maskTop).width(deckWidth)
                    .height((maskBottom - maskTop).coerceAtLeast(0.dp)).background(palette.background))
                for (p in others) if (p.index < index) {
                    WalletFace(cards[p.index], documents, p.modifier(x, deckWidth), logo, infoAlpha = { p.info })
                }
            }
            // Transparent Compose nodes remain touchable. Remove their hit targets
            // as soon as closing starts, including app linking and delete.
            if (positioned) {
            val block = if (interactive) Modifier else Modifier
                .clearAndSetSemantics { }.focusProperties { canFocus = false }
                .onPreviewKeyEvent { true }.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            Row(Modifier.then(block).offset(y = top).fillMaxWidth().height(bar).padding(horizontal = margin)
                .graphicsLayer { alpha = fields; renderEffect = detailBlur },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(onClick = close, modifier = Modifier.width(48.dp)) {
                    Canvas(Modifier.size(35.dp).background(palette.surfaceContainer, CircleShape)
                        .semantics { contentDescription = "收起卡片" }) {
                        val c = size.width / 2f
                        val d = 7.dp.toPx()
                        val mid = Offset(c, c + d * .46f)
                        drawLine(palette.primary, Offset(c - d, c - d * .44f), mid, 2.dp.toPx(), StrokeCap.Round)
                        drawLine(palette.primary, mid, Offset(c + d, c - d * .44f), 2.dp.toPx(), StrokeCap.Round)
                    }
                }
                Text(when {
                    documents -> "证件详情"
                    active.rightLabel.isNotBlank() || active.rightValue.isNotBlank() -> "订阅详情"
                    else -> "密码详情"
                }, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1)
                TextButton(onClick = { if (interactive) edit() }, modifier = Modifier.widthIn(min = 48.dp),
                    contentPadding = PaddingValues(4.dp)) { Text("编辑", fontSize = 16.sp) }
            }
            val headroom = if (short) landing else landing + expanded
            // On short landscape windows the face and fields share a scroll container.
            Column(Modifier.then(block).fillMaxSize().padding(top = headroom, bottom = bottom)
                .padding(horizontal = margin).graphicsLayer {
                    alpha = fields
                    renderEffect = detailBlur
                    translationY = (1f - ratio) * 38.dp.toPx()
                }.verticalScroll(extrasScroll, enabled = interactive).offset {
                    // Ease a scrolled record back to its top as it leaves. A
                    // cancelled drag returns to exactly the previous position.
                    IntOffset(0, (extrasScroll.value * (1f - detailWeight(distance(index)))).roundToInt())
                }) {
                if (short) Spacer(Modifier.height(expanded))
                WalletDots(ids, pager.currentPage, { detailWeight(distance(it)) }) { i ->
                    scope.launch {
                        if (reduced) pager.scrollToPage(i) else pager.animateScrollToPage(i)
                    }
                }
                // At most two live layers, driven directly by the same pager as
                // the face. No second animation to queue or finish on reversal.
                Box(Modifier.fillMaxWidth().clipToBounds()) {
                    for (i in pages) key(ids[i]) {
                        val preview = !aligned || i != index
                        Box(Modifier.fillMaxWidth().graphicsLayer {
                            val delta = if (reduced) 0f else distance(i)
                            translationX = pageDirection * delta * (size.width + 12.dp.toPx())
                            transformOrigin = TransformOrigin(.5f, 0f)
                            scaleX = 1f - .025f * (1f - detailWeight(delta))
                            scaleY = scaleX
                        }) {
                            CompositionLocalProvider(LocalWalletPreview provides preview) {
                                details(cards[i])
                            }
                        }
                    }
                }
                Spacer(Modifier.height(22.dp))
            }
            }
            // A pull belongs to the card. Horizontal swipes remain the pager's native
            // fling and keep a single composited surface through the entire transition.
            Box(clippedDeck.padding(top = if (short) landing else 0.dp)
                .then(if (short) Modifier.graphicsLayer { clip = true } else Modifier)) {
                HorizontalPager(pager, Modifier.offset(x, front.y - if (short) landing else 0.dp)
                    .width(deckWidth).height(front.height).graphicsLayer {
                        alpha = front.opacity
                        scaleX = front.scale
                        scaleY = front.scale
                    }
                    .pointerInput(travel, reduced, active.id, pager, index) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            if (flight.target == null || flight[active.id] < .99f || down.isConsumed ||
                                pager.isScrollInProgress || pager.currentPage != index) return@awaitEachGesture
                            val tracker = VelocityTracker()
                            tracker.addPosition(down.uptimeMillis, down.position)
                            var pulling = false
                            var finished = false
                            var distance = 0f
                            try {
                                while (flight.target != null) {
                                    val p = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                                    if (p.id != down.id || p.isConsumed) break
                                    val change = p.position - p.previousPosition
                                    distance += change.y
                                    tracker.addPosition(p.uptimeMillis, Offset(0f, down.position.y + distance))
                                    if (!pulling) {
                                        if (!p.pressed) break
                                        if (abs(p.position.x - down.position.x) > viewConfiguration.touchSlop) break
                                        if (distance < -viewConfiguration.touchSlop) break
                                        if (distance < viewConfiguration.touchSlop) continue
                                        if (short && extrasScroll.value > 0) break
                                        pulling = true
                                    }
                                    p.consume()
                                    val value = (1f - distance / travel).coerceIn(0f, 1f)
                                    flight.pull(active.id, if (reduced) 1f else value)
                                    if (!p.pressed) {
                                        val v = (tracker.calculateVelocity().y / travel).coerceIn(-4f, 4f)
                                        finished = true
                                        flight.release(active.id, value - .06f * v < .74f, -v)
                                        break
                                    }
                                }
                            } finally {
                                if (pulling && !finished && flight.pulling) {
                                    flight.release(active.id, false, 0f)
                                }
                            }
                        }
                    }, pageSpacing = 12.dp, key = { ids[it] },
                    userScrollEnabled = ready) { i ->
                    WalletFace(cards[i], documents, Modifier.fillMaxSize()
                        .clickable(enabled = interactive, role = Role.Button, onClickLabel = "收起卡片",
                            interactionSource = null, indication = null, onClick = close), logo,
                        infoAlpha = { if (i == index) front.info else 1f })
                }
            }
            if (others.isNotEmpty()) Box(clippedDeck) {
                for (p in others) if (p.index > index) {
                    WalletFace(cards[p.index], documents, p.modifier(x, deckWidth), logo, infoAlpha = { p.info })
                }
            }
            if (!ready && !flight.pulling) {
                // Catch a moving card in window coordinates. The pointer stays attached
                // through UP even if the card would have landed before the finger lifted.
                val hit by rememberUpdatedState<(Offset) -> String?>({ point ->
                    with(density) {
                        val px = point.x.toDp()
                        val py = point.y.toDp()
                        val inside = px >= x && px <= x + deckWidth
                        fun intersects(p: Plane) = p.opacity > .12f && py >= p.y && py <= p.y + p.height
                        when {
                            !inside -> null
                            !closing && py in top..landing && px <= margin + 48.dp -> active.id
                            py < edge -> null
                            else -> {
                                val other = others.lastOrNull { intersects(it) }
                                when {
                                    other != null && other.index > index -> ids[other.index]
                                    intersects(front) -> active.id
                                    other != null -> ids[other.index]
                                    // Keep both endpoints reachable under repeated taps.
                                    py in landing..(landing + expanded) -> active.id
                                    py in startY..(startY + if (tiled || index == ids.lastIndex) faceHeight else step) -> active.id
                                    else -> null
                                }
                            }
                        }
                    }
                })
                Spacer(Modifier.matchParentSize().pointerInput(ids, active.id) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val id = hit(down.position) ?: return@awaitEachGesture
                        down.consume()
                        flight.holding = true
                        try {
                            while (true) {
                                val p = awaitPointerEvent().changes.singleOrNull() ?: break
                                if (p.id != down.id || p.isConsumed ||
                                    (p.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                                p.consume()
                                if (!p.pressed) {
                                    when {
                                        id != active.id -> {
                                            flight.retarget(id)
                                            redirect++
                                            onChoose(id)
                                        }
                                        flight.target == null -> flight.retarget(id)
                                        else -> close()
                                    }
                                    break
                                }
                            }
                        } finally {
                            flight.holding = false
                        }
                    }
                })
            }
            DialogNoticeHost()
        }
    }
}
