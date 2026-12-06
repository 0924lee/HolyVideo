package com.holyvideo.app.park

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.holyvideo.app.challenge.ChallengeActivity
import java.lang.ref.WeakReference

/** The resumed screen, so a browser page can be attached after the engine starts. */
internal object ParkHostActivity : Application.ActivityLifecycleCallbacks {
    private var front: WeakReference<Activity>? = null
    private var onGone: ((Activity) -> Unit)? = null

    fun whenGone(block: (Activity) -> Unit) {
        onGone = block
    }

    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(this)
    }

    fun current(): Activity? {
        val activity = front?.get() ?: return null
        if (activity.isFinishing || activity.isDestroyed || activity is ChallengeActivity) return null
        return activity
    }

    override fun onActivityResumed(activity: Activity) {
        if (activity is ChallengeActivity) return
        front = WeakReference(activity)
    }

    override fun onActivityDestroyed(activity: Activity) {
        if (front?.get() === activity) front = null
        onGone?.invoke(activity)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
}
