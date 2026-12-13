package com.holyvideo.app.plugin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginSoftChallengeTest {
    @Test
    fun kankanyaFirewallPageIsRecognised() {
        val html = """
            <!DOCTYPE html><html><head><title>人机验证</title></head>
            <body><h1>防火墙正在检查您的访问</h1><p id="bt-info">正在进行人机识别，请稍等……</p></body></html>
        """.trimIndent()
        assertTrue(PluginSoftChallenge.present(html))
    }

    @Test
    fun ordinaryListingIsNotASoftChallenge() {
        val html = """
            <!DOCTYPE html><html><head><title>看看鸭 - 首页</title></head>
            <body><a class="module-poster-item" href="/v/abc.html">影片</a></body></html>
        """.trimIndent()
        assertFalse(PluginSoftChallenge.present(html))
    }
}
