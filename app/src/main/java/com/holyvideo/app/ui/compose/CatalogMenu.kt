package com.holyvideo.app.ui.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Official menus floor their width at 200dp. Measuring the labels that are
 * actually shown, plus the item's horizontal padding, keeps a short menu
 * from gaining that empty band.
 */
@Composable
internal fun catalogMenuWidth(
    labels: List<String> = emptyList(),
): Dp {
    val actual = labels.ifEmpty {
        listOf(hostTr("资源更新"), hostTr("资源导入"), hostTr("资源导出"), hostTr("秘密基地"))
    }
    if (actual.isEmpty()) return 0.dp
    val style = TextStyle(
        fontSize = MiuixTheme.textStyles.body1.fontSize,
        fontWeight = FontWeight.Medium,
    )
    val measurer = rememberTextMeasurer()
    val widest = actual.maxOf { label ->
        measurer.measure(label, style = style, maxLines = 1, softWrap = false).size.width
    }
    return with(LocalDensity.current) { widest.toDp() } + GlassPopupDefaults.ItemPaddingHorizontal * 2 + 2.dp
}
