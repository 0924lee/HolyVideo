package com.holyvideo.app.xcollect

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * auth_token and ct0 stay in an encrypted private file. There is no plaintext fallback.
 */
class XCookieStore(context: Context) {
    private val appContext = context.applicationContext
    private var prefs: SharedPreferences? = null

    fun hasSaved(): Boolean = load() != null

    fun load(): XSession? {
        val file = open()
        val token = file.getString(KEY_AUTH, "").orEmpty()
        val ct0 = file.getString(KEY_CT0, "").orEmpty()
        if (token.isBlank() || ct0.isBlank()) return null
        return XSession(token, ct0)
    }

    fun save(session: XSession) {
        session.validate()
        open().edit().putString(KEY_AUTH, session.authToken).putString(KEY_CT0, session.ct0).apply()
    }

    fun forget() {
        open().edit().clear().apply()
    }

    private fun open(): SharedPreferences {
        prefs?.let { return it }
        try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            val created = EncryptedSharedPreferences.create(
                appContext,
                FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
            prefs = created
            return created
        } catch (error: Exception) {
            if (error is XCollectException) throw error
            throw XCollectException("这台手机无法加密保存登录状态。这次仍可生成，但不会记住。")
        }
    }

    companion object {
        const val FILE = "holyvideo_x_cookies"
        private const val KEY_AUTH = "auth_token"
        private const val KEY_CT0 = "ct0"
    }
}
