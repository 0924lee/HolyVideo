package com.holyvideo.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class PlaybackDebugLogTest {
    private val version = appVersion()
    private val info = DebugExportInfo(
        versionName = version.first,
        versionCode = version.second,
        manufacturer = "OnePlus",
        model = "PJZ110",
        androidRelease = "17",
    )

    @Test
    fun crashStackIsStoredWithoutTheMessage() {
        val dir = File("build/tmp-crash-log-${System.nanoTime()}").apply { mkdirs() }
        val log = PlaybackDebugLog(
            clock = { "2026-11-22 19:50:07.645" },
            store = DebugLogFiles(dir),
            writer = Executor { command -> command.run() },
        )
        log.enabled = true
        log.crash("main", IllegalStateException("https://video.example/a.mp4?auth_token=SECRETVALUE caption"))
        val text = File(dir, "playback-debug.log").readText()
        assertTrue(text.contains("crash"))
        assertTrue(text.contains("IllegalStateException"))
        assertTrue(text.contains("2026-11-22 19:50:07.645"))
        assertFalse(text.contains("https://"))
        assertFalse(text.contains("SECRETVALUE"))
        assertFalse(text.contains("caption"))
        assertTrue(text.contains("crash-frame"))
        log.enabled = false
        log.crash("main", IllegalStateException("should-stay-out"))
        assertEquals(text, File(dir, "playback-debug.log").readText())
    }

    @Test
    fun closedSwitchWritesNothing() {
        val log = PlaybackDebugLog(clock = { "2026-11-22 08:00:00.000" })
        log.note("secret-event", "url" to "https://video.twimg.com/a.mp4?auth_token=SECRETVALUE")
        assertEquals(0, log.lineCount())
        val text = log.export(info)
        assertFalse(text.contains("secret-event"))
        assertFalse(text.contains("SECRETVALUE"))
        assertTrue(text.contains("events: none"))
        assertTrue(text.contains("logging: off"))
    }

    @Test
    fun exportIsReadableAndOmitsForbiddenFields() {
        val log = PlaybackDebugLog(clock = { "2026-11-22 13:05:09.010" })
        log.enabled = true
        log.note(
            "warm-start",
            "url" to "https://video.twimg.com/ext_tw_video/123/pu/vid/avc1/720x720/abc.mp4?auth_token=SECRETVALUE&ct0=csrfvalue",
        )
        log.note("telegram-prepare", "url" to "holyvideo-tg://99?token=abc")
        log.note("error", "phone" to "13800138000", "hash" to "api_hash=deadbeef")
        log.note("playing-state", "clip" to "18880001", "meaning" to "playback-state-not-a-rendered-frame")
        val text = log.export(info)
        assertTrue(text.contains("HolyVideo debug log"))
        assertTrue(text.contains("version: ${version.first} (${version.second})"))
        assertTrue(text.contains("kept: on-device"))
        assertTrue(text.contains("upload: none"))
        assertTrue(text.contains("device: OnePlus PJZ110"))
        assertTrue(text.contains("android: 17"))
        assertTrue(text.contains("timezone: Asia/Shanghai"))
        assertTrue(text.contains("2026-11-22 13:05:09.010 playing-state"))
        assertTrue(text.contains("playback-state-not-a-rendered-frame"))
        assertTrue(text.contains("https://video.twimg.com/ext_tw_video/123/pu/vid/avc1/720x720/abc.mp4"))
        assertFalse(text.contains("SECRETVALUE"))
        assertFalse(text.contains("csrfvalue"))
        assertFalse(text.contains("auth_token"))
        assertFalse(text.contains("ct0"))
        assertFalse(text.contains("holyvideo-tg"))
        assertFalse(text.contains("13800138000"))
        assertFalse(text.contains("deadbeef"))
        assertFalse(text.contains("api_hash"))
        assertFalse(text.contains("?"))
    }

    @Test
    fun shanghaiClockUsesUtcPlusEight() {
        assertEquals("1970-01-01 08:00:00.000", PlaybackDebugLog.formatShanghai(0))
    }

    @Test
    fun linesRotateAtTheCap() {
        val log = PlaybackDebugLog(clock = { "2026-11-22 08:00:00.000" }, maxLines = 3)
        log.enabled = true
        log.note("e", "n" to "0")
        log.note("e", "n" to "1")
        log.note("e", "n" to "2")
        log.note("e", "n" to "3")
        assertEquals(3, log.lineCount())
        val saved = log.snapshot().joinToString("\n")
        assertFalse(saved.contains("n=0"))
        assertTrue(saved.contains("n=3"))
    }

    @Test
    fun oneOversizedLineIsCut() {
        val log = PlaybackDebugLog(
            clock = { "2026-11-22 08:00:00.000" },
            maxChars = 60,
            maxLineChars = 60,
        )
        log.enabled = true
        val tail = "TAILMARKER_SHOULD_BE_GONE"
        log.note("event", "blob" to "A".repeat(5_000) + tail)
        val line = log.snapshot().single()
        assertTrue(line.length <= 60)
        assertFalse(line.contains(tail))
        assertFalse(log.export(info).contains(tail))
    }

    @Test
    fun defaultCapKeepsFourHundredLines() {
        val log = PlaybackDebugLog(clock = { "2026-11-22 08:00:00.000" })
        log.enabled = true
        val total = PlaybackDebugLog.MAX_LINES + 1
        repeat(total) { index -> log.note("e", "n" to "i$index") }
        assertEquals(PlaybackDebugLog.MAX_LINES, log.lineCount())
        val saved = log.snapshot()
        assertFalse(saved.first().contains("n=i0"))
        assertTrue(saved.last().contains("n=i${PlaybackDebugLog.MAX_LINES}"))
    }

    @Test
    fun disabledSwitchDoesNotTouchTheFile() {
        val dir = tempDir()
        val files = DebugLogFiles(dir, maxFileBytes = 2_000)
        val log = PlaybackDebugLog(clock = { "2026-11-22 08:00:00.000" }, store = files)
        log.note("secret-event", "url" to "https://video.twimg.com/a.mp4?auth_token=SECRETVALUE")
        assertEquals(0, log.lineCount())
        assertEquals(0L, files.bytesOnDisk())
        log.enabled = true
        log.note("playing-state", "meaning" to "playback-state-not-a-rendered-frame")
        val kept = files.bytesOnDisk()
        assertTrue(kept > 0L)
        log.enabled = false
        log.note("rendered-frame", "clip" to "after-off")
        assertEquals(kept, files.bytesOnDisk())
        val text = log.export(info)
        assertTrue(text.contains("playing-state"))
        assertFalse(text.contains("after-off"))
        assertFalse(text.contains("SECRETVALUE"))
    }

    @Test
    fun newProcessReadsTheSameFile() {
        val dir = tempDir()
        val clock = { "2026-11-22 13:05:09.010" }
        val first = PlaybackDebugLog(clock = clock, store = DebugLogFiles(dir, maxFileBytes = 8_000))
        first.enabled = true
        first.note("playing-state", "meaning" to "playback-state-not-a-rendered-frame")
        first.note("rendered-frame", "clip" to "18880001")
        first.note("slot-promotion", "reprepare" to "false")
        first.note("slot-fallback", "reason" to "no-slot")
        first.note(
            "x-bytes",
            "url" to "https://video.twimg.com/ext_tw_video/123/pu/vid/avc1/720x720/abc.mp4?auth_token=SECRETVALUE",
        )
        val second = PlaybackDebugLog(clock = clock, store = DebugLogFiles(dir, maxFileBytes = 8_000))
        assertFalse(second.enabled)
        val text = second.export(info)
        assertTrue(text.contains("2026-11-22 13:05:09.010 playing-state"))
        assertTrue(text.contains("playback-state-not-a-rendered-frame"))
        assertTrue(text.contains("2026-11-22 13:05:09.010 rendered-frame"))
        assertTrue(text.contains("slot-promotion"))
        assertTrue(text.contains("reprepare=false"))
        assertTrue(text.contains("slot-fallback"))
        assertTrue(text.contains("reason=no-slot"))
        assertTrue(text.contains("x-bytes"))
        assertTrue(text.contains("https://video.twimg.com/ext_tw_video/123/pu/vid/avc1/720x720/abc.mp4"))
        assertFalse(text.contains("SECRETVALUE"))
        assertFalse(text.contains("?"))
        val rendered = text.lineSequence().first { it.contains(" rendered-frame ") }
        assertFalse(rendered.contains("playback-state-not-a-rendered-frame"))
        second.enabled = false
        val before = DebugLogFiles(dir, maxFileBytes = 8_000).bytesOnDisk()
        second.note("slot-promotion", "late" to "no")
        assertEquals(before, DebugLogFiles(dir, maxFileBytes = 8_000).bytesOnDisk())
    }

    @Test
    fun diskStaysWithinTwoFiles() {
        val dir = tempDir()
        val files = DebugLogFiles(dir, maxFileBytes = 100)
        val log = PlaybackDebugLog(clock = { "2026-11-22 08:00:00.000" }, store = files, maxLines = 50)
        log.enabled = true
        log.note("e", "n" to "FIRST")
        repeat(18) { index -> log.note("e", "n" to "m$index") }
        log.note("e", "n" to "LAST")
        assertTrue(files.bytesOnDisk() <= 200L)
        val reloaded = PlaybackDebugLog(clock = { "2026-11-22 08:00:00.000" }, store = DebugLogFiles(dir, maxFileBytes = 100))
        val saved = reloaded.snapshot().joinToString("\n")
        assertTrue(saved.contains("n=LAST"))
        assertFalse(saved.contains("n=FIRST"))
    }

    @Test
    fun exportFileMatchesSnapshotAndVersion() {
        val dir = tempDir()
        val log = PlaybackDebugLog(clock = { "2026-11-22 13:05:09.010" }, store = DebugLogFiles(dir))
        log.enabled = true
        log.note("rendered-frame", "clip" to "1")
        log.note("playing-state", "meaning" to "playback-state-not-a-rendered-frame")
        val text = log.export(info)
        val share = File(dir, "share")
        val file = DebugLogShare.writeExport(share, text)
        assertEquals(DebugLogShare.FILE_NAME, file.name)
        assertEquals(text, file.readText(Charsets.UTF_8))
        assertFalse(File(share, "${DebugLogShare.FILE_NAME}.tmp").exists())
        assertTrue(file.readText().contains("version: ${version.first} (${version.second})"))
        assertTrue(file.readText().contains("rendered-frame"))
        assertTrue(file.readText().contains("playing-state"))
        assertTrue(file.readText().contains("upload: none"))
        val message = com.holyvideo.app.catalog.DocumentSave.savedMessage("primary:Download/holyvideo-debug-log.txt")
        assertEquals("已保存到 Download/holyvideo-debug-log.txt", message)
        assertFalse(message.contains(text))
        assertFalse(message.contains("rendered-frame"))
    }

    @Test
    fun noteReturnsBeforeDiskFinishes() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val store = object : DebugLogStore {
            override fun load(): List<String> = emptyList()
            override fun append(line: String) {
                entered.countDown()
                assertTrue(release.await(2, TimeUnit.SECONDS))
            }
        }
        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "debug-log-test").apply { isDaemon = true }
        }
        try {
            val log = PlaybackDebugLog(store = store, writer = executor)
            log.enabled = true
            val started = System.nanoTime()
            log.note("rendered-frame", "clip" to "1")
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            assertTrue(elapsedMs < 500)
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            release.countDown()
            assertTrue(log.flush())
        } finally {
            executor.shutdownNow()
        }
    }

    private fun tempDir(): File {
        val root = System.getProperty("java.io.tmpdir") ?: "tmp"
        return File(root, "holyvideo-debug-${System.nanoTime()}").apply { mkdirs() }
    }

    private fun appVersion(): Pair<String, Long> {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(5) {
            val current = dir ?: return@repeat
            val nested = File(current, "app/build.gradle.kts")
            val local = File(current, "build.gradle.kts")
            val file = when {
                nested.isFile -> nested
                local.isFile && local.readText().contains("versionName") -> local
                else -> null
            }
            if (file != null) {
                val text = file.readText()
                val name = Regex("""versionName\s*=\s*"([^"]+)"""").find(text)!!.groupValues[1]
                val code = Regex("""versionCode\s*=\s*(\d+)""").find(text)!!.groupValues[1].toLong()
                return name to code
            }
            dir = current.parentFile
        }
        error("app version not found from ${System.getProperty("user.dir")}")
    }
}
