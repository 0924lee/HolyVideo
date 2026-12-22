package com.hentaipark.hentai_park

import com.holyvideo.app.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.holyvideo.app.leepark.LocalParkAppearance
import com.holyvideo.app.leepark.miuix3.*
import com.holyvideo.app.ui.compose.CatalogWash
import com.holyvideo.app.ui.compose.GroupedSurface
import com.holyvideo.app.ui.compose.LocalCatalogWash
import com.holyvideo.app.ui.compose.catalogPageGlass
import com.holyvideo.app.ui.compose.rememberCatalogBackdrop
import com.holyvideo.app.ui.compose.rememberCatalogPageBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val rootLabels = listOf("发现", "收藏", "下载", "我的")
internal val rootIcons = listOf(R.drawable.nav_discovery, R.drawable.nav_favorites, R.drawable.nav_downloads, R.drawable.nav_account)
internal val activeIcons = listOf(R.drawable.discover_selected, R.drawable.favorites_selected, R.drawable.download_selected, R.drawable.account_selected)

@Composable
internal fun RootNavigation(selected: Int, prefs: ReaderPreferences, select: (Int) -> Unit,
                             badges: List<Int> = emptyList(), content: @Composable () -> Unit) {
    val window = LocalConfiguration.current
    val rail = window.screenWidthDp >= 840 && minOf(window.screenWidthDp, window.screenHeightDp) >= 600
    val icon: @Composable (Int) -> Unit = { i -> Icon(painterResource(if(i==selected) activeIcons[i] else rootIcons[i]), contentDescription = null) }
    if (rail) {
        Row(Modifier.fillMaxSize()) {
            NavigationRail(windowInsets = WindowInsets(0.dp), containerColor = Color.Transparent) {
                rootLabels.forEachIndexed { i, label ->
                    NavigationRailItem(selected == i, { select(i) }, {
                        BadgedBox(badge = { if (badges.getOrNull(i)?.let { it > 0 } == true) Badge { Text(badges[i].toString()) } }) { icon(i) }
                    }, label = { RootLabel(prefs.tr(label)) })
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight().navigationBarsPadding()) { content() }
        }
        return
    }

    val appearance = LocalParkAppearance.current
    val shellBackdrop = rememberCatalogBackdrop()
    val needsSample = shellBackdrop != null && (appearance.glass || appearance.blur)
    val wash = LocalCatalogWash.current
    val barHeight = rootBarHeight(appearance.floatingBar)
    Box(Modifier.fillMaxSize()) {
        // 与宿主 AppShell 一样把背景与页面放进 layerBackdrop，供底部玻璃胶囊真实采样。
        Box(
            Modifier
                .fillMaxSize()
                .then(if (needsSample && shellBackdrop != null) Modifier.layerBackdrop(shellBackdrop) else Modifier),
        ) {
            val pageBackdrop = rememberCatalogPageBackdrop()
            when {
                appearance.customBackground -> {
                    if (pageBackdrop != null) {
                        Box(Modifier.fillMaxSize().layerBackdrop(pageBackdrop)) {
                            CatalogWash(image = wash.image, photo = wash.photo)
                        }
                    } else CatalogWash(image = wash.image, photo = wash.photo)
                }
                pageBackdrop != null && isRuntimeShaderSupported() -> {
                    Box(Modifier.fillMaxSize().layerBackdrop(pageBackdrop)) {
                        CatalogWash(image = wash.image, photo = wash.photo)
                    }
                    Box(Modifier.fillMaxSize().catalogPageGlass(pageBackdrop))
                }
                else -> Box(Modifier.fillMaxSize().background(GroupedSurface.page(MiuixTheme.colorScheme)))
            }
            Box(Modifier.fillMaxSize().padding(bottom = barHeight)) { content() }
        }
        ParkRootBar(
            selected = selected,
            tr = prefs::tr,
            select = select,
            badges = badges,
            backdrop = if (needsSample) shellBackdrop else null,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Composable
private fun RootLabel(label: String) {
    BasicText(label,style=LocalTextStyle.current.copy(color=LocalContentColor.current),
        maxLines=1,softWrap=false,autoSize=TextAutoSize.StepBased(minFontSize=8.sp,maxFontSize=12.sp,stepSize=.5.sp))
}
