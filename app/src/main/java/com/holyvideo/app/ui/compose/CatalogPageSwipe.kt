package com.holyvideo.app.ui.compose

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.util.fastFirstOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.utils.springAnimateToPage
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Pages the catalog when a horizontal drag is not claimed by a child.
 *
 * Miuix [top.yukonga.miuix.kmp.utils.pagerGestureOverride] in cross-axis mode
 * listens on [PointerEventPass.Initial], which visits the pager before the
 * slider. It consumes the horizontal drag, the slider never sees it, and the
 * thumb stays put. This waits until [PointerEventPass.Main], after children.
 * A slider that consumed the event keeps it. An unclaimed horizontal drag
 * still moves the pager. Vertical scrolling is left to the page.
 */
internal fun Modifier.catalogPageSwipe(pager: PagerState, enabled: Boolean): Modifier {
    if (!enabled) return this
    return pointerInput(pager) {
        val scope = CoroutineScope(currentCoroutineContext())
        val slop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val pointerId = down.id
            var totalX = 0f
            var totalY = 0f
            var paging = false
            val deltas = Channel<Float>(Channel.UNLIMITED)
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.fastFirstOrNull { it.id == pointerId } ?: break
                    if (!change.pressed) break
                    if (!paging && change.isConsumed) break
                    val delta = change.position - change.previousPosition
                    totalX += delta.x
                    totalY += delta.y
                    if (!paging) {
                        val absX = abs(totalX)
                        val absY = abs(totalY)
                        if (absX > slop && absX > absY) {
                            paging = true
                            change.consume()
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                val settled = try {
                                    pager.scroll(MutatePriority.UserInput) {
                                        for (amount in deltas) scrollBy(amount)
                                    }
                                    true
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                }
                                if (settled && pager.pageCount > 0) {
                                    val position = pager.currentPage + pager.currentPageOffsetFraction
                                    val target = position.roundToInt().coerceIn(0, pager.pageCount - 1)
                                    pager.springAnimateToPage(target)
                                }
                            }
                            val over = totalX - sign(totalX) * slop
                            deltas.trySend(-over)
                        } else if (absY > slop) {
                            break
                        }
                    } else {
                        change.consume()
                        deltas.trySend(-delta.x)
                    }
                }
            } finally {
                deltas.close()
            }
        }
    }
}
