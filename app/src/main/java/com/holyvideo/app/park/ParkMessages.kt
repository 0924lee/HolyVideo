package com.holyvideo.app.park

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * Script errors keep the wording and carry the numbers separately, the same
 * way LeePark fills `{name}` from `params`. `{value0}` is that pattern too.
 */
object ParkMessages {
    private val placeholder = Regex("""\{([A-Za-z_][A-Za-z0-9_]*)\}""")

    fun format(template: String, params: Map<String, String>, status: Int? = null): String {
        if (!template.contains('{')) return template
        val values = LinkedHashMap(params)
        if (status != null) {
            values.putIfAbsent("status", status.toString())
            if ("{value0}" in template) values.putIfAbsent("value0", status.toString())
        }
        return placeholder.replace(template) { match ->
            values[match.groupValues[1]] ?: match.value
        }
    }

    /** The `network.mode` a bundled script declares. Browser sources must not be sent as native. */
    fun networkMode(source: String): String {
        val network = Regex("""network\s*:\s*\{([^}]*)\}""").find(source)?.groupValues?.get(1).orEmpty()
        return Regex("""mode\s*:\s*['"]([^'"]+)['"]""").find(network)?.groupValues?.get(1).orEmpty()
    }

    fun failure(error: JsonObject?, fallback: String): ParkException {
        val params = strings(error?.get("params") as? JsonObject)
        val diagnostics = strings(error?.get("diagnostics") as? JsonObject).toMutableMap()
        val body = error?.str("body").orEmpty().take(300)
        if (body.isNotBlank()) diagnostics["body"] = body
        val status = (error?.get("status") as? JsonPrimitive)?.intOrNull
            ?: params["status"]?.toIntOrNull()
        val raw = error?.str("message")?.ifBlank { fallback } ?: fallback
        return ParkException(
            format(raw, params, status),
            error?.str("code")?.ifBlank { "PARSE" } ?: "PARSE",
            status,
            error?.str("url").orEmpty(),
            diagnostics,
            params,
        )
    }

    private fun strings(obj: JsonObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        obj.forEach { (key, value) ->
            val primitive = value as? JsonPrimitive ?: return@forEach
            if (primitive is JsonNull) return@forEach
            out[key] = primitive.content
        }
        return out
    }
}
