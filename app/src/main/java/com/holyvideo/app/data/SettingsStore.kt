package com.holyvideo.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.ScaleMode
import com.holyvideo.app.cms.CmsSearchHistory
import com.holyvideo.app.cms.CmsWatch
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.stored
import com.Leepark.Lee_park.LeeParkThemeSnapshot
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.concurrent.atomic.AtomicLong

private val Context.settingsDataStore by preferencesDataStore(name = "holyvideo")

data class StartupSettings(
    val appearance: Appearance,
    val cacheLimitMb: Int,
)

data class PlaybackSelection(
    val catalogId: String = "",
    val account: String = "",
    val muted: Boolean = false,
)

class SettingsStore internal constructor(
    private val store: DataStore<Preferences>,
    private val appContext: Context? = null,
) {
    constructor(context: Context) : this(
        context.applicationContext.settingsDataStore,
        context.applicationContext,
    )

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

    suspend fun readQuality(): String = store.data.first()[KEY_QUALITY].orEmpty().ifBlank { QualityTier.MAX }

    suspend fun cacheLimitMb(): Int {
        return PlayerSettings.readCacheMb(store.data.first()[KEY_CACHE_MB])
    }

    suspend fun readPlayer(): PlayerSettings {
        val prefs = store.data.first()
        return PlayerSettings(
            speed = PlayerSettings.coerceSpeed((prefs[KEY_SPEED_MILLI] ?: 1000) / 1000f),
            loop = prefs[KEY_LOOP] ?: true,
            autoNext = prefs[KEY_AUTO_NEXT] ?: true,
            longPressSpeed = prefs[KEY_LONG_PRESS] ?: false,
            autoplay = prefs[KEY_AUTOPLAY] ?: true,
            resumePosition = prefs[KEY_RESUME] ?: false,
            prefetch = prefs[KEY_PREFETCH] ?: true,
            releaseOnAudioFocusLoss = prefs[KEY_FOCUS_RELEASE] ?: true,
            scale = ScaleMode.decode(prefs[KEY_SCALE]),
            landscapeHideMs = PlayerSettings.coerceHideMs((prefs[KEY_HIDE_SECONDS] ?: 4) * 1000L),
            followSensor = prefs[KEY_FOLLOW_SENSOR] ?: false,
            keepScreenOn = prefs[KEY_KEEP_SCREEN] ?: false,
            rememberQuality = prefs[KEY_REMEMBER_QUALITY] ?: true,
            cacheLimitMb = PlayerSettings.readCacheMb(prefs[KEY_CACHE_MB]),
            confirmMobileData = prefs[KEY_CONFIRM_MOBILE] ?: false,
            xWarm = prefs[KEY_X_WARM] ?: true,
            debugLog = prefs[KEY_DEBUG_LOG] ?: false,
            coverPreviews = prefs[KEY_COVER_PREVIEWS] ?: true,
        )
    }

    val coverPreviews: Flow<Boolean> = store.data.map { prefs -> prefs[KEY_COVER_PREVIEWS] ?: true }

    val allowHttpSources: Flow<Boolean> = store.data.map { prefs -> prefs[KEY_ALLOW_HTTP_CMS] ?: false }

    suspend fun setAllowHttpSources(enabled: Boolean) {
        store.edit { it[KEY_ALLOW_HTTP_CMS] = enabled }
    }

    suspend fun writePlayer(settings: PlayerSettings) {
        val value = settings.normalized()
        store.edit { prefs ->
            prefs[KEY_SPEED_MILLI] = (value.speed * 1000f).toInt()
            prefs[KEY_LOOP] = value.loop
            prefs[KEY_AUTO_NEXT] = value.autoNext
            prefs[KEY_LONG_PRESS] = value.longPressSpeed
            prefs[KEY_AUTOPLAY] = value.autoplay
            prefs[KEY_RESUME] = value.resumePosition
            prefs[KEY_PREFETCH] = value.prefetch
            prefs[KEY_FOCUS_RELEASE] = value.releaseOnAudioFocusLoss
            prefs[KEY_SCALE] = value.scale.encode()
            prefs[KEY_HIDE_SECONDS] = (value.landscapeHideMs / 1000L).toInt()
            prefs[KEY_FOLLOW_SENSOR] = value.followSensor
            prefs[KEY_KEEP_SCREEN] = value.keepScreenOn
            prefs[KEY_REMEMBER_QUALITY] = value.rememberQuality
            prefs[KEY_CACHE_MB] = value.cacheLimitMb
            prefs[KEY_CONFIRM_MOBILE] = value.confirmMobileData
            prefs[KEY_X_WARM] = value.xWarm
            prefs[KEY_DEBUG_LOG] = value.debugLog
            prefs[KEY_COVER_PREVIEWS] = value.coverPreviews
        }
    }

    suspend fun readResumeMap(): Map<String, Long> {
        return PlayerSettings.decodeResumeMap(store.data.first()[KEY_RESUME_MAP])
    }

    suspend fun writeResumeMap(entries: Map<String, Long>) {
        store.edit { it[KEY_RESUME_MAP] = PlayerSettings.encodeResumeMap(entries) }
    }

    suspend fun readCmsWatch(): Map<String, String> {
        return CmsWatch.decodeMap(store.data.first()[KEY_CMS_WATCH])
    }

    suspend fun writeCmsWatch(entries: Map<String, String>) {
        store.edit { it[KEY_CMS_WATCH] = CmsWatch.encodeMap(entries) }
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

    private fun decodeAppearance(prefs: Preferences): Appearance = Appearance.decode(
        choice = prefs[KEY_THEME_CHOICE],
        monet = prefs[KEY_THEME_MONET],
        blur = prefs[KEY_THEME_BLUR],
        floating = prefs[KEY_THEME_FLOATING],
        glass = prefs[KEY_THEME_GLASS],
        background = prefs[KEY_THEME_BACKGROUND],
        opacity = prefs[KEY_THEME_BACKGROUND_OPACITY],
    )

    val appearance: Flow<Appearance> = store.data.map(::decodeAppearance)

    suspend fun readAppearance(): Appearance = appearance.first()

    /** Reads the theme and playback cache limit from one DataStore snapshot for startup. */
    suspend fun readStartup(): StartupSettings {
        val prefs = store.data.first()
        return StartupSettings(
            appearance = decodeAppearance(prefs),
            cacheLimitMb = PlayerSettings.readCacheMb(prefs[KEY_CACHE_MB]),
        )
    }

    private val appearanceWrites = AtomicLong(0L)
    private val themeSnapshotLock = Any()

    fun appearanceRevision(): Long = appearanceWrites.get()

    suspend fun writeAppearance(value: Appearance) {
        val stored = value.normalized()
        store.edit { prefs ->
            prefs[KEY_THEME_CHOICE] = stored.choice.stored
            prefs[KEY_THEME_MONET] = stored.monet
            prefs[KEY_THEME_BLUR] = stored.blur
            prefs[KEY_THEME_FLOATING] = stored.floatingBar
            prefs[KEY_THEME_GLASS] = stored.liquidGlass
            prefs[KEY_THEME_BACKGROUND] = stored.customBackground
            prefs[KEY_THEME_BACKGROUND_OPACITY] = stored.backgroundOpacity
        }
        synchronized(themeSnapshotLock) {
            appearanceWrites.incrementAndGet()
            appContext?.let { LeeParkThemeSnapshot.write(it, stored) }
        }
    }

    /**
     * Writes the startup theme snapshot only when no newer appearance edit has landed while
     * DataStore was being read. This prevents the background startup write from replacing a
     * fresh user change with an older value.
     */
    fun writeStartupThemeSnapshot(appearance: Appearance, expectedRevision: Long) {
        synchronized(themeSnapshotLock) {
            if (appearanceWrites.get() != expectedRevision) return
            appContext?.let { LeeParkThemeSnapshot.write(it, appearance) }
        }
    }

    suspend fun seedSignature(): String = store.data.first()[KEY_SEED].orEmpty()

    suspend fun setSeedSignature(value: String) {
        store.edit { it[KEY_SEED] = value }
    }

    suspend fun readCmsSearchHistory(): Map<String, List<String>> {
        return CmsSearchHistory.decodeMap(store.data.first()[KEY_CMS_SEARCH_HISTORY])
    }

    suspend fun writeCmsSearchHistory(entries: Map<String, List<String>>) {
        store.edit { it[KEY_CMS_SEARCH_HISTORY] = CmsSearchHistory.encodeMap(entries) }
    }

    suspend fun searchHistory(catalogId: String): List<String> {
        return CmsSearchHistory.wordsFor(readCmsSearchHistory(), catalogId)
    }

    suspend fun rememberSearch(catalogId: String, word: String) {
        if (catalogId.isBlank()) return
        val query = word.trim()
        if (query.isBlank()) return
        val current = readCmsSearchHistory()
        val next = CmsSearchHistory.remember(CmsSearchHistory.wordsFor(current, catalogId), query)
        writeCmsSearchHistory(CmsSearchHistory.put(current, catalogId, next))
    }

    suspend fun clearSearchHistory(catalogId: String) {
        if (catalogId.isBlank()) return
        val current = readCmsSearchHistory()
        if (!current.containsKey(catalogId)) return
        writeCmsSearchHistory(CmsSearchHistory.put(current, catalogId, emptyList()))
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
        private val KEY_SPEED_MILLI = intPreferencesKey("player_speed_milli")
        private val KEY_LOOP = booleanPreferencesKey("player_loop")
        private val KEY_AUTO_NEXT = booleanPreferencesKey("player_auto_next")
        private val KEY_LONG_PRESS = booleanPreferencesKey("player_long_press_speed")
        private val KEY_AUTOPLAY = booleanPreferencesKey("player_autoplay")
        private val KEY_RESUME = booleanPreferencesKey("player_resume_position")
        private val KEY_PREFETCH = booleanPreferencesKey("player_prefetch")
        private val KEY_FOCUS_RELEASE = booleanPreferencesKey("player_release_on_focus_loss")
        private val KEY_SCALE = stringPreferencesKey("player_scale")
        private val KEY_HIDE_SECONDS = intPreferencesKey("player_landscape_hide_seconds")
        private val KEY_FOLLOW_SENSOR = booleanPreferencesKey("player_follow_sensor")
        private val KEY_KEEP_SCREEN = booleanPreferencesKey("player_keep_screen")
        private val KEY_REMEMBER_QUALITY = booleanPreferencesKey("player_remember_quality")
        private val KEY_CACHE_MB = intPreferencesKey("player_cache_mb")
        private val KEY_CONFIRM_MOBILE = booleanPreferencesKey("player_confirm_mobile")
        private val KEY_X_WARM = booleanPreferencesKey("player_x_warm")
        private val KEY_DEBUG_LOG = booleanPreferencesKey("player_debug_log")
        private val KEY_COVER_PREVIEWS = booleanPreferencesKey("cover_previews")
        private val KEY_ALLOW_HTTP_CMS = booleanPreferencesKey("cms_allow_http")
        private val KEY_RESUME_MAP = stringPreferencesKey("player_resume_map")
        private val KEY_CMS_WATCH = stringPreferencesKey("cms_watch_map")
        private val KEY_CMS_SEARCH_HISTORY = stringPreferencesKey("cms_search_history")
        private val KEY_THEME_CHOICE = stringPreferencesKey("theme_choice")
        private val KEY_THEME_MONET = booleanPreferencesKey("theme_monet")
        private val KEY_THEME_BLUR = booleanPreferencesKey("theme_blur")
        private val KEY_THEME_FLOATING = booleanPreferencesKey("theme_floating")
        private val KEY_THEME_GLASS = booleanPreferencesKey("theme_glass")
        private val KEY_THEME_BACKGROUND = booleanPreferencesKey("theme_background")
        private val KEY_THEME_BACKGROUND_OPACITY = intPreferencesKey("theme_background_opacity")
    }
}
