package com.holyvideo.app.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class PluginBodyB64Test {
    @Test
    fun bodyB64PreferredOverBodyAndSentRaw() {
        var seen: ByteArray? = null
        val raw = byteArrayOf(0, 1, 2, 255.toByte(), 10)
        val host = PluginHost(
            PluginFacts("com.example.source", "1.0.0", listOf("https://example.com"), emptyList(), emptyList()),
            MemoryPluginStorage(),
            PluginWire { request ->
                seen = request.body
                PluginHttpResponse(true, 200, request.url, emptyMap(), "ok".toByteArray())
            },
        )
        val b64 = Base64.getEncoder().encodeToString(raw)
        val payload = "{" +
            "\"url\":\"https://example.com/a\"," +
            "\"method\":\"POST\"," +
            "\"body\":\"ignored\"," +
            "\"bodyB64\":\"" + b64 + "\"" +
            "}"
        val body = host.dispatch("fetch", payload)
        assertTrue(body.contains("ok"))
        assertEquals(raw.toList(), seen!!.toList())
    }

    @Test
    fun invalidBodyB64FailsClearly() {
        val host = PluginHost(
            PluginFacts("com.example.source", "1.0.0", listOf("https://example.com"), emptyList(), emptyList()),
            MemoryPluginStorage(),
            PluginWire { PluginHttpResponse(true, 200, it.url, emptyMap(), ByteArray(0)) },
        )
        val payload = "{" +
            "\"url\":\"https://example.com/a\"," +
            "\"method\":\"POST\"," +
            "\"bodyB64\":\"!!!\"" +
            "}"
        val body = host.dispatch("fetch", payload)
        assertTrue(body.contains("bodyB64") || body.contains("Base64") || body.contains("userFacing"))
    }
}
