package com.holyvideo.app.cms

import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean

internal object CmsRustls {
    private val loaded = AtomicBoolean(false)

    data class Opened(
        val handle: Long,
        val code: Int,
        val headers: Map<String, String>,
        /** Negotiated protocol: "h2" or "http/1.1". */
        val protocol: String = "",
    ) {
        fun header(name: String): String = headers[name.lowercase()].orEmpty()
    }

    fun open(call: CmsCall): Opened {
        ensureLoaded()
        val pairs = ArrayList<String>(call.headers.size * 2)
        call.headers.forEach { (key, value) ->
            pairs += key
            pairs += value
        }
        val addresses = call.addresses.orEmpty().map { addressText(it) }.toTypedArray()
        val raw = nativeOpen(
            call.url,
            "GET",
            pairs.toTypedArray(),
            addresses,
            call.proxy.kind,
            call.proxy.host,
            call.proxy.port,
            call.connectTimeoutMs.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt(),
            call.readTimeoutMs.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt(),
            call.maxBody.coerceAtLeast(1),
        )
        return parseOpened(raw, call)
    }

    /**
     * Native result: `OK\t<handle>\t<status>\t<proto>\t<headers>` or `ERR\t<kind>\t<proto>`.
     */
    internal fun parseOpened(raw: String, call: CmsCall): Opened {
        if (raw.startsWith("ERR\t")) {
            val parts = raw.split('\t')
            throw signal(parts.getOrNull(1).orEmpty(), call, parts.getOrNull(2).orEmpty())
        }
        val parts = raw.split('\t', limit = 5)
        val handle = parts.getOrNull(1)?.toLongOrNull() ?: throw signal("connect", call, "")
        val code = parts.getOrNull(2)?.toIntOrNull() ?: throw signal("connect", call, "")
        return Opened(handle, code, parseHeaders(parts.getOrNull(4).orEmpty()), parts.getOrNull(3).orEmpty())
    }

    fun read(handle: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (handle == 0L || length <= 0) return -1
        val size = nativeRead(handle, buffer, offset, length)
        if (size > 0) CmsTransfer.note(size, android.os.SystemClock.elapsedRealtime())
        return size
    }

    fun readAll(handle: Long, max: Int, cancelIf: () -> Boolean = { false }): ByteArray =
        readBody(handle, max, cancelIf).bytes

    /** [reachedEof] is true only when the stream ended; a [cancelIf] break leaves it false. */
    class BodyRead(val bytes: ByteArray, val reachedEof: Boolean)

    fun readBody(handle: Long, max: Int, cancelIf: () -> Boolean = { false }): BodyRead {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            if (cancelIf()) return BodyRead(out.toByteArray(), reachedEof = false)
            val size = read(handle, buffer, 0, buffer.size)
            if (size < 0) return BodyRead(out.toByteArray(), reachedEof = true)
            if (out.size() + size > max) throw CmsError.Rejected("响应太大。")
            out.write(buffer, 0, size)
        }
    }

    fun close(handle: Long) {
        if (handle != 0L && loaded.get()) nativeClose(handle)
    }

    private fun ensureLoaded() {
        if (loaded.get()) return
        synchronized(this) {
            if (loaded.get()) return
            try {
                System.loadLibrary("cms_tls")
                loaded.set(true)
            } catch (error: UnsatisfiedLinkError) {
                throw CmsTlsSignal(CmsTlsSignal.Kind.Library, "rustls", "none")
            }
        }
    }

    internal fun signal(kind: String, call: CmsCall, protocol: String): CmsTlsSignal {
        val resolution = when {
            call.addresses != null -> "given"
            call.proxy.kind == "http" || call.proxy.kind == "socks" -> "proxy"
            else -> "system"
        }
        val base = signal(kind, call.proxy.kind)
        return CmsTlsSignal(
            kind = base.kind,
            stack = base.stack,
            proxy = base.proxy,
            protocol = protocol,
            resolution = resolution,
            proxyHost = call.proxy.host,
            proxyPort = call.proxy.port,
            pluginDirect = call.proxy.pluginDirect,
        )
    }

    private fun signal(kind: String, proxy: String): CmsTlsSignal {
        val mapped = when (kind) {
            "handshake" -> CmsTlsSignal.Kind.Handshake
            "cert_expired" -> CmsTlsSignal.Kind.CertExpired
            "cert_name" -> CmsTlsSignal.Kind.CertName
            "cert_untrusted" -> CmsTlsSignal.Kind.CertUntrusted
            "timeout" -> CmsTlsSignal.Kind.Timeout
            "dns" -> CmsTlsSignal.Kind.Dns
            "proxy" -> CmsTlsSignal.Kind.Proxy
            "reset" -> CmsTlsSignal.Kind.Reset
            else -> CmsTlsSignal.Kind.Connect
        }
        return CmsTlsSignal(mapped, "rustls", proxy)
    }

    private fun parseHeaders(raw: String): Map<String, String> {
        if (raw.isEmpty()) return emptyMap()
        val headers = linkedMapOf<String, String>()
        raw.split('\u0002').forEach { pair ->
            val name = pair.substringBefore('\u0001', "").trim()
            val value = pair.substringAfter('\u0001', "").trim()
            if (name.isNotEmpty() && name !in headers) headers[name] = value
        }
        return headers
    }

    private fun addressText(address: InetAddress): String {
        val text = address.hostAddress.orEmpty()
        return text.substringBefore('%')
    }

    fun openWithBody(call: CmsCall, method: String, body: ByteArray): Opened {
        ensureLoaded()
        val pairs = ArrayList<String>(call.headers.size * 2)
        call.headers.forEach { (key, value) ->
            pairs += key
            pairs += value
        }
        val addresses = call.addresses.orEmpty().map { addressText(it) }.toTypedArray()
        val raw = nativeOpenBody(
            call.url,
            method.ifBlank { "GET" },
            pairs.toTypedArray(),
            addresses,
            call.proxy.kind,
            call.proxy.host,
            call.proxy.port,
            call.connectTimeoutMs.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt(),
            call.readTimeoutMs.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt(),
            call.maxBody.coerceAtLeast(1),
            body,
        )
        return parseOpened(raw, call)
    }

    @JvmStatic
    private external fun nativeOpen(
        url: String,
        method: String,
        headers: Array<String>,
        addresses: Array<String>,
        proxyKind: String,
        proxyHost: String,
        proxyPort: Int,
        connectMs: Int,
        readMs: Int,
        maxBody: Int,
    ): String

    @JvmStatic
    private external fun nativeOpenBody(
        url: String,
        method: String,
        headers: Array<String>,
        addresses: Array<String>,
        proxyKind: String,
        proxyHost: String,
        proxyPort: Int,
        connectMs: Int,
        readMs: Int,
        maxBody: Int,
        body: ByteArray,
    ): String

    @JvmStatic
    private external fun nativeRead(handle: Long, buffer: ByteArray, offset: Int, length: Int): Int

    @JvmStatic
    private external fun nativeClose(handle: Long)
}

internal object RustlsCmsExchange : CmsExchange {
    override fun exchange(call: CmsCall): CmsHttpResult {
        val opened = CmsRustls.open(call)
        try {
            return CmsHttpResult(
                code = opened.code,
                location = opened.header("location").ifBlank { null },
                contentType = opened.header("content-type"),
                body = CmsRustls.readAll(opened.handle, call.maxBody),
            )
        } finally {
            CmsRustls.close(opened.handle)
        }
    }
}
