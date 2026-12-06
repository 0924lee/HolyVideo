package com.holyvideo.app.park

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI

internal object ParkDomains {
    private val multi = setOf(
        "co.jp", "ne.jp", "or.jp", "com.cn", "net.cn", "org.cn", "com.tw", "net.tw",
        "com.hk", "co.kr", "co.uk", "com.au", "com.br",
    )

    fun registrable(host: String): String {
        val clean = host.lowercase().trimEnd('.')
        if (clean.isEmpty() || clean.contains(':') || clean.matches(Regex("""\d{1,3}(\.\d{1,3}){3}"""))) return clean
        val parts = clean.split('.')
        if (parts.size <= 2) return clean
        val lastTwo = parts.takeLast(2).joinToString(".")
        val keep = if (lastTwo in multi) 3 else 2
        return parts.takeLast(keep).joinToString(".")
    }

    fun hostIn(host: String, domains: Collection<String>): Boolean {
        val clean = host.lowercase()
        return domains.any { domain ->
            val needle = domain.lowercase()
            needle.isNotEmpty() && (clean == needle || clean.endsWith(".$needle"))
        }
    }

    fun publicHost(host: String): Boolean {
        val clean = host.lowercase()
        if (!clean.matches(Regex("""^[a-z0-9](?:[a-z0-9._-]*[a-z0-9])?\.[a-z]{2,}$"""))) return false
        if (clean.split('.').any { it.isEmpty() || it.startsWith('-') || it.endsWith('-') }) return false
        return clean != "localhost" && !clean.endsWith(".localhost") && !clean.endsWith(".local")
    }

    fun declared(manifest: JsonObject): List<String> {
        val explicit = manifest["domains"] as? kotlinx.serialization.json.JsonArray
        if (explicit != null && explicit.isNotEmpty()) {
            return explicit.map { it.jsonPrimitive.content.lowercase().trim() }.filter { it.isNotEmpty() }.distinct()
        }
        val network = manifest["network"] as? JsonObject
        val account = manifest["account"] as? JsonObject
        val urls = listOf(
            manifest.str("homepage"),
            network?.str("origin").orEmpty(),
            account?.str("cookieUrl").orEmpty(),
            account?.str("loginUrl").orEmpty(),
        )
        return urls.mapNotNull { url ->
            val host = runCatching { URI(url).host }.getOrNull().orEmpty()
            host.takeIf { it.isNotEmpty() }?.let { registrable(it) }
        }.distinct()
    }

    fun httpsPort(uri: URI): Int = if (uri.port == -1) 443 else uri.port
}
