package com.holyvideo.app.plugin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SourceImportLandingTest {
    @Test
    fun deepLinkSwitchesToResourcesBeforePreview() {
        val activity = text("app/src/main/java/com/holyvideo/app/ui/FeedActivity.kt")
        val start = activity.indexOf("private fun consumeImportLink(")
        val body = activity.substring(start, activity.indexOf("incoming.data = null", start))
        val place = body.indexOf("showPlace(ShellPlace(MainTab.Resources)")
        val preview = body.indexOf("libraryModel.previewSubscriptionUrl(")
        assertTrue(place >= 0)
        assertTrue(preview > place)
        // Cold start and running app both go through consumeImportLink.
        assertTrue(activity.contains("consumeImportLink(intent)"))
        val newIntent = activity.indexOf("override fun onNewIntent(")
        assertTrue(activity.indexOf("consumeImportLink(intent)", newIntent) > newIntent)
    }

    @Test
    fun sheetLivesAboveResidentBar() {
        val layout = text("app/src/main/res/layout/activity_feed.xml")
        assertTrue(layout.contains("@+id/sourceImportHost"))
        assertTrue(layout.indexOf("@+id/sourceImportHost") > layout.indexOf("@+id/playBar"))
        val activity = text("app/src/main/java/com/holyvideo/app/ui/FeedActivity.kt")
        assertTrue(activity.contains("host.translationZ = 9f"))
        assertTrue(activity.contains("binding.playBar.translationZ = 1f"))
        assertTrue(activity.contains("SourceImportSheetHost("))
        val shell = text("app/src/main/java/com/holyvideo/app/ui/compose/AppShell.kt")
        assertFalse(shell.contains("SourceImportSheetHost("))
    }

    private fun text(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(8) {
            val current = dir ?: return@repeat
            val found = File(current, relative)
            if (found.exists()) return found.readText()
            dir = current.parentFile
        }
        error("$relative not found")
    }
}
