package com.holyvideo.app.plugin

import com.holyvideo.app.cms.CmsClearKey
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class PluginPlayDecryptTest {
    @Test
    fun parsesHongguoMp4CencShape() {
        val keyHex = "00112233445566778899aabbccddeeff"
        val kidHex = "ffeeddccbbaa99887766554433221100"
        val json = """
            {"id":"book","ep":1,"title":"第1集","duration":60,
             "video_url":"https://cdn.example/a.mp4",
             "streams":{"main":"https://cdn.example/a.mp4"},
             "decrypt":{"kind":"mp4-cenc","key":"$keyHex","encoding":"hex","kid":"$kidHex"}}
        """.trimIndent()
        val play = PluginPlayInfo.parse(json)
        assertEquals("https://cdn.example/a.mp4", play.url)
        val decrypt = play.decrypt
        assertNotNull(decrypt)
        assertTrue(decrypt!!.isMp4Cenc)
        assertArrayEquals(CmsClearKey.hexDecode(keyHex), decrypt.key)
        assertArrayEquals(CmsClearKey.hexDecode(kidHex), decrypt.kid)
    }

    @Test
    fun acceptsDecryptWithoutKid() {
        val keyHex = "0123456789abcdef0123456789abcdef"
        val json = """{"video_url":"https://cdn.example/b.mp4","decrypt":{"kind":"mp4-cenc","key":"$keyHex","encoding":"hex"}}"""
        val decrypt = PluginPlayInfo.parse(json).decrypt
        assertNotNull(decrypt)
        assertNull(decrypt!!.kid)
        assertEquals(16, decrypt.key.size)
    }

    @Test
    fun ignoresUnknownDecryptKinds() {
        val json = """{"video_url":"https://cdn.example/c.mp4","decrypt":{"kind":"bytes","steps":[]}}"""
        assertNull(PluginPlayInfo.parse(json).decrypt)
    }

    @Test
    fun whitelistsPlayHeaders() {
        val json = """
            {"video_url":"https://cdn.example/d.mp4",
             "headers":{"Referer":"https://hongguoduanju.com/",
                        "User-Agent":"HolyVideoTest/1.0",
                        "Origin":"https://hongguoduanju.com",
                        "Cookie":"drop=1",
                        "Authorization":"secret"}}
        """.trimIndent()
        val headers = PluginPlayInfo.parse(json).headers
        assertEquals("https://hongguoduanju.com/", headers["Referer"])
        assertEquals("HolyVideoTest/1.0", headers["User-Agent"])
        assertEquals("https://hongguoduanju.com", headers["Origin"])
        assertNull(headers["Cookie"])
        assertNull(headers["Authorization"])
    }

    @Test
    fun clearKeyLicenseUsesRequestKids() {
        val key = CmsClearKey.hexDecode("00112233445566778899aabbccddeeff")!!
        val kid = CmsClearKey.hexDecode("ffeeddccbbaa99887766554433221100")!!
        val kidB64 = CmsClearKey.b64Url(kid)
        val request = """{"kids":["$kidB64"],"type":"temporary"}""".toByteArray()
        val kids = CmsClearKey.kidsFromRequest(request, fallback = null)
        assertEquals(1, kids.size)
        assertArrayEquals(kid, kids.single())
        val license = Json.parseToJsonElement(CmsClearKey.licenseBytes(key, kids).toString(Charsets.UTF_8)).jsonObject
        assertEquals("temporary", license.getValue("type").jsonPrimitive.content)
        val entry = license.getValue("keys").jsonArray.single().jsonObject
        assertEquals("oct", entry.getValue("kty").jsonPrimitive.content)
        assertEquals(CmsClearKey.b64Url(key), entry.getValue("k").jsonPrimitive.content)
        assertEquals(CmsClearKey.b64Url(kid), entry.getValue("kid").jsonPrimitive.content)
    }

    @Test
    fun clearKeyFallsBackToPluginKid() {
        val key = ByteArray(16) { it.toByte() }
        val kid = ByteArray(16) { (15 - it).toByte() }
        val kids = CmsClearKey.kidsFromRequest("{}".toByteArray(), fallback = kid)
        assertArrayEquals(kid, kids.single())
        val license = CmsClearKey.licenseBytes(key, kids).toString(Charsets.UTF_8)
        assertTrue(license.contains(CmsClearKey.b64Url(key)))
        assertTrue(license.contains(CmsClearKey.b64Url(kid)))
    }

    @Test
    fun exoPlaybackWiresLocalCencProxy() {
        val source = java.io.File("src/main/java/com/holyvideo/app/cms/CmsExoPlayback.kt").readText()
        assertTrue(source.contains("CmsCencDataSourceFactory"))
        assertFalse(source.contains("CmsClearKey.sessionManager"))
        assertFalse(source.contains("setDrmSessionManagerProvider"))
    }
}
