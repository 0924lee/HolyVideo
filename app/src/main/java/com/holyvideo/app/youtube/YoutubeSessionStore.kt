package com.holyvideo.app.youtube

import android.content.Context
import android.content.SharedPreferences
import android.webkit.CookieManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * The YouTube WebView cookie header, encrypted and kept out of backup.
 * This file is not the X cookie store. Nothing in here is logged.
 */
class YoutubeSessionStore(context: Context) {
    private val appContext = context.applicationContext
    private var prefs: SharedPreferences? = null

    fun hasSaved(): Boolean = load().isNotBlank()

    fun load(): String {
        val file = open() ?: return ""
        return YoutubeChallenge.youtubeCookieHeader(file.getString(KEY_COOKIE, ""))
    }

    fun loadVisitor(): String = open()?.getString(KEY_VISITOR, "").orEmpty()

    fun save(cookieHeader: String, visitor: String? = null) {
        val cleaned = YoutubeChallenge.youtubeCookieHeader(cookieHeader)
        if (cleaned.isBlank() && visitor.isNullOrBlank()) return
        val file = open() ?: return
        val edit = file.edit()
        if (cleaned.isNotBlank()) edit.putString(KEY_COOKIE, cleaned)
        if (!visitor.isNullOrBlank()) edit.putString(KEY_VISITOR, visitor)
        edit.apply()
    }

    fun forget() {
        open()?.edit()?.clear()?.apply()
        forgetBrowserCookies()
    }

    private fun forgetBrowserCookies() {
        val manager = runCatching { CookieManager.getInstance() }.getOrNull() ?: return
        for (url in YOUTUBE_ORIGINS) {
            val raw = runCatching { manager.getCookie(url) }.getOrNull().orEmpty()
            for (part in raw.split(';')) {
                val name = part.substringBefore('=').trim()
                if (name.isEmpty()) continue
                manager.setCookie(url, "$name=; Max-Age=0; Path=/")
            }
        }
        runCatching { manager.flush() }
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
        const val FILE = "holyvideo_youtube_session"
        private const val KEY_COOKIE = "cookie"
        private const val KEY_VISITOR = "visitor"
        private val YOUTUBE_ORIGINS = listOf(
            "https://www.youtube.com",
            "https://m.youtube.com",
            "https://youtube.com",
            "https://accounts.google.com",
        )
    }
}
