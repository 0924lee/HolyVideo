package com.holyvideo.app.leepark

import android.content.Context
import android.util.Base64
import android.webkit.CookieManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import uniffi.park_ffi.BrowseMethod
import uniffi.park_ffi.BrowseResult
import uniffi.park_ffi.BundledScripts
import uniffi.park_ffi.ChapterImages
import uniffi.park_ffi.ChapterKey
import uniffi.park_ffi.PageImage
import uniffi.park_ffi.ProgressStore
import uniffi.park_ffi.Request
import uniffi.park_ffi.SourceBrowser
import uniffi.park_ffi.SourceImages
import uniffi.park_ffi.SourceService
import uniffi.park_ffi.VideoLines
import uniffi.park_ffi.setPrivateStorageKey
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.net.ssl.TrustManagerFactory

class LeeParkInitException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * 原生 LeePark 的运行时壳：持有 Rust 核心（ProgressStore + SourceService）。
 *
 * - 书库路径与旧 Flutter LeePark 完全一致：`<filesDir>/park/park.db`（schema user_version 10）。
 * - 登录/确认/浏览器模式挑战在原生首版只支持普通源（Rust 网络栈直连）；需要 WebView
 *   浏览器模式的请求返回 UNSUPPORTED，调用方会给出提示并可回退到旧界面。
 */
class LeeParkRuntime private constructor(
    val app: Context,
    val store: ProgressStore,
    val source: SourceService,
) : AutoCloseable {
    private var closed = false
    private val coverCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val imageLoaders = java.util.concurrent.ConcurrentHashMap<String, SourceImages>()

    fun <T> withRequest(block: (Request) -> T): T {
        val request = Request()
        try {
            return block(request)
        } finally {
            request.close()
        }
    }

    fun discoverySourcesJson(): String = withRequest { source.discoverySources(it) }

    fun sourceManifestJson(sourceKey: String): String = withRequest { source.sourceManifest(sourceKey, it) }

    fun browse(sourceKey: String, method: BrowseMethod, arguments: String): BrowseResult =
        withRequest { source.browse(sourceKey, method, arguments, it) }

    fun videoLines(sourceKey: String, work: String, chapter: String): VideoLines =
        withRequest { source.videoLines(sourceKey, work, chapter, it) }

    fun comicChapter(key: ChapterKey): ChapterImages =
        withRequest { source.comicChapter(store, key, it) }

    fun pageImage(images: ChapterImages, index: Int, crop: Boolean, preload: Boolean): PageImage =
        withRequest { images.image(index, crop, preload, it) }

    fun albumPreview(sourceKey: String, resource: String): PageImage =
        withRequest { source.albumPreview(sourceKey, resource, store, it) }

    fun onlineGame(sourceKey: String, work: String) =
        withRequest { source.onlineGame(sourceKey, work, it) }

    fun imagePath(image: PageImage): String = image.path()

    /**
     * 用 Rust 媒体层加载封面/预览图（处理 Referer、Cookie、图片解密与代理），
     * 返回本地缓存文件路径；失败返回 null 供 UI 回退到直连 URL。
     */
    suspend fun coverPath(sourceKey: String, address: String): String? {
        if (address.isBlank() || closed) return null
        val cacheKey = "$sourceKey|$address"
        coverCache[cacheKey]?.let { path -> if (File(path).isFile) return path }
        return withContext(Dispatchers.IO) {
            runCatching {
                val loader = imageLoaders.getOrPut(sourceKey) {
                    withRequest { source.sourceImages(sourceKey, store, it) }
                }
                withRequest {
                    val image = loader.load(address, it)
                    image.path()
                }
            }.getOrNull()?.also { path ->
                if (coverCache.size > 4000) coverCache.clear()
                coverCache[cacheKey] = path
            }
        }
    }

    /** 系统根证书，用于 Rust rustls 平台验证（同上游 Android 接线）。 */
    private fun systemRoots(): List<ByteArray> {
        return runCatching {
            val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            trust.init(null as KeyStore?)
            trust.trustManagers.flatMap { manager ->
                (manager as? javax.net.ssl.X509TrustManager)?.acceptedIssuers?.map { it.encoded } ?: emptyList()
            }
        }.getOrElse { emptyList() }
    }

    override fun close() {
        if (closed) return
        closed = true
        imageLoaders.values.forEach { runCatching { it.close() } }
        imageLoaders.clear()
        coverCache.clear()
        runCatching { source.close() }
        runCatching { store.close() }
    }

    companion object {
        /** 在 IO 线程打开 Rust 核心与书库。迁移固定在开库前完成。 */
        suspend fun open(app: Context): LeeParkRuntime = withContext(Dispatchers.IO) {
            val root = File(app.filesDir, "park")
            if (!root.exists() && !root.mkdirs()) {
                throw LeeParkInitException("无法创建 LeePark 数据目录")
            }
            try {
                SourceAliases.migrateIfNeeded(app)
            } catch (error: Throwable) {
                android.util.Log.e("LeeParkNative", "source alias migration failed", error)
            }
            try {
                installPrivateStorageKey(app)
            } catch (error: Throwable) {
                throw LeeParkInitException("本机密钥库不可用，无法打开书库", error)
            }
            val store = try {
                ProgressStore.openLibrary(app.filesDir.absolutePath)
            } catch (error: Throwable) {
                throw LeeParkInitException(storageMessage(error), error)
            }
            try {
                val polyfills = app.assets.open("park_polyfills.js").use { it.readBytes().decodeToString() }
                val browser = UnsupportedSourceBrowser()
                val source = try {
                    SourceService.newWithBrowser(
                        app.filesDir.absolutePath,
                        app.cacheDir.absolutePath,
                        polyfills,
                        "",
                        systemRootsOf(app),
                        browser,
                    )
                } catch (error: Throwable) {
                    SourceService(
                        app.filesDir.absolutePath,
                        app.cacheDir.absolutePath,
                        polyfills,
                        "",
                        systemRootsOf(app),
                    )
                }
                runCatching {
                    source.setAppVersion(
                        app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty(),
                    )
                }
                val index = app.assets.open("sources/index.json").use { it.readBytes().decodeToString() }
                val request = Request()
                try {
                    source.loadBundledPlugins(index, AssetScripts(app), request)
                } finally {
                    request.close()
                }
                LeeParkRuntime(app.applicationContext, store, source)
            } catch (error: Throwable) {
                runCatching { store.close() }
                throw LeeParkInitException("站点核心初始化失败：${error.message ?: error.javaClass.simpleName}", error)
            }
        }

        private fun systemRootsOf(app: Context): List<ByteArray> {
            return runCatching {
                val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                trust.init(null as KeyStore?)
                trust.trustManagers.flatMap { manager ->
                    (manager as? javax.net.ssl.X509TrustManager)?.acceptedIssuers?.map { it.encoded } ?: emptyList()
                }
            }.getOrElse { emptyList() }
        }

        fun storageMessage(error: Throwable): String = when (error) {
            is uniffi.park_ffi.StorageException.UnsupportedSchema -> "数据库版本不受支持"
            is uniffi.park_ffi.StorageException.CorruptDatabase -> "数据库损坏，原文件已保留"
            is uniffi.park_ffi.StorageException.MissingDatabase -> "未找到书库数据库"
            is uniffi.park_ffi.StorageException.PendingRecovery, is uniffi.park_ffi.StorageException.InvalidJournal -> "恢复记录需要处理，原数据已保留"
            else -> "书库加载失败：${error.message?.takeIf { it.isNotBlank() } ?: "未知错误"}"
        }

        /**
         * 从系统密钥库读取（或首次生成）32 字节数据密钥交给 Rust `set_private_storage_key`。
         * 旧 Flutter 版本的密钥在 flutter_secure_storage 中，原生首版使用独立的
         * EncryptedSharedPreferences；若解密不了旧加密状态文件，Rust 会报存储错误而不是静默覆盖。
         */
        @Synchronized
        private fun installPrivateStorageKey(app: Context) {
            val prefs = try {
                val master = MasterKey.Builder(app)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    app,
                    "leepark_native_secure",
                    master,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                )
            } catch (error: Throwable) {
                android.util.Log.w("LeeParkNative", "EncryptedSharedPreferences unavailable, falling back", error)
                app.getSharedPreferences("leepark_native_secure_fallback", Context.MODE_PRIVATE)
            }
            val stored = prefs.getString("park_private_storage_v1", null)
            val key = if (stored != null) {
                Base64.decode(stored, Base64.NO_WRAP)
            } else {
                ByteArray(32).also { SecureRandom().nextBytes(it) }.also {
                    prefs.edit().putString("park_private_storage_v1", Base64.encodeToString(it, Base64.NO_WRAP)).apply()
                }
            }
            if (key.size != 32) throw IllegalStateException("invalid storage key")
            setPrivateStorageKey(key)
        }
    }
}

/** Android assets 里的官方站点脚本，交给 Rust `load_bundled_plugins`。 */
private class AssetScripts(private val app: Context) : BundledScripts {
    override fun asset(name: String): ByteArray? = try {
        app.assets.open("sources/$name").use { it.readBytes() }
    } catch (_: java.io.IOException) {
        null
    }
}

/**
 * `SourceBrowser` 的移动端最小实现。
 *
 * Rust 的普通网络请求走自己的 HTTP 栈，只有声明了浏览器模式/验证码挑战的站点才会
 * 回调这里。原生首版不伪装支持：明确返回 UNSUPPORTED，由 UI 提示用户回退旧界面。
 */
private class UnsupportedSourceBrowser : SourceBrowser {
    override fun request(source: String, payload: String): String {
        val input = runCatching { JSONObject(payload) }.getOrNull()
        if (input != null && (input.has("closeSession") || input.has("cancelRequest"))) {
            return "{}"
        }
        return "{\"error\":\"UNSUPPORTED\"}"
    }
}

/** 备份恢复/站点恢复需要的 CookieManager 桥（原生首版只做 flush 查询）。 */
object ParkCookieBridge {
    fun flush(): Boolean = runCatching {
        CookieManager.getInstance().flush()
        true
    }.getOrDefault(false)
}
