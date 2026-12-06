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
    suspend fun click(web: WebView): Boolean {
        if (!web.isAttachedToWindow) return false
        val page = web.url ?: return false
        if (!page.startsWith("https://")) return false
        val token = eval(web, "window.__parkChallengeInput?.snapshot()?.token ?? ''")
        if (token.isBlank() || token.length > 160) return false
        val raw = eval(web, "JSON.stringify(window.__parkChallengeInput?.snapshot(${JSONObject.quote(token)}, true) ?? null)")
        val data = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return false
        if (data.str("token") != token || data.str("url") != page) return false
        if (!data.str("frame").startsWith("https://challenges.cloudflare.com/")) return false
        val x = data.str("x").toFloatOrNull() ?: return false
        val y = data.str("y").toFloatOrNull() ?: return false
        if (!web.isAttachedToWindow || web.url != page) return false
        val down = SystemClock.uptimeMillis()
        val pressed = touch(web, down, MotionEvent.ACTION_DOWN, x, y)
        val released = touch(web, down, MotionEvent.ACTION_UP, x, y)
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
