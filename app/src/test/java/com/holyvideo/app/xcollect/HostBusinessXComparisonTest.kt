package com.holyvideo.app.xcollect

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.catalog.SourceVariant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBusinessXComparisonTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun timelineUserPageAndLinkedTweetMatchKotlinLegacyOnFixtures() {
        assertTrue("native unavailable: ${HostBusinessNative.lastError}", HostBusinessNative.isAvailable())
        val files = listOf(
            "xcollect/user.json",
            "xcollect/media_page.json",
            "xcollect/media_page2.json",
            "xcollect/user_tweets.json",
            "xcollect/user_tweets_matrix.json",
            "xcollect/user_tweets_unavailable.json",
            "xcollect/linked_tweet.json",
            "xcollect/linked_quoted.json",
            "xcollect/linked_retweet.json",
            "xcollect/linked_tombstone.json",
        )
        for (path in files) {
            val root = json.parseToJsonElement(text(path))
            if (root is JsonObject) {
                assertEquals("user $path", XTimeline.userLegacy(root), XTimeline.user(root))
                assertEquals("linked $path", XTimeline.linkedTweetLegacy(root), XTimeline.linkedTweet(root))
            }
            assertEquals("page $path", XTimeline.pageLegacy(root, false), XTimeline.page(root, false))
            assertEquals("page nested $path", XTimeline.pageLegacy(root, true), XTimeline.page(root, true))
        }
        val edge = listOf(
            "{}",
            "[]",
            "null",
            "{\"data\":{\"user\":{\"result\":{\"__typename\":\"UserUnavailable\"}}}}",
            "{\"data\":{\"user\":{\"result\":{\"__typename\":\"User\",\"rest_id\":\"1\",\"core\":{\"screen_name\":\"@Demo\"},\"privacy\":{\"protected\":true},\"legacy\":{}}}}}",
            "{\"data\":{\"tweetResult\":{\"result\":{\"__typename\":\"TweetTombstone\"}}}}",
            "{\"data\":{\"tweetResult\":{\"result\":{\"__typename\":\"TweetWithVisibilityResults\",\"tweet\":{\"rest_id\":\"9\",\"legacy\":{\"full_text\":\"x\"}}}}}}",
            "{\"entryId\":\"cursor-bottom-1\",\"content\":{\"value\":\"cur\"}}",
            "{\"entryId\":\"tweet-5\",\"content\":{\"itemContent\":{\"tweet_results\":{\"result\":{\"__typename\":\"Tweet\",\"rest_id\":\"5\",\"legacy\":{\"full_text\":\"hello\",\"created_at\":\"Mon Dec 01 00:00:00 +0000 2025\"}}}}}}",
            "{\"quoted_status_result\":{\"result\":{\"__typename\":\"Tweet\",\"rest_id\":\"6\",\"legacy\":{\"full_text\":\"quoted\"}}}}",
        )
        for (raw in edge) {
            val root = json.parseToJsonElement(raw)
            if (root is JsonObject) {
                assertEquals("edge user $raw", XTimeline.userLegacy(root), XTimeline.user(root))
                assertEquals("edge linked $raw", XTimeline.linkedTweetLegacy(root), XTimeline.linkedTweet(root))
            }
            assertEquals("edge page $raw", XTimeline.pageLegacy(root, false), XTimeline.page(root, false))
            assertEquals("edge nested $raw", XTimeline.pageLegacy(root, true), XTimeline.page(root, true))
        }
    }

    @Test
    fun handlesNormalizeAndUserIdMatchAndRejectIdentically() {
        val valid = listOf(
            "vodimtenigranku",
            "@vodimtenigranku",
            "  @vodimtenigranku  ",
            "https://x.com/vodimtenigranku",
            "https://x.com/vodimtenigranku/",
            "https://www.x.com/vodimtenigranku?s=21&t=abc#top",
            "http://twitter.com/vodimtenigranku",
            "https://www.twitter.com/vodimtenigranku/",
            "https://mobile.twitter.com/vodimtenigranku/",
            "https://mobile.x.com/vodimtenigranku",
            "x.com/vodimtenigranku",
            "HTTPS://X.com/VodimTenigranku",
            "www.x.com/AbC_123",
            "44196397",
            "https://x.com/44196397",
            "123456789012345",
        )
        for (raw in valid) {
            assertEquals(raw, XHandles.normalizeLegacy(raw), XHandles.normalize(raw))
        }
        val invalid = listOf(
            "",
            "   ",
            "1234567890123456",
            "@",
            "@@demo",
            "not a name",
            "this_name_is_too_long",
            "https://x.com/home",
            "https://x.com/search?q=abc",
            "https://twitter.com/explore/",
            "https://x.com/vodimtenigranku/status/123456",
            "https://x.com/i/status/123456",
            "https://twitter.com/vodimtenigranku/media",
            "https://x.com.evil.com/vodimtenigranku",
            "https://notx.com/vodimtenigranku",
            "https://twitter.com.attacker.net/vodimtenigranku",
            "https://x.com@evil.com/vodimtenigranku",
            "https://evil.example/x.com/vodimtenigranku",
            "https://user:secret@x.com/vodimtenigranku",
            "https://x.com:8443/vodimtenigranku",
            "https://x.com/this_name_is_too_long",
            "https://x.com:443/demo",
            "https://x.com:80/demo",
            "https://x.com/@demo",
            "https://x.com/%64emo",
            "https://x.com/demo/",
            "https://x.com//demo",
            "x.com/demo/status/1",
            "ftp://x.com/demo",
            "https://x.com/中文",
            "https://x.com/demo\n",
            "https://x.com/demo extra",
            "https://x.com",
            "https://x.com?x=1",
        )
        for (raw in invalid) {
            assertEquals("normalize $raw", rejection { XHandles.normalizeLegacy(raw) }, rejection { XHandles.normalize(raw) })
        }
        val ids = listOf("", "  ", "123", "123456789012345678", "44196397a", "https://x.com/i/user/44196397", "١٢٣")
        for (raw in ids) {
            assertEquals("userId $raw", rejection { XHandles.userIdLegacy(raw) }, rejection { XHandles.userId(raw) })
        }
    }

    @Test
    fun safetyDisallowedMatchesKotlinLegacy() {
        val cases = listOf(
            "loli dance" to "",
            "幼女" to "",
            "20岁 色情" to "",
            "lolita nude" to "",
            "今天带孩子去博物馆" to "",
            "8 years old science fair" to "",
            "21岁 色情" to "",
            "wearing lolita fashion" to "",
            "LOLI DANCE" to "",
            "lolita" to "nude",
            "a loli" to "",
            "lolicon" to "",
            "xchildpornx" to "",
            "child  porn" to "",
            "child\nporn" to "",
            "nude 20 yo" to "",
            "porn 18yo" to "",
            "porn 19 years old" to "",
            "porn under 21" to "",
            "porn under21" to "",
            "porn 未成年" to "",
            "porn 20y.o." to "",
            "porn 20y/o" to "",
            "porn 20 year old" to "x",
            "porn 20 years old" to "x",
            "porn 20 yrs" to "x",
            "porn 20yrs5" to "x",
            "porn 120岁" to "",
            "porn 20岁" to "",
            "porn 20 岁" to "",
            "porn 20\t岁" to "",
            "xxx" to "",
            "axxx" to "",
            "xxx_" to "",
            "(xxx)" to "",
            "r-18 porn" to "",
            "r18 porn" to "",
            "sex porn" to "",
            "sexual porn" to "",
            "sexy porn" to "",
            "sex1 porn" to "",
            "pornography" to "",
            "nudes" to "",
            "onlyfans nude" to "",
            " erotica " to "",
            "裸" to "",
            "色情" to "",
            "性爱" to "",
            "做爱" to "",
            "" to "",
            "   " to "   ",
            "safe text" to "#tag",
        )
        for ((first, second) in cases) {
            assertEquals("${first}|${second}", XSafety.disallowedLegacy(first, second), XSafety.disallowed(first, second))
        }
    }

    @Test
    fun catalogWriterJsonAndMarkdownAreByteIdentical() {
        val pages = listOf("xcollect/media_page.json", "xcollect/media_page2.json", "xcollect/user_tweets.json", "xcollect/user_tweets_matrix.json")
            .flatMap { path ->
                val root = json.parseToJsonElement(text(path))
                XTimeline.pageLegacy(root, includeNestedReposts = true).posts
            }
        val synthetic = listOf(
            rawPost(
                id = "2001",
                caption = "  hello   world | pipe\ttab  ",
                created = "2026-02-01T12:00:00Z",
                sensitive = true,
                hashtags = listOf("tag1", "tag2"),
                videos = listOf(rawVideo("video", "k1", 15000, 1080, 1920, "https://pbs.twimg.com/a.jpg", "https://video.twimg.com/a.mp4")),
            ),
            rawPost(
                id = "2002",
                caption = "second",
                created = "2026-02-01 20:00:00+08:00",
                videos = listOf(rawVideo("video", "", 0, 0, 0, "http://pbs.twimg.com/b.jpg", "https://video.twimg.com/b.mp4")),
            ),
            rawPost(
                id = "2003",
                caption = "twitter date",
                created = "Mon Dec 01 00:00:00 +0000 2025",
                videos = listOf(rawVideo("animated_gif", "k3", 2000, 480, 480, "", "https://video.twimg.com/c.mp4")),
            ),
            rawPost(
                id = "2004",
                caption = "local date",
                created = "2025-06-01 08:09:10",
                videos = listOf(rawVideo("video", "k4", 1000, 720, 1280, "//preview", "https://video.twimg.com/d.mp4")),
            ),
            rawPost(
                id = "2005",
                caption = "snowflake date",
                created = "not a date",
                videos = listOf(rawVideo("video", "k5", 1000, 0, 0, "https://p/q.jpg", "https://video.twimg.com/e.mp4")),
            ),
            rawPost(
                id = "bad-id",
                caption = "epoch date",
                created = "",
                videos = listOf(rawVideo("video", "k6", 0, 0, 0, "", "https://video.twimg.com/f.mp4")),
            ),
            rawPost(
                id = "2006",
                caption = "quote \" backslash \\ newline\nend " + "x".repeat(90),
                created = "2026-02-01T12:00:00.123+09:00",
                hashtags = listOf("a", "a"),
                videos = listOf(rawVideo("video", "k7", 3723000, 720, 720, "https://p/q.jpg", "https://video.twimg.com/g.mp4")),
            ),
            rawPost(
                id = "2007",
                caption = "only foreign video",
                created = "2026-02-01T00:00:00Z",
                videos = listOf(
                    rawVideo(
                        "video", "k8", 1000, 720, 1280, "https://p/x.jpg", "https://video.twimg.com/x.mp4",
                        sourceUserId = "999",
                    ),
                ),
            ),
            rawPost(
                id = "2008",
                caption = "reply should skip",
                created = "2026-02-01T00:00:00Z",
                isReply = true,
                videos = listOf(rawVideo("video", "k9", 1000, 720, 1280, "https://p/x.jpg", "https://video.twimg.com/y.mp4")),
            ),
            rawPost(
                id = "2009",
                caption = "retweet",
                created = "2026-02-01T00:00:00Z",
                isRetweet = true,
                videos = listOf(rawVideo("video", "k10", 1000, 720, 1280, "https://p/x.jpg", "https://video.twimg.com/z.mp4")),
            ),
            rawPost(
                id = "2010",
                caption = "loli dance",
                created = "2026-02-01T00:00:00Z",
                videos = listOf(rawVideo("video", "k11", 1000, 720, 1280, "https://p/x.jpg", "https://video.twimg.com/z.mp4")),
            ),
            rawPost(
                id = "2011",
                caption = "control \u0001 and emoji 😀",
                created = "2026-02-01T00:00:00Z",
                videos = listOf(rawVideo("video", "k12", 1000, 720, 1280, "https://p/x.jpg", "https://video.twimg.com/z.mp4")),
            ),
        )
        val all = synthetic + pages
        val collected = listOf(
            Instant.parse("2026-11-20T00:00:00Z"),
            Instant.parse("2026-11-20T08:00:00.123Z"),
        )
        for (at in collected) {
            for (includeRetweets in listOf(false, true)) {
                for (skipReplies in listOf(false, true)) {
                    for (keepForeign in listOf(false, true)) {
                        for (splitAfter in listOf(2, 400)) {
                            val expected = XCatalogWriter.buildLegacy(
                                all, "DemoUser", "111", at, includeRetweets, skipReplies, keepForeign, splitAfter,
                            )
                            val actual = XCatalogWriter.build(
                                all, "DemoUser", "111", at, includeRetweets, skipReplies, keepForeign, splitAfter,
                            )
                            val label = "at=$at inc=$includeRetweets skip=$skipReplies foreign=$keepForeign split=$splitAfter"
                            assertEquals(label + " json", expected.json, actual.json)
                            assertEquals(label + " markdown", expected.markdown, actual.markdown)
                            assertEquals(label + " draft", expected, actual)
                        }
                    }
                }
            }
        }
    }

    private fun rawPost(
        id: String,
        caption: String,
        created: String,
        videos: List<XRawVideo>,
        isRetweet: Boolean = false,
        isReply: Boolean = false,
        sensitive: Boolean = false,
        hashtags: List<String> = emptyList(),
    ): XRawPost = XRawPost(
        id = id,
        caption = caption,
        createdAt = created,
        isRetweet = isRetweet,
        isReply = isReply,
        possiblySensitive = sensitive,
        hashtags = hashtags,
        videos = videos,
    )

    private fun rawVideo(
        mediaType: String,
        mediaKey: String,
        durationMs: Long,
        width: Int,
        height: Int,
        preview: String,
        bestUrl: String,
        sourceUserId: String = "111",
    ): XRawVideo = XRawVideo(
        mediaType = mediaType,
        mediaKey = mediaKey,
        durationMs = durationMs,
        width = width,
        height = height,
        preview = preview,
        sourceUserId = sourceUserId,
        variants = listOf(
            SourceVariant(url = bestUrl, width = width, height = height, bitRate = 1200000, contentType = "video/mp4", label = ""),
            SourceVariant(url = bestUrl.replace(".mp4", "-low.mp4"), width = 640, height = 360, bitRate = 400000, contentType = "video/mp4", label = "low"),
            SourceVariant(url = bestUrl.replace(".mp4", "-audio.m4a"), width = 0, height = 0, bitRate = 128000, contentType = "audio/mp4", label = ""),
        ),
    )

    private fun rejection(block: () -> Any?): String? {
        return try {
            block()
            null
        } catch (error: Throwable) {
            error.javaClass.name + ":" + error.message
        }
    }

    private fun text(path: String): String = javaClass.classLoader!!.getResource(path)!!.readText()
}
