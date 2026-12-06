package com.holyvideo.app.park

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

internal class ParkSession(
    val id: String,
    val url: String,
    val title: String,
    private val server: ParkLocalServer?,
    private val pipe: ParkMediaPipe,
    val live: Boolean = false,
) {
    fun close() {
        server?.close()
        pipe.close()
    }
}

internal object ParkMediaSessions {
    private val open = java.util.concurrent.ConcurrentHashMap<String, ParkSession>()

    suspend fun open(
        app: Context,
        document: JsonObject,
        videos: List<ParkVideo>,
        title: String,
        choice: ParkVideo? = null,
    ): String {
        val video = choice ?: videos.firstOrNull { it.preferred } ?: videos.firstOrNull()
            ?: throw ParkException("没有播放地址", "UNSUPPORTED")
        val policy = ParkMediaPolicy.fromManifest(document, video.url)
        policy.validate(video.url)
        val pipe: ParkMediaPipe = if (policy.browser()) {
            ParkBrowserMedia(app.applicationContext, policy, video.headers)
        } else {
            ParkNativeMedia(policy, video.headers)
        }
        try {
            val playback = if (video.format.equals("hls", true) || video.url.contains(".m3u8", true)) {
                hls(app, policy, pipe, video, title)
            } else {
                progressive(app, policy, pipe, video, title)
            }
            open[playback.id] = playback
            return playback.id
        } catch (error: Throwable) {
            pipe.close()
            throw error
        }
    }

    fun get(id: String): ParkSession? = open[id]

    fun close(id: String) {
        open.remove(id)?.close()
    }

    private suspend fun hls(app: Context, policy: ParkMediaPolicy, pipe: ParkMediaPipe, video: ParkVideo, title: String): ParkSession {
        var fetched = pipe.bytes(video.url, 2 * 1024 * 1024)
        var text = fetched.bytes.toString(Charsets.UTF_8)
        if (ParkHls.master(text)) {
            val variant = ParkHls.variants(text, fetched.url).variants.firstOrNull()
                ?: throw ParkException("媒体数据无效", "PARSE", url = video.url)
            if (policy.session) policy.authorize(variant)
            policy.validate(variant)
            fetched = pipe.bytes(variant, 2 * 1024 * 1024)
            text = fetched.bytes.toString(Charsets.UTF_8)
        }
        val media = ParkHls.media(text, fetched.url)
        if (media.segments.isEmpty()) throw ParkException("媒体数据无效", "PARSE", url = fetched.url)
        media.segments.forEach { segment ->
            if (policy.session) policy.authorize(segment)
            policy.validate(segment)
        }
        media.keys.filterNotNull().map { it.url }.distinct().forEach { key ->
            if (policy.session) policy.authorize(key)
            policy.validate(key)
        }
        media.mapUrl?.let { map ->
            if (policy.session) policy.authorize(map)
            policy.validate(map)
        }
        if (ParkRemux.singleTransportStream(video.format, media.segments.singleOrNull().orEmpty(), media.segments.size)) {
            return remuxed(app, pipe, media.segments.single(), title)
        }
        val server = ParkLocalServer.hls(pipe, media)
        return ParkSession(UUID.randomUUID().toString(), server.url, title, server, pipe, live = !media.ended)
    }

    private suspend fun progressive(app: Context, policy: ParkMediaPolicy, pipe: ParkMediaPipe, video: ParkVideo, title: String): ParkSession {
        if (ParkRemux.singleTransportStream(video.format, video.url, 1)) {
            return remuxed(app, pipe, video.url, title)
        }
        if (pipe is ParkNativeMedia) {
            val server = ParkLocalServer.file(pipe, video.url)
            return ParkSession(UUID.randomUUID().toString(), server.url, title, server, pipe)
        }
        val fetched = pipe.bytes(video.url, 32 * 1024 * 1024)
        val server = ParkLocalServer.bytes(fetched.bytes, "video/mp4")
        return ParkSession(UUID.randomUUID().toString(), server.url, title, server, pipe)
    }

    private suspend fun remuxed(app: Context, pipe: ParkMediaPipe, url: String, title: String): ParkSession {
        val fetched = pipe.bytes(url, 32 * 1024 * 1024)
        val mp4 = if (fetched.bytes.isNotEmpty() && fetched.bytes[0] == 0x47.toByte()) {
            val dir = File(app.cacheDir, "park-remux").apply { mkdirs() }
            val input = File(dir, "in-${System.nanoTime()}.ts")
            val output = File(dir, "out-${System.nanoTime()}.mp4")
            input.writeBytes(fetched.bytes)
            try {
                ParkRemuxer.remux(input, output)
                output.readBytes()
            } catch (_: Throwable) {
                fetched.bytes
            } finally {
                input.delete()
                output.delete()
            }
        } else {
            fetched.bytes
        }
        val type = if (mp4.isNotEmpty() && mp4[0] == 0x47.toByte()) "video/mp2t" else "video/mp4"
        val server = ParkLocalServer.bytes(mp4, type)
        return ParkSession(UUID.randomUUID().toString(), server.url, title, server, pipe)
    }
}

internal class ParkLocalServer private constructor(
    private val pipe: ParkMediaPipe?,
    private var playlist: String?,
    private val segments: List<String>,
    private val keying: List<ParkHls.Keying?>,
    private val fileUrl: String?,
    private val fixed: ByteArray?,
    private val fixedType: String,
    private val mapUrl: String? = null,
) {
    private val token = UUID.randomUUID().toString().replace("-", "")
    private val keyBytes = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    private val socket = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
    private val closed = AtomicBoolean(false)
    val url: String = "http://127.0.0.1:${socket.localPort}/$token/${if (fileUrl == null && fixed == null) "index.m3u8" else "file"}"
    private val thread = Thread({ accept() }, "park-media")

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { socket.close() }
    }

    private fun accept() {
        while (!closed.get()) {
            val client = try {
                socket.accept()
            } catch (_: Exception) {
                return
            }
            Thread({
                try {
                    serve(client)
                } catch (_: Exception) {
                } finally {
                    runCatching { client.close() }
                }
            }, "park-media-conn").apply { isDaemon = true }.start()
        }
    }

    private fun serve(client: Socket) {
        client.soTimeout = 20_000
        val reader = client.getInputStream().bufferedReader()
        val request = reader.readLine() ?: return
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            val name = line.substringBefore(':').trim()
            val value = line.substringAfter(':', "").trim()
            headers[name.lowercase()] = value
        }
        val path = request.substringAfter(' ').substringBefore(' ')
        if (!path.startsWith("/$token/")) {
            write(client, 404, "text/plain", ByteArray(0), null)
            return
        }
        when {
            path.endsWith("/map.bin") && pipe != null && mapUrl != null -> {
                val body = runBlocking(Dispatchers.IO) { pipe.bytes(mapUrl, 8 * 1024 * 1024).bytes }
                write(client, 200, "video/mp4", body, null)
            }
            path.endsWith("/index.m3u8") -> {
                val text = playlist
                if (text == null) write(client, 404, "text/plain", ByteArray(0), null)
                else write(client, 200, "application/vnd.apple.mpegurl", text.toByteArray(), null)
            }
            path.contains("/s/") && pipe != null -> {
                val index = path.substringAfterLast('/').toIntOrNull()
                val target = if (index == null) null else segments.getOrNull(index)
                if (index == null || target == null) {
                    write(client, 404, "text/plain", ByteArray(0), null)
                } else {
                    val body = runBlocking(Dispatchers.IO) { plaintext(index, pipe.bytes(target, 16 * 1024 * 1024).bytes) }
                    val type = if (body.isNotEmpty() && body[0] == 0x47.toByte()) "video/mp2t" else "application/octet-stream"
                    write(client, 200, type, body, null)
                }
            }
            path.endsWith("/file") && fixed != null -> write(client, 200, fixedType, fixed, null)
            path.endsWith("/file") && pipe is ParkNativeMedia && fileUrl != null -> proxy(client, pipe, fileUrl, headers["range"])
            else -> write(client, 404, "text/plain", ByteArray(0), null)
        }
    }

    private suspend fun plaintext(index: Int, bytes: ByteArray): ByteArray {
        val locked = keying.getOrNull(index) ?: return bytes
        val pipe = this.pipe ?: return bytes
        val key = keyBytes[locked.url] ?: pipe.bytes(locked.url, 64).bytes.also { fetched ->
            if (fetched.size != 16) throw ParkException("HLS 加密密钥无效", "NETWORK", url = locked.url)
            keyBytes.putIfAbsent(locked.url, fetched)
        }.let { keyBytes[locked.url] ?: it }
        return ParkHls.clear(bytes, key, locked.iv)
    }

    private fun proxy(client: Socket, native: ParkNativeMedia, url: String, range: String?) {
        native.open(url, range).use { opened ->
            val status = if (range != null && opened.status == 206) 206 else opened.status
            val reason = if (status == 206) "Partial Content" else "OK"
            val head = buildString {
                append("HTTP/1.1 $status $reason\r\n")
                append("Content-Type: ${opened.type.ifBlank { "video/mp4" }}\r\n")
                opened.length?.let { append("Content-Length: $it\r\n") }
                opened.range?.let { append("Content-Range: $it\r\n") }
                append("Accept-Ranges: bytes\r\nConnection: close\r\n\r\n")
            }
            val out = client.getOutputStream()
            out.write(head.toByteArray())
            opened.stream.copyTo(out)
            out.flush()
        }
    }

    private fun write(client: Socket, status: Int, type: String, body: ByteArray, extra: String?) {
        val head = buildString {
            append("HTTP/1.1 $status OK\r\n")
            append("Content-Type: $type\r\n")
            append("Content-Length: ${body.size}\r\n")
            if (extra != null) append(extra)
            append("Connection: close\r\n\r\n")
        }
        val out = client.getOutputStream()
        out.write(head.toByteArray())
        out.write(body)
        out.flush()
    }

    companion object {
        fun hls(pipe: ParkMediaPipe, media: ParkHls.Media): ParkLocalServer {
            val text = ParkHls.local(media) { index -> "s/$index" }
            return ParkLocalServer(
                pipe,
                text,
                media.segments,
                media.keys,
                null,
                null,
                "application/vnd.apple.mpegurl",
                media.mapUrl,
            ).start()
        }

        fun file(pipe: ParkNativeMedia, url: String): ParkLocalServer {
            return ParkLocalServer(pipe, null, emptyList(), emptyList(), url, null, "video/mp4").start()
        }

        fun bytes(body: ByteArray, type: String): ParkLocalServer {
            return ParkLocalServer(null, null, emptyList(), emptyList(), null, body, type).start()
        }
    }

    private fun start(): ParkLocalServer {
        thread.isDaemon = true
        thread.start()
        return this
    }
}
