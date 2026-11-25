package com.holyvideo.app.catalog

data class VideoAsset(
    val mediaKey: String = "",
    val mediaType: String = "",
    val durationMs: Long = 0L,
    val durationLabel: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val previewImageUrl: String = "",
    val mp4Url: String = "",
    val bitRate: Int = 0,
    val account: String = "",
    val postUrl: String = "",
    val caption: String = "",
    val createdAtShanghai: String = "",
    val possiblySensitive: Boolean = false,
    val variants: List<SourceVariant> = emptyList(),
)

data class PostRecord(
    val account: String = "",
    val postId: String = "",
    val postUrl: String = "",
    val caption: String = "",
    val createdAtShanghai: String = "",
    val durationLabel: String = "",
    val possiblySensitive: Boolean = false,
    val videos: List<VideoAsset> = emptyList(),
)

data class FeedClip(
    val itemKey: String,
    val postId: String,
    val mediaKey: String,
    val account: String,
    val postUrl: String,
    val caption: String,
    val createdAtShanghai: String,
    val createdAtEpochMs: Long,
    val possiblySensitive: Boolean,
    val mediaType: String,
    val durationMs: Long,
    val durationLabel: String,
    val width: Int,
    val height: Int,
    val previewImageUrl: String,
    val mp4Url: String,
    val bitRate: Int,
    val variants: List<SourceVariant> = emptyList(),
    val sortIndex: Int = 0,
) {
    val playable: Boolean get() = directlyPlayable(mediaType, mp4Url)
}

fun directlyPlayable(mediaType: String, url: String): Boolean {
    return url.startsWith("http://") || url.startsWith("https://") ||
        mediaType == "telegram" || mediaType == "pikpak"
}

data class ParsedFile(
    val suggestedName: String,
    val format: String,
    val posts: List<PostRecord>,
    val warnings: List<String>,
)

data class ClipBuild(
    val clips: List<FeedClip>,
    val duplicatesSkipped: Int,
)
