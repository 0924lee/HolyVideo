package com.holyvideo.app.ui.compose

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import com.holyvideo.app.ui.LibraryViewModel
import com.holyvideo.app.ui.animatorDurationScale
import com.holyvideo.app.ui.PikPakCollectViewModel
import com.holyvideo.app.ui.TelegramCollectViewModel
import com.holyvideo.app.ui.XCollectViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDropdownPopup
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.glassPopupAnchorRow
import top.yukonga.miuix.kmp.glass.glassPopupAnchorValue
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * The ways a catalog can be brought in. The first visit starts on X.
 * Choosing another way only changes which form is shown.
 */
enum class ImportMethod(val label: String, val menuLabel: String) {
    X("从 X 生成", "X"),
    Telegram("从 Telegram 生成", "Telegram"),
    PikPak("从PikPak生成", "PikPak"),
    File("导入文件", "文件"),
    ;

    companion object {
        val initial = X

        fun fromIndex(index: Int, current: ImportMethod = initial): ImportMethod {
            return entries.getOrElse(index) { current }
        }
    }
}

@Composable
fun ImportScreen(
    library: LibraryViewModel,
    x: XCollectViewModel,
    telegram: TelegramCollectViewModel,
    onBack: () -> Unit,
    onPickFile: () -> Unit,
    onExport: (String, String) -> Unit,
    onPlay: (String) -> Unit,
) {
    var method by remember { mutableStateOf(ImportMethod.initial) }
    val libraryState by library.ui.collectAsStateWithLifecycle()
    val pikpakOwner = LocalContext.current as ViewModelStoreOwner
    val pikpak = remember(pikpakOwner) { ViewModelProvider(pikpakOwner)[PikPakCollectViewModel::class.java] }
    LaunchedEffect(Unit) { ScreenLog.open("import") }
    ImportPage(
        method = method,
        onMethod = { next ->
            if (next != method) ScreenLog.action("import", "method")
            method = next
        },
        onBack = onBack,
        x = {
            XCollectScreen(
                model = x,
                onBack = onBack,
                onExport = onExport,
                onPlay = onPlay,
                embedded = true,
                active = method == ImportMethod.X,
            )
        },
        telegram = {
            TelegramCollectScreen(
                model = telegram,
                onBack = onBack,
                onPlay = onPlay,
                embedded = true,
                active = method == ImportMethod.Telegram,
            )
        },
        pikpak = {
            PikPakCollectScreen(
                model = pikpak,
                onPlay = onPlay,
                embedded = true,
                active = method == ImportMethod.PikPak,
            )
        },
        file = {
            FileImportForm(
                importing = libraryState.importing,
                message = libraryState.importMessage,
                dismissed = libraryState.importDismissed,
                enabled = !libraryState.importing,
                onPick = {
                    ScreenLog.action("import", "pick-file")
                    onPickFile()
                },
            )
        },
    )
}

@Composable
internal fun ImportPage(
    method: ImportMethod,
    onMethod: (ImportMethod) -> Unit,
    onBack: () -> Unit,
    onExpanded: (Boolean) -> Unit = {},
    x: @Composable () -> Unit,
    telegram: @Composable () -> Unit,
    pikpak: @Composable () -> Unit = {},
    file: @Composable () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val focus = LocalFocusManager.current
    val navigationOwner = rememberNavigationEventDispatcherOwner(parent = null)
    var menu by remember { mutableStateOf(false) }
    var anchorBounds by remember { mutableStateOf(Rect.Zero) }
    val methodAnchor = rememberGlassPopupAnchor()
    LaunchedEffect(method) { focus.clearFocus() }
    CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides navigationOwner) {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
        ) { _ ->
            HolyPage(
                title = "导入",
                pageGlass = true,
                glassHeader = true,
                navigationIcon = {
                    GlassIconButton(onClick = onBack) {
                        Icon(HolyIcons.Back, contentDescription = "返回", tint = colors.onSurface)
                    }
                },
                pageOverlay = {
                    GlassDropdownPopup(
                        show = menu,
                        onDismissRequest = {
                            menu = false
                            onExpanded(false)
                        },
                        anchorBounds = anchorBounds,
                        anchor = methodAnchor,
                        backdrop = LocalCatalogPageBackdrop.current,
                        sizing = GlassPopupSizing(minWidth = 112.dp),
                    ) {
                        ImportMethod.entries.forEach { entry ->
                            GlassPopupItem(
                                text = entry.menuLabel,
                                selected = entry == method,
                                onClick = {
                                    menu = false
                                    onExpanded(false)
                                    onMethod(entry)
                                },
                            )
                        }
                    }
                },
            ) {
                Column(Modifier.padding(top = 4.dp)) {
                    CatalogGlassCard {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .glassPopupAnchorRow(methodAnchor)
                                .onGloballyPositioned { anchorBounds = it.boundsInWindow() }
                                .clickable {
                                    menu = true
                                    onExpanded(true)
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                HolyIcons.Import,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                                tint = colors.onSurface,
                            )
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text("导入方式", color = colors.onSurface, style = styles.body1)
                                Text("从哪里加入目录", color = colors.onSurfaceVariantSummary, style = styles.body2)
                            }
                            Text(
                                method.menuLabel,
                                modifier = Modifier.glassPopupAnchorValue(methodAnchor),
                                color = colors.onSurfaceVariantSummary,
                                style = styles.body2,
                            )
                        }
                    }
                }
                Retained(method == ImportMethod.X, x)
                Retained(method == ImportMethod.Telegram, telegram)
                Retained(method == ImportMethod.PikPak, pikpak)
                Retained(method == ImportMethod.File, file)
            }
        }
    }
}

@Composable
internal fun FileImportForm(
    importing: Boolean,
    message: String,
    enabled: Boolean,
    dismissed: Int = 0,
    onPick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val context = LocalContext.current
    val motion = remember(context) { importMotionMs(animatorDurationScale(context)) }
    var successPulse by remember { mutableIntStateOf(0) }
    var failurePulse by remember { mutableIntStateOf(0) }
    var sawImport by remember { mutableStateOf(false) }
    var seenDismissed by remember { mutableIntStateOf(dismissed) }
    LaunchedEffect(importing, message) {
        if (importing) {
            sawImport = true
        } else if (sawImport) {
            sawImport = false
            if (FieldChecks.importFailed(message)) failurePulse += 1 else successPulse += 1
        }
    }
    LaunchedEffect(dismissed) {
        if (dismissed == seenDismissed) return@LaunchedEffect
        seenDismissed = dismissed
        if (!importing) failurePulse += 1
    }
    val stage = when {
        importing -> "import"
        message.isNotBlank() -> "message"
        else -> "idle"
    }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).animateContentSize(tween(motion))) {
        Text(
            "支持 Markdown、CSV、JSON。点按钮才打开文件选择。",
            color = colors.onSurfaceVariantSummary,
            style = styles.footnote1,
        )
        Column(Modifier.padding(top = 12.dp)) {
            GuideButton(
                label = "选择文件",
                successCopy = "已导入",
                failureCopy = message.lineSequence().firstOrNull()?.take(36)?.ifBlank { null } ?: "没有选择文件",
                successPulse = successPulse,
                failurePulse = failurePulse,
                enabled = enabled,
                primary = true,
                onClick = {
                    onPick()
                    true
                },
            )
        }
        ImportFade(target = stage, label = "file-progress") { shown ->
            if (shown == "import") {
                InfiniteProgressIndicator(
                    modifier = Modifier.padding(top = 16.dp).align(Alignment.CenterHorizontally),
                )
            }
            if (shown == "message" && message.isNotBlank()) {
                Text(
                    message,
                    modifier = Modifier.padding(top = 12.dp),
                    color = colors.onSurface,
                    style = styles.body2,
                )
            }
        }
    }
}

/**
 * Inactive forms stay composed so typed values survive a switch, but they take
 * no space and are not announced. Nothing here starts an import.
 */
@Composable
private fun Retained(visible: Boolean, content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .then(
                if (visible) {
                    Modifier
                } else {
                    Modifier.height(0.dp).clipToBounds().clearAndSetSemantics { }
                },
            ),
    ) {
        content()
    }
}
