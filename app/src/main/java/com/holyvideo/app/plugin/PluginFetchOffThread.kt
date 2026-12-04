package com.holyvideo.app.plugin

import java.net.URI
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * host.fetch waits on the script worker, but the socket work runs here.
 * One host only keeps a few requests in flight so a source page cannot stampede it.
 */
internal object PluginFetchOffThread {
    const val ORIGIN_LIMIT = 3
    const val WORKERS = 4

    private val io = Executors.newFixedThreadPool(WORKERS) { runnable ->
        Thread(runnable, "hv-plugin-fetch").apply { isDaemon = true }
    }
    private val permits = ConcurrentHashMap<String, Semaphore>()

    fun exchange(wire: PluginWire, request: PluginHttpRequest): PluginHttpResponse {
        val permit = permits.computeIfAbsent(hostOf(request.url)) { Semaphore(ORIGIN_LIMIT) }
        permit.acquire()
        try {
            val future = CompletableFuture.supplyAsync({ wire.exchange(request) }, io)
            try {
                return future.get(request.timeoutMs.toLong().coerceAtLeast(1L) + 1_000L, TimeUnit.MILLISECONDS)
            } catch (timeout: TimeoutException) {
                future.cancel(true)
                throw PluginInputException("连接超时。")
            } catch (wrapped: ExecutionException) {
                throw wrapped.cause ?: wrapped
            }
        } finally {
            permit.release()
        }
    }

    fun hostOf(url: String): String {
        return runCatching { URI(url).host }.getOrNull().orEmpty().lowercase().ifBlank { "*" }
    }
}
