package com.holyvideo.app.park

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.webkit.WebView
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * Touches only the WebView that is showing the challenge document.
 * The coordinates come from that document's own snapshot, not from HTML parsing.
 */
internal object ParkChallengeInput {
    /**
     * CSS coordinates become view pixels by `viewWidth / viewportWidth`.
     * The two axes have to share that scale, or the touch would miss the box.
     */
    fun locate(
        viewWidth: Int,
        viewHeight: Int,
        viewportWidth: Double,
        viewportHeight: Double,
        cssX: Double,
        cssY: Double,
    ): Pair<Float, Float>? {
        if (viewWidth <= 0 || viewHeight <= 0) return null
        val scale = viewWidth / viewportWidth
        val scaleY = viewHeight / viewportHeight
        if (!listOf(viewportWidth, viewportHeight, cssX, cssY, scale, scaleY).all { it.isFinite() }) return null
        if (scale !in 0.1..10.0 || kotlin.math.abs(scaleY / scale - 1.0) > 0.02) return null
        if (cssX <= 0.0 || cssX >= viewportWidth || cssY <= 0.0 || cssY >= viewportHeight) return null
        return (cssX * scale).toFloat() to (cssY * scale).toFloat()
    }

    suspend fun click(web: WebView): Boolean? {
        if (!web.isAttachedToWindow) return null
        val page = web.url ?: return false
        if (!page.startsWith("https://")) return false
        val width = web.width
        val height = web.height
        val token = eval(web, "window.__parkChallengeInput?.snapshot()?.token ?? ''")
        if (token.isBlank() || token.length > 160) return false
        val raw = eval(web, "JSON.stringify(window.__parkChallengeInput?.snapshot(${JSONObject.quote(token)}, true) ?? null)")
        val data = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return false
        if (data.str("token") != token || data.str("url") != page) return false
        if (!data.str("frame").startsWith("https://challenges.cloudflare.com/")) return false
        val viewportWidth = data.str("width").toDoubleOrNull() ?: return false
        val viewportHeight = data.str("height").toDoubleOrNull() ?: return false
        val cssX = data.str("x").toDoubleOrNull() ?: return false
        val cssY = data.str("y").toDoubleOrNull() ?: return false
        val point = locate(width, height, viewportWidth, viewportHeight, cssX, cssY) ?: return false
        if (!web.isAttachedToWindow || web.url != page || web.width != width || web.height != height) return false
        val down = SystemClock.uptimeMillis()
        val pressed = touch(web, down, MotionEvent.ACTION_DOWN, point.first, point.second)
        val released = touch(web, down, MotionEvent.ACTION_UP, point.first, point.second)
        return pressed && released
    }

    private suspend fun eval(web: WebView, source: String): String = suspendCancellableCoroutine { cont ->
        web.evaluateJavascript(source) { raw ->
            if (!cont.isActive) return@evaluateJavascript
            val text = raw?.trim().orEmpty()
            val unquoted = if (text.length >= 2 && text.startsWith("\"") && text.endsWith("\"")) {
                runCatching { Json.parseToJsonElement(text).jsonPrimitive.content }.getOrDefault(text.trim('"'))
            } else {
                text
            }
            cont.resume(if (unquoted == "null") "" else unquoted)
        }
    }

    private fun touch(web: WebView, start: Long, action: Int, x: Float, y: Float): Boolean {
        val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        return try {
            web.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }
}
