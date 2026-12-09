package com.holyvideo.app.plugin

import com.holyvideo.app.cms.CmsClearKey
import com.holyvideo.app.cms.CmsHeaderPolicy
import com.holyvideo.app.cms.CmsPlayDecrypt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** HTTPS play URL plus optional stream headers and declarative decrypt from PlayInfo. */
data class PluginPlayResult(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val decrypt: CmsPlayDecrypt? = null,
)

object PluginPlayInfo {
    fun parse(text: String): PluginPlayResult {
        val root = objectOf(text)
        val data = (root["data"] as? JsonObject) ?: root
        val streams = data["streams"] as? JsonObject
        val main = scalar(streams?.get("main")).ifBlank { scalar(data["video_url"]) }.ifBlank { scalar(data["url"]) }
        val hevc = scalar(streams?.get("hevc")).ifBlank { scalar(data["video_url_hevc"]) }
        val url = main.ifBlank { hevc }
        return PluginPlayResult(
            url = url,
            headers = headers(data["headers"] as? JsonObject),
            decrypt = decrypt(data["decrypt"]),
        )
    }

    fun decrypt(raw: JsonElement?): CmsPlayDecrypt? {
        val items = when (raw) {
            is JsonObject -> listOf(raw)
            is JsonArray -> raw.mapNotNull { it as? JsonObject }.take(8)
            else -> return null
        }
        for (obj in items) {
            val kind = scalar(obj["kind"])
            if (!kind.equals(CmsPlayDecrypt.KIND_MP4_CENC, ignoreCase = true)) continue
            val encoding = scalar(obj["encoding"]).ifBlank { "hex" }
            val key = decodeBytes(scalar(obj["key"]), encoding) ?: continue
            if (key.size != 16) continue
            val kidRaw = scalar(obj["kid"])
            val kid = when {
                kidRaw.isBlank() -> null
                else -> decodeBytes(kidRaw, encoding) ?: decodeBytes(kidRaw, "hex")
            }?.takeIf { it.size == 16 }
            return CmsPlayDecrypt(kind = CmsPlayDecrypt.KIND_MP4_CENC, key = key, kid = kid)
        }
        return null
    }

    fun headers(obj: JsonObject?): Map<String, String> {
        if (obj == null || obj.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        fun put(name: String) {
            val value = scalar(obj[name]).ifBlank {
                obj.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.let { scalar(it.value) }.orEmpty()
            }.trim()
            if (value.isBlank()) return
            if (name.equals("Referer", true) || name.equals("Origin", true)) {
                if (CmsHeaderPolicy.forbidden(value)) return
                if (!value.startsWith("https://") && !value.startsWith("http://")) return
            }
            if (name.equals("User-Agent", true)) {
                if (value.length > 256 || value.any { it < ' ' || it > '~' }) return
            }
            out[name] = value
        }
        put("Referer")
        put("User-Agent")
        put("Origin")
        return out
    }

    private fun decodeBytes(raw: String, encoding: String): ByteArray? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        return when (encoding.trim().lowercase()) {
            "", "hex" -> CmsClearKey.hexDecode(text)
            "base64", "b64" -> try {
                java.util.Base64.getDecoder().decode(text)
            } catch (_: Exception) {
                CmsClearKey.b64UrlDecode(text)
            }
            "base64url", "b64url" -> CmsClearKey.b64UrlDecode(text)
            "utf8", "ascii" -> text.toByteArray(Charsets.UTF_8).takeIf { it.size == 16 }
            else -> CmsClearKey.hexDecode(text) ?: try {
                java.util.Base64.getDecoder().decode(text)
            } catch (_: Exception) {
                CmsClearKey.b64UrlDecode(text)
            }
        }
    }

    private fun objectOf(text: String): JsonObject {
        if (text.isBlank()) return JsonObject(emptyMap())
        return try {
            val element = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
                .parseToJsonElement(text)
            element as? JsonObject ?: JsonObject(emptyMap())
        } catch (_: Exception) {
            JsonObject(emptyMap())
        }
    }

    private fun scalar(value: JsonElement?): String = when (value) {
        is JsonPrimitive -> value.contentOrNull?.trim().orEmpty()
        else -> ""
    }
}
