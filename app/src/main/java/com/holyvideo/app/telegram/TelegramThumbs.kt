package com.holyvideo.app.telegram

import java.io.File

/**
 * Still previews cached for this install. The catalog keeps chat and message
 * ids; these files are only a display cache and can be missing.
 */
object TelegramThumbs {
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
}
