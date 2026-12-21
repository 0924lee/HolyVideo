package com.holyvideo.app.leepark

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File

/** 原生页面路由。 */
sealed interface ParkScreen {
    data class SourceBrowse(val source: String, val name: String, val type: String = "", val category: String = "") : ParkScreen
    data class Search(val source: String? = null, val keyword: String = "", val filters: JSONObject? = null) : ParkScreen
    data class Detail(val work: ParkWork) : ParkScreen
    data class Reader(val work: ParkWork, val chapterId: String? = null, val startPage: Int? = null) : ParkScreen
    data class Video(
        val work: ParkWork,
        val chapterId: String? = null,
        val playlist: List<ParkWork>? = null,
        val playlistIndex: Int = 0,
        val incognito: Boolean = false,
    ) : ParkScreen
    data class ShortVideo(val work: ParkWork? = null, val source: String? = null) : ParkScreen
    data class Novel(val work: ParkWork, val chapterId: String? = null) : ParkScreen
    data class Voice(val work: ParkWork? = null, val source: String? = null) : ParkScreen
    data class Game(val work: ParkWork) : ParkScreen
    data class Album(val work: ParkWork? = null, val source: String? = null) : ParkScreen
    data object Tavern : ParkScreen
    data class Web(val url: String, val title: String = "网页") : ParkScreen
    data class AuthorPlaylist(val work: ParkWork, val authorUrl: String? = null, val author: String? = null) : ParkScreen
    data class Comments(val work: ParkWork) : ParkScreen
    data object PluginUpdates : ParkScreen
    data object PluginManager : ParkScreen
    data class Migration(val seed: ParkWork? = null) : ParkScreen
    data object AuthorPlaylists : ParkScreen
    data object Settings : ParkScreen
    data object Dictionary : ParkScreen
    data class SourceOptions(val source: String) : ParkScreen
    data object History : ParkScreen
    data object Subscriptions : ParkScreen
    data object Legacy : ParkScreen
}

val translationLocales = listOf("zh-CN", "zh-TW", "ja", "ko", "en", "es", "ru", "ar")
val translationLocaleLabels = mapOf(
    "zh-CN" to "简体中文", "zh-TW" to "繁體中文", "ja" to "日本語", "ko" to "한국어",
    "en" to "English", "es" to "Español", "ru" to "Русский", "ar" to "العربية",
)

/**
 * 原生首版偏好：独立 SharedPreferences 保存 UI 状态，并把旧 LeePark 认的键同步写回
 * `park/settings.json`（明文 JSON），保证切回旧 Flutter 界面时阅读模式/列数/下载设置延续。
 */
val PARK_DOMAIN_ORDER_DEFAULT = listOf(
    "feed", "doujin", "anime", "aiDrama", "jav", "adult", "shortvideo", "recording",
    "gallery", "illustration", "game", "onlineGame", "other", "live", "novel", "tavern", "asmr",
)

class ParkPrefs(context: Context) {
    private val appContext = context.applicationContext
    private val sp = context.getSharedPreferences("leepark_native_prefs", Context.MODE_PRIVATE)
    private val file = File(context.filesDir, "park/settings.json")
    private val initialLegacy: JSONObject = runCatching {
        if (file.isFile) JSONObject(file.readText()) else JSONObject()
    }.getOrDefault(JSONObject())

    var readerMode by mutableIntStateOf(sp.getInt("readerMode", initialLegacy.optInt("readerMode", 0).coerceIn(0, 2)))
        private set
    var gridColumns by mutableIntStateOf(sp.getInt("gridColumns", initialLegacy.optInt("gridColumns", 0).coerceIn(0, 6)))
        private set
    var preloadPages by mutableIntStateOf(sp.getInt("preloadPages", initialLegacy.optInt("preloadPages", 4).coerceIn(0, 10)))
        private set
    var shortPreload by mutableIntStateOf(sp.getInt("shortVideoPreloadCount", initialLegacy.optInt("shortVideoPreloadCount", 2).coerceIn(0, 20)))
        private set
    var danmakuOn by mutableStateOf(sp.getBoolean("danmakuOn", true))
        private set
    var danmakuArea by mutableStateOf(sp.getString("danmakuArea", initialLegacy.optString("danmakuArea", "topHalf")) ?: "topHalf")
        private set
    var playbackSpeed by mutableStateOf(sp.getFloat("playbackSpeed", 1f))
        private set
    var readerCrop by mutableStateOf(sp.getBoolean("readerCrop", false))
        private set
    var wifiOnly by mutableStateOf(sp.getBoolean("downloadWifiOnly", initialLegacy.optBoolean("downloadWifiOnly", false)))
        private set
    var adultConfirmed by mutableStateOf(sp.getBoolean("adultConfirmed", initialLegacy.optBoolean("adultConfirmed", false)))
        private set
    var onboarded by mutableStateOf(sp.getBoolean("onboarded", initialLegacy.optBoolean("onboarded", false)))
        private set
    var novelFontSize by mutableStateOf(sp.getFloat("novelFontSize", initialLegacy.optDouble("novelFontSize", 20.0).toFloat().coerceIn(12f, 42f)))
        private set
    var novelLineHeight by mutableStateOf(sp.getFloat("novelLineHeight", initialLegacy.optDouble("novelLineHeight", 1.8).toFloat().coerceIn(1.2f, 2.8f)))
        private set
    var novelTheme by mutableStateOf(sp.getString("novelTheme", initialLegacy.optString("novelTheme", "paper")) ?: "paper")
        private set
    var keepScreenOn by mutableStateOf(sp.getBoolean("keepScreenOn", true))
        private set
    var volumeKeyPaging by mutableStateOf(sp.getBoolean("volumeKeyPaging", true))
        private set
    var tapToPage by mutableStateOf(sp.getBoolean("tapToPage", true))
        private set
    var shortMuted by mutableStateOf(sp.getBoolean("shortVideoMuted", true))
        private set
    var shortRetain by mutableIntStateOf(sp.getInt("shortVideoRetainedCount", initialLegacy.optInt("shortVideoRetainedCount", 2).coerceIn(0, 5)))
        private set
    var readerDual by mutableStateOf(
        sp.getString("readerDual", initialLegacy.optString("readerDual", "off"))?.takeIf { it in setOf("off", "landscape", "always") } ?: "off"
    )
        private set
    var readerCoverSingle by mutableStateOf(sp.getBoolean("readerCoverSingle", true))
        private set
    var readerSplitWide by mutableStateOf(sp.getBoolean("readerSplitWide", false))
        private set
    var novelMode by mutableStateOf(
        sp.getString("novelMode", initialLegacy.optString("novelMode", "scroll"))?.takeIf { it in setOf("scroll", "paged") } ?: "scroll"
    )
        private set
    var novelAutoScroll by mutableStateOf(
        sp.getFloat("novelAutoScroll", initialLegacy.optDouble("novelAutoScroll", 30.0).toFloat().coerceIn(10f, 100f))
    )
        private set
    var novelTranslation by mutableStateOf(sp.getBoolean("novelTranslation", false))
        private set
    var voiceBackground by mutableStateOf(sp.getBoolean("voiceBackgroundPlayback", initialLegacy.optBoolean("voiceBackgroundPlayback", false)))
        private set
    var readerTapLayout by mutableIntStateOf(
        sp.getInt("readerTapLayout", initialLegacy.optInt("readerTapLayout", 0)).coerceIn(0, 5)
    )
        private set
    var autoBackupHours by mutableIntStateOf(
        sp.getInt("autoBackupHours", initialLegacy.optInt("autoBackupHours", 24)).takeIf { it in listOf(0, 12, 24, 72, 168) } ?: 24
    )
        private set
    var autoBackupKeep by mutableIntStateOf(
        sp.getInt("autoBackupKeep", initialLegacy.optInt("autoBackupKeep", 3)).takeIf { it in listOf(1, 2, 3, 5, 10) } ?: 3
    )
        private set
    var subscriptionUpdateHours by mutableIntStateOf(
        sp.getInt("subscriptionUpdateHours", initialLegacy.optInt("subscriptionUpdateHours", 6)).takeIf { it in listOf(0, 1, 3, 6, 12, 24) } ?: 6
    )
        private set
    var subscriptionNotifications by mutableStateOf(
        sp.getBoolean("subscriptionNotifications", initialLegacy.optBoolean("subscriptionNotifications", false))
    )
        private set
    var subscriptionNotificationPreview by mutableStateOf(
        sp.getBoolean("subscriptionNotificationPreview", initialLegacy.optBoolean("subscriptionNotificationPreview", false))
    )
        private set
    val pdfPages: Int = initialLegacy.optInt("pdfPagesPerFile", 300).coerceIn(0, 5000)
    var novelTranslateLocale by mutableStateOf(
        sp.getString("novelTranslateLocale", "zh-CN")?.takeIf { it in translationLocales } ?: "zh-CN"
    )
        private set
    var novelTranslateEngine by mutableStateOf(
        sp.getString("novelTranslateEngine", "")?.takeIf { it == "custom" } ?: ""
    )
        private set
    var translateBase by mutableStateOf(sp.getString("translateBase", "") ?: "")
        private set
    var translateModel by mutableStateOf(sp.getString("translateModel", "") ?: "")
        private set
    // 更新提醒忽略版本（对齐旧版/上游 settings：autoSourceUpdates / autoAppUpdates / ignoredSourceUpdates / ignoredAppUpdate / ignoreAppDowngrade）。
    var autoSourceUpdates by mutableStateOf(
        sp.getBoolean("autoSourceUpdates", initialLegacy.optBoolean("autoSourceUpdates", false))
    )
        private set
    var autoAppUpdates by mutableStateOf(
        sp.getBoolean("autoAppUpdates", initialLegacy.optBoolean("autoAppUpdates", false))
    )
        private set
    var ignoreAppDowngrade by mutableStateOf(
        sp.getBoolean("ignoreAppDowngrade", initialLegacy.optBoolean("ignoreAppDowngrade", false))
    )
        private set
    var ignoredAppUpdate by mutableStateOf(
        sp.getString("ignoredAppUpdate", initialLegacy.optString("ignoredAppUpdate", "")) ?: ""
    )
        private set
    var ignoredSourceUpdates by mutableStateOf<Map<String, String>>(
        runCatching {
            val o = sp.getString("ignoredSourceUpdates", null)?.let { JSONObject(it) }
                ?: initialLegacy.optJSONObject("ignoredSourceUpdates")
            o?.let { obj -> obj.keys().asSequence().associateWith { obj.optString(it) } }.orEmpty()
        }.getOrDefault(emptyMap())
    )
        private set
    // 备份范围配置：手动/自动备份均可用；自动备份固定低范围（不含凭据）。
    var backupLibrary by mutableStateOf(sp.getBoolean("backupLibrary", true))
        private set
    var backupSettings by mutableStateOf(sp.getBoolean("backupSettings", true))
        private set
    var backupSources by mutableStateOf(sp.getBoolean("backupSources", true))
        private set
    var backupCredentials by mutableStateOf(sp.getBoolean("backupCredentials", false))
        private set
    var backupEncrypted by mutableStateOf(sp.getBoolean("backupEncrypted", true))
        private set
    // 词典提醒（标签翻译词库）：旧 LeePark / 上游键 tagDownloadReminders / tagDownloadIgnoredSources，兼容旧原生键。
    var dictionaryReminders by mutableStateOf(
        sp.getBoolean(
            "tagDownloadReminders",
            sp.getBoolean("dictionaryReminders", initialLegacy.optBoolean("tagDownloadReminders", initialLegacy.optBoolean("dictionaryReminders", true)))
        )
    )
        private set
    var ignoredDictionaries by mutableStateOf(
        runCatching {
            val raw = sp.getString("tagDownloadIgnoredSources", null)
                ?: sp.getString("ignoredDictionaries", null)
                ?: initialLegacy.optJSONArray("tagDownloadIgnoredSources")?.toString()
                ?: initialLegacy.optJSONArray("ignoredDictionaries")?.toString()
                ?: "[]"
            JSONArray(raw).let { arr -> (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }.toSet() }
        }.getOrDefault(emptySet())
    )
        private set
    var lastSourceUpdate by mutableIntStateOf(sp.getInt("lastSourceUpdate", initialLegacy.optInt("lastSourceUpdate", 0)))
        private set
    var albumCollapsed by mutableStateOf(sp.getBoolean("albumCollapsed", initialLegacy.optBoolean("albumCollapsed", false)))
        private set
    var albumColumns by mutableIntStateOf(sp.getInt("albumColumns", initialLegacy.optInt("albumColumns", 3)).coerceIn(1, 6))
        private set
    // 图片/小说/漫画高级设置：键名与旧 LeePark AppSettings / Rust settings-rules.json 一致。
    var readerAnimate by mutableStateOf(sp.getBoolean("readerAnimate", initialLegacy.optBoolean("readerAnimate", true)))
        private set
    var readerGap by mutableStateOf(sp.getFloat("readerGap", initialLegacy.optDouble("readerGap", 12.0).toFloat()).coerceIn(0f, 100f))
        private set
    var readerTapInvertH by mutableStateOf(sp.getBoolean("readerTapInvertH", initialLegacy.optBoolean("readerTapInvertH", false)))
        private set
    var readerTapInvertV by mutableStateOf(sp.getBoolean("readerTapInvertV", initialLegacy.optBoolean("readerTapInvertV", false)))
        private set
    var readerBackground by mutableStateOf(
        sp.getString("readerBackground", initialLegacy.optString("readerBackground", "black"))?.takeIf { it in setOf("black", "gray", "white") } ?: "black"
    )
        private set
    var readerOrientation by mutableStateOf(
        sp.getString("readerOrientation", initialLegacy.optString("readerOrientation", "auto"))?.takeIf { it in setOf("auto", "portrait", "landscape") } ?: "auto"
    )
        private set
    var readerShowPageNumber by mutableStateOf(sp.getBoolean("readerShowPageNumber", initialLegacy.optBoolean("readerShowPageNumber", true)))
        private set
    var readerDim by mutableStateOf(sp.getFloat("readerDim", initialLegacy.optDouble("readerDim", 0.0).toFloat()).coerceIn(0f, 0.8f))
        private set
    var readerWarm by mutableStateOf(sp.getFloat("readerWarm", initialLegacy.optDouble("readerWarm", 0.0).toFloat()).coerceIn(0f, 0.5f))
        private set
    var readerGrayscale by mutableStateOf(sp.getBoolean("readerGrayscale", initialLegacy.optBoolean("readerGrayscale", false)))
        private set
    var readerInvert by mutableStateOf(sp.getBoolean("readerInvert", initialLegacy.optBoolean("readerInvert", false)))
        private set
    var novelFont by mutableStateOf(
        sp.getString("novelFont", initialLegacy.optString("novelFont", "serif"))?.takeIf { it in setOf("system", "serif", "monospace") } ?: "serif"
    )
        private set
    var novelLetterSpacing by mutableStateOf(sp.getFloat("novelLetterSpacing", initialLegacy.optDouble("novelLetterSpacing", 0.0).toFloat()).coerceIn(0f, 4f))
        private set
    var novelParagraphGap by mutableStateOf(sp.getFloat("novelParagraphGap", initialLegacy.optDouble("novelParagraphGap", 12.0).toFloat()).coerceIn(0f, 36f))
        private set
    var novelIndent by mutableStateOf(sp.getBoolean("novelIndent", initialLegacy.optBoolean("novelIndent", true)))
        private set
    var novelJustify by mutableStateOf(sp.getBoolean("novelJustify", initialLegacy.optBoolean("novelJustify", false)))
        private set
    var novelMargin by mutableStateOf(sp.getFloat("novelMargin", initialLegacy.optDouble("novelMargin", 20.0).toFloat()).coerceIn(8f, 48f))
        private set
    var novelBrightness by mutableStateOf(sp.getFloat("novelBrightness", initialLegacy.optDouble("novelBrightness", -1.0).toFloat()).coerceIn(-1f, 1f))
        private set
    var novelOrientation by mutableStateOf(
        sp.getString("novelOrientation", initialLegacy.optString("novelOrientation", "auto"))?.takeIf { it in setOf("auto", "portrait", "landscape") } ?: "auto"
    )
        private set
    var novelBold by mutableStateOf(sp.getBoolean("novelBold", initialLegacy.optBoolean("novelBold", false)))
        private set
    var novelDim by mutableStateOf(sp.getFloat("novelDim", initialLegacy.optDouble("novelDim", 0.0).toFloat()).coerceIn(0f, 0.7f))
        private set
    var novelAnimate by mutableStateOf(sp.getBoolean("novelAnimate", initialLegacy.optBoolean("novelAnimate", true)))
        private set
    var novelShowStatus by mutableStateOf(sp.getBoolean("novelShowStatus", initialLegacy.optBoolean("novelShowStatus", true)))
        private set
    var novelKeepScreenOn by mutableStateOf(sp.getBoolean("novelKeepScreenOn", initialLegacy.optBoolean("novelKeepScreenOn", true)))
        private set
    var novelVolumeKeys by mutableStateOf(sp.getBoolean("novelVolumeKeys", initialLegacy.optBoolean("novelVolumeKeys", false)))
        private set
    var novelTapToPage by mutableStateOf(sp.getBoolean("novelTapToPage", initialLegacy.optBoolean("novelTapToPage", true)))
        private set
    var novelSpeechRate by mutableStateOf(sp.getFloat("novelSpeechRate", initialLegacy.optDouble("novelSpeechRate", 0.5).toFloat()).coerceIn(0.2f, 0.8f))
        private set
    var incognito by mutableStateOf(sp.getBoolean("incognito", initialLegacy.optBoolean("incognito", false)))
        private set
    var domainOrder by mutableStateOf(
        runCatching {
            val arr = initialLegacy.optJSONArray("domainOrder")
            if (arr != null && arr.length() > 0) (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
            else PARK_DOMAIN_ORDER_DEFAULT
        }.getOrDefault(PARK_DOMAIN_ORDER_DEFAULT)
    )
        private set
    var replyWithoutAsking by mutableStateOf(
        runCatching {
            initialLegacy.optJSONArray("replyWithoutAsking")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toSet() }.orEmpty()
        }.getOrDefault(emptySet())
    )
        private set

    private fun translationKeyName(base: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(base.trim().trimEnd('/').toByteArray())
        return "translate_key_" + digest.take(12).joinToString("") { "%02x".format(it) }
    }

    fun translationApiKey(): String {
        val base = translateBase.trim().trimEnd('/')
        if (base.isBlank()) return ""
        return NativeSecureStore.get(appContext, translationKeyName(base)).orEmpty()
    }

    fun changeNovelTranslateLocale(value: String) {
        val v = value.takeIf { it in translationLocales } ?: "zh-CN"
        novelTranslateLocale = v
        sp.edit().putString("novelTranslateLocale", v).apply()
        legacyUpdate("translateTargets", listOf(v))
    }

    fun saveTranslateConfig(engine: String, base: String, model: String, key: String) {
        val v = if (engine == "custom") "custom" else ""
        val b = base.trim().trimEnd('/')
        val m = model.trim()
        novelTranslateEngine = v
        translateBase = b
        translateModel = m
        sp.edit().putString("novelTranslateEngine", v).putString("translateBase", b).putString("translateModel", m).apply()
        legacyUpdate("translateEngine", if (v == "custom") "custom" else "google")
        if (b.isNotBlank() && key.isNotBlank()) {
            runCatching { NativeSecureStore.put(appContext, translationKeyName(b), key.trim()) }
        }
    }

    /** 在 IO 线程调用：把当前自定义 OpenAI 兼容翻译配置应用到 Rust 进程内翻译缓存。 */
    fun configureTranslator(runtime: LeeParkRuntime) {
        val custom = novelTranslateEngine == "custom" && translateBase.isNotBlank() && translateModel.isNotBlank()
        runCatching {
            runtime.source.configureCustomTranslation(
                custom,
                if (custom) translateBase else "",
                if (custom) translateModel else "",
                if (custom) translationApiKey() else "",
            )
        }
    }

    private fun legacyUpdate(key: String, value: Any?) {
        runCatching {
            val json = if (file.isFile) JSONObject(file.readText()) else JSONObject()
            json.put(key, value)
            file.parentFile?.mkdirs()
            file.writeText(json.toString())
        }
    }

    private fun saveInt(key: String, value: Int, legacy: Boolean = true) {
        sp.edit().putInt(key, value).apply()
        if (legacy) legacyUpdate(key, value)
    }

    fun changeReaderMode(value: Int) {
        val v = value.coerceIn(0, 2)
        readerMode = v; saveInt("readerMode", v)
    }
    fun changeGridColumns(value: Int) {
        val v = value.coerceIn(0, 6)
        gridColumns = v; saveInt("gridColumns", v)
    }
    fun changePreload(value: Int) {
        val v = value.coerceIn(0, 10)
        preloadPages = v; saveInt("preloadPages", v)
    }
    fun changeShortPreload(value: Int) {
        val v = value.coerceIn(0, 20)
        shortPreload = v; saveInt("shortVideoPreloadCount", v)
    }
    fun changeDanmaku(on: Boolean) {
        danmakuOn = on; sp.edit().putBoolean("danmakuOn", on).apply()
    }
    fun changeDanmakuArea(area: String) {
        danmakuArea = area; sp.edit().putString("danmakuArea", area).apply(); legacyUpdate("danmakuArea", area)
    }
    fun changePlaybackSpeed(speed: Float) {
        playbackSpeed = speed; sp.edit().putFloat("playbackSpeed", speed).apply()
    }
    fun changeReaderCrop(value: Boolean) {
        readerCrop = value; sp.edit().putBoolean("readerCrop", value).apply()
    }
    fun changeWifiOnly(value: Boolean) {
        wifiOnly = value; sp.edit().putBoolean("downloadWifiOnly", value).apply(); legacyUpdate("downloadWifiOnly", value)
    }
    fun confirmAdult() {
        adultConfirmed = true
        sp.edit().putBoolean("adultConfirmed", true).putBoolean("onboarded", true).apply()
        legacyUpdate("adultConfirmed", true); legacyUpdate("onboarded", true)
    }
    fun changeNovelFontSize(value: Float) {
        val v = value.coerceIn(12f, 42f)
        novelFontSize = v; sp.edit().putFloat("novelFontSize", v).apply(); legacyUpdate("novelFontSize", v.toDouble())
    }
    fun changeNovelLineHeight(value: Float) {
        val v = value.coerceIn(1.2f, 2.8f)
        novelLineHeight = v; sp.edit().putFloat("novelLineHeight", v).apply(); legacyUpdate("novelLineHeight", v.toDouble())
    }
    fun changeNovelTheme(value: String) {
        novelTheme = value; sp.edit().putString("novelTheme", value).apply(); legacyUpdate("novelTheme", value)
    }
    fun changeKeepScreenOn(value: Boolean) {
        keepScreenOn = value; sp.edit().putBoolean("keepScreenOn", value).apply(); legacyUpdate("keepScreenOn", value)
    }
    fun changeVolumeKeyPaging(value: Boolean) {
        volumeKeyPaging = value; sp.edit().putBoolean("volumeKeyPaging", value).apply(); legacyUpdate("volumeKeyPaging", value)
    }
    fun changeTapToPage(value: Boolean) {
        tapToPage = value; sp.edit().putBoolean("tapToPage", value).apply(); legacyUpdate("tapToPage", value)
    }
    fun changeShortMuted(value: Boolean) {
        shortMuted = value; sp.edit().putBoolean("shortVideoMuted", value).apply()
    }
    fun changeReaderTapLayout(value: Int) {
        val v = value.coerceIn(0, 5)
        readerTapLayout = v; saveInt("readerTapLayout", v)
    }
    fun changeAutoBackupHours(value: Int) {
        val v = value.takeIf { it in listOf(0, 12, 24, 72, 168) } ?: 24
        autoBackupHours = v; saveInt("autoBackupHours", v)
    }
    fun changeAutoBackupKeep(value: Int) {
        val v = value.takeIf { it in listOf(1, 2, 3, 5, 10) } ?: 3
        autoBackupKeep = v; saveInt("autoBackupKeep", v)
    }
    fun changeSubscriptionUpdateHours(value: Int) {
        val v = value.takeIf { it in listOf(0, 1, 3, 6, 12, 24) } ?: 6
        subscriptionUpdateHours = v; saveInt("subscriptionUpdateHours", v)
    }
    fun changeSubscriptionNotifications(value: Boolean) {
        subscriptionNotifications = value; sp.edit().putBoolean("subscriptionNotifications", value).apply(); legacyUpdate("subscriptionNotifications", value)
    }
    fun changeSubscriptionNotificationPreview(value: Boolean) {
        subscriptionNotificationPreview = value; sp.edit().putBoolean("subscriptionNotificationPreview", value).apply(); legacyUpdate("subscriptionNotificationPreview", value)
    }
    fun changeAutoSourceUpdates(value: Boolean) {
        autoSourceUpdates = value; sp.edit().putBoolean("autoSourceUpdates", value).apply(); legacyUpdate("autoSourceUpdates", value)
    }
    fun changeAutoAppUpdates(value: Boolean) {
        autoAppUpdates = value; sp.edit().putBoolean("autoAppUpdates", value).apply(); legacyUpdate("autoAppUpdates", value)
    }
    fun changeIgnoreAppDowngrade(value: Boolean) {
        ignoreAppDowngrade = value; sp.edit().putBoolean("ignoreAppDowngrade", value).apply(); legacyUpdate("ignoreAppDowngrade", value)
    }
    fun ignoreAppVersion(version: String) {
        ignoredAppUpdate = version
        sp.edit().putString("ignoredAppUpdate", version).apply()
        legacyUpdate("ignoredAppUpdate", version)
    }
    fun ignoreSourceUpdates(versions: Map<String, String>) {
        if (versions.isEmpty()) return
        val merged = ignoredSourceUpdates + versions
        ignoredSourceUpdates = merged
        val obj = JSONObject().apply { merged.forEach { (k, v) -> put(k, v) } }
        sp.edit().putString("ignoredSourceUpdates", obj.toString()).apply()
        legacyUpdate("ignoredSourceUpdates", obj)
    }
    fun clearIgnoredUpdates() {
        ignoredAppUpdate = ""
        ignoredSourceUpdates = emptyMap()
        sp.edit().remove("ignoredAppUpdate").remove("ignoredSourceUpdates").apply()
        runCatching {
            val json = if (file.isFile) JSONObject(file.readText()) else JSONObject()
            json.remove("ignoredAppUpdate")
            json.put("ignoredSourceUpdates", JSONObject())
            file.writeText(json.toString())
        }
    }
    fun changeBackupLibrary(value: Boolean) { backupLibrary = value; sp.edit().putBoolean("backupLibrary", value).apply() }
    fun changeBackupSettings(value: Boolean) { backupSettings = value; sp.edit().putBoolean("backupSettings", value).apply() }
    fun changeBackupSources(value: Boolean) {
        backupSources = value
        if (!value) backupCredentials = false
        sp.edit().putBoolean("backupSources", value).apply()
        if (!value) sp.edit().putBoolean("backupCredentials", false).apply()
    }
    fun changeBackupCredentials(value: Boolean) {
        val v = value && backupSources
        backupCredentials = v
        sp.edit().putBoolean("backupCredentials", v).apply()
    }
    fun changeBackupEncrypted(value: Boolean) { backupEncrypted = value; sp.edit().putBoolean("backupEncrypted", value).apply() }
    fun changeDictionaryReminders(value: Boolean) {
        dictionaryReminders = value
        if (value) {
            // 与旧版 settings_connection.dart 一致：重新开启词典提醒时清空已忽略站点。
            ignoredDictionaries = emptySet()
            val empty = JSONArray().toString()
            sp.edit().putString("tagDownloadIgnoredSources", empty).putString("ignoredDictionaries", empty).apply()
            legacyUpdate("tagDownloadIgnoredSources", JSONArray())
            legacyUpdate("ignoredDictionaries", JSONArray())
        }
        sp.edit().putBoolean("tagDownloadReminders", value).putBoolean("dictionaryReminders", value).apply()
        legacyUpdate("tagDownloadReminders", value)
        legacyUpdate("dictionaryReminders", value)
    }
    fun ignoreDictionarySource(source: String) {
        if (source.isBlank()) return
        val next = ignoredDictionaries + source
        ignoredDictionaries = next
        val arr = JSONArray().apply { next.forEach { put(it) } }
        sp.edit().putString("tagDownloadIgnoredSources", arr.toString()).putString("ignoredDictionaries", arr.toString()).apply()
        legacyUpdate("tagDownloadIgnoredSources", arr)
        legacyUpdate("ignoredDictionaries", arr)
    }
    fun recordSourceUpdateCheck(time: Long = System.currentTimeMillis()) {
        lastSourceUpdate = time.toInt()
        sp.edit().putInt("lastSourceUpdate", time.toInt()).apply()
        legacyUpdate("lastSourceUpdate", time)
    }
    fun changeAlbumCollapsed(value: Boolean) {
        albumCollapsed = value
        sp.edit().putBoolean("albumCollapsed", value).apply()
        legacyUpdate("albumCollapsed", value)
    }
    fun changeAlbumColumns(value: Int) {
        val v = value.coerceIn(1, 6)
        albumColumns = v
        sp.edit().putInt("albumColumns", v).apply()
        legacyUpdate("albumColumns", v)
    }
    fun changeShortRetain(value: Int) {
        val v = value.coerceIn(0, 5)
        shortRetain = v; sp.edit().putInt("shortVideoRetainedCount", v).apply(); legacyUpdate("shortVideoRetainedCount", v)
    }
    fun changeReaderDual(value: String) {
        val v = value.takeIf { it in setOf("off", "landscape", "always") } ?: "off"
        readerDual = v; sp.edit().putString("readerDual", v).apply(); legacyUpdate("readerDual", v)
    }
    fun changeReaderCoverSingle(value: Boolean) {
        readerCoverSingle = value; sp.edit().putBoolean("readerCoverSingle", value).apply(); legacyUpdate("readerCoverSingle", value)
    }
    fun changeReaderSplitWide(value: Boolean) {
        readerSplitWide = value; sp.edit().putBoolean("readerSplitWide", value).apply(); legacyUpdate("readerSplitWide", value)
    }
    fun changeNovelMode(value: String) {
        val v = if (value == "paged") "paged" else "scroll"
        novelMode = v; sp.edit().putString("novelMode", v).apply(); legacyUpdate("novelMode", v)
    }
    fun changeNovelAutoScroll(value: Float) {
        val v = value.coerceIn(10f, 100f)
        novelAutoScroll = v; sp.edit().putFloat("novelAutoScroll", v).apply(); legacyUpdate("novelAutoScroll", v.toDouble())
    }
    fun changeNovelTranslation(value: Boolean) {
        novelTranslation = value; sp.edit().putBoolean("novelTranslation", value).apply(); legacyUpdate("novelTranslation", value)
    }
    fun changeVoiceBackground(value: Boolean) {
        voiceBackground = value; sp.edit().putBoolean("voiceBackgroundPlayback", value).apply(); legacyUpdate("voiceBackgroundPlayback", value)
    }
    fun changeReaderAnimate(value: Boolean) { readerAnimate = value; sp.edit().putBoolean("readerAnimate", value).apply(); legacyUpdate("readerAnimate", value) }
    fun changeReaderGap(value: Float) {
        val v = value.coerceIn(0f, 100f)
        readerGap = v; sp.edit().putFloat("readerGap", v).apply(); legacyUpdate("readerGap", v.toDouble())
    }
    fun changeReaderTapInvertH(value: Boolean) { readerTapInvertH = value; sp.edit().putBoolean("readerTapInvertH", value).apply(); legacyUpdate("readerTapInvertH", value) }
    fun changeReaderTapInvertV(value: Boolean) { readerTapInvertV = value; sp.edit().putBoolean("readerTapInvertV", value).apply(); legacyUpdate("readerTapInvertV", value) }
    fun changeReaderBackground(value: String) {
        val v = value.takeIf { it in setOf("black", "gray", "white") } ?: "black"
        readerBackground = v; sp.edit().putString("readerBackground", v).apply(); legacyUpdate("readerBackground", v)
    }
    fun changeReaderOrientation(value: String) {
        val v = value.takeIf { it in setOf("auto", "portrait", "landscape") } ?: "auto"
        readerOrientation = v; sp.edit().putString("readerOrientation", v).apply(); legacyUpdate("readerOrientation", v)
    }
    fun changeReaderShowPageNumber(value: Boolean) { readerShowPageNumber = value; sp.edit().putBoolean("readerShowPageNumber", value).apply(); legacyUpdate("readerShowPageNumber", value) }
    fun changeReaderDim(value: Float) {
        val v = value.coerceIn(0f, 0.8f)
        readerDim = v; sp.edit().putFloat("readerDim", v).apply(); legacyUpdate("readerDim", v.toDouble())
    }
    fun changeReaderWarm(value: Float) {
        val v = value.coerceIn(0f, 0.5f)
        readerWarm = v; sp.edit().putFloat("readerWarm", v).apply(); legacyUpdate("readerWarm", v.toDouble())
    }
    fun changeReaderGrayscale(value: Boolean) { readerGrayscale = value; sp.edit().putBoolean("readerGrayscale", value).apply(); legacyUpdate("readerGrayscale", value) }
    fun changeReaderInvert(value: Boolean) { readerInvert = value; sp.edit().putBoolean("readerInvert", value).apply(); legacyUpdate("readerInvert", value) }
    fun resetReaderFilters() {
        readerDim = 0f; readerWarm = 0f; readerGrayscale = false; readerInvert = false
        sp.edit().putFloat("readerDim", 0f).putFloat("readerWarm", 0f).putBoolean("readerGrayscale", false).putBoolean("readerInvert", false).apply()
        legacyUpdate("readerDim", 0.0); legacyUpdate("readerWarm", 0.0); legacyUpdate("readerGrayscale", false); legacyUpdate("readerInvert", false)
    }
    fun changeNovelFont(value: String) {
        val v = value.takeIf { it in setOf("system", "serif", "monospace") } ?: "serif"
        novelFont = v; sp.edit().putString("novelFont", v).apply(); legacyUpdate("novelFont", v)
    }
    fun changeNovelLetterSpacing(value: Float) {
        val v = value.coerceIn(0f, 4f)
        novelLetterSpacing = v; sp.edit().putFloat("novelLetterSpacing", v).apply(); legacyUpdate("novelLetterSpacing", v.toDouble())
    }
    fun changeNovelParagraphGap(value: Float) {
        val v = value.coerceIn(0f, 36f)
        novelParagraphGap = v; sp.edit().putFloat("novelParagraphGap", v).apply(); legacyUpdate("novelParagraphGap", v.toDouble())
    }
    fun changeNovelIndent(value: Boolean) { novelIndent = value; sp.edit().putBoolean("novelIndent", value).apply(); legacyUpdate("novelIndent", value) }
    fun changeNovelJustify(value: Boolean) { novelJustify = value; sp.edit().putBoolean("novelJustify", value).apply(); legacyUpdate("novelJustify", value) }
    fun changeNovelMargin(value: Float) {
        val v = value.coerceIn(8f, 48f)
        novelMargin = v; sp.edit().putFloat("novelMargin", v).apply(); legacyUpdate("novelMargin", v.toDouble())
    }
    fun changeNovelBrightness(value: Float) {
        val v = value.coerceIn(-1f, 1f)
        novelBrightness = v; sp.edit().putFloat("novelBrightness", v).apply(); legacyUpdate("novelBrightness", v.toDouble())
    }
    fun changeNovelOrientation(value: String) {
        val v = value.takeIf { it in setOf("auto", "portrait", "landscape") } ?: "auto"
        novelOrientation = v; sp.edit().putString("novelOrientation", v).apply(); legacyUpdate("novelOrientation", v)
    }
    fun changeNovelBold(value: Boolean) { novelBold = value; sp.edit().putBoolean("novelBold", value).apply(); legacyUpdate("novelBold", value) }
    fun changeNovelDim(value: Float) {
        val v = value.coerceIn(0f, 0.7f)
        novelDim = v; sp.edit().putFloat("novelDim", v).apply(); legacyUpdate("novelDim", v.toDouble())
    }
    fun changeNovelAnimate(value: Boolean) { novelAnimate = value; sp.edit().putBoolean("novelAnimate", value).apply(); legacyUpdate("novelAnimate", value) }
    fun changeNovelShowStatus(value: Boolean) { novelShowStatus = value; sp.edit().putBoolean("novelShowStatus", value).apply(); legacyUpdate("novelShowStatus", value) }
    fun changeNovelKeepScreenOn(value: Boolean) { novelKeepScreenOn = value; sp.edit().putBoolean("novelKeepScreenOn", value).apply(); legacyUpdate("novelKeepScreenOn", value) }
    fun changeNovelVolumeKeys(value: Boolean) { novelVolumeKeys = value; sp.edit().putBoolean("novelVolumeKeys", value).apply(); legacyUpdate("novelVolumeKeys", value) }
    fun changeNovelTapToPage(value: Boolean) { novelTapToPage = value; sp.edit().putBoolean("novelTapToPage", value).apply(); legacyUpdate("novelTapToPage", value) }
    fun changeNovelSpeechRate(value: Float) {
        val v = value.coerceIn(0.2f, 0.8f)
        novelSpeechRate = v; sp.edit().putFloat("novelSpeechRate", v).apply(); legacyUpdate("novelSpeechRate", v.toDouble())
    }
    fun changeIncognito(value: Boolean) { incognito = value; sp.edit().putBoolean("incognito", value).apply(); legacyUpdate("incognito", value) }
    fun changeDomainOrder(ordered: List<String>) {
        val known = ordered.filter { it in PARK_DOMAIN_ORDER_DEFAULT }.distinct()
        val next = known + PARK_DOMAIN_ORDER_DEFAULT.filter { it !in known }
        domainOrder = next
        val arr = JSONArray().apply { next.forEach { put(it) } }
        sp.edit().putString("domainOrder", arr.toString()).apply()
        legacyUpdate("domainOrder", arr)
    }
    fun resetDomainOrder() = changeDomainOrder(PARK_DOMAIN_ORDER_DEFAULT)
    fun rememberReplyWithoutAsking(source: String) {
        if (source.isBlank()) return
        val next = replyWithoutAsking + source
        replyWithoutAsking = next
        legacyUpdate("replyWithoutAsking", JSONArray().apply { next.forEach { put(it) } })
    }
}

@Composable
fun LeeParkApp() {
    val context = LocalContext.current
    val activity = context as? Activity
    var runtime by remember { mutableStateOf<LeeParkRuntime?>(null) }
    var initError by remember { mutableStateOf<String?>(null) }
    var database by remember { mutableStateOf<ParkDb?>(null) }
    val prefs = remember { ParkPrefs(context) }

    LaunchedEffect(Unit) {
        try {
            val opened = LeeParkRuntime.open(context)
            runtime = opened
            database = ParkDb(context)
        } catch (error: Throwable) {
            initError = error.message ?: "初始化失败"
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { database?.close() }
            runCatching { runtime?.close() }
        }
    }

    val colors = MiuixTheme.colorScheme
    when {
        initError != null -> ParkInitFailure(initError!!, onRetry = {
            initError = null
            // 重新进入 Activity 会重新打开核心；这里直接重建页面状态。
            activity?.recreate()
        })
        runtime == null || database == null -> ParkLoading("正在打开 LeePark 书库…")
        !prefs.adultConfirmed -> AdultGate(prefs)
        else -> ParkShell(runtime!!, database!!, prefs)
    }
}

@Composable
private fun ParkInitFailure(message: String, onRetry: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().background(colors.background).statusBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ParkIcon("web", colors.error, Modifier.size(48.dp))
        Text(
            "LeePark 打开失败",
            modifier = Modifier.padding(top = 16.dp),
            color = colors.onSurface,
            style = MiuixTheme.textStyles.title2,
        )
        Text(
            message,
            modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
            color = colors.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.body2,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ParkButton("重试", onRetry, Modifier.size(width = 120.dp, height = 44.dp))
            ParkButton("打开旧版界面", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.height(44.dp), primary = false)
        }
    }
}

/** 首次进入的成人内容确认（保持旧 LeePark 引导的关键语义）。 */
@Composable
private fun AdultGate(prefs: ParkPrefs) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(colors.background, colors.surfaceContainer)))
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
    ) {
        Spacer(Modifier.height(28.dp))
        Text("LeePark", color = colors.onSurface, style = MiuixTheme.textStyles.title1)
        Text(
            "本地资源与聚合浏览",
            modifier = Modifier.padding(top = 6.dp),
            color = colors.primary,
            style = MiuixTheme.textStyles.body1,
        )
        Text(
            "LeePark 可打开第三方站点与本地导入内容，其中可能包含仅限成年人观看或阅读的内容。继续前请确认你已达到所在地区的成年年龄，并自行承担浏览责任。",
            modifier = Modifier.padding(top = 20.dp),
            color = colors.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.body1,
        )
        Card(
            modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
            colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("数据与升级说明", color = colors.onSurface, style = MiuixTheme.textStyles.title4)
                Text(
                    "沿用原 LeePark 的 park/park.db 书库。旧站点标识 Leeasmr / Leehaven / eLee / eLee_reverse / nLee 会自动映射为 hentaiasmr / hentaihaven / ehentai / ehentai_reverse / nhentai，收藏与阅读进度随之保留。",
                    modifier = Modifier.padding(top = 8.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.body2,
                )
            }
        }
        Spacer(Modifier.height(28.dp))
        ParkButton("我已满 18 岁，进入 LeePark", { prefs.confirmAdult() }, Modifier.fillMaxWidth().height(52.dp))
        Spacer(Modifier.height(12.dp))
        ParkButton("打开旧版 Flutter 界面", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.fillMaxWidth().height(48.dp), primary = false)
    }
}

private fun parkAppVersion(context: Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

@Composable
private fun ParkShell(runtime: LeeParkRuntime, db: ParkDb, prefs: ParkPrefs) {
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    LaunchedEffect(runtime) {
        withContext(Dispatchers.IO) {
            runCatching { runtime.source.setAppVersion(parkAppVersion(context)) }
            runCatching {
                val dir = ParkSubscriptionBackground.backupDirectory(context)
                val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.ROOT).format(java.util.Date())
                runtime.withRequest { req -> runtime.store.automaticBackupIfDue(dir.path, stamp, req) }
            }
            runCatching {
                com.Leepark.Lee_park.SubscriptionJob.schedule(context, prefs.subscriptionUpdateHours)
                com.Leepark.Lee_park.SubscriptionJob.scheduleBackup(context, prefs.autoBackupHours)
            }
        }
    }
    val barBackdrop = rememberLayerBackdrop()
    val shellScope = rememberCoroutineScope()
    var startupUpdates by remember { mutableStateOf<List<uniffi.park_ffi.PluginChange>?>(null) }
    var startupUpdatesSelected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var startupUpdatesBusy by remember { mutableStateOf(false) }
    var startupUpdatesError by remember { mutableStateOf<String?>(null) }
    var startupUpdatesResult by remember { mutableStateOf<String?>(null) }
    fun closeStartupUpdates() {
        startupUpdates?.forEach { runCatching { it.close() } }
        startupUpdates = null
        startupUpdatesSelected = emptySet()
        startupUpdatesError = null
    }
    DisposableEffect(runtime) {
        onDispose { startupUpdates?.forEach { runCatching { it.close() } } }
    }
    LaunchedEffect(runtime) {
        if (!prefs.autoSourceUpdates) return@LaunchedEffect
        delay(2200)
        try {
            val version = parkAppVersion(context)
            val changes = withContext(Dispatchers.IO) {
                val updates = runtime.withRequest { req -> runtime.source.checkAllPluginUpdates(version, req) }
                val items = runCatching { updates.items() }.getOrDefault(emptyList())
                runCatching { updates.close() }
                items
            }
            prefs.recordSourceUpdateCheck()
            val ignored = prefs.ignoredSourceUpdates
            val kept = ArrayList<uniffi.park_ffi.PluginChange>()
            val selected = HashSet<String>()
            for (change in changes) {
                val (key, versionNew) = pluginChangeIdentity(change.description()) ?: ("" to "")
                if (isIgnoredSourceUpdate(key, versionNew, ignored)) {
                    runCatching { change.close() }
                } else {
                    kept.add(change)
                    if (key.isNotBlank()) selected.add(key)
                }
            }
            if (kept.isNotEmpty()) {
                startupUpdatesSelected = selected
                startupUpdates = kept
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Throwable) {
            // 启动自动检查失败静默，仍可在插件管理页手动检查
        }
    }
    LaunchedEffect(prefs.autoSourceUpdates) {
        if (!prefs.autoSourceUpdates && startupUpdates != null) closeStartupUpdates()
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val stack = remember { mutableStateListOf<ParkScreen>() }
    var lastBackAt by remember { mutableLongStateOf(0L) }
    var searchSeed by remember { mutableStateOf("") }
    var refreshTick by remember { mutableIntStateOf(0) }

    fun push(screen: ParkScreen) { stack.add(screen) }
    fun openWork(work: ParkWork, detail: Boolean = true) {
        if (detail) push(ParkScreen.Detail(work)) else openByMedia(runtime, db, prefs, work, ::push)
    }

    BackHandler {
        if (stack.isNotEmpty()) {
            stack.removeAt(stack.lastIndex)
        } else if (tab != 0) {
            tab = 0
        } else {
            val now = System.currentTimeMillis()
            if (now - lastBackAt < 2000) {
                (context as? Activity)?.finish()
            } else {
                lastBackAt = now
                Toast.makeText(context, "再按一次返回退出 LeePark", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { _ ->
        Box(Modifier.fillMaxSize().background(colors.background)) {
            Box(Modifier.fillMaxSize().layerBackdrop(barBackdrop)) {
            val top = stack.lastOrNull()
            if (top != null) {
                ParkScreenHost(
                    screen = top,
                    runtime = runtime,
                    db = db,
                    prefs = prefs,
                    onBack = { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) },
                    onPush = ::push,
                    onOpenWork = { work -> push(ParkScreen.Detail(work)) },
                    onOpenSource = { source, name, type, category ->
                        push(ParkScreen.SourceBrowse(source, name, type, category))
                    },
                    onRefresh = { refreshTick++ },
                )
            } else {
                Box(Modifier.fillMaxSize()) {
                    when (tab) {
                        0 -> DiscoverScreen(
                            runtime = runtime,
                            prefs = prefs,
                            refreshTick = refreshTick,
                            onOpenSource = { source, name, type, category ->
                                push(ParkScreen.SourceBrowse(source, name, type, category))
                            },
                            onSearch = { query ->
                                searchSeed = query
                                push(ParkScreen.Search(null))
                            },
                            onOpenWork = { work -> push(ParkScreen.Detail(work)) },
                        )
                        1 -> LibraryScreen(
                            db = db,
                            prefs = prefs,
                            runtime = runtime,
                            refreshTick = refreshTick,
                            onOpenDetail = { work -> push(ParkScreen.Detail(work)) },
                            onOpenReader = { work, chapter -> push(ParkScreen.Reader(work, chapter)) },
                            onSearch = { push(ParkScreen.Search(null)) },
                            onOpenPlaylists = { push(ParkScreen.AuthorPlaylists) },
                        )
                        2 -> DownloadsScreen(runtime = runtime, db = db, prefs = prefs, onOpenLegacy = { push(ParkScreen.Legacy) }, onOpenMigration = { push(ParkScreen.Migration()) })
                        else -> ProfileScreen(
                            db = db, prefs = prefs,
                            onOpenSettings = { push(ParkScreen.Settings) },
                            onOpenHistory = { push(ParkScreen.History) },
                            onOpenSubscriptions = { push(ParkScreen.Subscriptions) },
                            onOpenShortVideo = { push(ParkScreen.ShortVideo()) },
                            onOpenVoice = { push(ParkScreen.Voice()) },
                            onOpenTavern = { push(ParkScreen.Tavern) },
                            onOpenMigration = { push(ParkScreen.Migration()) },
                            onOpenAuthorPlaylists = { push(ParkScreen.AuthorPlaylists) },
                            onOpenLegacy = { push(ParkScreen.Legacy) },
                            onOpenWeb = { push(ParkScreen.Web("https://example.com")) },
                            onRefresh = { refreshTick++ },
                        )
                    }
                }
            }
            }
            if (stack.isEmpty()) {
                ParkFloatingBar(
                    items = listOf(
                        "发现" to "discover",
                        "收藏" to "favorite",
                        "下载" to "download",
                        "我的" to "profile",
                    ),
                    selected = tab,
                    badges = remember(refreshTick) {
                        val counts = runCatching { db.counts() }.getOrDefault(Triple(0, 0, 0))
                        listOf(0, counts.first, counts.third, 0)
                    },
                    onSelect = { tab = it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                    backdrop = barBackdrop,
                )
            }
        }
        StartupPluginUpdatesSheet(
            updates = startupUpdates,
            selectedKeys = startupUpdatesSelected,
            busy = startupUpdatesBusy,
            message = startupUpdatesError,
            onToggle = { key, checked ->
                startupUpdatesSelected = if (checked) startupUpdatesSelected + key else startupUpdatesSelected - key
            },
            onLater = { if (!startupUpdatesBusy) closeStartupUpdates() },
            onIgnoreAll = {
                if (!startupUpdatesBusy) {
                    val versions = HashMap<String, String>()
                    startupUpdates.orEmpty().forEach { change ->
                        pluginChangeIdentity(change.description())?.let { (key, version) ->
                            versions[key] = version
                        }
                    }
                    if (versions.isNotEmpty()) prefs.ignoreSourceUpdates(versions)
                    closeStartupUpdates()
                }
            },
            onApply = { chosen ->
                if (!startupUpdatesBusy) {
                    startupUpdatesBusy = true
                    startupUpdatesError = null
                    shellScope.launch {
                        try {
                            val version = parkAppVersion(context)
                            var ok = 0
                            var failed = 0
                            withContext(Dispatchers.IO) {
                                runtime.withRequest { req ->
                                    for (change in chosen) {
                                        try {
                                            val offer = runtime.source.previewPluginChange(change, version, req)
                                            try {
                                                runtime.source.confirmPlugin(offer, ParkRecoveryBrowser, req)
                                                ok++
                                            } finally {
                                                runCatching { offer.close() }
                                            }
                                        } catch (_: Throwable) {
                                            failed++
                                        }
                                    }
                                }
                            }
                            closeStartupUpdates()
                            startupUpdatesResult = "插件更新完成：成功 $ok，失败 $failed"
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (t: Throwable) {
                            startupUpdatesError = "插件更新失败：${t.message ?: sourceErrorText(t)}"
                        } finally {
                            startupUpdatesBusy = false
                        }
                    }
                }
            },
        )
        val startupMessage = startupUpdatesResult
        ParkDialog(
            show = startupMessage != null,
            title = "插件更新完成",
            message = startupMessage.orEmpty(),
            confirm = "好",
            dismiss = null,
            onConfirm = { startupUpdatesResult = null },
            onDismiss = { startupUpdatesResult = null },
        )
    }
}

/** 根据来源类型把详情页的“继续”/章节点击分派到对应阅读器或播放器。 */
fun openByMedia(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    work: ParkWork,
    push: (ParkScreen) -> Unit,
    chapterId: String? = null,
) {
    val sourceType = runCatching {
        JSONObject(runtime.sourceManifestJson(work.source)).optString("type")
    }.getOrDefault(work.mediaKind)
    val kind = work.mediaKind.ifBlank { sourceType }
    when {
        kind == "voice" || kind == "asmr" -> push(ParkScreen.Voice(work, work.source))
        kind == "novel" -> push(ParkScreen.Novel(work, chapterId))
        kind == "shortVideo" || work.category == "shortvideo" -> push(ParkScreen.ShortVideo(work, work.source))
        kind == "video" || kind == "anime" || work.category == "anime" || work.category == "jav" -> push(ParkScreen.Video(work, chapterId))
        kind == "onlineGame" || kind == "game" -> push(ParkScreen.Game(work))
        kind == "album" || work.category == "gallery" || work.category == "illustration" -> push(ParkScreen.Album(work, work.source))
        kind == "tavern" -> push(ParkScreen.Detail(work))
        else -> push(ParkScreen.Reader(work, chapterId))
    }
}

@Composable
private fun ParkScreenHost(
    screen: ParkScreen,
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    onBack: () -> Unit,
    onPush: (ParkScreen) -> Unit,
    onOpenWork: (ParkWork) -> Unit,
    onOpenSource: (String, String, String, String) -> Unit,
    onRefresh: () -> Unit,
) {
    when (screen) {
        is ParkScreen.SourceBrowse -> SourceBrowseScreen(runtime, db, prefs, screen, onBack, onOpenWork)
        is ParkScreen.Search -> SearchScreen(runtime, db, prefs, screen, onBack, onOpenWork)
        is ParkScreen.Detail -> {
            val work = screen.work
            val manifestType = remember(work.source) {
                runCatching { JSONObject(runtime.sourceManifestJson(work.source)).optString("type") }.getOrDefault("")
            }
            if (manifestType == "tavern" || work.mediaKind == "tavern") {
                TavernResourceDetailScreen(
                    runtime = runtime, db = db, prefs = prefs,
                    source = work.source, workId = work.id, title = work.title,
                    cover = work.cover, summaryJson = work.rawJson,
                    onBack = onBack, onOpenWork = onOpenWork,
                )
            } else {
                DetailScreen(runtime, db, prefs, work, onBack, onPush, onOpenWork)
            }
        }
        is ParkScreen.Reader -> ReaderScreen(runtime, db, prefs, screen.work, screen.chapterId, onBack, onPush, startPage = screen.startPage)
        is ParkScreen.Video -> VideoScreen(
            runtime, db, prefs, screen.work, screen.chapterId, onBack, onPush,
            playlist = screen.playlist,
            initialPlaylistIndex = screen.playlistIndex,
            incognito = screen.incognito,
        )
        is ParkScreen.ShortVideo -> ShortVideoScreen(
            runtime, db, prefs, screen, onBack,
            onOpenDetail = { work -> onOpenWork(work) },
            onOpenSettings = { onPush(ParkScreen.Settings) },
            onOpenSourceSettings = { key -> onPush(ParkScreen.SourceOptions(key)) },
            onOpenSearch = { key -> onPush(ParkScreen.Search(key)) },
        )
        is ParkScreen.Novel -> NovelScreen(runtime, db, prefs, screen.work, screen.chapterId, onBack)
        is ParkScreen.Voice -> VoiceScreen(runtime, db, prefs, screen, onBack)
        is ParkScreen.Game -> GameScreen(runtime, prefs, screen.work, onBack)
        is ParkScreen.Album -> AlbumScreen(runtime, db, prefs, screen, onBack, onOpenWork)
        ParkScreen.Tavern -> TavernScreen(runtime, db, prefs, onBack)
        is ParkScreen.Web -> WebScreen(runtime, screen.url, screen.title, onBack)
        is ParkScreen.AuthorPlaylist -> AuthorPlaylistScreen(
            runtime, prefs, screen.work, screen.authorUrl, screen.author, onBack,
            onOpenWork = { work -> onOpenWork(work) },
            onPush = onPush,
        )
        ParkScreen.AuthorPlaylists -> AuthorPlaylistsScreen(runtime, db, prefs, onBack, onOpenWork = onOpenWork, onPush = onPush)
        is ParkScreen.Comments -> CommentsScreen(runtime, prefs, screen.work, onBack)
        ParkScreen.PluginUpdates -> PluginUpdatesScreen(runtime, prefs, onBack)
        ParkScreen.PluginManager -> PluginManagerScreen(runtime, prefs, onBack)
        is ParkScreen.Migration -> MigrationScreen(db, runtime, prefs, onBack, onRefresh, initialSeed = screen.seed)
        ParkScreen.Settings -> SettingsScreen(prefs, db, runtime, onBack, onPush)
        ParkScreen.History -> HistoryScreen(db, prefs, onBack, onOpenWork)
        ParkScreen.Subscriptions -> SubscriptionsScreen(runtime, db, prefs, onBack, onOpenWork)
        ParkScreen.Dictionary -> DictionaryManagerScreen(runtime, prefs, onBack)
        is ParkScreen.SourceOptions -> SourceOptionsScreen(
            runtime = runtime, prefs = prefs, source = screen.source,
            onBack = onBack,
        )
        ParkScreen.Legacy -> LegacyScreen(prefs, onBack, onRefresh)
    }
}

/** 旧 Flutter 界面的回退入口（独立 Activity，仍运行于 :leepark）。 */
@Composable
fun LegacyScreen(prefs: ParkPrefs, onBack: () -> Unit, onRefresh: () -> Unit) {
    val context = LocalContext.current
    ParkPage("旧版界面（Flutter 回退）", onBack = onBack) {
        Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
            ParkCard {
                Column(Modifier.padding(16.dp)) {
                    Text("原生界面已接入 Rust 核心", color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.title4)
                    Text(
                        "壳、发现、收藏、下载、设置、搜索、详情、图片阅读器、视频播放器、短视频、小说、音声、游戏、相册、酒馆、网页与迁移入口已改为 Compose + Miuix，并接通 Rust 核心。详情页更多操作/缩略图/标签屏蔽/章节多选、阅读器按作品覆盖阅读模式与长按保存分享、订阅单帖画廊缩放与下载、酒馆来源插件资源详情/原文件导出/关联资源、作者播单总览、插件分类拖拽与测速排序持久化等已补齐。\n\n仍保留旧版回退入口的少量次级能力：视频播放器少量次级交互、酒馆聊天页少数交互与旧 API Key 重新输入、全局 Flutter 兜底/排障入口；旧界面仍共享同一 park 书库与设置文件。",
                        modifier = Modifier.padding(top = 8.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
            }
            ParkSpacer(16.dp)
            ParkButton("打开旧版 Flutter LeePark", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.fillMaxWidth().height(48.dp))
        }
    }
}


/** 打开旧 Flutter LeePark 界面（仍在 :leepark 进程），仅作为原生未覆盖功能的回退。 */
object LeeparkLegacyBridge {
    fun openLegacy(context: Context) {
        val intent = Intent(context, com.Leepark.Lee_park.MainActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        context.startActivity(intent)
    }

    fun openLegacyNow(context: Context) = openLegacy(context)
}
