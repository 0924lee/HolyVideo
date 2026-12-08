package com.holyvideo.app.plugin

import java.net.URI
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CancellationException

/**
 * host.fetch waits on the script worker, but the socket work runs here.
 * One host only keeps a few requests in flight so a source page cannot stampede it.
 * [cancelSource] aborts futures for that plugin id so a slow source does not keep the slot.
 */
internal object PluginFetchOffThread {
    const val ORIGIN_LIMIT = 3
    const val WORKERS = 4

    private val io = Executors.newFixedThreadPool(WORKERS) { runnable ->
        Thread(runnable, "hv-plugin-fetch").apply { isDaemon = true }
    }
    private val permits = ConcurrentHashMap<String, Semaphore>()
    private val inflight = ConcurrentHashMap<String, CopyOnWriteArrayList<CompletableFuture<*>>>()

    fun cancelSource(sourceId: String) {
        inflight.remove(sourceId)?.forEach { future ->
            runCatching { future.cancel(true) }
        }
    }

    fun exchange(
        wire: PluginWire,
        request: PluginHttpRequest,
        sourceId: String = "*",
        cancelled: () -> Boolean = { false },
    ): PluginHttpResponse {
        if (cancelled()) throw CancellationException("请求已取消")
        val permit = permits.computeIfAbsent(hostOf(request.url)) { Semaphore(ORIGIN_LIMIT) }
        permit.acquire()
        try {
            if (cancelled()) throw CancellationException("请求已取消")
            val future = CompletableFuture.supplyAsync({
                if (cancelled()) throw CancellationException("请求已取消")
                wire.exchange(request)
            }, io)
            track(sourceId, future)
            try {
                val timeoutMs = request.timeoutMs.toLong().coerceAtLeast(1L) + 1_000L
                val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
                while (true) {
                    if (cancelled()) {
                        future.cancel(true)
                        throw CancellationException("请求已取消")
                    }
                    val remain = deadline - System.nanoTime()
                    if (remain <= 0L) {
                        future.cancel(true)
                        throw PluginInputException("连接超时。")
                    }
                    try {
                        return future.get(minOf(remain, TimeUnit.MILLISECONDS.toNanos(50L)), TimeUnit.NANOSECONDS)
                    } catch (_: TimeoutException) {
                        // keep polling cancel until the real timeout
                    }
                }
            } catch (timeout: TimeoutException) {
                future.cancel(true)
                throw PluginInputException("连接超时。")
            } catch (cancelled: CancellationException) {
                future.cancel(true)
                throw cancelled
            } catch (wrapped: ExecutionException) {
                val cause = wrapped.cause
                if (cause is CancellationException) throw cause
                throw cause ?: wrapped
            } finally {
                untrack(sourceId, future)
            }
        } finally {
            permit.release()
        }
    }

    private fun track(sourceId: String, future: CompletableFuture<*>) {
        inflight.computeIfAbsent(sourceId) { CopyOnWriteArrayList() }.add(future)
    }

    private fun untrack(sourceId: String, future: CompletableFuture<*>) {
        inflight[sourceId]?.remove(future)
    }

    fun hostOf(url: String): String {
        return runCatching { URI(url).host }.getOrNull().orEmpty().lowercase().ifBlank { "*" }
    }
}
