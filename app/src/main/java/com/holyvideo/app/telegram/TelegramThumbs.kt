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

    fun root(cacheDir: File): File = File(cacheDir, "telegram-thumbs")

    /** One directory per account. A blank id stays in `session` until GetMe returns. */
    fun accountDir(cacheRoot: File, accountId: String): File {
        val safe = accountId.map { ch ->
            if (ch.isLetterOrDigit() || ch == '-' || ch == '_') ch else '_'
        }.joinToString("").ifBlank { "session" }
        return File(cacheRoot, safe).apply { mkdirs() }
    }

    /** Move thumbs written before the account id was known. Other account folders stay. */
    fun adoptLegacy(cacheRoot: File, accountId: String) {
        val dest = accountDir(cacheRoot, accountId)
        cacheRoot.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val target = File(dest, file.name)
            if (!target.exists()) file.renameTo(target) else file.delete()
        }
        val session = File(cacheRoot, "session")
        if (session.isDirectory && session.absolutePath != dest.absolutePath) {
            session.listFiles()?.forEach { file ->
                if (!file.isFile) return@forEach
                val target = File(dest, file.name)
                if (!target.exists()) file.renameTo(target) else file.delete()
            }
            session.delete()
        }
    }

    fun deleteAll(cacheDir: File) {
        root(cacheDir).deleteRecursively()
    }

    /**
     * Copy a finished still beside the mini image, then mark it.
     * A `.part` file is never shown, so a failed copy cannot count as the sharp image.
     */
    fun publishStill(dir: File, mediaKey: String, extension: String, source: File): String? {
        if (!source.isFile || source.length() <= 32L) return null
        dir.mkdirs()
        val dest = destination(dir, mediaKey, extension)
        val part = File(dir, dest.name + ".part")
        part.delete()
        try {
            source.inputStream().use { input -> part.outputStream().use { input.copyTo(it) } }
        } catch (_: Exception) {
            part.delete()
            return null
        }
        if (dest.exists() && !dest.delete()) {
            part.delete()
            return null
        }
        if (!part.renameTo(dest)) {
            part.delete()
            return null
        }
        noteStill(dir, mediaKey)
        dest.setLastModified(System.currentTimeMillis())
        return dest.absolutePath
    }

    fun discardNamed(dir: File, cacheName: String) {
        File(dir, "$cacheName.still").delete()
        listOf("jpg", "png", "webp").forEach { ext ->
            File(dir, "$cacheName.$ext").delete()
            File(dir, "$cacheName.$ext.part").delete()
        }
    }

    fun stage(dir: File, mediaKey: String): ThumbStage {
        val path = existing(dir, mediaKey) ?: return ThumbStage.NONE
        if (File(dir, cacheName(mediaKey) + ".still").isFile) return ThumbStage.STILL
        return if (File(path).length() > MINI_MAX_BYTES) ThumbStage.STILL else ThumbStage.MINI
    }
}
