package com.holyvideo.app.leepark

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * 从剪贴板识别站点登录字段（移植上游 `AccountPaste.kt` 的 `pastedAccountFields`）。
 * 支持 JSON 对象（账号/密码/令牌键值）、Cookie 数组（`[{"name","value"}]`）、
 * `key: value` 文本与两行/“账号 密码”文本；空/超长（>256KB）/无效返回空。
 */
fun pastedAccountFields(raw: String, keys: List<String>, kind: String): Map<String, String> {
    val text = raw.trim()
    if (text.isEmpty() || keys.isEmpty() || text.length > 262144) return emptyMap()
    if (kind == "session" && keys.size == 1) return mapOf(keys.first() to text)
    val values = mutableMapOf<String, String>()
    when (val data = runCatching { JSONTokener(text).nextValue() }.getOrNull()) {
        is JSONObject -> for (key in keys) {
            val value = data.opt(key)
            if (value is String || value is Number) values[key] = value.toString()
        }
        is JSONArray -> if (kind == "cookies") for (i in 0 until data.length()) {
            val row = data.optJSONObject(i) ?: continue
            val key = row.optString("name")
            if (key in keys && row.opt("value") is String) values[key] = row.getString("value")
        }
    }
    if (values.isNotEmpty()) return values
    val matches = keys.mapNotNull { key ->
        Regex(Regex.escape(key) + "[\"']?\\s*[:=：]\\s*[\"']?", RegexOption.IGNORE_CASE)
            .find(text)?.let { key to it.range }
    }.sortedBy { it.second.first }
    for ((index, hit) in matches.withIndex()) {
        val start = hit.second.last + 1
        val end = matches.getOrNull(index + 1)?.second?.first ?: text.length
        if (start > end) continue
        val rest = text.substring(start, end)
        val field = if (kind == "cookies") {
            rest.takeWhile { !it.isWhitespace() && it != ';' && it != ',' }
        } else rest
        val value = field.trimEnd { it.isWhitespace() || it == ';' || it == ',' }.trim('"', '\'')
        if (value.isNotEmpty()) values[hit.first] = value
    }
    if (values.isNotEmpty() || kind == "cookies") return values
    if (keys.size == 1) return mapOf(keys[0] to text)
    val lines = text.lines().map(String::trim).filter(String::isNotEmpty)
    if (lines.size > 1) {
        return if (keys.size >= 2) mapOf(keys[0] to lines[0], keys[1] to lines[1])
        else mapOf(keys[0] to lines[0])
    }
    val pair = Regex("""^(\S+?)\s*[/:：\s]\s*(\S.*)$""").matchEntire(text) ?: return emptyMap()
    return if (keys.size >= 2) {
        mapOf(keys[0] to pair.groupValues[1], keys[1] to pair.groupValues[2].trim())
    } else {
        mapOf(keys[0] to pair.groupValues[1])
    }
}
