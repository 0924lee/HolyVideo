package com.holyvideo.app.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.ScaleMode
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.AppearancePolicy
import com.holyvideo.app.shell.ThemeChoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Writes settings, copies the preferences file, and reads it with a new
 * DataStore. That is a fresh disk read, not the same in-memory store, and
 * not a phone process kill.
 */
class SettingsPersistTest {
    @Test
    fun emptyFileReadsDefaultsAndDoesNotInventValues() = runBlocking {
        val store = open(Files.createTempDirectory("hv-empty").toFile())
        assertEquals(PlayerSettings(), store.readPlayer())
        assertEquals(Appearance(), store.readAppearance())
        assertFalse(store.current().muted)
        assertEquals(QualityTier.MAX, store.readQuality())
    }

    @Test
    fun freshStoreReadsEverySavedFieldFromTheCopiedFile() = runBlocking {
        val player = PlayerSettings(
            speed = 1.5f,
            loop = false,
            autoNext = false,
            longPressSpeed = true,
            autoplay = false,
            resumePosition = true,
            prefetch = false,
            releaseOnAudioFocusLoss = false,
            scale = ScaleMode.COVER,
            landscapeHideMs = 8_000L,
            followSensor = true,
            keepScreenOn = true,
            rememberQuality = false,
            cacheLimitMb = 1024,
            confirmMobileData = true,
            xWarm = false,
            debugLog = true,
            coverPreviews = false,
        ).normalized()
        val theme = Appearance(
            choice = ThemeChoice.Dark,
            monet = true,
            blur = true,
            floatingBar = false,
            liquidGlass = true,
        ).normalized()
        val dir = Files.createTempDirectory("hv-write").toFile()
        val writer = open(dir)
        writer.writePlayer(player)
        writer.writeAppearance(theme)
        writer.setMuted(true)
        writer.setQualityTier(QualityTier(QualityTier.SIDE, 480).encode())
        val copy = Files.createTempDirectory("hv-read").toFile()
        val source = File(dir, "holyvideo.preferences_pb")
        assertTrue("preferences file missing in ${dir.list()?.toList()}", source.isFile && source.length() > 0L)
        source.copyTo(File(copy, "holyvideo.preferences_pb"))
        val reader = open(copy)
        assertEquals(player, reader.readPlayer())
        assertEquals(theme, reader.readAppearance())
        assertTrue(reader.current().muted)
        assertEquals("side:480", reader.readQuality())
        val fallback = AppearancePolicy.effective(reader.readAppearance(), sdk = 26)
        assertFalse(fallback.glass)
        assertFalse(fallback.blur)
        assertTrue(reader.readAppearance().liquidGlass)
        assertTrue(reader.readAppearance().blur)
    }

    @Test
    fun doNotHideAndTheSpeedEndsSurviveACopiedFile() = runBlocking {
        val player = PlayerSettings(
            speed = 2f,
            scale = ScaleMode.CONTAIN,
            landscapeHideMs = 0L,
            cacheLimitMb = PlayerSettings.CACHE_MIN_MB,
        ).normalized()
        val dir = Files.createTempDirectory("hv-ends").toFile()
        open(dir).writePlayer(player)
        val copy = Files.createTempDirectory("hv-ends-read").toFile()
        File(dir, "holyvideo.preferences_pb").copyTo(File(copy, "holyvideo.preferences_pb"))
        val read = open(copy).readPlayer()
        assertEquals(player, read)
        assertEquals("2×", PlayerSettings.speedLabel(read.speed))
        assertEquals("不隐藏", PlayerSettings.hideLabel(read.landscapeHideMs))
        assertEquals(ScaleMode.CONTAIN, read.scale)
        assertEquals(PlayerSettings.CACHE_MIN_MB, read.cacheLimitMb)
    }

    @Test
    fun olderCacheStepAndThemeFlagsSurviveASecondWrite() = runBlocking {
        val dir = Files.createTempDirectory("hv-upgrade").toFile()
        val writer = open(dir)
        writer.writePlayer(PlayerSettings(cacheLimitMb = 512))
        writer.writeAppearance(Appearance(liquidGlass = true, floatingBar = true))
        writer.writePlayer(PlayerSettings(cacheLimitMb = 512, loop = false))
        val copy = Files.createTempDirectory("hv-upgrade-read").toFile()
        File(dir, "holyvideo.preferences_pb").copyTo(File(copy, "holyvideo.preferences_pb"))
        val reader = open(copy)
        val player = reader.readPlayer()
        assertEquals(512, player.cacheLimitMb)
        assertFalse(player.loop)
        assertEquals(1f, player.speed, 0f)
        assertTrue(player.coverPreviews)
        assertTrue(reader.readAppearance().liquidGlass)
        assertTrue(reader.readAppearance().floatingBar)
        assertEquals(100, reader.readAppearance().backgroundOpacity)
    }

    @Test
    fun backgroundOpacityRoundTripsAndAMissingValueStaysOpaque() = runBlocking {
        val dir = Files.createTempDirectory("hv-opacity").toFile()
        val writer = open(dir)
        writer.writeAppearance(Appearance(customBackground = true, backgroundOpacity = 35))
        val copy = Files.createTempDirectory("hv-opacity-read").toFile()
        File(dir, "holyvideo.preferences_pb").copyTo(File(copy, "holyvideo.preferences_pb"))
        val read = open(copy).readAppearance()
        assertTrue(read.customBackground)
        assertEquals(35, read.backgroundOpacity)
        val fresh = Appearance.decode("system", false, false, true, false, true, null)
        assertEquals(100, fresh.backgroundOpacity)
    }

    @Test
    fun latestWriteDoesNotLetAnOlderSnapshotFinishLast() = runBlocking {
        val written = mutableListOf<PlayerSettings>()
        val gate = LatestWrite<PlayerSettings> { value ->
            delay(20)
            synchronized(written) { written += value }
        }
        val first = PlayerSettings(loop = false)
        val second = first.copy(cacheLimitMb = 2048, debugLog = true)
        val third = second.copy(speed = 0.5f, xWarm = false)
        val jobs = listOf(first, second, third).map { value ->
            async { gate.submit(value) }
        }
        jobs.forEach { it.await() }
        assertEquals(third, written.last())
        assertTrue(written.dropWhile { it != third }.all { it == third })
    }

    @Test
    fun loadAfterAnEditKeepsTheEditAndTheUnreadFields() {
        val latch = SettingLatch(PlayerSettings::mergeEdit)
        val base = PlayerSettings()
        val edited = base.copy(loop = false, cacheLimitMb = 1024, coverPreviews = false)
        latch.edit(base, edited)
        val loaded = PlayerSettings(
            speed = 1.5f,
            prefetch = false,
            xWarm = false,
            debugLog = true,
            cacheLimitMb = 512,
            loop = true,
            scale = ScaleMode.CONTAIN,
        )
        val (shown, persist) = latch.offer(loaded)
        assertFalse(shown.loop)
        assertEquals(1024, shown.cacheLimitMb)
        assertFalse(shown.coverPreviews)
        assertEquals(1.5f, shown.speed, 0f)
        assertFalse(shown.prefetch)
        assertFalse(shown.xWarm)
        assertTrue(shown.debugLog)
        assertEquals(ScaleMode.CONTAIN, shown.scale)
        assertTrue(persist)
        val (echo, again) = latch.offer(shown)
        assertEquals(shown, echo)
        assertFalse(again)
    }

    @Test
    fun loadBeforeAnyEditReplacesTheDefaultWithoutWriting() {
        val latch = SettingLatch(PlayerSettings::mergeEdit)
        val loaded = PlayerSettings(cacheLimitMb = 768, followSensor = true)
        val (shown, persist) = latch.offer(loaded)
        assertEquals(loaded.normalized(), shown)
        assertFalse(persist)
    }

    @Test
    fun themeEditBeforeLoadKeepsGlassAndTheSavedMode() {
        val latch = SettingLatch(Appearance::mergeEdit)
        val base = Appearance()
        latch.edit(base, base.copy(liquidGlass = true))
        val loaded = Appearance(choice = ThemeChoice.Light, blur = true, floatingBar = true, monet = true)
        val (shown, persist) = latch.offer(loaded)
        assertTrue(shown.liquidGlass)
        assertEquals(ThemeChoice.Light, shown.choice)
        assertTrue(shown.blur)
        assertTrue(shown.monet)
        assertTrue(persist)
        val effect = AppearancePolicy.effective(shown, sdk = 26)
        assertFalse(effect.glass)
        assertTrue(shown.liquidGlass)
    }

    private fun open(dir: File): SettingsStore {
        val data = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { File(dir, "holyvideo.preferences_pb") },
        )
        return SettingsStore(data)
    }
}
