package com.holyvideo.app.pikpak

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import io.github.nihildigit.pikpak.Session
import io.github.nihildigit.pikpak.SessionStore
import io.github.nihildigit.pikpak.generateDeviceId
import java.security.MessageDigest
import kotlinx.serialization.json.Json

/**
 * Refresh token, optional password, and device id stay in an encrypted file.
 * If the keystore cannot open, nothing is written in the clear.
 */
class PikPakCredentialStore(context: Context) {
    private val appContext = context.applicationContext
    private var prefs: SharedPreferences? = null
    private val json = Json { ignoreUnknownKeys = true }

    fun hasSession(): Boolean {
        val account = lastAccount()
        if (account.isBlank()) return false
        return open()?.contains(sessionKey(account)) == true
    }

    fun lastAccount(): String = open()?.getString(KEY_LAST, "").orEmpty()

    fun rememberPassword(account: String): Boolean =
        open()?.getBoolean(rememberKey(account), false) == true

    fun password(account: String): String = open()?.getString(passwordKey(account), "").orEmpty()

    fun clearLastAccount() {
        open()?.edit()?.remove(KEY_LAST)?.apply()
    }

    fun deviceId(account: String): String {
        val file = open() ?: throw IllegalStateException("这台手机无法加密保存登录。")
        val existing = file.getString(deviceKey(account), "").orEmpty()
        if (existing.isNotBlank()) return existing
        val created = generateDeviceId()
        file.edit().putString(deviceKey(account), created).apply()
        return created
    }

    fun savePassword(account: String, password: String) {
        val file = open() ?: throw IllegalStateException("这台手机无法加密保存登录。")
        file.edit().putBoolean(rememberKey(account), true).putString(passwordKey(account), password).apply()
    }

    fun clearPassword(account: String) {
        open()?.edit()?.putBoolean(rememberKey(account), false)?.remove(passwordKey(account))?.apply()
    }

    fun setLastAccount(account: String) {
        val file = open() ?: throw IllegalStateException("这台手机无法加密保存登录。")
        file.edit().putString(KEY_LAST, account).apply()
    }

    fun forgetAll() {
        val account = lastAccount()
        val editor = open()?.edit() ?: return
        if (account.isNotBlank()) {
            editor.remove(sessionKey(account))
                .remove(passwordKey(account))
                .remove(rememberKey(account))
                .remove(deviceKey(account))
        }
        editor.remove(KEY_LAST).apply()
    }

    fun sessionStore(): SessionStore = object : SessionStore {
        override suspend fun load(account: String): Session? {
            val raw = open()?.getString(sessionKey(account), "").orEmpty()
            if (raw.isBlank()) return null
            return try {
                json.decodeFromString(Session.serializer(), raw)
            } catch (_: Exception) {
                null
            }
        }

        override suspend fun save(account: String, session: Session) {
            val file = open() ?: throw IllegalStateException("这台手机无法加密保存登录。")
            val raw = json.encodeToString(Session.serializer(), session)
            file.edit().putString(sessionKey(account), raw).putString(KEY_LAST, account).apply()
        }

        override suspend fun clear(account: String) {
            open()?.edit()?.remove(sessionKey(account))?.apply()
        }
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

    private fun sessionKey(account: String) = "s_" + digest(account)

    private fun passwordKey(account: String) = "p_" + digest(account)

    private fun rememberKey(account: String) = "r_" + digest(account)

    private fun deviceKey(account: String) = "d_" + digest(account)

    private fun digest(account: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(account.encodeToByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val FILE = "holyvideo_pikpak"
        private const val KEY_LAST = "last_account"
    }
}
