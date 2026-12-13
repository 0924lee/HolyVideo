package com.holyvideo.app.ui.compose

import org.junit.Assert.assertEquals
import org.junit.Test

class HintTextTest {
    @Test
    fun stripsFullwidthAndAsciiParens() {
        assertEquals(
            "Cookie 文本",
            stripHintParens("Cookie 文本（k=v; / JSON / cookies.txt）"),
        )
        assertEquals(
            "请输入账号",
            stripHintParens("请输入账号（4 至 20 位字母、数字或下划线）"),
        )
        assertEquals(
            "请输入密码",
            stripHintParens("请输入密码（6 至 20 位）"),
        )
        assertEquals(
            "请输入账号",
            stripHintParens("请输入账号 (4 to 20)"),
        )
        assertEquals("账号", stripHintParens("账号"))
    }
}
