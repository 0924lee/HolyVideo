package com.holyvideo.app.youtube

import com.holyvideo.app.catalog.QualityTier
import kotlin.math.abs

data class YoutubeVideoTrack(
    val itag: Int,
    val width: Int,
    val height: Int,
    val fps: Int,
    val codec: String,
    val bitrate: Int,
    val videoOnly: Boolean,
    val container: String,
)

data class YoutubeAudioTrack(
    val itag: Int,
    val codec: String,
    val bitrate: Int,
    val language: String = "",
    val name: String = "",
    val original: Boolean = true,
)

data class YoutubePair(
    val video: YoutubeVideoTrack,
    val audio: YoutubeAudioTrack?,
) {
    val videoKey: String get() = YoutubeLadder.cacheKey("video", video.itag, video.codec)
    val audioKey: String? get() = audio?.let { YoutubeLadder.cacheKey("audio", it.itag, it.codec) }

    fun token(videoId: String): String {
        val audioItag = audio?.itag ?: 0
        return "holyvideo-yt://$videoId/${video.itag}/$audioItag/${video.codec.substringBefore('.').lowercase()}"
    }
}

data class YoutubeSwitch(
    val token: String,
    val seekMs: Long,
    val stayPaused: Boolean,
)

object YoutubeLadder {
    private val videoCodecs = listOf("avc1", "vp9", "av01")

    fun cacheKey(kind: String, itag: Int, codec: String): String {
        val family = codec.substringBefore('.').substringBefore(',').lowercase()
        return "yt:$kind:$itag:$family"
    }

    fun mediaCacheKey(videoId: String, itag: Int, codec: String): String =
        "yt:$videoId:${cacheKey("m", itag, codec)}"

    fun pairs(videos: List<YoutubeVideoTrack>, audios: List<YoutubeAudioTrack>): List<YoutubePair> {
        val usableAudio = audios.filter { audioFamily(it.codec) != null && it.itag > 0 }
        val result = mutableListOf<YoutubePair>()
        videos.filter { it.itag > 0 && videoFamily(it.codec) != null }.forEach { video ->
            if (!video.videoOnly) {
                result += YoutubePair(video, null)
                return@forEach
            }
            val audio = chooseAudio(video, usableAudio) ?: return@forEach
            result += YoutubePair(video, audio)
        }
        return result.sortedWith(rank)
    }

    fun select(pairs: List<YoutubePair>, tier: QualityTier): YoutubePair? {
        if (pairs.isEmpty()) return null
        val ranked = pairs.sortedWith(rank)
        if (tier.kind == QualityTier.MAX || tier.value <= 0) return ranked.first()
        if (tier.kind == QualityTier.SIDE) {
            return ranked.minWith(
                compareBy<YoutubePair> { abs(shortSide(it.video) - tier.value) }
                    .thenBy { codecRank(it.video.codec) }
                    .thenByDescending { it.video.bitrate },
            )
        }
        if (tier.kind == QualityTier.RATE) {
            return ranked.minWith(
                compareBy<YoutubePair> { abs(it.video.bitrate - tier.value) }
                    .thenByDescending { shortSide(it.video) },
            )
        }
        return ranked.first()
    }

    fun switch(token: String, currentToken: String?, positionMs: Long, paused: Boolean): YoutubeSwitch? {
        if (token.isBlank() || token == currentToken) return null
        return YoutubeSwitch(token, positionMs.coerceAtLeast(0L), paused)
    }

    fun allowAnotherResolve(attempt: Int): Boolean = attempt < 1

    private fun chooseAudio(video: YoutubeVideoTrack, audios: List<YoutubeAudioTrack>): YoutubeAudioTrack? {
        if (audios.isEmpty()) return null
        val preferred = if (containerFamily(video.container, video.codec) == "webm") "opus" else "mp4a"
        val pool = audios.filter { audioFamily(it.codec) == preferred }.ifEmpty { audios }
        return pool.sortedWith(
            compareByDescending<YoutubeAudioTrack> { it.original }
                .thenByDescending { it.bitrate }
                .thenBy { it.itag },
        ).first()
    }

    private val rank = compareByDescending<YoutubePair> { shortSide(it.video) }
        .thenBy { codecRank(it.video.codec) }
        .thenByDescending { it.video.fps }
        .thenByDescending { it.video.bitrate }

    private fun shortSide(video: YoutubeVideoTrack): Int = when {
        video.width > 0 && video.height > 0 -> minOf(video.width, video.height)
        video.height > 0 -> video.height
        else -> video.width
    }

    private fun codecRank(codec: String): Int {
        val family = videoFamily(codec) ?: return videoCodecs.size
        return videoCodecs.indexOf(family).takeIf { it >= 0 } ?: videoCodecs.size
    }

    private fun videoFamily(codec: String): String? {
        val text = codec.lowercase()
        return when {
            text.startsWith("avc1") || text.contains("h264") || text.contains("avc") -> "avc1"
            text.startsWith("vp9") || text.startsWith("vp09") -> "vp9"
            text.startsWith("av01") || text.contains("av1") -> "av01"
            else -> null
        }
    }

    private fun audioFamily(codec: String): String? {
        val text = codec.lowercase()
        return when {
            text.startsWith("mp4a") || text.contains("aac") -> "mp4a"
            text.startsWith("opus") -> "opus"
            else -> null
        }
    }

    private fun containerFamily(container: String, codec: String): String {
        val text = container.lowercase()
        if (text.contains("webm")) return "webm"
        if (text.contains("mp4") || text.contains("mpeg")) return "mp4"
        return if (videoFamily(codec) == "vp9") "webm" else "mp4"
    }
}
