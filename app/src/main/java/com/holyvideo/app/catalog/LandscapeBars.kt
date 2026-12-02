package com.holyvideo.app.catalog

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Landscape playback hides the status bar until a swipe at the top shows it.
 * Portrait and any screen that is not the player stay unchanged.
 */
object LandscapeBars {
    fun immersive(landscape: Boolean, playerVisible: Boolean): Boolean = landscape && playerVisible

    fun hideAfterMs(): Long = PlayerChrome.AUTO_HIDE_MS

    fun hiddenTypes(): Int {
        return WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars()
    }
}

class LandscapeStatusBars(view: View) {
    private val activity: Activity? = view.context.findActivity()
    private val anchor: View = view
    private val handler = Handler(Looper.getMainLooper())
    private val hide = Runnable { hideNow() }
    private var immersive = false
    private var confirmedHidden = false

    fun sync(landscape: Boolean, playerVisible: Boolean) {
        val next = LandscapeBars.immersive(landscape, playerVisible)
        val controller = controller() ?: return
        if (!next) {
            immersive = false
            confirmedHidden = false
            handler.removeCallbacks(hide)
            controller.show(LandscapeBars.hiddenTypes())
            return
        }
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (!immersive) {
            immersive = true
            confirmedHidden = false
            hideNow()
        }
    }

    /** A later non-zero status inset means the bar was revealed after it had hidden. */
    fun onStatusTop(statusTopPx: Int) {
        if (!immersive) return
        if (statusTopPx <= 0) {
            confirmedHidden = true
            return
        }
        if (!confirmedHidden) return
        confirmedHidden = false
        scheduleHide()
    }

    fun onTopDown(event: MotionEvent, topSlopPx: Int) {
        if (!immersive || event.action != MotionEvent.ACTION_DOWN) return
        if (event.y <= topSlopPx) noteTopTouch()
    }

    fun noteTopTouch() {
        if (!immersive) return
        scheduleHide()
    }

    fun dispose() {
        handler.removeCallbacks(hide)
    }

    private fun scheduleHide() {
        handler.removeCallbacks(hide)
        handler.postDelayed(hide, LandscapeBars.hideAfterMs())
    }

    private fun hideNow() {
        if (!immersive) return
        controller()?.hide(LandscapeBars.hiddenTypes())
    }

    private fun controller(): WindowInsetsControllerCompat? {
        val window = activity?.window ?: return null
        return WindowCompat.getInsetsController(window, anchor)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
