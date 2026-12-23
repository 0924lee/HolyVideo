package com.holyvideo.app.ui.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.holyvideo.app.leepark.ParkLanguage
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.catalog.ScaleMode
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Promotions
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    settings: PlayerSettings,
    muted: Boolean,
    onSettings: (PlayerSettings) -> Unit,
    onMuted: (Boolean) -> Unit,
    onClearCache: () -> Unit,
    onExportDebug: () -> Unit,
    updateSummary: String = "",
    updateEnabled: Boolean = true,
    onCheckUpdate: () -> Unit = {},
    onClose: (() -> Unit)? = null,
    onOpenTheme: (() -> Unit)? = null,
    onOpenAbout: (() -> Unit)? = null,
    extraBottom: Dp = 0.dp,
    allowHttpSources: Boolean = false,
    onAllowHttpSources: ((Boolean) -> Unit)? = null,
    language: String = "",
    onLanguage: ((String) -> Unit)? = null,
) {
    var baseline by remember { mutableStateOf(settings.normalized()) }
    var current by remember { mutableStateOf(settings.normalized()) }
    var muteBase by remember { mutableStateOf(muted) }
    var soundOff by remember { mutableStateOf(muted) }
    var languageOpen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { ScreenLog.open("settings") }
    LaunchedEffect(settings) {
        val incoming = settings.normalized()
        val merged = if (current == baseline) {
            incoming
        } else {
            PlayerSettings.mergeEdit(baseline, current, incoming)
        }
        baseline = incoming
        current = merged
        if (merged != incoming) onSettings(merged)
    }
    LaunchedEffect(muted) {
        if (soundOff == muteBase) soundOff = muted
        muteBase = muted
    }
    fun push(next: PlayerSettings, step: String?) {
        current = next.normalized()
        if (step != null) ScreenLog.action("settings", step)
        onSettings(current)
    }
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    HolyPage(
        title = hostTr("设置"),
        reserveInsets = onClose == null,
        extraBottom = extraBottom,
        pageGlass = true,
        glassHeader = true,
        headerActions = {
            if (onClose != null) {
                Text(
                    hostTr("关闭"),
                    modifier = Modifier
                        .clickable(onClick = onClose)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    color = colors.primary,
                    style = styles.body1,
                )
            }
        },
    ) {
        if (onOpenTheme != null || onLanguage != null) {
            SectionLabel(hostTr("外观"))
            CatalogGlassCard {
                if (onOpenTheme != null) {
                    NavRow(
                        title = hostTr("主题设置"),
                        summary = hostTr("更多主题选项"),
                        icon = HolyIcons.Palette,
                        onClick = onOpenTheme,
                    )
                }
                if (onOpenTheme != null && onLanguage != null) Hairline()
                if (onLanguage != null) {
                    val summary = if (language.isBlank()) hostTr("跟随系统")
                    else ParkLanguage.displayName(language)
                    NavRow(
                        title = hostTr("界面语言"),
                        summary = summary,
                        icon = HolyIcons.Language,
                        onClick = { languageOpen = true },
                    )
                }
            }
        }
        SectionLabel(hostTr("播放"))
        CatalogGlassCard {
            SettingSliderRow(
                title = hostTr("倍速"),
                summary = hostTr("当前这条立即换速"),
                value = PlayerSettings.speedLabel(current.speed),
                icon = HolyIcons.Speed,
                index = PlayerSettings.SPEEDS.indexOf(PlayerSettings.coerceSpeed(current.speed)).coerceAtLeast(0),
                count = PlayerSettings.SPEEDS.size,
                ticks = true,
                onIndex = { index -> push(current.copy(speed = PlayerSettings.SPEEDS[index]), null) },
                onFinished = { ScreenLog.action("settings", "speed") },
            )
            Hairline()
            ToggleRow(hostTr("循环当前"), hostTr("优先本集；开着时不进下一集"), current.loop, icon = HolyIcons.Loop) {
                push(current.copy(loop = it), "loop")
            }
            Hairline()
            ToggleRow(hostTr("自动下一集"), hostTr("关循环时播完进下一集/下一条"), current.autoNext, icon = HolyIcons.SwipePlay) {
                push(current.copy(autoNext = it), "auto-next")
            }
            Hairline()
            ToggleRow(hostTr("长按二倍速"), hostTr("按住临时 2 倍，松手恢复"), current.longPressSpeed, icon = HolyIcons.Fast) {
                push(current.copy(longPressSpeed = it), "long-press-speed")
            }
            Hairline()
            ToggleRow(hostTr("滑到就播"), hostTr("关掉后要点一下"), current.autoplay, icon = HolyIcons.SwipePlay) {
                push(current.copy(autoplay = it), "autoplay")
            }
            Hairline()
            ToggleRow(hostTr("记住每条的进度"), hostTr("回来时从上次继续"), current.resumePosition, icon = HolyIcons.Bookmark) {
                push(current.copy(resumePosition = it), "resume")
            }
            Hairline()
            ToggleRow(hostTr("预取下一条"), hostTr("提前缓存下一条开头"), current.prefetch, icon = HolyIcons.Prefetch) {
                push(current.copy(prefetch = it), "prefetch")
            }
            Hairline()
            ToggleRow(hostTr("X 播放器预热"), hostTr("只预热 X 的下一条"), current.xWarm, icon = HolyIcons.Warm) {
                push(current.copy(xWarm = it), "x-warm")
            }
        }

        SectionLabel(hostTr("声音"))
        CatalogGlassCard {
            ToggleRow(hostTr("静音"), hostTr("关闭视频声音"), soundOff, icon = HolyIcons.Mute) {
                soundOff = it
                ScreenLog.action("settings", "mute")
                onMuted(it)
            }
            Hairline()
            ToggleRow(hostTr("其他应用占用时停止"), hostTr("关掉则只暂停"), current.releaseOnAudioFocusLoss, icon = HolyIcons.AudioFocus) {
                push(current.copy(releaseOnAudioFocusLoss = it), "audio-focus")
            }
            Hairline()
            ToggleRow(hostTr("移动网络播放前提示"), hostTr("蜂窝网络先问再播"), current.confirmMobileData, icon = HolyIcons.Cellular) {
                push(current.copy(confirmMobileData = it), "mobile-confirm")
            }
        }

        SectionLabel(hostTr("画面"))
        CatalogGlassCard {
            val scales = listOf(ScaleMode.AUTO, ScaleMode.CONTAIN, ScaleMode.COVER)
            val scaleLabels = listOf(hostTr("自动"), hostTr("完整"), hostTr("铺满"))
            SettingSliderRow(
                title = hostTr("比例"),
                summary = hostTr("自动：竖屏铺满，横屏完整"),
                value = scaleLabels[scales.indexOf(current.scale).coerceAtLeast(0)],
                icon = HolyIcons.Frame,
                index = scales.indexOf(current.scale).coerceAtLeast(0),
                count = scales.size,
                ticks = true,
                onIndex = { index -> push(current.copy(scale = scales[index]), null) },
                onFinished = { ScreenLog.action("settings", "scale") },
            )
        }

        SectionLabel(hostTr("界面"))
        CatalogGlassCard {
            ToggleRow(hostTr("资源预览图"), hostTr("关闭后只显示来源图标"), current.coverPreviews, icon = HolyIcons.Cover) {
                push(current.copy(coverPreviews = it), "cover-previews")
            }
            if (onAllowHttpSources != null) {
                Hairline()
                ToggleRow(
                    hostTr("允许导入 HTTP 源"),
                    hostTr("默认关闭。打开后预览会标出明文地址"),
                    allowHttpSources,
                    icon = HolyIcons.Import,
                ) { onAllowHttpSources(it) }
            }
            Hairline()
            val hides = PlayerSettings.HIDE_OPTIONS_MS
            val hideIndex = hides.indexOf(PlayerSettings.coerceHideMs(current.landscapeHideMs)).coerceAtLeast(0)
            SettingSliderRow(
                title = hostTr("横屏自动隐藏"),
                summary = hostTr("到时收起横屏界面"),
                value = PlayerSettings.hideLabel(hides[hideIndex]),
                icon = HolyIcons.Landscape,
                index = hideIndex,
                count = hides.size,
                ticks = true,
                onIndex = { index -> push(current.copy(landscapeHideMs = hides[index]), null) },
                onFinished = { ScreenLog.action("settings", "landscape-hide") },
            )
            Hairline()
            ToggleRow(hostTr("跟随传感器旋转"), hostTr("随手机方向转"), current.followSensor, icon = HolyIcons.Rotate) {
                push(current.copy(followSensor = it), "sensor")
            }
            Hairline()
            ToggleRow(hostTr("播放时屏幕常亮"), hostTr("播放页不熄屏"), current.keepScreenOn, icon = HolyIcons.Sun) {
                push(current.copy(keepScreenOn = it), "keep-screen")
            }
        }

        SectionLabel(hostTr("清晰度"))
        CatalogGlassCard {
            ToggleRow(hostTr("记住清晰度"), hostTr("下次沿用这次的选择"), current.rememberQuality, icon = HolyIcons.Sliders) {
                push(current.copy(rememberQuality = it), "quality")
            }
        }

        SectionLabel(hostTr("缓存"))
        CatalogGlassCard {
            CacheLimit(
                mb = current.cacheLimitMb,
                onChange = { mb -> push(current.copy(cacheLimitMb = mb), null) },
                onFinished = { ScreenLog.action("settings", "cache-limit") },
            )
            Hairline()
            ActionRow(hostTr("清除播放缓存"), icon = HolyIcons.Trash, onClick = {
                ScreenLog.action("settings", "clear-cache")
                onClearCache()
            })
        }

        SectionLabel(hostTr("调试"))
        CatalogGlassCard {
            ToggleRow(hostTr("调试日志"), hostTr("打开后记在本机并显示耗时"), current.debugLog, icon = HolyIcons.Log) {
                push(current.copy(debugLog = it), "debug-log")
            }
            Hairline()
            ActionRow(hostTr("导出调试日志"), icon = HolyIcons.Export, onClick = {
                ScreenLog.action("settings", "export-debug")
                onExportDebug()
            })
            Hairline()
            ActionRow(
                hostTr("检测更新"),
                onClick = onCheckUpdate,
                icon = remember { MiuixIcons.Symbol.Promotions.toImageVector() },
                summary = updateSummary,
                enabled = updateEnabled,
            )
            if (onOpenAbout != null) {
                Hairline()
                NavRow(
                    title = hostTr("关于"),
                    summary = "",
                    icon = HolyIcons.Info,
                    onClick = onOpenAbout,
                )
            }
        }
    }
    if (languageOpen && onLanguage != null) {
        LanguagePickerDialog(
            current = language,
            onSelect = { tag ->
                languageOpen = false
                onLanguage(tag)
            },
            onDismiss = { languageOpen = false },
        )
    }
}

@Composable
private fun LanguagePickerDialog(
    current: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.defaultColors()) {
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text(
                        hostTr("界面语言"),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                        color = colors.onSurface,
                        style = styles.title4,
                    )
                    for ((tag, _) in ParkLanguage.options) {
                        val label = if (tag.isEmpty()) hostTr("跟随系统") else ParkLanguage.displayName(tag)
                        Row(
                            Modifier.fillMaxWidth().clickable { onSelect(tag) }
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                label,
                                modifier = Modifier.weight(1f),
                                color = if (tag == current) colors.primary else colors.onSurface,
                                style = styles.body1,
                            )
                            if (tag == current) {
                                Text("✓", color = colors.primary, style = styles.body1)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Track and thumb draw at 0.9× [SliderDefaults.MinHeight]. The slider box stays
 * at [touchHeight] so the finger target does not shrink with the ink.
 */
internal object CacheSliderMetrics {
    val touchHeight = SliderDefaults.MinHeight
    val visualHeight = SliderDefaults.MinHeight * 0.9f
    const val VISUAL_SCALE = 0.9f

    val trackTopGap = 8.dp

    /** Nearest stop. A fraction of 0.5 of the way between two stops rounds away from zero. */
    fun indexForFraction(fraction: Float, count: Int): Int {
        if (count <= 1) return 0
        return (fraction.coerceIn(0f, 1f) * (count - 1)).roundToInt().coerceIn(0, count - 1)
    }

    fun fractionToMb(fraction: Float): Int = PlayerSettings.cacheMbForStep(indexForFraction(fraction, PlayerSettings.CACHE_STEP_COUNT))

    fun thumbFraction(x: Float, width: Float, thumbRadius: Float): Float {
        val available = (width - 2f * thumbRadius).coerceAtLeast(1f)
        return ((x - thumbRadius) / available).coerceIn(0f, 1f)
    }
}

@Composable
internal fun CacheLimit(
    mb: Int,
    onChange: (Int) -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    iconModifier: Modifier = Modifier,
    headerModifier: Modifier = Modifier,
) {
    SettingSliderRow(
        title = hostTr("缓存上限"),
        summary = hostTr("从 128 MB 到 10 GB，每档 128 MB。"),
        value = PlayerSettings.cacheLabel(mb),
        icon = HolyIcons.Layers,
        index = PlayerSettings.cacheStepIndex(mb),
        count = PlayerSettings.CACHE_STEP_COUNT,
        ticks = false,
        onIndex = { onChange(PlayerSettings.cacheMbForStep(it)) },
        onFinished = onFinished,
        headerModifier = headerModifier,
        iconModifier = iconModifier,
        trackModifier = modifier,
    )
}

/**
 * Icon, title, gray summary, and the current label on the right. The track
 * starts at the icon's left edge and ends at the card's inner right edge.
 * Discrete rows show the Miuix key points and snap with the library's 0.25
 * magnet plus a nearest-stop commit. The track ink stays at the thinner
 * cache height.
 */
@Composable
internal fun SettingSliderRow(
    title: String,
    summary: String,
    value: String,
    icon: ImageVector,
    index: Int,
    count: Int,
    ticks: Boolean,
    onIndex: (Int) -> Unit,
    onFinished: () -> Unit = {},
    summaryMaxLines: Int = 3,
    headerModifier: Modifier = Modifier,
    iconModifier: Modifier = Modifier,
    valueModifier: Modifier = Modifier,
    trackModifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val seek = rememberUpdatedState(onIndex)
    val finished = rememberUpdatedState(onFinished)
    val last = (count - 1).coerceAtLeast(0)
    val stops = if (ticks) List(count) { it.toFloat() } else emptyList()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(headerModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Icon(
                icon,
                contentDescription = null,
                modifier = iconModifier.padding(end = 12.dp).size(24.dp),
                tint = colors.onSurface,
            )
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    title,
                    color = colors.onSurface,
                    style = styles.body1,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (summary.isNotBlank()) {
                    Text(
                        summary,
                        modifier = Modifier.padding(top = 2.dp),
                        color = colors.onSurfaceVariantSummary,
                        style = styles.footnote1,
                        maxLines = summaryMaxLines,
                        softWrap = summaryMaxLines > 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                value,
                modifier = valueModifier.padding(top = 2.dp),
                color = colors.primary,
                style = styles.body2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Slider(
            value = index.coerceIn(0, last).toFloat(),
            onValueChange = { next -> seek.value(next.roundToInt().coerceIn(0, last)) },
            modifier = trackModifier
                .fillMaxWidth()
                .padding(top = CacheSliderMetrics.trackTopGap)
                .height(CacheSliderMetrics.touchHeight)
                .sliderTap(count) { stop ->
                    seek.value(stop)
                    finished.value()
                },
            valueRange = 0f..last.toFloat(),
            steps = if (ticks) 0 else (count - 2).coerceAtLeast(0),
            onValueChangeFinished = { finished.value() },
            height = CacheSliderMetrics.visualHeight,
            hapticEffect = if (ticks) SliderDefaults.SliderHapticEffect.Step else SliderDefaults.DefaultHapticEffect,
            showKeyPoints = ticks,
            keyPoints = stops,
            magnetThreshold = if (ticks) 0.25f else 0f,
        )
    }
}

private fun Modifier.sliderTap(count: Int, onStop: (Int) -> Unit): Modifier = pointerInput(count) {
    val slop = viewConfiguration.touchSlop
    val thumbRadius = CacheSliderMetrics.visualHeight.toPx() / 2f
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
        val start = down.position
        var moved = 0f
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Final)
            val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if (!change.pressed) {
                if (moved <= slop) {
                    val fraction = CacheSliderMetrics.thumbFraction(start.x, size.width.toFloat(), thumbRadius)
                    onStop(CacheSliderMetrics.indexForFraction(fraction, count))
                }
                return@awaitEachGesture
            }
            val delta = change.position - change.previousPosition
            moved += kotlin.math.abs(delta.x) + kotlin.math.abs(delta.y)
        }
    }
}
