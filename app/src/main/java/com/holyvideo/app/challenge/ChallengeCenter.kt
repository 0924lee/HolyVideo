package com.holyvideo.app.challenge

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.holyvideo.app.plugin.PluginWire
import java.lang.ref.WeakReference
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/** App wiring for the human-check shell. Nothing here runs until a plugin request is challenged. */
object ChallengeCenter {
    @Volatile private var installed: ChallengeCoordinator? = null

    val coordinator: ChallengeCoordinator? get() = installed

    fun install(
        app: Application,
        coordinator: ChallengeCoordinator = ChallengeCoordinator(
            sessionWire = SessionWires(app)::get,
            book = PrefsOriginBook(app),
        ),
    ): ChallengeCoordinator {
        installed = coordinator
        ChallengePresenter(coordinator).attach(app)
        return coordinator
    }
}

/** One hidden page per verified origin, a few at most. */
internal class SessionWires(private val context: Context) {
    private val open = object : LinkedHashMap<String, WebViewSessionWire>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, WebViewSessionWire>): Boolean {
            if (size <= LIMIT) return false
            eldest.value.close()
            return true
        }
    }

    fun get(origin: String): PluginWire? {
        if (!origin.startsWith("https://")) return null
        synchronized(open) {
            return open.getOrPut(origin) { WebViewSessionWire(context, origin) }
        }
    }

    companion object {
        const val LIMIT = 3
    }
}

internal class PrefsOriginBook(context: Context) : ChallengeOriginBook {
    private val prefs = context.applicationContext.getSharedPreferences("plugin-challenge", Context.MODE_PRIVATE)

    override fun load(): Map<String, Long> {
        return prefs.getString(KEY, "").orEmpty().lineSequence().mapNotNull { line ->
            val origin = line.substringBefore('\t').trim()
            val at = line.substringAfter('\t', "").trim().toLongOrNull()
            if (origin.startsWith("https://") && at != null) origin to at else null
        }.toMap()
    }

    override fun save(origins: Map<String, Long>) {
        prefs.edit().putString(KEY, origins.entries.joinToString("\n") { "${it.key}\t${it.value}" }).apply()
    }

    companion object {
        private const val KEY = "origins"
    }
}

/**
 * Opens the check page over whichever screen is in front, and only while one is in front,
 * so a check raised by background work waits until the user is back.
 */
internal class ChallengePresenter(private val coordinator: ChallengeCoordinator) : Application.ActivityLifecycleCallbacks {
    private var front: WeakReference<Activity>? = null
    private var showing = false

    fun attach(app: Application) {
        app.registerActivityLifecycleCallbacks(this)
        MainScope().launch {
            coordinator.tickets.collect { tickets -> if (tickets.isNotEmpty()) present() }
        }
    }

    private fun present() {
        if (showing || coordinator.current() == null) return
        val activity = front?.get() ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        showing = true
        try {
            activity.startActivity(Intent(activity, ChallengeActivity::class.java))
        } catch (_: RuntimeException) {
            showing = false
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (activity is ChallengeActivity) showing = true
    }

    override fun onActivityResumed(activity: Activity) {
        if (activity is ChallengeActivity) return
        front = WeakReference(activity)
        present()
    }

    override fun onActivityPaused(activity: Activity) {
        if (front?.get() === activity) front = null
    }

    override fun onActivityDestroyed(activity: Activity) {
        if (activity is ChallengeActivity && activity.isFinishing) {
            showing = false
            present()
        }
    }

    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
}
