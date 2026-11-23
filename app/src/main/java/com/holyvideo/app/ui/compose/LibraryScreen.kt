package com.holyvideo.app.ui.compose

import android.view.View
import android.widget.ImageView
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.load
import coil.request.ImageRequest
import com.holyvideo.app.catalog.CatalogCover
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.holyvideo.app.catalog.CatalogNames
import com.holyvideo.app.catalog.CatalogSource
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.data.SettingsStore
import com.holyvideo.app.ui.LibraryPrompt
import com.holyvideo.app.ui.LibraryViewModel
import com.holyvideo.app.xcollect.XCollectCopy
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.text.KeyboardOptions

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    model: LibraryViewModel,
    onBack: (() -> Unit)? = null,
    onImport: () -> Unit,
    onExportAll: () -> Unit,
    title: String = "资源",
    extraBottom: Dp = 0.dp,
) {
    val state by model.ui.collectAsStateWithLifecycle()
    var prompt by remember { mutableStateOf<LibraryDialog?>(null) }
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val busy = state.refreshing
    val locked = state.importing
    LaunchedEffect(Unit) { ScreenLog.open("library") }
    LaunchedEffect(Unit) {
        model.prompts.collect { incoming ->
            prompt = when (incoming) {
                is LibraryPrompt.Login -> LibraryDialog.Login(incoming.message)
                is LibraryPrompt.Configure -> LibraryDialog.Configure(incoming.id, incoming.title, incoming.message)
                is LibraryPrompt.Notice -> LibraryDialog.Notice(incoming.title, incoming.message)
            }
        }
    }
    HolyPage(
        title = title,
        onBack = onBack,
        extraBottom = extraBottom,
        footer = {
            FullButton("导入", enabled = !locked, primary = true, onClick = {
                ScreenLog.action("library", "import")
                onImport()
            })
        },
    ) {
        Text(
            "点「导入」，从 X、Telegram 或文件加入目录。Markdown、CSV 和 JSON 都在导入里。内置目录也可以点「移除」。",
            color = colors.onSurfaceVariantSummary,
            style = styles.footnote1,
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextAction("播放全部", enabled = !busy, emphasize = true, onClick = {
                ScreenLog.action("library", "play-all")
                model.play(SettingsStore.ALL)
            })
            TextAction(
                "导出全部",
                enabled = !locked && !busy && state.catalogs.isNotEmpty(),
                onClick = {
                    ScreenLog.action("library", "export-all")
                    if (state.catalogs.isEmpty()) {
                        Toast.makeText(context, "还没有可导出的目录", Toast.LENGTH_SHORT).show()
                    } else {
                        onExportAll()
                    }
                },
            )
            TextAction(
                "更新全部",
                enabled = !locked && !busy && state.catalogs.isNotEmpty(),
                onClick = {
                    ScreenLog.action("library", "refresh-all")
                    model.refreshAll()
                },
            )
        }
        if (state.refreshing || state.refreshStatus.isNotBlank()) {
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    state.refreshStatus,
                    modifier = Modifier.weight(1f),
                    color = colors.onSurface,
                    style = styles.body2,
                )
                if (state.refreshing) {
                    TextAction("取消", onClick = {
                        ScreenLog.action("library", "cancel-refresh")
                        model.cancelRefresh()
                    })
                }
            }
        }
        if (state.loading || state.importing) {
            InfiniteProgressIndicator(modifier = Modifier.padding(vertical = 16.dp).align(Alignment.CenterHorizontally))
        }
        if (!state.loading && state.catalogs.isEmpty()) {
            Text(
                "还没有目录",
                modifier = Modifier.padding(vertical = 32.dp),
                color = colors.onSurfaceVariantSummary,
                style = styles.body1,
            )
        }
        state.catalogs.forEach { item ->
            CatalogCard(
                item = item,
                busy = busy,
                onPlay = {
                    ScreenLog.action("library", "play")
                    model.play(item.id)
                },
                onUpdate = {
                    ScreenLog.action("library", "refresh-one")
                    model.refreshOne(item.id)
                },
                onRename = { prompt = LibraryDialog.Rename(item) },
                onDelete = { prompt = LibraryDialog.Delete(item) },
            )
        }
    }
    when (val shown = prompt) {
        is LibraryDialog.Login -> LoginDialog(shown.message, onDismiss = { prompt = null }) { paste, rememberLogin ->
            ScreenLog.action("library", "login-submit")
            model.submitLogin(paste, rememberLogin)
            prompt = null
        }
        is LibraryDialog.Configure -> SourceDialog(shown, onDismiss = { prompt = null }) { raw ->
            ScreenLog.action("library", "save-source")
            model.submitSource(shown.id, raw)
            prompt = null
        }
        is LibraryDialog.Notice -> PromptDialog(
            title = shown.title,
            message = shown.message,
            confirm = "知道了",
            dismiss = null,
            onConfirm = { prompt = null },
            onDismiss = { prompt = null },
        )
        is LibraryDialog.Rename -> RenameDialog(shown.catalog, onDismiss = { prompt = null }) { raw ->
            ScreenLog.action("library", "rename")
            model.rename(shown.catalog.id, raw)
            prompt = null
        }
        is LibraryDialog.Delete -> {
            val catalog = shown.catalog
            val message = if (catalog.sourceKind == "bundled") {
                "从这台手机移除「${catalog.displayTitle()}」。下次打开不会自动加回来。想再看，用原来的 JSON 重新导入。其它已导入的目录还在。"
            } else {
                "只从这台手机的 HolyVideo 里删掉这份目录，不会删除原帖。"
            }
            PromptDialog(
                title = "移除「${catalog.displayTitle()}」",
                message = message,
                confirm = "移除",
                destructive = true,
                onConfirm = {
                    ScreenLog.action("library", "delete")
                    model.delete(catalog.id)
                    prompt = null
                },
                onDismiss = { prompt = null },
            )
        }
        null -> Unit
    }
}

private sealed interface LibraryDialog {
    data class Login(val message: String) : LibraryDialog
    data class Configure(val id: String, val title: String, val message: String) : LibraryDialog
    data class Notice(val title: String, val message: String) : LibraryDialog
    data class Rename(val catalog: CatalogEntity) : LibraryDialog
    data class Delete(val catalog: CatalogEntity) : LibraryDialog
}

internal fun catalogCoverLane(cardWidth: Dp): Dp {
    if (cardWidth <= 0.dp) return 0.dp
    val wanted = minOf(cardWidth * 0.38f, 180.dp)
    val textFloor = minOf(168.dp, cardWidth * 0.58f)
    return wanted.coerceAtMost((cardWidth - textFloor).coerceAtLeast(0.dp))
}

internal fun catalogMark(platform: String): ImageVector = when (platform) {
    "x" -> HolyIcons.SourceX
    "telegram" -> HolyIcons.SourceTelegram
    else -> HolyIcons.Resources
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CatalogCard(
    item: CatalogEntity,
    busy: Boolean,
    onPlay: () -> Unit,
    onUpdate: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    preview: ImageBitmap? = null,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val remote = CatalogCover.httpUrl(item.coverUrl)
    var failed by remember(item.id, remote) { mutableStateOf(false) }
    val showPhoto = preview != null || (remote.isNotEmpty() && !failed)
    val kind = if (item.sourceKind == "bundled") "内置 · 可移除" else "导入"
    val missing = (item.clipCount - item.playableCount).coerceAtLeast(0)
    val detail = if (missing == 0) "$kind · ${item.clipCount} 条可播放" else "$kind · ${item.clipCount} 条 · $missing 条暂无直链"
    Column(Modifier.padding(top = 12.dp)) {
        GroupCard {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val lane = catalogCoverLane(maxWidth)
                Box(Modifier.matchParentSize()) {
                    CatalogCoverPane(
                        modifier = Modifier.align(Alignment.CenterEnd).width(lane).fillMaxHeight(),
                        platform = item.sourcePlatform,
                        showPhoto = showPhoto,
                        photo = if (!showPhoto) {
                            null
                        } else if (preview != null) {
                            {
                                Image(
                                    preview,
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop,
                                )
                            }
                        } else {
                            { CoverImage(remote) { failedUrl -> if (failedUrl == remote) failed = true } }
                        },
                    )
                }
                Column(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = lane, top = 12.dp)
                            .clickable(enabled = !busy, onClick = onPlay),
                    ) {
                        Text(
                            item.displayTitle(),
                            color = colors.onSurface,
                            style = styles.body1,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(detail, modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = styles.footnote1)
                        Text(
                            CatalogSource.label(item.sourcePlatform, item.sourceHandles()),
                            modifier = Modifier.padding(top = 2.dp),
                            color = colors.onSurfaceVariantSummary,
                            style = styles.footnote1,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            item.fileName,
                            modifier = Modifier.padding(top = 2.dp),
                            color = colors.onSurfaceVariantSummary,
                            style = styles.footnote2,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = lane, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TextAction("更新", enabled = !busy, onClick = onUpdate)
                        TextAction("改名", enabled = !busy, onClick = onRename)
                        TextAction("移除", enabled = !busy, destructive = true, onClick = onDelete)
                        TextAction("播放", enabled = !busy, emphasize = true, onClick = onPlay)
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogCoverPane(
    platform: String,
    showPhoto: Boolean,
    photo: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val card = GroupedSurface.card(MiuixTheme.colorScheme)
    Box(modifier.clearAndSetSemantics { }) {
        if (showPhoto && photo != null) {
            Box(Modifier.fillMaxSize()) { photo() }
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(36.dp)
                    .background(Brush.horizontalGradient(listOf(card, Color.Transparent))),
            )
        } else {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val mark = minOf(maxWidth, maxHeight, 104.dp) * 0.72f
                Icon(
                    catalogMark(platform),
                    contentDescription = null,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(mark)
                        .fadedMark(),
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun CoverImage(url: String, onFailed: (String) -> Unit) {
    val failed = rememberUpdatedState(onFailed)
    key(url) {
    AndroidView(
        factory = { context ->
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                isClickable = false
                isFocusable = false
            }
        },
        update = { view ->
            if (view.tag == url) return@AndroidView
            view.tag = url
            view.setImageDrawable(null)
            view.load(url) {
                crossfade(false)
                size(360)
                memoryCacheKey(url)
                diskCacheKey(url)
                listener(
                    onError = { _: ImageRequest, _ ->
                        view.post {
                            if (view.tag == url) failed.value(url)
                        }
                    },
                )
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
    }
}

private fun Modifier.fadedMark(): Modifier = this
    .graphicsLayer {
        alpha = 0.16f
        compositingStrategy = CompositingStrategy.Offscreen
    }
    .drawWithContent {
        drawContent()
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Black,
                0.55f to Color.Black,
                1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

@Composable
private fun RenameDialog(catalog: CatalogEntity, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember(catalog.id) { mutableStateOf(catalog.displayTitle()) }
    PromptDialog(
        title = "改名",
        message = "",
        confirm = "保存",
        onConfirm = { onSave(name) },
        onDismiss = onDismiss,
    ) {
        TextField(
            value = name,
            onValueChange = { name = it.take(CatalogNames.MAX) },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            label = "显示名称",
            singleLine = true,
        )
    }
}

@Composable
private fun LoginDialog(message: String, onDismiss: () -> Unit, onContinue: (String, Boolean) -> Unit) {
    var paste by remember { mutableStateOf("") }
    var rememberLogin by remember { mutableStateOf(true) }
    var help by remember { mutableStateOf(false) }
    PromptDialog(
        title = "X 登录",
        message = message,
        confirm = "继续",
        onConfirm = { onContinue(paste, rememberLogin) },
        onDismiss = onDismiss,
    ) {
        TextField(
            value = paste,
            onValueChange = { paste = it },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            label = XCollectCopy.cookieHint,
            visualTransformation = PasswordVisualTransformation(),
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(XCollectCopy.remember, modifier = Modifier.weight(1f), color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body1)
            Switch(checked = rememberLogin, onCheckedChange = { rememberLogin = it })
        }
        TextAction(XCollectCopy.helpButton, emphasize = true, onClick = { help = true })
    }
    if (help) {
        PromptDialog(
            title = XCollectCopy.helpTitle,
            message = XCollectCopy.help,
            confirm = "知道了",
            dismiss = null,
            onConfirm = { help = false },
            onDismiss = { help = false },
        )
    }
}

@Composable
private fun SourceDialog(prompt: LibraryDialog.Configure, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var handles by remember(prompt.id) { mutableStateOf("") }
    PromptDialog(
        title = "设置「${prompt.title}」的来源",
        message = prompt.message,
        confirm = "保存并更新",
        onConfirm = { onSave(handles) },
        onDismiss = onDismiss,
    ) {
        TextField(
            value = handles,
            onValueChange = { handles = it },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            label = "X 用户名，多个用空格",
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        )
    }
}
