package com.holyvideo.app.park

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import com.holyvideo.app.challenge.ChallengeActivity
import java.lang.ref.WeakReference

/**
 * Browser pages sit in the activity window, on screen and fully opaque, behind
 * the current page. A transparent or off-screen surface makes Cloudflare skip
 * the solvable check and answer with a hard status. The view is not a Compose
 * child, so leaving a screen does not cancel the load that is still reading it.
 * When the check does not pass on its own, the same page is brought forward.
 */
internal object ParkWebWindow : Application.ActivityLifecycleCallbacks {
    const val PAGE_WIDTH = 1024
    const val PAGE_HEIGHT = 768

    private var activity = WeakReference<Activity>(null)
    private val pending = mutableListOf<WeakReference<WebView>>()
    private val revealed = HashSet<WebView>()

    fun install(app: Application) {
        app.unregisterActivityLifecycleCallbacks(this)
        app.registerActivityLifecycleCallbacks(this)
    }

    /** WebViews have to be created from the resumed activity, not the application. */
    fun create(): WebView? {
        val window = activity.get() ?: return null
        if (window.isFinishing || window.isDestroyed) return null
        return WebView(window)
    }

    fun attach(web: WebView): Boolean {
        pending.removeAll { it.get() == null || it.get() === web }
        pending += WeakReference(web)
        val window = activity.get() ?: return false
        if (window.isFinishing || window.isDestroyed) return false
        val content = window.findViewById<ViewGroup>(android.R.id.content) ?: return false
        if (web in revealed && web.parent === content) return web.isAttachedToWindow
        show(web, forward = false)
        if (web.parent !== content || content.indexOfChild(web) != 0) {
            (web.parent as? ViewGroup)?.removeView(web)
            content.addView(web, 0, layout(window, forward = false))
        } else {
            web.layoutParams = layout(window, forward = false)
        }
        return web.isAttachedToWindow
    }

    /** The same page, in front, so a person can finish the check the site is showing. */
    fun reveal(web: WebView): Boolean {
        val window = activity.get() ?: return false
        if (window.isFinishing || window.isDestroyed) return false
        val content = window.findViewById<ViewGroup>(android.R.id.content) ?: return false
        revealed += web
        show(web, forward = true)
        if (web.parent !== content) {
            (web.parent as? ViewGroup)?.removeView(web)
            content.addView(web, layout(window, forward = true))
        } else {
            web.layoutParams = layout(window, forward = true)
            content.bringChildToFront(web)
        }
        web.requestLayout()
        web.requestFocus()
        return web.isAttachedToWindow
    }

    fun conceal(web: WebView) {
        revealed -= web
        val window = activity.get() ?: return
        val content = web.parent as? ViewGroup ?: return
        if (content.id != android.R.id.content) return
        show(web, forward = false)
        content.removeView(web)
        content.addView(web, 0, layout(window, forward = false))
    }

    fun detach(web: WebView) {
        pending.removeAll { it.get() == null || it.get() === web }
        revealed -= web
        (web.parent as? ViewGroup)?.removeView(web)
    }

    fun size(window: Activity): Pair<Int, Int> {
        val metrics = window.resources.displayMetrics
        val density = metrics.density.coerceAtLeast(1f)
        val screenW = metrics.widthPixels.coerceAtLeast(1)
        val screenH = metrics.heightPixels.coerceAtLeast(1)
        var width = (PAGE_WIDTH * density).toInt().coerceAtMost(screenW)
        var height = (width * PAGE_HEIGHT / PAGE_WIDTH.toFloat()).toInt()
        if (height > screenH) {
            height = screenH
            width = (height * PAGE_WIDTH / PAGE_HEIGHT.toFloat()).toInt().coerceAtMost(screenW)
        }
        return width.coerceAtLeast(1) to height.coerceAtLeast(1)
    }

    private fun layout(window: Activity, forward: Boolean): FrameLayout.LayoutParams {
        val (width, height) = size(window)
        return FrameLayout.LayoutParams(width, height, if (forward) Gravity.CENTER else Gravity.START or Gravity.TOP)
    }

    private fun show(web: WebView, forward: Boolean) {
        web.alpha = 1f
        web.visibility = View.VISIBLE
        web.setBackgroundColor(android.graphics.Color.WHITE)
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        web.elevation = if (forward) 48f else 0f
        web.isFocusable = forward
        web.isFocusableInTouchMode = forward
    }

    override fun onActivityResumed(resumed: Activity) {
        if (resumed is ChallengeActivity) return
        activity = WeakReference(resumed)
        pending.mapNotNull { it.get() }.forEach { web -> attach(web) }
    }

    override fun onActivityDestroyed(destroyed: Activity) {
        if (activity.get() === destroyed) activity.clear()
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
}
