package com.holyvideo.app.youtube

import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeStreamExtractor
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

class YoutubeException(
    message: String,
    val cancelled: Boolean = false,
    val needsVerification: Boolean = false,
    val needsPageReload: Boolean = false,
) : Exception(message)

data class YoutubeCollectResult(
    val json: String,
    val title: String,
    val complete: Boolean,
    val message: String,
)

data class YoutubeResolved(
    val videoId: String,
    val pair: YoutubePair,
    val videoUrl: String,
    val audioUrl: String?,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val rungs: List<YoutubeRung>,
)

data class YoutubeRung(
    val itag: Int,
    val audioItag: Int,
    val width: Int,
    val height: Int,
    val fps: Int,
    val codec: String,
    val bitrate: Int,
    val videoOnly: Boolean,
)

object YoutubeEngine {
    const val MAX_PAGES = 20

    @Volatile
    private var ready = false
    private val resolved = java.util.concurrent.ConcurrentHashMap<String, StreamInfo>()

    fun ensure() {
        if (ready) return
        synchronized(this) {
            if (ready) return
            NewPipe.init(YoutubeDownloader(), Localization.DEFAULT, ContentCountry.DEFAULT)
            YoutubeStreamExtractor.setPoTokenProvider(YoutubeSession)
            ready = true
        }
    }

    fun collect(
        raw: String,
        shouldContinue: () -> Boolean = { true },
        onProgress: (String) -> Unit = {},
    ): YoutubeCollectResult {
        ensure()
        if (!shouldContinue()) throw YoutubeException("已取消。", cancelled = true)
        val target = YoutubeLinks.parse(raw) ?: throw YoutubeException("这不是 YouTube 的视频、播放列表或频道链接。")
        if (target.kind == YoutubeTarget.Kind.Live) {
            throw YoutubeException("直播链接不支持。没有写入目录。")
        }
        onProgress("正在读取")
        return try {
            when (target.kind) {
                YoutubeTarget.Kind.Video -> oneVideo(target.url, shouldContinue, onProgress)
                YoutubeTarget.Kind.Playlist -> pages(target.url, playlist = true, shouldContinue, onProgress)
                YoutubeTarget.Kind.Channel -> pages(target.url, playlist = false, shouldContinue, onProgress)
                YoutubeTarget.Kind.Live -> throw YoutubeException("直播链接不支持。没有写入目录。")
            }
        } catch (error: YoutubeException) {
            throw error
        } catch (error: Exception) {
            throw explain(error, "")
        }
    }

    fun resolve(videoId: String, tier: com.holyvideo.app.catalog.QualityTier, refresh: Boolean): YoutubeResolved {
        ensure()
        return try {
            resolveReady(videoId, tier, refresh)
        } catch (error: YoutubeException) {
            throw error
        } catch (error: Exception) {
            throw explain(error, videoId)
        }
    }

    private fun resolveReady(videoId: String, tier: com.holyvideo.app.catalog.QualityTier, refresh: Boolean): YoutubeResolved {
        if (refresh) resolved.remove(videoId)
        val info = resolved[videoId] ?: StreamInfo.getInfo(YoutubeLinks.watchUrl(videoId)).also { loaded ->
            rejectUnavailable(loaded)
            resolved[videoId] = loaded
        }
        rejectUnavailable(info)
        val videos = (info.videoStreams.orEmpty() + info.videoOnlyStreams.orEmpty()).mapNotNull(::videoTrack)
        val audios = info.audioStreams.orEmpty().mapNotNull(::audioTrack)
        val pairs = YoutubeLadder.pairs(videos, audios)
        val chosen = YoutubeLadder.select(pairs, tier) ?: throw YoutubeException("没有读到可以带声音播放的公开流。")
        val videoUrl = urlFor(info, chosen.video.itag, video = true)
            ?: throw YoutubeException("选中的画面没有可播放地址。")
        val audioUrl = chosen.audio?.let { audio ->
            urlFor(info, audio.itag, video = false) ?: throw YoutubeException("选中的音轨没有可播放地址。")
        }
        return YoutubeResolved(
            videoId = videoId,
            pair = chosen,
            videoUrl = videoUrl,
            audioUrl = audioUrl,
            width = chosen.video.width,
            height = chosen.video.height,
            durationMs = info.duration.coerceAtLeast(0L) * 1000L,
            rungs = pairs.map { pair ->
                YoutubeRung(
                    itag = pair.video.itag,
                    audioItag = pair.audio?.itag ?: 0,
                    width = pair.video.width,
                    height = pair.video.height,
                    fps = pair.video.fps,
                    codec = pair.video.codec,
                    bitrate = pair.video.bitrate,
                    videoOnly = pair.video.videoOnly,
                )
            },
        )
    }

    fun forget(videoId: String) {
        resolved.remove(videoId)
    }

    private fun oneVideo(
        url: String,
        shouldContinue: () -> Boolean,
        onProgress: (String) -> Unit,
    ): YoutubeCollectResult {
        if (!shouldContinue()) throw YoutubeException("已取消。", cancelled = true)
        val info = StreamInfo.getInfo(url)
        rejectUnavailable(info)
        onProgress(info.name.orEmpty().ifBlank { "一条视频" })
        val thumb = publicThumb(info.thumbnails?.lastOrNull()?.url)
        val item = Item(
            id = info.id,
            title = info.name.orEmpty(),
            url = YoutubeLinks.watchUrl(info.id),
            uploader = info.uploaderName.orEmpty(),
            durationMs = info.duration.coerceAtLeast(0L) * 1000L,
            thumb = thumb,
        )
        val title = info.name.orEmpty().ifBlank { info.id }
        return YoutubeCollectResult(
            json = document(title, url, info.uploaderName.orEmpty(), listOf(item)),
            title = title,
            complete = true,
            message = "已读完 1 条。",
        )
    }

    private fun pages(
        url: String,
        playlist: Boolean,
        shouldContinue: () -> Boolean,
        onProgress: (String) -> Unit,
    ): YoutubeCollectResult {
        val service = ServiceList.YouTube
        val extractor = if (playlist) {
            service.getPlaylistExtractor(url)
        } else {
            val channel = service.getChannelExtractor(url)
            channel.fetchPage()
            val tab = channel.tabs.firstOrNull { link ->
                val content = link.contentFilters.joinToString(" ").lowercase()
                content.contains("videos") || link.url.orEmpty().contains("/videos")
            } ?: throw YoutubeException("这个频道没有公开视频列表。")
            service.getChannelTabExtractor(tab)
        }
        extractor.fetchPage()
        val title = extractor.name.orEmpty().ifBlank { if (playlist) "播放列表" else "频道" }
        val uploader = title
        val items = mutableListOf<Item>()
        var page = extractor.initialPage
        var pageNumber = 0
        var complete = true
        while (true) {
            if (!shouldContinue()) throw YoutubeException("已取消。", cancelled = true)
            pageNumber++
            onProgress("第 $pageNumber 页，已有 ${items.size} 条")
            page.items.orEmpty().forEach { entry ->
                val item = itemOf(entry as? StreamInfoItem ?: return@forEach) ?: return@forEach
                if (items.none { it.id == item.id }) items += item
            }
            val next = page.nextPage
            if (next == null) break
            if (pageNumber >= MAX_PAGES) {
                complete = false
                break
            }
            page = extractor.getPage(next)
        }
        if (items.isEmpty() && complete) {
            return YoutubeCollectResult(
                json = document(title, url, uploader, emptyList()),
                title = title,
                complete = true,
                message = "这次已完整读完，没有公开视频。",
            )
        }
        val message = if (complete) {
            "已读完 ${items.size} 条。"
        } else {
            "还没读完，只拿到 ${items.size} 条。这次不会把不完整的结果当成全部。"
        }
        return YoutubeCollectResult(
            json = document(title, url, uploader, items),
            title = title,
            complete = complete,
            message = message,
        )
    }

    private fun itemOf(entry: StreamInfoItem): Item? {
        if (entry.streamType != StreamType.VIDEO_STREAM) return null
        val id = YoutubeLinks.videoIdOf(entry.url) ?: return null
        return Item(
            id = id,
            title = entry.name.orEmpty(),
            url = YoutubeLinks.watchUrl(id),
            uploader = entry.uploaderName.orEmpty(),
            durationMs = entry.duration.coerceAtLeast(0L) * 1000L,
            thumb = publicThumb(entry.thumbnails?.lastOrNull()?.url),
        )
    }

    private fun rejectUnavailable(info: StreamInfo) {
        when (info.streamType) {
            StreamType.LIVE_STREAM, StreamType.AUDIO_LIVE_STREAM, StreamType.POST_LIVE_AUDIO_STREAM ->
                throw YoutubeException("直播和首播不在这里播放。")
            else -> Unit
        }
        val availability = info.contentAvailability?.name.orEmpty()
        when {
            availability.contains("GEO") -> throw YoutubeException("这条在当前地区不能看。这里不会换地区绕过。")
            availability.contains("PAID") || availability.contains("PREMIUM") ->
                throw YoutubeException("这条是付费内容。这里不会绕过。")
            availability.contains("MEMBER") -> throw YoutubeException("这条是会员内容。这里不会绕过。")
            availability.contains("DRM") -> throw YoutubeException("这条有 DRM。这里不播放。")
        }
        if (info.ageLimit > 0 && info.videoStreams.isNullOrEmpty() && info.videoOnlyStreams.isNullOrEmpty()) {
            throw YoutubeException("这条有年龄限制，没有拿到公开流。这里不会登录或绕过。")
        }
    }

    private fun videoTrack(stream: VideoStream): YoutubeVideoTrack? {
        if (!stream.isUrl) return null
        val codec = stream.codec.orEmpty()
        return YoutubeVideoTrack(
            itag = stream.itag,
            width = stream.width,
            height = stream.height,
            fps = stream.fps,
            codec = codec,
            bitrate = stream.bitrate,
            videoOnly = stream.isVideoOnly,
            container = stream.format?.suffix.orEmpty().ifBlank { stream.format?.name.orEmpty() },
        )
    }

    private fun audioTrack(stream: AudioStream): YoutubeAudioTrack? {
        if (!stream.isUrl) return null
        val type = stream.audioTrackType?.name.orEmpty()
        return YoutubeAudioTrack(
            itag = stream.itag,
            codec = stream.codec.orEmpty(),
            bitrate = stream.averageBitrate.takeIf { it > 0 } ?: stream.bitrate,
            language = stream.audioLocale?.language.orEmpty(),
            name = stream.audioTrackName.orEmpty(),
            original = !type.contains("DUB") && !type.contains("DESCRIPTIVE"),
        )
    }

    private fun urlFor(info: StreamInfo, itag: Int, video: Boolean): String? {
        val streams: List<Stream> = if (video) {
            info.videoStreams.orEmpty() + info.videoOnlyStreams.orEmpty()
        } else {
            info.audioStreams.orEmpty()
        }
        val url = streams.firstOrNull { it.itagItem?.id == itag || (it as? VideoStream)?.itag == itag || (it as? AudioStream)?.itag == itag }
            ?.takeIf { it.isUrl }
            ?.url
            ?: return null
        return YoutubePlaybackRequest.withStreamingToken(url, YoutubeSession.streamingPot())
    }

    private fun document(title: String, sourceUrl: String, uploader: String, items: List<Item>): String {
        val posts = items.joinToString(",") { item ->
            val duration = item.durationMs
            val thumb = json(item.thumb)
            val preview = if (item.thumb.startsWith("http")) ""","preview_image_url":$thumb""" else ""
            """{"account":${json(item.uploader.ifBlank { uploader })},"id":${json(item.id)},"url":${json(item.url)},"caption":${json(item.title)},"videos":[{"media_type":"youtube","media_key":${json(item.id)},"duration_ms":$duration$preview,"width":0,"height":0}]}"""
        }
        return """{"meta":{"name":${json(title)},"source":"youtube","account":${json(sourceUrl)},"post_count":${items.size}},"posts":[$posts]}"""
    }

    private fun json(value: String): String = buildString {
        append('"')
        value.forEach { char ->
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> append(char)
            }
        }
        append('"')
    }

    private fun explain(error: Throwable, videoId: String): YoutubeException {
        if (error is YoutubeException) return error
        val name = generateSequence(error) { it.cause }.map { it.javaClass.simpleName }.joinToString(" ")
        val text = generateSequence(error) { it.cause }.mapNotNull { it.message }.joinToString(" ")
        return when {
            name.contains("AgeRestricted") -> YoutubeException("这条有年龄限制。这里不会绕过，也没有登录去打开它。")
            name.contains("Geographic") -> YoutubeException("这条在当前地区不能看。这里不会换地区绕过。")
            name.contains("Paid") || name.contains("Premium") -> YoutubeException("这条是付费内容。这里不会绕过。")
            name.contains("Private") -> YoutubeException("这条不是公开视频。")
            YoutubeChallenge.isPageReload(text) -> YoutubeException(
                YoutubeChallenge.PAGE_RELOAD,
                needsVerification = true,
                needsPageReload = true,
            )
            YoutubeChallenge.isOtherPlayerRefusal(text) -> YoutubeException(YoutubeChallenge.PLAYER_REFUSED)
            YoutubeChallenge.needsUserVerification(error) -> YoutubeException(
                "YouTube 要求确认不是机器人。可以在应用里打开它的页面，由你自己完成。取消不会改目录。",
                needsVerification = true,
            )
            else -> {
                val empty = YoutubePlaybackFailure.classify(
                    text,
                    hasPlayerToken = videoId.isNotBlank() && YoutubeSession.hasPlayerToken(videoId),
                )
                if (empty != null) {
                    YoutubeException(empty.message, needsVerification = empty.needsVerification)
                } else {
                    YoutubeException("没有读成：${redact(text.ifBlank { "未知错误" })}")
                }
            }
        }
    }

    private fun publicThumb(raw: String?): String {
        val url = raw.orEmpty()
        if (!url.startsWith("http")) return ""
        val host = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")
        if (host.contains("googlevideo", true)) return ""
        return url
    }

    fun redact(raw: String): String =
        raw.replace(Regex("""https?://\S+"""), "[地址已省略]").take(180)

    private data class Item(
        val id: String,
        val title: String,
        val url: String,
        val uploader: String,
        val durationMs: Long,
        val thumb: String,
    )
}

private class YoutubeDownloader : Downloader() {
    override fun execute(request: Request): Response {
        val original = request.dataToSend()
        val videoId = YoutubePlaybackRequest.videoId(original?.toString(Charsets.UTF_8))
        val rewritten = if (request.url().contains("/youtubei/v1/player")) {
            YoutubePlaybackRequest.rewrite(
                url = request.url(),
                method = request.httpMethod(),
                body = original?.toString(Charsets.UTF_8),
                cookie = YoutubeSession.cookie(),
                visitorData = YoutubeSession.visitorData(),
                playerPoToken = videoId?.let { YoutubeSession.playerPot(it) },
                webClientVersion = YoutubeSession.webClientVersion().orEmpty().ifBlank { webClientVersion() },
                nowEpochSeconds = System.currentTimeMillis() / 1000L,
                signatureTimestamp = YoutubeSession.signatureTimestamp(),
            )
        } else {
            null
        }
        if (rewritten != null) {
            val headers = linkedMapOf(
                "Origin" to YoutubePlaybackRequest.WEB_ORIGIN,
                "Referer" to "https://www.youtube.com/",
                "Content-Type" to "application/json",
            )
            rewritten.visitorData?.takeIf { it.isNotBlank() }?.let { headers["X-Goog-Visitor-Id"] = it }
            headers["X-YouTube-Client-Name"] = rewritten.clientName
            headers["X-YouTube-Client-Version"] = rewritten.clientVersion
            val web = post(
                url = rewritten.url,
                method = "POST",
                userAgent = rewritten.userAgent,
                cookie = rewritten.cookie,
                authorization = rewritten.authorization,
                extraHeaders = headers,
                body = rewritten.body.toByteArray(Charsets.UTF_8),
                fallbackUrl = rewritten.url,
            )
            if (YoutubePlaybackRequest.reloadRecovery(web.responseBody(), alreadyUsedOriginal = false) ==
                YoutubePlaybackRequest.ReloadRecovery.UseOriginalOnce
            ) {
                return postOriginal(request, original)
            }
            return web
        }
        return postOriginal(request, original)
    }

    private fun postOriginal(request: Request, body: ByteArray?): Response {
        val headers = linkedMapOf<String, String>()
        request.headers().forEach { (name, values) ->
            if (!name.equals("User-Agent", true) && !name.equals("Cookie", true)) {
                headers[name] = values.joinToString(",")
            }
        }
        return post(
            url = request.url(),
            method = request.httpMethod(),
            userAgent = request.headers()["User-Agent"]?.firstOrNull() ?: YoutubeHeaders.USER_AGENT,
            cookie = YoutubeChallenge.requestCookie(request.url(), YoutubeSession.cookie()),
            authorization = null,
            extraHeaders = headers,
            body = body,
            fallbackUrl = request.url(),
        )
    }

    private fun post(
        url: String,
        method: String,
        userAgent: String,
        cookie: String?,
        authorization: String?,
        extraHeaders: Map<String, String>,
        body: ByteArray?,
        fallbackUrl: String,
    ): Response {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 20_000
            requestMethod = method
            setRequestProperty("Accept", "*/*")
            setRequestProperty("User-Agent", userAgent)
        }
        extraHeaders.forEach { (name, value) -> connection.setRequestProperty(name, value) }
        if (!cookie.isNullOrBlank()) connection.setRequestProperty("Cookie", cookie)
        if (!authorization.isNullOrBlank()) connection.setRequestProperty("Authorization", authorization)
        if (body != null) {
            connection.doOutput = true
            connection.outputStream.use { it.write(body) }
        }
        val code = connection.responseCode
        if (code == 429) throw ReCaptchaException("YouTube 要求验证。", url)
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
        val text = decode(bytes, connection.contentEncoding)
        val headers = connection.headerFields
            .filterKeys { !it.isNullOrBlank() }
            .mapValues { it.value ?: emptyList() }
        return Response(
            code,
            connection.responseMessage,
            headers,
            text,
            connection.url?.toString() ?: fallbackUrl,
        )
    }

    private fun decode(bytes: ByteArray, encoding: String?): String {
        val inflated = if (encoding?.contains("gzip", true) == true) {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
        } else {
            bytes
        }
        return inflated.toString(Charsets.UTF_8)
    }

    private fun webClientVersion(): String {
        cachedWebClientVersion?.let { return it }
        if (!fetchingVersion.compareAndSet(false, true)) return ""
        return try {
            val resolved = runCatching { YoutubeParsingHelper.getClientVersion() }.getOrNull().orEmpty()
            if (resolved.isNotBlank()) cachedWebClientVersion = resolved
            resolved
        } finally {
            fetchingVersion.set(false)
        }
    }

    companion object {
        @Volatile
        private var cachedWebClientVersion: String? = null
        private val fetchingVersion = java.util.concurrent.atomic.AtomicBoolean(false)
    }
}
