package com.holyvideo.app.park

import java.net.URI

/**
 * Decides when a browser document is the page a source asked for, and splits
 * large responses into pieces the WebView bridge can carry.
 *
 * Android delivers evaluateJavascript results through a binder transaction.
 * A MissAV watch page, and some ranking pages, are bigger than that, so the
 * packed playlist or the listing is cut off while a smaller page still arrives.
 */
object ParkDocument {
    const val INLINE_BODY = 64_000
    const val CHUNK = 80_000
    const val MAX_HTML = 4_000_000
    const val MAX_BINARY_TEXT = 28_000_000

    fun chunks(text: String, maxChars: Int = MAX_HTML): List<String> {
        if (text.length > maxChars) throw ParkException("响应过大", "NETWORK")
        if (text.isEmpty()) return emptyList()
        return text.chunked(CHUNK)
    }

    fun assemble(parts: List<String>, maxChars: Int = MAX_HTML): String {
        var size = 0
        parts.forEach { size += it.length }
        if (size > maxChars) throw ParkException("响应过大", "NETWORK")
        return parts.joinToString("")
    }

    fun challenge(title: String, sample: String): Boolean {
        val text = (title + "\n" + sample.take(12_000)).lowercase()
        return "challenges.cloudflare.com" in text || "cf-challenge" in text || "_cf_chl_opt" in text ||
            "just a moment" in text || "attention required" in text
    }

    /**
     * A finished document is usable. A page that keeps loading players can stay
     * interactive; two stable reads of a real body are enough to hand it over.
     */
    fun accept(readyState: String, length: Int, stablePolls: Int, challenged: Boolean): Boolean {
        if (challenged || length < 200 || stablePolls < 1) return false
        if (readyState == "complete") return true
        return stablePolls >= 2 && length >= 1_500 && readyState == "interactive"
    }

    /**
     * LeePark hands a document over once the body is real and has stayed on
     * that page for about half a second. It does not wait for readyState.
     * A listing can stay "loading" while scripts keep running, even though
     * the server-rendered cards are already in the document. Waiting for
     * complete is what left the source home spinning.
     */
    @Suppress("UNUSED_PARAMETER")
    fun settled(readyState: String, length: Int, heldMs: Long, challenged: Boolean): Boolean {
        if (challenged || length < 200 || heldMs < 500) return false
        return true
    }

    fun sameHost(left: String, right: String): Boolean {
        val a = host(left)
        val b = host(right)
        if (a.isBlank() || b.isBlank()) return false
        return a == b || a.endsWith(".$b") || b.endsWith(".$a")
    }

    /** Same path after Cloudflare's challenge query is ignored. */
    fun sameDocument(requested: String, actual: String): Boolean {
        if (!sameHost(requested, actual)) return false
        return pathOf(requested) == pathOf(actual)
    }

    private fun host(url: String): String {
        return runCatching { URI(url.trim()).host?.lowercase().orEmpty() }.getOrDefault("")
    }

    private fun pathOf(url: String): String {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return ""
        val path = (uri.path ?: "/").trimEnd('/').ifBlank { "/" }
        val query = uri.rawQuery
            ?.split("&")
            ?.filter { it.isNotBlank() && !it.startsWith("__cf_chl_") }
            ?.sorted()
            ?.joinToString("&")
            .orEmpty()
        return if (query.isBlank()) path else "$path?$query"
    }
}
