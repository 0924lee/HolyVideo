package com.holyvideo.app.cms

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.ExoMediaDrm
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.MediaDrmCallback
import androidx.media3.exoplayer.drm.MediaDrmCallbackException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Stream-scoped decrypt declared by a plaza plugin's PlayInfo.
 * [KIND_MP4_CENC] is consumed by CmsCencDataSource (local in-place decrypt). ClearKey helpers remain for key encoding tests.
 */
data class CmsPlayDecrypt(
    val kind: String,
    val key: ByteArray,
    val kid: ByteArray? = null,
) {
    val isMp4Cenc: Boolean get() = kind.equals(KIND_MP4_CENC, ignoreCase = true)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CmsPlayDecrypt) return false
        return kind == other.kind && key.contentEquals(other.key) &&
            ((kid == null && other.kid == null) || (kid != null && other.kid != null && kid.contentEquals(other.kid)))
    }

    override fun hashCode(): Int {
        var result = kind.hashCode()
        result = 31 * result + key.contentHashCode()
        result = 31 * result + (kid?.contentHashCode() ?: 0)
        return result
    }

    companion object {
        const val KIND_MP4_CENC = "mp4-cenc"
    }
}

/** Short-lived Referer / UA / Origin for one play URL, same idea as ParkPlayback.extraHeaders. */
object CmsPlayHeaders {
    private val extra = ConcurrentHashMap<String, Map<String, String>>()

    fun remember(url: String, headers: Map<String, String>) {
        if (url.isBlank()) return
        if (headers.isEmpty()) {
            extra.remove(url)
            return
        }
        extra[url] = headers
        if (extra.size > 64) extra.keys.firstOrNull()?.let { extra.remove(it) }
    }

    fun extra(url: String): Map<String, String> = extra[url].orEmpty()
}

/**
 * Builds a ClearKey license for Media3 from the plugin's raw AES key.
 * Kids are taken from the MediaDrm request when present; otherwise the plugin kid or zeros.
 */
@OptIn(UnstableApi::class)
object CmsClearKey {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun licenseBytes(key: ByteArray, kids: List<ByteArray>): ByteArray {
        require(key.size == 16) { "ClearKey AES key must be 16 bytes" }
        val effective = if (kids.isEmpty()) listOf(ByteArray(16)) else kids
        val keys = JsonArray(
            effective.map { kid ->
                val id = if (kid.size == 16) kid else kid.copyOf(16)
                JsonObject(
                    mapOf(
                        "kty" to JsonPrimitive("oct"),
                        "k" to JsonPrimitive(b64Url(key)),
                        "kid" to JsonPrimitive(b64Url(id)),
                    ),
                )
            },
        )
        val body = JsonObject(
            mapOf(
                "keys" to keys,
                "type" to JsonPrimitive("temporary"),
            ),
        )
        return body.toString().toByteArray(Charsets.UTF_8)
    }

    fun kidsFromRequest(request: ByteArray, fallback: ByteArray?): List<ByteArray> {
        val text = request.toString(Charsets.UTF_8).trim()
        if (text.isEmpty()) return listOfNotNull(fallback?.takeIf { it.size == 16 })
        return try {
            val root = json.parseToJsonElement(text).jsonObject
            val kids = root["kids"]?.jsonArray
            if (kids == null) return listOfNotNull(fallback?.takeIf { it.size == 16 })
            buildList {
                for (element in kids) {
                    val raw = element.jsonPrimitive.contentOrNull?.trim().orEmpty()
                    val decoded = b64UrlDecode(raw) ?: continue
                    if (decoded.size == 16) add(decoded)
                }
                if (isEmpty()) fallback?.takeIf { it.size == 16 }?.let { add(it) }
            }
        } catch (_: Exception) {
            listOfNotNull(fallback?.takeIf { it.size == 16 })
        }
    }

    fun sessionManager(decrypt: CmsPlayDecrypt): DefaultDrmSessionManager {
        val callback = object : MediaDrmCallback {
            override fun executeProvisionRequest(
                uuid: UUID,
                request: ExoMediaDrm.ProvisionRequest,
            ): MediaDrmCallback.Response {
                throw MediaDrmCallbackException(
                    DataSpec(Uri.EMPTY),
                    Uri.EMPTY,
                    emptyMap<String, List<String>>(),
                    0L,
                    UnsupportedOperationException("ClearKey does not provision"),
                )
            }

            override fun executeKeyRequest(
                uuid: UUID,
                request: ExoMediaDrm.KeyRequest,
            ): MediaDrmCallback.Response {
                val kids = kidsFromRequest(request.data, decrypt.kid)
                return MediaDrmCallback.Response(licenseBytes(decrypt.key, kids))
            }
        }
        return DefaultDrmSessionManager.Builder()
            .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
            .setMultiSession(false)
            .setPlayClearSamplesWithoutKeys(true)
            .build(callback)
    }

    fun b64Url(bytes: ByteArray): String {
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun b64UrlDecode(text: String): ByteArray? {
        if (text.isBlank()) return null
        return try {
            java.util.Base64.getUrlDecoder().decode(text)
        } catch (_: Exception) {
            null
        }
    }

    fun hexDecode(text: String): ByteArray? {
        val clean = text.trim().lowercase()
        if (clean.length < 2 || clean.length % 2 != 0) return null
        if (clean.any { it !in '0'..'9' && it !in 'a'..'f' }) return null
        return ByteArray(clean.length / 2) { index ->
            clean.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }
}
