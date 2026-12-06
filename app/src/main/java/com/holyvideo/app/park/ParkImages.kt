package com.holyvideo.app.park

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import com.holyvideo.app.cms.CmsHeaderPolicy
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

    fun load(
        cacheRoot: File,
        url: String,
        headers: Map<String, String>,
        decrypt: ParkDecrypt?,
        segments: Int,
        maxEdge: Int,
    ): Bitmap? {
        val bytes = read(cacheRoot, url, headers, decrypt) ?: return null
        val bitmap = decode(bytes, maxEdge) ?: return null
        if (segments <= 1) return bitmap
        return unscramble(bitmap, segments)
    }

    private fun read(cacheRoot: File, url: String, headers: Map<String, String>, decrypt: ParkDecrypt?): ByteArray? {
        val file = File(cacheRoot, sha(url + "|" + (decrypt?.key ?: "") + "|" + (decrypt?.iv ?: "")))
        if (file.isFile && file.length() > 32) {
            val cached = file.readBytes()
            if (looksLikeImage(cached) || decrypt == null) return cached
        }
        val downloaded = fetch(url, headers) ?: return null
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

    private fun fetch(url: String, headers: Map<String, String>): ByteArray? {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return null
        val builder = Request.Builder().url(url).header("User-Agent", CmsHeaderPolicy.USER_AGENT)
        headers.forEach { (key, value) ->
            if (!key.equals("user-agent", true) && value.isNotBlank()) builder.header(key, value)
        }
        return runCatching {
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body
                val size = body.contentLength()
                if (size > 20L * 1024 * 1024) return@use null
                val bytes = body.bytes()
                if (bytes.size > 20 * 1024 * 1024) null else bytes
            }
        }.getOrNull()
    }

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
        val riff = bytes[0] == 'R'.code.toByte() && bytes[8] == 'W'.code.toByte()
        return riff
    }

    private fun sha(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }
}
