package com.holyvideo.app.player

/**
 * What to do when the current clip or episode reaches the end.
 * Loop wins: keep replaying the current item. Otherwise auto-next advances
 * when a next item exists. Both off leaves the player stopped at the end.
 */
object PlaybackAdvance {
    enum class Action { ReplayCurrent, Next, Stop }

    fun afterEnded(loop: Boolean, autoNext: Boolean, hasNext: Boolean): Action = when {
        loop -> Action.ReplayCurrent
        autoNext && hasNext -> Action.Next
        else -> Action.Stop
    }
}
