package com.holyvideo.app.plugin

import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginCoverTest {
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
    private val spec = CoverCipherSpec("aes-128-cbc", "0123456789abcdef", "abcdef0123456789")

    @Test
    fun plainHttpsImagePassesWithoutADeclaredCipher() {
        assertTrue(PluginCover.allowed("https://images.example/a.jpg"))
        assertTrue(PluginCover.looksLikeImage(jpeg))
        val opened = PluginCover.reveal(jpeg, null)
        assertNotNull(opened)
        assertTrue(PluginCover.looksLikeImage(opened!!))
    }

    @Test
    fun declaredCiphertextOpensAndStillHasToLookLikeAnImage() {
        val sealed = encrypt(jpeg)
        assertFalse(PluginCover.looksLikeImage(sealed))
        val opened = PluginCover.reveal(sealed, spec)
        assertNotNull(opened)
        assertTrue(PluginCover.looksLikeImage(opened!!))
        assertNull(PluginCover.reveal(sealed, null))
        assertNull(PluginCover.reveal(byteArrayOf(1, 2, 3, 4), spec))
    }

    @Test
    fun cleartextAndPrivateHostsAreRejected() {
        assertFalse(PluginCover.allowed("http://images.example/a.jpg"))
        assertFalse(PluginCover.allowed("https://127.0.0.1/a.jpg"))
        assertFalse(PluginCover.allowed("https://10.1.2.3/a.jpg"))
        assertFalse(PluginCover.allowed("https://192.168.0.8/a.jpg"))
        assertEquals(-1, PluginCover.timeHttps("http://images.example/a.jpg", PluginWire {
            error("明文探测不该发出")
        }))
    }

    @Test
    fun oneKeyIsFetchedOnce() = runBlocking {
        var hits = 0
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val first = async {
            PluginCoverFlight.share("same") {
                hits += 1
                started.complete(Unit)
                release.await()
                jpeg
            }
        }
        started.await()
        val second = async {
            PluginCoverFlight.share("same") {
                hits += 1
                byteArrayOf(0)
            }
        }
        delay(30)
        release.complete(Unit)
        assertTrue(PluginCover.looksLikeImage(first.await()!!))
        assertTrue(PluginCover.looksLikeImage(second.await()!!))
        assertEquals(1, hits)
        val again = PluginCoverFlight.share("same") {
            hits += 1
            jpeg
        }
        assertEquals(2, hits)
        assertNotNull(again)
    }

    @Test
    fun probeJsonNeverBecomesThePrompt() {
        val note = PluginProbeText.summarize(
            """{"ok":true,"url":"https://cdn.example/line","items":[{"name":"raw"}]}""",
            3,
        )
        assertEquals("线路检测完成，共 3 条", note)
        assertFalse(note.contains("{"))
        assertFalse(note.contains("https://"))
        assertFalse(note.contains("cdn.example"))
        assertEquals("检测失败", PluginProbeText.summarize("""{"ok":false,"url":"https://cdn.example/line"}""", 1))
        assertEquals("镜像 1", PluginProbeText.label("https://cdn.example/mirror", 0, "镜像"))
    }

    private fun encrypt(bytes: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec("0123456789abcdef".toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec("abcdef0123456789".toByteArray(Charsets.UTF_8)),
        )
        return cipher.doFinal(bytes)
    }
}
