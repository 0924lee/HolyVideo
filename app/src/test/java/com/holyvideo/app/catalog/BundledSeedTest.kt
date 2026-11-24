package com.holyvideo.app.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BundledSeedTest {
    private val naimi = row(BundledSeed.idFor("naimi.json"))
    private val fx = row(BundledSeed.idFor("fxhmrw.json"))
    private val renamed = row("bundled:renamed", customName = "我的奶咪")
    private val refreshed = row("bundled:refreshed", refreshedAt = 20L)
    private val filed = row("bundled:copy", storedPath = "/data/imports/copy.json")
    private val imported = row("import:mine", sourceKind = "imported", customName = "自己的")

    @Test
    fun freshInstallHasNothingToSeed() {
        val plan = BundledSeed.retire(emptyList())
        assertTrue(plan.idle)
        assertTrue(plan.removeIds.isEmpty())
        assertTrue(plan.adoptIds.isEmpty())
    }

    @Test
    fun upgradeRemovesUntouchedVendorSeedsOnly() {
        val plan = BundledSeed.retire(listOf(naimi, fx, renamed, refreshed, filed, imported))
        assertEquals(setOf(naimi.id, fx.id), plan.removeIds)
        assertEquals(setOf(renamed.id, refreshed.id, filed.id), plan.adoptIds)
        assertFalse(plan.removeIds.contains(imported.id))
        assertFalse(plan.adoptIds.contains(imported.id))
        assertFalse(plan.removeIds.contains(renamed.id))
        assertFalse(plan.removeIds.contains(refreshed.id))
    }

    @Test
    fun preferredCatalogUsesARemainingUserCatalogNamedNaimi() {
        val fxOnly = listOf(CatalogChoice(fx.id, "FXHMRW", "fxhmrw.json", false))
        assertEquals(BundledSeed.ALL, BundledSeed.preferredId(fxOnly))
        assertEquals(
            fx.id,
            BundledSeed.preferredId(listOf(CatalogChoice(fx.id, "FXHMRW", "fxhmrw.json", true))),
        )
        assertEquals(
            naimi.id,
            BundledSeed.preferredId(fxOnly + CatalogChoice(naimi.id, "奶咪", "naimi.json", false)),
        )
        assertEquals(BundledSeed.ALL, BundledSeed.preferredId(emptyList()))
        assertEquals(
            BundledSeed.ALL,
            BundledSeed.preferredId(listOf(CatalogChoice("import:1", "自己的", "videos.json", false))),
        )
    }

    private fun row(
        id: String,
        sourceKind: String = "bundled",
        customName: String = "",
        refreshedAt: Long = 0L,
        storedPath: String = "",
    ) = InstalledCatalog(id, sourceKind, customName, refreshedAt, storedPath)
}
