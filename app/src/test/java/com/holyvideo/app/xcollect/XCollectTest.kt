package com.holyvideo.app.xcollect

import com.holyvideo.app.catalog.CatalogJoiner
import com.holyvideo.app.catalog.CatalogParsers
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class XCollectTest {
    private val session = XSession("token-value", "ct0-value")

    @Test
    fun safetyDropsExploitativeTextAndKeepsOrdinaryMentions() {
        assertTrue(XSafety.disallowed("loli dance"))
        assertTrue(XSafety.disallowed("幼女"))
        assertTrue(XSafety.disallowed("20岁 色情"))
        assertTrue(XSafety.disallowed("lolita nude"))
        assertFalse(XSafety.disallowed("今天带孩子去博物馆"))
        assertFalse(XSafety.disallowed("8 years old science fair"))
        assertFalse(XSafety.disallowed("21岁 色情"))
        assertFalse(XSafety.disallowed("wearing lolita fashion"))
    }

    @Test
    fun sessionRedactsValuesAndRejectsBrokenCookies() {
        assertFalse(session.redact("see token-value and ct0-value").contains("token-value"))
        assertFalse(session.redact("see token-value and ct0-value").contains("ct0-value"))
        try {
            XSession("bad\ntoken", "ct0-value").validate()
            throw AssertionError("unsafe cookie was accepted")
        } catch (error: XCollectException) {
            assertFalse(error.message.orEmpty().contains("bad"))
        }
    }

    @Test
    fun fixtureBecomesImportableCatalog() {
        val outcome = collect()
        assertEquals("DemoUser", outcome.account)
        assertTrue(outcome.complete)
        assertFalse(outcome.json.contains("token-value"))
        assertFalse(outcome.json.contains("ct0-value"))
        assertFalse(outcome.json.contains("loli dance"))
        assertFalse(outcome.summary().contains("loli dance"))
        assertTrue(outcome.safetyIds.contains("1880000000000000004"))
        val root = kotlinx.serialization.json.Json.parseToJsonElement(outcome.json).jsonObject
        val meta = root.obj("meta")!!
        assertEquals("DemoUser", meta.str("account"))
        assertEquals(outcome.kept, meta.str("post_count").toInt())
        val posts = root.arr("posts")!!
        val byId = posts.associate { element ->
            val post = element.jsonObject
            post.str("id") to post
        }
        assertFalse(byId.containsKey("1880000000000000002"))
        assertFalse(byId.containsKey("1880000000000000003"))
        assertFalse(byId.containsKey("1880000000000000009"))
        assertTrue(byId.containsKey("1880000000000000005"))
        assertTrue(byId.containsKey("1880000000000000011"))
        val river = byId.getValue("1880000000000000001")
        assertFalse(river.containsKey("best_mp4_url"))
        val video = river.arr("videos")!!.first().jsonObject
        assertEquals(
            "https://video.twimg.com/ext_tw_video/1/pu/vid/1920x1080/high.mp4",
            video.str("best_mp4_url"),
        )
        assertEquals("0:15", video.str("duration"))
        assertEquals("2026-02-01 12:00:00", river.str("created_at_shanghai"))
        val urls = video.arr("variants")!!.map { it.jsonObject.str("url") }
        assertEquals(
            listOf(
                "https://video.twimg.com/ext_tw_video/1/pu/vid/1920x1080/high.mp4",
                "https://video.twimg.com/ext_tw_video/1/pu/vid/1280x720/mid.mp4",
                "https://video.twimg.com/ext_tw_video/1/pu/vid/640x360/low.mp4",
            ),
            urls,
        )
        assertEquals("1080p", video.arr("variants")!!.first().jsonObject.str("label"))
        assertFalse(urls.any { it.contains(".m3u8") || it.contains("/aud/") })
        val single = byId.getValue("1880000000000000007").arr("videos")!!.first().jsonObject
        assertEquals(1, single.arr("variants")!!.size)
        assertEquals(single.str("best_mp4_url"), single.arr("variants")!!.first().jsonObject.str("url"))
        assertTrue(byId.getValue("1880000000000000006").arr("videos")!!.first().jsonObject.str("best_mp4_url").endsWith(".m3u8"))
        assertTrue(outcome.markdown.contains("| 账号 | 发帖时间（上海时区） | 时长 | 帖子 |"))
        assertTrue(outcome.markdown.contains("https://x.com/DemoUser/status/1880000000000000005"))
        val parsed = CatalogParsers.parseJson("DemoUser.json", outcome.json)
        val clips = CatalogJoiner.build(parsed.posts).clips
        assertTrue(clips.isNotEmpty())
        assertTrue(clips.all { it.playable })
        val stored = clips.first { it.postId == "1880000000000000001" }
        assertEquals("https://video.twimg.com/ext_tw_video/1/pu/vid/1920x1080/high.mp4", stored.mp4Url)
        assertEquals(3, stored.variants.size)
        assertEquals("DemoUser", parsed.suggestedName)
    }

    @Test
    fun foreignVideosStayFilteredByDefaultAndAreKeptWhenEnabled() {
        val defaults = collect()
        assertFalse(defaults.json.contains("1880000000000000009"))
        assertFalse(defaults.json.contains("1880000000000000002"))
        assertEquals(1, defaults.skippedForeign)
        assertEquals(1, defaults.skippedRetweets)

        val retweetsOnly = collect(includeRetweets = true)
        assertTrue(retweetsOnly.json.contains("1880000000000000002"))
        assertFalse(retweetsOnly.json.contains("1880000000000000009"))
        assertEquals(1, retweetsOnly.skippedForeign)

        val kept = collect(keepForeignVideos = true)
        val root = kotlinx.serialization.json.Json.parseToJsonElement(kept.json).jsonObject
        val byId = root.arr("posts")!!.associate { element ->
            element.jsonObject.str("id") to element.jsonObject
        }
        assertTrue(byId.containsKey("1880000000000000002"))
        assertTrue(byId.containsKey("1880000000000000009"))
        assertEquals(0, kept.skippedForeign)
        assertEquals(0, kept.skippedRetweets)
        val embedded = byId.getValue("1880000000000000009").arr("videos")!!.first().jsonObject
        assertEquals(
            "https://video.twimg.com/ext_tw_video/9/pu/vid/640x360/foreign.mp4",
            embedded.str("best_mp4_url"),
        )
        val retweet = byId.getValue("1880000000000000002").arr("videos")!!.first().jsonObject
        assertEquals(
            "https://video.twimg.com/ext_tw_video/2/pu/vid/640x360/rt.mp4",
            retweet.str("best_mp4_url"),
        )
        assertTrue(kept.summary().contains("非原创 0"))
        assertTrue(kept.summary().contains("跳过转帖 0"))
    }

    @Test
    fun flagsAndRateLimitKeepPartialCatalog() {
        val replies = collect(skipReplies = true)
        assertFalse(replies.json.contains("1880000000000000008"))
        val retweets = collect(includeRetweets = true)
        assertTrue(retweets.json.contains("1880000000000000002"))
        var mediaCalls = 0
        val transport = XTransport { url, headers ->
            assertFalse(url.contains("token-value") || url.contains("ct0-value"))
            assertTrue(headers["cookie"]?.startsWith("auth_token=") == true)
            when {
                "UserByScreenName" in url -> XHttpResult(200, text("xcollect/user.json"))
                else -> {
                    mediaCalls++
                    if (mediaCalls == 1) XHttpResult(200, text("xcollect/media_page.json")) else XHttpResult(429, "")
                }
            }
        }
        val outcome = XCollector(transport) { Instant.parse("2026-11-20T00:00:00Z") }.collect(
            XCollectRequest("DemoUser", session = session),
        )
        assertTrue(outcome.kept > 0)
        assertTrue(outcome.summary().contains("限流"))
        assertFalse(outcome.summary().contains("token-value"))
    }

    @Test
    fun missingFeatureIsRetriedOnce() {
        var calls = 0
        val transport = XTransport { url, _ ->
            if ("UserByScreenName" in url) {
                calls++
                if (calls == 1) {
                    XHttpResult(200, """{"errors":[{"message":"The following features cannot be null: some_feature","code":336}]}""")
                } else {
                    assertTrue(url.contains("some_feature"))
                    XHttpResult(200, text("xcollect/user.json"))
                }
            } else {
                XHttpResult(200, """{"data":{"user":{"result":{"timeline_v2":{"timeline":{"instructions":[]}}}}}}""")
            }
        }
        val outcome = XCollector(transport).collect(XCollectRequest("@DemoUser", session = session))
        assertEquals(0, outcome.kept)
        assertEquals(2, calls)
    }

    @Test
    fun loginFailureDoesNotEchoTheCookie() {
        val transport = XTransport { _, _ -> XHttpResult(401, "token-value") }
        try {
            XCollector(transport).collect(XCollectRequest("DemoUser", session = session))
            throw AssertionError("login failure was ignored")
        } catch (error: XCollectException) {
            assertFalse(error.message.orEmpty().contains("token-value"))
            assertTrue(error.message.orEmpty().contains("登录"))
            assertTrue(error.invalidatesLogin)
        }
    }

    @Test
    fun rateLimitAfterTheFirstPageIsNotACompleteRefresh() {
        var mediaCalls = 0
        val transport = XTransport { url, _ ->
            when {
                "UserByScreenName" in url -> XHttpResult(200, text("xcollect/user.json"))
                else -> {
                    mediaCalls++
                    if (mediaCalls == 1) XHttpResult(200, text("xcollect/media_page.json"))
                    else XHttpResult(429, """{"errors":[{"code":88,"message":"Rate limit exceeded."}]}""")
                }
            }
        }
        val outcome = XCollector(transport) { Instant.parse("2026-11-20T00:00:00Z") }.collect(
            XCollectRequest(handle = "DemoUser", session = session),
        )
        assertFalse(outcome.complete)
        assertTrue(outcome.kept > 0)
        assertTrue(outcome.warnings.any { it.contains("限流") })
    }

    private fun collect(
        skipReplies: Boolean = false,
        includeRetweets: Boolean = false,
        keepForeignVideos: Boolean = false,
    ): XCollectOutcome {
        var mediaCalls = 0
        val transport = XTransport { url, headers ->
            assertFalse(url.contains(session.authToken) || url.contains(session.ct0))
            assertEquals(session.ct0, headers["x-csrf-token"])
            when {
                "UserByScreenName" in url -> XHttpResult(200, text("xcollect/user.json"))
                else -> {
                    mediaCalls++
                    XHttpResult(
                        200,
                        text(if (mediaCalls == 1) "xcollect/media_page.json" else "xcollect/media_page2.json"),
                    )
                }
            }
        }
        return XCollector(transport) { Instant.parse("2026-11-20T00:00:00Z") }.collect(
            XCollectRequest(
                handle = "DemoUser",
                session = session,
                skipReplies = skipReplies,
                includeRetweets = includeRetweets,
                keepForeignVideos = keepForeignVideos,
            ),
        )
    }

    private fun text(path: String): String = javaClass.classLoader!!.getResource(path)!!.readText()
}

private fun kotlinx.serialization.json.JsonObject.obj(key: String) = this[key] as? kotlinx.serialization.json.JsonObject

private fun kotlinx.serialization.json.JsonObject.arr(key: String) = this[key] as? kotlinx.serialization.json.JsonArray

private fun kotlinx.serialization.json.JsonObject.str(key: String): String =
    this[key]?.jsonPrimitive?.content ?: ""
