package com.holyvideo.app.shell

import android.util.Log
import java.io.File
import java.io.Writer
import java.util.Locale

/**
 * Debug-only trace of shell frames. The lines are times and a translation.
 * They do not include accounts, titles, paths, or cover text.
 */
internal class ShellFrameLog(private val file: File) {
    private val openedAt = android.os.SystemClock.uptimeMillis()
    private var writer: Writer? = null
    private var lines = 0
    private var slides = 0
    private var closed = false

    fun onSlide() {
        if (!accept()) return
        slides += 1
        if (slides > MAX_SLIDES) {
            close()
            return
        }
        write("slide $slides")
    }

    fun onFrame(sample: ShellFrameSample) {
        if (!accept()) return
        write(
            String.format(
                Locale.US,
                "uptimeMs=%d idealMs=%.2f actualMs=%.2f lateMs=%.2f stepMs=%d droppedMs=%d x=%.1f",
                sample.uptimeMs,
                sample.idealMs,
                sample.actualMs,
                sample.lateMs,
                sample.stepMs,
                sample.droppedMs,
                sample.x,
            ),
        )
    }

    private fun accept(): Boolean {
        if (closed) return false
        if (android.os.SystemClock.uptimeMillis() - openedAt > WINDOW_MS || lines >= MAX_LINES) {
            close()
            return false
        }
        return true
    }

    private fun write(line: String) {
        Log.d(TAG, line)
        runCatching {
            val out = writer ?: file.bufferedWriter().also {
                writer = it
                it.appendLine("# columns: uptimeMs idealMs actualMs lateMs stepMs droppedMs x")
            }
            out.appendLine(line)
            out.flush()
            lines += 1
        }
        if (lines >= MAX_LINES) close()
    }

    fun close() {
        if (closed) return
        closed = true
        runCatching { writer?.close() }
        writer = null
    }

    companion object {
        const val TAG = "HolyVideoShell"
        const val FILE_NAME = "shell-frames.txt"
        const val WINDOW_MS = 15_000L
        const val MAX_SLIDES = 8
        const val MAX_LINES = 480
    }
}

internal data class ShellFrameSample(
    val uptimeMs: Long,
    val idealMs: Float,
    val actualMs: Float,
    val lateMs: Float,
    val stepMs: Long,
    val droppedMs: Long,
    val x: Float,
)
