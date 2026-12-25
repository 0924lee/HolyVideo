package com.holyvideo.app.cms

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectBooleanValue
import com.holyvideo.app.business.strictMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.holyvideo.app.business.HostBusinessCaller

/**
 * A fresh cache is shown at once. The network refresh follows, and a failed
 * refresh leaves the cached value on screen. A manual refresh passes no cache.
 * An expired row is not passed in, so the caller still waits for the network.
 */
internal object CmsCacheFirst {
    fun <T> updates(cached: T?, load: suspend () -> T): Flow<T> = flow {
        if (cached != null) {
            emit(cached)
            try {
                emit(load())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
            }
        } else {
            emit(load())
        }
    }
}

/** One extra attempt for an idempotent GET that failed before a response body. */
internal object IdempotentRetry {
    const val ATTEMPTS = 2

    fun <T> get(block: () -> T): T {
        var last: Exception? = null
        repeat(ATTEMPTS) { index ->
            try {
                return block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                last = error
                if (!retriable(error) || index == ATTEMPTS - 1) throw error
            }
        }
        throw last ?: IllegalStateException("retry")
    }

    fun retriable(error: Throwable, caller: HostBusinessCaller = HostBusinessNative): Boolean {
        if (caller === HostBusinessNative) return retriableLegacy(error)
        val cancellation = error is CancellationException
        val timeout = error is CmsError.Timeout
        val network = error is CmsError.Network
        val cmsError = error is CmsError
        val recoverable = if (cancellation || timeout || network || cmsError) {
            false
        } else {
            CmsConnector.recoverable(error)
        }
        when (val result = caller.call("cmsCacheFirst.retriable", buildJsonObject {
            put("cancellation", cancellation)
            put("timeout", timeout)
            put("network", network)
            put("cmsError", cmsError)
            put("recoverable", recoverable)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsCacheFirst.retriable") {
                    expectBooleanValue(it, "cmsCacheFirst.retriable")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return retriableLegacy(error)
    }

    internal fun retriableLegacy(error: Throwable): Boolean {
        if (error is CancellationException) return false
        if (error is CmsError.Timeout || error is CmsError.Network) return true
        if (error is CmsError) return false
        return CmsConnector.recoverable(error)
    }
}
