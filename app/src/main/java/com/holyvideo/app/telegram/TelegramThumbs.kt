package com.holyvideo.app.telegram

import java.io.File

/**
 * Still previews cached for this install. The catalog keeps chat and message
 * ids; these files are only a display cache and can be missing.
 */
enum class ThumbStage {
    NONE,
    MINI,
    STILL,
}

object TelegramThumbs {
    /** TDLib minithumbnails are tiny JPEGs. A copied still image is marked, or simply larger. */
    const val MINI_MAX_BYTES = 8L * 1024L

    fun isJpeg(data: ByteArray): Boolean {
        return data.size >= 4 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte()
    }

    fun isStillImage(format: String): Boolean {
        return format == "jpeg" || format == "png" || format == "webp"
    }

    fun cacheName(mediaKey: String): String {
        return mediaKey.map { ch ->
            if (ch.isLetterOrDigit() || ch == '-' || ch == '_') ch else '_'
        }.joinToString("").ifBlank { "preview" }
    }

    fun existing(dir: File, mediaKey: String): String? {
        val name = cacheName(mediaKey)
        return listOf("jpg", "png", "webp")
            .map { File(dir, "$name.$it") }
            .filter { it.isFile && it.length() > 32L }
            .maxByOrNull { it.length() }
            ?.absolutePath
    }

    fun destination(dir: File, mediaKey: String, extension: String): File {
        val ext = extension.lowercase().removePrefix(".")
        return File(dir, cacheName(mediaKey) + "." + ext)
    }

    fun noteStill(dir: File, mediaKey: String) {
        File(dir, cacheName(mediaKey) + ".still").writeBytes(byteArrayOf(1))
    }

    fun stage(dir: File, mediaKey: String): ThumbStage {
        val path = existing(dir, mediaKey) ?: return ThumbStage.NONE
        if (File(dir, cacheName(mediaKey) + ".still").isFile) return ThumbStage.STILL
        return if (File(path).length() > MINI_MAX_BYTES) ThumbStage.STILL else ThumbStage.MINI
    }
}
