package com.holyvideo.app.plugin

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Per-source cancel flag for in-flight script calls and host.fetch HTTP.
 * Bumping the generation also cancels queued off-thread fetches.
 */
object PluginSessionCancel {
    private val flags = ConcurrentHashMap<String, AtomicBoolean>()
    private val generations = ConcurrentHashMap<String, AtomicLong>()

    fun isCancelled(sourceId: String): Boolean = flags[sourceId]?.get() == true

    fun generation(sourceId: String): Long = generations.computeIfAbsent(sourceId) { AtomicLong(0L) }.get()

    fun begin(sourceId: String): Long {
        flags.computeIfAbsent(sourceId) { AtomicBoolean(false) }.set(false)
        return generation(sourceId)
    }

    fun cancel(sourceId: String): Long {
        flags.computeIfAbsent(sourceId) { AtomicBoolean(false) }.set(true)
        val gen = generations.computeIfAbsent(sourceId) { AtomicLong(0L) }.incrementAndGet()
        PluginFetchOffThread.cancelSource(sourceId)
        return gen
    }

    fun drop(sourceId: String) {
        flags.remove(sourceId)
        generations.remove(sourceId)
        PluginFetchOffThread.cancelSource(sourceId)
    }
}
