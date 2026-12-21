package com.holyvideo.app.xcollect

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant

data class XHttpResult(
    val code: Int,
    val body: String,
)

fun interface XTransport {
    fun get(url: String, headers: Map<String, String>): XHttpResult
}

data class XCollectRequest(
    val handle: String,
    val userId: String = "",
    val session: XSession,
    val includeRetweets: Boolean = false,
    val skipReplies: Boolean = false,
    val keepForeignVideos: Boolean = false,
    val limit: Int = 0,
)

data class XCollectOutcome(
    val account: String,
    val ownerId: String,
    val json: String,
    val markdown: String,
    val kept: Int,
    val skippedRetweets: Int,
    val skippedReplies: Int,
    val skippedNoVideo: Int,
    val skippedForeign: Int,
    val skippedSafety: Int,
    val safetyIds: List<String>,
    val warnings: List<String>,
    val complete: Boolean = false,
) {
    fun summary(): String {
        val parts = mutableListOf(
            "保留 $kept 条",
            "跳过转帖 $skippedRetweets",
            "回复 $skippedReplies",
            "无视频 $skippedNoVideo",
            "非原创 $skippedForeign",
            "安全过滤 $skippedSafety",
        )
        val head = parts.joinToString("，") + "。"
        val ids = if (safetyIds.isEmpty()) {
            ""
        } else {
            val shown = safetyIds.take(20).joinToString(", ")
            val extra = if (safetyIds.size > 20) " …" else ""
            "\n安全过滤的帖子 id（不含正文）：$shown$extra"
        }
        val notes = warnings.joinToString("\n")
        return listOf(head + ids, notes).filter { it.isNotBlank() }.joinToString("\n")
    }
}

/**
 * Cookie-authenticated read of X's public web GraphQL media timeline.
 * Query ids match twscrape 0.21.0, the desktop tool's pinned collector.
 * There is no HolyVideo API key. The bearer is the public web client token.
 */
object XEndpoints {
    // Query ids follow gallery-dl's current X extractor (checked 2026-12-21).
    // Live guest requests verified UserByScreenName, UserTweets and
    // TweetResultByRestId. UserMedia and UserByRestId require authenticated
    // cookies (guests receive HTTP 404), so those ids follow gallery-dl.
    const val USER_BY_SCREEN_NAME = "ck5KkZ8t5cOmoLssopN99Q/UserByScreenName"
    const val USER_BY_REST_ID = "8r5oa_2vD0WkhIAOkY4TTA/UserByRestId"
    const val USER_MEDIA = "jCRhbOzdgOHp6u9H4g2tEg/UserMedia"

    // X rotates these occasionally; if UserTweets starts returning 404 we keep
    // the media timeline result and warn instead of failing the whole collection.
    const val USER_TWEETS = "E8Wq-_jFSaU7hxVcuOPR9g/UserTweets"
    const val TWEET_RESULT_BY_REST_ID = "qxWQxcMLiTPcavz9Qy5hwQ/TweetResultByRestId"
    const val BEARER = "Bearer AAAAAAAAAAAAAAAAAAAAANRILgAAAAAAnNwIzUejRCOuH5E6I8xnZz4puTs%3D1Zv7ttfk8LF81IUq16cHjhLTvJu4FA33AGWWjCpTnA"
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    val features: Map<String, Boolean> = linkedMapOf(
        "articles_preview_enabled" to true,
        "c9s_tweet_anatomy_moderator_badge_enabled" to true,
        "communities_web_enable_tweet_community_results_fetch" to true,
        "creator_subscriptions_quote_tweet_preview_enabled" to false,
        "creator_subscriptions_tweet_preview_api_enabled" to true,
        "freedom_of_speech_not_reach_fetch_enabled" to true,
        "graphql_is_translatable_rweb_tweet_is_translatable_enabled" to true,
        "longform_notetweets_consumption_enabled" to true,
        "longform_notetweets_inline_media_enabled" to true,
        "longform_notetweets_rich_text_read_enabled" to true,
        "responsive_web_edit_tweet_api_enabled" to true,
        "responsive_web_enhance_cards_enabled" to false,
        "responsive_web_graphql_exclude_directive_enabled" to true,
        "responsive_web_graphql_skip_user_profile_image_extensions_enabled" to false,
        "responsive_web_grok_community_note_auto_translation_is_enabled" to false,
        "responsive_web_graphql_timeline_navigation_enabled" to true,
        "responsive_web_grok_imagine_annotation_enabled" to false,
        "responsive_web_media_download_video_enabled" to false,
        "responsive_web_profile_redirect_enabled" to true,
        "responsive_web_twitter_article_tweet_consumption_enabled" to true,
        "rweb_tipjar_consumption_enabled" to true,
        "rweb_video_timestamps_enabled" to true,
        "standardized_nudges_misinfo" to true,
        "tweet_awards_web_tipping_enabled" to false,
        "tweet_with_visibility_results_prefer_gql_limited_actions_policy_enabled" to true,
        "tweet_with_visibility_results_prefer_gql_media_interstitial_enabled" to false,
        "tweetypie_unmention_optimization_enabled" to true,
        "verified_phone_label_enabled" to false,
        "view_counts_everywhere_api_enabled" to true,
        "responsive_web_grok_analyze_button_fetch_trends_enabled" to false,
        "premium_content_api_read_enabled" to false,
        "profile_label_improvements_pcf_label_in_post_enabled" to false,
        "responsive_web_grok_share_attachment_enabled" to false,
        "responsive_web_grok_analyze_post_followups_enabled" to false,
        "responsive_web_grok_image_annotation_enabled" to false,
        "responsive_web_grok_analysis_button_from_backend" to false,
        "responsive_web_jetfuel_frame" to false,
        "rweb_video_screen_enabled" to true,
        "responsive_web_grok_show_grok_translated_post" to true,
    )

    val userFeatures: Map<String, Boolean> = mapOf(
        "highlights_tweets_tab_ui_enabled" to true,
        "hidden_profile_likes_enabled" to true,
        "creator_subscriptions_tweet_preview_api_enabled" to true,
        "hidden_profile_subscriptions_enabled" to true,
        "subscriptions_verification_info_verified_since_enabled" to true,
        "subscriptions_verification_info_is_identity_verified_enabled" to false,
        "responsive_web_twitter_article_notes_tab_enabled" to false,
        "subscriptions_feature_can_gift_premium" to false,
        "profile_label_improvements_pcf_label_in_post_enabled" to false,
    )

    fun url(operation: String, variables: JsonObject, features: Map<String, Boolean>, fieldToggles: JsonObject? = null): String {
        val query = buildString {
            append("variables=")
            append(encode(variables.toString()))
            append("&features=")
            append(encode(jsonObject(features).toString()))
            if (fieldToggles != null) {
                append("&fieldToggles=")
                append(encode(fieldToggles.toString()))
            }
        }
        return "https://x.com/i/api/graphql/$operation?$query"
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    private fun jsonObject(values: Map<String, Boolean>): JsonObject = buildJsonObject {
        values.forEach { (key, value) -> put(key, value) }
    }
}

class XCollector(
    private val transport: XTransport,
    private val now: () -> Instant = { Instant.now() },
) {
    fun collect(
        request: XCollectRequest,
        shouldContinue: () -> Boolean = { true },
        onProgress: (String) -> Unit = {},
    ): XCollectOutcome {
        if (!shouldContinue()) throw XCollectException("已取消。", cancelled = true)
        val handle = normalizeHandle(request.handle)
        val userId = XHandles.userId(request.userId)
        request.session.validate()
        onProgress("正在确认账号")
        val profile = if (userId.isNotEmpty()) lookupById(request.session, userId) else lookupByHandle(request.session, handle)
        if (profile.protectedAccount) {
            throw XCollectException("@${profile.screenName} 不是公开账号，不采集。")
        }
        if (handle.isNotEmpty() && !profile.screenName.equals(handle, ignoreCase = true)) {
            throw XCollectException("用户 id 对应的是 @${profile.screenName}，和输入的 @$handle 不一致。")
        }
        val account = profile.screenName
        val includeReposts = request.includeRetweets || request.keepForeignVideos
        val warnings = mutableListOf<String>()
        val raw = mutableListOf<XRawPost>()
        var cursor: String? = null
        var previousCursor: String? = null
        var emptyPages = 0
        var pageNumber = 0
        var stop = TimelineStop.PageCap
        while (pageNumber < MAX_PAGES) {
            if (!shouldContinue()) throw XCollectException("已取消。", cancelled = true)
            if (request.limit > 0 && raw.count { it.videos.isNotEmpty() } >= request.limit) {
                stop = TimelineStop.RequestLimit
                break
            }
            pageNumber++
            onProgress("正在读取第 $pageNumber 页")
            val body = try {
                fetch(request.session) { extras ->
                    XEndpoints.url(
                        XEndpoints.USER_MEDIA,
                        mediaVariables(profile.id, cursor),
                        XEndpoints.features + extras,
                        buildJsonObject { put("withArticlePlainText", false) },
                    )
                }
            } catch (error: XCollectException) {
                if (raw.isNotEmpty() && error.message?.contains("限流") == true) {
                    warnings += error.message.orEmpty()
                    stop = TimelineStop.RateLimited
                    break
                }
                throw error
            }
            val page = XTimeline.page(body, includeNestedReposts = includeReposts)
            if (page.posts.isEmpty()) {
                emptyPages++
                if (page.cursor.isNullOrBlank() || emptyPages >= 3) {
                    stop = TimelineStop.TimelineEnded
                    break
                }
            } else {
                emptyPages = 0
                raw += page.posts
            }
            val next = page.cursor
            if (next.isNullOrBlank() || next == previousCursor || next == cursor) {
                stop = TimelineStop.TimelineEnded
                break
            }
            previousCursor = cursor
            cursor = next
        }
        if (stop == TimelineStop.PageCap) {
            warnings += "已到本机读取上限。X 的时间线还会分页，部分接口大约到 3200 条就停。"
        }
        var complete = stop == TimelineStop.TimelineEnded || stop == TimelineStop.RequestLimit
        var posts: List<XRawPost> = raw
        if (includeReposts) {
            val timeline = readUserTweets(request, profile.id, shouldContinue, onProgress, warnings)
            val merged = mergePosts(raw, timeline.posts)
                .sortedByDescending { it.id.toLongOrNull() ?: 0L }
            val lookedUp = resolveLinkedVideos(
                request.session,
                merged,
                request.limit,
                shouldContinue,
                onProgress,
                warnings,
            )
            posts = lookedUp.posts
            complete = complete && timeline.complete && lookedUp.complete
        }
        val limited = limitPosts(posts, request.limit)
        if (includeReposts && request.limit > 0 && limited.count { it.videos.isNotEmpty() } >= request.limit) {
            complete = true
        }
        val draft = XCatalogWriter.build(
            rawPosts = limited,
            account = account,
            ownerId = profile.id,
            collectedAt = now(),
            includeRetweets = request.includeRetweets,
            keepForeignVideos = request.keepForeignVideos,
            skipReplies = request.skipReplies,
        )
        warnings += "video.twimg.com / pbs.twimg.com 直链会过期或返回 403，需要时再生成一次。x.com 帖子链接可以长期打开。"
        return XCollectOutcome(
            account = account,
            ownerId = profile.id,
            json = draft.json,
            markdown = draft.markdown,
            kept = draft.kept,
            skippedRetweets = draft.skippedRetweets,
            skippedReplies = draft.skippedReplies,
            skippedNoVideo = draft.skippedNoVideo,
            skippedForeign = draft.skippedForeign,
            skippedSafety = draft.skippedSafety,
            safetyIds = draft.safetyIds,
            warnings = warnings,
            complete = complete,
        )
    }

    private data class TimelineRead(
        val posts: List<XRawPost>,
        val complete: Boolean,
    )

    private data class LookupRead(
        val posts: List<XRawPost>,
        val complete: Boolean,
    )

    private fun readUserTweets(
        request: XCollectRequest,
        userId: String,
        shouldContinue: () -> Boolean,
        onProgress: (String) -> Unit,
        warnings: MutableList<String>,
    ): TimelineRead {
        val posts = mutableListOf<XRawPost>()
        var cursor: String? = null
        var previousCursor: String? = null
        var emptyPages = 0
        var pageNumber = 0
        var stop = TimelineStop.PageCap
        while (pageNumber < MAX_PAGES) {
            if (!shouldContinue()) throw XCollectException("已取消。", cancelled = true)
            pageNumber++
            onProgress("正在读取帖子时间线第 $pageNumber 页")
            val body = try {
                fetch(request.session) { extras ->
                    XEndpoints.url(
                        XEndpoints.USER_TWEETS,
                        userTweetsVariables(userId, cursor),
                        XEndpoints.features + extras,
                        buildJsonObject { put("withArticlePlainText", false) },
                    )
                }
            } catch (error: XCollectException) {
                if (error.cancelled) throw error
                val message = when {
                    error.rateLimited -> "读取帖子时间线时 X 限流了。已拿到的结果会保留，可以稍后再生成一次。"
                    error.httpStatus == 404 -> "读取帖子时间线返回 404，这一版读不到转帖、引用和只贴链接转发的视频，仅保留媒体页结果。"
                    error.invalidatesLogin -> "读取帖子时间线时登录已失效。已拿到的结果会保留。"
                    else -> "读取帖子时间线失败（${error.message.orEmpty().ifBlank { "未知错误" }}），已保留媒体页结果。"
                }
                warnings += message
                return TimelineRead(posts, complete = false)
            }
            val page = XTimeline.page(body, includeNestedReposts = true)
            if (page.posts.isEmpty()) {
                emptyPages++
                if (page.cursor.isNullOrBlank() || emptyPages >= 3) {
                    stop = TimelineStop.TimelineEnded
                    break
                }
            } else {
                emptyPages = 0
                posts += page.posts
            }
            val next = page.cursor
            if (next.isNullOrBlank() || next == previousCursor || next == cursor) {
                stop = TimelineStop.TimelineEnded
                break
            }
            previousCursor = cursor
            cursor = next
        }
        if (stop == TimelineStop.PageCap) {
            warnings += "帖子时间线已到本机读取上限，可能还有更早的链接转发没有读到。"
        }
        return TimelineRead(posts, complete = stop == TimelineStop.TimelineEnded)
    }

    private fun resolveLinkedVideos(
        session: XSession,
        posts: List<XRawPost>,
        limit: Int,
        shouldContinue: () -> Boolean,
        onProgress: (String) -> Unit,
        warnings: MutableList<String>,
    ): LookupRead {
        val cache = mutableMapOf<String, XLinkedTweet?>()
        val out = mutableListOf<XRawPost>()
        var requests = 0
        var foundVideos = 0
        var stopped = false
        var complete = true
        var warnedCap = false
        for (post in posts) {
            if (stopped) {
                out += post
                continue
            }
            if (post.videos.isNotEmpty()) {
                out += post
                foundVideos++
                if (limit > 0 && foundVideos >= limit) stopped = true
                continue
            }
            val postTags = post.hashtags.joinToString(" ") { "#$it" }
            if (XSafety.disallowed(post.caption, postTags)) {
                out += post
                continue
            }
            val target = post.linkStatusIds.firstOrNull { it != post.id }
            if (target == null) {
                out += post
                continue
            }
            if (!cache.containsKey(target)) {
                if (requests >= MAX_LINK_LOOKUPS) {
                    if (!warnedCap) {
                        warnings += "回查链接原帖达到上限 $MAX_LINK_LOOKUPS 条，其余只贴链接的转发没有回查。"
                        warnedCap = true
                    }
                    complete = false
                    stopped = true
                    out += post
                    continue
                }
                if (!shouldContinue()) throw XCollectException("已取消。", cancelled = true)
                if (requests == 0) onProgress("正在回查链接原帖")
                requests++
                var stopLookup = false
                try {
                    val body = fetch(session) { extras ->
                        XEndpoints.url(
                            XEndpoints.TWEET_RESULT_BY_REST_ID,
                            tweetLookupVariables(target),
                            XEndpoints.features + extras,
                        )
                    }
                    cache[target] = XTimeline.linkedTweet(body)
                } catch (error: XCollectException) {
                    if (error.cancelled) throw error
                    when {
                        error.rateLimited -> {
                            warnings += "回查链接原帖时 X 限流了。已得到的结果会保留，可以稍后再生成一次。"
                            complete = false
                            stopLookup = true
                        }
                        error.httpStatus == 404 -> {
                            warnings += "回查链接原帖接口返回 404，这一版读不到只贴链接的转发视频，已保留已得到的结果。"
                            complete = false
                            stopLookup = true
                        }
                        error.httpStatus == 401 -> {
                            warnings += "回查链接原帖时登录已失效。已得到的结果会保留。"
                            complete = false
                            stopLookup = true
                        }
                        error.httpStatus == 403 -> {
                            // Protected or unavailable original: skip just this link.
                            cache[target] = null
                        }
                        error.httpStatus in 500..599 -> {
                            warnings += "回查链接原帖失败（X 返回 ${error.httpStatus}）。已得到的结果会保留。"
                            complete = false
                            stopLookup = true
                        }
                        error.invalidatesLogin -> {
                            warnings += "回查链接原帖时登录已失效。已得到的结果会保留。"
                            complete = false
                            stopLookup = true
                        }
                        else -> {
                            // Deleted, Tombstone, or another per-post API error: skip just this link.
                            cache[target] = null
                        }
                    }
                }
                if (stopLookup) {
                    stopped = true
                    out += post
                    continue
                }
            }
            val linked = cache[target]
            if (linked == null || linked.videos.isEmpty()) {
                out += post
                continue
            }
            val tags = linked.hashtags.joinToString(" ") { "#$it" }
            if (XSafety.disallowed(linked.caption, tags)) {
                out += post
                continue
            }
            // A pure-link forward counts as reposted content for filtering.
            out += post.copy(isRetweet = true, videos = linked.videos)
            foundVideos++
            if (limit > 0 && foundVideos >= limit) stopped = true
        }
        return LookupRead(posts = out, complete = complete)
    }

    private fun mergePosts(primary: List<XRawPost>, extra: List<XRawPost>): List<XRawPost> {
        val byId = LinkedHashMap<String, XRawPost>()
        for (post in primary + extra) {
            if (post.id.isBlank()) continue
            val existing = byId[post.id]
            when {
                existing == null -> byId[post.id] = post
                existing.videos.isEmpty() && post.videos.isNotEmpty() -> {
                    byId[post.id] = post.copy(
                        linkStatusIds = (post.linkStatusIds + existing.linkStatusIds).distinct(),
                    )
                }
                else -> {
                    byId[post.id] = existing.copy(
                        linkStatusIds = (existing.linkStatusIds + post.linkStatusIds).distinct(),
                    )
                }
            }
        }
        return byId.values.toList()
    }

    private fun lookupByHandle(session: XSession, handle: String): XUserProfile {
        val body = fetch(session) { extras ->
            XEndpoints.url(
                XEndpoints.USER_BY_SCREEN_NAME,
                buildJsonObject {
                    put("screen_name", handle)
                    put("withSafetyModeUserFields", true)
                },
                XEndpoints.features + XEndpoints.userFeatures + extras,
            )
        }
        return XTimeline.user(body) ?: throw XCollectException("找不到这个账号。cookie 可能无效，或账号不存在。")
    }

    private fun lookupById(session: XSession, userId: String): XUserProfile {
        val body = fetch(session) { extras ->
            XEndpoints.url(
                XEndpoints.USER_BY_REST_ID,
                buildJsonObject {
                    put("userId", userId)
                    put("withSafetyModeUserFields", true)
                },
                XEndpoints.features + XEndpoints.userFeatures + extras,
            )
        }
        return XTimeline.user(body) ?: throw XCollectException("找不到这个账号。cookie 可能无效，或账号不存在。")
    }

    private fun fetch(session: XSession, urlFor: (Map<String, Boolean>) -> String): JsonObject {
        var extras = emptyMap<String, Boolean>()
        var healed = false
        while (true) {
            val result = transport.get(urlFor(extras), headers(session))
            if (result.code == 429) {
                throw XCollectException(
                    "X 限流了。已拿到的帖子会保存。过一会儿可以再生成一次。",
                    rateLimited = true,
                    httpStatus = 429,
                )
            }
            if (result.code == 401 || result.code == 403 || result.code in 300..399) {
                throw XCollectException(
                    "登录已失效。请再贴一次新的 cookie。",
                    invalidatesLogin = true,
                    httpStatus = result.code,
                )
            }
            if (result.code == 404) {
                throw XCollectException(
                    "X 的时间线接口变了，这一版读不到。可以改用电脑上的 tools/x-catalog。",
                    httpStatus = 404,
                )
            }
            if (result.code !in 200..299) {
                throw XCollectException("X 返回 ${result.code}。", httpStatus = result.code)
            }
            val body = parseBody(result.body)
            val missing = missingFeatures(body)
            if (!healed && missing.isNotEmpty() && body.obj("data") == null) {
                healed = true
                extras = extras + missing.associateWith { true }
                continue
            }
            val codes = errorCodes(body)
            if (body.obj("data") == null && (codes.isNotEmpty() || errorText(body).isNotBlank())) {
                if (88 in codes || 429 in codes) {
                    throw XCollectException(
                        "X 限流了。已拿到的帖子会保存。过一会儿可以再生成一次。",
                        rateLimited = true,
                        httpStatus = result.code,
                    )
                }
                if (codes.any { it == 32 || it == 63 || it == 215 || it == 401 }) {
                    throw XCollectException(
                        "登录已失效。请再贴一次新的 cookie。",
                        invalidatesLogin = true,
                        httpStatus = result.code,
                    )
                }
                throw XCollectException(
                    "X 没有返回时间线。可以稍后重试，或改用电脑上的 tools/x-catalog。",
                    httpStatus = result.code,
                )
            }
            return body
        }
    }

    private fun headers(session: XSession): Map<String, String> = linkedMapOf(
        "authorization" to XEndpoints.BEARER,
        "x-csrf-token" to session.ct0,
        "x-twitter-auth-type" to "OAuth2Session",
        "x-twitter-active-user" to "yes",
        "x-twitter-client-language" to "zh-cn",
        "accept" to "application/json",
        "user-agent" to XEndpoints.USER_AGENT,
        "referer" to "https://x.com/",
        "cookie" to session.cookieHeader(),
    )

    private fun limitPosts(raw: List<XRawPost>, limit: Int): List<XRawPost> {
        if (limit <= 0) return raw
        val kept = mutableListOf<XRawPost>()
        var videos = 0
        for (post in raw) {
            kept += post
            if (post.videos.isNotEmpty()) videos++
            if (videos >= limit) break
        }
        return kept
    }

    private fun mediaVariables(userId: String, cursor: String?): JsonObject = buildJsonObject {
        put("userId", userId)
        put("count", 40)
        put("includePromotedContent", false)
        put("withClientEventToken", false)
        put("withBirdwatchNotes", false)
        put("withVoice", true)
        if (!cursor.isNullOrBlank()) put("cursor", cursor)
    }

    private fun userTweetsVariables(userId: String, cursor: String?): JsonObject = buildJsonObject {
        put("userId", userId)
        put("count", 20)
        put("includePromotedContent", false)
        put("withQuickPromoteEligibilityTweetFields", true)
        put("withVoice", true)
        if (!cursor.isNullOrBlank()) put("cursor", cursor)
    }

    private fun tweetLookupVariables(tweetId: String): JsonObject = buildJsonObject {
        put("tweetId", tweetId)
        put("withCommunity", false)
        put("includePromotedContent", false)
        put("withVoice", false)
    }

    companion object {
        const val MAX_PAGES = 80
        // UserTweets reads up to MAX_PAGES pages of 20 posts, so allow looking up
        // every linked post the timeline can contain while keeping a hard cap.
        internal const val MAX_LINK_LOOKUPS = MAX_PAGES * 20

        private enum class TimelineStop {
            TimelineEnded,
            RequestLimit,
            RateLimited,
            PageCap,
        }
        private val json = Json { ignoreUnknownKeys = true }
        private val missingFeature = Regex("features cannot be null: ([^\"]+)")

        fun normalizeHandle(raw: String): String = XHandles.normalize(raw)

        private fun parseBody(text: String): JsonObject {
            if (text.isBlank()) throw XCollectException("X 返回了空内容。")
            val element = try {
                json.parseToJsonElement(text)
            } catch (_: Exception) {
                throw XCollectException("X 返回的内容无法解析。")
            }
            return element as? JsonObject ?: throw XCollectException("X 返回的内容无法解析。")
        }

        private fun missingFeatures(body: JsonObject): List<String> {
            val match = missingFeature.find(errorText(body)) ?: return emptyList()
            return match.groupValues[1].split(',').map { it.trim() }.filter { it.isNotEmpty() }
        }

        private fun errorCodes(body: JsonObject): List<Int> {
            val errors = body["errors"] as? kotlinx.serialization.json.JsonArray ?: return emptyList()
            return errors.mapNotNull { element ->
                (element as? JsonObject)?.longNumber("code")?.takeIf { it != 0 }
            }
        }

        private fun errorText(body: JsonObject): String {
            val errors = body["errors"] as? kotlinx.serialization.json.JsonArray ?: return ""
            return errors.joinToString(" ") { element ->
                (element as? JsonObject)?.str("message").orEmpty()
            }
        }
    }
}

class AndroidXTransport : XTransport {
    private val maxBody = 4_000_000
    override fun get(url: String, headers: Map<String, String>): XHttpResult {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = false
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                val text = reader.readText()
                if (text.length <= maxBody) text else text.substring(0, maxBody)
            }.orEmpty()
            return XHttpResult(code, body)
        } finally {
            connection.disconnect()
        }
    }
}
