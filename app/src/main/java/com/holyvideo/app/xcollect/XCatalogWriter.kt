package com.holyvideo.app.xcollect

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.rawPostJson
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toXCatalogDraft
import com.holyvideo.app.catalog.SourceVariant
import com.holyvideo.app.catalog.SourceVariants
import com.holyvideo.app.catalog.formatClock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.holyvideo.app.business.HostBusinessCaller

internal data class XCatalogDraft(
    val json: String,
    val markdown: String,
    val kept: Int,
    val skippedRetweets: Int,
    val skippedReplies: Int,
    val skippedNoVideo: Int,
    val skippedForeign: Int,
    val skippedSafety: Int,
    val safetyIds: List<String>,
)

internal object XCatalogWriter {
    private val shanghai = ZoneId.of("Asia/Shanghai")
    private val twitterTime = DateTimeFormatter.ofPattern("EEE MMM dd HH:mm:ss Z yyyy", Locale.US)
    private val utcFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC)
    private val shanghaiFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(shanghai)
    private val pretty = Json { prettyPrint = true }

    fun build(
        rawPosts: List<XRawPost>,
        account: String,
        ownerId: String,
        collectedAt: Instant,
        includeRetweets: Boolean,
        skipReplies: Boolean,
        keepForeignVideos: Boolean = false,
        splitAfter: Int = 400, caller: HostBusinessCaller = HostBusinessNative
    ): XCatalogDraft {
        when (val result = caller.call("xCatalogWriter.build", buildJsonObject {
            put("rawPosts", buildJsonArray { rawPosts.forEach { add(rawPostJson(it)) } })
            put("account", account)
            put("ownerId", ownerId)
            put("collectedAtEpochMs", collectedAt.toEpochMilli())
            put("includeRetweets", includeRetweets)
            put("skipReplies", skipReplies)
            put("keepForeignVideos", keepForeignVideos)
            put("splitAfter", splitAfter)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("xCatalogWriter.build") { toXCatalogDraft(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return buildLegacy(
            rawPosts,
            account,
            ownerId,
            collectedAt,
            includeRetweets,
            skipReplies,
            keepForeignVideos,
            splitAfter,
        )
    }

    internal fun buildLegacy(
        rawPosts: List<XRawPost>,
        account: String,
        ownerId: String,
        collectedAt: Instant,
        includeRetweets: Boolean,
        skipReplies: Boolean,
        keepForeignVideos: Boolean = false,
        splitAfter: Int = 400,
    ): XCatalogDraft {
        var skippedRetweets = 0
        var skippedReplies = 0
        var skippedNoVideo = 0
        var skippedForeign = 0
        var skippedSafety = 0
        val safetyIds = mutableListOf<String>()
        val posts = mutableListOf<BuiltPost>()
        val seen = mutableSetOf<String>()
        for (raw in rawPosts) {
            if (raw.id.isBlank() || raw.id in seen) continue
            if (raw.isRetweet && !includeRetweets && !keepForeignVideos) {
                skippedRetweets++
                continue
            }
            if (raw.isReply && skipReplies) {
                skippedReplies++
                continue
            }
            val caption = raw.caption.replace(Regex("\\s+"), " ").trim()
            val tags = raw.hashtags.joinToString(" ") { "#$it" }
            if (XSafety.disallowedLegacy(caption, tags)) {
                skippedSafety++
                safetyIds += raw.id
                continue
            }
            val videos = selectVideos(raw, ownerId, keepForeignVideos)
            if (videos == null) {
                skippedForeign++
                continue
            }
            if (videos.isEmpty()) {
                skippedNoVideo++
                continue
            }
            seen += raw.id
            val whenUtc = instantOf(raw.createdAt, raw.id)
            posts += BuiltPost(
                id = raw.id,
                caption = caption,
                instant = whenUtc,
                sensitive = raw.possiblySensitive,
                videos = videos,
            )
        }
        posts.sortByDescending { it.instant }
        val json = document(account, collectedAt, posts)
        val markdown = markdown(account, collectedAt, posts, splitAfter)
        return XCatalogDraft(
            json = json,
            markdown = markdown,
            kept = posts.size,
            skippedRetweets = skippedRetweets,
            skippedReplies = skippedReplies,
            skippedNoVideo = skippedNoVideo,
            skippedForeign = skippedForeign,
            skippedSafety = skippedSafety,
            safetyIds = safetyIds,
        )
    }

    private fun selectVideos(raw: XRawPost, ownerId: String, keepForeignVideos: Boolean): List<BuiltVideo>? {
        val videos = mutableListOf<BuiltVideo>()
        var foreign = false
        for (item in raw.videos) {
            if (!keepForeignVideos && !raw.isRetweet && item.sourceUserId.isNotBlank() && ownerId.isNotBlank() && item.sourceUserId != ownerId) {
                foreign = true
                continue
            }
            val ranked = rank(item) ?: continue
            videos += ranked
        }
        if (videos.isNotEmpty()) return videos
        return if (foreign) null else emptyList()
    }

    private fun rank(raw: com.holyvideo.app.xcollect.XRawVideo): BuiltVideo? {
        val ranked = SourceVariants.normalizeLegacy(raw.variants, "", 0, 0, 0).toMutableList()
        if (ranked.isEmpty()) return null
        val best = ranked[0]
        if ((best.width <= 0 || best.height <= 0) && raw.width > 0 && raw.height > 0) {
            ranked[0] = best.copy(width = raw.width, height = raw.height)
        }
        val labeled = ranked.map { variant ->
            val label = if (variant.width > 0 && variant.height > 0) {
                SourceVariants.cleanLabelLegacy("${minOf(variant.width, variant.height)}p")
            } else {
                ""
            }
            variant.copy(label = label)
        }
        val chosen = labeled[0]
        return BuiltVideo(
            mediaType = raw.mediaType.ifBlank { "video" },
            mediaKey = raw.mediaKey,
            durationMs = raw.durationMs.coerceAtLeast(0L),
            width = chosen.width,
            height = chosen.height,
            preview = raw.preview,
            bestUrl = chosen.url,
            bitRate = chosen.bitRate,
            variants = labeled,
        )
    }

    private fun document(account: String, collectedAt: Instant, posts: List<BuiltPost>): String {
        val root = buildJsonObject {
            put(
                "meta",
                buildJsonObject {
                    put("name", account)
                    put("account", account)
                    put("post_count", posts.size)
                    put("collected_at_shanghai", shanghaiFormat.format(collectedAt))
                },
            )
            put(
                "posts",
                buildJsonArray {
                    posts.forEach { post ->
                        add(
                            buildJsonObject {
                                put("account", account)
                                put("id", post.id)
                                put("url", "https://x.com/$account/status/${post.id}")
                                put("caption", post.caption)
                                put("created_at_utc", utcFormat.format(post.instant))
                                put("created_at_shanghai", shanghaiFormat.format(post.instant))
                                if (post.sensitive) put("possibly_sensitive", true)
                                put(
                                    "videos",
                                    buildJsonArray {
                                        post.videos.forEach { video -> add(videoJson(video)) }
                                    },
                                )
                            },
                        )
                    }
                },
            )
        }
        return pretty.encodeToString(JsonElement.serializer(), root) + "\n"
    }

    private fun videoJson(video: BuiltVideo): JsonObject = buildJsonObject {
        put("media_type", video.mediaType)
        if (video.mediaKey.isNotBlank()) put("media_key", video.mediaKey)
        put("duration_ms", video.durationMs)
        put("duration", formatClock(video.durationMs))
        put("width", video.width)
        put("height", video.height)
        if (video.preview.startsWith("http://") || video.preview.startsWith("https://")) {
            put("preview_image_url", video.preview)
        }
        put("best_mp4_url", video.bestUrl)
        put("best_mp4_bit_rate", video.bitRate)
        put(
            "variants",
            buildJsonArray {
                video.variants.forEach { variant ->
                    add(
                        buildJsonObject {
                            put("url", variant.url)
                            put("width", variant.width)
                            put("height", variant.height)
                            put("bitRate", variant.bitRate)
                            if (variant.contentType.isNotBlank()) put("contentType", variant.contentType)
                            if (variant.label.isNotBlank()) put("label", variant.label)
                        },
                    )
                }
            },
        )
    }

    private fun markdown(account: String, collectedAt: Instant, posts: List<BuiltPost>, splitAfter: Int): String {
        val collected = shanghaiFormat.format(collectedAt)
        if (posts.size > splitAfter) {
            val byYear = posts.groupBy { shanghaiFormat.format(it.instant).take(4) }
            val years = byYear.keys.sortedDescending()
            val index = buildString {
                appendLine("# $account 目录")
                appendLine()
                appendLine("账号：@$account")
                appendLine("收集时间（上海）：$collected")
                appendLine("帖子数：${posts.size}")
                appendLine()
                appendLine("帖子较多，按年份拆开。播放请用 JSON。这里的链接只是原帖。")
                appendLine()
                years.forEach { year -> appendLine("- $year 见同一次导出的 Markdown。") }
            }
            return index + "\n" + years.joinToString("\n") { year ->
                table(account, collected, "$account $year", byYear.getValue(year))
            }
        }
        return table(account, collected, account, posts)
    }

    private fun table(account: String, collected: String, title: String, posts: List<BuiltPost>): String = buildString {
        appendLine("# $title 目录")
        appendLine()
        appendLine("账号：@$account")
        appendLine("收集时间（上海）：$collected")
        appendLine("帖子数：${posts.size}")
        appendLine()
        appendLine("这是观看目录。可播放的地址在 JSON 的 posts[].videos[] 里，直链会过期。下面的链接是原帖。")
        appendLine()
        appendLine("| 账号 | 发帖时间（上海时区） | 时长 | 帖子 |")
        appendLine("| --- | --- | --- | --- |")
        posts.forEach { post ->
            val duration = post.videos.firstOrNull()?.let { formatClock(it.durationMs) }.orEmpty()
            val caption = post.caption.replace("|", " ").ifBlank { "原帖" }.take(80)
            val time = shanghaiFormat.format(post.instant)
            appendLine("| $account | $time | $duration | [$caption](https://x.com/$account/status/${post.id}) |")
        }
        appendLine()
    }

    private fun instantOf(raw: String, id: String): Instant {
        val text = raw.trim()
        if (text.isNotEmpty()) {
            try {
                return OffsetDateTime.parse(text.replace(" ", "T").let {
                    if (it.endsWith("Z")) it else it
                }).toInstant()
            } catch (_: Exception) {
                // Twitter's created_at is not ISO.
            }
            try {
                if (text.endsWith("Z")) return Instant.parse(text)
            } catch (_: Exception) {
                // Try the next pattern.
            }
            try {
                return OffsetDateTime.parse(text, twitterTime).toInstant()
            } catch (_: Exception) {
                // Snowflake below.
            }
            try {
                return LocalDateTime.parse(text, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                    .atZone(shanghai)
                    .toInstant()
            } catch (_: Exception) {
                // Snowflake below.
            }
        }
        val snowflake = id.toLongOrNull()?.let { (it shr 22) + 1_288_834_974_657L }
        return if (snowflake != null && snowflake > 0) Instant.ofEpochMilli(snowflake) else Instant.EPOCH
    }
}

private data class BuiltPost(
    val id: String,
    val caption: String,
    val instant: Instant,
    val sensitive: Boolean,
    val videos: List<BuiltVideo>,
)

private data class BuiltVideo(
    val mediaType: String,
    val mediaKey: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val preview: String,
    val bestUrl: String,
    val bitRate: Int,
    val variants: List<SourceVariant>,
)
