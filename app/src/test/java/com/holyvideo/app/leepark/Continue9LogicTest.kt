package com.holyvideo.app.leepark

import com.hentaipark.hentai_park.ComicSpread
import com.hentaipark.hentai_park.VideoMotion
import com.hentaipark.hentai_park.activeFilterCount
import com.hentaipark.hentai_park.albumDay
import com.hentaipark.hentai_park.comicSpreads
import com.hentaipark.hentai_park.dependentFilters
import com.hentaipark.hentai_park.isCloudflareChallengeResource
import com.hentaipark.hentai_park.isLoginCaptchaResource
import com.hentaipark.hentai_park.parseFilterBound
import com.hentaipark.hentai_park.pastedAccountFields
import com.hentaipark.hentai_park.restoredVideoLine
import com.hentaipark.hentai_park.videoTime
import com.hentaipark.hentai_park.verificationHost
import com.holyvideo.app.leepark.miuix3.DateRangePickerState
import com.holyvideo.app.leepark.miuix3.DisplayMode
import com.holyvideo.app.leepark.miuix3.SelectableDates
import com.holyvideo.app.leepark.miuix3.SnackbarDuration
import com.holyvideo.app.leepark.miuix3.SnackbarHostState
import com.holyvideo.app.leepark.miuix3.SnackbarResult
import com.holyvideo.app.leepark.miuix3.darkColorScheme
import com.holyvideo.app.leepark.miuix3.lightColorScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.park_ffi.VideoLine
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Continue9LogicTest {
    @Test
    fun verificationHostsAndChallengeResources() {
        assertEquals("example.com", verificationHost("https://example.com/path?q=1"))
        assertEquals("example.com", verificationHost("HTTPS://Example.COM/"))
        assertEquals("example.com", verificationHost("https://example.com:443/"))
        assertNull(verificationHost("http://example.com/"))
        assertNull(verificationHost("https://example.com:8443/"))
        assertNull(verificationHost("https://user:pass@example.com/"))
        assertNull(verificationHost("not a url"))

        assertTrue(isCloudflareChallengeResource("https://challenges.cloudflare.com/turnstile/v0/api.js"))
        assertFalse(isCloudflareChallengeResource("http://challenges.cloudflare.com/turnstile/v0/api.js"))
        assertFalse(isCloudflareChallengeResource("https://challenges.cloudflare.com.evil.test/x"))
        assertFalse(isCloudflareChallengeResource("https://challenges.cloudflare.com:8443/x"))
        assertFalse(isCloudflareChallengeResource("https://user@challenges.cloudflare.com/x"))

        assertTrue(isLoginCaptchaResource("https://challenges.cloudflare.com/turnstile"))
        assertTrue(isLoginCaptchaResource("https://www.google.com/recaptcha/api.js"))
        assertTrue(isLoginCaptchaResource("https://hcaptcha.com/1/api.js"))
        assertTrue(isLoginCaptchaResource("https://newassets.hcaptcha.com/captcha/v1/x.js"))
        assertTrue(isLoginCaptchaResource("https://recaptcha.net/recaptcha/api.js"))
        assertTrue(isLoginCaptchaResource("https://www.gstatic.com/recaptcha/api2/reload"))
        assertFalse(isLoginCaptchaResource("http://hcaptcha.com/1/api.js"))
        assertFalse(isLoginCaptchaResource("https://evil-hcaptcha.com/1/api.js"))
        assertFalse(isLoginCaptchaResource("https://example.com/hcaptcha.com"))
    }

    @Test
    fun videoMotionConstantsAndHelpers() {
        assertEquals(140L, VideoMotion.FAST)
        assertEquals(180L, VideoMotion.QUICK)
        assertEquals(240L, VideoMotion.STANDARD)
        assertEquals(224L, VideoMotion.ICON_FAST)
        assertEquals(112L, VideoMotion.ICON_HALF)
        assertNotNull(VideoMotion.EASE_OUT)
        assertNotNull(VideoMotion.EASE_IN)
        assertEquals("00:00", videoTime(0))
        assertEquals("01:05", videoTime(65_000))
        assertEquals("1:01:01", videoTime(3_661_000))
        assertEquals("00:00", videoTime(-500))

        val lines = listOf(
            VideoLine("线路一", false),
            VideoLine("线路二", true),
            VideoLine("线路三", false),
        )
        assertEquals(1, restoredVideoLine(lines, null, 0))
        assertEquals(2, restoredVideoLine(lines, VideoLine("线路三", true), 0))
        assertEquals(1, restoredVideoLine(lines, VideoLine("不存在", true), 2))
        assertEquals(1, restoredVideoLine(lines, VideoLine("不存在", true), 1))
        assertEquals(-1, restoredVideoLine(emptyList(), VideoLine("x", true), 0))
    }

    @Test
    fun comicSpreadsMatchDirectionAndSplitRules() {
        assertEquals(
            listOf(ComicSpread(0, 0), ComicSpread(1, 2), ComicSpread(3, 3)),
            comicSpreads(listOf(0.7, 0.7, 0.7, 1.5), dual = true, cover = true, split = false, rtl = false),
        )
        assertEquals(
            listOf(ComicSpread(0, 1), ComicSpread(2, 2)),
            comicSpreads(listOf(0.7, 0.7, 1.5), dual = true, cover = false, split = false, rtl = false),
        )
        assertEquals(
            listOf(ComicSpread(0, 0), ComicSpread(1, 1, -1), ComicSpread(1, 1, 1)),
            comicSpreads(listOf(0.7, 1.5), dual = false, cover = false, split = true, rtl = false),
        )
        assertEquals(
            listOf(ComicSpread(0, 0), ComicSpread(1, 1, 1), ComicSpread(1, 1, -1)),
            comicSpreads(listOf(0.7, 1.5), dual = false, cover = false, split = true, rtl = true),
        )
    }

    @Test
    fun discoveryFiltersAndAccountPaste() {
        val options = listOf(
            JSONObject().put("key", "a").put("default", "1"),
            JSONObject().put("key", "b").put("dependsOn", JSONArray().put("a")),
            JSONObject().put("key", "c").put("dependsOn", JSONArray().put("b")),
            JSONObject().put("key", "d").put("dependsOn", JSONArray().put("x")),
        )
        assertEquals(setOf("a", "b", "c"), dependentFilters(options, setOf("a")))
        assertEquals(setOf("c", "b"), dependentFilters(options, setOf("b")))

        val selection = JSONObject()
            .put("options", JSONObject().put("a", "2").put("b", JSONObject.NULL))
            .put("common", JSONObject().put("min", JSONObject().put("duration", 10)))
            .put("start", "2024-01-01")
            .put("end", "2024-02-01")
        // a 从默认 1 改为 2；common 有 1 个非空分组；日期 +1
        assertEquals(3, activeFilterCount(options, selection))
        assertEquals(0, activeFilterCount(options, JSONObject().put("options", JSONObject().put("a", "1"))))

        assertEquals(10.5, parseFilterBound("duration", "10.5")!!.toDouble(), 0.0)
        assertNull(parseFilterBound("duration", "-1"))
        assertEquals(5L, parseFilterBound("score", "5"))
        assertEquals(9007199254740991L, parseFilterBound("score", "9007199254740991"))
        assertNull(parseFilterBound("score", "9007199254740992"))
        assertNull(parseFilterBound("views", "-1"))
        assertNull(parseFilterBound("views", "abc"))

        assertEquals(
            mapOf("user" to "alice", "pass" to "secret"),
            pastedAccountFields("""{"user":"alice","pass":"secret","extra":"x"}""", listOf("user", "pass"), "account"),
        )
        assertEquals(
            mapOf("sid" to "abc"),
            pastedAccountFields("""[{"name":"sid","value":"abc"},{"name":"other","value":"x"}]""", listOf("sid"), "cookies"),
        )
        assertEquals(
            mapOf("token" to "raw-token"),
            pastedAccountFields("raw-token", listOf("token"), "session"),
        )
        assertEquals(
            mapOf("user" to "bob", "pass" to "pw=1"),
            pastedAccountFields("user: bob\npass: pw=1", listOf("user", "pass"), "account"),
        )
    }

    @Test
    fun albumDayAndDateRangeState() {
        val expected = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(2024, Calendar.FEBRUARY, 3)
        }.timeInMillis
        assertEquals(expected, albumDay("2024-02-03"))
        assertEquals(expected, albumDay("2024-02-03T12:34:56+08:00"))
        assertNull(albumDay(""))
        assertTrue(runCatching { albumDay("bad-date") }.isFailure)

        val state = DateRangePickerState(
            initialSelectedStartDateMillis = expected,
            initialSelectedEndDateMillis = null,
            yearRange = 1970..2100,
            initialDisplayMode = DisplayMode.Picker,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis in 0L..4_102_444_800_000L
            },
        )
        assertEquals("2024-02-03", state.startText)
        state.updateStart("bad")
        assertNull(state.selectedStartDateMillis)
        state.updateStart("2024-02-03")
        assertEquals(expected, state.selectedStartDateMillis)
        val feb1 = java.time.LocalDate.of(2024, 2, 1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        state.updateEnd("2024-02-01")
        assertEquals(feb1, state.selectedEndDateMillis)
        assertEquals(feb1, state.selectedStartDateMillis)
        state.updateStart("2024-02-03")
        state.updateEnd("2024-03-01")
        assertTrue(state.selectedEndDateMillis!! > state.selectedStartDateMillis!!)
        state.updateEnd("bad")
        assertNull(state.selectedEndDateMillis)
    }

    @Test
    fun shimColorsAndSnackbarState() = runBlocking {
        val light = lightColorScheme()
        val dark = darkColorScheme()
        assertFalse(light.primary == dark.primary)
        assertFalse(light.background == dark.background)
        assertEquals(androidx.compose.ui.graphics.Color.White, light.surfaceContainerLowest)

        val state = SnackbarHostState()
        var result: SnackbarResult? = null
        val job = launch(Dispatchers.Default) {
            result = state.showSnackbar("msg", actionLabel = "撤销", duration = SnackbarDuration.Short)
        }
        Thread.sleep(100)
        assertNotNull(state.currentSnackbarData)
        state.currentSnackbarData?.performAction()
        job.join()
        assertEquals(SnackbarResult.ActionPerformed, result)
        assertNull(state.currentSnackbarData)
    }
}
