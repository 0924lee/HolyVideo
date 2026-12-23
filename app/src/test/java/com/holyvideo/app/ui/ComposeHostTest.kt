package com.holyvideo.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ComposeHostTest {
    @Test
    fun fourScreensAreHostedWithMiuixAndTheRestStayView() {
        val library = source("LibraryActivity.kt")
        val x = source("XCollectActivity.kt")
        val telegram = source("TelegramCollectActivity.kt")
        val settings = source("SettingsSheet.kt")
        val feed = source("FeedActivity.kt")
        listOf(library, x, telegram).forEach { host ->
            assertTrue(host.contains("setContent"))
            assertTrue(host.contains("HolyTheme"))
        }
        assertTrue(settings.contains("ComposeView"))
        assertTrue(settings.contains("HolyTheme"))
        assertTrue(settings.contains("setViewTreeLifecycleOwner"))
        assertTrue(library.contains("CreateDocument(DocumentSave.PLAYLIST_MIME)"))
        assertTrue(library.contains("DocumentSave.PLAYLIST_NAME"))
        assertTrue(feed.contains("onTab = ::selectTab"))
        assertFalse(feed.contains("settingsButton"))
        assertFalse(feed.contains("onOpenSettings"))
        assertFalse(source("FeedAdapter.kt").contains("settingsButton"))
        assertFalse(feed.contains("SettingsSheet.show"))
        assertFalse(feed.contains("androidx.activity.compose.setContent"))
        assertFalse(source("FeedAdapter.kt").contains("MiuixTheme"))
    }

    @Test
    fun importSwitchKeepsGlassCardsAndDoesNotUseTheDarkStandIn() {
        val glass = source("CatalogGlass.kt")
        val motion = source("ImportMotion.kt")
        assertTrue(glass.contains("GlassCard(modifier = modifier, content = content)"))
        assertFalse(glass.contains("RevealCard"))
        assertFalse(glass.contains("LocalImportMethodGlass"))
        assertFalse(glass.contains("alpha = 0.88f"))
        assertTrue(motion.contains("importSwitchMotionMs(animatorDurationScale(context))"))
        assertTrue(motion.contains("ImportSwitchFadeWindowMs = 135"))
        assertFalse(motion.contains("LocalImportMethodGlass"))
        assertTrue(motion.contains("importMotionMs(animatorDurationScale(context))"))
    }

    @Test
    fun settingsKeepEveryCurrentItem() {
        val screen = source("SettingsScreen.kt")
        listOf(
            "倍速",
            "循环当前",
            "自动下一集",
            "长按二倍速",
            "滑到就播",
            "记住每条的进度",
            "预取下一条",
            "X 播放器预热",
            "静音",
            "其他应用占用时停止",
            "移动网络播放前提示",
            "比例",
            "横屏自动隐藏",
            "跟随传感器旋转",
            "播放时屏幕常亮",
            "记住清晰度",
            "缓存上限",
            "清除播放缓存",
            "调试日志",
            "导出调试日志",
        ).forEach { title -> assertTrue(title, screen.contains(title)) }
        assertTrue(screen.contains("主题设置"))
        assertTrue(screen.contains("NavRow("))
        assertTrue(screen.contains("更多主题选项"))
        assertTrue(screen.contains("允许导入 HTTP 源"))
        assertTrue(source("AppShell.kt").contains("library::setAllowHttpSources"))
        assertTrue(screen.contains("HolyIcons.Palette"))
        assertFalse(screen.contains("ActionRow(\"主题设置\""))
        listOf(
            "title = hostTr(\"倍速\")",
            "ToggleRow(hostTr(\"循环当前\")",
            "ToggleRow(hostTr(\"自动下一集\")",
            "ToggleRow(hostTr(\"长按二倍速\")",
            "ToggleRow(hostTr(\"滑到就播\")",
            "ToggleRow(hostTr(\"记住每条的进度\")",
            "ToggleRow(hostTr(\"预取下一条\")",
            "ToggleRow(hostTr(\"X 播放器预热\")",
            "ToggleRow(hostTr(\"静音\")",
            "ToggleRow(hostTr(\"其他应用占用时停止\")",
            "ToggleRow(hostTr(\"移动网络播放前提示\")",
            "title = hostTr(\"比例\")",
            "title = hostTr(\"横屏自动隐藏\")",
            "ToggleRow(hostTr(\"跟随传感器旋转\")",
            "ToggleRow(hostTr(\"播放时屏幕常亮\")",
            "ToggleRow(hostTr(\"记住清晰度\")",
            "title = hostTr(\"缓存上限\")",
            "ActionRow(hostTr(\"清除播放缓存\")",
            "ToggleRow(hostTr(\"调试日志\")",
            "ActionRow(hostTr(\"导出调试日志\")",
            "title = hostTr(\"关于\")",
        ).forEach { marker -> assertIconNear(screen, marker) }
        val theme = source("ThemeScreen.kt")
        listOf(
            "title = hostTr(\"Monet 颜色\")",
            "title = hostTr(\"模糊\")",
            "title = hostTr(\"迷你底栏\")",
            "hostTr(\"背景\")",
            "title = hostTr(\"透明度\")",
            "title = hostTr(\"液态玻璃\")",
        ).forEach { marker -> assertIconNear(theme, marker) }
        assertTrue(theme.contains("播放页透出视频"))
        assertFalse(theme.contains("播放页是深色玻璃外观，透出视频，不折射画面"))
        assertFalse(theme.contains("三页同一套"))
        listOf("外观", "播放", "声音", "画面", "界面", "清晰度", "缓存", "调试").forEach { label ->
            assertFalse(screen.contains("SectionLabel(\"$label\", HolyIcons"))
        }
        assertTrue(screen.contains("CatalogGlassCard"))
        assertTrue(screen.contains("pageGlass = true"))
        assertFalse(screen.contains("GroupCard"))
        assertTrue(source("HolyLayout.kt").contains("HolySwitch("))
        assertTrue(source("HolyFields.kt").contains("49.dp, 28.dp"))
        assertFalse(source("HolyLayout.kt").contains("kernelsu", ignoreCase = true))
        assertTrue(source("AppShell.kt").contains("fun CatalogPageSlide("))
        assertTrue(source("AppShell.kt").contains("Animatable(if (visible) 1f else 0f)"))
        assertTrue(source("AppShell.kt").contains("translationX = if (width > 0f) width * (1f - progress.value) else 0f"))
        assertTrue(source("AppShell.kt").contains("CubicBezierEasing(0.22f, 1f, 0.36f, 1f)"))
        val bar = source("MainTabBar.kt")
        assertTrue(bar.contains("BlurFillHighlight"))
        assertTrue(bar.contains("tabPress"))
        assertFalse(bar.contains(".shadow("))
        assertFalse(bar.contains("barHighlight"))
        assertFalse(screen.contains("DeveloperSection"))
        assertTrue(source("AboutScreen.kt").contains("DeveloperSection"))
        assertTrue(source("AboutScreen.kt").contains("versionName"))
        assertFalse(source("AboutScreen.kt").contains("1.7.62"))
        assertFalse(screen.contains("下次启动生效"))
        assertFalse(screen.contains("保存到你选的位置"))
        val developers = source("DeveloperWall.kt")
        assertTrue(developers.contains("开发者"))
        assertFalse(developers.contains("DUCK"))
        val detail = source("DeveloperDetailSheet.kt")
        assertTrue(detail.contains("setViewTreeLifecycleOwner"))
        assertTrue(detail.contains("setViewTreeSavedStateRegistryOwner"))
        assertTrue(detail.contains("在 GitHub 上查看"))
        assertTrue(detail.contains("WRAP_CONTENT"))
    }

    @Test
    fun libraryAndCollectorsKeepTheirActions() {
        val library = source("LibraryScreen.kt")
        listOf("更新", "改名", "移除", "播放", "导入", "导出").forEach {
            assertTrue(it, library.contains(it))
        }
        listOf("播放全部", "导出全部", "更新全部", "SettingsStore.ALL", "点「导入」").forEach {
            assertFalse(it, library.contains(it))
        }
        val menu = library.substring(library.indexOf("GlassTransformPopup("), library.indexOf("CatalogReorderColumn("))
        assertTrue(menu.indexOf("资源更新") < menu.indexOf("资源导入"))
        assertTrue(menu.indexOf("资源导入") < menu.indexOf("资源导出"))
        assertTrue(menu.indexOf("资源导出") < menu.indexOf("秘密基地"))
        assertTrue(menu.contains("openLeePark(context)"))
        assertTrue(menu.contains("GlassPopupSizing"))
        assertTrue(menu.contains("catalogMenuWidth()"))
        assertTrue(menu.contains("onUpdateAll"))
        assertFalse(menu.contains("refreshOne"))
        assertTrue(library.contains("GlassTopAppBar") || source("CatalogGlass.kt").contains("GlassTopAppBar"))
        assertFalse(source("MainTabBar.kt").contains("GlassNavigationBar"))
        assertTrue(source("ThemeScreen.kt").contains("GlassDropdownPopup"))
        assertTrue(source("MainTabBar.kt").contains("HolyLiquidCapsule") || source("MainTabBar.kt").contains("FloatingTabs"))
        assertTrue(library.contains("model.refreshAll()"))
        assertTrue(library.contains("model.refreshOne(item.id)"))
        assertFalse(library.contains("导入 JSON 并播放"))
        assertFalse(library.contains("从 X 生成"))
        val importer = source("ImportScreen.kt")
        listOf("导入方式", "从 X 生成", "从 Telegram 生成", "导入文件", "选择文件", "GlassDropdownPopup").forEach {
            assertTrue(it, importer.contains(it))
        }
        assertFalse(importer.contains("BottomSheet"))
        assertFalse(importer.contains("导入 JSON 并播放"))
        assertTrue(importer.contains("ImportMethod.initial"))
        val x = source("XCollectScreen.kt")
        listOf("开始生成", "忘记登录状态", "播放目录", "导出 JSON", "导出 Markdown", "cookieLabel").forEach {
            assertTrue(it, x.contains(it))
        }
        assertTrue(source("XCollectCopy.kt").contains("已登录"))
        listOf("用户 id，可选", "或只填 auth_token", "或只填 ct0", "已记住登录，留空即可。").forEach {
            assertFalse(it, x.contains(it))
        }
        val telegram = source("TelegramCollectScreen.kt")
        listOf("已加入", "退出登录", "清除密钥", "取消", "加入并读取", "api_id", "api_hash").forEach {
            assertTrue(it, telegram.contains(it))
        }
        assertFalse(telegram.contains("rememberCoroutineScope"))
        val collectModel = source("TelegramCollectViewModel.kt")
        assertTrue(collectModel.contains("fun loadChannels()"))
        assertTrue(collectModel.contains("fun cancelChannelList()"))
    }

    @Test
    fun sdkFloorAndMiuixStayWithinTheRequestedBounds() {
        val gradle = repoFile("app/build.gradle.kts")
        val catalog = repoFile("gradle/libs.versions.toml")
        assertTrue(gradle.contains("minSdk = 26"))
        assertTrue(gradle.contains("applicationId = \"com.holyvideo.app\""))
        assertTrue(gradle.contains("versionName = \"1.0.0\""))
        assertTrue(gradle.contains("versionCode = 287"))
        assertFalse(gradle.contains("versionNameSuffix"))
        assertFalse(gradle.contains("-nodebug"))
        assertTrue(source("TelegramClient.kt").contains("\"1.7.168\""))
        assertTrue(gradle.contains("libs.miuix.preference"))
        assertTrue(gradle.contains("libs.miuix.icons"))
        assertTrue(catalog.contains("miuix-preference-android"))
        assertTrue(catalog.contains("miuix-icons-symbol-android"))
        assertFalse(catalog.contains("miuix-nav"))
        assertFalse(catalog.contains("miuix-glass-icons"))
        assertFalse(catalog.contains("miuix-window"))
        val quality = source("QualitySheet.kt")
        val choices = source("QualityScreen.kt")
        assertTrue(quality.contains("ComposeView"))
        assertTrue(quality.contains("HolyTheme"))
        assertTrue(quality.contains("setViewTreeLifecycleOwner"))
        assertTrue(quality.contains("MATCH_PARENT"))
        assertTrue(quality.contains("anchorOnScreen"))
        assertTrue(quality.contains("forQualitySheet()"))
        assertTrue(choices.contains("GlassDefaults.style(isDark = true)"))
        assertTrue(choices.contains("GlassDropdownPopup"))
        assertTrue(choices.contains("GlassPopupItem"))
        assertTrue(choices.contains("fillMaxSize"))
        assertTrue(choices.contains("maxHeight"))
        assertTrue(choices.contains("始终最高可用"))
        assertTrue(choices.contains("正在播放"))
        assertTrue(choices.contains("hostTr(\"清晰度。{note}\""))
        assertTrue(choices.contains("contentDescription = qualityDescription"))
        assertTrue(choices.contains("qualityTierForRow"))
        assertTrue(choices.contains("show = show"))
        assertTrue(choices.contains("onDismissFinished"))
        assertFalse(choices.contains("show = true"))
        assertFalse(choices.contains("Footnote("))
        assertFalse(choices.contains("GroupedSurface.page"))
        assertFalse(quality.contains("GradientDrawable"))
        assertFalse(quality.contains("R.color.ink"))
        assertFalse(quality.contains("PanelMotion"))
        assertTrue(source("FeedActivity.kt").contains("QualitySheet.show"))
        assertTrue(source("FeedActivity.kt").contains("anchorOnScreen = qualityAnchor()"))
        assertTrue(source("FeedAdapter.kt").contains("fun qualityButtonOnScreen()"))
        assertTrue(source("SettingsScreen.kt").contains("HolyPage"))
        assertTrue(source("LibraryScreen.kt").contains("HolyPage"))
        assertTrue(source("XCollectScreen.kt").contains("HolyPage"))
        assertTrue(source("TelegramCollectScreen.kt").contains("HolyPage"))
        assertFalse(source("SettingsScreen.kt").contains("不会整段下载"))
        assertFalse(source("SettingsScreen.kt").contains("大约 2.5 秒"))
        assertTrue(catalog.contains("agp = \"9.5.3\""))
        assertTrue(catalog.contains("kotlin = \"2.5.0\""))
        assertTrue(catalog.contains("ksp = \"2.3.14\""))
        assertTrue(catalog.contains("miuix = \"0.9.5-rc06\""))
        assertFalse(catalog.contains("0.9.5-rc02"))
        assertTrue(source("CatalogGlass.kt").contains("progressiveBlur = sample != null && isRuntimeShaderSupported()"))
        assertTrue(source("CatalogGlass.kt").contains("backdrop = sample"))
        assertTrue(source("LibraryScreen.kt").contains("GlassIconButton"))
        assertTrue(source("HolyLayout.kt").contains("rememberLayerBackdrop()"))
        assertTrue(catalog.contains("room = \"2.8.5\""))
        assertTrue(catalog.contains("recyclerview = \"1.4.0\""))
        assertTrue(catalog.contains("coil = \"3.6.3\""))
        assertTrue(catalog.contains("io.coil-kt.coil3:coil"))
        assertTrue(catalog.contains("io.coil-kt.coil3:coil-network-okhttp"))
        assertTrue(gradle.contains("libs.coil.network.okhttp"))
        assertTrue(catalog.contains("ktor = \"3.6.2\""))
        assertTrue(catalog.contains("datastore = \"1.3.0\""))
        assertTrue(catalog.contains("security = \"1.1.0\"\n"))
        assertFalse(catalog.contains("1.1.0-alpha06"))
        assertTrue(catalog.contains("pikpak = \"3.2.0\""))
        assertTrue(catalog.contains("activity = \"1.13.0\""))
        assertTrue(catalog.contains("activityCompose = \"1.13.0\""))
        assertTrue(catalog.contains("material = \"1.14.0\""))
        assertTrue(catalog.contains("appcompat = \"1.8.0\""))
        assertTrue(catalog.contains("coroutines = \"1.11.0\""))
        assertTrue(catalog.contains("lifecycle = \"2.10.0\""))
        assertTrue(catalog.contains("core = \"1.19.0\""))
        assertTrue(catalog.contains("serialization = \"1.7.3\""))
        assertTrue(catalog.contains("navigationevent = \"1.1.2\""))
        assertTrue(catalog.contains("gsy = \"14.1.0\""))
        assertTrue(source("LibraryScreen.kt").contains("SingletonImageLoader"))
        assertTrue(source("LibraryScreen.kt").contains("TelegramThumbPlan.coilKey"))
        assertTrue(source("FeedAdapter.kt").contains("TelegramThumbPlan.coilKey"))
        assertTrue(source("PlaylistSheet.kt").contains("TelegramThumbPlan.coilKey"))
        assertFalse(source("FeedAdapter.kt").contains("import coil."))
        assertFalse(source("PlaylistSheet.kt").contains("import coil."))
        assertFalse(source("DeveloperWall.kt").contains("import coil."))
        assertTrue(source("PikPakCredentialStore.kt").contains("EncryptedSharedPreferences"))
        assertTrue(source("TelegramCredentialStore.kt").contains("EncryptedSharedPreferences"))
        assertTrue(source("XCookieStore.kt").contains("EncryptedSharedPreferences"))
        assertTrue(source("SettingsStore.kt").contains("preferencesDataStore"))
        assertFalse(catalog.contains("kotlin-android"))
        assertFalse(catalog.contains("miuix = \"0.9.1\""))
        assertTrue(catalog.contains("miuix-blur-android"))
        assertTrue(gradle.contains("libs.miuix.blur"))
        assertTrue(repoFile("app/src/main/AndroidManifest.xml").contains("top.yukonga.miuix.kmp.blur"))
        assertFalse(catalog.contains("room3"))
        assertFalse(gradle.contains("kapt"))
        assertFalse(gradle.contains("kotlin.android"))
        assertTrue(repoFile("gradle/wrapper/gradle-wrapper.properties").contains("gradle-9.9.3-bin.zip"))
        assertTrue(repoFile("build.gradle.kts").contains("kotlin-gradle-plugin:2.5.0"))
        assertTrue(repoFile("build.gradle.kts").contains("symbol-processing-gradle-plugin:2.3.14"))
        val compose = File(repoRoot(), "app/src/main/java/com/holyvideo/app/ui/compose")
        var sawBlurImport = false
        compose.walkTopDown().filter { it.isFile }.forEach { file ->
            val text = file.readText()
            if (text.contains("miuix.kmp.blur")) sawBlurImport = true
            assertFalse(file.name, text.contains("kernelsu", ignoreCase = true))
            assertFalse(file.name, text.contains("tiann"))
            assertFalse(file.name, text.contains("me.weishu"))
            assertFalse(file.name, text.contains("GLASS_SHADER"))
            assertFalse(file.name, text.contains("overrideLibrary"))
            if (file.name != "AppShell.kt" && file.name != "DramaSpaceScreen.kt") assertFalse(file.name, text.contains("HorizontalPager"))
        }
        assertTrue(sawBlurImport)
        assertTrue(source("AppShell.kt").contains("rememberCatalogBackdrop"))
        assertTrue(source("AppShell.kt").contains("rememberCatalogPageBackdrop"))
        assertTrue(source("AppShell.kt").contains("CatalogWash("))
        assertTrue(source("AppShell.kt").contains("layerBackdrop"))
        assertFalse(source("AppShell.kt").contains("slot.backdrop = pageBackdrop"))
        assertFalse(source("CatalogBackdrop.kt").contains("drawRect"))
        assertTrue(source("CatalogGlass.kt").contains("GlassDefaults.style"))
        assertFalse(source("LibraryScreen.kt").contains("modifier.background(surface)"))
        assertTrue(source("LibraryScreen.kt").contains("CatalogGlassPanel"))
        assertTrue(source("CatalogGlass.kt").contains("glassPress"))
        assertTrue(source("CatalogGlass.kt").contains("GlassCard"))
        assertFalse(source("CatalogGlass.kt").contains("PressFeedbackType.Sink"))
        assertTrue(source("QualityScreen.kt").contains("GlassPopupItem"))
        assertFalse(source("QualityScreen.kt").contains("GroupCard"))
        assertTrue(source("DeveloperWall.kt").contains("GroupCard"))
        assertFalse(source("HolyLiquidBar.kt").contains("glassPanel"))
        assertFalse(source("HolyLiquidBar.kt").contains("CatalogWash"))
        assertTrue(source("CatalogBackdrop.kt").contains("Appearance.BLUR_SDK"))
        assertTrue(source("AppShell.kt").contains("HorizontalPager"))
        assertFalse(source("FeedActivity.kt").contains("HorizontalPager"))
        val shell = File(repoRoot(), "app/src/main/java/com/holyvideo/app/shell")
        shell.walkTopDown().filter { it.isFile }.forEach { file ->
            val text = file.readText()
            assertFalse(file.name, text.contains("kernelsu", ignoreCase = true))
            assertFalse(file.name, text.contains("tiann"))
        }
    }

    private fun assertIconNear(source: String, marker: String) {
        val at = source.indexOf(marker)
        assertTrue(marker, at >= 0)
        val from = (at - 240).coerceAtLeast(0)
        val to = (at + 420).coerceAtMost(source.length)
        assertTrue(marker, source.substring(from, to).contains("HolyIcons."))
    }

    private fun source(name: String): String {
        val root = File(repoRoot(), "app/src/main/java")
        val found = root.walkTopDown().firstOrNull { it.isFile && it.name == name }
        return found?.readText() ?: error("$name not found")
    }

    private fun repoFile(path: String): String = File(repoRoot(), path).readText()

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile && File(current, "app").isDirectory) return current
            dir = current.parentFile
        }
        error("repo root not found from ${System.getProperty("user.dir")}")
    }
}
