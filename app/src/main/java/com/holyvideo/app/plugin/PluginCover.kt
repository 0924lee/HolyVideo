package com.holyvideo.app.plugin

import com.holyvideo.app.cms.CmsHeaderPolicy
import com.holyvideo.app.cms.CmsUrls
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
    private val flights = ConcurrentHashMap<String, Flight>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private class Flight(val result: CompletableDeferred<ByteArray?>) {
        val waiters = AtomicInteger(0)
        val stop = AtomicBoolean(false)
        @Volatile var worker: Job? = null
    }

    /**
     * One network read for a cache key. A caller that leaves drops its wait.
     * The read is cancelled only when nobody is still waiting, so a cached or
     * still-visible card is not dropped because a neighbor scrolled away.
     */
    suspend fun share(key: String, block: suspend () -> ByteArray?): ByteArray? {
        val flight = gate.withLock { attach(key, block) }
        try {
            return flight.result.await()
        } finally {
            withContext(NonCancellable) {
                gate.withLock {
                    val left = flight.waiters.decrementAndGet()
                    if (left <= 0 && !flight.result.isCompleted) {
                        flight.stop.set(true)
                        flight.worker?.cancel()
                    }
                }
            }
        }
    }

    private fun attach(key: String, block: suspend () -> ByteArray?): Flight {
        val current = flights[key]
        if (current != null && !current.stop.get() && !current.result.isCompleted && current.worker?.isActive == true) {
            current.waiters.incrementAndGet()
            if (!current.stop.get()) return current
            current.waiters.decrementAndGet()
        }
        val created = Flight(CompletableDeferred())
        created.waiters.set(1)
        flights[key] = created
        created.worker = scope.launch {
            try {
                currentCoroutineContext().ensureActive()
                val value = block()
                created.result.complete(value)
            } catch (error: Throwable) {
                if (!created.result.isCompleted) created.result.completeExceptionally(error)
                if (error is CancellationException) throw error
            } finally {
                withContext(NonCancellable) {
                    gate.withLock {
                        if (flights[key] === created) flights.remove(key)
                    }
                }
            }
        }
        return created
    }
}

/**
 * Tries cover addresses one at a time. Cancellation stops the current read
 * and does not start the next one.
 */
object PluginCoverChain {
    suspend fun <T> first(urls: List<String>, load: suspend (String) -> T?): T? {
        val seen = LinkedHashSet<String>()
        for (raw in urls) {
            currentCoroutineContext().ensureActive()
            val url = raw.trim()
            if (url.isEmpty() || !seen.add(url)) continue
            val value = try {
                load(url)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
            currentCoroutineContext().ensureActive()
            if (value != null) return value
        }
        return null
    }
}

/** Stops a body read between chunks once the card has left the screen. */
internal object CoverRead {
    fun pump(cancelled: () -> Boolean, read: (ByteArray) -> Int, accept: (ByteArray, Int) -> Unit) {
        val buffer = ByteArray(8192)
        while (true) {
            if (cancelled()) throw CancellationException("封面请求已取消")
            val size = read(buffer)
            if (size <= 0) return
            accept(buffer, size)
        }
    }
}

internal sealed class CoverFetch {
    class Ready(val bytes: ByteArray) : CoverFetch()
    data object TooLarge : CoverFetch()
    /** 响应到了，正文不是图片。换下一张候选。 */
    data object NotImage : CoverFetch()
    /** 没拿到正文（例如 404 或空包）。保留原地址。 */
    data object Unavailable : CoverFetch()
    class Failed(val error: Exception) : CoverFetch()
}

internal object PluginCoverPull {
    fun image(ok: Boolean, body: ByteArray, spec: CoverCipherSpec?): ByteArray? {
        if (!ok || body.isEmpty()) return null
        return PluginCover.reveal(body, spec)
    }

    /**
     * First request keeps empty headers so sources that already work stay unchanged.
     * Only after that miss does the plugin's own site origin become Referer for one retry.
     */
    suspend fun bytes(url: String, spec: CoverCipherSpec?, siteOrigin: String = ""): ByteArray? {
        return when (val result = fetch(url, spec, siteOrigin)) {
            is CoverFetch.Ready -> result.bytes
            is CoverFetch.Failed -> throw result.error
            CoverFetch.TooLarge, CoverFetch.NotImage, CoverFetch.Unavailable -> null
        }
    }

    /**
     * 先无 Referer。只有响应到了但不是图时才用站点 Referer 重试一次。
     * 体积超限不会因为加上 Referer 变小。连接失败继续抛出，取消仍然中断。
     */
    suspend fun fetch(url: String, spec: CoverCipherSpec?, siteOrigin: String = ""): CoverFetch {
        if (!PluginCover.allowed(url)) return CoverFetch.NotImage
        val first = read(PluginHttpRequest(url, "GET", emptyMap(), ByteArray(0), PluginHost.DEFAULT_TIMEOUT))
        val opened = first.ok?.let { image(it.ok, it.body, spec) }
        if (opened != null) return CoverFetch.Ready(opened)
        if (first.kind != CoverFetch.NotImage && first.kind != CoverFetch.Unavailable) return first.kind
        val referer = siteReferer(siteOrigin)
        if (referer.isEmpty()) return first.kind
        val second = read(
            PluginHttpRequest(url, "GET", mapOf("Referer" to referer), ByteArray(0), PluginHost.DEFAULT_TIMEOUT),
        )
        val retried = second.ok?.let { image(it.ok, it.body, spec) }
        if (retried != null) return CoverFetch.Ready(retried)
        if (second.kind == CoverFetch.TooLarge || second.kind is CoverFetch.Failed) return second.kind
        if (first.kind == CoverFetch.NotImage || second.kind == CoverFetch.NotImage) return CoverFetch.NotImage
        return second.kind
    }

    private suspend fun read(request: PluginHttpRequest): Read {
        val response = try {
            PluginCoverBridge.wire.exchangeCover(request)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (tooLarge(error)) return Read(CoverFetch.TooLarge, null)
            return Read(CoverFetch.Failed(error), null)
        }
        val kind = if (response.ok && response.body.isNotEmpty()) CoverFetch.NotImage else CoverFetch.Unavailable
        return Read(kind, response)
    }

    private class Read(val kind: CoverFetch, val response: PluginHttpResponse?) {
        val ok: PluginHttpResponse? get() = response
    }

    fun tooLarge(error: Throwable): Boolean {
        var current: Throwable? = error
        while (current != null) {
            if (current.message?.contains("响应太大") == true) return true
            current = current.cause
        }
        return false
    }

    /** Site origin such as https://57cg9.com becomes https://57cg9.com/ for Referer. */
    fun siteReferer(siteOrigin: String): String {
        val origin = CmsUrls.origin(siteOrigin.trim()).trimEnd('/')
        if (origin.isBlank() || !origin.startsWith("https://")) return ""
        if (CmsHeaderPolicy.forbidden(origin)) return ""
        return "$origin/"
    }
}

internal suspend fun PluginWire.exchangeCover(request: PluginHttpRequest): PluginHttpResponse {
    val flag = AtomicBoolean(false)
    return suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { flag.set(true) }
        val thread = Thread {
            try {
                val response = exchange(request) { flag.get() }
                if (cont.isActive) cont.resume(response)
            } catch (error: Throwable) {
                if (cont.isActive) cont.resumeWithException(error)
            }
        }
        thread.isDaemon = true
        thread.name = "cover-fetch"
        thread.start()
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
    @Volatile var origin: suspend (String) -> String = { "" }

    fun bind(nextWire: PluginWire, nextSpec: suspend (String) -> CoverCipherSpec?) {
        bind(nextWire, nextSpec, nextOrigin = { "" })
    }

    fun bind(
        nextWire: PluginWire,
        nextSpec: suspend (String) -> CoverCipherSpec?,
        nextOrigin: suspend (String) -> String,
    ) {
        wire = nextWire
        spec = nextSpec
        origin = nextOrigin
    }
}
