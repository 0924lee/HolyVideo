package com.holyvideo.app.plugin

import com.holyvideo.app.cms.CmsClearKey
import com.holyvideo.app.cms.CmsHeaderPolicy
import com.holyvideo.app.cms.CmsPlayDecrypt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** One plugin-declared playback rung. */
data class PluginPlayQuality(
    val id: String,
    val label: String,
    val url: String,
    val isDefault: Boolean = false,
    val isAuto: Boolean = false,
)

/** HTTPS play URL plus optional stream headers and declarative decrypt from PlayInfo. */
data class PluginPlayResult(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val decrypt: CmsPlayDecrypt? = null,
    val qualities: List<PluginPlayQuality> = emptyList(),
    /**
     * HEVC / alternate address (`streams.hevc`, `video_url_hevc`, or the inline
     * `playlistHevc`). Kept as a spare like HGhubX's video_url_hevc; it never
     * replaces [url] when the plugin gave a main address.
     */
    val hevcUrl: String = "",
)

object PluginPlayInfo {
    fun parse(text: String, sourceId: String = ""): PluginPlayResult {
        val root = objectOf(text)
        val data = (root["data"] as? JsonObject) ?: root
        val streams = data["streams"] as? JsonObject
        var main = scalar(streams?.get("main")).ifBlank { scalar(data["video_url"]) }.ifBlank { scalar(data["url"]) }
        val hevc = scalar(streams?.get("hevc")).ifBlank { scalar(data["video_url_hevc"]) }
        val qualities = qualities(data["qualities"] as? JsonArray)
        if (main.isBlank()) {
            main = pickQualityUrl(qualities)
        }
        val headers = headers(data["headers"] as? JsonObject)
        val decrypt = decrypt(data["decrypt"])
        val baseHint = scalar(data["playlistBaseUrl"]).ifBlank { main }.ifBlank { hevc }
            .takeIf { it.startsWith("https://") }
        val children = inlineChildren(data["inlinePlaylists"] as? JsonObject)
        val playlist = scalar(data["playlist"])
        val playlistHevc = scalar(data["playlistHevc"])
        val owner = sourceId.ifBlank { "play" }
        val registered = linkedMapOf<String, String>()
        fun host(text: String): String? {
            if (text.isBlank()) return null
            registered[text]?.let { return it }
            // A blank or non-HTTPS base is allowed (HGhubX register_inline_playlist).
            val inlineUrl = runCatching {
                PluginInlinePlaylists.register(owner, text, baseHint, children)
            }.getOrNull() ?: return null
            registered[text] = inlineUrl
            return inlineUrl
        }
        // Main slot: `playlist` (inline master) replaces video_url, like HGhubX.
        // HEVC slot: `playlistHevc` only fills the spare address; the multi-bitrate
        // video_url stays the default.
        var url = host(playlist) ?: main
        var hevcUrl = host(playlistHevc) ?: hevc
        if (url.isBlank()) url = hevcUrl
        if (url.isBlank() && qualities.isNotEmpty()) {
            url = pickQualityUrl(qualities)
        }
        if (hevcUrl == url) hevcUrl = ""
        return PluginPlayResult(
            url = url,
            headers = headers,
            decrypt = decrypt,
            qualities = qualities,
            hevcUrl = hevcUrl,
        )
    }

    fun qualities(array: JsonArray?): List<PluginPlayQuality> {
        if (array == null || array.isEmpty()) return emptyList()
        val out = ArrayList<PluginPlayQuality>(minOf(array.size, 16))
        for (element in array) {
            if (out.size >= 16) break
            val obj = element as? JsonObject ?: continue
            val id = scalar(obj["id"]).ifBlank { scalar(obj["key"]) }.ifBlank { scalar(obj["name"]) }
            val label = scalar(obj["label"]).ifBlank { scalar(obj["name"]) }.ifBlank { id }.ifBlank { "画质" }
            val url = scalar(obj["url"]).ifBlank { scalar(obj["video_url"]) }.ifBlank {
                val streams = obj["streams"] as? JsonObject
                scalar(streams?.get("main")).ifBlank { scalar(streams?.get("hevc")) }
            }
            val isDefault = flag(obj["default"]) || flag(obj["isDefault"])
            val isAuto = flag(obj["auto"]) || flag(obj["isAuto"]) ||
                label.equals("auto", true) || id.equals("auto", true)
            val playlist = scalar(obj["playlist"])
            val finalUrl = when {
                url.startsWith("https://") -> url
                playlist.isNotBlank() -> ""
                else -> url
            }
            if (id.isBlank() && finalUrl.isBlank() && playlist.isBlank()) continue
            out += PluginPlayQuality(
                id = id.ifBlank { "q" + out.size },
                label = label,
                url = finalUrl,
                isDefault = isDefault,
                isAuto = isAuto,
            )
        }
        return out
    }

    fun pickQualityUrl(qualities: List<PluginPlayQuality>): String {
        if (qualities.isEmpty()) return ""
        qualities.firstOrNull { it.isDefault && it.url.startsWith("https://") }?.url?.let { return it }
        qualities.firstOrNull { it.isAuto && it.url.startsWith("https://") }?.url?.let { return it }
        qualities.firstOrNull { it.url.startsWith("https://") }?.url?.let { return it }
        return qualities.firstOrNull { it.url.isNotBlank() }?.url.orEmpty()
    }

    private fun inlineChildren(obj: JsonObject?): Map<String, String> {
        if (obj == null || obj.isEmpty()) return emptyMap()
        val out = linkedMapOf<String, String>()
        obj.forEach { (key, value) ->
            if (out.size >= PluginInlinePlaylists.MAX_CHILDREN) return@forEach
            val text = (value as? JsonPrimitive)?.contentOrNull ?: return@forEach
            out[key] = text
        }
        return out
    }

    private fun flag(value: JsonElement?): Boolean = when (value) {
        is JsonPrimitive -> value.booleanOrNull == true || value.contentOrNull.equals("true", true) || value.contentOrNull == "1"
        else -> false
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
