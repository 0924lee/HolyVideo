package com.Leepark.Lee_park

import android.content.Context
import android.os.Build
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.AppearancePolicy
import com.holyvideo.app.shell.stored
import java.io.File

/**
 * 宿主主题快照，供 :leepark 进程读取。
 * 不经由 DataStore，避免独立进程打开 holyvideo preferences。
 *
 * 兼容旧格式：纯文本 `system / light / dark`。
 * 新格式为固定字段的 JSON，同步宿主完整 Appearance：
 * theme / monet / blur / glass / floatingBar / customBackground /
 * backgroundOpacity / accent。blur、glass、monet 已按 Android SDK 门槛计算为生效值。
 */
internal object LeeParkThemeSnapshot {
    const val FILE_NAME = "leepark_theme"
    private val VALID = setOf("system", "light", "dark")
    private val FIELD = Regex("\"([a-zA-Z]+)\"\\s*:\\s*(?:\"([^\"]*)\"|(-?\\d+)|(true|false))")

    fun file(context: Context): File =
        File(context.applicationContext.filesDir, FILE_NAME)

    /** 旧格式写入，保留给单元测试与旧调用方。 */
    fun write(context: Context, choice: String) = write(file(context), choice)

    fun write(target: File, choice: String) {
        val value = choice.trim().lowercase()
        if (value !in VALID) return
        writeText(target, value)
    }

    /** 同步宿主完整外观；SDK 不满足的模糊/玻璃在此按宿主策略回退为关闭。 */
    fun write(context: Context, appearance: Appearance) =
        write(file(context), appearance)

    fun write(target: File, appearance: Appearance, sdk: Int = Build.VERSION.SDK_INT) {
        val effective = AppearancePolicy.effective(appearance, sdk)
        val encoded = buildString {
            append("{\"theme\":\"").append(appearance.choice.stored).append("\",")
            append("\"monet\":").append(effective.monet).append(',')
            append("\"blur\":").append(effective.blur).append(',')
            append("\"glass\":").append(effective.glass).append(',')
            append("\"floatingBar\":").append(effective.floatingBar).append(',')
            append("\"customBackground\":").append(appearance.customBackground).append(',')
            append("\"backgroundOpacity\":").append(appearance.backgroundOpacity).append(',')
            append("\"accent\":").append(Appearance.ACCENT).append('}')
        }
        writeText(target, encoded)
    }

    private fun writeText(target: File, value: String) {
        val parent = target.parentFile ?: return
        if (!parent.exists() && !parent.mkdirs()) return
        val temp = File(parent, "${target.name}.tmp")
        val wrote = runCatching {
            temp.writeText(value)
            temp.isFile && temp.length() > 0L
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

    fun read(context: Context): String? = read(file(context))

    fun read(target: File): String? {
        val raw = rawText(target) ?: return null
        if (raw.startsWith("{")) {
            val map = decode(raw) ?: return null
            return (map["theme"] as? String)?.takeIf { it in VALID }
        }
        return raw.lowercase().takeIf { it in VALID }
    }

    /** 完整外观 Map，供 Flutter 主题桥接读取。旧格式只包含 theme。 */
    fun readMap(context: Context): Map<String, Any>? = readMap(file(context))

    fun readMap(target: File): Map<String, Any>? =
        rawText(target)?.let(::decode)

    fun readAppearance(context: Context): Map<String, Any>? = readMap(context)

    private fun rawText(target: File): String? {
        if (!target.isFile || target.length() == 0L) return null
        return runCatching { target.readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    internal fun decode(raw: String): Map<String, Any>? {
        val text = raw.trim()
        if (!text.startsWith("{")) {
            val theme = text.lowercase().takeIf { it in VALID } ?: return null
            return linkedMapOf("theme" to theme)
        }
        val result = linkedMapOf<String, Any>()
        for (match in FIELD.findAll(text)) {
            val key = match.groupValues[1]
            val stringValue = match.groupValues[2]
            val numberValue = match.groupValues[3]
            val boolValue = match.groupValues[4]
            result[key] = when {
                stringValue.isNotEmpty() -> stringValue
                numberValue.isNotEmpty() -> numberValue.toLongOrNull() ?: 0L
                boolValue == "true" -> true
                boolValue == "false" -> false
                else -> continue
            }
        }
        val theme = (result["theme"] as? String)?.lowercase()
        if (theme == null || theme !in VALID) return null
        result["theme"] = theme
        return result
    }
}
