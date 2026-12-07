package com.holyvideo.app.park

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI

/**
 * Decides whether a website source plays through the native client or inside
 * the verified browser page. The visible player only receives a local session.
 */
class ParkMediaPolicy private constructor(
    val site: String,
    val mode: String,
    val origin: String,
    val session: Boolean,
    val domains: List<String>,
    val sourceDomains: List<String>,
    val documentDomains: List<String>,
    val sameOriginCredentials: Boolean,
    val scopedHeaders: Set<String>,
    playbackOrigin: String,
) {
    private val authorized = linkedSetOf<String>()
    private val playback = playbackOrigin

    fun browser(): Boolean = mode == "browser"

    fun authorize(url: String) {
        if (!session) {
            validate(url)
            return
        }
        checkAddress(url)
        authorized += identity(url)
    }

    fun validate(url: String) {
        checkAddress(url)
        val host = URI(url).host.orEmpty()
        if (!ParkDomains.hostIn(host, domains) && !(session && identity(url) in authorized)) {
            throw ParkException(
                if (session) "媒体地址未由当前播放接口或清单授权" else "媒体地址不在站点声明的 HTTPS 域名内",
                "CONFIG",
                url = url,
            )
        }
    }

    fun allowsDocument(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.scheme == "https" && ParkDomains.httpsPort(uri) == 443 && uri.userInfo.isNullOrEmpty() &&
            ParkDomains.publicHost(uri.host.orEmpty()) && ParkDomains.hostIn(uri.host.orEmpty(), documentDomains) &&
            uri.rawFragment.isNullOrEmpty()
    }

    fun requestHeaders(supplied: Map<String, String>): Map<String, String> {
        val result = linkedMapOf<String, String>()
        val seen = mutableSetOf<String>()
        for ((rawName, value) in supplied) {
            val name = rawName.lowercase()
            val allowed = name in setOf("referer", "origin", "accept", "accept-language") || name in scopedHeaders
            if (!allowed || value.length > 4096 || value.contains('\r') || value.contains('\n') || name in seen) {
                throw ParkException("媒体请求包含不允许的请求头", "CONFIG")
            }
            if (name == "referer" || name == "origin") {
                val uri = runCatching { URI(value) }.getOrNull()
                val hosts = sourceDomains + documentDomains
                if (uri == null || !allowsHeader(uri, hosts) || (name == "origin" && value != originOf(uri))) {
                    throw ParkException("媒体请求头不在站点声明的地址内", "CONFIG")
                }
            }
            seen += name
            result[rawName] = value
        }
        return result
    }

    fun headersFor(url: String, supplied: Map<String, String>): Map<String, String> {
        val uri = runCatching { URI(url) }.getOrNull()
        return supplied.filter { (name, _) ->
            val key = name.lowercase()
            key !in scopedHeaders || (uri != null && originOf(uri) == playback && identity(url) in authorized)
        }
    }

    private fun allowsHeader(uri: URI, hosts: List<String>): Boolean {
        return uri.scheme == "https" && ParkDomains.httpsPort(uri) == 443 && uri.userInfo.isNullOrEmpty() &&
            ParkDomains.publicHost(uri.host.orEmpty()) && ParkDomains.hostIn(uri.host.orEmpty(), hosts) &&
            uri.rawFragment.isNullOrEmpty()
    }

    private fun checkAddress(url: String) {
        val uri = runCatching { URI(url) }.getOrElse {
            throw ParkException("媒体地址必须是有效的公网 HTTPS 地址", "CONFIG", url = url)
        }
        if (uri.scheme != "https" || ParkDomains.httpsPort(uri) != 443 || !uri.userInfo.isNullOrEmpty() ||
            !ParkDomains.publicHost(uri.host.orEmpty()) || !uri.rawFragment.isNullOrEmpty()
        ) {
            throw ParkException("媒体地址必须是有效的公网 HTTPS 地址", "CONFIG", url = url)
        }
    }

    private fun identity(url: String): String {
        val uri = URI(url)
        val query = uri.rawQuery?.let { "?$it" }.orEmpty()
        return "${uri.scheme}://${uri.host}${uri.rawPath.orEmpty()}$query"
    }

    companion object {
        fun fromManifest(manifest: JsonObject, initialUrl: String? = null, image: Boolean = false): ParkMediaPolicy {
            val declaration = (if (image) manifest["imageNetwork"] else manifest["media"]) as? JsonObject
                ?: throw ParkException("站点没有声明有效的媒体权限", "CONFIG")
            val mode = declaration.str("mode")
            val session = declaration.str("scope") == "session"
            if (declaration["scope"] != null && !session) throw ParkException("站点没有声明有效的媒体权限", "CONFIG")
            val originText = declaration.str("origin")
            val page = runCatching { URI(originText) }.getOrNull()
            val sourceDomains = ParkDomains.declared(manifest)
            val domains = (declaration["domains"] as? kotlinx.serialization.json.JsonArray).orEmpty()
                .map { it.jsonPrimitive.content.lowercase() }
            val scoped = scopedHeaders(declaration, mode, image, session)
            if ((mode != "browser" && mode != "native") || page == null || page.scheme != "https" ||
                ParkDomains.httpsPort(page) != 443 || !page.userInfo.isNullOrEmpty() ||
                !page.rawQuery.isNullOrEmpty() || !page.rawFragment.isNullOrEmpty() ||
                !ParkDomains.publicHost(page.host.orEmpty()) ||
                !(ParkDomains.hostIn(page.host.orEmpty(), sourceDomains) || (image && ParkDomains.hostIn(page.host.orEmpty(), domains))) ||
                (domains.isEmpty() && !session) || (image && (mode != "browser" || session)) ||
                domains.any { !ParkDomains.publicHost(it) }
            ) {
                throw ParkException("站点没有声明有效的媒体权限", "CONFIG")
            }
            val documentDomains = if (ParkDomains.hostIn(page.host.orEmpty(), sourceDomains)) sourceDomains else domains
            val policy = ParkMediaPolicy(
                site = manifest.str("key"),
                mode = mode,
                origin = originOf(page),
                session = session,
                domains = domains,
                sourceDomains = sourceDomains,
                documentDomains = documentDomains,
                sameOriginCredentials = image && ParkDomains.hostIn(page.host.orEmpty(), sourceDomains),
                scopedHeaders = scoped,
                playbackOrigin = initialUrl?.let { runCatching { originOf(URI(it)) }.getOrNull() }.orEmpty(),
            )
            if (session && !initialUrl.isNullOrBlank()) policy.authorize(initialUrl)
            return policy
        }

        private fun scopedHeaders(media: JsonObject, mode: String, image: Boolean, session: Boolean): Set<String> {
            val raw = media["requestHeaders"] as? JsonObject ?: return emptySet()
            if (mode != "native" || image || raw.size > 8) throw ParkException("站点没有声明有效的媒体权限", "CONFIG")
            return raw.map { (name, value) ->
                val rule = value as? JsonObject
                if (!name.matches(Regex("""^x-[a-z0-9-]{1,60}$""")) || rule == null || !session ||
                    rule.str("scope") != "playback-origin" || rule.containsKey("domains")
                ) {
                    throw ParkException("站点没有声明有效的媒体权限", "CONFIG")
                }
                name
            }.toSet()
        }

        fun originOf(uri: URI): String = "${uri.scheme}://${uri.host}"
    }
}
