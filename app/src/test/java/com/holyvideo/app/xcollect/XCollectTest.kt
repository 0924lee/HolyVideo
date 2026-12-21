package com.holyvideo.app.xcollect

import com.holyvideo.app.catalog.CatalogJoiner
import com.holyvideo.app.catalog.CatalogParsers
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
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

    @Test
    fun keepForeignVideosReadsUserTweetsAndLooksUpLinkedVideos() {
        val requests = mutableListOf<String>()
        val lookupIds = mutableListOf<String>()
        val transport = XTransport { url, headers ->
            assertFalse(url.contains(session.authToken) || url.contains(session.ct0))
            assertEquals(session.ct0, headers["x-csrf-token"])
            when {
                "UserByScreenName" in url -> XHttpResult(200, text("xcollect/user.json"))
                "UserMedia" in url -> {
                    requests += "UserMedia"
                    val mediaCalls = requests.count { it == "UserMedia" }
                    XHttpResult(
                        200,
                        text(if (mediaCalls == 1) "xcollect/media_page.json" else "xcollect/media_page2.json"),
                    )
                }
                "UserTweets" in url -> {
                    requests += "UserTweets"
                    val decoded = URLDecoder.decode(url, Charsets.UTF_8)
                    assertTrue(decoded.contains("\"userId\":\"111\""))
                    assertTrue(decoded.contains("\"includePromotedContent\":false"))
                    assertTrue(decoded.contains("\"withQuickPromoteEligibilityTweetFields\":true"))
                    assertTrue(decoded.contains("\"withVoice\":true"))
                    assertTrue(decoded.contains("\"withArticlePlainText\":false"))
                    XHttpResult(200, text("xcollect/user_tweets.json"))
                }
                "TweetResultByRestId" in url -> {
                    val decoded = URLDecoder.decode(url, Charsets.UTF_8)
                    val id = Regex(""""tweetId":"(\d+)"""").find(decoded)?.groupValues?.get(1)
                        ?: throw AssertionError("missing tweetId: $decoded")
                    lookupIds += id
                    assertTrue(decoded.contains("\"withCommunity\":false"))
                    assertTrue(decoded.contains("\"includePromotedContent\":false"))
                    assertTrue(decoded.contains("\"withVoice\":false"))
                    val fixture = when (id) {
                        "2120515550933881154" -> "xcollect/linked_tweet.json"
                        "2121244921789284471" -> "xcollect/linked_quoted.json"
                        "2115357184305647978" -> "xcollect/linked_retweet.json"
                        else -> throw AssertionError("unexpected lookup: $id")
                    }
                    XHttpResult(200, text(fixture))
                }
                else -> throw AssertionError("unexpected request: $url")
            }
        }
        val outcome = XCollector(transport) { Instant.parse("2026-11-20T00:00:00Z") }.collect(
            XCollectRequest(handle = "DemoUser", session = session, keepForeignVideos = true),
        )
        assertEquals(
            listOf("2120515550933881154", "2121244921789284471", "2115357184305647978"),
            lookupIds,
        )
        assertEquals(1, requests.count { it == "UserTweets" })
        val root = kotlinx.serialization.json.Json.parseToJsonElement(outcome.json).jsonObject
        val byId = root.arr("posts")!!.associate { element ->
            element.jsonObject.str("id") to element.jsonObject
        }
        val linked = byId.getValue("2123639726049779845")
        assertEquals("https://t.co/abc123", linked.str("caption"))
        assertEquals(
            "https://video.twimg.com/ext_tw_video/2001/pu/vid/1280x720/original.mp4",
            linked.arr("videos")!!.first().jsonObject.str("best_mp4_url"),
        )
        assertEquals(
            "https://video.twimg.com/ext_tw_video/2001/pu/vid/1280x720/original.mp4",
            byId.getValue("2123639726049779847").arr("videos")!!.first().jsonObject.str("best_mp4_url"),
        )
        assertEquals(
            "https://video.twimg.com/ext_tw_video/2002/pu/vid/720x1280/quoted.mp4",
            byId.getValue("2121785467087868193").arr("videos")!!.first().jsonObject.str("best_mp4_url"),
        )
        assertEquals(
            "https://video.twimg.com/ext_tw_video/2003/pu/vid/1280x720/retweeted.mp4",
            byId.getValue("2116415535122628988").arr("videos")!!.first().jsonObject.str("best_mp4_url"),
        )
        assertEquals(
            "https://video.twimg.com/ext_tw_video/101/pu/vid/1280x720/embedded.mp4",
            byId.getValue("1880000000000000101").arr("videos")!!.first().jsonObject.str("best_mp4_url"),
        )
        assertTrue(byId.containsKey("1880000000000000001"))
        assertTrue(byId.containsKey("1880000000000000009"))
        assertFalse(byId.containsKey("2123639726049779848"))
        assertTrue(outcome.safetyIds.contains("2123639726049779848"))
        assertEquals(0, outcome.skippedForeign)
        assertEquals(0, outcome.skippedRetweets)
        assertTrue(outcome.complete)
    }

    @Test
    fun keepForeignVideosOffOnlyRequestsUserMedia() {
        val requests = mutableListOf<String>()
        val transport = XTransport { url, _ ->
            when {
                "UserByScreenName" in url -> XHttpResult(200, text("xcollect/user.json"))
                "UserMedia" in url -> {
                    requests += "UserMedia"
                    val mediaCalls = requests.count { it == "UserMedia" }
                    XHttpResult(
                        200,
                        text(if (mediaCalls == 1) "xcollect/media_page.json" else "xcollect/media_page2.json"),
                    )
                }
                "UserTweets" in url -> {
                    requests += "UserTweets"
                    throw AssertionError("UserTweets should not be requested when disabled")
                }
                "TweetResultByRestId" in url -> {
                    requests += "TweetResultByRestId"
                    throw AssertionError("linked tweet should not be requested when disabled")
                }
                else -> throw AssertionError("unexpected request: $url")
            }
        }
        val outcome = XCollector(transport) { Instant.parse("2026-11-20T00:00:00Z") }.collect(
            XCollectRequest(handle = "DemoUser", session = session, keepForeignVideos = false),
        )
        assertEquals(listOf("UserMedia", "UserMedia"), requests)
        assertTrue(outcome.json.contains("1880000000000000001"))
        assertFalse(outcome.json.contains("1880000000000000009"))
        assertEquals(1, outcome.skippedForeign)
        assertEquals(1, outcome.skippedRetweets)
        assertTrue(outcome.complete)
    }

    @Test
    fun unavailableLinkedTweetsAreSkippedAndLookupContinues() {
        val lookupIds = mutableListOf<String>()
        val transport = XTransport { url, _ ->
            when {
                "UserByScreenName" in url -> XHttpResult(200, text("xcollect/user.json"))
                "UserMedia" in url -> XHttpResult(200, emptyTimeline())
                "UserTweets" in url -> XHttpResult(200, text("xcollect/user_tweets_unavailable.json"))
                "TweetResultByRestId" in url -> {
                    val decoded = URLDecoder.decode(url, Charsets.UTF_8)
                    val id = Regex(""""tweetId":"(\d+)"""").find(decoded)?.groupValues?.get(1)
                        ?: throw AssertionError("missing tweetId: $decoded")
                    lookupIds += id
                    when (id) {
                        "9000000000000000001" -> XHttpResult(200, text("xcollect/linked_tombstone.json"))
                        "9000000000000000002" -> XHttpResult(403, "")
                        "2120515550933881154" -> XHttpResult(200, text("xcollect/linked_tweet.json"))
                        else -> throw AssertionError("unexpected lookup: $id")
                    }
                }
                else -> throw AssertionError("unexpected request: $url")
            }
        }
        val outcome = XCollector(transport) { Instant.parse("2026-11-20T00:00:00Z") }.collect(
            XCollectRequest(handle = "DemoUser", session = session, keepForeignVideos = true),
        )
        assertEquals(
            listOf("9000000000000000001", "9000000000000000002", "2120515550933881154"),
            lookupIds,
        )
        val root = kotlinx.serialization.json.Json.parseToJsonElement(outcome.json).jsonObject
        val byId = root.arr("posts")!!.associate { element ->
            element.jsonObject.str("id") to element.jsonObject
        }
        assertEquals(setOf("2123000000000000001"), byId.keys)
        assertEquals(
            "https://video.twimg.com/ext_tw_video/2001/pu/vid/1280x720/original.mp4",
            byId.getValue("2123000000000000001").arr("videos")!!.first().jsonObject.str("best_mp4_url"),
        )
        assertEquals(2, outcome.skippedNoVideo)
        assertTrue(outcome.complete)
    }

    @Test
    fun linkedLookupRateLimitKeepsPartialResultAndWarns() {
        var lookupCalls = 0
        val transport = XTransport { url, _ ->
            when {
                "UserByScreenName" in url -> XHttpResult(200, text("xcollect/user.json"))
                "UserMedia" in url -> XHttpResult(200, emptyTimeline())
                "UserTweets" in url -> XHttpResult(200, text("xcollect/user_tweets.json"))
                "TweetResultByRestId" in url -> {
                    lookupCalls++
                    val decoded = URLDecoder.decode(url, Charsets.UTF_8)
                    if (decoded.contains("\"tweetId\":\"2120515550933881154\"")) {
                        XHttpResult(200, text("xcollect/linked_tweet.json"))
                    } else {
                        XHttpResult(429, """{"errors":[{"code":88,"message":"Rate limit exceeded."}]}""")
                    }
                }
                else -> throw AssertionError("unexpected request: $url")
            }
        }
        val outcome = XCollector(transport) { Instant.parse("2026-11-20T00:00:00Z") }.collect(
            XCollectRequest(handle = "DemoUser", session = session, keepForeignVideos = true),
        )
        assertEquals(2, lookupCalls)
        val root = kotlinx.serialization.json.Json.parseToJsonElement(outcome.json).jsonObject
        val byId = root.arr("posts")!!.associate { element ->
            element.jsonObject.str("id") to element.jsonObject
        }
        assertTrue(byId.containsKey("2123639726049779845"))
        assertTrue(byId.containsKey("2123639726049779847"))
        assertTrue(byId.containsKey("1880000000000000101"))
        assertFalse(byId.containsKey("2121785467087868193"))
        assertFalse(byId.containsKey("2116415535122628988"))
        assertEquals(
            "https://video.twimg.com/ext_tw_video/2001/pu/vid/1280x720/original.mp4",
            byId.getValue("2123639726049779845").arr("videos")!!.first().jsonObject.str("best_mp4_url"),
        )
        assertTrue(outcome.warnings.any { it.contains("限流") })
        assertFalse(outcome.complete)
        assertTrue(outcome.kept > 0)
    }

    @Test
    fun userTweetsFailureKeepsMediaResultAndWarns() {
        var pages = 0
        var lookupCalls = 0
        val transport = XTransport { url, _ ->
            when {
                "UserByScreenName" in url -> XHttpResult(200, text("xcollect/user.json"))
                "UserMedia" in url -> {
                    pages++
                    XHttpResult(200, text(if (pages == 1) "xcollect/media_page.json" else "xcollect/media_page2.json"))
                }
                "UserTweets" in url -> XHttpResult(404, "")
                "TweetResultByRestId" in url -> {
                    lookupCalls++
                    XHttpResult(500, "")
                }
                else -> throw AssertionError("unexpected request: $url")
            }
        }
        val outcome = XCollector(transport) { Instant.parse("2026-11-20T00:00:00Z") }.collect(
            XCollectRequest(handle = "DemoUser", session = session, keepForeignVideos = true),
        )
        assertEquals(0, lookupCalls)
        assertTrue(outcome.kept > 0)
        assertTrue(outcome.json.contains("1880000000000000001"))
        assertTrue(outcome.json.contains("1880000000000000009"))
        assertTrue(outcome.warnings.any { it.contains("404") && it.contains("帖子时间线") })
        assertFalse(outcome.complete)
    }

    @Test
    fun userTweetsRateLimitKeepsMediaResultAndWarns() {
        var pages = 0
        val transport = XTransport { url, _ ->
            when {
                "UserByScreenName" in url -> XHttpResult(200, text("xcollect/user.json"))
                "UserMedia" in url -> {
                    pages++
                    XHttpResult(200, text(if (pages == 1) "xcollect/media_page.json" else "xcollect/media_page2.json"))
                }
                "UserTweets" in url -> XHttpResult(429, "")
                else -> throw AssertionError("unexpected request: $url")
            }
        }
        val outcome = XCollector(transport) { Instant.parse("2026-11-20T00:00:00Z") }.collect(
            XCollectRequest(handle = "DemoUser", session = session, keepForeignVideos = true),
        )
        assertTrue(outcome.kept > 0)
        assertTrue(outcome.warnings.any { it.contains("限流") })
        assertFalse(outcome.complete)
    }

    @Test
    fun linkedLookupIsCapped() {
        val total = XCollector.MAX_LINK_LOOKUPS + 2
        var lookupCalls = 0
        var userTweetsCalls = 0
        val tweetsJson = manyLinkTweets(total)
        val linkedJson = text("xcollect/linked_tweet.json")
        val transport = XTransport { url, _ ->
            when {
                "UserByScreenName" in url -> XHttpResult(200, text("xcollect/user.json"))
                "UserMedia" in url -> XHttpResult(200, emptyTimeline())
                "UserTweets" in url -> {
                    userTweetsCalls++
                    XHttpResult(200, tweetsJson)
                }
                "TweetResultByRestId" in url -> {
                    lookupCalls++
                    XHttpResult(200, linkedJson)
                }
                else -> throw AssertionError("unexpected request: $url")
            }
        }
        val outcome = XCollector(transport) { Instant.parse("2026-11-20T00:00:00Z") }.collect(
            XCollectRequest(handle = "DemoUser", session = session, keepForeignVideos = true),
        )
        assertEquals(1, userTweetsCalls)
        assertEquals(1600, XCollector.MAX_LINK_LOOKUPS)
        assertEquals(XCollector.MAX_LINK_LOOKUPS, lookupCalls)
        assertEquals(XCollector.MAX_LINK_LOOKUPS, outcome.kept)
        assertTrue(outcome.warnings.any { it.contains("上限") && it.contains("1600") })
        assertFalse(outcome.complete)
    }

    @Test
    fun limitStopsLinkedLookupOnceEnoughVideosAreFound() {
        var lookupCalls = 0
        val linkedJson = text("xcollect/linked_tweet.json")
        val transport = XTransport { url, _ ->
            when {
                "UserByScreenName" in url -> XHttpResult(200, text("xcollect/user.json"))
                "UserMedia" in url -> XHttpResult(200, emptyTimeline())
                "UserTweets" in url -> XHttpResult(200, text("xcollect/user_tweets.json"))
                "TweetResultByRestId" in url -> {
                    lookupCalls++
                    XHttpResult(200, linkedJson)
                }
                else -> throw AssertionError("unexpected request: $url")
            }
        }
        val outcome = XCollector(transport) { Instant.parse("2026-11-20T00:00:00Z") }.collect(
            XCollectRequest(
                handle = "DemoUser",
                session = session,
                keepForeignVideos = true,
                limit = 1,
            ),
        )
        assertEquals(1, lookupCalls)
        assertEquals(1, outcome.kept)
        val root = kotlinx.serialization.json.Json.parseToJsonElement(outcome.json).jsonObject
        val byId = root.arr("posts")!!.associate { element ->
            element.jsonObject.str("id") to element.jsonObject
        }
        assertTrue(byId.containsKey("2123639726049779847"))
        assertFalse(byId.containsKey("2123639726049779845"))
        assertTrue(outcome.complete)
    }

    @Test
    fun includeRetweetsOnlyImportsRepostsQuotesAndLinkForwardsButNotEmbeddedForeignVideos() {
        val (outcome, calls) = matrixCollect(includeRetweets = true, keepForeignVideos = false)
        assertEquals(listOf("UserMedia", "UserTweets", "TweetResultByRestId"), calls)
        val byId = postsById(outcome)
        assertEquals(
            setOf(
                "1880000000000000200",
                "1880000000000000100",
                "2134762268575359192",
                "2134322845324808310",
                "2123639726049779845",
            ),
            byId.keys,
        )
        assertFalse(byId.containsKey("1820685675899072930"))
        assertEquals(
            "https://video.twimg.com/ext_tw_video/501/pu/vid/1280x720/rt.mp4",
            firstVideoUrl(byId.getValue("2134762268575359192")),
        )
        assertEquals(
            "https://video.twimg.com/ext_tw_video/601/pu/vid/1280x720/quote.mp4",
            firstVideoUrl(byId.getValue("2134322845324808310")),
        )
        assertEquals(
            "https://video.twimg.com/ext_tw_video/2001/pu/vid/1280x720/original.mp4",
            firstVideoUrl(byId.getValue("2123639726049779845")),
        )
        assertEquals("https://t.co/abc123", byId.getValue("2123639726049779845").str("caption"))
        assertEquals(
            "https://video.twimg.com/ext_tw_video/200/pu/vid/1280x720/media-own.mp4",
            firstVideoUrl(byId.getValue("1880000000000000200")),
        )
        assertEquals(
            "https://video.twimg.com/ext_tw_video/201/pu/vid/640x360/timeline-own.mp4",
            firstVideoUrl(byId.getValue("1880000000000000100")),
        )
        assertEquals(5, outcome.kept)
        assertEquals(1, outcome.skippedForeign)
        assertEquals(0, outcome.skippedRetweets)
        assertTrue(outcome.complete)
    }

    @Test
    fun keepForeignVideosOnlyImportsAllScenariosIncludingEmbeddedForeignVideo() {
        val (outcome, calls) = matrixCollect(includeRetweets = false, keepForeignVideos = true)
        assertEquals(listOf("UserMedia", "UserTweets", "TweetResultByRestId"), calls)
        val byId = postsById(outcome)
        assertEquals(
            setOf(
                "1880000000000000200",
                "1880000000000000100",
                "2134762268575359192",
                "2134322845324808310",
                "2123639726049779845",
                "1820685675899072930",
            ),
            byId.keys,
        )
        assertEquals(
            "https://video.twimg.com/amplify_video/702/vid/1280x720/embedded.mp4",
            firstVideoUrl(byId.getValue("1820685675899072930")),
        )
        assertEquals(
            "https://video.twimg.com/ext_tw_video/501/pu/vid/1280x720/rt.mp4",
            firstVideoUrl(byId.getValue("2134762268575359192")),
        )
        assertEquals(
            "https://video.twimg.com/ext_tw_video/601/pu/vid/1280x720/quote.mp4",
            firstVideoUrl(byId.getValue("2134322845324808310")),
        )
        assertEquals(
            "https://video.twimg.com/ext_tw_video/2001/pu/vid/1280x720/original.mp4",
            firstVideoUrl(byId.getValue("2123639726049779845")),
        )
        assertEquals(6, outcome.kept)
        assertEquals(0, outcome.skippedForeign)
        assertEquals(0, outcome.skippedRetweets)
        assertTrue(outcome.complete)
    }

    @Test
    fun bothSwitchesOnImportsEverything() {
        val (outcome, calls) = matrixCollect(includeRetweets = true, keepForeignVideos = true)
        assertEquals(listOf("UserMedia", "UserTweets", "TweetResultByRestId"), calls)
        val byId = postsById(outcome)
        assertEquals(
            setOf(
                "1880000000000000200",
                "1880000000000000100",
                "2134762268575359192",
                "2134322845324808310",
                "2123639726049779845",
                "1820685675899072930",
            ),
            byId.keys,
        )
        assertEquals(
            "https://video.twimg.com/amplify_video/702/vid/1280x720/embedded.mp4",
            firstVideoUrl(byId.getValue("1820685675899072930")),
        )
        assertEquals(6, outcome.kept)
        assertEquals(0, outcome.skippedForeign)
        assertEquals(0, outcome.skippedRetweets)
        assertTrue(outcome.complete)
    }

    @Test
    fun bothSwitchesOffReadOnlyMediaAndKeepOnlyOwnOriginalVideo() {
        val (outcome, calls) = matrixCollect(includeRetweets = false, keepForeignVideos = false)
        assertEquals(listOf("UserMedia"), calls)
        val byId = postsById(outcome)
        assertEquals(setOf("1880000000000000200"), byId.keys)
        assertEquals(
            "https://video.twimg.com/ext_tw_video/200/pu/vid/1280x720/media-own.mp4",
            firstVideoUrl(byId.getValue("1880000000000000200")),
        )
        assertEquals(1, outcome.kept)
        assertEquals(0, outcome.skippedForeign)
        assertEquals(0, outcome.skippedRetweets)
        assertTrue(outcome.complete)
    }

    private fun matrixCollect(
        includeRetweets: Boolean,
        keepForeignVideos: Boolean,
    ): Pair<XCollectOutcome, List<String>> {
        val calls = mutableListOf<String>()
        val mediaJson = text("xcollect/media_own.json")
        val tweetsJson = text("xcollect/user_tweets_matrix.json")
        val linkedJson = text("xcollect/linked_tweet.json")
        val transport = XTransport { url, headers ->
            assertFalse(url.contains(session.authToken) || url.contains(session.ct0))
            assertEquals(session.ct0, headers["x-csrf-token"])
            when {
                "UserByScreenName" in url -> XHttpResult(200, text("xcollect/user.json"))
                "UserMedia" in url -> {
                    calls += "UserMedia"
                    XHttpResult(200, mediaJson)
                }
                "UserTweets" in url -> {
                    calls += "UserTweets"
                    val decoded = URLDecoder.decode(url, Charsets.UTF_8)
                    assertTrue(decoded.contains("\"userId\":\"111\""))
                    assertTrue(decoded.contains("\"withQuickPromoteEligibilityTweetFields\":true"))
                    assertTrue(decoded.contains("\"withVoice\":true"))
                    assertTrue(decoded.contains("\"withArticlePlainText\":false"))
                    XHttpResult(200, tweetsJson)
                }
                "TweetResultByRestId" in url -> {
                    calls += "TweetResultByRestId"
                    val decoded = URLDecoder.decode(url, Charsets.UTF_8)
                    assertTrue(decoded.contains("\"tweetId\":\"2120515550933881154\""))
                    XHttpResult(200, linkedJson)
                }
                else -> throw AssertionError("unexpected request: $url")
            }
        }
        val outcome = XCollector(transport) { Instant.parse("2026-11-20T00:00:00Z") }.collect(
            XCollectRequest(
                handle = "DemoUser",
                session = session,
                includeRetweets = includeRetweets,
                keepForeignVideos = keepForeignVideos,
            ),
        )
        return outcome to calls
    }

    private fun postsById(outcome: XCollectOutcome): Map<String, kotlinx.serialization.json.JsonObject> {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(outcome.json).jsonObject
        return root.arr("posts")!!.associate { element ->
            element.jsonObject.str("id") to element.jsonObject
        }
    }

    private fun firstVideoUrl(post: kotlinx.serialization.json.JsonObject): String =
        post.arr("videos")!!.first().jsonObject.str("best_mp4_url")

    @Test
    fun cancellationStopsBeforeLinkedLookup() {
        var allowed = true
        var lookupCalls = 0
        val transport = XTransport { url, _ ->
            when {
                "UserByScreenName" in url -> XHttpResult(200, text("xcollect/user.json"))
                "UserMedia" in url -> XHttpResult(200, emptyTimeline())
                "UserTweets" in url -> {
                    allowed = false
                    XHttpResult(200, text("xcollect/user_tweets.json"))
                }
                "TweetResultByRestId" in url -> {
                    lookupCalls++
                    XHttpResult(200, text("xcollect/linked_tweet.json"))
                }
                else -> throw AssertionError("unexpected request: $url")
            }
        }
        try {
            XCollector(transport) { Instant.parse("2026-11-20T00:00:00Z") }.collect(
                XCollectRequest(handle = "DemoUser", session = session, keepForeignVideos = true),
                shouldContinue = { allowed },
            )
            throw AssertionError("cancellation was ignored")
        } catch (error: XCollectException) {
            assertTrue(error.cancelled)
            assertEquals(0, lookupCalls)
        }
    }

    private fun collect(
        skipReplies: Boolean = false,
        includeRetweets: Boolean = false,
        keepForeignVideos: Boolean = false,
    ): XCollectOutcome {
        var mediaCalls = 0
        var userTweetsCalls = 0
        val transport = XTransport { url, headers ->
            assertFalse(url.contains(session.authToken) || url.contains(session.ct0))
            assertEquals(session.ct0, headers["x-csrf-token"])
            when {
                "UserByScreenName" in url -> XHttpResult(200, text("xcollect/user.json"))
                "UserMedia" in url -> {
                    mediaCalls++
                    XHttpResult(
                        200,
                        text(if (mediaCalls == 1) "xcollect/media_page.json" else "xcollect/media_page2.json"),
                    )
                }
                "UserTweets" in url -> {
                    userTweetsCalls++
                    XHttpResult(200, emptyTimeline())
                }
                "TweetResultByRestId" in url -> throw AssertionError("media fixtures have no linked status ids")
                else -> throw AssertionError("unexpected request: $url")
            }
        }
        val outcome = XCollector(transport) { Instant.parse("2026-11-20T00:00:00Z") }.collect(
            XCollectRequest(
                handle = "DemoUser",
                session = session,
                skipReplies = skipReplies,
                includeRetweets = includeRetweets,
                keepForeignVideos = keepForeignVideos,
            ),
        )
        if (!keepForeignVideos && !includeRetweets) assertEquals(0, userTweetsCalls)
        else assertEquals(1, userTweetsCalls)
        return outcome
    }

    private fun emptyTimeline(): String =
        """{"data":{"user":{"result":{"timeline_v2":{"timeline":{"instructions":[]}}}}}}"""

    private fun manyLinkTweets(count: Int): String {
        val root = buildJsonObject {
            put(
                "data",
                buildJsonObject {
                    put(
                        "user",
                        buildJsonObject {
                            put(
                                "result",
                                buildJsonObject {
                                    put(
                                        "timeline_v2",
                                        buildJsonObject {
                                            put(
                                                "timeline",
                                                buildJsonObject {
                                                    put(
                                                        "instructions",
                                                        buildJsonArray {
                                                            add(
                                                                buildJsonObject {
                                                                    put("type", "TimelineAddEntries")
                                                                    put(
                                                                        "entries",
                                                                        buildJsonArray {
                                                                            repeat(count) { index ->
                                                                                val postId =
                                                                                    (2124000000000000000L + index).toString()
                                                                                val targetId =
                                                                                    (9000000000000000000L + index).toString()
                                                                                add(
                                                                                    buildJsonObject {
                                                                                        put("entryId", "tweet-$postId")
                                                                                        put(
                                                                                            "content",
                                                                                            buildJsonObject {
                                                                                                put(
                                                                                                    "itemContent",
                                                                                                    buildJsonObject {
                                                                                                        put(
                                                                                                            "tweet_results",
                                                                                                            buildJsonObject {
                                                                                                                put(
                                                                                                                    "result",
                                                                                                                    buildJsonObject {
                                                                                                                        put("__typename", "Tweet")
                                                                                                                        put("rest_id", postId)
                                                                                                                        put(
                                                                                                                            "legacy",
                                                                                                                            buildJsonObject {
                                                                                                                                put("id_str", postId)
                                                                                                                                put("full_text", "https://t.co/x$index")
                                                                                                                                put("created_at", "Mon Dec 01 00:00:00 +0000 2025")
                                                                                                                                put(
                                                                                                                                    "entities",
                                                                                                                                    buildJsonObject {
                                                                                                                                        put(
                                                                                                                                            "urls",
                                                                                                                                            buildJsonArray {
                                                                                                                                                add(
                                                                                                                                                    buildJsonObject {
                                                                                                                                                        put("url", "https://t.co/x$index")
                                                                                                                                                        put("expanded_url", "https://x.com/other/status/$targetId/video/1")
                                                                                                                                                    },
                                                                                                                                                )
                                                                                                                                            },
                                                                                                                                        )
                                                                                                                                    },
                                                                                                                                )
                                                                                                                            },
                                                                                                                        )
                                                                                                                    },
                                                                                                                )
                                                                                                            },
                                                                                                        )
                                                                                                    },
                                                                                                )
                                                                                            },
                                                                                        )
                                                                                    },
                                                                                )
                                                                            }
                                                                        },
                                                                    )
                                                                },
                                                            )
                                                        },
                                                    )
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
        }
        return root.toString()
    }

    private fun text(path: String): String = javaClass.classLoader!!.getResource(path)!!.readText()
}

private fun kotlinx.serialization.json.JsonObject.obj(key: String) = this[key] as? kotlinx.serialization.json.JsonObject

private fun kotlinx.serialization.json.JsonObject.arr(key: String) = this[key] as? kotlinx.serialization.json.JsonArray

private fun kotlinx.serialization.json.JsonObject.str(key: String): String =
    this[key]?.jsonPrimitive?.content ?: ""
