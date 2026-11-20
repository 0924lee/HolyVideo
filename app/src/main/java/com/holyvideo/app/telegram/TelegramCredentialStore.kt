package com.holyvideo.app.telegram

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.SecureRandom

/**
 * api_id, api_hash, and the TDLib database key stay in an encrypted file.
 * Nothing here is written into a catalog or a log.
 */
class TelegramCredentialStore(context: Context) {
    private val appContext = context.applicationContext
    private var prefs: SharedPreferences? = null

    fun hasApi(): Boolean = apiId() > 0 && apiHash().isNotBlank()

    fun apiId(): Int = open()?.getInt(KEY_API_ID, 0) ?: 0

    fun apiHash(): String = open()?.getString(KEY_API_HASH, "").orEmpty()

    fun saveApi(apiId: Int, apiHash: String) {
        if (apiId <= 0 || apiHash.isBlank()) throw TelegramException("api_id 和 api_hash 都要填。")
        val file = open() ?: throw TelegramException("这台手机无法加密保存 Telegram 配置。")
        file.edit().putInt(KEY_API_ID, apiId).putString(KEY_API_HASH, apiHash.trim()).apply()
    }

    fun clearApi() {
        open()?.edit()?.remove(KEY_API_ID)?.remove(KEY_API_HASH)?.apply()
        clearSession()
    }

    fun isReady(): Boolean = open()?.getBoolean(KEY_READY, false) == true

    fun markReady(ready: Boolean) {
        open()?.edit()?.putBoolean(KEY_READY, ready)?.apply()
    }

    fun encryptionKey(): ByteArray {
        val file = open() ?: throw TelegramException("这台手机无法加密保存 Telegram 会话。")
        val existing = file.getString(KEY_DB, "")
        if (!existing.isNullOrBlank()) {
            return Base64.decode(existing, Base64.NO_WRAP)
        }
        val created = ByteArray(32).also { SecureRandom().nextBytes(it) }
        file.edit().putString(KEY_DB, Base64.encodeToString(created, Base64.NO_WRAP)).apply()
        return created
    }

    fun clearSession() {
        open()?.edit()?.remove(KEY_DB)?.putBoolean(KEY_READY, false)?.apply()
    }

    private fun open(): SharedPreferences? {
        prefs?.let { return it }
        return try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            ).also { prefs = it }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val FILE = "holyvideo_telegram"
        private const val KEY_API_ID = "api_id"
        private const val KEY_API_HASH = "api_hash"
        private const val KEY_DB = "db_key"
        private const val KEY_READY = "ready"
    }
}

class TelegramException(
    message: String,
    val needsJoin: Boolean = false,
    val floodSeconds: Int? = null,
) : Exception(message)
