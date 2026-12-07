package com.holyvideo.app.park

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.io.File
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

data class ParkCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String,
    val expiresAt: Long,
    val secure: Boolean,
)

/**
 * One cookie jar per source key. Native HTTP and the browser fallback both
 * read this partition, so two sites never share a login.
 */
class ParkCookies(private val root: File) {
    private val jars = ConcurrentHashMap<String, MutableList<ParkCookie>>()

    fun header(source: String, url: String): String {
        return matching(source, url).joinToString("; ") { "${it.name}=${it.value}" }
    }

    fun get(source: String, url: String): Map<String, String> {
        return matching(source, url).associate { it.name to it.value }
    }

    fun set(source: String, url: String, values: Map<String, String>) {
        if (values.isEmpty()) return
        val host = hostOf(url)
        if (host.isBlank()) return
        val secure = url.startsWith("https://")
        val list = load(source)
        values.forEach { (name, value) ->
            if (name.isBlank()) return@forEach
            list.removeAll { it.name == name && sameSite(it.domain, host) }
            list += ParkCookie(name, value, host, "/", 0L, secure)
        }
        save(source, list)
    }

    fun clear(source: String, url: String) {
        val host = hostOf(url)
        val list = load(source)
        list.removeAll { host.isBlank() || sameSite(it.domain, host) || sameSite(host, it.domain) }
        save(source, list)
    }

    fun storeSetCookie(source: String, url: String, raw: String) {
        val cookie = parseSetCookie(url, raw) ?: return
        val list = load(source)
        list.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
        if (cookie.expiresAt <= 0L || cookie.expiresAt > System.currentTimeMillis()) list += cookie
        save(source, list)
    }

    fun importHeader(source: String, url: String, header: String) {
        if (header.isBlank()) return
        val values = linkedMapOf<String, String>()
        header.split(";").forEach { part ->
            val pieces = part.trim().split("=", limit = 2)
            if (pieces.size == 2 && pieces[0].isNotBlank()) values[pieces[0].trim()] = pieces[1].trim()
        }
        set(source, url, values)
    }

    fun forget(source: String) {
        jars.remove(source)
        file(source).delete()
    }

    private fun matching(source: String, url: String): List<ParkCookie> {
        val host = hostOf(url)
        val path = pathOf(url).ifBlank { "/" }
        val https = url.startsWith("https://")
        val now = System.currentTimeMillis()
        return load(source).filter { cookie ->
            (cookie.expiresAt <= 0L || cookie.expiresAt > now) &&
                (!cookie.secure || https) &&
                sameSite(cookie.domain, host) &&
                path.startsWith(cookie.path.ifBlank { "/" })
        }
    }

    private fun load(source: String): MutableList<ParkCookie> {
        return jars.getOrPut(source) {
            val stored = file(source)
            if (!stored.isFile) return@getOrPut mutableListOf()
            runCatching {
                val array = Json.parseToJsonElement(stored.readText()).let { it as? JsonArray } ?: return@runCatching mutableListOf()
                array.mapNotNull { row ->
                    val obj = row.jsonObject
                    ParkCookie(
                        name = obj.str("name"),
                        value = obj.str("value"),
                        domain = obj.str("domain"),
                        path = obj.str("path").ifBlank { "/" },
                        expiresAt = runCatching { obj["expiresAt"]!!.jsonPrimitive.long }.getOrDefault(0L),
                        secure = obj.str("secure") == "true",
                    )
                }.filter { it.name.isNotBlank() && it.domain.isNotBlank() }.toMutableList()
            }.getOrDefault(mutableListOf())
        }
    }

    private fun save(source: String, list: MutableList<ParkCookie>) {
        jars[source] = list
        val file = file(source)
        file.parentFile?.mkdirs()
        val json = buildJsonArray {
            list.forEach { cookie ->
                add(
                    buildJsonObject {
                        put("name", cookie.name)
                        put("value", cookie.value)
                        put("domain", cookie.domain)
                        put("path", cookie.path)
                        put("expiresAt", cookie.expiresAt)
                        put("secure", cookie.secure)
                    },
                )
            }
        }
        file.writeText(json.toString())
    }

    private fun file(source: String): File = File(root, source.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")

    companion object {
        fun hostOf(url: String): String = runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("")

        fun pathOf(url: String): String = runCatching { URI(url).path.orEmpty() }.getOrDefault("/")

        fun sameSite(domain: String, host: String): Boolean {
            val left = domain.trim().trimStart('.').lowercase()
            val right = host.trim().lowercase()
            if (left.isBlank() || right.isBlank()) return false
            return right == left || right.endsWith(".$left")
        }

        fun parseSetCookie(url: String, raw: String): ParkCookie? {
            val parts = raw.split(";")
            val pair = parts.firstOrNull()?.trim().orEmpty().split("=", limit = 2)
            if (pair.size < 2 || pair[0].isBlank()) return null
            var domain = hostOf(url)
            var path = "/"
            var expires = 0L
            var secure = url.startsWith("https://")
            parts.drop(1).forEach { attr ->
                val text = attr.trim()
                val lower = text.lowercase()
                when {
                    lower.startsWith("domain=") -> domain = text.substringAfter("=").trim().trimStart('.').lowercase()
                    lower.startsWith("path=") -> path = text.substringAfter("=").trim().ifBlank { "/" }
                    lower.startsWith("max-age=") -> {
                        val seconds = text.substringAfter("=").trim().toLongOrNull() ?: return@forEach
                        if (seconds <= 0L) expires = 1L else expires = System.currentTimeMillis() + seconds * 1000L
                    }
                    lower == "secure" -> secure = true
                }
            }
            if (domain.isBlank()) return null
            return ParkCookie(pair[0].trim(), pair[1].trim(), domain, path, expires, secure)
        }
    }
}

/**
 * The browser cookie jar and the per-source jar stay in step. Playback and
 * native requests read the same clearance the page just obtained.
 */
internal object ParkSessionCookies {
    @Volatile
    private var jar: ParkCookies? = null

    fun bind(cookies: ParkCookies) {
        jar = cookies
    }

    fun header(source: String, url: String): String = jar?.header(source, url).orEmpty()

    fun capture(source: String, url: String) {
        if (!url.startsWith("http")) return
        val web = runCatching { android.webkit.CookieManager.getInstance().getCookie(url) }.getOrNull().orEmpty()
        if (web.isNotBlank()) jar?.importHeader(source, url, web)
    }

    fun apply(source: String, url: String) {
        val header = header(source, url)
        if (header.isBlank() || !url.startsWith("http")) return
        val manager = runCatching { android.webkit.CookieManager.getInstance() }.getOrNull() ?: return
        header.split(";").map { it.trim() }.filter { it.contains("=") }.forEach { pair ->
            manager.setCookie(url, "$pair; Path=/")
        }
        manager.flush()
    }

    fun combined(source: String, url: String): String {
        val stored = header(source, url)
        val web = runCatching { android.webkit.CookieManager.getInstance().getCookie(url) }.getOrNull().orEmpty()
        if (stored.isBlank()) return web
        if (web.isBlank()) return stored
        val names = stored.split(";").map { it.substringBefore("=").trim() }.toSet()
        val extra = web.split(";").map { it.trim() }.filter { piece ->
            piece.contains("=") && piece.substringBefore("=").trim() !in names
        }
        return (listOf(stored) + extra).filter { it.isNotBlank() }.joinToString("; ")
    }
}
