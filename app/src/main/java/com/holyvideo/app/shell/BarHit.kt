package com.holyvideo.app.shell

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Which tab a finger is on.
 *
 * A short press uses the cell that contains the finger, including the padding
 * around the icon and the label. A drag past the slop settles on the cell
 * nearest the finger when it lifts, and that is the only selection — the cell
 * where the drag started is not also clicked. A pointer that disappears
 * selects nothing.
 */
object BarHit {
    fun pointerIndex(
        positionX: Float,
        tabWidthPx: Float,
        totalWidthPx: Float,
        paddingPx: Float,
        isLtr: Boolean,
        count: Int,
    ): Float {
        if (count <= 1 || tabWidthPx <= 0f) return 0f
        val logicalX = if (isLtr) positionX else totalWidthPx - positionX
        return ((logicalX - paddingPx) / tabWidthPx).coerceIn(0f, (count - 1).toFloat())
    }

    fun cellIndex(
        positionX: Float,
        tabWidthPx: Float,
        totalWidthPx: Float,
        paddingPx: Float,
        isLtr: Boolean,
        count: Int,
    ): Int {
        val last = (count - 1).coerceAtLeast(0)
        if (count <= 1 || tabWidthPx <= 0f) return 0
        return pointerIndex(positionX, tabWidthPx, totalWidthPx, paddingPx, isLtr, count)
            .toInt()
            .coerceIn(0, last)
    }

    fun indexOnRelease(
        downX: Float,
        upX: Float,
        slopPx: Float,
        tabWidthPx: Float,
        totalWidthPx: Float,
        paddingPx: Float,
        isLtr: Boolean,
        count: Int,
        released: Boolean,
    ): Int? {
        if (!released || count <= 0) return null
        val moved = abs(upX - downX) > slopPx
        val index = if (moved) {
            pointerIndex(upX, tabWidthPx, totalWidthPx, paddingPx, isLtr, count).roundToInt()
        } else {
            cellIndex(downX, tabWidthPx, totalWidthPx, paddingPx, isLtr, count)
        }
        return index.coerceIn(0, (count - 1).coerceAtLeast(0))
    }

    /**
     * The cell a dragged liquid pill settles on.
     *
     * [followed] is the pill's own position in cell units. Ties round away
     * from zero, then the result is clamped to the strip. Where the finger
     * sat inside the cell is not added, and speed is not added: half a cell
     * toward a higher index reaches the next cell, while the same distance
     * toward a lower index stops on n + 0.5 and rounds back.
     */
    fun settleIndex(followed: Float, count: Int): Int {
        val last = (count - 1).coerceAtLeast(0)
        if (count <= 0) return 0
        return followed.roundToInt().coerceIn(0, last)
    }

    /**
     * A finger that is already up, including an up that arrived in the same
     * frame as the down, is a finished press. A missing pointer is not.
     */
    fun releasedUp(pointerPresent: Boolean, pressed: Boolean): Boolean = pointerPresent && !pressed

    /**
     * Keep the pill on the position already on screen and add only how far the
     * finger has moved. The drawn index is the pill's leading edge, while the
     * finger is often nearer the middle of that cell, so replacing the drawn
     * index with the finger's absolute fraction jumps the pill toward the
     * trailing edge before it follows the drag.
     */
    fun dragIndex(
        origin: Float,
        dragPx: Float,
        tabWidthPx: Float,
        isLtr: Boolean,
        last: Float,
    ): Float {
        if (tabWidthPx <= 0f) return origin.coerceIn(0f, last)
        val delta = dragPx / tabWidthPx
        val signed = if (isLtr) delta else -delta
        return (origin + signed).coerceIn(0f, last)
    }
}
