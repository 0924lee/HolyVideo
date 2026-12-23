package com.holyvideo.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateContractTest {
    @Test
    fun parsesAPinnedReleaseManifest() {
        val parsed = parseUpdateManifest(sample())
        val manifest = (parsed as ManifestParse.Ok).manifest
        assertEquals(1, manifest.schemaVersion)
        assertEquals("9.9.9", manifest.versionName)
        assertEquals(200L, manifest.versionCode)
        assertEquals("HolyVideo-9.9.9.apk", manifest.apk.name)
        assertEquals(1000L, manifest.apk.sizeBytes)
        assertEquals("ab".repeat(32), manifest.apk.sha256)
        assertEquals(
            "https://github.com/0924lee/HolyVideo-release/releases/download/v9.9.9/HolyVideo-9.9.9.apk",
            manifest.apk.downloadUrl,
        )
    }

    @Test
    fun newerMeansAHigherVersionCodeOnly() {
        assertTrue(isNewerVersion(123, 122))
        assertFalse(isNewerVersion(122, 122))
        assertFalse(isNewerVersion(121, 122))
        val olderName = parseUpdateManifest(sample(versionCode = 200, versionName = "0.0.1"))
        val newerName = parseUpdateManifest(sample(versionCode = 100, versionName = "9.9.9"))
        val older = (olderName as ManifestParse.Ok).manifest
        val newer = (newerName as ManifestParse.Ok).manifest
        assertTrue(isNewerVersion(older.versionCode, newer.versionCode))
        assertFalse(older.versionName > newer.versionName)
    }

    @Test
    fun rejectsUnsafeOrMutableApkUrls() {
        assertTrue(parseUpdateManifest(sample(url = "http://github.com/0924lee/HolyVideo-release/releases/download/v9.9.9/HolyVideo-9.9.9.apk")) is ManifestParse.Rejected)
        assertTrue(parseUpdateManifest(sample(url = "https://user:token@github.com/0924lee/HolyVideo-release/releases/download/v9.9.9/HolyVideo-9.9.9.apk")) is ManifestParse.Rejected)
        assertTrue(parseUpdateManifest(sample(url = "https://example.com/HolyVideo-9.9.9.apk")) is ManifestParse.Rejected)
        assertTrue(parseUpdateManifest(sample(url = "https://github.com/0924lee/HolyVideo/releases/download/v9.9.9/HolyVideo-9.9.9.apk")) is ManifestParse.Rejected)
        assertTrue(
            parseUpdateManifest(
                sample(url = "https://github.com/0924lee/HolyVideo-release/releases/download/update/HolyVideo-9.9.9.apk"),
            ) is ManifestParse.Rejected,
        )
        assertEquals(UpdateSources.DISCOVERY_URL, "https://github.com/0924lee/HolyVideo-release/releases/download/update/update.json")
        assertEquals("update", parseReleaseAsset(UpdateSources.DISCOVERY_URL)?.tag)
    }

    @Test
    fun archiveManifestMustMatchTheImmutableAsset() {
        val discovery = (parseUpdateManifest(sample()) as ManifestParse.Ok).manifest
        val tag = parseReleaseAsset(discovery.apk.downloadUrl)!!.tag
        val archiveUrl = archiveManifestUrl(discovery.apk.downloadUrl)
        assertEquals(
            "https://github.com/0924lee/HolyVideo-release/releases/download/v9.9.9/update.json",
            archiveUrl,
        )
        assertNull(archiveManifestUrl(UpdateSources.DISCOVERY_URL))
        val archive = (parseUpdateManifest(sample()) as ManifestParse.Ok).manifest
        assertTrue(archiveAgrees(discovery, archive, tag))
        val otherSha = (parseUpdateManifest(sample(sha = "cd".repeat(32))) as ManifestParse.Ok).manifest
        assertFalse(archiveAgrees(discovery, otherSha, tag))
        assertFalse(archiveAgrees(discovery, archive, "update"))
    }

    @Test
    fun redirectHopsStayOnGithubHttps() {
        assertTrue(redirectUrlAllowed("https://release-assets.githubusercontent.com/github-production-release-asset/ab"))
        assertTrue(redirectUrlAllowed("https://objects.githubusercontent.com/github-production-release-asset/ab"))
        assertTrue(redirectUrlAllowed("https://github.com/0924lee/HolyVideo-release/releases/download/v9.9.9/HolyVideo-9.9.9.apk"))
        assertFalse(redirectUrlAllowed("http://release-assets.githubusercontent.com/ab"))
        assertFalse(redirectUrlAllowed("https://user:pw@github.com/0924lee/HolyVideo-release/releases/download/v1/a.apk"))
        assertFalse(redirectUrlAllowed("https://evil.example/apk"))
        val next = resolveRedirect(
            "https://github.com/0924lee/HolyVideo-release/releases/download/v9.9.9/HolyVideo-9.9.9.apk",
            "https://release-assets.githubusercontent.com/asset",
        )
        assertEquals("https://release-assets.githubusercontent.com/asset", next)
        assertNull(
            resolveRedirect(
                "https://github.com/0924lee/HolyVideo-release/releases/download/v9.9.9/HolyVideo-9.9.9.apk",
                "http://release-assets.githubusercontent.com/asset",
            ),
        )
    }

    @Test
    fun identityRequiresPackageAndTheKnownDebugCertificate() {
        val known = UpdateSources.KNOWN_DEBUG_CERT_SHA256
        val installed = ApkIdentity(UpdateSources.PACKAGE_NAME, setOf(known))
        assertTrue(acceptApkIdentity(ApkIdentity(UpdateSources.PACKAGE_NAME, setOf(known.uppercase())), installed))
        assertFalse(acceptApkIdentity(ApkIdentity("com.other.app", setOf(known)), installed))
        assertFalse(acceptApkIdentity(ApkIdentity(UpdateSources.PACKAGE_NAME, setOf("11".repeat(32))), installed))
        assertFalse(acceptApkIdentity(ApkIdentity(UpdateSources.PACKAGE_NAME, setOf(known)), ApkIdentity(UpdateSources.PACKAGE_NAME, setOf("22".repeat(32)))))
        assertFalse(acceptApkIdentity(null, installed))
        assertTrue(bytesMatch(1000, 1000, known, known.uppercase()))
        assertFalse(bytesMatch(999, 1000, known, known))
    }

    @Test
    fun downloadButtonShowsRealPercentThenInstall() {
        assertEquals("下载", updateActionLabel(UpdateDownload.Idle, 0, 1000))
        assertEquals("正在下载 0%", updateActionLabel(UpdateDownload.Working, 0, 1000))
        assertEquals("正在下载 21%", updateActionLabel(UpdateDownload.Working, 210, 1000))
        assertEquals("正在下载 100%", updateActionLabel(UpdateDownload.Working, 1000, 1000))
        assertEquals("安装", updateActionLabel(UpdateDownload.Ready, 1000, 1000))
        assertEquals("安装", updateActionLabel(UpdateDownload.NeedsSettings, 1000, 1000))
        assertEquals("重试", updateActionLabel(UpdateDownload.Failed, 0, 1000))
        assertFalse(updateActionAcceptsClick(UpdateDownload.Working))
        assertTrue(updateActionAcceptsClick(UpdateDownload.Ready))
        assertTrue(updateActionAcceptsClick(UpdateDownload.Failed))
        assertTrue(updateActionAcceptsClick(UpdateDownload.Idle))
        assertEquals("2026-11-28 15:04", displayPublishedAt("2026-11-28T15:04:00Z"))
    }

    @Test
    fun sheetAndSettingsUseOneBottomSheet() {
        val sheet = source("UpdateSheet.kt")
        val settings = source("SettingsScreen.kt")
        val feed = source("FeedActivity.kt")
        val layout = repoFile("app/src/main/res/layout/activity_feed.xml")
        assertTrue(sheet.contains("GlassBottomSheet("))
        assertTrue(sheet.contains("HolyTheme(appearance)"))
        assertTrue(sheet.contains("containerColor = plate"))
        assertTrue(sheet.contains("CatalogWashTone.plate"))
        assertTrue(sheet.contains("CatalogWashTone.card"))
        assertFalse(sheet.contains("HolyTheme {"))
        assertTrue(sheet.contains("progressiveBlur = false"))
        assertTrue(sheet.contains("rememberNavigationEventDispatcherOwner(parent = null)"))
        assertTrue(sheet.contains("LocalNavigationEventDispatcherOwner provides navigationOwner"))
        assertTrue(sheet.contains("backdrop = backdrop"))
        assertFalse(sheet.contains("backdrop = null"))
        assertTrue(sheet.contains("GlassBottomSheetDefaults.material()"))
        assertTrue(sheet.contains("GlassBottomSheetDefaults.stroke()"))
        assertTrue(sheet.contains("isRuntimeShaderSupported()"))
        assertTrue(sheet.contains("graphicsLayer { alpha = 0f }"))
        assertTrue(sheet.contains("layerBackdrop(backdrop)"))
        assertTrue(sheet.contains("CatalogWash(image = wash.image, photo = wash.photo)"))
        assertTrue(sheet.contains("GlassCardDefaults.colors()"))
        assertTrue(sheet.contains("GlassCardDefaults.colors(color = card)"))
        assertTrue(sheet.contains("DpSize(16.dp, 0.dp)"))
        assertTrue(sheet.contains("headerBottomContent"))
        assertTrue(sheet.contains("FooterButton(hostTr(\"稍后\")"))
        assertTrue(sheet.contains("updateActionLabel"))
        assertTrue(source("UpdateContract.kt").contains("正在下载 \$percent%"))
        assertFalse(sheet.contains("if (show)"))
        assertFalse(sheet.contains("if (shown)"))
        assertFalse(sheet.contains("Dialog("))
        assertTrue(settings.contains("检测更新"))
        val between = settings.substring(settings.indexOf("导出调试日志"), settings.indexOf("title = hostTr(\"关于\")"))
        assertTrue(between.contains("检测更新"))
        val updateRow = settings.substring(settings.indexOf("\"检测更新\""), settings.indexOf("if (onOpenAbout != null)"))
        assertTrue(updateRow.contains("MiuixIcons.Symbol.Promotions"))
        assertFalse(updateRow.contains("HolyIcons"))
        assertFalse(updateRow.contains("Campaign"))
        assertFalse(updateRow.contains("NewReleases"))
        val loop = settings.substring(settings.indexOf("ToggleRow(hostTr(\"循环当前\")"), settings.indexOf("ToggleRow(hostTr(\"长按二倍速\")"))
        assertTrue(loop.contains("HolyIcons.Loop"))
        assertTrue(feed.contains("checkAutomatically"))
        assertTrue(feed.contains("UpdateSheetHost("))
        val hostCall = feed.substring(feed.indexOf("UpdateSheetHost("), feed.indexOf("onHostOpen"))
        assertTrue(hostCall.contains("appearance = appearance"))
        assertTrue(hostCall.contains("wash = CatalogWashPaint("))
        assertTrue(hostCall.contains("image = catalogBackground"))
        assertTrue(hostCall.contains("backgroundOpacity"))
        val host = source("UpdateSheetHost.kt")
        assertTrue(host.contains("wash: CatalogWashPaint = CatalogWashPaint()"))
        assertTrue(host.contains("wash = wash"))
        assertTrue(host.contains("onHostOpen(false)"))
        assertTrue(host.contains("held = false"))
        assertFalse(host.contains("Dialog("))
        assertTrue(layout.contains("@+id/updateHost"))
        assertTrue(layout.indexOf("playBar") < layout.indexOf("updateHost"))
        val coordinator = source("UpdateCoordinator.kt")
        val ready = coordinator.substring(coordinator.indexOf("download = UpdateDownload.Ready"), coordinator.indexOf("private fun markDownloadFailed"))
        assertFalse(ready.contains("launchInstaller"))
        assertTrue(coordinator.contains("CoroutineExceptionHandler"))
        assertTrue(coordinator.contains("CancellationException"))
        val guarded = coordinator.substring(coordinator.indexOf("checkJob = scope.launch"), coordinator.indexOf("private fun startDownload"))
        assertTrue(guarded.contains("catch (_: Throwable)"))
        assertTrue(guarded.contains("summary = \"检查失败\""))
    }

    private fun sample(
        versionCode: Long = 200,
        versionName: String = "9.9.9",
        url: String = "https://github.com/0924lee/HolyVideo-release/releases/download/v9.9.9/HolyVideo-9.9.9.apk",
        sha: String = "ab".repeat(32),
        size: Long = 1000,
    ): String = """
        {
          "schemaVersion": 1,
          "versionName": "$versionName",
          "versionCode": $versionCode,
          "publishedAt": "2026-11-28T15:04:00Z",
          "changelog": "修复播放",
          "apk": {
            "name": "HolyVideo-9.9.9.apk",
            "downloadUrl": "$url",
            "sizeBytes": $size,
            "sha256": "$sha"
          }
        }
    """.trimIndent()

    private fun source(name: String): String {
        val root = repoRoot().resolve("app/src/main/java")
        return root.walkTopDown().first { it.isFile && it.name == name }.readText()
    }

    private fun repoFile(path: String): String = repoRoot().resolve(path).readText()

    private fun repoRoot(): java.io.File {
        var dir: java.io.File? = java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (java.io.File(current, "settings.gradle.kts").isFile) return current
            dir = current.parentFile
        }
        error("repo root not found")
    }
}
