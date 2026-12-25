package com.holyvideo.app.player

import com.holyvideo.app.business.HostBusinessNative
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBusinessPlayerStrategyComparisonTest {
    @Test
    fun startupBytesAndHoleMatchLegacy() {
        assertTrue("native unavailable: ${HostBusinessNative.lastError}", HostBusinessNative.isAvailable())
        val fallbacksBefore = HostBusinessNative.shapeFallbackCount()
        val rates = listOf(-1, 0, 1, 128_000, 768_000, 1_500_000, 10_000_000, 40_000_000, Int.MAX_VALUE)
        listOf(true, false).forEach { ahead ->
            rates.forEach { rate ->
                assertEquals(
                    "bytes($rate,$ahead)",
                    NeighborStartup.bytesLegacy(rate, ahead),
                    NeighborStartup.bytes(rate, ahead),
                )
            }
        }
        val pairs = listOf(0L to 0L, -10L to 100L, 100L to 500L, 500L to 500L, 900L to 500L, -5L to -5L)
        pairs.forEach { (cached, wanted) ->
            assertEquals(
                "hole($cached,$wanted)",
                NeighborStartup.holeLegacy(cached, wanted),
                NeighborStartup.hole(cached, wanted),
            )
        }
        assertEquals("unexpected shape fallback", fallbacksBefore, HostBusinessNative.shapeFallbackCount())
    }

    @Test
    fun httpNeighborOrderingMatchesLegacy() {
        val prefetch = HttpNeighborPrefetch({}, {})
        val cases = listOf(
            emptyList(),
            listOf(
                NeighborTarget("https://a", 1000, true),
                NeighborTarget("https://b", 1000, false),
                NeighborTarget("https://a", 2000, true),
                NeighborTarget("holyvideo-tg://1", 0, true),
                NeighborTarget("http://c", 0, true),
                NeighborTarget("https://b", 2000, false),
            ),
            listOf(
                NeighborTarget("https://a", 1000, false),
                NeighborTarget("https://a", 2000, true),
                NeighborTarget("http://b", 3000, false),
            ),
        )
        cases.forEach { targets ->
            assertEquals(prefetch.httpOnlyLegacy(targets), prefetch.httpOnly(targets))
        }
    }

    @Test
    fun preloadPlanMatchesLegacyComputation() {
        val targets = listOf(
            NeighborTarget("https://a", 1_000_000, true),
            NeighborTarget("holyvideo-tg://1", 0, true),
            NeighborTarget("https://b", 2_000_000, false),
            NeighborTarget("https://a", 9_000_000, true),
            NeighborTarget("http://c", 0, true),
        )
        val headers = linkedMapOf(
            "User-Agent" to "Custom/1",
            "Referer" to "https://ref.example/",
            "allowCrossProtocolRedirects" to "true",
            "user-agent" to "lower",
            "X-Extra" to "1",
        )
        val native = NeighborPreloader.nativePreloadPlan(targets, headers)
        assertEquals(
            listOf("https://a", "http://c", "https://b"),
            native!!.ordered.map { it.url },
        )
        assertEquals(
            listOf(
                NeighborStartup.bytesLegacy(1_000_000, true),
                NeighborStartup.bytesLegacy(0, true),
                NeighborStartup.bytesLegacy(2_000_000, false),
            ),
            native.ordered.map { it.length },
        )
        assertEquals("Custom/1", native.agent)
        assertEquals(
            linkedMapOf("Referer" to "https://ref.example/", "X-Extra" to "1"),
            native.requestHeaders,
        )
        val defaults = NeighborPreloader.nativePreloadPlan(
            listOf(NeighborTarget("https://a", 1, true)),
            mapOf("User-Agent" to "OnlyHeader", "X" to "1"),
        )!!
        assertEquals("OnlyHeader", defaults.agent)
        assertEquals(mapOf("X" to "1"), defaults.requestHeaders)
        val fallbackAgent = NeighborPreloader.nativePreloadPlan(
            listOf(NeighborTarget("https://a", 1, true)),
            mapOf("user-agent" to "lower"),
        )!!
        assertEquals(MediaHeaders.USER_AGENT, fallbackAgent.agent)
    }
}
