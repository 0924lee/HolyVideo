package com.holyvideo.app.ui.compose

import androidx.compose.animation.core.animate
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastFirstOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Pages the catalog when a horizontal drag is not claimed by a child.
 *
 * Miuix 0.9.4 [top.yukonga.miuix.kmp.utils.horizontalPagerSwipeOverride] listens on
 * [PointerEventPass.Initial], which visits the pager before a slider. HolyVideo waits
 * until [PointerEventPass.Main], after children, so a slider that consumed the event
 * keeps it. The settle rule is otherwise that override's default cross-axis pager:
 * past [CatalogPageFlingVelocityDp] in the paging direction moves to the neighboring
 * page, a slower drag uses the nearest page, and [pacedCatalogSpring] carries
 * the release velocity. One gesture cannot skip a page, because the target is only
 * the ceiling, floor, or rounding of the current position.
 */
internal const val CatalogPageFlingVelocityDp = 400f

internal enum class CatalogDragAxis { Waiting, Page, Leave }

internal fun catalogScrollSign(rightToLeft: Boolean, reverseLayout: Boolean): Float {
    return if (rightToLeft xor reverseLayout) 1f else -1f
}

internal fun catalogDragAxis(totalX: Float, totalY: Float, slop: Float): CatalogDragAxis {
    val horizontal = abs(totalX)
    val vertical = abs(totalY)
    return when {
        horizontal > slop && horizontal > vertical -> CatalogDragAxis.Page
        vertical > slop -> CatalogDragAxis.Leave
        else -> CatalogDragAxis.Waiting
    }
}

internal fun catalogPageTarget(
    position: Float,
    signedVelocityPx: Float,
    minimumVelocityPx: Float,
    pageCount: Int,
): Int {
    if (pageCount <= 0) return 0
    val raw = when {
        signedVelocityPx > minimumVelocityPx -> ceil(position).toInt()
        signedVelocityPx < -minimumVelocityPx -> floor(position).toInt()
        else -> position.roundToInt()
    }
    return raw.coerceIn(0, pageCount - 1)
}

internal fun Modifier.catalogPageSwipe(
    pager: PagerState,
    enabled: Boolean,
    rightToLeft: Boolean = false,
    onGesture: () -> Unit = {},
): Modifier {
    if (!enabled) return this
    return pointerInput(pager, rightToLeft) {
        val scope = CoroutineScope(currentCoroutineContext())
        val slop = viewConfiguration.touchSlop
        val minimumVelocity = CatalogPageFlingVelocityDp.dp.toPx()
        val flingCap = viewConfiguration.maximumFlingVelocity
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val pointerId = down.id
            val scrollSign = catalogScrollSign(rightToLeft, pager.layoutInfo.reverseLayout)
            var totalX = 0f
            var totalY = 0f
            var paging = false
            val events = Channel<CatalogDrag>(Channel.UNLIMITED)
            val velocityTracker = VelocityTracker()
            velocityTracker.addPointerInputChange(down)
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.fastFirstOrNull { it.id == pointerId } ?: break
                    velocityTracker.addPointerInputChange(change)
                    if (!change.pressed) break
                    if (!paging && change.isConsumed) break
                    val delta = change.position - change.previousPosition
                    totalX += delta.x
                    totalY += delta.y
                    if (!paging) {
                        when (catalogDragAxis(totalX, totalY, slop)) {
                            CatalogDragAxis.Page -> {
                                paging = true
                                onGesture()
                                change.consume()
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    pager.scroll(MutatePriority.UserInput) {
                                        for (drag in events) {
                                            when (drag) {
                                                is CatalogDrag.Move -> scrollBy(drag.delta)
                                                is CatalogDrag.Release -> {
                                                    settleCatalogPage(pager, drag.velocity, minimumVelocity)
                                                    break
                                                }
                                            }
                                        }
                                    }
                                }
                                val over = totalX - sign(totalX) * slop
                                events.trySend(CatalogDrag.Move(over * scrollSign))
                            }
                            CatalogDragAxis.Leave -> break
                            CatalogDragAxis.Waiting -> Unit
                        }
                    } else {
                        change.consume()
                        events.trySend(CatalogDrag.Move(delta.x * scrollSign))
                    }
                }
            } finally {
                if (paging) {
                    val velocity = velocityTracker.calculateVelocity(Velocity(flingCap, flingCap))
                    events.trySend(CatalogDrag.Release(velocity.x * scrollSign))
                }
                events.close()
            }
        }
    }
}

private sealed interface CatalogDrag {
    data class Move(val delta: Float) : CatalogDrag
    data class Release(val velocity: Float) : CatalogDrag
}

private suspend fun ScrollScope.settleCatalogPage(
    pager: PagerState,
    signedVelocity: Float,
    minimumVelocity: Float,
) {
    if (pager.pageCount <= 0) return
    val position = pager.currentPage + pager.currentPageOffsetFraction
    val target = catalogPageTarget(position, signedVelocity, minimumVelocity, pager.pageCount)
    val pageSize = pager.layoutInfo.pageSize + pager.layoutInfo.pageSpacing
    if (pageSize <= 0) return
    val distance = (target - position) * pageSize
    var previous = 0f
    try {
        animate(
            initialValue = 0f,
            targetValue = distance,
            initialVelocity = signedVelocity,
            animationSpec = pacedCatalogSpring(),
        ) { value, _ ->
            val delta = value - previous
            if (delta != 0f) previous += scrollBy(delta)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    }
    val remainder = distance - previous
    if (remainder != 0f) scrollBy(remainder)
}
