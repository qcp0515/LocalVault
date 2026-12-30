package com.localvault.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign

@Composable
internal fun WalletDeck(
    cards: List<WalletCard>,
    modifier: Modifier,
    tiled: Boolean,
    documents: Boolean,
    reduced: Boolean,
    selected: String?,
    select: (String?) -> Unit,
    reorder: (List<String>) -> Unit,
    logo: @Composable (WalletCard, Modifier) -> Unit,
    details: @Composable (WalletCard) -> Unit,
    edit: (String) -> Unit,
    homeInset: Dp,
    listState: LazyListState? = null,
    feedback: VaultFeedback? = null,
) {
    if (cards.isEmpty()) return
    val ids = cards.map { it.id }
    val density = LocalDensity.current
    val active = selected?.let { id -> cards.firstOrNull { it.id == id } }
    val onSelect by rememberUpdatedState(select)
    val onReorder by rememberUpdatedState(reorder)
    val onEdit by rememberUpdatedState(edit)
    val openId by rememberUpdatedState(active?.id)
    DisposableEffect(Unit) {
        onDispose {
            // Do not reopen a stale detail if the lazy item leaves the viewport.
            if (openId != null) onSelect(null)
        }
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val drag = remember(ids, tiled) { DeckGesture(ids) }
    val view = LocalView.current
    val windowHeight = view.rootView.height
    BoxWithConstraints(modifier.onGloballyPositioned { origin = it.positionInWindow() }) {
        // A larger system font also needs a taller exposed strip, not just a larger full card.
        val extra = (density.fontScale - 1f).coerceAtLeast(0f)
        val faceHeight = when {
            documents -> (maxWidth / 1.79f).coerceAtLeast(192.dp) + 112.dp * extra
            cards.all { it.rightLabel.isEmpty() && it.rightValue.isEmpty() } -> 141.dp + 95.dp * extra
            else -> (maxWidth * .455f).coerceIn(150.dp, 177.dp) + 111.dp * extra
        }
        val compactStep = (maxWidth * .17f).coerceIn(55.dp, 65.dp) + 3.dp + 41.dp * extra
        val targetStep = if (tiled) faceHeight + 12.dp else compactStep
        val step by animateDpAsState(targetStep, if (reduced) snap() else spring(.87f, 210f), label = "card-spacing")
        val stepPx by rememberUpdatedState(with(density) { step.toPx() })
        val facePx = with(density) { faceHeight.toPx() }
        key(documents) {
            val fullHeight = faceHeight + step * cards.lastIndex
            val dragging = drag.held != null
            // The origin is the untransformed LazyColumn item. Recalculate local y after
            // every edge scroll, even when Android emits no pointer movement.
            LaunchedEffect(dragging, listState) {
                if (!dragging || listState == null) return@LaunchedEffect
                var last = withFrameNanos { it }
                val zone = with(density) { 60.dp.toPx() }
                val lower = windowHeight - with(density) { 110.dp.toPx() }
                val upper = with(density) { 90.dp.toPx() }
                while (drag.held != null) {
                    val now = withFrameNanos { it }
                    val seconds = ((now - last) / 1_000_000_000f).coerceAtMost(.035f)
                    last = now
                    if (!drag.moved) continue
                    val y = drag.windowY
                    val speed = when {
                        y < upper && origin.y < upper -> -((upper - y) / zone).coerceAtMost(1f)
                        y > lower && origin.y + stepPx * ids.lastIndex > lower - zone -> ((y - lower) / zone).coerceAtMost(1f)
                        else -> 0f
                    }
                    if (speed != 0f) listState.scrollBy(speed * seconds * density.density * 410f)
                    if (drag.place(origin.y, stepPx)) feedback?.tick()
                }
            }
            Box(Modifier.fillMaxWidth().height(fullHeight)
                .pointerInput(drag, targetStep, faceHeight) {
                    if (ids.size < 2) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val start = (down.position.y / stepPx).toInt().coerceIn(ids.indices)
                        val offset = down.position.y - stepPx * start
                        if (offset > facePx || listState?.isScrollInProgress == true) return@awaitEachGesture
                        // Before timeout we are an observer. Once a pan starts, it owns the
                        // entire pointer sequence, including any later pause.
                        val interrupted = withTimeoutOrNull(220L) {
                            while (true) {
                                val changes = awaitPointerEvent(PointerEventPass.Initial).changes
                                val p = changes.singleOrNull() ?: break
                                if (p.id != down.id || !p.pressed || p.isConsumed ||
                                    (p.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                            }
                            true
                        }
                        if (interrupted != null || listState?.isScrollInProgress == true) return@awaitEachGesture
                        drag.begin(start, offset, down.position.y + origin.y)
                        feedback?.tick()
                        var accepted = false
                        try {
                            while (true) {
                                val p = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                                if (p.id != down.id || p.isConsumed) break
                                p.consume()
                                drag.windowY = p.position.y + origin.y
                                if (abs(p.position.y - down.position.y) > 2.dp.toPx()) drag.moved = true
                                if (drag.place(origin.y, stepPx)) feedback?.tick()
                                if (!p.pressed) { accepted = true; break }
                            }
                        } finally {
                            val sequence = drag.finish(accepted)
                            if (accepted && sequence != ids) onReorder(sequence)
                        }
                    }
                }) {
                cards.forEach { card ->
                    key(card.id) {
                        val slot = drag.order.indexOf(card.id)
                        val holding = drag.held == card.id
                        val y = slotOffset(drag, slot, holding, reduced)
                        val below = !tiled && dragging && drag.order.getOrNull(slot - 1) == drag.held
                        // Each surface stays at its actual size. A moving card keeps its natural
                        // stacking order so the cards below its title continue to cover the body.
                        val priority = if (holding && tiled) cards.size.toFloat() else slot.toFloat()
                        val actions = buildList {
                            fun move(to: Int): Boolean {
                                val updated = drag.order.toMutableList().apply { add(to, removeAt(slot)) }
                                onReorder(updated)
                                return true
                            }
                            if (slot > 0) add(CustomAccessibilityAction("上移") { move(slot - 1) })
                            if (slot < ids.lastIndex) add(CustomAccessibilityAction("下移") { move(slot + 1) })
                        }
                        val opacity by animateFloatAsState(
                            if (slot == ids.lastIndex || tiled) 1f else 0f,
                            if (reduced) snap() else tween(150), label = "wallet-summary"
                        )
                        val obscured = slot != ids.lastIndex && !tiled
                        WalletFace(card, documents, Modifier.fillMaxWidth().height(faceHeight)
                            .zIndex(priority).graphicsLayer {
                                translationY = stepPx * y()
                            }
                            .semantics { customActions = actions }
                            .clickable(role = Role.Button, interactionSource = null, indication = null) {
                                if (!dragging) onSelect(card.id)
                            }, logo, infoAlpha = { if (obscured && reduced) 0f else opacity },
                            held = holding, reveal = if (below) {
                                { ((drag.position + .96f - y()) * stepPx).coerceIn(0f, stepPx * .62f) }
                            } else null)
                    }
                }
            }
        }
        if (active != null) {
            val deckWidth = maxWidth
            WalletOverlay(cards, active, documents, tiled, reduced, origin, deckWidth, faceHeight,
                step, homeInset, logo, details, choose = { onSelect(it) },
                dismiss = { onSelect(null) },
                edit = { onEdit(active.id) })
        }
    }
}

@Composable
internal fun WalletDots(ids: List<String>, index: Int, weight: (Int) -> Float, go: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().height(if (ids.size == 1) 18.dp else 36.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (ids.size > 1) {
            val count = minOf(9, ids.size)
            val first = (index - count / 2).coerceIn(0, ids.size - count)
            repeat(count) { n ->
                val i = first + n
                val active = i == index
                val tiny = !active && ((n == 0 && first > 0) || (n == count - 1 && first + count < ids.size))
                Box(Modifier.width(22.dp).fillMaxHeight().semantics {
                    contentDescription = "第 ${i + 1} 张，共 ${ids.size} 张"
                    selected = active
                }.clickable { go(i) }, contentAlignment = Alignment.Center) {
                    Spacer(Modifier.size(if (tiny) 4.dp else 7.dp).graphicsLayer {
                        alpha = .28f + .72f * weight(i)
                    }.background(MaterialTheme.colorScheme.onSurface, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun slotOffset(drag: DeckGesture, slot: Int, held: Boolean, reduced: Boolean): () -> Float {
    val location = if (held) drag.position else slot.toFloat()
    val animated = animateFloatAsState(location,
        if (held || reduced) snap() else spring(.85f, 590f, .001f), label = "wallet-slot")
    return remember(held, drag) { { if (held) drag.position else animated.value } }
}

private class DeckGesture(private val original: List<String>) {
    var order by mutableStateOf(original)
    var held by mutableStateOf<String?>(null)
    var position by mutableFloatStateOf(0f)
    var windowY = 0f
    var moved = false
    private var touchOffset = 0f
    private var slot = 0

    fun begin(index: Int, offset: Float, y: Float) {
        slot = index
        position = index.toFloat()
        touchOffset = offset
        windowY = y
        moved = false
        held = order[index]
    }

    fun place(origin: Float, step: Float): Boolean {
        if (held == null) return false
        val raw = (windowY - origin - touchOffset) / step
        val limit = raw.coerceIn(0f, order.lastIndex.toFloat())
        val overflow = raw - limit
        position = limit + sign(overflow) * .12f * (1f - exp(-abs(overflow) * 2f))
        if (abs(limit - slot) <= .60f) return false
        val sequence = order.toMutableList()
        while (abs(limit - slot) > .60f) {
            val next = slot + if (limit > slot) 1 else -1
            sequence.add(next, sequence.removeAt(slot))
            slot = next
        }
        order = sequence
        return true
    }

    fun finish(accepted: Boolean): List<String> {
        if (!accepted) order = original
        held = null
        return order
    }
}
