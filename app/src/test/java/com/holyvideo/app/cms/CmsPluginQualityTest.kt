package com.holyvideo.app.cms

import com.holyvideo.app.plugin.PluginPlayQuality
import com.holyvideo.app.plugin.PluginPlayResult
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsPluginQualityTest {
    @Test
    fun declaredMultiQualitiesBuildMenuAndSwitchUrl() {
        val play = PluginPlayResult(
            url = "https://cdn.example/720.m3u8",
            qualities = listOf(
                PluginPlayQuality("auto", "自动", "https://cdn.example/auto.m3u8", isAuto = true),
                PluginPlayQuality("720", "720P", "https://cdn.example/720.m3u8", isDefault = true),
                PluginPlayQuality("1080", "1080P", "https://cdn.example/1080.m3u8"),
            ),
        )
        assertEquals(listOf("auto", "720", "1080"), CmsPluginQualityPlan.menu(play.qualities).map { it.id })
        val byUrl = CmsPluginQualityPlan.select(play, null)
        assertEquals("720", byUrl.selectedId)
        assertEquals("https://cdn.example/720.m3u8", byUrl.url)
        val picked = CmsPluginQualityPlan.select(play, "1080")
        assertEquals("1080", picked.selectedId)
        assertEquals("https://cdn.example/1080.m3u8", picked.url)
        assertEquals("https://cdn.example/1080.m3u8", CmsPluginQualityPlan.apply(play, "1080").url)
        assertEquals("https://cdn.example/720.m3u8", CmsPluginQualityPlan.apply(play, "missing").url)
        // Unknown selection falls back to the default/auto match without clearing the menu.
        assertEquals(3, picked.options.size)
    }

    @Test
    fun noOrSingleDeclaredQualityKeepsExistingHlsPath() {
        val none = PluginPlayResult(url = "https://cdn.example/master.m3u8")
        assertTrue(CmsPluginQualityPlan.menu(none.qualities).isEmpty())
        val nonePick = CmsPluginQualityPlan.select(none, "1080")
        assertEquals("", nonePick.selectedId)
        assertEquals("https://cdn.example/master.m3u8", nonePick.url)
        assertTrue(nonePick.options.isEmpty())
        assertEquals(none, CmsPluginQualityPlan.apply(none, "1080"))

        val single = PluginPlayResult(
            url = "https://cdn.example/single.m3u8",
            qualities = listOf(PluginPlayQuality("hd", "1080P", "https://cdn.example/single.m3u8")),
        )
        assertTrue(CmsPluginQualityPlan.menu(single.qualities).isEmpty())
        assertEquals("https://cdn.example/single.m3u8", CmsPluginQualityPlan.apply(single, "hd").url)

        val unplayable = PluginPlayResult(
            url = "https://cdn.example/a.m3u8",
            qualities = listOf(
                PluginPlayQuality("one", "1", "https://cdn.example/a.m3u8"),
                PluginPlayQuality("two", "2", "http://cdn.example/b.m3u8"),
                PluginPlayQuality("three", "3", ""),
            ),
        )
        assertEquals(listOf("one"), CmsPluginQualityPlan.options(unplayable.qualities).map { it.id })
        assertTrue(CmsPluginQualityPlan.menu(unplayable.qualities).isEmpty())
    }

    @Test
    fun playerSwitchesDeclaredQualityAtTheSamePosition() {
        val model = source("app/src/main/java/com/holyvideo/app/cms/CmsPlayerViewModel.kt")
        val select = model.substringAfter("fun selectPluginQuality(").substringBefore("fun setSpeed")
        assertTrue(select.contains("val position = playback.position()"))
        assertTrue(select.contains("selectedPluginQualityId = qualityId"))
        assertTrue(select.contains("positionOverride = position"))
        assertTrue(select.contains("openCurrentOrRetry(loaded"))
        assertTrue(select.contains("beginOpen(keepWarmEpisode = loaded.episodeIndex)"))
        val open = model.substringAfter("private suspend fun openCurrent(").substringBefore("private fun prefetchAround")
        assertTrue(open.contains("CmsPluginQualityPlan.select(resolvedPlay, selectedPluginQualityId)"))
        assertTrue(open.contains("pluginQualities = choice.options"))
        assertTrue(open.contains("pluginQualityId = choice.selectedId"))
        assertTrue(model.contains("CmsPluginQualityPlan.apply(it, selectedPluginQualityId)"))
        val refresh = model.substringAfter("fun refreshClock()").substringBefore("private fun reconcileQuality")
        assertTrue(refresh.contains("CmsQualities.choices(positive)"))
        assertTrue(refresh.contains("reconcileQuality(positive)"))
        val screen = source("app/src/main/java/com/holyvideo/app/ui/compose/CmsPlayerScreen.kt")
        assertTrue(screen.contains("declared = state.pluginQualities"))
        assertTrue(screen.contains("model.selectPluginQuality(id)"))
        val sheet = screen.substringAfter("private fun CmsQualitySheet(")
        assertTrue(sheet.contains("if (declared.isNotEmpty())"))
        assertTrue(sheet.contains("CmsQualities.AUTO"))
        assertTrue(sheet.contains("CmsQualities.EMPTY"))
        assertTrue(sheet.contains("CmsQualities.label(height)"))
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
