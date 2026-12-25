package com.holyvideo.app.plugin

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.cms.CmsPayload
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import com.holyvideo.app.business.HostBusinessCaller

/**
 * Offline wrapper for one plugin package.
 * The prefix is literal. The body is gzip of the package JSON, then unpadded Base64URL.
 * This is not a password and is not stored as a credential.
 */
object ShareCode {
    const val PREFIX = "hghubx-src://"
    const val MAX_BODY_CHARS = 512 * 1024
    const val MAX_UNZIPPED = 2 * 1024 * 1024

    fun matches(text: String): Boolean = text.trim().startsWith(PREFIX)

    fun encode(json: String, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("share.encode", buildJsonObject { put("json", json) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("share.encode") { expectStringValue(it, "share.encode") }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> if (result.kind == "pluginInput") {
                throw PluginInputException(result.message, result.message)
            }
            HostBusinessResult.Unavailable -> Unit
        }
        return encodeLegacy(json)
    }

    internal fun encodeLegacy(json: String): String {
        val gzipped = ByteArrayOutputStream()
        GZIPOutputStream(gzipped).use { it.write(json.toByteArray(Charsets.UTF_8)) }
        val body = Base64.getUrlEncoder().withoutPadding().encodeToString(gzipped.toByteArray())
        return PREFIX + body
    }

    fun decode(text: String, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("share.decode", buildJsonObject { put("text", text) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("share.decode") { expectStringValue(it, "share.decode") }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> if (result.kind == "pluginInput") {
                throw PluginInputException(result.message, result.message)
            }
            HostBusinessResult.Unavailable -> Unit
        }
        return decodeLegacy(text)
    }

    internal fun decodeLegacy(text: String): String {
        val trimmed = text.trim()
        val body = if (trimmed.startsWith(PREFIX)) trimmed.removePrefix(PREFIX).trim() else trimmed
        return decodeBodyLegacy(body)
    }

    fun decodeBody(body: String, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("share.decodeBody", buildJsonObject { put("body", body) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("share.decodeBody") { expectStringValue(it, "share.decodeBody") }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> if (result.kind == "pluginInput") {
                throw PluginInputException(result.message, result.message)
            }
            HostBusinessResult.Unavailable -> Unit
        }
        return decodeBodyLegacy(body)
    }

    internal fun decodeBodyLegacy(body: String): String {
        val compact = body.filter { !it.isWhitespace() }
        if (compact.isEmpty()) throw PluginInputException("分享码是空的。")
        if (compact.length > MAX_BODY_CHARS) throw PluginInputException("分享码太长。")
        val bytes = CmsPayload.decodeBase64(compact) ?: throw PluginInputException("分享码无法解码。")
        val json = try {
            ungzip(bytes)
        } catch (_: PluginInputException) {
            throw PluginInputException("分享码解开后太大。")
        } catch (_: Exception) {
            throw PluginInputException("分享码无法解压。")
        }
        val text = json.toString(Charsets.UTF_8).removePrefix("\uFEFF").trim()
        if (!text.startsWith("{")) throw PluginInputException("分享码里不是插件包。")
        return text
    }

    private fun ungzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_UNZIPPED) throw PluginInputException("分享码解开后太大。")
                out.write(buffer, 0, read)
            }
        }
        return out.toByteArray()
    }
}
