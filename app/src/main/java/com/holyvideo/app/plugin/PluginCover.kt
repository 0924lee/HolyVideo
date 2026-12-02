package com.holyvideo.app.plugin

import com.holyvideo.app.cms.CmsUrls
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

data class PluginCoverModel(
    val catalogId: String,
    val url: String,
    val generation: String,
)

object PluginCover {
    fun allowed(url: String): Boolean {
        val text = url.trim()
        if (!text.startsWith("https://")) return false
        return !CmsUrls.blockedHost(CmsUrls.host(text))
    }

    /** Relative and protocol-relative pictures become HTTPS. Cleartext is upgraded on the same host, never kept. */
    fun absolute(raw: String, origin: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return ""
        val upgraded = when {
            text.startsWith("https://") -> text
            text.startsWith("http://") -> "https://" + text.removePrefix("http://")
            text.startsWith("//") -> "https:$text"
            else -> text
        }
        val resolved = if (upgraded.startsWith("https://")) {
            upgraded
        } else if (origin.isBlank()) {
            ""
        } else {
            runCatching { URI(origin.trimEnd('/') + "/").resolve(upgraded).toString() }.getOrDefault("")
        }
        return resolved.takeIf { allowed(it) }.orEmpty()
    }

    fun generation(spec: CoverCipherSpec?): String {
        if (spec == null || spec.algorithm.isBlank() || spec.key.isBlank() || spec.iv.isBlank()) return "plain"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${spec.algorithm}\n${spec.key}\n${spec.iv}".toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    fun cacheKey(catalogId: String, url: String, generation: String): String {
        return "plugin-cover\u0000$catalogId\u0000$generation\u0000$url"
    }

    fun looksLikeImage(bytes: ByteArray): Boolean {
        if (bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) return true
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        ) {
            return true
        }
        if (bytes.size >= 6) {
            val head = bytes.copyOfRange(0, 6).toString(Charsets.US_ASCII)
            if (head == "GIF87a" || head == "GIF89a") return true
        }
        if (bytes.size >= 12) {
            val riff = bytes.copyOfRange(0, 4).toString(Charsets.US_ASCII)
            val webp = bytes.copyOfRange(8, 12).toString(Charsets.US_ASCII)
            if (riff == "RIFF" && webp == "WEBP") return true
        }
        return false
    }

    /**
     * Plain images pass through. Ciphertext is decrypted only when the plugin declared a key.
     * Anything that is still not an image is dropped, so a normal loader never sees it.
     */
    fun reveal(bytes: ByteArray, spec: CoverCipherSpec?): ByteArray? {
        if (bytes.isEmpty()) return null
        if (looksLikeImage(bytes)) return bytes
        if (spec == null || spec.algorithm.isBlank() || spec.key.isBlank() || spec.iv.isBlank()) return null
        val opened = runCatching { CoverCipher.decrypt(bytes, spec) }.getOrNull() ?: return null
        return opened.takeIf { looksLikeImage(it) }
    }

    fun timeHttps(url: String, wire: PluginWire, timeoutMs: Int = 8_000): Int {
        if (!allowed(url)) return -1
        val start = System.nanoTime()
        val response = try {
            wire.exchange(PluginHttpRequest(url, "GET", emptyMap(), ByteArray(0), timeoutMs))
        } catch (_: Exception) {
            return -1
        }
        if (response.status <= 0) return -1
        return ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(0)
    }
}

object PluginCoverFlight {
    private val gate = Mutex()
    private val flights = ConcurrentHashMap<String, CompletableDeferred<ByteArray?>>()

    suspend fun share(key: String, block: suspend () -> ByteArray?): ByteArray? {
        val existing = gate.withLock { flights[key] }
        if (existing != null) return existing.await()
        val created = CompletableDeferred<ByteArray?>()
        val winner = gate.withLock {
            val prior = flights[key]
            if (prior != null) {
                prior
            } else {
                flights[key] = created
                null
            }
        }
        if (winner != null) return winner.await()
        try {
            val value = block()
            created.complete(value)
            return value
        } catch (error: Throwable) {
            created.completeExceptionally(error)
            throw error
        } finally {
            gate.withLock {
                if (flights[key] === created) flights.remove(key)
            }
        }
    }
}

object PluginProbeText {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun summarize(raw: String, count: Int): String {
        val text = raw.trim()
        val total = count.coerceAtLeast(0)
        if (text.isEmpty()) return "线路检测完成，共 $total 条"
        if (text.startsWith("{") || text.startsWith("[")) {
            val obj = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
                ?: return "检测失败"
            val ok = (obj["ok"] as? JsonPrimitive)?.booleanOrNull
                ?: (obj["success"] as? JsonPrimitive)?.booleanOrNull
            if (ok == false) return "检测失败"
            return "线路检测完成，共 $total 条"
        }
        if (text.contains("://") || text.contains("{") || text.contains("}") || text.length > 40) {
            return "线路检测完成，共 $total 条"
        }
        return text
    }

    fun label(raw: String, index: Int, kind: String): String {
        val text = raw.trim()
        if (text.isBlank() || text.startsWith("{") || text.startsWith("[") || text.contains("://") || text.length > 24) {
            return "$kind ${index + 1}"
        }
        return text
    }
}

internal object PluginCoverBridge {
    @Volatile var wire: PluginWire = RustlsPluginWire()
    @Volatile var spec: suspend (String) -> CoverCipherSpec? = { null }

    fun bind(nextWire: PluginWire, nextSpec: suspend (String) -> CoverCipherSpec?) {
        wire = nextWire
        spec = nextSpec
    }
}
