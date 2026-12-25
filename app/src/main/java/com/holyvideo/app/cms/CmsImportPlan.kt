package com.holyvideo.app.cms

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.cmsCardSeedJson
import com.holyvideo.app.business.expectJsonArray
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.subscriptionSiteJson
import com.holyvideo.app.business.toCmsCardSeed
import com.holyvideo.app.business.toCmsWrite
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.MessageDigest
import com.holyvideo.app.business.HostBusinessCaller

data class CmsCardSeed(
    val id: String,
    val api: String,
    val name: String,
    val customName: String,
)

sealed class CmsWrite {
    abstract val site: SubscriptionSite

    data class Insert(val id: String, override val site: SubscriptionSite) : CmsWrite()
    data class Update(
        val id: String,
        override val site: SubscriptionSite,
        val keepName: Boolean,
        val previousName: String,
    ) : CmsWrite()
}

/**
 * Merges a subscription by canonical API. Display names never select an existing card.
 * Cards that are missing from the new list stay.
 */
object CmsImportPlan {
    fun plan(existing: List<CmsCardSeed>, sites: List<SubscriptionSite>, takenIds: Set<String>, caller: HostBusinessCaller = HostBusinessNative): List<CmsWrite> {
        when (val result = caller.call("cmsImport.plan", buildJsonObject {
            put("existing", buildJsonArray { existing.forEach { add(cmsCardSeedJson(it)) } })
            put("sites", buildJsonArray { sites.forEach { add(subscriptionSiteJson(it)) } })
            put("takenIds", buildJsonArray { takenIds.forEach { add(JsonPrimitive(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsImport.plan") { data ->
                    expectJsonArray(data, "cmsImport.plan").map { toCmsWrite(it) }
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return planLegacy(existing, sites, takenIds)
    }

    internal fun planLegacy(existing: List<CmsCardSeed>, sites: List<SubscriptionSite>, takenIds: Set<String>): List<CmsWrite> {
        val byApi = existing.associateBy { it.api }
        val taken = takenIds.toMutableSet()
        return sites.map { site ->
            val match = byApi[site.api]
            if (match != null) {
                CmsWrite.Update(
                    id = match.id,
                    site = site,
                    keepName = match.customName.isNotBlank(),
                    previousName = match.name,
                )
            } else {
                val id = newIdLegacy(site.host, site.api, taken)
                CmsWrite.Insert(id, site)
            }
        }
    }

    fun missing(existing: List<CmsCardSeed>, listedApis: Set<String>, caller: HostBusinessCaller = HostBusinessNative): List<CmsCardSeed> {
        when (val result = caller.call("cmsImport.missing", buildJsonObject {
            put("existing", buildJsonArray { existing.forEach { add(cmsCardSeedJson(it)) } })
            put("listedApis", buildJsonArray { listedApis.forEach { add(JsonPrimitive(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsImport.missing") { data ->
                    expectJsonArray(data, "cmsImport.missing").map { toCmsCardSeed(it) }
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return missingLegacy(existing, listedApis)
    }

    internal fun missingLegacy(existing: List<CmsCardSeed>, listedApis: Set<String>): List<CmsCardSeed> {
        return existing.filter { it.api.isNotBlank() && it.api !in listedApis }
    }

    fun newId(host: String, api: String, taken: MutableSet<String>, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("cmsImport.newId", buildJsonObject {
            put("host", host)
            put("api", api)
            put("taken", buildJsonArray { taken.forEach { add(JsonPrimitive(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsImport.newId") { data ->
                    val id = expectStringValue(data, "cmsImport.newId")
                    if (id.isBlank() || id in taken) invalidShape("cmsImport.newId=$id")
                    id
                }
                if (mapped.isSuccess) {
                    val id = mapped.getOrThrow()
                    taken += id
                    return id
                }
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return newIdLegacy(host, api, taken)
    }

    internal fun newIdLegacy(host: String, api: String, taken: MutableSet<String>): String {
        val safeHost = host.lowercase().replace(Regex("[^a-z0-9.-]"), "-").trim('-').ifBlank { "site" }
        val base = "maccms.$safeHost"
        if (base !in taken) {
            taken += base
            return base
        }
        val hashed = "$base.${shortHashLegacy(api)}"
        if (hashed !in taken) {
            taken += hashed
            return hashed
        }
        var suffix = 2
        while ("$hashed.$suffix" in taken) suffix += 1
        val id = "$hashed.$suffix"
        taken += id
        return id
    }

    fun shortHash(api: String, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("cmsImport.shortHash", buildJsonObject { put("api", api) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsImport.shortHash") { data ->
                    val hash = expectStringValue(data, "cmsImport.shortHash")
                    if (!hash.matches(Regex("[0-9a-f]{8}"))) invalidShape("cmsImport.shortHash=$hash")
                    hash
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return shortHashLegacy(api)
    }

    internal fun shortHashLegacy(api: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(api.toByteArray(Charsets.UTF_8))
        return digest.take(4).joinToString("") { "%02x".format(it) }
    }
}

object CmsCardCopy {
    fun subtitle(host: String): String = "订阅 · ${host.ifBlank { "未知站点" }}"

    fun stats(categoryCount: Int): String = if (categoryCount > 0) "$categoryCount 个分类" else "可搜索·可分类"

    fun needsCover(coverUrl: String, previews: Boolean): Boolean = previews && coverUrl.isBlank()
}

object CmsPlayRoute {
    const val PLATFORM = "maccms"

    fun opensSource(platform: String): Boolean = platform == PLATFORM || platform == "plugin" || platform == "park"
}

object CmsProgress {
    fun key(catalogId: String, vodId: String, line: String, episode: Int): String {
        return "cms\u001f$catalogId\u001f$vodId\u001f$line\u001f$episode"
    }

    fun lineMemory(catalogId: String, vodId: String): String = "$catalogId\u001f$vodId"
}
