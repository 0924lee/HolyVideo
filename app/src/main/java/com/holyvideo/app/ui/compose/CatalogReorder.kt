package com.holyvideo.app.ui.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.holyvideo.app.data.CatalogEntity
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * How a resource card is drawn while another card is being reordered.
 * The list copy keeps touches. The floating copy carries the opaque plate and the lift.
 */
internal class CatalogCardFrame(
    val actionsEnabled: Boolean,
    val plate: Color? = null,
    val lift: Float = 1f,
    val rotation: Float = 0f,
    val receiveTouches: Boolean = true,
)

/**
 * Resource-card drag math.
 * [visualMids] is the layout midpoint plus the shift for [slot], which is where the
 * neighboring card is heading. The in-between animation frame is not used, so a slot
 * cannot flip back while a card is still sliding.
 */
object CatalogDragMath {
    /** 拖拽浮层的放大倍数。单侧溢出应小于页面沟槽，避免在 320dp 上横向逼出屏幕。 */
    const val LIFT = 1.03f

    fun liftSideOverflowDp(cardWidthDp: Float, lift: Float = LIFT): Float {
        if (cardWidthDp <= 0f || lift <= 1f) return 0f
        return cardWidthDp * (lift - 1f) / 2f
    }

    fun otherMids(
        ids: List<String>,
        dragged: String,
        tops: Map<String, Float>,
        heights: Map<String, Float>,
    ): List<Float> = ids.filter { it != dragged }.map { id ->
        (tops[id] ?: 0f) + (heights[id] ?: 0f) / 2f
    }

    fun visualMids(
        ids: List<String>,
        dragged: String,
        slot: Int,
        tops: Map<String, Float>,
        heights: Map<String, Float>,
    ): List<Float> {
        val shift = shifts(ids, dragged, slot, heights)
        return ids.filter { it != dragged }.map { id ->
            (tops[id] ?: 0f) + (shift[id] ?: 0f) + (heights[id] ?: 0f) / 2f
        }
    }

    fun insertIndex(center: Float, mids: List<Float>): Int {
        if (mids.isEmpty()) return 0
        val after = mids.indexOfFirst { center < it }
        return if (after < 0) mids.size else after
    }

    fun order(ids: List<String>, dragged: String, slot: Int): List<String> {
        val others = ids.filter { it != dragged }
        val index = slot.coerceIn(0, others.size)
        return others.toMutableList().apply { add(index, dragged) }
    }

    fun shifts(
        ids: List<String>,
        dragged: String,
        slot: Int,
        heights: Map<String, Float>,
    ): Map<String, Float> {
        if (dragged !in ids) return emptyMap()
        val visual = order(ids, dragged, slot)
        val result = HashMap<String, Float>(ids.size)
        for (id in ids) {
            result[id] = prefix(visual, id, heights) - prefix(ids, id, heights)
        }
        return result
    }

    private fun prefix(order: List<String>, id: String, heights: Map<String, Float>): Float {
        var sum = 0f
        for (item in order) {
            if (item == id) break
            sum += heights[item] ?: 0f
        }
        return sum
    }
}

private class DragBridge {
    var onEvent: (Float, Float?, Boolean, Boolean) -> Boolean = { _, _, _, _ -> false }
}

private class DragLive {
    var windowY = 0f
    var grabY = 0f
    var viewportTop = 0f
    var viewportBottom = 0f
    var bottomGuard = 0f
}

@Composable
internal fun CatalogReorderColumn(
    catalogs: List<CatalogEntity>,
    draggingId: String?,
    enabled: Boolean,
    motionScale: Float,
    scroll: ScrollState,
    viewportTop: Float,
    viewportBottom: Float,
    bottomGuard: Float,
    onBegin: (String) -> Boolean,
    onCommit: (List<String>) -> Unit,
    onCancel: () -> Unit,
    card: @Composable (CatalogEntity, Modifier, CatalogCardFrame) -> Unit,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val live = remember { DragLive() }
    val tops = remember { HashMap<String, Float>() }
    val heights = remember { HashMap<String, Float>() }
    val windows = remember { HashMap<String, Float>() }
    var translation by remember { mutableFloatStateOf(0f) }
    var nudge by remember { mutableFloatStateOf(0f) }
    var held by remember { mutableStateOf<String?>(null) }
    var fingerDown by remember { mutableStateOf(false) }
    var settling by remember { mutableStateOf(false) }
    var wiggle by remember { mutableFloatStateOf(0f) }
    var slot by remember { mutableIntStateOf(0) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    val beginNow by rememberUpdatedState(onBegin)
    val commitNow by rememberUpdatedState(onCommit)
    val cancelNow by rememberUpdatedState(onCancel)
    val draggingNow by rememberUpdatedState(draggingId)
    val settlingNow by rememberUpdatedState(settling)
    val motionNow by rememberUpdatedState(motionScale)
    val plate = CatalogWashTone.card(catalogWashDark())
    SideEffect {
        live.viewportTop = viewportTop
        live.viewportBottom = viewportBottom
        live.bottomGuard = bottomGuard
        val id = draggingId
        if (id != null) live.windowY = (windows[id] ?: 0f) + translation + live.grabY
    }
    LaunchedEffect(enabled) {
        if (!enabled && draggingNow != null) cancelNow()
    }
    LaunchedEffect(draggingId) {
        if (draggingId == null) {
            settleJob?.cancel()
            settleJob = null
            translation = 0f
            settling = false
            fingerDown = false
            held = null
            wiggle = 0f
        } else if (motionNow > 0f) {
            val anim = Animatable(-2.2f)
            wiggle = anim.value
            anim.animateTo(2.2f, tween(110)) { wiggle = value }
            anim.animateTo(0f, tween(110)) { wiggle = value }
        }
    }
    LaunchedEffect(draggingId, settling, scroll) {
        if (draggingId == null || settling) return@LaunchedEffect
        val edge = with(density) { 56.dp.toPx() }
        val slow = with(density) { 8.dp.toPx() }
        val fast = with(density) { 12.dp.toPx() }
        while (isActive) {
            val y = live.windowY
            val top = live.viewportTop
            val bottom = live.viewportBottom - live.bottomGuard
            val step = when {
                bottom <= top + edge * 2f -> 0f
                y < top + edge -> {
                    val t = ((top + edge - y) / edge).coerceIn(0f, 1f)
                    -(slow + fast * t)
                }
                y > bottom - edge -> {
                    val t = ((y - (bottom - edge)) / edge).coerceIn(0f, 1f)
                    slow + fast * t
                }
                else -> 0f
            }
            if (step != 0f) {
                val consumed = scroll.scrollBy(step)
                if (consumed != 0f) translation += consumed
            }
            delay(16)
        }
    }
    val ids = catalogs.map { it.id }
    val dragged = draggingId?.takeIf { it in ids }
    val shifts = if (dragged != null) {
        CatalogDragMath.shifts(ids, dragged, slot, heights)
    } else {
        emptyMap()
    }
    if (dragged != null && !settling) {
        val center = (tops[dragged] ?: 0f) + translation + (heights[dragged] ?: 0f) / 2f
        val next = CatalogDragMath.insertIndex(
            center,
            CatalogDragMath.visualMids(ids, dragged, slot, tops, heights),
        )
        SideEffect {
            if (!settling && next != slot) slot = next
        }
    }
    Box(Modifier.fillMaxWidth()) {
        Column {
            catalogs.forEach { item ->
                key(item.id) {
                    val bridge = remember(item.id) { DragBridge() }
                    val target = if (dragged != null && item.id != dragged) {
                        with(density) { (shifts[item.id] ?: 0f).toDp() }
                    } else {
                        0.dp
                    }
                    val spec = if (motionScale > 0f) tween<Dp>(220) else snap()
                    val animated by animateDpAsState(target, spec, label = "catalog-slot")
                    val nudgeY = if (item.id == held && dragged == null) nudge.roundToInt() else 0
                    val placeY = if (dragged != null && item.id != dragged) animated else 0.dp
                    SideEffect {
                        bridge.onEvent = onEvent@{ localY, delta, finished, cancelled ->
                            when {
                                finished -> {
                                    fingerDown = false
                                    val id = draggingNow
                                    if (cancelled || id == null || id != item.id) {
                                        if (id == item.id) cancelNow()
                                        held = null
                                        false
                                    } else {
                                        settling = true
                                        val order = CatalogDragMath.order(ids, id, slot)
                                        val gap = shifts[id] ?: 0f
                                        settleJob?.cancel()
                                        settleJob = scope.launch {
                                            if (motionNow > 0f && abs(translation - gap) > 0.5f) {
                                                val anim = Animatable(translation)
                                                anim.animateTo(gap, tween(220)) { translation = value }
                                            } else {
                                                translation = gap
                                            }
                                            if (isActive) commitNow(order)
                                        }
                                        true
                                    }
                                }
                                delta == null -> {
                                    if (draggingNow != null || settlingNow) return@onEvent false
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    live.grabY = localY
                                    held = item.id
                                    if (beginNow(item.id)) {
                                        slot = ids.indexOf(item.id).coerceAtLeast(0)
                                        translation = 0f
                                        fingerDown = true
                                        settling = false
                                        true
                                    } else {
                                        scope.launch {
                                            val anim = Animatable(0f)
                                            if (motionNow > 0f) {
                                                val lift = with(density) { 2.dp.toPx() }
                                                anim.animateTo(-lift, tween(90)) { nudge = value }
                                                anim.animateTo(0f, tween(140)) { nudge = value }
                                            }
                                            if (draggingNow == null) held = null
                                        }
                                        false
                                    }
                                }
                                else -> {
                                    if (draggingNow == item.id && !settlingNow) translation += delta
                                    true
                                }
                            }
                        }
                    }
                    Box(
                        Modifier
                            .onGloballyPositioned { coords ->
                                tops[item.id] = coords.positionInParent().y
                                heights[item.id] = coords.size.height.toFloat()
                                windows[item.id] = coords.positionInWindow().y
                            }
                            .offset {
                                IntOffset(0, if (placeY != 0.dp) placeY.roundToPx() else nudgeY)
                            }
                            .catalogLongDrag(enabled, bridge),
                    ) {
                        if (item.id == dragged) {
                            Spacer(Modifier.fillMaxWidth().height(with(density) { (heights[item.id] ?: 0f).toDp() }))
                        } else {
                            card(
                                item,
                                Modifier,
                                CatalogCardFrame(actionsEnabled = !fingerDown),
                            )
                        }
                    }
                }
            }
        }
        val floating = dragged?.let { id -> catalogs.firstOrNull { it.id == id } }
        if (floating != null) {
            val top = (tops[floating.id] ?: 0f) + translation
            Box(
                Modifier
                    .zIndex(1f)
                    .fillMaxWidth()
                    .offset { IntOffset(0, top.roundToInt()) }
                    .clearAndSetSemantics { },
            ) {
                card(
                    floating,
                    Modifier,
                    CatalogCardFrame(
                        actionsEnabled = false,
                        plate = plate,
                        lift = if (motionScale > 0f) CatalogDragMath.LIFT else 1f,
                        rotation = wiggle,
                        receiveTouches = false,
                    ),
                )
            }
        }
    }
}

private fun Modifier.catalogLongDrag(enabled: Boolean, bridge: DragBridge): Modifier = pointerInput(enabled) {
    if (!enabled) return@pointerInput
    val timeout = viewConfiguration.longPressTimeoutMillis
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val deadline = System.currentTimeMillis() + timeout
        var abandoned = false
        while (System.currentTimeMillis() < deadline) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == down.id }
            if (change == null || !change.pressed || event.changes.count { it.pressed } > 1) {
                abandoned = true
                break
            }
            if ((change.position - down.position).getDistance() > slop) {
                abandoned = true
                break
            }
        }
        if (abandoned) return@awaitEachGesture
        val captured = bridge.onEvent(down.position.y, null, false, false)
        if (!captured) return@awaitEachGesture
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == down.id }
            val extraFinger = event.changes.count { it.pressed } > 1
            if (change == null || !change.pressed || extraFinger) {
                event.changes.forEach { it.consume() }
                bridge.onEvent(0f, null, true, extraFinger)
                break
            }
            val delta = change.positionChange().y
            event.changes.forEach { it.consume() }
            bridge.onEvent(0f, delta, false, false)
        }
    }
}
