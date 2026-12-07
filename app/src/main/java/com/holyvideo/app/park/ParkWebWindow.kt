package com.holyvideo.app.park

import android.app.Activity
import android.app.Application
import android.graphics.PixelFormat
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebView
import android.widget.FrameLayout
import com.holyvideo.app.challenge.ChallengeActivity
import java.lang.ref.WeakReference

/**
 * A window that is not the Compose hierarchy. Browser and media pages attach
 * here so a challenge click has a real view, without cancelling the screen
 * that asked for the page.
 */
internal object ParkWebWindow : Application.ActivityLifecycleCallbacks {
    private var activity = WeakReference<Activity>(null)
    private var host: FrameLayout? = null
    private val pending = mutableListOf<WeakReference<WebView>>()

    fun install(app: Application) {
        app.unregisterActivityLifecycleCallbacks(this)
        app.registerActivityLifecycleCallbacks(this)
    }

    fun attach(web: WebView): Boolean {
        pending.removeAll { it.get() == null || it.get() === web }
        pending += WeakReference(web)
        val window = activity.get() ?: return false
        if (window.isFinishing || window.isDestroyed) return false
        val container = ensure(window) ?: return false
        if (web.parent !== container) {
            (web.parent as? ViewGroup)?.removeView(web)
            web.alpha = 0f
            container.addView(web, FrameLayout.LayoutParams(1080, 1800))
        }
        return web.isAttachedToWindow
    }

    fun detach(web: WebView) {
        (web.parent as? FrameLayout)?.removeView(web)
    }

    private fun ensure(window: Activity): FrameLayout? {
        host?.let { existing ->
            if (existing.isAttachedToWindow) return existing
            runCatching { window.windowManager.removeView(existing) }
            host = null
        }
        val token = window.window.decorView.windowToken ?: return null
        val created = FrameLayout(window)
        val params = WindowManager.LayoutParams(
            1080,
            1800,
            WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        )
        params.token = token
        params.alpha = 0f
        params.x = -4000
        params.y = 0
        return runCatching {
            window.windowManager.addView(created, params)
            host = created
            created
        }.getOrNull()
    }

    override fun onActivityResumed(resumed: Activity) {
        if (resumed is ChallengeActivity) return
        activity = WeakReference(resumed)
        pending.mapNotNull { it.get() }.forEach { web -> attach(web) }
    }

    override fun onActivityDestroyed(destroyed: Activity) {
        if (activity.get() === destroyed) {
            host?.let { runCatching { destroyed.windowManager.removeView(it) } }
            host = null
            activity.clear()
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
}
