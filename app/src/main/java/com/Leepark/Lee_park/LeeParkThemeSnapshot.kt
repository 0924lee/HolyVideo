package com.Leepark.Lee_park

import android.content.Context
import java.io.File

/**
 * 宿主主题快照，供 :leepark 进程读取。
 * 不经过 DataStore，避免独立进程打开 holyvideo preferences。
 * 文件内容为 ThemeChoice.stored：system / light / dark。
 */
internal object LeeParkThemeSnapshot {
    const val FILE_NAME = "leepark_theme"
    private val VALID = setOf("system", "light", "dark")

    fun file(context: Context): File =
        File(context.applicationContext.filesDir, FILE_NAME)

    fun write(context: Context, choice: String) = write(file(context), choice)

    fun write(target: File, choice: String) {
        val value = choice.trim().lowercase()
        if (value !in VALID) return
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
        if (!target.isFile || target.length() == 0L) return null
        val text = runCatching { target.readText().trim().lowercase() }.getOrNull() ?: return null
        return text.takeIf { it in VALID }
    }
}
