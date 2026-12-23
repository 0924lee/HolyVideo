package com.holyvideo.app.ui.compose

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.holyvideo.app.R
import com.holyvideo.app.leepark.ParkLanguage
import org.json.JSONObject

/**
 * 宿主界面多语言：中文原文作为 key，先查 LeePark 现有词库（res/raw/leepark_*），
 * 再查宿主补充词库（res/raw/host_*），非中文语言缺词时回退英文，最后回退原文。
 */
class HostStrings internal constructor(
    val language: String,
    private val primary: Map<String, String>,
    private val fallback: Map<String, String>,
) {
    fun tr(key: String, params: Map<String, String> = emptyMap()): String {
        val value = primary[key] ?: fallback[key] ?: key
        if (params.isEmpty()) return value
        var out = value
        for ((name, replacement) in params) out = out.replace("{$name}", replacement)
        return out
    }

    companion object {
        val Identity = HostStrings("zh-Hans", emptyMap(), emptyMap())
    }
}

object HostCopy {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, HostStrings>()

    fun strings(context: Context, language: String = ""): HostStrings =
        stringsFor(context, ParkLanguage.effectiveTag(context, language))

    fun stringsFor(context: Context, effectiveTag: String): HostStrings {
        val tag = if (effectiveTag in ParkLanguage.supported) effectiveTag else "en"
        return cache.getOrPut(tag) { load(context.applicationContext, tag) }
    }

    fun tr(context: Context, key: String, params: Map<String, String> = emptyMap()): String =
        strings(context).tr(key, params)

    private fun load(context: Context, tag: String): HostStrings {
        if (tag == "zh-Hans") return HostStrings("zh-Hans", emptyMap(), emptyMap())
        val primary = linkedMapOf<String, String>()
        primary.putAll(read(context, "leepark", tag))
        primary.putAll(read(context, "host", tag))
        val fallback = if (tag == "zh-Hant") emptyMap() else linkedMapOf<String, String>().apply {
            putAll(read(context, "leepark", "en"))
            putAll(read(context, "host", "en"))
        }
        return HostStrings(tag, primary, fallback)
    }

    private fun resourceId(prefix: String, tag: String): Int = when (prefix) {
        "host" -> when (tag) {
            "en" -> R.raw.host_en
            "zh-Hans" -> R.raw.host_zh_hans
            "zh-Hant" -> R.raw.host_zh_hant
            "ja" -> R.raw.host_ja
            "ko" -> R.raw.host_ko
            "es" -> R.raw.host_es
            "ru" -> R.raw.host_ru
            "ar" -> R.raw.host_ar
            else -> 0
        }
        else -> when (tag) {
            "en" -> R.raw.leepark_en
            "zh-Hans" -> R.raw.leepark_zh_hans
            "zh-Hant" -> R.raw.leepark_zh_hant
            "ja" -> R.raw.leepark_ja
            "ko" -> R.raw.leepark_ko
            "es" -> R.raw.leepark_es
            "ru" -> R.raw.leepark_ru
            "ar" -> R.raw.leepark_ar
            else -> 0
        }
    }

    private fun read(context: Context, prefix: String, tag: String): Map<String, String> {
        val id = resourceId(prefix, tag)
        if (id == 0) return emptyMap()
        val raw = runCatching {
            context.resources.openRawResource(id).bufferedReader().use { it.readText() }
        }.getOrNull() ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val out = HashMap<String, String>(obj.length())
            for (key in obj.keys()) {
                val value = obj.optString(key)
                if (value.isNotEmpty() && value != key) out[key] = value
            }
            out
        }.getOrDefault(emptyMap())
    }
}

val LocalHostStrings = compositionLocalOf { HostStrings.Identity }

@Composable
fun HostLocalization(language: String = "", content: @Composable () -> Unit) {
    val context = LocalContext.current
    val effective = remember(language, context) { ParkLanguage.effectiveTag(context, language) }
    val strings = remember(effective) { HostCopy.stringsFor(context, effective) }
    val direction = if (ParkLanguage.isRtl(effective)) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(
        LocalHostStrings provides strings,
        LocalLayoutDirection provides direction,
        content = content,
    )
}

@Composable
fun hostTr(key: String, params: Map<String, String> = emptyMap()): String =
    LocalHostStrings.current.tr(key, params)

fun hostText(context: Context, key: String, params: Map<String, String> = emptyMap()): String =
    HostCopy.tr(context, key, params)
