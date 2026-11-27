package com.holyvideo.app.ui.compose

import androidx.compose.foundation.pager.PagerState
import kotlin.math.abs

/**
 * The catalog page the bar last asked for, and whether a finger swipe
 * on the pager is still allowed to publish a different page.
 *
 * A press requests its page at once. A newer request cancels the scroll
 * that was already running. The page that cancelled scroll settles on is
 * not a selection. A swipe publishes only when no request arrived after
 * the swipe began.
 */
internal class CatalogFollow(start: Int) {
    var requested: Int = start
        private set
    private var serial = 0
    private var gestureSerial = -1

    fun request(page: Int): Int {
        requested = page
        serial += 1
        return serial
    }

    fun isCurrent(ticket: Int): Boolean = ticket == serial

    fun beginGesture() {
        gestureSerial = serial
    }

    fun ownsGesture(): Boolean = gestureSerial >= 0 && gestureSerial == serial

    fun gestureSettled(page: Int): Int? {
        if (gestureSerial != serial) return null
        gestureSerial = -1
        if (page == requested) return null
        requested = page
        serial += 1
        return page
    }
}

/**
 * Scroll the pager onto [target]. A scroll that is already running is not
 * a reason to keep the previous page: the caller cancels that scroll by
 * starting this one. When this call is no longer the latest request, it
 * does not snap back onto its own target.
 */
internal suspend fun driveCatalogPager(
    pager: PagerState,
    follow: CatalogFollow,
    target: Int,
    animate: Boolean,
) {
    val ticket = follow.request(target)
    val resting = pager.settledPage == target &&
        !pager.isScrollInProgress &&
        abs(pager.currentPageOffsetFraction) < 0.001f
    if (resting) return
    if (animate) {
        pager.animateScrollToPage(target, animationSpec = pacedCatalogSpring())
    } else {
        pager.scrollToPage(target)
    }
    if (!follow.isCurrent(ticket)) return
    val missed = pager.settledPage != target || abs(pager.currentPageOffsetFraction) >= 0.001f
    if (missed) pager.scrollToPage(target)
}
