package com.holyvideo.app.plugin

import com.holyvideo.app.cms.CmsMp4Cenc
import java.net.URI
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Optional live probe against hongguo. Enable with HOLYVIDEO_LIVE_HONGGUO=1. */
class HongguoLiveCencProbeTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun playbackReturnsMp4CencAndMediaDecrypts() {
        assumeTrue("set HOLYVIDEO_LIVE_HONGGUO=1 to run", System.getenv("HOLYVIDEO_LIVE_HONGGUO") == "1")
        val pack = java.io.File("src/test/resources/plaza-samples/com.hghubx.hongguo.json").readText()
        val document = PluginPackageParser.parse(pack)
        val wire = RustlsPluginWire()
        val host = PluginHost(
            PluginFacts(
                document.id,
                document.version,
                document.origins.ifEmpty { listOf("https://hongguoduanju.com") },
                document.mediaOrigins,
                document.publishOrigins,
            ),
            MemoryPluginStorage(),
            wire,
        )
        val runtime = QuickJsRuntime(host)
        try {
            runtime.install(document.code, 15_000)
            val home = try {
                (runtime.call("home", """{"page":1,"size":1}""", 20_000) as PluginCall.Value).json
            } catch (error: Exception) {
                assumeTrue("hongguo home unavailable: " + error.message, false)
                return
            }
            val id = firstId(home)
            assertNotNull("home had no id: " + home.take(300), id)
            val detail = (runtime.call("detail", """{"id":$id}""", 20_000) as PluginCall.Value).json
            val ep = firstEp(detail)
            val playJson = (runtime.call("playback", """{"id":$id,"ep":$ep}""", 25_000) as PluginCall.Value).json
            val play = PluginPlayInfo.parse(playJson)
            assertTrue(play.url.startsWith("http"))
            val decrypt = play.decrypt
            assertNotNull("expected mp4-cenc decrypt, got " + playJson.take(500), decrypt)
            assertTrue(decrypt!!.isMp4Cenc)
            val bytes = fetchPrefix(play.url, play.headers, 1024 * 1024)
            val layout = CmsMp4Cenc.inspect(bytes, null)
            assertTrue("expected mp4 layout, got $layout", layout !is CmsMp4Cenc.Layout.NotMp4)
            if (bytes.size > 64 * 1024 && indexOf(bytes, "encv") >= 0) {
                val keySet = CmsMp4Cenc.KeySet(decrypt.key, decrypt.kid)
                when (layout) {
                    is CmsMp4Cenc.Layout.MoovComplete -> {
                        if (layout.end <= bytes.size) {
                            val moov = bytes.copyOfRange(layout.start.toInt(), layout.end.toInt())
                            val idx = CmsMp4Cenc.indexOf(bytes.copyOfRange(0, layout.end.toInt()), keySet)
                            idx.decryptWindow(layout.start, moov)
                            assertTrue("encv should be rewritten", indexOf(moov, "encv") < 0)
                        }
                    }
                    else -> assertTrue(decrypt.key.size == 16)
                }
            }
        } finally {
            runtime.close()
        }
    }

    private fun firstId(raw: String): String? {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val items = (root["items"] as? JsonArray) ?: ((root["data"] as? JsonObject)?.get("items") as? JsonArray) ?: return null
        val first = items.firstOrNull() as? JsonObject ?: return null
        return (first["id"] as? JsonPrimitive)?.contentOrNull
    }

    private fun firstEp(raw: String): String {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return "1"
        val episodes = (root["episodes"] as? JsonArray) ?: ((root["data"] as? JsonObject)?.get("episodes") as? JsonArray)
        val first = episodes?.firstOrNull() as? JsonObject
        return (first?.get("ep_num") as? JsonPrimitive)?.contentOrNull
            ?: (first?.get("ep") as? JsonPrimitive)?.contentOrNull
            ?: "1"
    }

    private fun fetchPrefix(url: String, headers: Map<String, String>, max: Int): ByteArray {
        val conn = (URI(url).toURL().openConnection() as java.net.HttpURLConnection)
        conn.connectTimeout = 12_000
        conn.readTimeout = 20_000
        conn.setRequestProperty("User-Agent", headers["User-Agent"] ?: "Mozilla/5.0")
        headers["Referer"]?.let { conn.setRequestProperty("Referer", it) }
        headers["Origin"]?.let { conn.setRequestProperty("Origin", it) }
        conn.setRequestProperty("Range", "bytes=0-" + (max - 1))
        conn.connect()
        return conn.inputStream.use { it.readBytes() }
    }

    private fun indexOf(data: ByteArray, fourCc: String): Int {
        val tag = fourCc.toByteArray(Charsets.US_ASCII)
        for (i in 0..data.size - 4) {
            if (data[i] == tag[0] && data[i + 1] == tag[1] && data[i + 2] == tag[2] && data[i + 3] == tag[3]) return i
        }
        return -1
    }
}
