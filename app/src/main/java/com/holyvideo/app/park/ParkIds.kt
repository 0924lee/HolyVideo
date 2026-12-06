package com.holyvideo.app.park

import java.net.URI

/** A page address is reduced to its last path segment. A slug is left as it is. */
object ParkIds {
    fun work(id: String): String {
        val text = id.trim()
        if (!text.startsWith("http://") && !text.startsWith("https://")) return text
        val path = runCatching { URI(text).rawPath }.getOrNull().orEmpty().trim('/')
        val tail = path.substringAfterLast('/').substringBefore('?')
        return tail.ifBlank { text }
    }
}
