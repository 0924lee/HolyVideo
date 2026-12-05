package com.holyvideo.app.plugin

import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * A source may run a few script calls at once. Each call keeps its own runtime.
 * QuickJS records the stack top of the thread that created the runtime, so a
 * runtime stays on that thread for every later call and for close. Closing
 * waits until the call has left that thread, and then closes there.
 * Each dispatcher must be a single thread.
 */
internal class PluginScriptLanes<T : AutoCloseable>(
    private val concurrency: Int = SOURCE_LIMIT,
    private val dispatchers: List<CoroutineDispatcher>,
    private val open: suspend (String) -> T,
) {
    private val lanes = ConcurrentHashMap<String, Lane<T>>()

    init {
        require(dispatchers.isNotEmpty()) { "script lanes need a thread" }
    }

    suspend fun <R> use(catalogId: String, block: suspend (T) -> R): R {
        val lane = lanes.computeIfAbsent(catalogId) { Lane(concurrency) }
        lane.permits.acquire()
        var bound: Bound<T>? = null
        var recycle = false
        try {
            bound = lane.gate.withLock { lane.idle.pollFirst() }
            if (bound == null) {
                val dispatcher = lane.claim(dispatchers)
                bound = withContext(dispatcher) { Bound(dispatcher, open(catalogId)) }
            }
            val ready = bound
            recycle = true
            return withContext(ready.dispatcher) {
                try {
                    block(ready.runtime)
                } catch (error: Throwable) {
                    recycle = false
                    ready.runtime.close()
                    throw error
                }
            }
        } finally {
            try {
                val kept = bound
                if (recycle && kept != null) lane.gate.withLock { lane.idle.addLast(kept) }
            } finally {
                lane.permits.release()
            }
        }
    }

    suspend fun close(catalogId: String) {
        val lane = lanes.remove(catalogId) ?: return
        repeat(lane.concurrency) { lane.permits.acquire() }
        try {
            val idle = lane.gate.withLock {
                val copy = lane.idle.toList()
                lane.idle.clear()
                copy
            }
            idle.groupBy { it.dispatcher }.forEach { (dispatcher, group) ->
                withContext(dispatcher) {
                    group.forEach { runCatching { it.runtime.close() } }
                }
            }
        } finally {
            repeat(lane.concurrency) { lane.permits.release() }
        }
    }

    private class Bound<T : AutoCloseable>(
        val dispatcher: CoroutineDispatcher,
        val runtime: T,
    )

    private class Lane<T>(val concurrency: Int) {
        val permits = Semaphore(concurrency)
        val gate = Mutex()
        val idle = ArrayDeque<Bound<T>>()
        private val cursor = AtomicInteger(0)

        fun claim(dispatchers: List<CoroutineDispatcher>): CoroutineDispatcher {
            val index = cursor.getAndIncrement() and Int.MAX_VALUE
            return dispatchers[index % dispatchers.size]
        }
    }

    companion object {
        const val SOURCE_LIMIT = 3
    }
}
