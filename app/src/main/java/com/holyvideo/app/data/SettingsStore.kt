package com.holyvideo.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import com.holyvideo.app.catalog.QualityTier
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "holyvideo")

data class PlaybackSelection(
    val catalogId: String = "",
    val account: String = "",
    val muted: Boolean = false,
)

class SettingsStore(context: Context) {
    private val store = context.applicationContext.settingsDataStore

    val qualityTier: Flow<String> = store.data.map { prefs ->
        prefs[KEY_QUALITY].orEmpty().ifBlank { QualityTier.MAX }
    }

    val selection: Flow<PlaybackSelection> = store.data.map { prefs ->
        PlaybackSelection(
            catalogId = prefs[KEY_CATALOG].orEmpty(),
            account = prefs[KEY_ACCOUNT].orEmpty(),
            muted = prefs[KEY_MUTED] ?: false,
        )
    }

    suspend fun current(): PlaybackSelection = selection.first()

    suspend fun setCatalog(id: String) {
        store.edit {
            it[KEY_CATALOG] = id
            it[KEY_ACCOUNT] = ""
        }
    }

    suspend fun setAccount(account: String) {
        store.edit { it[KEY_ACCOUNT] = account }
    }

    suspend fun setMuted(muted: Boolean) {
        store.edit { it[KEY_MUTED] = muted }
    }

    suspend fun setQualityTier(value: String) {
        store.edit { it[KEY_QUALITY] = value }
    }

    suspend fun dismissedBundled(): Set<String> = store.data.first()[KEY_DISMISSED].orEmpty()

    suspend fun dismissBundled(id: String) {
        if (id.isBlank()) return
        store.edit { prefs ->
            prefs[KEY_DISMISSED] = prefs[KEY_DISMISSED].orEmpty() + id
        }
    }

    suspend fun index(key: String): Int = store.data.first()[intPreferencesKey(indexKey(key))] ?: 0

    suspend fun setIndex(key: String, index: Int) {
        store.edit { it[intPreferencesKey(indexKey(key))] = index }
    }

    suspend fun seedSignature(): String = store.data.first()[KEY_SEED].orEmpty()

    suspend fun setSeedSignature(value: String) {
        store.edit { it[KEY_SEED] = value }
    }

    private fun indexKey(key: String) = "index_$key"

    companion object {
        const val ALL = "all"
        private val KEY_CATALOG = stringPreferencesKey("catalog")
        private val KEY_ACCOUNT = stringPreferencesKey("account")
        private val KEY_MUTED = booleanPreferencesKey("muted")
        private val KEY_SEED = stringPreferencesKey("seed_signature")
        private val KEY_QUALITY = stringPreferencesKey("quality_tier")
        private val KEY_DISMISSED = stringSetPreferencesKey("dismissed_bundled")
    }
}
