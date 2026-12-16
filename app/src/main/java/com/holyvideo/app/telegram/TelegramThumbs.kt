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

data class TelegramThumbEntry(
    val cacheName: String,
    val path: String,
    val stage: ThumbStage,
    val bytes: Long,
    val modified: Long,
)

/**
 * Memory index for the account's thumbnail directory. Bind-time lookups never
 * touch the filesystem: the directory is scanned once on an IO dispatcher and
 * updated whenever this process publishes or evicts a file.
 */
class TelegramThumbIndex {
    private val lock = Any()
    private val entries = HashMap<String, TelegramThumbEntry>()

    @Volatile
    var loaded: Boolean = false
        private set
    @Volatile
    var account: String = ""
        private set

    fun get(mediaKey: String): TelegramThumbEntry? =
        synchronized(lock) { entries[TelegramThumbs.cacheName(mediaKey)] }

    fun getName(cacheName: String): TelegramThumbEntry? =
        synchronized(lock) { entries[cacheName] }

    fun entries(): List<TelegramThumbEntry> =
        synchronized(lock) { entries.values.toList() }

    fun replace(accountName: String, map: Map<String, TelegramThumbEntry>) {
        synchronized(lock) {
            entries.clear()
            entries.putAll(map)
            account = accountName
            loaded = true
        }
    }

    fun put(entry: TelegramThumbEntry) {
        synchronized(lock) {
            val previous = entries[entry.cacheName]
            if (entry.stage == ThumbStage.MINI && previous?.stage == ThumbStage.STILL) return
            entries[entry.cacheName] = entry
        }
    }

    fun putFor(accountName: String, entry: TelegramThumbEntry) {
        synchronized(lock) {
            if (account != accountName) return
            val previous = entries[entry.cacheName]
            if (entry.stage == ThumbStage.MINI && previous?.stage == ThumbStage.STILL) return
            entries[entry.cacheName] = entry
        }
    }

    fun touch(mediaKey: String, now: Long) {
        val name = TelegramThumbs.cacheName(mediaKey)
        synchronized(lock) {
            val old = entries[name] ?: return
            if (old.stage == ThumbStage.STILL) entries[name] = old.copy(modified = now)
        }
    }

    fun remove(mediaKey: String) {
        val name = TelegramThumbs.cacheName(mediaKey)
        synchronized(lock) { entries.remove(name) }
    }

    fun removeName(name: String) {
        synchronized(lock) { entries.remove(name) }
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
            loaded = false
            account = ""
        }
    }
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

    /**
     * One directory scan for the whole account. A later still replaces the
     * mini at the same cache name; if both extensions were left by an older
     * build, the largest file wins just like [existing].
     */
    fun scan(dir: File): Map<String, TelegramThumbEntry> {
        val files = dir.listFiles() ?: return emptyMap()
        val markers = HashSet<String>()
        val largest = HashMap<String, File>()
        for (file in files) {
            if (!file.isFile) continue
            val name = file.name
            if (name.endsWith(".still")) {
                if (file.length() > 0L) markers += name.removeSuffix(".still")
                continue
            }
            val ext = file.extension.lowercase()
            if (ext != "jpg" && ext != "png" && ext != "webp") continue
            val base = file.nameWithoutExtension
            val previous = largest[base]
            if (previous == null || file.length() > previous.length()) largest[base] = file
        }
        val out = HashMap<String, TelegramThumbEntry>(largest.size)
        for ((name, file) in largest) {
            if (file.length() <= 32L) continue
            val stage = if (name in markers || file.length() > MINI_MAX_BYTES) ThumbStage.STILL else ThumbStage.MINI
            out[name] = TelegramThumbEntry(
                cacheName = name,
                path = file.absolutePath,
                stage = stage,
                bytes = file.length(),
                modified = file.lastModified(),
            )
        }
        return out
    }

    /** Moves the old cacheDir thumbnails into durable, account-scoped storage. */
    fun migrateRoot(oldRoot: File, newRoot: File) {
        if (oldRoot.absolutePath == newRoot.absolutePath || !oldRoot.isDirectory) return
        moveTree(oldRoot, newRoot)
    }

    private fun moveTree(source: File, target: File) {
        if (source.isDirectory) {
            if (!target.exists()) target.mkdirs()
            source.listFiles()?.forEach { child -> moveTree(child, File(target, child.name)) }
            if (source.listFiles()?.isEmpty() != false) source.delete()
            return
        }
        if (!source.isFile) return
        target.parentFile?.mkdirs()
        if (target.exists()) {
            source.delete()
        } else if (!source.renameTo(target)) {
            if (runCatching { source.copyTo(target, overwrite = false) }.isSuccess) source.delete()
        }
    }

    fun noteStill(dir: File, mediaKey: String) {
        File(dir, cacheName(mediaKey) + ".still").writeBytes(byteArrayOf(1))
    }

    fun root(cacheDir: File): File = File(cacheDir, "telegram-thumbs")

    fun accountName(accountId: String): String {
        return accountId.map { ch ->
            if (ch.isLetterOrDigit() || ch == '-' || ch == '_') ch else '_'
        }.joinToString("").ifBlank { "session" }
    }

    /** One directory per account. A blank id stays in `session` until GetMe returns. */
    fun accountDir(cacheRoot: File, accountId: String): File {
        return File(cacheRoot, accountName(accountId)).apply { mkdirs() }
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
        val name = cacheName(mediaKey)
        listOf("jpg", "png", "webp").forEach { ext ->
            if (ext != dest.extension.lowercase()) {
                File(dir, "$name.$ext").delete()
                File(dir, "$name.$ext.part").delete()
            }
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
