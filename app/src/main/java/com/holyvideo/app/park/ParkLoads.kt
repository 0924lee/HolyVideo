package com.holyvideo.app.park

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException

/**
 * Leaving the current screen cancels the load. That cancellation is not a
 * site failure, and its message must not replace the list. A timed-out page
 * is a real failure and stays visible.
 */
object ParkLoads {
    fun failureMessage(error: Throwable, fallback: String): String? {
        if (error is TimeoutCancellationException) return "页面响应超时"
        if (error is CancellationException) return null
        val text = if (error is ParkException) {
            ParkMessages.format(error.message ?: fallback, error.params, error.status)
        } else {
            error.message
        }
        return text?.takeIf { it.isNotBlank() } ?: fallback
    }
}
