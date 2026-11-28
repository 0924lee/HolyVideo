package com.holyvideo.app.update

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference

/**
 * HTTPS-only fetch for the pinned GitHub release host.
 * The app allows cleartext globally; this client does not.
 */
internal class UpdateClient {
    fun readText(url: String): String? {
        val bytes = readLimited(url, UpdateSources.MAX_MANIFEST_CHARS.toLong()) ?: return null
        return runCatching { bytes.toString(Charsets.UTF_8) }.getOrNull()
    }

    fun download(
        url: String,
        destination: File,
        expectedBytes: Long,
        live: AtomicReference<HttpURLConnection?>? = null,
        shouldContinue: () -> Boolean = { true },
        onProgress: (Long) -> Unit,
    ): String? {
        if (expectedBytes <= 0L || expectedBytes > UpdateSources.MAX_APK_BYTES) return null
        if (parseReleaseAsset(url) == null) return null
        destination.parentFile?.mkdirs()
        val part = File(destination.parentFile, destination.name + ".part")
        if (part.exists() && !part.delete()) return null
        if (!shouldContinue()) return null
        val conn = open(url) ?: return null
        live?.set(conn)
        return try {
            if (!shouldContinue()) return null
            if (conn.responseCode !in 200..299) return null
            val advertised = conn.contentLengthLong
            if (advertised >= 0L && advertised != expectedBytes) return null
            val digest = MessageDigest.getInstance("SHA-256")
            var read = 0L
            var lastReport = 0L
            conn.inputStream.use { input ->
                FileOutputStream(part).use { output ->
                    val buffer = ByteArray(8192)
                    while (shouldContinue()) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        read += n
                        if (read > expectedBytes) return null
                        digest.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                        val now = System.currentTimeMillis()
                        if (read == expectedBytes || now - lastReport >= 250L) {
                            lastReport = now
                            onProgress(read)
                        }
                    }
                }
            }
            if (!shouldContinue()) return null
            onProgress(read)
            if (read != expectedBytes) return null
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            if (destination.exists() && !destination.delete()) return null
            if (!part.renameTo(destination)) return null
            sha
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } finally {
            live?.compareAndSet(conn, null)
            conn.disconnect()
            if (part.exists()) part.delete()
        }
    }

    private fun readLimited(url: String, maxBytes: Long): ByteArray? {
        if (parseReleaseAsset(url) == null) return null
        val conn = open(url) ?: return null
        return try {
            if (conn.responseCode !in 200..299) return null
            val advertised = conn.contentLengthLong
            if (advertised > maxBytes) return null
            conn.inputStream.use { input ->
                val buffer = ByteArray(4096)
                var total = 0
                val out = java.io.ByteArrayOutputStream()
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) return null
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun open(initial: String): HttpURLConnection? {
        var current = initial
        for (hop in 0..UpdateSources.MAX_REDIRECTS) {
            if (hop == 0) {
                if (parseReleaseAsset(current) == null) return null
            } else if (!redirectUrlAllowed(current)) {
                return null
            }
            val uri = runCatching { URI(current) }.getOrNull() ?: return null
            val conn = (uri.toURL().openConnection() as? HttpURLConnection) ?: return null
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("Accept", "application/json, application/octet-stream")
            conn.setRequestProperty("User-Agent", "HolyVideo-Android")
            try {
                conn.connect()
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank() || hop == UpdateSources.MAX_REDIRECTS) return null
                    current = resolveRedirect(current, location) ?: return null
                    continue
                }
                return conn
            } catch (_: Exception) {
                conn.disconnect()
                return null
            }
        }
        return null
    }
}
