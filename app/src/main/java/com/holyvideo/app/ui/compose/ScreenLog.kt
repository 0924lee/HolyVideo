package com.holyvideo.app.ui.compose

import com.holyvideo.app.player.PlaybackDebug

internal object ScreenLog {
    fun open(name: String) = PlaybackDebug.note("screen", "name" to name, "step" to "open")

    fun action(name: String, step: String) = PlaybackDebug.note("screen", "name" to name, "step" to step)

    fun timed(name: String, step: String, elapsedMs: Long) {
        PlaybackDebug.note("screen", "name" to name, "step" to step, "ms" to elapsedMs.toString())
    }

    fun fail(name: String, reason: String, elapsedMs: Long = -1L) {
        val fields = mutableListOf("name" to name, "reason" to reason.take(80))
        if (elapsedMs >= 0L) fields += "ms" to elapsedMs.toString()
        PlaybackDebug.note("screen-error", *fields.toTypedArray())
    }
}
