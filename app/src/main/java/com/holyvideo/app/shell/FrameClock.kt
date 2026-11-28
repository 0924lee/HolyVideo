package com.holyvideo.app.shell

import android.view.Choreographer

/** Posts one vsync at a time. [post] must not run [onFrame] before it returns. */
internal interface FrameClock {
    fun post(onFrame: (frameTimeNanos: Long) -> Unit)
    fun remove()
}

internal class ChoreographerFrameClock : FrameClock {
    private val choreographer = Choreographer.getInstance()
    private var posted: Choreographer.FrameCallback? = null

    override fun post(onFrame: (frameTimeNanos: Long) -> Unit) {
        remove()
        val callback = Choreographer.FrameCallback { frameTimeNanos ->
            posted = null
            onFrame(frameTimeNanos)
        }
        posted = callback
        choreographer.postFrameCallback(callback)
    }

    override fun remove() {
        posted?.let { choreographer.removeFrameCallback(it) }
        posted = null
    }
}
