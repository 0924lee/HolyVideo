package com.holyvideo.app.xcollect

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectBooleanValue
import com.holyvideo.app.business.strictMap
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import com.holyvideo.app.business.HostBusinessCaller

/**
 * Drop sexual or exploitative posts about minors, or anyone presented as under 21.
 * Non-sexual mentions of minors stay. Other adult posts stay.
 * This checks text the account already published. It is not a search.
 */
object XSafety {
    private val always = Regex(
        "(?i)(?<![a-z])(?:loli|lolicon|shota|shotacon|jailbait|preteen|underage|csam|" +
            "pedophile|paedophile|pedo)(?![a-z])" +
            "|萝莉|正太|幼女|炼铜|恋童|儿童色情|child\\s*porn",
    )
    private val lolita = Regex("(?i)(?<![a-z])lolita(?![a-z])")
    private val age = Regex(
        "(?i)(?<!\\d)(?:[0-9]|1[0-9]|20)\\s*(?:yo|y\\.o\\.|y/o|years?\\s*old|yrs?\\b|岁)",
    )
    private val under21 = Regex("(?i)under\\s*21|未成年")
    private val sexual = Regex(
        "(?i)(?:nudes?|naked|porn|hentai|onlyfans|lewd|nsfw|sexual|erotic|\\bxxx\\b|r-?18|裸|色情|性爱|做爱)" +
            "|(?<![a-z])sex(?![a-z])",
    )

    fun disallowed(vararg parts: String, caller: HostBusinessCaller = HostBusinessNative): Boolean {
        when (val result = caller.call("xSafety.disallowed", buildJsonObject {
            put("parts", buildJsonArray { parts.forEach { add(JsonPrimitive(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("xSafety.disallowed") {
                    expectBooleanValue(it, "xSafety.disallowed")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return disallowedLegacy(*parts)
    }

    internal fun disallowedLegacy(vararg parts: String): Boolean {
        val text = parts.filter { it.isNotBlank() }.joinToString(" ").trim()
        if (text.isEmpty()) return false
        if (always.containsMatchIn(text)) return true
        if (!sexual.containsMatchIn(text)) return false
        return lolita.containsMatchIn(text) || age.containsMatchIn(text) || under21.containsMatchIn(text)
    }
}
