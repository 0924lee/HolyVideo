package com.holyvideo.app.plugin

import android.content.Context
import java.io.File
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Per-source durable cookies for plugin business origins.
 * Independent implementation; does not copy HGhubX source.
 */
class PluginCookieStore(context: Context) {
    private val root = File(context.applicationContext.filesDir, "plugin-cookies")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; prettyPrint = false }

    fun fileFor(sourceId: String): File {
        val safe = sourceId.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_").take(120).ifBlank { "source" }
        return File(root, "$safe.json")
    }

    fun load(sourceId: String): Map<String, Map<String, String>> {
        val file = fileFor(sourceId)
        if (!file.isFile) return emptyMap()
        return try {
            val rootObj = json.parseToJsonElement(file.readText()) as? JsonObject ?: return emptyMap()
            val origins = rootObj["origins"] as? JsonObject ?: return emptyMap()
            val out = linkedMapOf<String, Map<String, String>>()
            origins.forEach { (origin, value) ->
                val host = PluginCookieJar.hostOf(origin) ?: PluginCookieJar.hostOf("$origin/")
                if (host.isNullOrBlank()) return@forEach
                val cookies = value as? JsonObject ?: return@forEach
                val row = linkedMapOf<String, String>()
                cookies.forEach { (name, node) ->
                    val text = (node as? JsonPrimitive)?.contentOrNull ?: return@forEach
                    if (name.isBlank() || name.length > PluginCookieJar.NAME_LIMIT) return@forEach
                    if (text.length > PluginCookieJar.VALUE_LIMIT) return@forEach
                    row[name] = text
                }
                if (row.isNotEmpty()) out[host] = row
            }
            out
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun save(sourceId: String, byHost: Map<String, Map<String, String>>) {
        root.mkdirs()
        val file = fileFor(sourceId)
        if (byHost.isEmpty() || byHost.values.all { it.isEmpty() }) {
            if (file.exists()) file.delete()
            return
        }
        val payload = buildJsonObject {
            put("v", 1)
            put(
                "origins",
                buildJsonObject {
                    byHost.forEach { (host, cookies) ->
                        if (cookies.isEmpty()) return@forEach
                        put(
                            "https://$host",
                            buildJsonObject {
                                cookies.forEach { (name, value) -> put(name, value) }
                            },
                        )
                    }
                },
            )
        }.toString()
        val staging = File(file.parentFile, file.name + ".tmp")
        staging.writeText(payload)
        if (!staging.renameTo(file)) {
            file.writeText(payload)
            staging.delete()
        }
    }

    fun clear(sourceId: String) {
        val file = fileFor(sourceId)
        if (file.exists()) file.delete()
    }
}

/** Parsed manual cookie paste for one plugin source. */
data class PluginCookieImport(
    val cookies: Map<String, String>,
    /** Host hint from Netscape rows; empty means apply to the source's first business origin. */
    val hostHint: String = "",
    val count: Int = cookies.size,
)

object PluginCookieImportParser {
    const val MAX_PASTE_CHARS = 64 * 1024
    const val MAX_COOKIES = PluginCookieJar.MAX_COOKIES

    fun parse(raw: String): PluginCookieImport {
        val text = raw.trim()
        if (text.isEmpty()) throw PluginInputException("请粘贴 Cookie 文本。")
        if (text.length > MAX_PASTE_CHARS) throw PluginInputException("Cookie 文本太长。")
        val netscape = parseNetscape(text)
        if (netscape != null) return netscape
        val asJson = parseJson(text)
        if (asJson != null) return asJson
        val header = PluginCookieJar.parseExplicit(text)
            .mapNotNull { (name, value) ->
                val v = value?.trim().orEmpty()
                if (v.isEmpty()) null else name to v
            }
            .toMap(linkedMapOf())
        if (header.isEmpty()) throw PluginInputException("没有识别到可用的 Cookie。")
        if (header.size > MAX_COOKIES) throw PluginInputException("一次最多导入 $MAX_COOKIES 条 Cookie。")
        return PluginCookieImport(header)
    }

    private fun parseJson(text: String): PluginCookieImport? {
        if (!(text.startsWith("{") || text.startsWith("["))) return null
        return try {
            val element = Json { ignoreUnknownKeys = true; isLenient = true }.parseToJsonElement(text)
            val out = linkedMapOf<String, String>()
            var hostHint = ""
            when (element) {
                is JsonArray -> element.forEach { node ->
                    val obj = node as? JsonObject ?: return@forEach
                    val name = scalar(obj, "name").ifBlank { scalar(obj, "Name") }
                    val value = scalar(obj, "value").ifBlank { scalar(obj, "Value") }
                    if (name.isBlank() || value.isEmpty()) return@forEach
                    if (name.length > PluginCookieJar.NAME_LIMIT || value.length > PluginCookieJar.VALUE_LIMIT) return@forEach
                    out[name] = value
                    if (hostHint.isBlank()) {
                        hostHint = scalar(obj, "domain").ifBlank { scalar(obj, "domain") }
                            .trimStart('.').lowercase(Locale.US)
                    }
                }
                is JsonObject -> {
                    val nested = element["cookies"] as? JsonObject
                    val source = nested ?: element
                    source.forEach { (name, value) ->
                        if (name == "cookies" || name == "v" || name == "origins") return@forEach
                        val textValue = (value as? JsonPrimitive)?.contentOrNull ?: return@forEach
                        if (name.isBlank() || textValue.isEmpty()) return@forEach
                        if (name.length > PluginCookieJar.NAME_LIMIT || textValue.length > PluginCookieJar.VALUE_LIMIT) return@forEach
                        out[name] = textValue
                    }
                }
                else -> return null
            }
            if (out.isEmpty()) return null
            if (out.size > MAX_COOKIES) throw PluginInputException("一次最多导入 $MAX_COOKIES 条 Cookie。")
            PluginCookieImport(out, hostHint)
        } catch (error: PluginInputException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    private fun parseNetscape(text: String): PluginCookieImport? {
        val lines = text.lineSequence().map { it.trimEnd() }.toList()
        if (lines.none { it.startsWith("# Netscape") || it.startsWith("# HttpOnly_") || looksNetscapeRow(it) }) {
            return null
        }
        val out = linkedMapOf<String, String>()
        var hostHint = ""
        lines.forEach { line ->
            if (line.isBlank() || (line.startsWith("#") && !line.startsWith("#HttpOnly_"))) return@forEach
            val row = line.removePrefix("#HttpOnly_")
            val parts = row.split('\t')
            if (parts.size < 7) return@forEach
            val domain = parts[0].trim().trimStart('.').lowercase(Locale.US)
            val name = parts[5].trim()
            val value = parts[6].trim()
            if (name.isBlank() || value.isEmpty()) return@forEach
            if (name.length > PluginCookieJar.NAME_LIMIT || value.length > PluginCookieJar.VALUE_LIMIT) return@forEach
            out[name] = value
            if (hostHint.isBlank() && domain.isNotBlank()) hostHint = domain
        }
        if (out.isEmpty()) return null
        if (out.size > MAX_COOKIES) throw PluginInputException("一次最多导入 $MAX_COOKIES 条 Cookie。")
        return PluginCookieImport(out, hostHint)
    }

    private fun looksNetscapeRow(line: String): Boolean {
        if (line.startsWith("#")) return false
        val parts = line.split('\t')
        return parts.size >= 7 && (parts[3].equals("TRUE", true) || parts[3].equals("FALSE", true))
    }

    private fun scalar(obj: JsonObject, key: String): String =
        (obj[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
}
