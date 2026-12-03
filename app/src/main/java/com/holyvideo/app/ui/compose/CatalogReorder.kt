package com.holyvideo.app.ui.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.holyvideo.app.data.CatalogEntity
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Layout math for the resource-card drag. Positions are layout positions, not the drawn offset. */
object CatalogDragMath {
    fun otherMids(
        ids: List<String>,
        dragged: String,
        tops: Map<String, Float>,
        heights: Map<String, Float>,
    ): List<Float> = ids.filter { it != dragged }.map { id ->
        (tops[id] ?: 0f) + (heights[id] ?: 0f) / 2f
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
    var onEvent: (Float, Float?, Boolean, Boolean) -> Unit = { _, _, _, _ -> }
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
    card: @Composable (CatalogEntity, Modifier, Boolean) -> Unit,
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
    var wiggle by remember { mutableFloatStateOf(0f) }
    val slotRef = remember { intArrayOf(0) }
    val beginNow by rememberUpdatedState(onBegin)
    val commitNow by rememberUpdatedState(onCommit)
    val cancelNow by rememberUpdatedState(onCancel)
    val draggingNow by rememberUpdatedState(draggingId)
    val motionNow by rememberUpdatedState(motionScale)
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
            translation = 0f
            held = null
            wiggle = 0f
        } else if (motionNow > 0f) {
            val anim = Animatable(-2.2f)
            wiggle = anim.value
            anim.animateTo(2.2f, tween(110)) { wiggle = value }
            anim.animateTo(0f, tween(110)) { wiggle = value }
        }
    }
    LaunchedEffect(draggingId, scroll) {
        if (draggingId == null) return@LaunchedEffect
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
    val dragged = draggingId
    val shifts = if (dragged != null && dragged in ids) {
        val center = (tops[dragged] ?: 0f) + translation + (heights[dragged] ?: 0f) / 2f
        val slot = CatalogDragMath.insertIndex(center, CatalogDragMath.otherMids(ids, dragged, tops, heights))
        slotRef[0] = slot
        CatalogDragMath.shifts(ids, dragged, slot, heights)
    } else {
        emptyMap()
    }
    val liftPx = with(density) { 2.dp.toPx() }
    Column {
        catalogs.forEach { item ->
            val active = item.id == dragged
            val lift = active && motionScale > 0f
            val bridge = remember(item.id) { DragBridge() }
            SideEffect {
                bridge.onEvent = onEvent@{ localY, delta, finished, cancelled ->
                    when {
                        finished -> {
                            val id = draggingNow
                            if (cancelled || id == null || id != item.id) {
                                if (id == item.id) cancelNow()
                                held = null
                            } else {
                                val order = CatalogDragMath.order(ids, id, slotRef[0])
                                val gap = shifts[id] ?: 0f
                                scope.launch {
                                    if (motionNow > 0f && abs(translation - gap) > 0.5f) {
                                        val anim = Animatable(translation)
                                        anim.animateTo(gap, tween(200)) { translation = value }
                                    } else {
                                        translation = gap
                                    }
                                    commitNow(order)
                                }
                            }
                        }
                        delta == null -> {
                            if (draggingNow != null) return@onEvent
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            live.grabY = localY
                            held = item.id
                            if (beginNow(item.id)) {
                                translation = if (motionNow > 0f) -liftPx else 0f
                            } else {
                                scope.launch {
                                    val anim = Animatable(0f)
                                    if (motionNow > 0f) {
                                        anim.animateTo(-liftPx, tween(90)) { nudge = value }
                                        anim.animateTo(0f, tween(140)) { nudge = value }
                                    }
                                    if (draggingNow == null) held = null
                                }
                            }
                        }
                        else -> if (draggingNow == item.id) translation += delta
                    }
                }
            }
            card(
                item,
                Modifier
                    .zIndex(if (active) 1f else 0f)
                    .onGloballyPositioned { coords ->
                        tops[item.id] = coords.positionInParent().y
                        heights[item.id] = coords.size.height.toFloat()
                        windows[item.id] = coords.positionInWindow().y
                    }
                    .graphicsLayer {
                        translationY = when {
                            active -> translation
                            item.id == held && dragged == null -> nudge
                            else -> shifts[item.id] ?: 0f
                        }
                        val scale = if (lift) 1.03f else 1f
                        scaleX = scale
                        scaleY = scale
                        rotationZ = if (active) wiggle else 0f
                        shadowElevation = if (lift) liftPx * 7f else 0f
                        shape = RoundedCornerShape(16.dp)
                        clip = false
                    }
                    .catalogLongDrag(enabled, bridge),
                held == null && dragged == null,
            )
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
        bridge.onEvent(down.position.y, null, false, false)
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == down.id }
            if (change == null || !change.pressed || event.changes.count { it.pressed } > 1) {
                bridge.onEvent(0f, null, true, event.changes.count { it.pressed } > 1)
                break
            }
            val delta = change.positionChange().y
            if (delta != 0f) {
                change.consume()
                bridge.onEvent(0f, delta, false, false)
            }
        }
    }
}
