package com.holyvideo.app.cms

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File

class CmsDetailPrefetchTest {
    @Test
    fun visibleWarmCapsAtTwoConcurrent() = runBlocking {
        val inFlight = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val entered = CountDownLatch(CmsDetailPrefetch.LIMIT)
        val hold = CountDownLatch(1)
        val jobs = (0 until 5).map {
            async(Dispatchers.IO) {
                CmsDetailPrefetch.runVisible {
                    val now = inFlight.incrementAndGet()
                    peak.updateAndGet { current -> maxOf(current, now) }
                    entered.countDown()
                    assertTrue(hold.await(3, TimeUnit.SECONDS))
                    inFlight.decrementAndGet()
                }
            }
        }
        assertTrue(entered.await(3, TimeUnit.SECONDS))
        delay(80)
        assertTrue(peak.get() <= CmsDetailPrefetch.LIMIT)
        assertEquals(CmsDetailPrefetch.LIMIT, inFlight.get())
        hold.countDown()
        withTimeout(3_000) { jobs.awaitAll() }
        assertEquals(2, CmsDetailPrefetch.LIMIT)
    }

    @Test
    fun coverCellWarmsOnComposeAndDetailShowsPendingTitle() {
        val browse = source("app/src/main/java/com/holyvideo/app/ui/compose/CmsBrowseScreens.kt")
        val cover = slice(browse, "private fun CmsCoverCell(")
        assertTrue(cover.contains("CmsDetailPrefetch.runVisible"))
        assertTrue(cover.contains("warmDetail("))
        assertTrue(cover.contains("prefetchDetail("))
        assertTrue(cover.contains("LaunchedEffect(warmCatalog, pluginCatalog, item.vodId, item.stream)"))
        val detail = slice(browse, "fun CmsDetailScreen(")
        assertTrue(detail.contains("pendingTitle"))
        assertTrue(detail.contains("place.cmsTitle.trim()"))
        assertTrue(detail.contains("CatalogGlassCard"))
        assertTrue(detail.contains("textStyles.title2"))
        assertTrue(detail.contains("loading && shown == null"))
        assertTrue(detail.contains("if (shown != null)"))
        val prefetch = source("app/src/main/java/com/holyvideo/app/cms/CmsDetailPrefetch.kt")
        assertTrue(prefetch.contains("const val LIMIT = 2"))
        assertTrue(prefetch.contains("Semaphore(LIMIT)"))
        val plugin = source("app/src/main/java/com/holyvideo/app/plugin/PluginRepository.kt")
        assertTrue(plugin.contains("suspend fun warmDetail("))
        val cms = source("app/src/main/java/com/holyvideo/app/cms/CmsRepository.kt")
        assertTrue(cms.contains("suspend fun warmDetail("))
    }

    private fun slice(text: String, start: String): String {
        val from = text.indexOf(start)
        assertTrue("missing $start", from >= 0)
        val next = text.indexOf("\nprivate fun ", from + start.length)
        return text.substring(from, if (next < 0) text.length else next)
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val found = File(current, relative)
            if (found.isFile) return found.readText()
            dir = current.parentFile
        }
        error("$relative not found")
    }
}
