package com.holyvideo.app.leepark

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 全部作者播单总览（对应旧 `AuthorPlaylistsPage`）：
 * 读取 `park/author_playlists.json` 中所有已收集播单，显示“第 current 条 / 共 total 条 · 观看时长”，
 * 点击进入对应作者播单播放页；不修改旧版数据格式。
 */
@Composable
fun AuthorPlaylistsScreen(
    runtime: LeeParkRuntime,
    db: ParkDb,
    prefs: ParkPrefs,
    onBack: () -> Unit,
    onOpenWork: (ParkWork) -> Unit,
    onPush: (ParkScreen) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    var lists by remember { mutableStateOf<List<AuthorPlaylistData>>(emptyList()) }
    var blockSettings by remember { mutableStateOf(JSONObject()) }
    var positions by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    val visibleLists = remember(lists, blockSettings) {
        lists.mapNotNull { AuthorPlaylistVisibleLogic.visible(blockSettings, it) }
    }

    LaunchedEffect(reload) {
        loading = true
        val loaded = withContext(Dispatchers.IO) {
            val root = AuthorPlaylistStore.load(FileStore.authorFile(context))
            val all = AuthorPlaylistStore.all(root)
            val rules = ParkBlocklist.readSettings(context)
            val historyPositions = runCatching {
                db.history(300).mapNotNull { entry ->
                    entry.position?.let { "${entry.work.source}:${entry.work.id}" to it }
                }.toMap()
            }.getOrDefault(emptyMap())
            Triple(all, rules, historyPositions)
        }
        lists = loaded.first
        blockSettings = loaded.second
        positions = loaded.third
        loading = false
    }

    ParkPage("播放列表总览", onBack = onBack, actions = {
        ParkTextButton("刷新", { reload++ }, enabled = !loading)
    }) {
        when {
            loading && lists.isEmpty() -> ParkLoading("正在读取播放列表…")
            visibleLists.isEmpty() -> ParkEmpty(
                if (lists.isEmpty()) "还没有收集过作者播单。在作品详情或视频页点击「作者播单」自动收集。"
                else "已收集的播单均被当前屏蔽规则或屏蔽作者隐藏。"
            )
            else -> LazyColumn(
                Modifier.fillMaxSize().navigationBarsPadding(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(visibleLists, key = { it.key }) { list ->
                    val currentIndex = list.currentIndex.coerceIn(0, (list.items.lastIndex).coerceAtLeast(0))
                    val current = list.items.getOrNull(currentIndex)
                    val seconds = current?.let { positions["${it.source}:${it.id}"] ?: 0 } ?: 0
                    ParkCard(onClick = {
                        if (current != null) {
                            onPush(
                                ParkScreen.AuthorPlaylist(
                                    work = current,
                                    authorUrl = list.url.takeIf { it.isNotBlank() },
                                    author = list.author.takeIf { it.isNotBlank() },
                                ),
                            )
                        }
                    }) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            ParkCover(
                                current?.cover,
                                Modifier.padding(end = 12.dp).size(width = 54.dp, height = 72.dp),
                                list.author,
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    list.author.ifBlank { "作者" },
                                    color = colors.onSurface,
                                    style = MiuixTheme.textStyles.body1,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "第 ${currentIndex + 1} 条 / 共 ${list.items.size} 条 · ${formatPlaylistSeconds(seconds)}",
                                    modifier = Modifier.padding(top = 3.dp),
                                    color = colors.onSurfaceVariantSummary,
                                    style = MiuixTheme.textStyles.footnote1,
                                )
                                Text(
                                    (if (list.url.isNotBlank()) "作者页 ${list.url.take(48)}" else "来源 ${list.source}") +
                                        if (list.updatedAt > 0) " · 更新 ${formatTime(list.updatedAt)}" else "",
                                    modifier = Modifier.padding(top = 2.dp),
                                    color = colors.onSurfaceVariantSummary,
                                    style = MiuixTheme.textStyles.footnote2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            ParkIcon("chevron", colors.onSurfaceVariantSummary, Modifier.padding(8.dp).size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

internal fun formatPlaylistSeconds(seconds: Int): String {
    val total = seconds.coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
