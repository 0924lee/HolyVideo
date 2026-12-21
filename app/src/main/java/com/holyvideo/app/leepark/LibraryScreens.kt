package com.holyvideo.app.leepark

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val relativeTimeFormatter = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())

fun formatTime(millis: Long): String = if (millis <= 0) "" else relativeTimeFormatter.format(java.util.Date(millis))

data class SettingsChoice(val label: String, val value: Any)

/** 根页面通用的顶部标题区（不用顶栏返回，给悬浮底栏留空间）。 */
@Composable
private fun RootHeader(
    title: String,
    subtitle: String,
    actions: (@Composable () -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.onSurface, style = MiuixTheme.textStyles.title1)
            Text(
                subtitle,
                modifier = Modifier.padding(top = 2.dp),
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote1,
            )
        }
        actions?.invoke()
    }
}

@Composable
fun LibraryScreen(
    db: ParkDb,
    prefs: ParkPrefs,
    runtime: LeeParkRuntime,
    refreshTick: Int,
    onOpenDetail: (ParkWork) -> Unit,
    onOpenReader: (ParkWork, String?) -> Unit,
    onSearch: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    var favorites by remember { mutableStateOf<List<ParkWork>>(emptyList()) }
    var categories by remember { mutableStateOf<List<ParkCategory>>(emptyList()) }
    var category by remember { mutableStateOf<Long?>(null) }
    var query by remember { mutableStateOf("") }
    var grid by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshTick, reload, category) {
        withContext(Dispatchers.IO) {
            favorites = db.favoritesInCategory(category)
            categories = db.categories()
        }
    }
    val shown = remember(favorites, query) {
        if (query.isBlank()) favorites
        else favorites.filter { it.title.contains(query.trim(), ignoreCase = true) }
    }
    val columns = when {
        prefs.gridColumns > 0 -> prefs.gridColumns
        context.resources.configuration.screenWidthDp >= 600 -> 4
        else -> 3
    }

    Box(Modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            RootHeader("收藏", "本地书库 · ${favorites.size} 部收藏", actions = {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer)
                        .clickable(onClick = onSearch),
                    contentAlignment = Alignment.Center,
                ) { ParkIcon("search", colors.onSurface, Modifier.size(22.dp)) }
            })
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ParkChip("全部", category == null) { category = null }
                categories.forEach { cat ->
                    ParkChip("${cat.name} ${cat.count}", category == cat.id) { category = cat.id }
                }
            }
            Row(
                Modifier.padding(horizontal = 20.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ParkTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.weight(1f), label = "筛选本地收藏",
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer)
                        .clickable { grid = !grid },
                    contentAlignment = Alignment.Center,
                ) { ParkIcon(if (grid) "list" else "image", colors.onSurface, Modifier.size(22.dp)) }
            }
            when {
                shown.isEmpty() && favorites.isEmpty() -> ParkEmpty(
                    if (category == null) "还没有收藏作品。在发现页打开站点，进入详情后点收藏。"
                    else "这个分类下还没有收藏作品",
                )
                shown.isEmpty() -> ParkEmpty("没有匹配“$query”的收藏")
                grid -> LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 104.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    gridItems(shown, key = { "${it.source}:${it.id}" }) { work ->
                        ParkWorkCard(work, prefs, runtime) { onOpenDetail(work) }
                    }
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listItems(shown, key = { "${it.source}:${it.id}" }) { work ->
                        ParkCard(onClick = { onOpenDetail(work) }) {
                            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                ParkCover(work.cover, Modifier.size(width = 54.dp, height = 72.dp).clip(RoundedCornerShape(10.dp)), work.title)
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text(work.title, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${work.source} · ${parkDomainNames[work.mediaKind] ?: work.mediaKind.ifBlank { work.category }}",
                                        modifier = Modifier.padding(top = 4.dp),
                                        color = colors.onSurfaceVariantSummary,
                                        style = MiuixTheme.textStyles.footnote1,
                                        maxLines = 1,
                                    )
                                }
                                ParkTextButton("阅读", { onOpenReader(work, null) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DownloadsScreen(db: ParkDb, prefs: ParkPrefs, onOpenLegacy: () -> Unit, onOpenMigration: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    var downloads by remember { mutableStateOf<List<ParkDownloadEntry>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) {
        withContext(Dispatchers.IO) { downloads = db.downloads() }
    }
    Box(Modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            RootHeader("下载", "离线任务 · ${downloads.size} 个", actions = {
                ParkTextButton("刷新", { reload++ })
            })
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item("notice") {
                    ParkCard {
                        Column(Modifier.padding(14.dp)) {
                            Text("离线下载", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                            Text(
                                "下载任务表与旧 LeePark 共用（download_tasks）。原生首版读取任务队列；真正执行下载、暂停与删除仍沿用 :leepark 现有的 DownloadService，可在旧版界面操作。仅 WiFi 下载等设置已同步到 park/settings.json。",
                                modifier = Modifier.padding(top = 6.dp),
                                color = colors.onSurfaceVariantSummary,
                                style = MiuixTheme.textStyles.footnote1,
                            )
                            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ParkButton("旧版下载管理", onOpenLegacy, Modifier.height(40.dp), primary = false)
                                ParkButton("迁移与兼容", onOpenMigration, Modifier.height(40.dp), primary = false)
                            }
                        }
                    }
                }
                if (downloads.isEmpty()) item("empty") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text("没有离线任务", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
                    }
                } else listItems(downloads, key = { it.uid }) { entry ->
                    ParkCard {
                        Column(Modifier.padding(14.dp)) {
                            Text(entry.title, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${entry.source} · ${entry.stateText}",
                                modifier = Modifier.padding(top = 4.dp),
                                color = colors.primary,
                                style = MiuixTheme.textStyles.footnote1,
                            )
                            Text(
                                entry.dir,
                                modifier = Modifier.padding(top = 2.dp),
                                color = colors.onSurfaceVariantSummary,
                                style = MiuixTheme.textStyles.footnote2,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ProfileScreen(
    db: ParkDb,
    prefs: ParkPrefs,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSubscriptions: () -> Unit,
    onOpenShortVideo: () -> Unit,
    onOpenVoice: () -> Unit,
    onOpenTavern: () -> Unit,
    onOpenMigration: () -> Unit,
    onOpenLegacy: () -> Unit,
    onOpenWeb: () -> Unit,
    onRefresh: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    var counts by remember { mutableStateOf(Triple(0, 0, 0)) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { counts = db.counts() } }
    Box(Modifier.fillMaxSize().background(colors.background)) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("header") { RootHeader("我的", "LeePark 原生版 · Rust 核心") {} }
            item("stats") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile("收藏", counts.first.toString(), Modifier.weight(1f))
                    StatTile("历史", counts.second.toString(), Modifier.weight(1f))
                    StatTile("下载", counts.third.toString(), Modifier.weight(1f))
                }
            }
            item("entries") {
                ParkCard {
                    ProfileRow("设置", "阅读、播放、弹幕与数据", "gear", onOpenSettings)
                    ParkDivider()
                    ProfileRow("历史记录", "最近阅读与观看", "history", onOpenHistory)
                    ParkDivider()
                    ProfileRow("订阅", "站点更新订阅与通知", "download", onOpenSubscriptions)
                    ParkDivider()
                    ProfileRow("短视频", "竖滑视频流", "play", onOpenShortVideo)
                    ParkDivider()
                    ProfileRow("音声", "目录、序列、字幕与后台播放", "audio", onOpenVoice)
                    ParkDivider()
                    ProfileRow("酒馆", "角色卡、世界书与会话", "tavern", onOpenTavern)
                    ParkDivider()
                    ProfileRow("内置网页", "WebView 浏览器", "web", onOpenWeb)
                    ParkDivider()
                    ProfileRow("迁移与兼容", "源标识映射、书库核对与备份", "migration", onOpenMigration)
                    ParkDivider()
                    ProfileRow("旧版界面（Flutter 回退）", "登录、验证码、下载执行等未覆盖功能", "web", onOpenLegacy)
                }
            }
            item("about") {
                ParkCard {
                    Column(Modifier.padding(14.dp)) {
                        Text("关于与许可证", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        Text(
                            "LeePark 为 HolyVideo 的独立 :leepark 进程模块。本版合入了 Hentai-Park 的 Rust 核心（AGPL-3.0），界面用 Compose + Miuix 0.9.5-rc06 重做；整体受 GPL-3.0 / AGPL-3.0 条款约束，详见应用内说明与交付报告。",
                            modifier = Modifier.padding(top = 6.dp),
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainer).padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, color = colors.onSurface, style = MiuixTheme.textStyles.title2)
        Text(label, modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
    }
}

@Composable
private fun ProfileRow(title: String, summary: String, icon: String, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(colors.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) { ParkIcon(icon, colors.primary, Modifier.size(20.dp)) }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(summary, modifier = Modifier.padding(top = 1.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ParkIcon("chevron", colors.onSurfaceVariantSummary, Modifier.size(18.dp))
    }
}

@Composable
private fun ChoiceRow(
    title: String,
    choices: List<SettingsChoice>,
    current: Any?,
    onSelect: (Any) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(title, color = colors.onSurface, style = MiuixTheme.textStyles.body1)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            choices.forEach { choice ->
                ParkChip(choice.label, choice.value == current) { onSelect(choice.value) }
            }
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        ParkSectionTitle(title)
        ParkCard { Column { content() } }
    }
}

@Composable
fun SettingsScreen(
    prefs: ParkPrefs,
    db: ParkDb,
    runtime: LeeParkRuntime,
    onBack: () -> Unit,
    onPush: (ParkScreen) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    var counts by remember { mutableStateOf(Triple(0, 0, 0)) }
    var appearance by remember { mutableStateOf(ParkAppearance.read(context)) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { counts = db.counts() } }
    ParkPage("设置", onBack = onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 28.dp),
        ) {
            SettingsSection("外观") {
                ParkRow(
                    "跟随宿主主题",
                    "主题：${when (appearance.theme) { "light" -> "浅色"; "dark" -> "深色"; else -> "跟随系统" }} · 强调色 ${"%06X".format(appearance.accent and 0xFFFFFF)} · 毛玻璃${if (appearance.glass || appearance.blur) "开启" else "关闭"}。外观由主应用 HolyVideo 设置后同步到 leepark_theme 快照。",
                )
                ParkDivider()
                ParkRow("宿主 Miuix 组件", "页面、卡片、输入框、开关与底栏使用 Miuix 0.9.5-rc06 配色与圆角。")
            }
            SettingsSection("图片阅读器") {
                ChoiceRow(
                    "阅读模式",
                    listOf(
                        SettingsChoice("上下滚动（条漫）", 0),
                        SettingsChoice("左右翻页（左到右）", 1),
                        SettingsChoice("左右翻页（日漫右到左）", 2),
                    ),
                    prefs.readerMode,
                ) { prefs.changeReaderMode(it as Int) }
                ParkDivider()
                ChoiceRow(
                    "网格列数（收藏）",
                    listOf(0, 2, 3, 4).map { SettingsChoice(if (it == 0) "自动" else "$it 列", it) },
                    prefs.gridColumns,
                ) { prefs.changeGridColumns(it as Int) }
                ParkDivider()
                ChoiceRow(
                    "预加载页数",
                    listOf(0, 2, 4, 8, 10).map { SettingsChoice("$it 页", it) },
                    prefs.preloadPages,
                ) { prefs.changePreload(it as Int) }
                ParkDivider()
                ParkSwitchRow("裁切页面留白", "裁掉漫画页边空白后铺满宽度", prefs.readerCrop) { prefs.changeReaderCrop(it) }
                ParkDivider()
                ParkSwitchRow("保持屏幕常亮", "阅读时不让屏幕自动熄灭", prefs.keepScreenOn) { prefs.changeKeepScreenOn(it) }
                ParkDivider()
                ParkSwitchRow("音量键翻页", "阅读器内用音量键翻页", prefs.volumeKeyPaging) { prefs.changeVolumeKeyPaging(it) }
                ParkDivider()
                ParkSwitchRow("点击翻页", "点屏幕左右区域翻页", prefs.tapToPage) { prefs.changeTapToPage(it) }
            }
            SettingsSection("视频与短视频") {
                ParkSwitchRow("弹幕开关", "播放视频时显示弹幕（原生首版仅保存开关与区域，弹幕渲染沿用旧版）", prefs.danmakuOn) { prefs.changeDanmaku(it) }
                ParkDivider()
                ChoiceRow(
                    "弹幕区域",
                    listOf(
                        SettingsChoice("上方四分之一", "topQuarter"),
                        SettingsChoice("上半屏", "topHalf"),
                        SettingsChoice("下半屏", "bottomHalf"),
                        SettingsChoice("全屏", "full"),
                    ),
                    prefs.danmakuArea,
                ) { prefs.changeDanmakuArea(it as String) }
                ParkDivider()
                ChoiceRow(
                    "默认倍速",
                    listOf(0.5f, 1f, 1.25f, 1.5f, 2f).map { SettingsChoice("${it}x", it) },
                    prefs.playbackSpeed,
                ) { prefs.changePlaybackSpeed(it as Float) }
                ParkDivider()
                ParkSwitchRow("短视频默认静音", "进入竖滑视频流时先静音播放", prefs.shortMuted) { prefs.changeShortMuted(it) }
                ParkDivider()
                ChoiceRow(
                    "短视频预加载数",
                    listOf(0, 1, 2, 4, 8).map { SettingsChoice("$it", it) },
                    prefs.shortPreload,
                ) { prefs.changeShortPreload(it as Int) }
            }
            SettingsSection("下载与存储") {
                ParkSwitchRow("仅 WiFi 下载", "移动网络下不开始新的离线任务", prefs.wifiOnly) { prefs.changeWifiOnly(it) }
                ParkDivider()
                ParkRow("书库统计", "收藏 ${counts.first} · 历史 ${counts.second} · 下载 ${counts.third}；数据库与旧版共用 park/park.db（schema 10）")
                ParkDivider()
                ParkRow("下载执行", "原生首版读取任务列表；下载执行由 :leepark 的 DownloadService 完成，可在旧版界面管理", onClick = { LeeparkLegacyBridge.openLegacy(context) })
            }
            SettingsSection("小说阅读") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text("字号 ${"%.0f".format(prefs.novelFontSize)}sp", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkChip("减小", false) { prefs.changeNovelFontSize(prefs.novelFontSize - 1f) }
                        ParkChip("${"%.0f".format(prefs.novelFontSize)}", true) {}
                        ParkChip("增大", false) { prefs.changeNovelFontSize(prefs.novelFontSize + 1f) }
                    }
                }
                ParkDivider()
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text("行距 ${"%.1f".format(prefs.novelLineHeight)}", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkChip("紧凑", prefs.novelLineHeight <= 1.55f) { prefs.changeNovelLineHeight(1.5f) }
                        ParkChip("标准", prefs.novelLineHeight > 1.55f && prefs.novelLineHeight < 2.05f) { prefs.changeNovelLineHeight(1.8f) }
                        ParkChip("宽松", prefs.novelLineHeight >= 2.05f) { prefs.changeNovelLineHeight(2.2f) }
                    }
                }
                ParkDivider()
                ChoiceRow(
                    "阅读主题",
                    listOf(
                        SettingsChoice("纸张", "paper"), SettingsChoice("白色", "white"),
                        SettingsChoice("护眼绿", "green"), SettingsChoice("夜间", "dark"),
                        SettingsChoice("跟随系统", "system"),
                    ),
                    prefs.novelTheme,
                ) { prefs.changeNovelTheme(it as String) }
            }
            SettingsSection("兼容与回退") {
                ParkRow("迁移与兼容", "源标识映射、数据库逐表核对说明与备份入口", onClick = { onPush(ParkScreen.Migration) })
                ParkDivider()
                ParkRow("旧版 Flutter 界面", "未覆盖功能可随时切回，数据文件与原生共用", onClick = { LeeparkLegacyBridge.openLegacy(context) })
            }
            SettingsSection("关于") {
                ParkRow("版本", runCatching {
                    val info = context.packageManager.getPackageInfo(context.packageName, 0)
                    "${info.versionName} (${info.versionCode}) · Rust 核心 park-ffi 0.1.0"
                }.getOrDefault("未知"))
                ParkDivider()
                ParkRow("许可与版权", "LeePark 原生界面来自 HolyVideo（GPL-3.0）；业务核心移植自 Hentai-Park（AGPL-3.0）。再分发须遵守 AGPL-3.0 第 13 条等条款，详见报告与 NOTICE。")
            }
        }
    }
}

@Composable
fun HistoryScreen(db: ParkDb, prefs: ParkPrefs, onBack: () -> Unit, onOpenWork: (ParkWork) -> Unit) {
    val colors = MiuixTheme.colorScheme
    var entries by remember { mutableStateOf<List<ParkHistoryEntry>>(emptyList()) }
    var confirmClear by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(reload) { withContext(Dispatchers.IO) { entries = db.history() } }
    ParkPage("历史记录", onBack = onBack, actions = {
        if (entries.isNotEmpty()) ParkTextButton("清空", { confirmClear = true })
    }) {
        if (entries.isEmpty()) ParkEmpty("还没有阅读或观看记录")
        else LazyColumn(
            Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listItems(entries, key = { "${it.work.source}:${it.work.id}" }) { entry ->
                val work = entry.work
                ParkCard(onClick = { onOpenWork(work) }) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        ParkCover(work.cover, Modifier.size(width = 54.dp, height = 72.dp).clip(RoundedCornerShape(10.dp)), work.title)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(work.title, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val chapter = entry.chapterTitle?.takeIf { it.isNotBlank() }
                            if (chapter != null) Text(chapter, modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val progress = when {
                                entry.pageCount > 0 -> "第 ${entry.page + 1}/${entry.pageCount} 页"
                                entry.position != null && entry.position > 0 -> "看到 ${entry.position} 秒"
                                else -> ""
                            }
                            Text(
                                listOf(progress, formatTime(entry.time)).filter { it.isNotBlank() }.joinToString(" · "),
                                modifier = Modifier.padding(top = 2.dp),
                                color = colors.primary,
                                style = MiuixTheme.textStyles.footnote2,
                            )
                        }
                    }
                }
            }
        }
        if (confirmClear) ParkDialog(
            title = "清空历史记录",
            message = "只会删除阅读/观看历史记录，不会删除收藏和下载文件。",
            confirm = "清空",
            onConfirm = {
                confirmClear = false
                scope.launch {
                    withContext(Dispatchers.IO) { db.clearHistory() }
                    reload++
                }
            },
            onDismiss = { confirmClear = false },
        )
    }
}

@Composable
fun SubscriptionsScreen(db: ParkDb, prefs: ParkPrefs, onBack: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    var rows by remember { mutableStateOf<List<ParkDb.SubscriptionRow>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(reload) { withContext(Dispatchers.IO) { rows = db.subscriptions() } }
    ParkPage("订阅", onBack = onBack, actions = {
        ParkTextButton("旧版管理", { LeeparkLegacyBridge.openLegacy(context) })
    }) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            Text(
                "订阅表由 Rust 核心与旧版共用（subscriptions / subscription_checks / subscription_events）。后台 SubscriptionJob 继续运行在 :leepark 进程；原生首版可查看并启停订阅，编辑、抓取与通知设置请使用旧版界面。",
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote1,
            )
            if (rows.isEmpty()) ParkEmpty("还没有订阅。可在旧版界面为站点收藏/目录创建订阅。")
            else LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listItems(rows, key = { it.identity }) { row ->
                    ParkCard {
                        ParkSwitchRow(
                            title = row.label.ifBlank { row.target },
                            summary = "${row.source} · ${row.dimension} · ${row.target}",
                            checked = row.enabled,
                        ) { enabled ->
                            scope.launch {
                                withContext(Dispatchers.IO) { db.setSubscriptionEnabled(row.identity, enabled) }
                                reload++
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MigrationScreen(
    db: ParkDb,
    runtime: LeeParkRuntime,
    prefs: ParkPrefs,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }
    var counts by remember { mutableStateOf(Triple(0, 0, 0)) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { counts = db.counts() } }
    ParkPage("迁移与兼容", onBack = onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ParkCard {
                Column(Modifier.padding(14.dp)) {
                    Text("书库数据库逐表核对", color = colors.onSurface, style = MiuixTheme.textStyles.title4)
                    Text(
                        "旧 LeePark Drift schema v10 与 Rust park-storage schema（PRAGMA user_version = 10）逐表核对一致：\n" +
                            "works / categories / work_categories / chapters / history / download_tasks / restore_checkpoints / " +
                            "subscriptions / subscription_checks / subscription_seen / subscription_events / subscription_event_targets / subscription_meta / " +
                            "tavern_drafts / tavern_resources / tavern_edits / tavern_sessions，以及 idx_works_favorite、idx_chapters_fetch 索引与酒馆触发器。\n" +
                            "当前书库：收藏 ${counts.first} · 历史 ${counts.second} · 下载 ${counts.third}。",
                        modifier = Modifier.padding(top = 6.dp),
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                }
            }
            ParkCard {
                Column(Modifier.padding(14.dp)) {
                    Text("站点标识映射", color = colors.onSurface, style = MiuixTheme.textStyles.title4)
                    Text(
                        "Leeasmr → hentaiasmr\nLeehaven → hentaihaven\neLee → ehentai\neLee_reverse → ehentai_reverse\nnLee → nhentai\n\n" +
                            "映射在原生核心打开书库前自动执行一次（marker：leepark_native_source_map_v1.done）：更新 works/chapters/history/download_tasks/work_categories/subscriptions/subscription_events 的 source 列；sources.json 与设置引用同步迁移；映射站点的旧脚本与 state 归档到 park/legacy_*（旧 state 以文件名为 AES-GCM 认证头，改名后不能解密，对应站点以官方内置脚本重新初始化）。\n" +
                            "上游独有的 shuishi（水市）随内置脚本提供，旧版没有它；其余 96 个站点标识保持不变。",
                        modifier = Modifier.padding(top = 6.dp),
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton("再次执行映射（幂等）", {
                            val changed = SourceAliases.forceMigrate(context)
                            message = if (changed) "发现并迁移了旧标识数据" else "没有需要迁移的旧标识"
                            onRefresh()
                        }, Modifier.height(42.dp), primary = false)
                    }
                    message?.let {
                        Text(it, modifier = Modifier.padding(top = 8.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
                    }
                }
            }
            ParkCard {
                Column(Modifier.padding(14.dp)) {
                    Text("备份与恢复", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Text(
                        "Rust 核心提供 create_backup / restore_backup 与桌面格式导入导出；原生首版的备份/恢复界面尚未接入，请使用旧版界面完成旧 Flutter 加密恢复与数据库恢复（两边读写同一文件）。",
                        modifier = Modifier.padding(top = 6.dp),
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton("打开旧版界面", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.height(42.dp), primary = false)
                        ParkButton("刷新统计", { onRefresh() }, Modifier.height(42.dp), primary = false)
                    }
                }
            }
        }
    }
}

@Composable
fun TavernScreen(db: ParkDb, prefs: ParkPrefs, onBack: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    var data by remember { mutableStateOf(emptyList<String>() to emptyList<String>()) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { data = db.tavernSummary() } }
    ParkPage("酒馆", onBack = onBack, actions = {
        ParkTextButton("旧版编辑器", { LeeparkLegacyBridge.openLegacy(context) })
    }) {
        LazyColumn(
            Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("notice") {
                ParkCard {
                    Text(
                        "酒馆表（tavern_resources / tavern_sessions / tavern_edits / tavern_drafts）由 Rust 核心与旧版共用。原生首版展示本地角色卡资源与会话摘要；完整角色编辑器、流式对话生成（SourceService.generateTavern）与导入请暂用旧版界面。",
                        modifier = Modifier.padding(14.dp),
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                }
            }
            if (data.first.isNotEmpty()) item("res-title") { ParkSectionTitle("角色卡资源（${data.first.size}）") }
            listItems(data.first) { row ->
                ParkCard { Text(row, modifier = Modifier.padding(14.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body2) }
            }
            if (data.second.isNotEmpty()) item("ses-title") { ParkSectionTitle("会话（${data.second.size}）") }
            listItems(data.second) { row ->
                ParkCard { Text(row, modifier = Modifier.padding(14.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body2) }
            }
            if (data.first.isEmpty() && data.second.isEmpty()) item("empty") { ParkEmpty("本地还没有酒馆资源或会话") }
        }
    }
}

/** 原生 WebView 网页页（内置网页/游戏/登录的统一容器）。 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebScreen(runtime: LeeParkRuntime, url: String, title: String, onBack: () -> Unit) {
    val context = LocalContext.current
    var address by remember(url) { mutableStateOf(url) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { webView?.stopLoading(); webView?.destroy() }
        }
    }
    ParkPage(title.ifBlank { "网页" }, onBack = onBack) {
        Column(Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                                val target = request?.url?.toString() ?: return false
                                if (target.startsWith("http://") || target.startsWith("https://")) {
                                    address = target
                                }
                                return false
                            }
                        }
                        webView = this
                        loadUrl(address)
                    }
                },
                update = { view ->
                    if (view.url != address && address.isNotBlank()) view.loadUrl(address)
                },
            )
        }
    }
}
