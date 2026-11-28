package com.holyvideo.app.ui.compose

import androidx.compose.ui.graphics.ImageBitmap

/**
 * Finished cover fades, keyed by the Coil cache key and the on-screen size.
 * A newer request for the same key wins; an older bitmap is not published.
 */
internal object CoverFade {
    data class Key(val cacheKey: String, val width: Int, val height: Int, val blurMilli: Int)

    private val images = object : LinkedHashMap<Key, ImageBitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, ImageBitmap>?) = size > 16
    }
    private val tokens = HashMap<Key, Int>()

    fun peek(key: Key): ImageBitmap? = synchronized(this) { images[key] }

    fun begin(key: Key): Int = synchronized(this) {
        val token = (tokens[key] ?: 0) + 1
        tokens[key] = token
        token
    }

    fun publish(key: Key, token: Int, image: ImageBitmap): Boolean = synchronized(this) {
        if (tokens[key] != token) return false
        images[key] = image
        true
    }
}
