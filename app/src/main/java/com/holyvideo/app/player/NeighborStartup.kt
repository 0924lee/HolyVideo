package com.holyvideo.app.player

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectLongValue
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.strictMap
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.holyvideo.app.business.HostBusinessCaller

internal object NeighborStartup {
    const val FLOOR_BYTES = 768L * 1024L
    const val AHEAD_CAP_BYTES = 8L * 1024L * 1024L
    const val BEHIND_CAP_BYTES = 3L * 1024L * 1024L

    /** Media3 DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS in 1.10.1. */
    const val PLAYER_START_MS = 1_000L

    /**
     * Next item. Media3's short-video sample loads 3000ms ahead; this is a little
     * shorter and then capped in bytes.
     */
    const val AHEAD_MS = 4_000L

    /** Previous item. The same sample loads 1000ms behind. */
    const val BEHIND_MS = 1_500L

    fun bytes(bitRate: Int, ahead: Boolean, caller: HostBusinessCaller = HostBusinessNative): Long {
        when (val result = caller.call("neighbor.startupBytes", buildJsonObject {
            put("bitRate", bitRate)
            put("ahead", ahead)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("neighbor.startupBytes") { data ->
                    val value = expectLongValue(data, "neighbor.startupBytes")
                    if (value < 0L) invalidShape("neighbor.startupBytes=$value")
                    value
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return bytesLegacy(bitRate, ahead)
    }

    internal fun bytesLegacy(bitRate: Int, ahead: Boolean): Long {
        val cap = if (ahead) AHEAD_CAP_BYTES else BEHIND_CAP_BYTES
        if (bitRate <= 0) return minOf(FLOOR_BYTES, cap)
        val windowMs = if (ahead) AHEAD_MS else BEHIND_MS
        val estimated = bitRate.toLong() * windowMs / 8_000L
        return estimated.coerceIn(FLOOR_BYTES, cap)
    }

    /** Network bytes still required so [wanted] bytes from the start are in cache. */
    fun hole(cachedBytes: Long, wanted: Long, caller: HostBusinessCaller = HostBusinessNative): Long {
        when (val result = caller.call("neighbor.hole", buildJsonObject {
            put("cachedBytes", cachedBytes)
            put("wanted", wanted)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("neighbor.hole") { data ->
                    val value = expectLongValue(data, "neighbor.hole")
                    if (value < 0L) invalidShape("neighbor.hole=$value")
                    value
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return holeLegacy(cachedBytes, wanted)
    }

    internal fun holeLegacy(cachedBytes: Long, wanted: Long): Long {
        return (wanted - cachedBytes.coerceAtLeast(0L)).coerceAtLeast(0L)
    }
}
