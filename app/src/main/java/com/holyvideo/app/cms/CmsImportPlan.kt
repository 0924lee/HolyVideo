package com.holyvideo.app.cms

import java.security.MessageDigest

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
    fun plan(existing: List<CmsCardSeed>, sites: List<SubscriptionSite>, takenIds: Set<String>): List<CmsWrite> {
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
                val id = newId(site.host, site.api, taken)
                CmsWrite.Insert(id, site)
            }
        }
    }

    fun missing(existing: List<CmsCardSeed>, listedApis: Set<String>): List<CmsCardSeed> {
        return existing.filter { it.api.isNotBlank() && it.api !in listedApis }
    }

    fun newId(host: String, api: String, taken: MutableSet<String>): String {
        val safeHost = host.lowercase().replace(Regex("[^a-z0-9.-]"), "-").trim('-').ifBlank { "site" }
        val base = "maccms.$safeHost"
        if (base !in taken) {
            taken += base
            return base
        }
        val hashed = "$base.${shortHash(api)}"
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

    fun shortHash(api: String): String {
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
