package com.holyvideo.app.player

import java.io.File
import java.io.FileOutputStream
import java.io.SyncFailedException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class DebugExportInfo(
    val versionName: String,
    val versionCode: Long,
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
)

internal interface DebugLogStore {
    fun load(): List<String>
    fun append(line: String)
}

/**
 * Recent playback notes. [enabled] defaults to false and [note] returns
 * before it queues a line, so a closed switch does not write memory or disk.
 * A store keeps the sanitized lines in the app's private files. [note] only
 * queues that write. Export is a plain-text snapshot: secrets, query strings,
 * and Telegram stream URLs are stripped.
 */
internal class PlaybackDebugLog(
    private val clock: () -> String = { formatShanghai(System.currentTimeMillis()) },
    private val maxLines: Int = MAX_LINES,
    private val maxChars: Int = MAX_CHARS,
    private val maxLineChars: Int = MAX_LINE_CHARS,
    private val store: DebugLogStore? = null,
    private val writer: Executor = Executor { command -> command.run() },
) {
    @Volatile
    var enabled: Boolean = false

    private val lock = Any()
    private val lines = ArrayDeque<String>()

    init {
        if (store != null) {
            enqueue {
                val loaded = try {
                    store.load()
                } catch (_: Exception) {
                    emptyList()
                }
                synchronized(lock) {
                    lines.clear()
                    for (saved in loaded) lines.addLast(capLine(saved))
                    trimLocked()
                }
            }
        }
    }

    fun note(event: String, vararg fields: Pair<String, String>) {
        if (!enabled) return
        val copy = fields.toList()
        enqueue {
            val line = format(event, copy)
            synchronized(lock) {
                lines.addLast(line)
                trimLocked()
            }
            try {
                store?.append(line)
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Writes on the crashing thread. The background writer may not run again
     * before the process exits. The message is omitted so a caption or URL
     * inside it is not stored.
     */
    fun crash(threadName: String, error: Throwable) {
        if (!enabled) return
        val written = ArrayList<String>(28)
        written += format(
            "crash",
            listOf("thread" to threadName.take(40), "type" to error.javaClass.simpleName),
        )
        for (frame in error.stackTrace.take(24)) {
            val at = "${frame.className.substringAfterLast('.')}.${frame.methodName}:${frame.lineNumber}"
            written += format("crash-frame", listOf("at" to at))
        }
        val cause = error.cause
        if (cause != null) {
            written += format("crash-cause", listOf("type" to cause.javaClass.simpleName))
        }
        synchronized(lock) {
            for (line in written) lines.addLast(line)
            trimLocked()
        }
        for (line in written) {
            try {
                store?.append(line)
            } catch (_: Exception) {
            }
        }
    }

    private fun format(event: String, fields: List<Pair<String, String>>): String {
        val safeEvent = sanitize(event).ifBlank { "event" }
        val body = fields.joinToString(" ") { (key, value) ->
            "${sanitizeKey(key)}=${sanitize(value)}"
        }
        val raw = if (body.isEmpty()) "${clock()} $safeEvent" else "${clock()} $safeEvent $body"
        return capLine(scrubLine(raw))
    }

    fun lineCount(): Int = synchronized(lock) { lines.size }

    fun snapshot(): List<String> = synchronized(lock) { lines.toList() }

    fun flush(timeoutMs: Long = 1_000): Boolean {
        val done = CountDownLatch(1)
        val queued = enqueue { done.countDown() }
        if (!queued) return false
        return done.await(timeoutMs, TimeUnit.MILLISECONDS)
    }

    fun export(info: DebugExportInfo): String {
        val box = AtomicReference<String>()
        val done = CountDownLatch(1)
        val queued = enqueue {
            box.set(render(info))
            done.countDown()
        }
        if (!queued || !done.await(5, TimeUnit.SECONDS)) return render(info)
        return box.get() ?: render(info)
    }

    private fun render(info: DebugExportInfo): String {
        val copy = synchronized(lock) { lines.toList() }
        val header = buildString {
            appendLine("HolyVideo debug log")
            appendLine("version: ${sanitize(info.versionName)} (${info.versionCode})")
            appendLine("device: ${sanitize(info.manufacturer)} ${sanitize(info.model)}")
            appendLine("android: ${sanitize(info.androidRelease)}")
            appendLine("timezone: Asia/Shanghai")
            appendLine("kept: on-device")
            appendLine("upload: none")
            appendLine("logging: ${if (enabled) "on" else "off"}")
            if (copy.isEmpty()) appendLine("events: none")
        }
        val body = if (copy.isEmpty()) "" else copy.joinToString("\n")
        return (header + body).lineSequence().map { scrubLine(it) }.joinToString("\n")
    }

    private fun enqueue(block: () -> Unit): Boolean {
        return try {
            writer.execute {
                try {
                    block()
                } catch (_: Exception) {
                }
            }
            true
        } catch (_: RejectedExecutionException) {
            false
        }
    }

    private fun trimLocked() {
        while (lines.size > maxLines) lines.removeFirst()
        var chars = 0
        for (saved in lines) chars += saved.length + 1
        while (lines.size > 1 && chars > maxChars) {
            chars -= lines.removeFirst().length + 1
        }
        if (lines.size == 1 && lines.first().length > maxChars) {
            lines.addLast(lines.removeFirst().take(maxChars))
        }
    }

    private fun capLine(line: String): String {
        val limit = minOf(maxLineChars, maxChars).coerceAtLeast(0)
        if (line.length <= limit) return line
        return line.take(limit)
    }

    companion object {
        const val MAX_LINES = 400
        const val MAX_CHARS = 120_000
        const val MAX_LINE_CHARS = 512
        private val SHANGHAI: ZoneId = ZoneId.of("Asia/Shanghai")
        private val FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
        private val SECRET = Regex(
            "(?i)(api[_-]?hash|auth[_-]?token|access[_-]?token|ct0|session[_-]?id)[=:]?\\S*|bearer\\s+\\S+|\\b1[3-9]\\d{9}\\b",
        )
        private val USERINFO = Regex("(?i)(https?://)[^/\\s@]+@")

        fun formatShanghai(epochMs: Long): String {
            return FORMAT.format(Instant.ofEpochMilli(epochMs).atZone(SHANGHAI))
        }

        fun sanitize(value: String): String {
            var text = value.replace('\n', ' ').replace('\r', ' ').trim()
            if (text.startsWith("holyvideo-tg:") || text.startsWith("holyvideo-tg://")) return "redacted"
            text = com.holyvideo.app.pikpak.PikPakSecrets.redact(text)
            text = USERINFO.replace(text, "$1")
            val query = text.indexOf('?')
            val fragment = text.indexOf('#')
            val cut = listOf(query, fragment).filter { it >= 0 }.minOrNull()
            if (cut != null && (text.startsWith("http://") || text.startsWith("https://"))) {
                text = text.substring(0, cut)
            }
            text = SECRET.replace(text, "redacted")
            return text.take(180)
        }

        private fun sanitizeKey(key: String): String {
            val clean = key.replace(Regex("[^A-Za-z0-9_-]"), "")
            return clean.ifBlank { "field" }
        }

        private fun scrubLine(line: String): String {
            val redacted = com.holyvideo.app.pikpak.PikPakSecrets.redact(line)
            if (redacted == line && !SECRET.containsMatchIn(line) && !line.contains("holyvideo-tg:")) return line
            return SECRET.replace(redacted.replace("holyvideo-tg:", "redacted:"), "redacted")
        }
    }
}

internal class DebugLogFiles(
    private val directory: File,
    private val maxFileBytes: Int = PlaybackDebugLog.MAX_CHARS,
) : DebugLogStore {
    private val active = File(directory, "playback-debug.log")
    private val older = File(directory, "playback-debug.log.1")

    override fun load(): List<String> {
        val out = ArrayList<String>()
        for (file in listOf(older, active)) {
            if (!file.isFile) continue
            val text = try {
                file.readText(Charsets.UTF_8)
            } catch (_: Exception) {
                continue
            }
            for (raw in text.split('\n')) {
                val line = raw.trimEnd('\r')
                if (line.isNotEmpty()) out.add(line)
            }
        }
        return out
    }

    override fun append(line: String) {
        val payload = line.toByteArray(Charsets.UTF_8)
        val extra = payload.size + 1
        if (extra > maxFileBytes) return
        directory.mkdirs()
        if (active.isFile && active.length() + extra > maxFileBytes) rotate()
        FileOutputStream(active, true).use { out ->
            out.write(payload)
            out.write('\n'.code)
            out.flush()
            try {
                out.getFD().sync()
            } catch (_: SyncFailedException) {
            }
        }
    }

    fun bytesOnDisk(): Long {
        return listOf(active, older).sumOf { file -> if (file.isFile) file.length() else 0L }
    }

    private fun rotate() {
        if (older.exists() && !older.delete()) {
            active.writeText("")
            return
        }
        if (active.exists() && !active.renameTo(older)) {
            active.writeText("")
        }
    }
}

object DebugLogShare {
    const val CACHE_DIR = "debug-share"
    const val FILE_NAME = "holyvideo-debug-log.txt"

    fun writeExport(directory: File, text: String): File {
        directory.mkdirs()
        val target = File(directory, FILE_NAME)
        val tmp = File(directory, "$FILE_NAME.tmp")
        synchronized(this) {
            tmp.writeText(text, Charsets.UTF_8)
            if (target.exists() && !target.delete()) {
                target.writeText(text, Charsets.UTF_8)
                tmp.delete()
                return target
            }
            if (!tmp.renameTo(target)) {
                target.writeText(text, Charsets.UTF_8)
                tmp.delete()
            }
        }
        return target
    }
}

internal object PlaybackDebug {
    private val io: Executor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "holyvideo-debug-log").apply { isDaemon = true }
    }
    @Volatile
    private var crashHookInstalled: Boolean = false

    @Volatile
    var log: PlaybackDebugLog = PlaybackDebugLog()
        private set

    fun install(directory: File) {
        log = PlaybackDebugLog(store = DebugLogFiles(directory), writer = io)
        installCrashHook()
    }

    private fun installCrashHook() {
        if (crashHookInstalled) return
        crashHookInstalled = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                log.crash(thread.name, error)
            } catch (_: Throwable) {
            }
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    fun note(event: String, vararg fields: Pair<String, String>) {
        log.note(event, *fields)
    }
}
