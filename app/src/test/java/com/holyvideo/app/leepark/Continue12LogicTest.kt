package com.holyvideo.app.leepark

import android.content.Context
import com.hentaipark.hentai_park.HpsecVerifier
import com.hentaipark.hentai_park.PrivateKeyVault
import com.hentaipark.hentai_park.StorageKeyPolicy
import com.hentaipark.hentai_park.readLegacyPrivateStorageKey
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Continue12LogicTest {
    @get:Rule
    val temp = TemporaryFolder()

    private class MemoryVault(var value: String? = null) : PrivateKeyVault {
        override fun read(): String? = value
        override fun write(value: String) { this.value = value }
    }

    private fun key(seed: Int): ByteArray = ByteArray(32) { i -> ((seed * 31 + i) % 251).toByte() }

    private fun writeHpsec(file: File, plaintext: String, key: ByteArray, nonce: ByteArray? = null) {
        val aad = HpsecVerifier.context(file) ?: error("no context for $file")
        val iv = nonce ?: ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val body = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        file.parentFile?.mkdirs()
        file.writeBytes("HPSEC001".toByteArray(Charsets.US_ASCII) + iv + body)
    }

    @Before
    fun clearLegacyFallback() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences(StorageKeyPolicy.LEGACY_FALLBACK_PREFERENCES, Context.MODE_PRIVATE)
            .edit().clear().commit()
        File(context.dataDir, "shared_prefs/${StorageKeyPolicy.LEGACY_ENCRYPTED_PREFERENCES}.xml").delete()
    }

    @Test
    fun freshInstallGeneratesAndVerifiesNewKey() {
        val vault = MemoryVault(null)
        val generated = key(7)
        var calls = 0
        val root = File(temp.root, "park")
        val resolved = StorageKeyPolicy.resolve(vault, null, root, generate = { calls++; generated })
        assertEquals(1, calls)
        assertArrayEquals(generated, resolved)
        assertEquals(StorageKeyPolicy.encode(generated), vault.value)
        // 第二次启动（已有密钥且无旧密钥）沿用已存密钥，不再生成
        val again = StorageKeyPolicy.resolve(vault, null, root, generate = { calls++; key(9) })
        assertEquals(1, calls)
        assertArrayEquals(generated, again)
    }

    @Test
    fun legacyFallbackKeyIsReadOnlyAndMigratedWhenVaultEmpty() {
        val context = RuntimeEnvironment.getApplication()
        val oldKey = key(11)
        val prefs = context.getSharedPreferences(StorageKeyPolicy.LEGACY_FALLBACK_PREFERENCES, Context.MODE_PRIVATE)
        assertTrue(prefs.edit().putString(StorageKeyPolicy.KEY_NAME, StorageKeyPolicy.encode(oldKey)).commit())
        val read = readLegacyPrivateStorageKey(context)
        assertArrayEquals(oldKey, read)

        val vault = MemoryVault(null)
        val root = File(temp.root, "park")
        val chosen = StorageKeyPolicy.resolve(vault, read, root)
        assertArrayEquals(oldKey, chosen)
        assertEquals(StorageKeyPolicy.encode(oldKey), vault.value)
        // 旧存储只读，不删除/不修改
        assertEquals(
            StorageKeyPolicy.encode(oldKey),
            context.getSharedPreferences(StorageKeyPolicy.LEGACY_FALLBACK_PREFERENCES, Context.MODE_PRIVATE)
                .getString(StorageKeyPolicy.KEY_NAME, null),
        )
    }

    @Test
    fun storedVaultKeyPreferredUnlessOnlyLegacyDecryptsEncryptedFiles() {
        val storedKey = key(21)
        val legacyKey = key(22)
        val vault = MemoryVault(StorageKeyPolicy.encode(storedKey))
        val root = File(temp.root, "park")

        // 无 HPSEC001 文件时，已有 FlutterSecureStorage 密钥优先
        assertArrayEquals(storedKey, StorageKeyPolicy.resolve(vault, legacyKey, root))
        assertEquals(StorageKeyPolicy.encode(storedKey), vault.value)

        // 现有文件由 storedKey 加密：沿用 storedKey
        val storedFile = File(root, "source_state/stored.json")
        writeHpsec(storedFile, "{\"stored\":true}", storedKey)
        assertArrayEquals(storedKey, StorageKeyPolicy.resolve(vault, legacyKey, root))
        assertEquals(StorageKeyPolicy.encode(storedKey), vault.value)
        assertTrue(HpsecVerifier.authenticatesAllEncryptedFiles(root, storedKey))
        assertTrue(!HpsecVerifier.authenticatesAllEncryptedFiles(root, legacyKey))

        // 另一个场景：文件由旧密钥加密，已存新密钥无法认证而旧密钥可认证 -> 切换回旧密钥
        val legacyRoot = File(temp.root, "park-legacy")
        val legacyFile = File(legacyRoot, "source_state/nhentai.json")
        writeHpsec(legacyFile, "{\"state\":\"nhentai\"}", legacyKey)
        val switchVault = MemoryVault(StorageKeyPolicy.encode(storedKey))
        val switched = StorageKeyPolicy.resolve(switchVault, legacyKey, legacyRoot)
        assertArrayEquals(legacyKey, switched)
        assertEquals(StorageKeyPolicy.encode(legacyKey), switchVault.value)
        assertTrue(HpsecVerifier.shouldSwitchToLegacy(legacyRoot, storedKey, legacyKey))
    }

    @Test
    fun bothKeysFailOrLegacyCannotDecryptAllKeepsStoredKey() {
        val storedKey = key(31)
        val legacyKey = key(32)
        val unknownKey = key(33)

        val unknownRoot = File(temp.root, "park-unknown")
        writeHpsec(File(unknownRoot, "cookies/site.json"), "{}", unknownKey)
        val vault1 = MemoryVault(StorageKeyPolicy.encode(storedKey))
        // 两边都解不开：保持上游报错路径，不改写密钥、不生成新密钥
        assertArrayEquals(storedKey, StorageKeyPolicy.resolve(vault1, legacyKey, unknownRoot))
        assertEquals(StorageKeyPolicy.encode(storedKey), vault1.value)

        val mixedRoot = File(temp.root, "park-mixed")
        writeHpsec(File(mixedRoot, "source_state/old.json"), "{}", legacyKey)
        writeHpsec(File(mixedRoot, "cookies/new.json"), "{}", unknownKey)
        val vault2 = MemoryVault(StorageKeyPolicy.encode(storedKey))
        // 旧密钥只能解开部分文件：不满足“认证通过全部文件”，不得切回旧密钥
        assertArrayEquals(storedKey, StorageKeyPolicy.resolve(vault2, legacyKey, mixedRoot))
        assertEquals(StorageKeyPolicy.encode(storedKey), vault2.value)
        assertTrue(!HpsecVerifier.shouldSwitchToLegacy(mixedRoot, storedKey, legacyKey))
    }

    @Test
    fun malformedStoredKeyOnlyReplacedWhenLegacyAuthenticatesFiles() {
        val legacyKey = key(41)
        val emptyRoot = File(temp.root, "park-empty")
        val vault1 = MemoryVault("not-a-valid-key")
        try {
            StorageKeyPolicy.resolve(vault1, legacyKey, emptyRoot)
            fail("malformed stored key must not be silently replaced without legacy data")
        } catch (_: IllegalStateException) {
        }
        assertEquals("not-a-valid-key", vault1.value)

        val legacyRoot = File(temp.root, "park-legacy")
        writeHpsec(File(legacyRoot, "source_install.json"), "{}", legacyKey)
        val vault2 = MemoryVault("not-a-valid-key")
        assertArrayEquals(legacyKey, StorageKeyPolicy.resolve(vault2, legacyKey, legacyRoot))
        assertEquals(StorageKeyPolicy.encode(legacyKey), vault2.value)
    }

    @Test
    fun hpsecContextAndVerificationMatchPrivacyRs() {
        assertEquals("source_state/a.json", HpsecVerifier.context(File("/data/park/source_state/a.json")))
        assertEquals("cookies/c.json", HpsecVerifier.context(File("/data/park/cookies/c.json")))
        assertEquals("abcdef/ie0_ps1/x.json", HpsecVerifier.context(File("/data/park/cookie_jars/abcdef/ie0_ps1/x.json")))
        assertEquals("source_install_abc.json", HpsecVerifier.context(File("/data/park/source_withdraw_abc.done")))
        assertEquals("source_install.json", HpsecVerifier.context(File("/data/park/source_install.json")))
        assertEquals("source_state_x.json", HpsecVerifier.context(File("/data/park/source_state_x.json")))
        assertEquals("backup_restore.json", HpsecVerifier.context(File("/data/park/backup_restore.json")))
        assertEquals("park/pending_cookies.json", HpsecVerifier.context(File("/data/park/pending_cookies.json")))
        assertEquals(null, HpsecVerifier.context(File("/data/park/settings.json")))
        assertEquals(null, HpsecVerifier.context(File("/data/park/cookie_jars/abcdef/other.png")))

        val k = key(51)
        val file = File(temp.root, "park/cookie_jars/abcdef/ie0_ps1/cookies.json")
        writeHpsec(file, "{\"c\":1}", k)
        assertTrue(HpsecVerifier.verifyFile(file, k))
        assertTrue(!HpsecVerifier.verifyFile(file, key(52)))
        // 非 HPSEC001 的旧明文 JSON 不走解密校验
        val plain = File(temp.root, "park/source_state/plain.json")
        plain.parentFile?.mkdirs()
        plain.writeText("{}")
        assertTrue(HpsecVerifier.verifyFile(plain, k))
        // 候选文件枚举只遍历隐私文件（cookie_jars/<hex>/ie0_ps1、source_state、cookies 等）
        val found = HpsecVerifier.candidateFiles(File(temp.root, "park")).map { it.relativeTo(temp.root).path }.toSet()
        assertTrue(found.contains("park/cookie_jars/abcdef/ie0_ps1/cookies.json"))
        assertTrue(found.contains("park/source_state/plain.json"))
    }
}
