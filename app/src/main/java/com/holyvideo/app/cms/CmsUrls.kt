package com.holyvideo.app.cms

import com.holyvideo.app.business.HostBusinessCaller
import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectBooleanValue
import com.holyvideo.app.business.expectJsonObject
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.objString
import com.holyvideo.app.business.strictMap
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.InetAddress
import java.net.URI

/**
 * Canonical MacCMS API addresses and the HTTPS-only subscription list URL.
 * Host checks use literals only. Public names are not resolved.
 */
object CmsUrls {
    private val ipv4 = Regex("""\d{1,3}(?:\.\d{1,3}){3}""")

    fun host(raw: String, caller: HostBusinessCaller = HostBusinessNative): String {
        if (caller === HostBusinessNative) return hostLegacy(raw)
        when (val result = caller.call("cmsUrls.host", buildJsonObject { put("raw", raw) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsUrls.host") { expectStringValue(it, "cmsUrls.host") }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return hostLegacy(raw)
    }

    internal fun hostLegacy(raw: String): String {
        val text = raw.trim()
        if (text.isBlank()) return ""
        val withScheme = when {
            text.startsWith("//") -> "https:$text"
            text.contains("://") -> text
            else -> text
        }
        val parsed = runCatching { URI(withScheme) }.getOrNull()
        val fromUri = parsed?.host?.trim().orEmpty()
        if (fromUri.isNotEmpty()) return fromUri.lowercase()
        return text.substringBefore("/").substringBefore("?").substringBefore("#").lowercase()
    }

    fun origin(api: String, caller: HostBusinessCaller = HostBusinessNative): String {
        if (caller === HostBusinessNative) return originLegacy(api)
        when (val result = caller.call("cmsUrls.origin", buildJsonObject { put("api", api) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsUrls.origin") { expectStringValue(it, "cmsUrls.origin") }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return originLegacy(api)
    }

    internal fun originLegacy(api: String): String {
        val uri = runCatching { URI(api.trim()) }.getOrNull() ?: return ""
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        if (scheme.isBlank() || host.isBlank()) return ""
        val port = if (uri.port > 0 && uri.port != defaultPort(scheme)) ":${uri.port}" else ""
        return "$scheme://$host$port"
    }

    fun resolveCover(api: String, raw: String, caller: HostBusinessCaller = HostBusinessNative): String {
        if (caller === HostBusinessNative) return resolveCoverLegacy(api, raw)
        when (val result = caller.call("cmsUrls.resolveCover", buildJsonObject {
            put("api", api)
            put("raw", raw)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsUrls.resolveCover") {
                    expectStringValue(it, "cmsUrls.resolveCover")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return resolveCoverLegacy(api, raw)
    }

    internal fun resolveCoverLegacy(api: String, raw: String): String {
        val pic = raw.trim()
        if (pic.isBlank()) return ""
        if (pic.startsWith("//")) return "https:$pic"
        val lower = pic.lowercase()
        if (lower.startsWith("https://") || lower.startsWith("http://")) return pic
        val origin = originLegacy(api)
        if (origin.isBlank()) return ""
        return if (pic.startsWith("/")) origin + pic else "$origin/$pic"
    }

    fun blockedHost(host: String, caller: HostBusinessCaller = HostBusinessNative): Boolean {
        if (caller === HostBusinessNative) return blockedHostLegacy(host)
        when (val result = caller.call("cmsUrls.blockedHost", buildJsonObject { put("host", host) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsUrls.blockedHost") {
                    expectBooleanValue(it, "cmsUrls.blockedHost")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return blockedHostLegacy(host)
    }

    internal fun blockedHostLegacy(host: String): Boolean {
        val trimmed = host.trim().lowercase()
        val unbracketed = if (trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.length >= 2) {
            trimmed.substring(1, trimmed.length - 1)
        } else {
            trimmed.removePrefix("[").removeSuffix("]")
        }
        val bare = unbracketed.trimEnd('.')
        if (bare.isBlank()) return true
        if (bare == "localhost" || bare.endsWith(".localhost") || bare.endsWith(".local")) return true
        val literal = when {
            ipv4.matches(bare) -> bare
            bare.contains(":") -> bare
            isNonCanonicalIpv4Literal(bare) -> return true
            else -> return false
        }
        val address = runCatching { InetAddress.getByName(literal) }.getOrNull() ?: return true
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress
        ) {
            return true
        }
        val bytes = address.address
        if (bytes.size == 4) {
            val first = bytes[0].toInt() and 0xff
            val second = bytes[1].toInt() and 0xff
            if (first == 0 || first >= 224 || (first == 100 && second in 64..127)) return true
        } else if (bytes.size == 16) {
            val first = bytes[0].toInt() and 0xff
            if (first == 0xfc || first == 0xfd) return true
        }
        return false
    }

    private fun isNonCanonicalIpv4Literal(host: String): Boolean {
        val labels = host.split('.')
        if (labels.isEmpty() || labels.size > 4) return false
        return labels.all { label ->
            if (label.isEmpty()) return@all false
            if (label.startsWith("0x")) {
                val hex = label.removePrefix("0x")
                hex.isNotEmpty() && hex.all { it in '0'..'9' || it in 'a'..'f' }
            } else {
                label.all { it in '0'..'9' }
            }
        }
    }

    /**
     * A site API inside a subscription document.
     * HTTP is skipped. Private, loopback and user-info addresses are rejected.
     */
    fun classifyApi(raw: String, caller: HostBusinessCaller = HostBusinessNative): ApiClass {
        if (caller === HostBusinessNative) return classifyApiLegacy(raw)
        when (val result = caller.call("cmsUrls.classifyApi", buildJsonObject { put("raw", raw) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsUrls.classifyApi") { data ->
                    val obj = expectJsonObject(data, "cmsUrls.classifyApi")
                    val what = "cmsUrls.classifyApi"
                    when (val kind = objString(obj, "kind", what)) {
                        "https" -> ApiClass.Https(objString(obj, "canonical", what))
                        "http" -> ApiClass.Http(objString(obj, "canonical", what))
                        "rejected" -> ApiClass.Rejected(objString(obj, "reason", what))
                        else -> invalidShape("$what.kind=$kind")
                    }
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return classifyApiLegacy(raw)
    }

    internal fun classifyApiLegacy(raw: String): ApiClass {
        val text = raw.trim()
        if (text.isBlank()) return ApiClass.Rejected("地址是空的")
        val uri = runCatching { URI(text) }.getOrElse { return ApiClass.Rejected("地址无法解析") }
        if (!uri.userInfo.isNullOrBlank()) return ApiClass.Rejected("地址带用户名或密码")
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "http" && scheme != "https") return ApiClass.Rejected("不是 HTTPS")
        val host = uri.host?.trim().orEmpty()
        if (host.isBlank()) return ApiClass.Rejected("没有主机名")
        if (blockedHostLegacy(host)) return ApiClass.Rejected("内网或本机地址")
        val canonical = canonical(uri)
        return if (scheme == "http") ApiClass.Http(canonical) else ApiClass.Https(canonical)
    }

    /**
     * The address the user typed for a subscription document.
     * A missing scheme becomes https. HTTP is refused, not rewritten.
     */
    fun normalizeListUrl(raw: String, caller: HostBusinessCaller = HostBusinessNative): String {
        if (caller === HostBusinessNative) return normalizeListUrlLegacy(raw)
        when (val result = caller.call("cmsUrls.normalizeListUrl", buildJsonObject { put("raw", raw) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsUrls.normalizeListUrl") { data ->
                    val value = expectStringValue(data, "cmsUrls.normalizeListUrl")
                    if (value.isBlank()) invalidShape("cmsUrls.normalizeListUrl 为空")
                    value
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> if (result.kind == "cmsRejected") {
                throw CmsError.Rejected(result.message)
            }
            HostBusinessResult.Unavailable -> Unit
        }
        return normalizeListUrlLegacy(raw)
    }

    internal fun normalizeListUrlLegacy(raw: String): String {
        var text = raw.trim()
        if (text.isEmpty()) throw CmsError.Rejected("请输入订阅清单地址。")
        if (text.startsWith("//")) text = "https:$text"
        if (!text.contains("://")) text = "https://$text"
        val uri = runCatching { URI(text) }.getOrElse { throw CmsError.Rejected("地址无法解析。") }
        if (!uri.userInfo.isNullOrBlank()) throw CmsError.Rejected("地址里不能带用户名或密码。")
        when (uri.scheme?.lowercase()) {
            "http" -> throw CmsError.Rejected("只接受 HTTPS 清单地址，不会改成明文 HTTP。")
            "https" -> Unit
            else -> throw CmsError.Rejected("只接受 HTTPS 清单地址。")
        }
        val host = uri.host?.trim().orEmpty()
        if (host.isBlank()) throw CmsError.Rejected("地址没有主机名。")
        if (blockedHostLegacy(host)) throw CmsError.Rejected("不能拉取内网或本机地址。")
        return canonical(uri)
    }

    fun canonical(uri: URI): String {
        val scheme = uri.scheme.lowercase()
        val host = uri.host.lowercase()
        var path = uri.rawPath ?: ""
        if (path == "/") path = ""
        while (path.endsWith("/") && path.length > 1) path = path.dropLast(1)
        val port = uri.port
        val portText = if (port > 0 && port != defaultPort(scheme)) ":$port" else ""
        val query = if (uri.rawQuery.isNullOrEmpty()) "" else "?${uri.rawQuery}"
        return "$scheme://$host$portText$path$query"
    }

    private fun defaultPort(scheme: String): Int = if (scheme == "https") 443 else 80
}

sealed class ApiClass {
    data class Https(val canonical: String) : ApiClass()
    data class Http(val canonical: String) : ApiClass()
    data class Rejected(val reason: String) : ApiClass()
}
