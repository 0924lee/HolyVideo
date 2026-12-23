package com.holyvideo.app.leepark

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import java.io.File
import java.util.Locale

/**
 * 宿主与 LeePark 共用的界面语言快照（`filesDir/leepark_language`）。
 *
 * 空字符串表示跟随系统。独立进程的 LeePark 直接读这个普通文件，不走 DataStore；
 * 旧版本保存在 `park/settings.json` 的 `language` 在没有新快照文件时继续生效。
 */
object ParkLanguage {
    const val FILE_NAME = "leepark_language"
    val supported = setOf("zh-Hans", "zh-Hant", "en", "ja", "ko", "es", "ru", "ar")

    /** 顺序与 LeePark 设置页原有的界面语言选项一致；第一项为跟随系统。 */
    val options: List<Pair<String, String>> = listOf(
        "" to "跟随系统",
        "zh-Hans" to "简体中文",
        "zh-Hant" to "繁體中文",
        "en" to "English",
        "ja" to "日本語",
        "ko" to "한국어",
        "es" to "Español",
        "ru" to "Русский",
        "ar" to "العربية",
    )

    fun file(context: Context): File = File(context.applicationContext.filesDir, FILE_NAME)

    /** 没有共享快照时返回 null；空字符串是有效值，表示用户主动选择了跟随系统。 */
    fun readOrNull(context: Context): String? {
        val target = file(context)
        if (!target.isFile) return null
        val raw = runCatching { target.readText().trim() }.getOrNull() ?: return null
        if (raw.isEmpty()) return ""
        return raw.takeIf { it in supported } ?: ""
    }

    /** 旧版 LeePark 设置的 language 字段，只在尚无共享快照时用于迁移。 */
    fun legacy(context: Context): String {
        val target = File(context.applicationContext.filesDir, "park/settings.json")
        if (!target.isFile) return ""
        return runCatching { org.json.JSONObject(target.readText()).optString("language") }
            .getOrDefault("")
            .takeIf { it in supported }
            .orEmpty()
    }

    fun selected(context: Context): String = readOrNull(context) ?: legacy(context)

    fun selectedOrDefault(context: Context): String = selected(context).ifEmpty {
        effectiveTag(context, "")
    }

    fun write(context: Context, tag: String) {
        val code = if (tag in supported) tag else ""
        writeText(file(context), code)
    }

    fun effectiveTag(context: Context, selected: String = selected(context)): String {
        if (selected in supported) return selected
        return systemTag(context.resources.configuration.locales)
    }

    fun systemTag(locales: LocaleList? = null): String {
        val list = locales ?: LocaleList.getDefault()
        for (index in 0 until list.size()) {
            val locale = list[index]
            val language = locale.language.lowercase(Locale.ROOT)
            if (language == "zh") {
                val script = locale.script.lowercase(Locale.ROOT)
                if (script == "hant") return "zh-Hant"
                if (script == "hans") return "zh-Hans"
                val country = locale.country.uppercase(Locale.ROOT)
                return if (country in setOf("TW", "HK", "MO")) "zh-Hant" else "zh-Hans"
            }
            if (language in supported) return language
        }
        return "en"
    }

    fun isRtl(tag: String): Boolean = Locale.forLanguageTag(tag).language == "ar"

    fun displayName(tag: String): String =
        options.firstOrNull { it.first == tag }?.second ?: options.first().second

    /** 宿主与 LeePark 入口 Activity 共用的语言上下文包装。 */
    fun wrap(base: Context): Context {
        val locale = Locale.forLanguageTag(effectiveTag(base))
        Locale.setDefault(locale)
        val configuration = Configuration(base.resources.configuration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        return base.createConfigurationContext(configuration)
    }

    private fun writeText(target: File, value: String) {
        val parent = target.parentFile ?: return
        if (!parent.exists() && !parent.mkdirs()) return
        val temp = File(parent, "${target.name}.tmp")
        val wrote = runCatching {
            temp.writeText(value)
            temp.isFile
        }.getOrDefault(false)
        if (!wrote) {
            temp.delete()
            return
        }
        if (target.exists() && !target.delete()) {
            temp.delete()
            return
        }
        if (!temp.renameTo(target)) {
            val copied = runCatching { temp.copyTo(target, overwrite = true) }.isSuccess
            temp.delete()
            if (!copied) return
        }
    }
}
