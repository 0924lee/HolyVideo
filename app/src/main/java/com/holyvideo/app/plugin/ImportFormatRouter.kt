package com.holyvideo.app.plugin

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toImportDecision
import com.holyvideo.app.cms.ApiClass
import com.holyvideo.app.cms.CmsPayload
import com.holyvideo.app.cms.CmsUrls
import com.holyvideo.app.cms.SubscriptionParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URI
import java.net.URLDecoder
import com.holyvideo.app.business.HostBusinessCaller

sealed class ImportDecision {
    data class Plugin(val document: PluginDocument) : ImportDecision()
    data class Plugins(val documents: List<PluginDocument>, val skipped: List<String> = emptyList()) : ImportDecision()
    data class Fetch(val url: String) : ImportDecision()
    data class MacCms(val json: String) : ImportDecision()
    data class Playlist(val text: String) : ImportDecision()
    data class Failed(val message: String) : ImportDecision()
    data class Plain(val text: String) : ImportDecision()
}

/**
 * Decides what an import string is before [SubscriptionParser].
 * Deep links and share codes that fail stay here. They are not handed to MacCMS.
 */
object ImportFormatRouter {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun route(raw: String, caller: HostBusinessCaller = HostBusinessNative): ImportDecision {
        when (val result = caller.call("import.route", buildJsonObject { put("raw", raw) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("import.route") { toImportDecision(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return routeLegacy(raw)
    }

    internal fun routeLegacy(raw: String): ImportDecision {
        val text = raw.removePrefix("﻿").trim()
        if (text.isEmpty()) return ImportDecision.Failed("请输入内容。")
        if (text.startsWith("hghubx://")) return deepLink(text)
        if (ShareCode.matches(text)) return share(text)
        if (PluginPackageParser.looksLikePackageLegacy(text)) return pluginOrFail(text)
        if (PluginPackageParser.looksLikeBundleLegacy(text)) return bundleOrFail(text)
        val revealed = CmsPayload.reveal(text)
        if (revealed != text && PluginPackageParser.looksLikePackageLegacy(revealed)) return pluginOrFail(revealed)
        if (revealed != text && PluginPackageParser.looksLikeBundleLegacy(revealed)) return bundleOrFail(revealed)
        if (ShareCode.matches(revealed)) return share(revealed)
        if (SubscriptionParser.looksLikeLegacy(revealed)) return ImportDecision.MacCms(revealed)
        if (hasPosts(revealed)) return ImportDecision.Playlist(revealed)
        if (plainHttpsUrl(text)) return httpsAddress(expandImportUrl(text))
        return ImportDecision.Plain(text)
    }

    private fun deepLink(text: String): ImportDecision {
        val uri = runCatching { URI(text) }.getOrNull()
            ?: return ImportDecision.Failed("这个链接无法解析。")
        if (uri.scheme != "hghubx") return ImportDecision.Failed("这个链接不是导入。")
        val host = uri.host.orEmpty()
        val path = uri.path.orEmpty().trim('/')
        val import = host.equals("import", ignoreCase = true) || path.equals("import", ignoreCase = true)
        if (!import) return ImportDecision.Failed("这个链接不是导入。")
        val query = query(uri.rawQuery)
        val picked = listOf("url", "src", "code").firstOrNull { key -> !query[key].isNullOrBlank() }
            ?: return ImportDecision.Failed("链接里没有地址或分享码。")
        val value = query[picked].orEmpty().trim()
        return when (picked) {
            "code" -> share(value)
            else -> httpsAddress(value)
        }
    }

    private fun httpsAddress(value: String): ImportDecision {
        return when (val classified = CmsUrls.classifyApi(value)) {
            is ApiClass.Https -> ImportDecision.Fetch(classified.canonical)
            is ApiClass.Http -> ImportDecision.Failed("只接受 HTTPS 插件包地址。")
            is ApiClass.Rejected -> ImportDecision.Failed("只接受 HTTPS 插件包地址。")
        }
    }

    private fun plainHttpsUrl(text: String): Boolean {
        if (text.any { it.isWhitespace() }) return false
        if (text.startsWith("{") || text.startsWith("[")) return false
        val candidate = when {
            text.startsWith("https://", ignoreCase = true) -> text
            text.startsWith("http://", ignoreCase = true) -> text
            // HGhubX expand_import_urls: bare host/path such as example.com/list.json
            else -> {
                val slash = text.indexOf('/')
                if (slash <= 0) return false
                val host = text.substring(0, slash)
                if ('.' !in host || ':' in host) return false
                "https://$text"
            }
        }
        return when (CmsUrls.classifyApi(candidate)) {
            is ApiClass.Https -> true
            else -> false
        }
    }

    private fun expandImportUrl(text: String): String {
        return when {
            text.startsWith("https://", ignoreCase = true) || text.startsWith("http://", ignoreCase = true) -> text
            else -> "https://$text"
        }
    }

    private fun share(text: String): ImportDecision {
        val json = try {
            ShareCode.decodeLegacy(text)
        } catch (error: PluginInputException) {
            return ImportDecision.Failed(error.message ?: "分享码无法解码。")
        }
        return pluginOrFail(json)
    }

    private fun pluginOrFail(text: String): ImportDecision {
        return try {
            ImportDecision.Plugin(PluginPackageParser.parseLegacy(text))
        } catch (error: PluginInputException) {
            ImportDecision.Failed(error.message ?: "这不是可用的插件包。")
        }
    }

    private fun bundleOrFail(text: String): ImportDecision {
        return try {
            val (documents, skipped) = PluginPackageParser.parseBundleLegacy(text)
            if (documents.size == 1 && skipped.isEmpty()) {
                ImportDecision.Plugin(documents.single())
            } else {
                ImportDecision.Plugins(documents, skipped)
            }
        } catch (error: PluginInputException) {
            ImportDecision.Failed(error.message ?: "这不是可用的合集。")
        }
    }

    private fun hasPosts(text: String): Boolean {
        val body = text.trim()
        if (!body.startsWith("{")) return false
        val root = try {
            json.parseToJsonElement(body) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return false
        return root["posts"] is JsonArray
    }

    private fun query(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = linkedMapOf<String, String>()
        raw.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val key = decode(pair.substringBefore('='))
            val value = decode(pair.substringAfter('=', ""))
            if (key.isNotBlank() && key !in out) out[key] = value
        }
        return out
    }

    private fun decode(text: String): String {
        return runCatching { URLDecoder.decode(text, Charsets.UTF_8.name()) }.getOrDefault(text).trim()
    }
}
