package com.holyvideo.app.ui

import android.app.Dialog
import android.content.Context
import android.provider.Settings
import android.view.View
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.holyvideo.app.shell.MotionPace
import com.holyvideo.app.shell.ViewSpring
import kotlin.math.abs

internal fun animatorDurationScale(context: Context): Float =
    runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE)
    }.getOrDefault(1f)

/**
 * Slides a sheet on the animator-duration clock and fades the dim with it.
 * Enter and exit share one spring. A second close, or a close that arrives
 * before the first frame, runs the end callback once.
 */
internal class PanelMotion(
    private val view: View,
    val axis: Axis,
    private val hidden: Float,
    private val shown: Float,
    private val dimTo: Float,
    private val onDim: (Float) -> Unit,
    private val durationScale: () -> Float,
) {
    enum class Axis { X, Y }

    private val spring = MotionPace.catalogSpring(threshold = 0.5f, velocityThreshold = 24f)
    private val clock = ViewSpring(spring, ::sample, ::settled, durationScale)
    private var opened = false
    private var closing = false
    private var closed = false
    private var announced = false
    private var onClosed: (() -> Unit)? = null
    var onOpened: (() -> Unit)? = null

    val running: Boolean get() = clock.running

    private var clockPlay = 0L

    internal fun seekBy(ms: Long) {
        clockPlay += ms
        clock.seekPlayTime(clockPlay)
    }

    fun end() = clock.end()

    /** Position a layout pass should keep. The sheet behavior writes its own offset. */
    fun heldTranslation(): Float = if (!opened) hidden else spring.value

    fun open() {
        if (closed || closing || opened) return
        opened = true
        if (durationScale() <= 0f) {
            place(shown, dimTo)
            announce()
            return
        }
        place(hidden, 0f)
        clockPlay = 0L
        clock.start(hidden, 0f, shown)
    }

    fun close(onEnd: () -> Unit) {
        if (closed || closing) return
        closing = true
        onClosed = onEnd
        val at = if (opened) spring.value else hidden
        if (durationScale() <= 0f || abs(at - hidden) <= 0.5f && !clock.running) {
            place(hidden, 0f)
            finish()
            return
        }
        val speed = spring.velocity
        clock.abandon()
        opened = true
        clockPlay = 0L
        clock.start(at, speed, hidden)
    }

    private fun sample() {
        write(spring.value, dimFor(spring.value))
    }

    private fun settled() {
        if (closing) {
            place(hidden, 0f)
            finish()
        } else {
            place(shown, dimTo)
            announce()
        }
    }

    private fun announce() {
        if (announced || closing) return
        announced = true
        onOpened?.invoke()
    }

    private fun finish() {
        if (closed) return
        closed = true
        val end = onClosed
        onClosed = null
        end?.invoke()
    }

    private fun place(translation: Float, dim: Float) {
        spring.value = translation
        spring.velocity = 0f
        spring.target = translation
        write(translation, dim)
    }

    private fun write(translation: Float, dim: Float) {
        if (axis == Axis.X) view.translationX = translation else view.translationY = translation
        onDim(dim.coerceIn(0f, dimTo.coerceAtLeast(0f)))
    }

    private fun dimFor(translation: Float): Float {
        val span = abs(hidden - shown).coerceAtLeast(1f)
        val progress = (1f - abs(translation - shown) / span).coerceIn(0f, 1f)
        return dimTo * progress
    }
}

internal class MotionDialog(context: Context, themeResId: Int) : Dialog(context, themeResId) {
    var motion: PanelMotion? = null
    private var finishing = false

    override fun dismiss() {
        if (finishing) {
            super.dismiss()
            return
        }
        val panel = motion
        if (panel == null || !isShowing) {
            finishing = true
            super.dismiss()
            return
        }
        panel.close {
            if (finishing) return@close
            finishing = true
            super.dismiss()
        }
    }
}

internal class MotionSheetDialog(context: Context) : BottomSheetDialog(context) {
    var motion: PanelMotion? = null
    var sheetBehavior: BottomSheetBehavior<android.widget.FrameLayout>? = null
    private var finishing = false

    override fun cancel() {
        dismiss()
    }

    override fun dismiss() {
        sheetBehavior?.isDraggable = false
        if (finishing) {
            super.dismiss()
            return
        }
        if (sheetBehavior?.state == BottomSheetBehavior.STATE_HIDDEN) {
            finishing = true
            super.dismiss()
            return
        }
        val panel = motion
        if (panel == null || !isShowing) {
            finishing = true
            super.dismiss()
            return
        }
        panel.close {
            if (finishing) return@close
            finishing = true
            super.dismiss()
        }
    }
}
