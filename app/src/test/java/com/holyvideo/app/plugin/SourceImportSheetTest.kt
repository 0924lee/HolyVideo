package com.holyvideo.app.plugin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SourceImportSheetTest {
    @Test
    fun sheetUsesCatalogWashPlateAndConfirmCopy() {
        val sheet = text("app/src/main/java/com/holyvideo/app/ui/compose/SourceImportSheet.kt")
        val vm = text("app/src/main/java/com/holyvideo/app/ui/LibraryViewModel.kt")
        assertTrue(sheet.contains("CatalogWashTone.plate"))
        assertTrue(sheet.contains("CatalogWashTone.card"))
        assertTrue(sheet.contains("正在获取视频源信息"))
        assertTrue(vm.contains("正在获取远程分享链接"))
        assertTrue(sheet.contains("导入并启用"))
        assertTrue(sheet.contains("确认导入后才会生效"))
        assertTrue(sheet.contains("查看来源地址"))
        assertTrue(sheet.contains("GlassBottomSheet"))
        assertFalse(sheet.contains("HGhubX"))
    }

    @Test
    fun manageDialogUsesWashPlateAndStripsParens() {
        val library = text("app/src/main/java/com/holyvideo/app/ui/compose/LibraryScreen.kt")
        assertTrue(library.contains("CatalogWashTone.plate(dark)"))
        assertTrue(library.contains("panelColor = plate"))
        assertTrue(library.contains("stripHintParens(\"Cookie 文本"))
        assertTrue(library.contains("stripHintParens(field.placeholder"))
    }

    @Test
    fun viewModelConfirmStaysOnResourcesAndDeepLinkLoadsSheet() {
        val vm = text("app/src/main/java/com/holyvideo/app/ui/LibraryViewModel.kt")
        assertTrue(vm.contains("fun confirmSourceImport()"))
        assertTrue(vm.contains("已导入 "))
        assertTrue(vm.contains("MainTab.Resources"))
        assertTrue(vm.contains("raw.startsWith(\"hghubx://\""))
        assertTrue(vm.contains("documents.size == 1"))
        assertTrue(vm.contains("presentSourceOffer"))
        assertTrue(vm.contains("fun confirmPlugins()"))
    }

    @Test
    fun appShellHostsSourceImportSheet() {
        // 1.7.232: hosted by FeedActivity above the resident bar, not inside AppShell.
        val activity = text("app/src/main/java/com/holyvideo/app/ui/FeedActivity.kt")
        assertTrue(activity.contains("SourceImportSheetHost("))
    }

    @Test
    fun packageParsesDescriptionAndAuthor() {
        val pack = """
            {
              "schemaVersion": 1,
              "manifest": {
                "id": "com.example.desc",
                "name": "描述源",
                "version": "1.2.3",
                "apiVersion": "1",
                "description": "一段说明",
                "author": "Zaka",
                "runtime": {"kind": "quickjs", "entry": "inline"},
                "network": {"origins": ["https://example.com"]},
                "capabilities": {"home": true, "search": true, "detail": {"episodes": true}}
              },
              "code": "module.exports = {}"
            }
        """.trimIndent()
        val document = PluginPackageParser.parse(pack)
        assertTrue(document.description.contains("一段说明"))
        assertTrue(document.author == "Zaka")
        assertTrue(document.capabilities.tags().contains("首页"))
        assertTrue(document.capabilities.tags().contains("搜索"))
        assertTrue(document.capabilities.tags().contains("选集"))
    }

    @Test
    fun loadingPanelFailureStaysOnPanelAsFailed() {
        val vm = text("app/src/main/java/com/holyvideo/app/ui/LibraryViewModel.kt")
        val start = vm.indexOf("private fun showImportError(message: String)")
        val body = vm.substring(start, vm.indexOf("private fun importFailureMessage", start))
        val loading = body.indexOf("current is SourceImportUi.Loading")
        val failed = body.indexOf("SourceImportUi.Failed(")
        val ret = body.indexOf("return", failed)
        val nav = body.indexOf("requestPlace(ShellNavigation.openImport())")
        assertTrue(loading in 0 until failed)
        assertTrue(failed < ret)
        assertTrue(ret < nav)
        assertTrue(body.contains("current.sourceHost"))
    }

    private fun text(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(8) {
            val current = dir ?: return@repeat
            val found = File(current, relative)
            if (found.exists()) return found.readText()
            dir = current.parentFile
        }
        error("$relative not found")
    }
}
