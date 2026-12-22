package com.hentaipark.hentai_park

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.math.BigInteger
import java.security.KeyStore
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import java.util.Calendar
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec
import javax.security.auth.x500.X500Principal

/**
 * 原 `flutter_secure_storage` 保险库的原生 Android 实现。
 *
 * 保留旧插件的数据文件、键前缀、KeyStore 别名、RSA 包装和 AES-GCM/CBC 密文格式，
 * 以便从旧版本升级时继续读取数据密钥、酒馆 API Key 和翻译 API Key；
 * 同时不再依赖 Flutter 引擎或任何 Flutter 插件 AAR。
 */
internal class NativeSecureStorage(context: Context) {
    private enum class CipherFormat { GCM, CBC }

    private enum class RsaMode { OAEP, PKCS1 }

    private data class WrappedKey(val pref: String, val format: CipherFormat)

    private val appContext: Context = context.applicationContext
    private val dataPrefs: SharedPreferences =
        appContext.getSharedPreferences(DATA_PREFS, Context.MODE_PRIVATE)
    private val keyPrefs: SharedPreferences =
        appContext.getSharedPreferences(KEY_PREFS, Context.MODE_PRIVATE)
    private val configPrefs: SharedPreferences =
        appContext.getSharedPreferences(CONFIG_PREFS, Context.MODE_PRIVATE)
    private val legacyConfigPrefs: SharedPreferences =
        appContext.getSharedPreferences(LEGACY_CONFIG_PREFS, Context.MODE_PRIVATE)
    private val secureRandom = SecureRandom()
    private val secretKey: SecretKey = loadOrCreateKey()

    fun addPrefixToKey(key: String): String = "${KEY_PREFIX}_$key"

    fun containsKey(key: String): Boolean = dataPrefs.contains(key)

    fun read(key: String): String? {
        val raw = dataPrefs.getString(key, null) ?: return null
        val bytes = Base64.decode(raw, Base64.DEFAULT)
        return String(decrypt(CipherFormat.GCM, secretKey, bytes), Charsets.UTF_8)
    }

    fun write(key: String, value: String) {
        val encrypted = encrypt(CipherFormat.GCM, secretKey, value.toByteArray(Charsets.UTF_8))
        dataPrefs.edit().putString(key, Base64.encodeToString(encrypted, Base64.DEFAULT)).apply()
    }

    fun delete(key: String) {
        dataPrefs.edit().remove(key).apply()
    }

    private fun prefixedEntries(): Map<String, String> {
        val prefix = "${KEY_PREFIX}_"
        return dataPrefs.all.entries.mapNotNull { (key, value) ->
            if (key.startsWith(prefix) && value is String) key to value else null
        }.toMap()
    }

    private fun loadOrCreateKey(): SecretKey {
        val entries = prefixedEntries()
        val candidates = listOf(
            WrappedKey(GCM_WRAPPED_KEY, CipherFormat.GCM),
            WrappedKey(GCM_LEGACY_WRAPPED_KEY, CipherFormat.GCM),
            WrappedKey(CBC_WRAPPED_KEY, CipherFormat.CBC),
        )
        val aliasModes = existingRsaModes()
        for (candidate in candidates) {
            val raw = keyPrefs.getString(candidate.pref, null) ?: continue
            val wrapped = runCatching { Base64.decode(raw, Base64.DEFAULT) }.getOrNull() ?: continue
            for (mode in aliasModes) {
                val key = runCatching { unwrapAes(wrapped, mode) }.getOrNull() ?: continue
                if (!validates(key, candidate.format, entries)) continue
                if (candidate.format == CipherFormat.GCM) {
                    if (candidate.pref == GCM_LEGACY_WRAPPED_KEY) {
                        keyPrefs.edit().putString(GCM_WRAPPED_KEY, raw).apply()
                    }
                    ensureAlgorithmMarkers()
                    return key
                }
                // 旧版 CBC 数据：迁移到当前 AES-GCM 格式后再使用。
                return migrateCbcToGcm(key, entries)
            }
        }
        if (entries.isNotEmpty()) {
            throw IllegalStateException("Unable to unlock existing secure storage entries")
        }
        // 全新安装：生成 AES 密钥并用 OAEP RSA 密钥包装，保持与旧插件当前默认格式一致。
        val aes = generateAesKey()
        val wrapped = wrapAes(aes, RsaMode.OAEP)
        keyPrefs.edit().putString(
            GCM_WRAPPED_KEY,
            Base64.encodeToString(wrapped, Base64.DEFAULT),
        ).apply()
        writeAlgorithmMarkers()
        return aes
    }

    private fun validates(key: SecretKey, format: CipherFormat, entries: Map<String, String>): Boolean {
        if (entries.isEmpty()) return true
        return entries.values.all { raw ->
            runCatching { decrypt(format, key, Base64.decode(raw, Base64.DEFAULT)) }.isSuccess
        }
    }

    private fun migrateCbcToGcm(oldKey: SecretKey, entries: Map<String, String>): SecretKey {
        val plaintexts = LinkedHashMap<String, String>(entries.size)
        for ((key, raw) in entries) {
            val plain = decrypt(CipherFormat.CBC, oldKey, Base64.decode(raw, Base64.DEFAULT))
            plaintexts[key] = String(plain, Charsets.UTF_8)
        }
        val newKey = generateAesKey()
        val wrapped = wrapAes(newKey, RsaMode.OAEP)
        keyPrefs.edit().putString(
            GCM_WRAPPED_KEY,
            Base64.encodeToString(wrapped, Base64.DEFAULT),
        ).apply()
        if (plaintexts.isNotEmpty()) {
            val editor = dataPrefs.edit()
            for ((key, plain) in plaintexts) {
                val encrypted = encrypt(CipherFormat.GCM, newKey, plain.toByteArray(Charsets.UTF_8))
                editor.putString(key, Base64.encodeToString(encrypted, Base64.DEFAULT))
            }
            editor.commit()
        }
        writeAlgorithmMarkers()
        return newKey
    }

    private fun existingRsaModes(): List<RsaMode> {
        val keyStore = runCatching {
            KeyStore.getInstance(KEYSTORE).apply { load(null) }
        }.getOrNull() ?: return emptyList()
        return listOf(RsaMode.OAEP, RsaMode.PKCS1).filter { mode ->
            val alias = rsaAlias(mode)
            val key = runCatching { keyStore.getKey(alias, null) }.getOrNull()
            key is PrivateKey && runCatching { keyStore.getCertificate(alias) }.getOrNull() != null
        }
    }

    private fun rsaAlias(mode: RsaMode): String = appContext.packageName + when (mode) {
        RsaMode.OAEP -> ".FlutterSecureStoragePluginKeyOAEP"
        RsaMode.PKCS1 -> ".FlutterSecureStoragePluginKey"
    }

    private fun ensureRsaKey(mode: RsaMode) {
        val alias = rsaAlias(mode)
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        val existing = runCatching { keyStore.getKey(alias, null) }.getOrNull()
        if (existing is PrivateKey && runCatching { keyStore.getCertificate(alias) }.getOrNull() != null) {
            return
        }
        val start = Calendar.getInstance()
        val end = Calendar.getInstance().apply { add(Calendar.YEAR, 25) }
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setCertificateSubject(X500Principal("CN=$alias"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setBlockModes(KeyProperties.BLOCK_MODE_ECB)
            .setEncryptionPaddings(
                if (mode == RsaMode.OAEP) KeyProperties.ENCRYPTION_PADDING_RSA_OAEP
                else KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1,
            )
            .setCertificateSerialNumber(BigInteger.valueOf(1))
            .setCertificateNotBefore(start.time)
            .setCertificateNotAfter(end.time)
            .build()
        KeyPairGenerator.getInstance("RSA", KEYSTORE).apply {
            initialize(spec)
            generateKeyPair()
        }
    }

    private fun rsaCipher(mode: RsaMode): Cipher {
        val transformation = if (mode == RsaMode.OAEP) "RSA/ECB/OAEPPadding" else "RSA/ECB/PKCS1Padding"
        return runCatching { Cipher.getInstance(transformation, KEYSTORE_BC_WORKAROUND) }
            .getOrElse { Cipher.getInstance(transformation) }
    }

    private fun wrapAes(key: SecretKey, mode: RsaMode): ByteArray {
        ensureRsaKey(mode)
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        val publicKey = keyStore.getCertificate(rsaAlias(mode)).publicKey
        val cipher = rsaCipher(mode)
        if (mode == RsaMode.OAEP) {
            cipher.init(Cipher.WRAP_MODE, publicKey, OAEP_SPEC)
        } else {
            cipher.init(Cipher.WRAP_MODE, publicKey)
        }
        return cipher.wrap(key)
    }

    private fun unwrapAes(wrapped: ByteArray, mode: RsaMode): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        val privateKey = keyStore.getKey(rsaAlias(mode), null) as? PrivateKey
            ?: throw IllegalStateException("Missing RSA key for secure storage")
        val cipher = rsaCipher(mode)
        if (mode == RsaMode.OAEP) {
            cipher.init(Cipher.UNWRAP_MODE, privateKey, OAEP_SPEC)
        } else {
            cipher.init(Cipher.UNWRAP_MODE, privateKey)
        }
        return cipher.unwrap(wrapped, "AES", Cipher.SECRET_KEY) as? SecretKey
            ?: throw IllegalStateException("Invalid wrapped secure storage key")
    }

    private fun generateAesKey(): SecretKey {
        val bytes = ByteArray(AES_KEY_BYTES)
        secureRandom.nextBytes(bytes)
        return SecretKeySpec(bytes, "AES")
    }

    private fun encrypt(format: CipherFormat, key: SecretKey, plain: ByteArray): ByteArray {
        return when (format) {
            CipherFormat.GCM -> {
                val iv = ByteArray(12)
                secureRandom.nextBytes(iv)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
                iv + cipher.doFinal(plain)
            }
            CipherFormat.CBC -> {
                val iv = ByteArray(16)
                secureRandom.nextBytes(iv)
                val cipher = Cipher.getInstance("AES/CBC/PKCS7Padding")
                cipher.init(Cipher.ENCRYPT_MODE, key, IvParameterSpec(iv))
                iv + cipher.doFinal(plain)
            }
        }
    }

    private fun decrypt(format: CipherFormat, key: SecretKey, data: ByteArray): ByteArray {
        return when (format) {
            CipherFormat.GCM -> {
                require(data.size > 12) { "invalid secure storage data" }
                val iv = data.copyOfRange(0, 12)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                cipher.doFinal(data, 12, data.size - 12)
            }
            CipherFormat.CBC -> {
                require(data.size > 16) { "invalid secure storage data" }
                val iv = data.copyOfRange(0, 16)
                val cipher = Cipher.getInstance("AES/CBC/PKCS7Padding")
                cipher.init(Cipher.DECRYPT_MODE, key, IvParameterSpec(iv))
                cipher.doFinal(data, 16, data.size - 16)
            }
        }
    }

    private fun hasAlgorithmMarkers(): Boolean {
        val namespaced = configPrefs.getString(ALGORITHM_KEY, null) != null &&
            configPrefs.getString(ALGORITHM_STORAGE, null) != null
        val legacy = legacyConfigPrefs.getString(ALGORITHM_KEY, null) != null &&
            legacyConfigPrefs.getString(ALGORITHM_STORAGE, null) != null
        return namespaced || legacy
    }

    private fun ensureAlgorithmMarkers() {
        if (!hasAlgorithmMarkers()) writeAlgorithmMarkers()
    }

    private fun writeAlgorithmMarkers() {
        configPrefs.edit()
            .putString(ALGORITHM_KEY, ALGORITHM_OAEP)
            .putString(ALGORITHM_STORAGE, ALGORITHM_GCM)
            .apply()
    }

    companion object {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_BC_WORKAROUND = "AndroidKeyStoreBCWorkaround"
        private const val DATA_PREFS = "FlutterSecureStorage"
        private const val KEY_PREFS = "FlutterSecureKeyStorage"
        private const val CONFIG_PREFS = "FlutterSecureStorageConfiguration:FlutterSecureStorage"
        private const val LEGACY_CONFIG_PREFS = "FlutterSecureStorageConfiguration"
        private const val KEY_PREFIX = "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBhIHNlY3VyZSBzdG9yYWdlCg"
        private const val GCM_WRAPPED_KEY =
            "AESVGhpcyBpcyB0aGUga2V5IGZvciBhIHNlY3VyZSBzdG9yYWdlIEFFUyBLZXkK"
        private const val GCM_LEGACY_WRAPPED_KEY =
            "VGhpcyBpcyB0aGUga2V5IGZvcihBIHNlY3XyZZBzdG9yYWdlIEFFUyBLZXkK"
        private const val CBC_WRAPPED_KEY =
            "VGhpcyBpcyB0aGUga2V5IGZvciBhIHNlY3VyZSBzdG9yYWdlIEFFUyBLZXkK"
        private const val ALGORITHM_KEY = "FlutterSecureSAlgorithmKey"
        private const val ALGORITHM_STORAGE = "FlutterSecureSAlgorithmStorage"
        private const val ALGORITHM_OAEP = "RSA_ECB_OAEPwithSHA_256andMGF1Padding"
        private const val ALGORITHM_GCM = "AES_GCM_NoPadding"
        private const val AES_KEY_BYTES = 16
        private val OAEP_SPEC = OAEPParameterSpec(
            "SHA-256",
            "MGF1",
            MGF1ParameterSpec.SHA1,
            PSource.PSpecified.DEFAULT,
        )

        @Volatile
        private var shared: NativeSecureStorage? = null

        @Synchronized
        fun get(context: Context): NativeSecureStorage {
            val app = context.applicationContext
            shared?.let { if (it.appContext === app) return it }
            return NativeSecureStorage(app).also { shared = it }
        }
    }
}
