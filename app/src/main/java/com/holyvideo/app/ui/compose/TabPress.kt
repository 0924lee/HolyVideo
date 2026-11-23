package com.holyvideo.app.ui.compose

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.util.fastFirstOrNull
import com.holyvideo.app.shell.BarHit

/**
 * One pointer owner for a tab strip. The whole strip is the target, so a press
 * on the padding of a cell selects that cell. A drag selects once, at the finger's
 * end, and does not also click the cell where it started.
 */
internal fun Modifier.tabPress(
    enabled: Boolean,
    count: Int,
    tabWidthPx: () -> Float,
    totalWidthPx: () -> Float,
    paddingPx: Float,
    isLtr: Boolean,
    slopPx: Float,
    onIndex: (Int) -> Unit,
): Modifier {
    if (!enabled || count <= 0) return this
    return pointerInput(count, isLtr, paddingPx, slopPx) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var upX = down.position.x
            var released = false
            val pointer = down.id
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.fastFirstOrNull { it.id == pointer } ?: break
                upX = change.position.x
                if (BarHit.releasedUp(true, change.pressed) || change.changedToUpIgnoreConsumed()) {
                    released = true
                    break
                }
            }
            val index = BarHit.indexOnRelease(
                downX = down.position.x,
                upX = upX,
                slopPx = slopPx,
                tabWidthPx = tabWidthPx(),
                totalWidthPx = totalWidthPx(),
                paddingPx = paddingPx,
                isLtr = isLtr,
                count = count,
                released = released,
            )
            if (index != null) onIndex(index)
        }
    }
}
