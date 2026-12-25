package com.holyvideo.app.xcollect

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toXLinkedTweetOrNull
import com.holyvideo.app.business.toXTimelinePage
import com.holyvideo.app.business.toXUserProfileOrNull
import com.holyvideo.app.catalog.SourceVariant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import com.holyvideo.app.business.HostBusinessCaller

internal data class XRawVideo(
    val mediaType: String,
    val mediaKey: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val preview: String,
    val sourceUserId: String,
    val variants: List<SourceVariant>,
)

internal data class XRawPost(
    val id: String,
    val caption: String,
    val createdAt: String,
    val isRetweet: Boolean,
    val isReply: Boolean,
    val possiblySensitive: Boolean,
    val hashtags: List<String>,
    val videos: List<XRawVideo>,
    val linkStatusIds: List<String> = emptyList(),
)

internal data class XLinkedTweet(
    val videos: List<XRawVideo>,
    val caption: String,
    val hashtags: List<String>,
)

internal data class XUserProfile(
    val id: String,
    val screenName: String,
    val protectedAccount: Boolean,
)

internal data class XTimelinePage(
    val posts: List<XRawPost>,
    val cursor: String?,
)

internal object XTimeline {
    private val statusUrl = Regex(
        """(?i)(?:https?://)?(?:www\.|mobile\.)?(?:x\.com|twitter\.com)/(?:[A-Za-z0-9_]{1,15}|i/web)/status(?:es)?/([0-9]+)""",
    )

    fun user(root: JsonObject, caller: HostBusinessCaller = HostBusinessNative): XUserProfile? {
        when (val outcome = caller.call("xTimeline.user", buildJsonObject { put("root", root.toString()) })) {
            is HostBusinessResult.Success -> {
                val mapped = outcome.strictMap("xTimeline.user") { toXUserProfileOrNull(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return userLegacy(root)
    }

    internal fun userLegacy(root: JsonObject): XUserProfile? {
        val result = root.obj("data")?.obj("user")?.obj("result") ?: return null
        if (result.str("__typename") == "UserUnavailable") return null
        val legacy = result.obj("legacy")
        val id = result.str("rest_id").ifBlank { legacy?.str("id_str").orEmpty() }
        val name = result.obj("core")?.str("screen_name").orEmpty().ifBlank { legacy?.str("screen_name").orEmpty() }
        if (id.isBlank() || name.isBlank()) return null
        val locked = result.obj("privacy")?.bool("protected")
            ?: legacy?.bool("protected")
            ?: false
        return XUserProfile(id, name.removePrefix("@"), locked)
    }

    fun page(root: JsonElement, includeNestedReposts: Boolean = false, caller: HostBusinessCaller = HostBusinessNative): XTimelinePage {
        when (val outcome = caller.call("xTimeline.page", buildJsonObject {
            put("root", root.toString())
            put("includeNestedReposts", includeNestedReposts)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = outcome.strictMap("xTimeline.page") { toXTimelinePage(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return pageLegacy(root, includeNestedReposts)
    }

    internal fun pageLegacy(root: JsonElement, includeNestedReposts: Boolean = false): XTimelinePage {
        val posts = mutableListOf<XRawPost>()
        var cursor: String? = null
        fun walk(element: JsonElement, insideQuote: Boolean) {
            when (element) {
                is JsonArray -> element.forEach { walk(it, insideQuote) }
                is JsonObject -> {
                    val cursorType = element.str("cursorType")
                    val entryId = element.str("entryId")
                    if (cursorType.equals("Bottom", true) || entryId.startsWith("cursor-bottom")) {
                        cursorValue(element)?.let { cursor = it }
                    }
                    if (!insideQuote && looksLikeTweet(element)) {
                        parseTweet(element, includeNestedReposts)?.let { posts += it }
                        return
                    }
                    element.forEach { (key, child) ->
                        val quoted = insideQuote || key == "quoted_status_result" || key == "quoted_status"
                        walk(child, quoted)
                    }
                }
                else -> Unit
            }
        }
        walk(root, false)
        return XTimelinePage(posts.distinctBy { it.id }, cursor)
    }

    private fun cursorValue(element: JsonObject): String? {
        val content = element.obj("content")
        return sequenceOf(element, content, content?.obj("itemContent"))
            .mapNotNull { candidate ->
                candidate?.str("value")?.takeIf { it.isNotBlank() }
            }
            .firstOrNull()
    }

    private fun looksLikeTweet(obj: JsonObject): Boolean {
        val type = obj.str("__typename")
        if (type == "User") return false
        if (type == "TweetWithVisibilityResults") return obj.obj("tweet") != null
        val id = obj.str("rest_id")
        if (id.isBlank() || id.any { !it.isDigit() }) return false
        if (type == "Tweet") return true
        val legacy = obj.obj("legacy")
        val text = obj.str("full_text").ifBlank { legacy?.str("full_text").orEmpty() }
        val media = obj["extended_entities"] is JsonObject || legacy?.get("extended_entities") is JsonObject
        return text.isNotBlank() || media
    }

    private fun parseTweet(raw: JsonObject, includeNestedReposts: Boolean): XRawPost? {
        val tweet = if (raw.str("__typename") == "TweetWithVisibilityResults") raw.obj("tweet") ?: return null else raw
        val legacy = tweet.obj("legacy")
        val id = tweet.str("rest_id").ifBlank { legacy?.str("id_str").orEmpty() }
        if (id.isBlank()) return null
        val note = noteText(tweet)
        val caption = note.ifBlank { legacy?.str("full_text").orEmpty() }.ifBlank { tweet.str("full_text") }
        val created = legacy?.str("created_at").orEmpty().ifBlank { tweet.str("created_at") }
        val retweetId = legacy?.str("retweeted_status_id_str").orEmpty().ifBlank { tweet.str("retweeted_status_id_str") }
        val retweetResult = tweet.obj("retweeted_status_result") ?: legacy?.obj("retweeted_status_result")
        val quotedResult = tweet.obj("quoted_status_result") ?: legacy?.obj("quoted_status_result")
        val quotedId = legacy?.str("quoted_status_id_str").orEmpty().ifBlank { tweet.str("quoted_status_id_str") }
        val classicRetweet = retweetId.isNotBlank() || retweetResult != null
        val quote = quotedResult != null || quotedId.isNotBlank()
        val replyId = legacy?.str("in_reply_to_status_id_str").orEmpty().ifBlank { tweet.str("in_reply_to_status_id_str") }
        val hashtags = hashtagsOf(legacy?.obj("entities")) + hashtagsOf(tweet.obj("entities"))
        val own = videosOf(tweet)
        val videos = when {
            own.isNotEmpty() -> own
            includeNestedReposts -> nestedVideos(tweet)
            retweetId.isNotBlank() -> {
                val inner = tweet.obj("retweeted_status_result")?.obj("result")
                    ?: legacy?.obj("retweeted_status_result")?.obj("result")
                if (inner == null) emptyList() else videosOf(inner)
            }
            else -> emptyList()
        }
        return XRawPost(
            id = id,
            caption = caption,
            createdAt = created,
            isRetweet = classicRetweet || (includeNestedReposts && quote),
            isReply = replyId.isNotBlank(),
            possiblySensitive = legacy?.bool("possibly_sensitive") ?: tweet.bool("possibly_sensitive"),
            hashtags = hashtags.distinct(),
            videos = videos,
            linkStatusIds = linkIdsOf(tweet, legacy),
        )
    }

    /**
     * Unwrap a TweetResultByRestId response. The linked post may be wrapped in
     * TweetWithVisibilityResults, be a retweet, or only quote the post with the video.
     */
    fun linkedTweet(root: JsonObject, caller: HostBusinessCaller = HostBusinessNative): XLinkedTweet? {
        when (val outcome = caller.call("xTimeline.linkedTweet", buildJsonObject { put("root", root.toString()) })) {
            is HostBusinessResult.Success -> {
                val mapped = outcome.strictMap("xTimeline.linkedTweet") { toXLinkedTweetOrNull(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return linkedTweetLegacy(root)
    }

    internal fun linkedTweetLegacy(root: JsonObject): XLinkedTweet? {
        val result = root.obj("data")?.obj("tweetResult")?.obj("result") ?: return null
        val tweet = unwrapTweet(result) ?: return null
        if (isUnavailable(tweet)) return null
        val legacy = tweet.obj("legacy")
        val id = tweet.str("rest_id").ifBlank { legacy?.str("id_str").orEmpty() }
        if (id.isBlank()) return null
        val caption = noteText(tweet).ifBlank { legacy?.str("full_text").orEmpty() }.ifBlank { tweet.str("full_text") }
        val hashtags = hashtagsOf(legacy?.obj("entities")) + hashtagsOf(tweet.obj("entities"))
        return XLinkedTweet(
            videos = videosFromResult(tweet, includeQuoted = true),
            caption = caption,
            hashtags = hashtags.distinct(),
        )
    }

    private fun nestedVideos(tweet: JsonObject): List<XRawVideo> {
        val legacy = tweet.obj("legacy")
        val retweeted = resultObject(tweet.obj("retweeted_status_result") ?: legacy?.obj("retweeted_status_result"))
        if (retweeted != null) {
            val videos = videosFromResult(retweeted, includeQuoted = true, depth = 1)
            if (videos.isNotEmpty()) return videos
        }
        val quoted = resultObject(
            tweet.obj("quoted_status_result")
                ?: legacy?.obj("quoted_status_result")
                ?: tweet.obj("quoted_status"),
        )
        return if (quoted == null) emptyList() else videosFromResult(quoted, includeQuoted = true, depth = 1)
    }

    private fun videosFromResult(result: JsonObject?, includeQuoted: Boolean, depth: Int = 0): List<XRawVideo> {
        if (result == null || depth > 4) return emptyList()
        val tweet = unwrapTweet(result) ?: return emptyList()
        if (isUnavailable(tweet)) return emptyList()
        val own = videosOf(tweet)
        if (own.isNotEmpty()) return own
        val legacy = tweet.obj("legacy")
        val retweeted = resultObject(tweet.obj("retweeted_status_result") ?: legacy?.obj("retweeted_status_result"))
        if (retweeted != null) {
            val nested = videosFromResult(retweeted, includeQuoted, depth + 1)
            if (nested.isNotEmpty()) return nested
        }
        if (includeQuoted) {
            val quoted = resultObject(
                tweet.obj("quoted_status_result")
                    ?: legacy?.obj("quoted_status_result")
                    ?: tweet.obj("quoted_status"),
            )
            if (quoted != null) {
                val nested = videosFromResult(quoted, includeQuoted, depth + 1)
                if (nested.isNotEmpty()) return nested
            }
        }
        return emptyList()
    }

    private fun resultObject(value: JsonObject?): JsonObject? {
        if (value == null) return null
        return value.obj("result") ?: value
    }

    private fun unwrapTweet(raw: JsonObject): JsonObject? {
        return if (raw.str("__typename") == "TweetWithVisibilityResults") {
            raw.obj("tweet")?.let { unwrapTweet(it) }
        } else {
            raw
        }
    }

    private fun isUnavailable(tweet: JsonObject): Boolean {
        val type = tweet.str("__typename")
        return type == "TweetTombstone" || type == "TweetUnavailable"
    }

    private fun noteResult(tweet: JsonObject): JsonObject? =
        tweet.obj("note_tweet")?.obj("note_tweet_results")?.obj("result")

    private fun noteText(tweet: JsonObject): String = noteResult(tweet)?.str("text").orEmpty()

    private fun linkIdsOf(tweet: JsonObject, legacy: JsonObject?): List<String> {
        val ids = linkedSetOf<String>()
        val entityUrls = listOfNotNull(
            legacy?.obj("entities")?.arr("urls"),
            tweet.obj("entities")?.arr("urls"),
            noteResult(tweet)?.obj("entity_set")?.arr("urls"),
        )
        for (urls in entityUrls) {
            for (element in urls) {
                val expanded = (element as? JsonObject)?.str("expanded_url").orEmpty()
                if (expanded.isNotBlank()) {
                    statusUrl.findAll(expanded).forEach { ids += it.groupValues[1] }
                }
            }
        }
        if (ids.isEmpty()) {
            val texts = listOf(
                legacy?.str("full_text").orEmpty(),
                tweet.str("full_text"),
                noteText(tweet),
            )
            for (text in texts) {
                statusUrl.findAll(text).forEach { ids += it.groupValues[1] }
            }
        }
        return ids.toList()
    }

    private fun videosOf(tweet: JsonObject): List<XRawVideo> {
        val source = if (tweet.str("__typename") == "TweetWithVisibilityResults") tweet.obj("tweet") ?: tweet else tweet
        val legacy = source.obj("legacy")
        val media = legacy?.obj("extended_entities")?.arr("media")
            ?: source.obj("extended_entities")?.arr("media")
            ?: legacy?.obj("entities")?.arr("media")
            ?: return emptyList()
        return media.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val type = item.str("type")
            if (type != "video" && type != "animated_gif") return@mapNotNull null
            val info = item.obj("video_info") ?: return@mapNotNull null
            val variants = info.arr("variants").orEmpty().mapNotNull { variantElement ->
                val variant = variantElement as? JsonObject ?: return@mapNotNull null
                val url = variant.str("url")
                if (!url.startsWith("http://") && !url.startsWith("https://")) return@mapNotNull null
                SourceVariant(
                    url = url,
                    bitRate = variant.longNumber("bitrate"),
                    contentType = variant.str("content_type"),
                )
            }
            if (variants.isEmpty()) return@mapNotNull null
            val original = item.obj("original_info")
            val sourceUserId = item.str("source_user_id_str").ifBlank {
                item.obj("additional_media_info")
                    ?.obj("source_user")
                    ?.obj("user_results")
                    ?.obj("result")
                    ?.str("rest_id")
                    .orEmpty()
            }
            XRawVideo(
                mediaType = type,
                mediaKey = item.str("id_str"),
                durationMs = info.longNumber("duration_millis").toLong(),
                width = original?.longNumber("width") ?: 0,
                height = original?.longNumber("height") ?: 0,
                preview = item.str("media_url_https"),
                sourceUserId = sourceUserId,
                variants = variants,
            )
        }
    }

    private fun hashtagsOf(entities: JsonObject?): List<String> {
        return entities?.arr("hashtags").orEmpty().mapNotNull { element ->
            (element as? JsonObject)?.str("text")?.takeIf { it.isNotBlank() }
        }
    }
}

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

internal fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

internal fun JsonObject.str(key: String): String {
    val primitive = this[key]?.jsonPrimitive ?: return ""
    return primitive.contentOrNull.orEmpty()
}

internal fun JsonObject.bool(key: String): Boolean {
    val primitive = this[key]?.jsonPrimitive ?: return false
    return primitive.booleanOrNull ?: (primitive.contentOrNull == "true")
}

internal fun JsonObject.longNumber(key: String): Int {
    val primitive = this[key]?.jsonPrimitive ?: return 0
    return primitive.longOrNull?.toInt() ?: primitive.contentOrNull?.toIntOrNull() ?: 0
}
