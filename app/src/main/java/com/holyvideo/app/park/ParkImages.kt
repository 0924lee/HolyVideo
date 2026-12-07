package com.holyvideo.app.park

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

object ParkStrips {
    data class Strip(val srcY: Int, val dstY: Int, val height: Int)

    /** Horizontal strips stored bottom-to-top. The remainder stays on the first source strip. */
    fun layout(height: Int, segments: Int): List<Strip> {
        if (segments <= 1 || height <= 0) return emptyList()
        val base = height / segments
        val over = height % segments
        return (0 until segments).map { index ->
            val srcY = height - base * (index + 1) - over
            val dstY = base * index + if (index == 0) 0 else over
            val move = base + if (index == 0) over else 0
            Strip(srcY, dstY, move)
        }
    }
}

object ParkImages {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun load(
        cacheRoot: File,
        url: String,
        headers: Map<String, String>,
        decrypt: ParkDecrypt?,
        segments: Int,
        maxEdge: Int,
        preferBrowser: Boolean = false,
        browser: (suspend (String, Map<String, String>) -> ByteArray?)? = null,
    ): Bitmap? {
        val bytes = read(cacheRoot, url, headers, decrypt, preferBrowser, browser) ?: return null
        val bitmap = decode(bytes, maxEdge) ?: return null
        if (segments <= 1) return bitmap
        return unscramble(bitmap, segments)
    }

    private suspend fun read(
        cacheRoot: File,
        url: String,
        headers: Map<String, String>,
        decrypt: ParkDecrypt?,
        preferBrowser: Boolean,
        browser: (suspend (String, Map<String, String>) -> ByteArray?)?,
    ): ByteArray? {
        val file = File(cacheRoot, sha(url + "|" + (decrypt?.key ?: "") + "|" + (decrypt?.iv ?: "") + "|" + preferBrowser))
        if (file.isFile && file.length() > 32) {
            val cached = file.readBytes()
            if (looksLikeImage(cached)) return cached
        }
        val downloaded = obtain(url, headers, preferBrowser, browser) ?: return null
        val plain = if (looksLikeImage(downloaded) || decrypt == null) {
            downloaded
        } else {
            runCatching { ParkCrypto.aesCbcPkcs7(downloaded, decrypt.key, decrypt.iv) }.getOrNull() ?: return null
        }
        if (!looksLikeImage(plain)) return null
        file.parentFile?.mkdirs()
        file.writeBytes(plain)
        return plain
    }

    private suspend fun obtain(
        url: String,
        headers: Map<String, String>,
        preferBrowser: Boolean,
        browser: (suspend (String, Map<String, String>) -> ByteArray?)?,
    ): ByteArray? {
        if (preferBrowser && browser != null) return browser(url, headers)?.takeIf { it.size <= 20 * 1024 * 1024 }
        val direct = fetch(url, headers)
        if (direct != null && looksLikeImage(direct.bytes) && !looksLikeHtml(direct.bytes)) return direct.bytes
        val rejected = direct == null || direct.status == 401 || direct.status == 403 || direct.status == 429 || direct.status == 503 || looksLikeHtml(direct.bytes)
        if (rejected && browser != null) return browser(url, headers)?.takeIf { it.size <= 20 * 1024 * 1024 }
        return direct?.bytes
    }

    private fun fetch(url: String, headers: Map<String, String>): Grab? {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return null
        val builder = Request.Builder().url(url)
        val agent = ParkUserAgent.current()
        if (agent.isNotBlank()) builder.header("User-Agent", agent)
        headers.forEach { (key, value) ->
            if (!key.equals("user-agent", true) && value.isNotBlank()) builder.header(key, value)
        }
        return runCatching {
            client.newCall(builder.build()).execute().use { response ->
                val body = response.body
                val size = body.contentLength()
                if (size > 20L * 1024 * 1024) return@use Grab(response.code, ByteArray(0))
                val bytes = body.bytes()
                if (bytes.size > 20 * 1024 * 1024) Grab(response.code, ByteArray(0)) else Grab(response.code, bytes)
            }
        }.getOrNull()
    }

    private class Grab(val status: Int, val bytes: ByteArray)

    private fun decode(bytes: ByteArray, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        val edge = maxEdge.coerceAtLeast(64)
        while (bounds.outWidth / sample > edge * 2 || bounds.outHeight / sample > edge * 2) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    fun unscramble(source: Bitmap, segments: Int): Bitmap {
        val strips = ParkStrips.layout(source.height, segments)
        if (strips.isEmpty()) return source
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        strips.forEach { strip ->
            if (strip.height <= 0 || strip.srcY < 0) return@forEach
            canvas.drawBitmap(
                source,
                Rect(0, strip.srcY, source.width, strip.srcY + strip.height),
                Rect(0, strip.dstY, source.width, strip.dstY + strip.height),
                null,
            )
        }
        source.recycle()
        return out
    }

    private fun looksLikeImage(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) return true
        if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()) return true
        if (bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte()) return true
        if (bytes[0] == 'R'.code.toByte() && bytes[8] == 'W'.code.toByte()) return true
        return bytes[4] == 'f'.code.toByte() && bytes[5] == 't'.code.toByte() && bytes[6] == 'y'.code.toByte() && bytes[7] == 'p'.code.toByte()
    }

    private fun looksLikeHtml(bytes: ByteArray): Boolean {
        val count = minOf(bytes.size, 64)
        if (count == 0) return false
        val text = bytes.copyOfRange(0, count).toString(Charsets.ISO_8859_1).trimStart().lowercase()
        return text.startsWith("<!doctype") || text.startsWith("<html") || text.startsWith("<head")
    }

    private fun sha(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }
}
