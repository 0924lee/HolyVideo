package com.hentaipark.hentai_park

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import android.util.Base64
import com.it_nomads.fluttersecurestorage.FlutterSecureStorage
import com.it_nomads.fluttersecurestorage.FlutterSecureStorageConfig
import com.it_nomads.fluttersecurestorage.SecurePreferencesCallback
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.CompletableFuture
// 核心在恢复事务前须能认证本机站点文件。
import uniffi.park_ffi.setPrivateStorageKey
import uniffi.park_ffi.ProgressStore
import uniffi.park_ffi.RecoveryBrowser
// 后台恢复任务按核心的存储错误类型决定是否重试。
import uniffi.park_ffi.StorageException

// 酒馆 API 密钥和本机数据密钥共用系统保险库，读取失败时保留原数据。
internal suspend fun vault(context: Context): FlutterSecureStorage = suspendCancellableCoroutine { continuation ->
    val backend = FlutterSecureStorage(context.applicationContext)
    backend.initialize(FlutterSecureStorageConfig(mapOf("resetOnError" to false)), object: SecurePreferencesCallback<Void> {
        override fun onSuccess(result: Void?) { continuation.resume(backend) }
        override fun onError(error: Exception) { continuation.resumeWithException(error) }
    })
}

/** 最近一次 `StorageKey.install` 失败的异常类型（仅类名，不含密钥内容；用于启动诊断）。 */
@Volatile
internal var lastStorageKeyErrorType: String? = null

/** 当前 FlutterSecureStorage 中数据密钥的读写抽象（测试可替换为内存实现）。 */
internal interface PrivateKeyVault {
    fun read(): String?
    fun write(value: String)
}

private class BackendPrivateKeyVault(
    private val backend: FlutterSecureStorage,
    private val keyName: String,
) : PrivateKeyVault {
    private val ref = backend.addPrefixToKey(keyName)
    override fun read(): String? = backend.read(ref)
    override fun write(value: String) = backend.write(ref, value)
}

/**
 * 数据密钥选择策略（对齐上游全新安装/已有密钥路径，同时兼容 2a84e71 及更早版本
 * 存在 `leepark_native_secure` / `leepark_native_secure_fallback` 的旧 32 字节密钥）：
 * - FlutterSecureStorage 无密钥：优先迁移旧密钥（只读旧存储，写后读回校验）；无旧密钥才生成新密钥。
 * - FlutterSecureStorage 已有密钥：默认沿用；仅当 park 下已存在 HPSEC001 私有文件、旧密钥能认证通过
 *   全部这些文件而已存密钥不能时，才覆盖写回旧密钥；两边都不能解密时保留原密钥让 Rust 按上游报错。
 */
internal object StorageKeyPolicy {
    const val KEY_NAME = "park_private_storage_v1"
    const val LEGACY_ENCRYPTED_PREFERENCES = "leepark_native_secure"
    const val LEGACY_FALLBACK_PREFERENCES = "leepark_native_secure_fallback"

    fun encode(key: ByteArray): String = Base64.encodeToString(key, Base64.NO_WRAP)

    fun decode(raw: String?): ByteArray? {
        if (raw == null) return null
        val bytes = runCatching { Base64.decode(raw, Base64.NO_WRAP) }.getOrNull() ?: return null
        return bytes.takeIf { it.size == 32 }
    }

    private fun writeVerified(vault: PrivateKeyVault, key: ByteArray) {
        require(key.size == 32) { "invalid private storage key" }
        val encoded = encode(key)
        vault.write(encoded)
        val readBack = decode(vault.read())
        check(readBack != null && readBack.contentEquals(key)) { "private storage key readback failed" }
    }

    fun resolve(
        vault: PrivateKeyVault,
        legacyKey: ByteArray?,
        parkRoot: File,
        generate: () -> ByteArray = { ByteArray(32).also { SecureRandom().nextBytes(it) } },
    ): ByteArray {
        val validLegacy = legacyKey?.takeIf { it.size == 32 }
        val storedRaw = vault.read()
        if (storedRaw == null) {
            val chosen = validLegacy ?: generate().also { require(it.size == 32) { "invalid generated private storage key" } }
            writeVerified(vault, chosen)
            return chosen
        }
        val storedKey = decode(storedRaw)
        if (storedKey != null) {
            if (validLegacy != null && HpsecVerifier.shouldSwitchToLegacy(parkRoot, storedKey, validLegacy)) {
                writeVerified(vault, validLegacy)
                return validLegacy
            }
            return storedKey
        }
        // 损坏/非 32 字节的已存值：只有旧密钥确实能认证已有 HPSEC001 文件时才替换；
        // 否则保留原状并抛错，走上游 STORAGE 报错路径。
        if (validLegacy != null && HpsecVerifier.authenticatesAllEncryptedFiles(parkRoot, validLegacy)) {
            writeVerified(vault, validLegacy)
            return validLegacy
        }
        throw IllegalStateException("invalid stored private storage key")
    }
}

/** 只读校验 park 目录下 HPSEC001 私有文件（privacy.rs: MAGIC 8B + nonce 12B + AES-256-GCM，AAD 为逻辑路径）。 */
internal object HpsecVerifier {
    private val MAGIC = "HPSEC001".toByteArray(Charsets.US_ASCII)

    fun context(path: File): String? {
        val file = path.name
        val parent = path.parentFile ?: return null
        if (file.startsWith("source_withdraw_") && file.endsWith(".done")) {
            val key = file.removePrefix("source_withdraw_").removeSuffix(".done")
            return "source_install_$key.json"
        }
        if (file == "backup_restore.json" || file == "source_install.json" ||
            (file.endsWith(".json") && (file.startsWith("source_state_") || file.startsWith("source_install_")))) {
            return file
        }
        val dir = parent.name
        if ((dir == "source_state" || dir == "cookies") && file.endsWith(".json")) {
            return "$dir/$file"
        }
        if (dir == "ie0_ps1") {
            val partition = parent.parentFile?.name ?: return null
            return "$partition/$dir/$file"
        }
        if (file == "pending_cookies.json") return "$dir/$file"
        return null
    }

    private fun isHex(name: String): Boolean = name.isNotEmpty() && name.all {
        it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F'
    }

    private fun walk(dir: File, depth: Int, out: MutableList<File>) {
        val entries = dir.listFiles() ?: return
        for (entry in entries) {
            if (entry.isFile) {
                if (context(entry) != null) out.add(entry)
            } else if (entry.isDirectory) {
                val name = entry.name
                val descend = when (depth) {
                    0 -> name == "cookie_jars" || name == "source_state" || name == "cookies"
                    1 -> dir.name.endsWith("cookie_jars") && isHex(name)
                    2 -> name == "ie0_ps1"
                    else -> false
                }
                if (descend) walk(entry, depth + 1, out)
            }
        }
    }

    fun candidateFiles(parkRoot: File): List<File> {
        if (!parkRoot.isDirectory) return emptyList()
        val out = ArrayList<File>()
        walk(parkRoot, 0, out)
        return out
    }

    fun verifyFile(file: File, key: ByteArray): Boolean {
        if (key.size != 32) return false
        val aad = context(file) ?: return false
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return false
        if (bytes.size < 8 || !bytes.copyOfRange(0, 8).contentEquals(MAGIC)) return true
        if (bytes.size < 36) return false
        val nonce = bytes.copyOfRange(8, 20)
        val ciphertext = bytes.copyOfRange(20, bytes.size)
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(key, "AES"),
                GCMParameterSpec(128, nonce),
            )
            cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            cipher.doFinal(ciphertext)
            true
        }.getOrDefault(false)
    }

    private data class EncryptedFiles(val files: List<File>)

    private fun encryptedFiles(parkRoot: File): EncryptedFiles {
        val result = ArrayList<File>()
        for (file in candidateFiles(parkRoot)) {
            val head = runCatching {
                file.inputStream().use { input ->
                    val buf = ByteArray(8)
                    val n = input.read(buf)
                    if (n == 8 && buf.contentEquals(MAGIC)) true else false
                }
            }.getOrDefault(false)
            if (head) result.add(file)
        }
        return EncryptedFiles(result)
    }

    fun authenticatesAllEncryptedFiles(parkRoot: File, key: ByteArray): Boolean {
        val files = encryptedFiles(parkRoot).files
        if (files.isEmpty()) return false
        return files.all { verifyFile(it, key) }
    }

    fun shouldSwitchToLegacy(parkRoot: File, storedKey: ByteArray, legacyKey: ByteArray): Boolean {
        if (storedKey.contentEquals(legacyKey)) return false
        val files = encryptedFiles(parkRoot).files
        if (files.isEmpty()) return false
        if (files.all { verifyFile(it, storedKey) }) return false
        return files.all { verifyFile(it, legacyKey) }
    }
}

/** 旧原生 LeePark（2a84e71 及更早）保存的 32 字节数据密钥：只读加密 SharedPreferences 与降级 fallback。 */
@Suppress("DEPRECATION")
internal fun readLegacyPrivateStorageKey(context: Context): ByteArray? {
    val candidates = ArrayList<String>(2)
    // 仅在旧加密偏好文件确实存在时才创建/读取 MasterKey 与 EncryptedSharedPreferences，
    // 全新安装不产生旧存储侧文件，保持与上游一致。
    val legacyEncryptedFile = File(context.dataDir, "shared_prefs/${StorageKeyPolicy.LEGACY_ENCRYPTED_PREFERENCES}.xml")
    if (legacyEncryptedFile.isFile) {
        runCatching {
            val master = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            val prefs = EncryptedSharedPreferences.create(
                context,
                StorageKeyPolicy.LEGACY_ENCRYPTED_PREFERENCES,
                master,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
            prefs.getString(StorageKeyPolicy.KEY_NAME, null)
        }.getOrNull()?.let(candidates::add)
    }
    runCatching {
        context.getSharedPreferences(StorageKeyPolicy.LEGACY_FALLBACK_PREFERENCES, Context.MODE_PRIVATE)
            .getString(StorageKeyPolicy.KEY_NAME, null)
    }.getOrNull()?.let(candidates::add)
    return candidates.firstNotNullOfOrNull(StorageKeyPolicy::decode)
}

// 前台、下载和订阅可能并发首次打开书库。写后读回并交给核心后才允许其他线程使用。
private object StorageKey {
    private var ready = false
    @Synchronized fun install(context: Context) {
        if (ready) return
        val backend = runBlocking { vault(context) }
        val vault = BackendPrivateKeyVault(backend, StorageKeyPolicy.KEY_NAME)
        val legacy = readLegacyPrivateStorageKey(context)
        val key = StorageKeyPolicy.resolve(
            vault = vault,
            legacyKey = legacy,
            parkRoot = File(context.filesDir, "park"),
        )
        setPrivateStorageKey(key)
        ready = true
    }
}

internal fun openLibrary(context: Context): ProgressStore {
    check(Looper.myLooper() != Looper.getMainLooper())
    lastStorageKeyErrorType = null
    try {
        StorageKey.install(context)
    } catch (cancel: CancellationException) {
        lastStorageKeyErrorType = cancel.javaClass.name
        throw cancel
    } catch (t: Exception) {
        lastStorageKeyErrorType = t.javaClass.name
        // 密钥读取、写后校验或解码失败时停止开库，让前台和后台走已有的存储错误处理。
        throw StorageException.IoFailure()
    }
    return ProgressStore.openLibraryWithBrowser(context.filesDir.absolutePath, AndroidRecoveryBrowser)
}

internal object AndroidRecoveryBrowser : RecoveryBrowser {
    override fun setCookie(source: String, url: String, header: String): Boolean {
        val acknowledged = CompletableFuture<Boolean>()
        val handler = Handler(Looper.getMainLooper())
        if (!handler.post {
            try {
                CookieManager.getInstance().setCookie(url, header) { acknowledged.complete(it) }
            } catch (_: RuntimeException) {
                acknowledged.complete(false)
            }
        }) return false
        return acknowledged.join()
    }

    override fun flush(): Boolean = try {
        CookieManager.getInstance().flush()
        true
    } catch (_: RuntimeException) {
        false
    }
}
