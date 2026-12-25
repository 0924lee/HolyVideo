package com.holyvideo.app.player

import android.content.Context
import android.net.Uri
import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectJsonArray
import com.holyvideo.app.business.expectJsonObject
import com.holyvideo.app.business.expectLongValue
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.objBool
import com.holyvideo.app.business.objInt
import com.holyvideo.app.business.objLong
import com.holyvideo.app.business.objString
import com.holyvideo.app.business.requiredField
import com.holyvideo.app.business.strictMap
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import tv.danmaku.ijk.media.exo2.ExoSourceManager
import java.io.InterruptedIOException
import java.util.concurrent.Executors
import com.holyvideo.app.business.HostBusinessCaller

/**
 * Pulls the first chunk of the next HTTP clip into the same Media3 cache GSY
 * uses. Cancelling aborts this preloader's own connection from a side thread
 * and leaves bytes already stored in the cache. It does not close the player's
 * connection and does not remove cache spans.
 */
@OptIn(UnstableApi::class)
class NeighborPreloader(context: Context) {
    private val appContext = context.applicationContext
    private val closer = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "holyvideo-preload-close").apply { isDaemon = true }
    }
    private val run = PreloadRun(closer)
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "holyvideo-preload").apply { isDaemon = true }
    }

    internal fun preload(targets: List<NeighborTarget>, headers: Map<String, String>) {
        val ticket = run.begin()
        val plan = planNeighborPreload(targets, headers)
        if (plan != null) {
            if (plan.ordered.isEmpty()) return
            executor.execute {
                for (target in plan.ordered) {
                    if (!run.isCurrent(ticket)) return@execute
                    try {
                        prefetchCore(target.url, target.length, plan.agent, plan.requestHeaders, ticket)
                    } catch (_: Exception) {
                        // A bad neighbor must not affect the clip that is already playing.
                    }
                }
            }
            return
        }
        preloadLegacy(ticket, targets, headers)
    }

    internal fun preloadLegacy(ticket: Int, targets: List<NeighborTarget>, headers: Map<String, String>) {
        val ordered = targets
            .filter { it.url.startsWith("http://") || it.url.startsWith("https://") }
            .distinctBy { it.url }
            .sortedByDescending { it.ahead }
        if (ordered.isEmpty()) return
        executor.execute {
            for (target in ordered) {
                if (!run.isCurrent(ticket)) return@execute
                try {
                    prefetchLegacy(target, headers, ticket)
                } catch (_: Exception) {
                    // A bad neighbor must not affect the clip that is already playing.
                }
            }
        }
    }

    /**
     * Drops the current ticket and asks the closer thread to abort the prefetch
     * connection. Returns without waiting for that connection to finish.
     */
    fun cancel() {
        run.cancel()
    }

    private fun prefetchLegacy(target: NeighborTarget, headers: Map<String, String>, ticket: Int) {
        val url = target.url
        val length = NeighborStartup.bytesLegacy(target.bitRate, target.ahead)
        val agent = headers["User-Agent"] ?: MediaHeaders.USER_AGENT
        val requestHeaders = headers.filterKeys { key ->
            !key.equals("User-Agent", ignoreCase = true) && key != "allowCrossProtocolRedirects"
        }
        prefetchCore(url, length, agent, requestHeaders, ticket)
    }

    private fun prefetchCore(
        url: String,
        length: Long,
        agent: String,
        requestHeaders: Map<String, String>,
        ticket: Int,
    ) {
        playbackCacheConfig.ensureConfigured()
        val cache = try {
            ExoSourceManager.acquireCacheSingleInstance(appContext, null)
        } catch (_: Exception) {
            null
        } ?: return
        try {
            if (!run.isCurrent(ticket)) return
            val http = DefaultHttpDataSource.Factory()
                .setUserAgent(agent)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(8_000)
                .setReadTimeoutMs(8_000)
                .setDefaultRequestProperties(requestHeaders)
                .createDataSource()
            val abortable = AbortableDataSource(http)
            val abort = PreloadRun.Abortable { abortable.abort() }
            if (!run.attach(ticket, abort)) {
                runCatching { abortable.close() }
                return
            }
            val source = CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory { abortable }
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
            try {
                if (!run.isCurrent(ticket)) return
                val spec = DataSpec.Builder()
                    .setUri(Uri.parse(url))
                .setPosition(0)
                .setLength(length)
                .build()
                CacheWriter(source, spec, null) { _, _, _ ->
                    if (!run.isCurrent(ticket)) throw InterruptedException("cancelled")
                }.cache()
            } finally {
                run.detach(abort)
                runCatching { source.close() }
            }
        } finally {
            try {
                ExoSourceManager.releaseCacheSingleInstance(appContext, null)
            } catch (_: Exception) {
                // The playback cache stays owned by the active player.
            }
        }
    }

    companion object {
        /** Floor used when the selected rung has no real bitrate. */
        internal const val NEIGHBOR_PRELOAD_BYTES = NeighborStartup.FLOOR_BYTES

        internal fun nativePreloadPlan(
            targets: List<NeighborTarget>,
            headers: Map<String, String>,
            caller: HostBusinessCaller = HostBusinessNative,
        ): PlannedPreload? = planNeighborPreload(targets, headers, caller)
    }
}

/**
 * The prefetch HTTP source. [abort] closes only this source, from whichever
 * thread asks, so a blocked read can end without closing the player.
 */
@OptIn(UnstableApi::class)
internal class AbortableDataSource(
    private val upstream: DataSource,
) : DataSource {
    private val abort = ReadAbort { upstream.close() }

    fun abort() {
        abort.abort()
    }

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        return abort.open { upstream.open(dataSpec) }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (abort.isAborted()) throw InterruptedIOException("cancelled")
        return upstream.read(buffer, offset, length)
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        abort.abort()
    }
}

internal data class PlannedTarget(val url: String, val bitRate: Int, val ahead: Boolean, val length: Long)

internal data class PlannedPreload(
    val ordered: List<PlannedTarget>,
    val agent: String,
    val requestHeaders: Map<String, String>,
)

internal fun planNeighborPreload(targets: List<NeighborTarget>, headers: Map<String, String>, caller: HostBusinessCaller = HostBusinessNative): PlannedPreload? {
    val payload = buildJsonObject {
        put("targets", buildJsonArray { targets.forEach { add(neighborTargetJson(it)) } })
        put("headers", buildJsonArray {
            headers.forEach { (name, value) ->
                add(buildJsonObject {
                    put("name", name)
                    put("value", value)
                })
            }
        })
        put("defaultAgent", MediaHeaders.USER_AGENT)
    }
    return when (val result = caller.call("neighbor.preloadPlan", payload)) {
        is HostBusinessResult.Success -> {
            val mapped = result.strictMap("neighbor.preloadPlan") { data ->
                val obj = expectJsonObject(data, "neighbor.preloadPlan")
                val what = "neighbor.preloadPlan"
                val ordered = expectJsonArray(requiredField(obj, "ordered", what), "$what.ordered")
                    .mapIndexed { index, element ->
                        val row = expectJsonObject(element, "$what.ordered[$index]")
                        val rowWhat = "$what.ordered[$index]"
                        val item = PlannedTarget(
                            url = objString(row, "url", rowWhat),
                            bitRate = objInt(row, "bitRate", rowWhat),
                            ahead = objBool(row, "ahead", rowWhat),
                            length = objLong(row, "length", rowWhat),
                        )
                        if (item.length < 0L) invalidShape("$rowWhat.length=${item.length}")
                        item
                    }
                val agent = objString(obj, "agent", what)
                val requestHeaders = linkedMapOf<String, String>()
                expectJsonArray(requiredField(obj, "requestHeaders", what), "$what.requestHeaders")
                    .forEachIndexed { index, element ->
                        val row = expectJsonObject(element, "$what.requestHeaders[$index]")
                        val rowWhat = "$what.requestHeaders[$index]"
                        requestHeaders[objString(row, "name", rowWhat)] = objString(row, "value", rowWhat)
                    }
                PlannedPreload(ordered, agent, requestHeaders)
            }
            mapped.getOrNull()
        }
        is HostBusinessResult.Failure -> null
        HostBusinessResult.Unavailable -> null
    }
}
