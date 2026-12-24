package com.holyvideo.app.cms

import org.junit.Assert.assertEquals
import org.junit.Test

class HostBusinessCmsImportComparisonTest {
    private val existing = listOf(
        CmsCardSeed("old-1", "https://a.example/api.php", "甲站", ""),
        CmsCardSeed("old-2", "https://b.example/api.php", "乙站", "我的乙站"),
        CmsCardSeed("old-3", "", "空", ""),
    )
    private val sites = listOf(
        SubscriptionSite("a", "甲站新名", "https://a.example/api.php", "a.example"),
        SubscriptionSite("c", "新站", "https://c.example/api.php", "C Example!"),
        SubscriptionSite("d", "再来", "https://d.example/api.php", "c.example"),
        SubscriptionSite("e", "再用", "https://e.example/api.php", "c.example"),
    )
    private val taken = setOf("taken-0", "maccms.c-example", "maccms.c-example.2")

    @Test
    fun importPlanMissingNewIdAndHashMatchLegacy() {
        assertEquals(CmsImportPlan.planLegacy(existing, sites, taken), CmsImportPlan.plan(existing, sites, taken))
        assertEquals(CmsImportPlan.planLegacy(emptyList(), sites, emptySet()), CmsImportPlan.plan(emptyList(), sites, emptySet()))
        val listed = setOf("https://a.example/api.php")
        assertEquals(CmsImportPlan.missingLegacy(existing, listed), CmsImportPlan.missing(existing, listed))
        assertEquals(CmsImportPlan.missingLegacy(existing, emptySet()), CmsImportPlan.missing(existing, emptySet()))

        val legacyTaken = taken.toMutableSet()
        val nativeTaken = taken.toMutableSet()
        val hosts = listOf("New Site!", "new site!", "NEW SITE!", "c.example", "c.example", "c.example", "", "站点/一")
        val apis = listOf("https://x/api.php", "https://y/api.php", "https://z/api.php", "https://a", "https://b", "https://c", "https://d", "https://e")
        hosts.forEachIndexed { index, host ->
            val api = apis.getOrElse(index) { "https://$index" }
            assertEquals(
                CmsImportPlan.newIdLegacy(host, api, legacyTaken),
                CmsImportPlan.newId(host, api, nativeTaken),
            )
            assertEquals(legacyTaken, nativeTaken)
        }
        val apisForHash = listOf("", "https://a", "https://a.example/api.php", "中文/路径", "a")
        apisForHash.forEach { api ->
            assertEquals(CmsImportPlan.shortHashLegacy(api), CmsImportPlan.shortHash(api))
        }
    }
}
