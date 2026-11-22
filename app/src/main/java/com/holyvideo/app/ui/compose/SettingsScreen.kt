package com.holyvideo.app.ui.compose

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.catalog.ScaleMode
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun SettingsScreen(
    settings: PlayerSettings,
    muted: Boolean,
    onSettings: (PlayerSettings) -> Unit,
    onMuted: (Boolean) -> Unit,
    onClearCache: () -> Unit,
    onExportDebug: () -> Unit,
    onClose: () -> Unit,
) {
    var current by remember { mutableStateOf(settings.normalized()) }
    var soundOff by remember { mutableStateOf(muted) }
    val colors = MiuixTheme.colorScheme
    LaunchedEffect(Unit) { ScreenLog.open("settings") }
    fun push(next: PlayerSettings, step: String) {
        current = next.normalized()
        ScreenLog.action("settings", step)
        onSettings(current)
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("设置", modifier = Modifier.weight(1f), color = colors.onSurface)
            TextButton("关闭", onClick = onClose)
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            SmallTitle("播放")
            ChoiceLine("倍速", "立刻作用在正在播放的这条上") {
                PlayerSettings.SPEEDS.forEach { speed ->
                    Chip(PlayerSettings.speedLabel(speed), current.speed == speed) {
                        push(current.copy(speed = speed), "speed")
                    }
                }
            }
            SettingSwitch("循环当前", "关掉后，这一条播完就停住，再点画面从头播", current.loop) {
                push(current.copy(loop = it), "loop")
            }
            SettingSwitch("长按二倍速", "默认关闭。打开后按住画面临时 2×，松手恢复上面的倍速，不会抢走上下滑", current.longPressSpeed) {
                push(current.copy(longPressSpeed = it), "long-press-speed")
            }
            SettingSwitch("滑到新的一条就播放", "关掉后停在画面上，要点一下才播", current.autoplay) {
                push(current.copy(autoplay = it), "autoplay")
            }
            SettingSwitch("记住每条的进度", "再次滑回这条时从上次继续。默认关闭，所以现在仍是从头播", current.resumePosition) {
                push(current.copy(resumePosition = it), "resume")
            }
            SettingSwitch(
                "预取下一条",
                "缓存相邻一条的开头。X 要等当前这条开始播放。预热打开时，下一条交给下面的静音播放器；预热关掉时按所选清晰度的真实码率写入缓存，大约 2.5 秒，最多约 3MB，没有码率时仍约 768KB。上一条始终按码率写入，上限约 1MB。当前这条重新缓冲时会先停掉这次预取。Telegram 先把正在播的这条缓冲到大约 8MB，再给下一条大约 1MB，最多大约 8MB，不会整段下载",
                current.prefetch,
            ) { push(current.copy(prefetch = it), "prefetch") }
            SettingSwitch(
                "X 播放器预热",
                "默认打开。只给 X 的下一条准备一个播放器，大约 2.5 秒、最多约 3MB，不下载整段。滑到这条时如果还是它，就直接接着播，不再重新准备；只有正在看的这一条能出声。对不上就仍按原来的方式关掉再准备。关掉后不再使用这个播放器。Telegram 不用。预取关掉时这里也不会下载",
                current.xWarm,
            ) { push(current.copy(xWarm = it), "x-warm") }

            SmallTitle("声音")
            SettingSwitch("静音", "和画面右侧的声音按钮是同一个开关。音量仍用系统音量键", soundOff) {
                soundOff = it
                ScreenLog.action("settings", "mute")
                onMuted(it)
            }
            SettingSwitch("其他应用占用音频时停止", "打开时会停掉并释放播放器，这是现在的行为。关掉则只暂停", current.releaseOnAudioFocusLoss) {
                push(current.copy(releaseOnAudioFocusLoss = it), "audio-focus")
            }
            SettingSwitch("移动网络播放前提示", "默认直接播放。打开后，蜂窝网络会先询问", current.confirmMobileData) {
                push(current.copy(confirmMobileData = it), "mobile-confirm")
            }

            SmallTitle("画面")
            Note("自动是现在的规则：竖屏和正方形铺满，比画面更宽的片子在竖屏里完整显示，横屏界面始终完整。")
            ChoiceLine("比例", null) {
                listOf(
                    ScaleMode.AUTO to "自动",
                    ScaleMode.CONTAIN to "完整",
                    ScaleMode.COVER to "铺满",
                ).forEach { (mode, label) ->
                    Chip(label, current.scale == mode) { push(current.copy(scale = mode), "scale") }
                }
            }

            SmallTitle("界面")
            ChoiceLine("横屏自动隐藏", "竖屏仍然只靠右上角的隐藏 / 显示") {
                PlayerSettings.HIDE_OPTIONS_MS.forEach { ms ->
                    val label = if (ms <= 0L) "不隐藏" else "${ms / 1000} 秒"
                    Chip(label, current.landscapeHideMs == ms) {
                        push(current.copy(landscapeHideMs = ms), "landscape-hide")
                    }
                }
            }
            SettingSwitch("跟随传感器旋转", "默认关闭，仍用横屏 / 竖屏按钮。打开后手机怎么拿就怎么转", current.followSensor) {
                push(current.copy(followSensor = it), "sensor")
            }
            SettingSwitch("播放页保持屏幕常亮", "默认关闭，跟系统休眠。打开后停在这个页面时屏幕不灭", current.keepScreenOn) {
                push(current.copy(keepScreenOn = it), "keep-screen")
            }

            SmallTitle("清晰度")
            SettingSwitch(
                "记住清晰度",
                "只使用实际存在的档，默认最高。X 用目录里的地址，Telegram 用这条消息里的原文件和它提供的其它清晰度。关掉后，下次打开仍从最高开始",
                current.rememberQuality,
            ) { push(current.copy(rememberQuality = it), "quality") }

            SmallTitle("缓存")
            Note("缓存上限在下次启动应用时生效。正在播放的地址不会被改掉。")
            CacheLimit(
                mb = current.cacheLimitMb,
                onChange = { mb ->
                    current = current.copy(cacheLimitMb = mb).normalized()
                    onSettings(current)
                },
                onFinished = { ScreenLog.action("settings", "cache-limit") },
            )
            TextButton("清除播放缓存", onClick = {
                ScreenLog.action("settings", "clear-cache")
                onClearCache()
            })

            SmallTitle("调试")
            SettingSwitch(
                "调试日志",
                "默认关闭。打开后按上海时间记到本机文件，播放页底部显示阶段耗时。关掉应用后再打开还在。不记录登录、密钥、私聊或带参数的地址，也不会自动上传",
                current.debugLog,
            ) { push(current.copy(debugLog = it), "debug-log") }
            TextButton("导出调试日志", onClick = {
                ScreenLog.action("settings", "export-debug")
                onExportDebug()
            })
            Note("导出和导出播放列表一样，保存到你选的位置，成功后会告诉你路径。文件是去掉敏感内容的文本。关掉开关后不再写入新的明细，已经记下的仍可以导出。不会自动上传，也不会弹出系统分享。")
            Note("没有单独的音量条，也没有亮度或左右滑快进，避免和上下滑换片抢手势。解码器开关只对另一种内核有用，这里使用的是 Media3，所以不提供。")
        }
    }
}

@Composable
private fun SettingSwitch(title: String, summary: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    BasicComponent(
        title = title,
        summary = summary,
        endActions = { Switch(checked = checked, onCheckedChange = onChange) },
    )
}

@Composable
private fun ChoiceLine(title: String, summary: String?, chips: @Composable () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        Text(title, color = colors.onSurface)
        if (!summary.isNullOrBlank()) {
            Text(summary, modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp)) { chips() }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        Button(
            onClick = onClick,
            modifier = Modifier.padding(end = 8.dp),
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) { Text(label) }
    } else {
        TextButton(label, onClick = onClick, modifier = Modifier.padding(end = 8.dp))
    }
}

@Composable
private fun CacheLimit(mb: Int, onChange: (Int) -> Unit, onFinished: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val index = PlayerSettings.cacheStepIndex(mb).toFloat()
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("缓存上限", modifier = Modifier.weight(1f), color = colors.onSurface)
            Text(PlayerSettings.cacheLabel(mb), color = colors.primary)
        }
        Slider(
            value = index,
            onValueChange = { next -> onChange(PlayerSettings.cacheMbForStep(next.toInt())) },
            modifier = Modifier.fillMaxWidth(),
            valueRange = 0f..(PlayerSettings.CACHE_STEP_COUNT - 1).toFloat(),
            steps = (PlayerSettings.CACHE_STEP_COUNT - 2).coerceAtLeast(0),
            onValueChangeFinished = onFinished,
        )
        Note("从 128 MB 到 10 GB，每档 128 MB。")
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
}
