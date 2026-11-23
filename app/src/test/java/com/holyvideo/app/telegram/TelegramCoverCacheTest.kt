package com.holyvideo.app.telegram

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The resource card reads the same still-file cache as the playback list.
 * A missing file does not download a video and does not block the caller.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], application = android.app.Application::class)
class TelegramCoverCacheTest {
    @Test
    fun aCachedStillIsOnlyVisibleForItsOwnMessage() {
        val context = RuntimeEnvironment.getApplication()
        val client = TelegramClient.get(context)
        val root = TelegramThumbs.root(context.cacheDir)
        val session = TelegramThumbs.accountDir(root, "")
        val otherAccount = TelegramThumbs.accountDir(root, "other-account")
        val bytes = File(session, "cover-bytes.png")
        bytes.writeBytes(ByteArray(128) { 7 })
        val path = TelegramThumbs.publishStill(session, "100:7", "png", bytes)
        TelegramThumbs.publishStill(otherAccount, "55:1", "png", bytes)
        assertNotNull(path)
        assertEquals(path, client.cachedPreview("100:7"))
        assertNull(client.cachedPreview("100:9"))
        assertNull(client.cachedPreview("55:1"))
        var ready: String? = null
        client.watchCover("100:7") { ready = it }
        assertEquals(path, ready)
        var missed: String? = null
        val miss: (String) -> Unit = { missed = it }
        client.watchCover("100:9", miss)
        assertNull(missed)
        client.releaseCover("100:9", miss)
    }
}
