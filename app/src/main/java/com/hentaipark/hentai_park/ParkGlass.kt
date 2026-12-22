package com.hentaipark.hentai_park

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.holyvideo.app.ui.compose.LocalCatalogPageBackdrop
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 宿主目录/设置页同一套 `glassPanel` 玻璃面板；没有 runtime shader 或背景层时使用
 * 传入的主机色调作为实体回退，不改变任何布局与按钮。
 */
@Composable
internal fun Modifier.parkGlassBand(corner: Dp = 0.dp, fallback: Color = Color.Transparent): Modifier {
    val backdrop = LocalCatalogPageBackdrop.current
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    return if (backdrop != null && isRuntimeShaderSupported()) {
        glassPanel(
            backdrop = backdrop,
            shape = GlassShape(corner),
            style = GlassDefaults.style(dark),
            shadow = null,
            shading = true,
        )
    } else if (fallback != Color.Transparent) {
        clip(RoundedCornerShape(corner)).background(fallback)
    } else this
}
