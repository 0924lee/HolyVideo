package com.holyvideo.app.shell

import kotlin.math.roundToInt

/**
 * Pill target and page for one finger on the bar.
 *
 * A press on a cell moves the pill target there and selects that page in the
 * same step. The page does not wait for the finger to lift, and a press that
 * has not moved does not leave the pill on the previous cell. A drag updates
 * both as the finger crosses a cell. Cancel returns both to the page that was
 * selected when the press began.
 */
class PillFollow(count: Int, start: Int) {
    val count: Int = count.coerceAtLeast(1)
    var page: Int = start.coerceIn(0, this.count - 1)
        private set
    var aim: Float = page.toFloat()
        private set
    var pressAim: Float = aim
        private set
    var dragging: Boolean = false
        private set
    var pulling: Boolean = false
        private set
    private var origin: Int = page

    fun press(cell: Int): Int {
        origin = page
        dragging = true
        pulling = false
        val next = cell.coerceIn(0, count - 1)
        pressAim = next.toFloat()
        aim = pressAim
        page = next
        return page
    }

    fun drag(fraction: Float): Int {
        pulling = true
        aim = fraction.coerceIn(0f, (count - 1).toFloat())
        page = BarHit.settleIndex(aim, count)
        return page
    }

    fun release(): Int {
        val target = if (pulling) {
            BarHit.settleIndex(aim, count)
        } else {
            aim.roundToInt().coerceIn(0, count - 1)
        }
        pulling = false
        dragging = false
        aim = target.toFloat()
        page = target
        origin = page
        return page
    }

    fun cancel(): Int {
        // The bar is removed when import or theme hides it. That cancellation
        // arrives with no finger down. It is not a cancelled press, and must
        // not walk back to the page from before the last finished press.
        if (!dragging) return page
        pulling = false
        dragging = false
        aim = origin.toFloat()
        pressAim = aim
        page = origin
        return page
    }

    fun sync(index: Int) {
        if (dragging) return
        val next = index.coerceIn(0, count - 1)
        page = next
        aim = next.toFloat()
        pressAim = aim
        origin = next
    }
}
