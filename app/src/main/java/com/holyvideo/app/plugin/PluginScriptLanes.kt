package com.holyvideo.app.plugin

import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * A source may run a few script calls at once. Each call keeps its own runtime,
 * so one host.fetch cannot pin every other call behind a single global thread.
 * The lane limit is the concurrency cap for that source.
 */
internal class PluginScriptLanes<T : AutoCloseable>(
    private val concurrency: Int = SOURCE_LIMIT,
    private val dispatcher: CoroutineDispatcher,
    private val open: suspend (String) -> T,
) {
    private val lanes = ConcurrentHashMap<String, Lane<T>>()

    suspend fun <R> use(catalogId: String, block: suspend (T) -> R): R {
        val lane = lanes.computeIfAbsent(catalogId) { Lane(concurrency) }
        lane.permits.acquire()
        var runtime: T? = null
        var recycle = false
        try {
            return withContext(dispatcher) {
                val ready = lane.gate.withLock { lane.idle.pollFirst() } ?: open(catalogId)
                runtime = ready
                recycle = true
                try {
                    block(ready)
                } catch (error: Throwable) {
                    recycle = false
                    ready.close()
                    throw error
                }
            }
        } finally {
            if (recycle) {
                val kept = runtime
                if (kept != null) lane.gate.withLock { lane.idle.addLast(kept) }
            }
            lane.permits.release()
        }
    }

    suspend fun close(catalogId: String) {
        val lane = lanes.remove(catalogId) ?: return
        repeat(lane.concurrency) { lane.permits.acquire() }
        try {
            lane.gate.withLock {
                lane.idle.forEach { runCatching { it.close() } }
                lane.idle.clear()
            }
        } finally {
            repeat(lane.concurrency) { lane.permits.release() }
        }
    }

    private class Lane<T>(val concurrency: Int) {
        val permits = Semaphore(concurrency)
        val gate = Mutex()
        val idle = ArrayDeque<T>()
    }

    companion object {
        const val SOURCE_LIMIT = 3
    }
}
