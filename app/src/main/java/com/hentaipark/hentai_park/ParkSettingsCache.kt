package com.hentaipark.hentai_park

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Small memory view of `park/settings.json`.
 *
 * The Rust storage layer rewrites the file for preference updates and library checks, while
 * Kotlin saves through the same store. Every read validates the file stamp so an external write
 * is never hidden by a stale cache; callers that know they just wrote the file can invalidate it
 * explicitly to avoid relying on filesystem timestamp granularity.
 */
internal object ParkSettingsCache {
    private val lock = Any()
    private val prewarmStarted = AtomicBoolean(false)
    private val prewarmExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "park-settings-prewarm").apply { isDaemon = true }
    }
    private var cachedFile: File? = null
    private var cachedStamp: Pair<Long, Long>? = null
    private var cachedText = "{}"
    private var cachedParsed = JSONObject()

    fun file(context: Context): File =
        File(context.applicationContext.filesDir, "park/settings.json")

    /** Start reading the file off the main thread before the first Activity is created. */
    fun prewarm(context: Context) {
        val target = file(context)
        if (!prewarmStarted.compareAndSet(false, true)) return
        runCatching { prewarmExecutor.execute { runCatching { read(target) } } }
    }

    private fun refreshLocked(target: File) {
        val stamp = if (target.isFile) target.lastModified() to target.length() else null
        if (cachedFile == target && cachedStamp == stamp) return
        val raw = if (stamp != null) {
            runCatching { target.readText() }.getOrElse { "{}" }
        } else {
            "{}"
        }
        val parsed = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
        cachedFile = target
        cachedStamp = stamp
        cachedText = if (parsed.length() == 0 && raw != "{}") "{}" else raw
        cachedParsed = parsed
    }

    /** Returns an independent copy so callers mutating the JSONObject cannot corrupt the shared cache. */
    fun read(target: File): JSONObject = synchronized(lock) {
        refreshLocked(target)
        JSONObject(cachedText)
    }

    /** Reads a scalar Long field directly from the cached JSON without allocating a copy. */
    fun readLong(target: File, key: String, default: Long = 0L): Long = synchronized(lock) {
        refreshLocked(target)
        cachedParsed.optLong(key, default)
    }

    fun invalidate(context: Context) = invalidate(file(context))

    fun invalidate(target: File) {
        synchronized(lock) {
            if (cachedFile == target) cachedStamp = null
        }
    }
}
