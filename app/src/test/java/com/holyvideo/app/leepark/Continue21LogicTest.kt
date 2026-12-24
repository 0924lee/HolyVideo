package com.holyvideo.app.leepark

import android.content.Context
import com.holyvideo.app.ui.compose.HostCopy
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class Continue21LogicTest {
    @Test
    fun leeParkSoftwareUpdateRemovedWhilePluginUpdatesRemain() {
        val client = source("app/src/main/java/com/hentaipark/hentai_park/ClientUpdates.kt")
        for (gone in listOf("AppUpdateCheck", "checkAppRelease", "ReleaseDialog", "autoAppUpdates",
            "ignoreAppDowngrade", "ignoredAppVersion", "ignoreAppUpdate", "软件更新")) {
            assertFalse("ClientUpdates must not keep $gone", client.contains(gone))
        }
        for (kept in listOf("checkAllPluginUpdates", "autoSourceUpdates", "ignoredPluginVersions", "插件更新")) {
            assertTrue("ClientUpdates lost plugin update piece $kept", client.contains(kept))
        }
        assertNull("AppInstaller.kt should be removed", find("app/src/main/java/com/hentaipark/hentai_park/AppInstaller.kt"))

        val main = source("app/src/main/java/com/hentaipark/hentai_park/MainActivity.kt")
        for (gone in listOf("autoAppUpdates", "ignoreAppDowngrade", "ignoredAppVersion",
            "updateIgnoreAppDowngrade", "\"themeMode\"", "\"seedColor\"", "changeAccent", "saveLanguage")) {
            assertFalse("ReaderPreferences must not keep $gone", main.contains(gone))
        }
        assertTrue(main.contains("autoSourceUpdates"))
        assertTrue(main.contains("updateSourceChecks"))
        assertTrue(main.contains("ParkLanguage.selected(activity)"))
        assertTrue(main.contains("ParkLanguage.effectiveTag(activity, language)"))

        val offline = source("app/src/main/java/com/hentaipark/hentai_park/OfflineLibrary.kt")
        for (gone in listOf("AppUpdateCheck", "appUpdateCheck", "manualUpdate", "settings==\"关于\"")) {
            assertFalse("OfflineLibrary must not keep $gone", offline.contains(gone))
        }
        assertTrue(offline.contains("ClientUpdates(prefs,homeVisible="))
        assertTrue(offline.contains("RuntimeLogPage(prefs)"))
        assertTrue(offline.contains("\"运行日志\" -> runtimeLogs = true"))
        assertTrue(offline.contains("refreshing=true"))

        val settings = source("app/src/main/java/com/hentaipark/hentai_park/SettingsPage.kt")
        for (gone in listOf("\"关于\"", "软件更新", "启动时检查插件更新", "不再提示版本降级",
            "开源许可证", "AppLicenses", "强调色", "AccentChoices", "prefs.theme(",
            "changeAccent", "showLicenses", "showLogs", "HentaiPark")) {
            assertFalse("SettingsPage must not keep $gone", settings.contains(gone))
        }
        assertFalse(settings.contains("SettingChoice(prefs.tr(\"界面语言\")"))
        assertFalse(settings.contains("prefs.language"))
        val groups = Regex("internal val settingsGroups = listOf\\((.*?)\\n\\)", RegexOption.DOT_MATCHES_ALL)
            .find(settings)?.groupValues?.get(1).orEmpty()
        assertTrue(groups.contains("\"运行日志\""))
        assertTrue(groups.indexOf("\"备份\"") < groups.indexOf("\"运行日志\""))
        assertFalse(groups.contains("\"关于\""))
        assertTrue(settings.contains("\"每行封面数\""))
        assertTrue(settings.contains("\"屏幕刷新率\""))

        val manager = source("app/src/main/java/com/hentaipark/hentai_park/PluginManager.kt")
        assertFalse(manager.contains("软件更新"))
        assertFalse(manager.contains("checkSoftware"))
        assertTrue(manager.contains("检查更新"))

        val site = source("app/src/main/java/com/hentaipark/hentai_park/SiteOrderPage.kt")
        assertTrue(site.contains("启动时检查插件更新"))
        assertEquals("startup plugin check switch should be declared once", 1, Regex("启动时检查插件更新").findAll(site).count())
        assertTrue(site.contains("prefs.updateSourceChecks(enabled)"))
        assertTrue(site.contains("立即检查更新"))
        val mainBody = site.substring(site.indexOf("private fun SiteGlobalSettingsSheet"), site.indexOf("private fun DomainOrderPage"))
        assertTrue("plugin update switch must live in the site management settings sheet", mainBody.contains("启动时检查插件更新"))

        val updateWork = source("app/src/main/java/com/hentaipark/hentai_park/UpdateWork.kt")
        assertFalse(updateWork.contains("optString(\"language\")"))
        assertTrue(updateWork.contains("ParkLanguage.effectiveTag(context)"))
    }

    @Test
    fun hostLanguageSnapshotIsSharedWithLeeParkAndTranslationsLoad() {
        val context: Context = RuntimeEnvironment.getApplication()
        val snapshot = ParkLanguage.file(context)
        val legacy = File(context.filesDir, "park/settings.json")
        snapshot.delete()
        legacy.parentFile?.mkdirs()
        legacy.writeText("{\"language\":\"zh-Hant\",\"other\":1}")

        assertEquals("legacy LeePark language must migrate", "zh-Hant", ParkLanguage.selected(context))
        ParkLanguage.write(context, "ja")
        assertTrue(snapshot.isFile)
        assertEquals("ja", ParkLanguage.selected(context))
        assertEquals("ja", ParkLanguage.effectiveTag(context))
        assertFalse(ParkLanguage.isRtl(ParkLanguage.effectiveTag(context)))

        ParkLanguage.write(context, "")
        assertEquals("empty snapshot means follow system", "", ParkLanguage.selected(context))
        val systemTag = ParkLanguage.systemTag(context.resources.configuration.locales)
        assertEquals(systemTag, ParkLanguage.effectiveTag(context))
        assertTrue(systemTag in ParkLanguage.supported)
        assertTrue("legacy fallback must not override explicit follow-system", ParkLanguage.readOrNull(context) == "")

        ParkLanguage.write(context, "ar")
        assertEquals("ar", ParkLanguage.selected(context))
        assertTrue(ParkLanguage.isRtl(ParkLanguage.effectiveTag(context)))

        assertTrue(ParkLanguage.displayName("zh-Hant").contains("繁"))
        assertTrue(ParkLanguage.options.any { it.first == "" })

        val en = HostCopy.stringsFor(context, "en")
        assertEquals("Theme settings", en.tr("主题设置"))
        assertEquals("App language", en.tr("界面语言"))
        assertEquals("Settings", en.tr("设置"))
        assertEquals("More theme options", en.tr("更多主题选项"))
        assertEquals("Use system accent color", en.tr("用系统强调色"))
        assertEquals("主题设置", HostCopy.stringsFor(context, "zh-Hans").tr("主题设置"))
        assertEquals("主題設定", HostCopy.stringsFor(context, "zh-Hant").tr("主题设置"))
        assertEquals("テーマ設定", HostCopy.stringsFor(context, "ja").tr("主题设置"))
        assertEquals("테마 설정", HostCopy.stringsFor(context, "ko").tr("主题设置"))
        assertEquals("Ajustes de tema", HostCopy.stringsFor(context, "es").tr("主题设置"))
        assertEquals("Настройки темы", HostCopy.stringsFor(context, "ru").tr("主题设置"))
        assertEquals("إعدادات المظهر", HostCopy.stringsFor(context, "ar").tr("主题设置"))
        assertEquals("Quality. target 2", HostCopy.stringsFor(context, "en").tr("清晰度。{note}", mapOf("note" to "target 2")))

        for (lang in ParkLanguage.supported) {
            val res = "app/src/main/res/raw/host_" + lang.lowercase().replace("-", "_") + ".json"
            assertNotNull(source(res))
        }
        val hostEn = JSONObject(source("app/src/main/res/raw/host_en.json"))
        assertTrue(hostEn.has("主题设置"))
        assertTrue(hostEn.has("界面语言") || JSONObject(source("app/src/main/res/raw/leepark_en.json")).has("界面语言"))
        val hostAr = JSONObject(source("app/src/main/res/raw/host_ar.json"))
        assertTrue(hostAr.has("主题设置"))
    }

    @Test
    fun hostSettingsAddsLanguageAfterThemeAndLeeParkThemeFollowsHost() {
        val host = source("app/src/main/java/com/holyvideo/app/ui/compose/SettingsScreen.kt")
        assertTrue(host.contains("HostLocalization") == false) // host screen consumes hostTr; wrapper lives at entry points
        assertTrue(host.contains("title = hostTr(\"主题设置\")"))
        assertTrue(host.contains("title = hostTr(\"界面语言\")"))
        assertTrue(host.indexOf("title = hostTr(\"主题设置\")") < host.indexOf("title = hostTr(\"界面语言\")"))
        val cardStart = host.indexOf("SectionLabel(hostTr(\"外观\"))")
        val themeIndex = host.indexOf("title = hostTr(\"主题设置\")")
        val languageIndex = host.indexOf("title = hostTr(\"界面语言\")")
        assertTrue(cardStart in 0 until themeIndex)
        assertTrue(themeIndex < languageIndex)
        assertTrue(host.contains("icon = HolyIcons.Language"))
        assertTrue(host.contains("ParkLanguage.options"))
        assertTrue(host.contains("onLanguage?.let") || host.contains("onLanguage != null"))

        val layout = source("app/src/main/java/com/holyvideo/app/ui/compose/HolyLayout.kt")
        assertTrue(layout.contains("val Language: ImageVector"))

        val appShell = source("app/src/main/java/com/holyvideo/app/ui/compose/AppShell.kt")
        assertTrue(appShell.contains("HostLocalization(language)"))
        assertTrue(appShell.contains("language = language"))
        assertTrue(appShell.contains("onLanguage = onLanguage"))
        val feed = source("app/src/main/java/com/holyvideo/app/ui/FeedActivity.kt")
        assertTrue(feed.contains("ParkLanguage.selected(this)"))
        assertTrue(feed.contains("ParkLanguage.write(this, tag)"))
        assertTrue(feed.contains("HostLocalization(hostLanguage)"))
        assertTrue(feed.contains("language = hostLanguage"))
        val sheet = source("app/src/main/java/com/holyvideo/app/ui/SettingsSheet.kt")
        assertTrue(sheet.contains("HostLocalization("))

        val dots = source("app/src/main/java/com/holyvideo/app/ui/compose/HostStrings.kt")
        assertTrue(dots.contains("R.raw.host_en"))
        assertTrue(dots.contains("R.raw.leepark_en"))
        assertTrue(dots.contains("R.raw.host_ar"))
        assertTrue(dots.contains("LocalLayoutDirection"))
        assertTrue(dots.contains("ParkLanguage.isRtl"))

        val readerChrome = source("app/src/main/java/com/hentaipark/hentai_park/ReaderChrome.kt")
        assertTrue(readerChrome.contains("LocalParkAppearance.current"))
        assertTrue(readerChrome.contains("parkColors(dark, accent)"))
        assertFalse(readerChrome.contains("prefs.accent"))

        val appearance = source("app/src/main/java/com/holyvideo/app/data/SettingsStore.kt")
        assertTrue(appearance.contains("LeeParkThemeSnapshot.write(it, stored)"))
        val parkTheme = source("app/src/main/java/com/holyvideo/app/leepark/ParkTheme.kt")
        assertTrue(parkTheme.contains("ParkAppearance.read(context)"))
        assertTrue(parkTheme.contains("ThemeController("))
    }

    @Test
    fun pullRefreshAndBrandCleanupKeepTheAgreedGuards() {
        val overlays = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Overlays.kt")
        assertTrue(overlays.contains("Box(Modifier.graphicsLayer { translationY = pull }, content = content)"))
        assertTrue(overlays.contains("presence.animateTo(1f"))
        assertTrue(overlays.contains("presence.animateTo(0f"))
        assertTrue(overlays.contains("LaunchedEffect(isRefreshing)"))
        assertTrue(overlays.contains("else if (wasRefreshing)"))
        assertTrue(overlays.contains("triggerSerial++"))
        assertTrue(overlays.contains("indicatorPresent = false"))
        assertTrue(overlays.contains("completed = true"))
        assertTrue(overlays.contains("source != NestedScrollSource.UserInput"))
        assertTrue(overlays.contains("available.y > 0f"))
        assertTrue(overlays.contains("if (indicatorPresent)"))
        val offline = source("app/src/main/java/com/hentaipark/hentai_park/OfflineLibrary.kt")
        val refreshTab0 = offline.substring(offline.indexOf("if(tab==0) {")).take(600)
        assertTrue("discover refresh should keep refreshing state", refreshTab0.contains("refreshing=true"))
        assertTrue(refreshTab0.contains("finally { refreshing=false }"))

        val domain = source("app/src/main/java/com/hentaipark/hentai_park/DomainNavigation.kt")
        assertFalse(domain.contains("HentaiPark"))
        val discoverPage = source("app/src/main/java/com/hentaipark/hentai_park/DiscoverPage.kt")
        assertFalse(discoverPage.contains("HentaiPark"))
        assertTrue(discoverPage.contains("prefs.tr(\"发现\")"))
        val notify = source("app/src/main/java/com/hentaipark/hentai_park/DownloadQueue.kt")
        assertFalse(notify.contains("?: \"HentaiPark\""))
        assertTrue(notify.contains("?: \"HolyVideo\""))
        val live = source("app/src/main/java/com/hentaipark/hentai_park/LiveCaptureService.kt")
        assertFalse(live.contains("setContentTitle(\"HentaiPark\")"))
        assertTrue(live.contains("setContentTitle(\"HolyVideo\")"))
        val voice = source("app/src/main/java/com/hentaipark/hentai_park/VoicePlaybackService.kt")
        assertFalse(voice.contains("setContentTitle(\"HentaiPark\")"))
        assertTrue(voice.contains("setContentTitle(\"HolyVideo\")"))
        val main = source("app/src/main/java/com/hentaipark/hentai_park/MainActivity.kt")
        assertTrue(main.contains("replace(\"HentaiPark\", \"HolyVideo\")"))
        assertTrue(main.contains("OnboardingFrame(prefs,if (prefs.fullOnboarding) 0 else null, \"HolyVideo\","))
        assertFalse(source("app/src/main/java/com/hentaipark/hentai_park/SettingsPage.kt").contains("HentaiPark"))
        assertFalse(offline.contains("actionLabel = \"HentaiPark\""))
    }

    private fun find(relative: String): File? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return null
            val found = File(current, relative)
            if (found.isFile) return found
            dir = current.parentFile
        }
        return null
    }

    private fun source(relative: String): String =
        find(relative)?.readText() ?: error("$relative not found")
}
