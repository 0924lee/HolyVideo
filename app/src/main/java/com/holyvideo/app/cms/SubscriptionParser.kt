package com.holyvideo.app.cms

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectBooleanValue
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toSubscriptionDraft
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import com.holyvideo.app.business.HostBusinessCaller

data class SubscriptionSite(
    val key: String,
    val name: String,
    val api: String,
    val host: String,
    val installed: Boolean = false,
    val cleartext: Boolean = false,
)

data class SubscriptionDraft(
    val items: List<SubscriptionSite>,
    val httpSkipped: Int,
    val deduped: Int,
    val rejected: Int,
    val overLimit: Int,
    val listedApis: Set<String> = emptySet(),
    val sources: List<String> = emptyList(),
) {
    val selectable: Int get() = items.size
}

/**
 * Turns a pasted subscription document into preview rows. It does not open a connection.
 * `cache_time` and `detail` are ignored. Names fall back to the object key.
 */
object SubscriptionParser {
    const val LIMIT = 200

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun looksLike(text: String, caller: HostBusinessCaller = HostBusinessNative): Boolean {
        when (val result = caller.call("subscription.looksLike", buildJsonObject { put("text", text) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("subscription.looksLike") {
                    expectBooleanValue(it, "subscription.looksLike")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return looksLikeLegacy(text)
    }

    internal fun looksLikeLegacy(text: String): Boolean {
        val root = parseObject(text) ?: return false
        if (root["api_site"] is JsonObject) return true
        return root["sites"] is JsonArray
    }

    fun parse(text: String, allowHttp: Boolean = false, caller: HostBusinessCaller = HostBusinessNative): SubscriptionDraft {
        when (val result = caller.call("subscription.parse", buildJsonObject {
            put("text", text)
            put("allowHttp", allowHttp)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("subscription.parse") { toSubscriptionDraft(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return parseLegacy(text, allowHttp)
    }

    internal fun parseLegacy(text: String, allowHttp: Boolean = false): SubscriptionDraft {
        val root = parseObject(text) ?: return SubscriptionDraft(emptyList(), 0, 0, 0, 0, emptySet(), listOf(text))
        val found = linkedMapOf<String, Pending>()
        val listed = linkedSetOf<String>()
        var httpSkipped = 0
        var deduped = 0
        var rejected = 0
        fun add(key: String, name: String, apiRaw: String) {
            when (val classified = CmsUrls.classifyApi(apiRaw)) {
                is ApiClass.Http -> {
                    listed += classified.canonical
                    if (!allowHttp) {
                        httpSkipped += 1
                        return
                    }
                    if (classified.canonical in found) {
                        deduped += 1
                        return
                    }
                    val label = name.trim().ifBlank { key.ifBlank { CmsUrls.host(classified.canonical) } }
                    found[classified.canonical] = Pending(key.ifBlank { label }, label, classified.canonical, cleartext = true)
                }
                is ApiClass.Rejected -> rejected += 1
                is ApiClass.Https -> {
                    listed += classified.canonical
                    if (classified.canonical in found) {
                        deduped += 1
                        return
                    }
                    val label = name.trim().ifBlank { key.ifBlank { CmsUrls.host(classified.canonical) } }
                    found[classified.canonical] = Pending(key.ifBlank { label }, label, classified.canonical, cleartext = false)
                }
            }
        }
        (root["api_site"] as? JsonObject)?.forEach { (key, value) ->
            when (value) {
                is JsonPrimitive -> add(key, key, value.contentOrNull.orEmpty())
                is JsonObject -> add(key, objectName(value, key), value.string("api"))
                else -> rejected += 1
            }
        }
        (root["sites"] as? JsonArray)?.forEach { element ->
            val site = element as? JsonObject ?: return@forEach
            val api = site.string("api")
            if (!acceptSite(site, api)) return@forEach
            val key = site.string("key").ifBlank { site.string("id") }
            add(key, objectName(site, key), api)
        }
        val overLimit = (found.size - LIMIT).coerceAtLeast(0)
        val items = found.values.take(LIMIT).map { pending ->
            SubscriptionSite(
                key = pending.key,
                name = pending.name,
                api = pending.api,
                host = CmsUrls.host(pending.api),
                cleartext = pending.cleartext,
            )
        }
        return SubscriptionDraft(items, httpSkipped, deduped, rejected, overLimit, listed, listOf(text))
    }

    fun merge(texts: List<String>, allowHttp: Boolean = false, caller: HostBusinessCaller = HostBusinessNative): SubscriptionDraft {
        when (val result = caller.call("subscription.merge", buildJsonObject {
            put("texts", buildJsonArray { texts.forEach { add(JsonPrimitive(it)) } })
            put("allowHttp", allowHttp)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("subscription.merge") { toSubscriptionDraft(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return mergeLegacy(texts, allowHttp)
    }

    internal fun mergeLegacy(texts: List<String>, allowHttp: Boolean = false): SubscriptionDraft {
        if (texts.isEmpty()) return SubscriptionDraft(emptyList(), 0, 0, 0, 0)
        val combined = texts.map { parseLegacy(it, allowHttp) }
        val seen = linkedMapOf<String, SubscriptionSite>()
        var deduped = 0
        combined.forEach { draft ->
            draft.items.forEach { site ->
                if (site.api in seen) deduped += 1 else seen[site.api] = site
            }
        }
        val over = (seen.size - LIMIT).coerceAtLeast(0)
        return SubscriptionDraft(
            items = seen.values.take(LIMIT).toList(),
            httpSkipped = combined.sumOf { it.httpSkipped },
            deduped = combined.sumOf { it.deduped } + deduped,
            rejected = combined.sumOf { it.rejected },
            overLimit = combined.sumOf { it.overLimit } + over,
            listedApis = combined.flatMap { it.listedApis }.toSet(),
            sources = texts,
        )
    }

    private fun acceptSite(site: JsonObject, api: String): Boolean {
        val type = site["type"]
        val type1 = when (type) {
            is JsonPrimitive -> type.intOrNull == 1 || type.contentOrNull == "1"
            else -> false
        }
        return type1 || api.contains("/provide/vod", ignoreCase = true)
    }

    private fun objectName(obj: JsonObject, key: String): String {
        return obj.string("name").ifBlank { obj.string("title") }.ifBlank { key }
    }

    private fun JsonObject.string(key: String): String {
        return (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    }

    private fun parseObject(text: String): JsonObject? {
        val body = text.removePrefix("\uFEFF").trim()
        if (!body.startsWith("{")) return null
        return try {
            json.parseToJsonElement(body) as? JsonObject
        } catch (_: Exception) {
            null
        }
    }

    private data class Pending(val key: String, val name: String, val api: String, val cleartext: Boolean)
}
