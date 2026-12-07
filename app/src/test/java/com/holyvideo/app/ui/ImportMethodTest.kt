package com.holyvideo.app.ui

import com.holyvideo.app.ui.compose.ImportMethod
import org.junit.Assert.assertEquals
import org.junit.Test

class ImportMethodTest {
    @Test
    fun firstVisitIsXAndChoosingOnlyChangesTheMethod() {
        assertEquals(ImportMethod.X, ImportMethod.initial)
        assertEquals(
            listOf("从 X 生成", "从 Telegram 生成", "从PikPak生成", "导入文件", "导入订阅", "网站"),
            ImportMethod.entries.map { it.label },
        )
        assertEquals(
            listOf("X", "Telegram", "PikPak", "文件", "订阅", "网站"),
            ImportMethod.entries.map { it.menuLabel },
        )
        assertEquals(ImportMethod.X, ImportMethod.fromIndex(0))
        assertEquals(ImportMethod.Telegram, ImportMethod.fromIndex(1))
        assertEquals(ImportMethod.PikPak, ImportMethod.fromIndex(2))
        assertEquals(ImportMethod.File, ImportMethod.fromIndex(3))
        assertEquals(ImportMethod.Subscription, ImportMethod.fromIndex(4))
        assertEquals(ImportMethod.Website, ImportMethod.fromIndex(5))
        assertEquals(ImportMethod.Telegram, ImportMethod.fromIndex(9, ImportMethod.Telegram))
    }
}
