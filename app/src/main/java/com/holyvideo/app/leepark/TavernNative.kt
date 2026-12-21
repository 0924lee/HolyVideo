package com.holyvideo.app.leepark

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** 原生酒馆 API 密钥存储：独立 EncryptedSharedPreferences，不改动旧版 flutter_secure_storage/secretRef。 */
object NativeSecureStore {
    private fun prefs(context: Context) = try {
        val master = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, "leepark_native_secure", master,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (_: Throwable) {
        context.getSharedPreferences("leepark_native_secure_fallback", Context.MODE_PRIVATE)
    }

    fun get(context: Context, key: String): String? = runCatching { prefs(context).getString(key, null) }.getOrNull()
    fun put(context: Context, key: String, value: String) {
        runCatching { prefs(context).edit().putString(key, value).apply() }
    }
}

data class TavernApiConfig(
    val baseUrl: String,
    val model: String,
    val apiKey: String,
    val temperature: Double,
    val maxTokens: Int,
    val systemPrompt: String,
)

/**
 * 原生酒馆配置：基础字段优先读原生 `park/tavern_native_api.json`，没有时回退到旧版
 * `park/tavern_api.json` 的 baseUrl/model/temperature/maxTokens/systemPrompt；
 * API Key 只读原生 EncryptedSharedPreferences（无法解密旧版 flutter_secure_storage 密钥，
 * 需要用户在原生设置中重新输入一次）。保存时只写原生文件/key，不破坏旧版配置。
 */
object TavernNativeConfig {
    private fun nativeFile(context: Context) = File(File(context.filesDir, "park"), "tavern_native_api.json")
    private fun legacyFile(context: Context) = File(File(context.filesDir, "park"), "tavern_api.json")

    private fun keyName(baseUrl: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(baseUrl.trim().trimEnd('/').toByteArray())
        return "tavern_key_" + digest.take(12).joinToString("") { "%02x".format(it) }
    }

    fun read(context: Context): TavernApiConfig? {
        val native = runCatching { JSONObject(nativeFile(context).readText()) }.getOrNull()
        val legacy = runCatching { JSONObject(legacyFile(context).readText()) }.getOrNull()
        val base = native?.optString("baseUrl")?.trim().orEmpty().ifBlank { legacy?.optString("baseUrl")?.trim().orEmpty() }
        val model = native?.optString("model")?.trim().orEmpty().ifBlank { legacy?.optString("model")?.trim().orEmpty() }
        val temperature = native?.optDouble("temperature", Double.NaN)?.takeIf { !it.isNaN() }
            ?: legacy?.optDouble("temperature", 0.7) ?: 0.7
        val maxTokens = native?.optInt("maxTokens", 0)?.takeIf { it > 0 }
            ?: legacy?.optInt("maxTokens", 4096)?.takeIf { it > 0 } ?: 4096
        val prompt = native?.optString("systemPrompt").orEmpty().ifBlank { legacy?.optString("systemPrompt").orEmpty() }
        if (base.isBlank() && model.isBlank()) return null
        val key = if (base.isNotBlank()) NativeSecureStore.get(context, keyName(base)).orEmpty() else ""
        return TavernApiConfig(base, model, key, temperature.coerceIn(0.0, 2.0), maxTokens.coerceIn(1, 32768), prompt)
    }

    fun save(context: Context, baseUrl: String, model: String, apiKey: String, temperature: Double, maxTokens: Int, systemPrompt: String) {
        val base = baseUrl.trim().trimEnd('/')
        runCatching {
            val file = nativeFile(context)
            file.parentFile?.mkdirs()
            val json = JSONObject().apply {
                put("baseUrl", base)
                put("model", model.trim())
                put("temperature", temperature.coerceIn(0.0, 2.0))
                put("maxTokens", maxTokens.coerceIn(1, 32768))
                if (systemPrompt.isNotBlank()) put("systemPrompt", systemPrompt) else remove("systemPrompt")
            }
            file.writeText(json.toString())
        }
        if (apiKey.isNotBlank() && base.isNotBlank()) {
            NativeSecureStore.put(context, keyName(base), apiKey.trim())
        }
    }
}
