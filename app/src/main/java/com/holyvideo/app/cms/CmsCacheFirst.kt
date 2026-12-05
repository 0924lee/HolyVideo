package com.holyvideo.app.cms

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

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

    fun retriable(error: Throwable): Boolean {
        if (error is CancellationException) return false
        if (error is CmsError.Timeout || error is CmsError.Network) return true
        if (error is CmsError) return false
        return CmsConnector.recoverable(error)
    }
}
