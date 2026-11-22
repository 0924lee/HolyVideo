package com.holyvideo.app.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DocumentSaveTest {
    @Test
    fun debugLogAndPlaylistBothSaveAsLocalDocuments() {
        assertEquals("local-document", DocumentSave.DELIVERY)
        assertEquals("text/plain", DocumentSave.DEBUG_LOG_MIME)
        assertTrue(DocumentSave.DEBUG_LOG_NAME.endsWith(".txt"))
        assertEquals("application/zip", DocumentSave.PLAYLIST_MIME)
        assertTrue(DocumentSave.PLAYLIST_NAME.endsWith(".zip"))
        val feed = source("FeedActivity.kt")
        val library = source("LibraryActivity.kt")
        assertTrue(feed.contains("CreateDocument(DocumentSave.DEBUG_LOG_MIME)"))
        assertTrue(feed.contains("DocumentSave.DEBUG_LOG_NAME"))
        assertFalse(feed.contains("ACTION_SEND"))
        assertFalse(feed.contains("createChooser"))
        assertTrue(library.contains("CreateDocument(DocumentSave.PLAYLIST_MIME)"))
        assertTrue(library.contains("DocumentSave.PLAYLIST_NAME"))
    }

    @Test
    fun savedMessageNamesTheRelativePath() {
        assertEquals(
            "Download/holyvideo-debug-log.txt",
            DocumentSave.locationLabel("primary:Download/holyvideo-debug-log.txt"),
        )
        assertEquals(
            "已保存到 Download/holyvideo-debug-log.txt",
            DocumentSave.savedMessage("primary%3ADownload%2Fholyvideo-debug-log.txt"),
        )
    }

    private fun source(name: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val nested = File(current, "app/src/main/java")
            val local = File(current, "src/main/java")
            val root = when {
                nested.isDirectory -> nested
                local.isDirectory -> local
                else -> null
            }
            if (root != null) {
                val found = root.walkTopDown().firstOrNull { it.isFile && it.name == name }
                if (found != null) return found.readText()
            }
            dir = current.parentFile
        }
        error("$name not found from ${System.getProperty("user.dir")}")
    }
}
