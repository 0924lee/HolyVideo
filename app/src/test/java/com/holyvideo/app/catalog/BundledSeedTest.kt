package com.holyvideo.app.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BundledSeedTest {
    private val naimi = BundledSeed.idFor("naimi.json")
    private val fx = BundledSeed.idFor("fxhmrw.json")
    private val sample = BundledSeed.idFor("示例.json")
    private val shipped = setOf(naimi, fx)

    @Test
    fun removalIsRememberedAndDoesNotRestoreOnLaterLaunches() {
        val afterRemoval = BundledSeed.plan(
            shippedIds = shipped,
            existingBundledIds = setOf(fx),
            dismissedIds = setOf(naimi),
            signatureMatches = true,
        )
        assertTrue(afterRemoval.idle)
        assertFalse(afterRemoval.upsertIds.contains(naimi))

        val afterUpgrade = BundledSeed.plan(
            shippedIds = shipped,
            existingBundledIds = setOf(fx),
            dismissedIds = setOf(naimi),
            signatureMatches = false,
        )
        assertEquals(setOf(fx), afterUpgrade.upsertIds)
        assertFalse(afterUpgrade.upsertIds.contains(naimi))
        assertTrue(afterUpgrade.purgePlayablesFor.isEmpty())
    }

    @Test
    fun droppedExampleIsRemovedAndNotShippedAgain() {
        val plan = BundledSeed.plan(
            shippedIds = shipped,
            existingBundledIds = shipped + sample,
            dismissedIds = emptySet(),
            signatureMatches = false,
        )
        assertEquals(setOf(sample), plan.removeIds)
        assertEquals(setOf(sample), plan.purgePlayablesFor)
        assertEquals(shipped, plan.upsertIds)
        assertFalse(plan.upsertIds.contains(sample))
    }

    @Test
    fun dismissingEveryBuiltInLeavesTheLibraryEmptyOfBundles() {
        val plan = BundledSeed.plan(
            shippedIds = shipped,
            existingBundledIds = emptySet(),
            dismissedIds = shipped,
            signatureMatches = true,
        )
        assertTrue(plan.idle)
    }

    @Test
    fun preferredCatalogSkipsRemovedNaimi() {
        val fxOnly = listOf(CatalogChoice(fx, "FXHMRW", "fxhmrw.json", true))
        assertEquals(fx, BundledSeed.preferredId(fxOnly))
        assertEquals(naimi, BundledSeed.preferredId(
            fxOnly + CatalogChoice(naimi, "奶咪", "naimi.json", true),
        ))
        assertEquals(BundledSeed.ALL, BundledSeed.preferredId(emptyList()))
        assertEquals(
            BundledSeed.ALL,
            BundledSeed.preferredId(listOf(CatalogChoice("import:1", "自己的", "videos.json", false))),
        )
    }
}