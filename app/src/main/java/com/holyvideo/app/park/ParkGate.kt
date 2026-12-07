package com.holyvideo.app.park

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Age confirmation declared on a source's network object. A page that still
 * shows the gate, or that has not received the required cookies, is not a
 * finished document.
 */
data class ParkGate(
    val selector: String,
    val readySelector: String,
    val clickSelector: String,
    val checkSelector: String,
    val requiredCookies: List<String>,
) {
    companion object {
        private val cookieName = Regex("""^[!#$%&'*+.^_`|~0-9A-Za-z-]+$""")

        fun fromNetwork(network: JsonObject?): ParkGate? {
            val raw = network?.get("confirmation") as? JsonObject ?: return null
            val selector = raw.str("selector")
            val ready = raw.str("readySelector")
            val auto = raw["auto"] as? JsonObject
            val click = auto?.str("clickSelector").orEmpty()
            val check = auto?.str("checkSelector").orEmpty()
            val names = (raw["requiredCookies"] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty()
            if (selector.isBlank() || ready.isBlank() || click.isBlank() || names.isEmpty()) return null
            if (listOf(selector, ready, click, check).any { it.length > 1024 }) return null
            if (names.any { !cookieName.matches(it) }) return null
            return ParkGate(selector, ready, click, check, names.distinct())
        }
    }
}
