package com.holyvideo.app.ui.compose

import android.graphics.drawable.BitmapDrawable
import android.view.ViewGroup
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import coil3.SingletonImageLoader
import coil3.asDrawable
import coil3.request.ImageRequest
import coil3.request.allowHardware
import com.holyvideo.app.catalog.PlayerChrome
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.cms.CmsPlayerViewModel
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun CmsPlayerScreen(
    model: CmsPlayerViewModel,
    onBack: () -> Unit,
    onRotate: () -> Unit,
) {
    val state by model.ui.collectAsStateWithLifecycle()
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    var drag by remember { mutableFloatStateOf(0f) }
    var linesOpen by remember { mutableStateOf(false) }
    var episodesOpen by remember { mutableStateOf(false) }
    LaunchedEffect(state.playing, state.ready) {
        while (true) {
            model.refreshClock()
            delay(400)
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(state.episodeIndex, state.episodeTitles.size) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { _, amount -> drag += amount },
                    onDragEnd = {
                        if (drag > 80.dp.toPx()) model.previousEpisode()
                        if (drag < -80.dp.toPx()) model.nextEpisode()
                        drag = 0f
                    },
                    onDragCancel = { drag = 0f },
                )
            }
            .pointerInput(state.speed) {
                detectTapGestures(
                    onPress = {
                        model.longPress(true)
                        tryAwaitRelease()
                        model.longPress(false)
                    },
                    onTap = {
                        if (PlayerChrome.videoTapTogglesPlayback(chromeVisible = true, landscape = false)) model.toggle()
                    },
                )
            },
    ) {
        AndroidView(
            factory = { context ->
                PlayerView(context).apply {
                    useController = false
                    player = model.playback.player
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = { view -> view.player = null },
        )
        if (state.showPoster && state.poster.isNotBlank() && state.error.isBlank()) {
            CmsStill(state.poster, Modifier.fillMaxSize())
        }
        Column(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("返回", modifier = Modifier.clickable(onClick = onBack).padding(8.dp), color = Color.White, style = styles.button)
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text(state.title, color = Color.White, style = styles.body1, maxLines = 1)
                    Text(state.episodeTitle, color = Color.White.copy(alpha = 0.8f), style = styles.footnote1, maxLines = 1)
                }
                Text("旋转", modifier = Modifier.clickable(onClick = onRotate).padding(8.dp), color = Color.White, style = styles.button)
            }
            if (state.cleartext) {
                Text("明文地址", color = colors.primary, style = styles.footnote1, modifier = Modifier.padding(start = 8.dp))
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.error.isNotBlank()) {
                Text(state.error, color = Color.White, style = styles.body2)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("重试", modifier = Modifier.clickable { model.retry() }.padding(8.dp), color = colors.primary, style = styles.button)
                    Text("换线路", modifier = Modifier.clickable { linesOpen = true }.padding(8.dp), color = colors.primary, style = styles.button)
                }
            }
            CmsSeek(state.positionMs, state.durationMs, model::seek)
            Text(cmsClock(state.positionMs, state.durationMs), color = Color.White, style = styles.footnote1)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("上一集", modifier = Modifier.clickable { model.previousEpisode() }.padding(8.dp), color = Color.White, style = styles.button)
                Text(if (state.playing) "暂停" else "播放", modifier = Modifier.clickable { model.toggle() }.padding(8.dp), color = Color.White, style = styles.button)
                Text("下一集", modifier = Modifier.clickable { model.nextEpisode() }.padding(8.dp), color = Color.White, style = styles.button)
                Text("线路", modifier = Modifier.clickable { linesOpen = true }.padding(8.dp), color = Color.White, style = styles.button)
                Text("分集", modifier = Modifier.clickable { episodesOpen = true }.padding(8.dp), color = Color.White, style = styles.button)
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PlayerSettings.SPEEDS.forEach { speed ->
                    val on = speed == state.speed
                    Surface(onClick = { model.setSpeed(speed) }, shape = RoundedCornerShape(16.dp), color = if (on) colors.primary else colors.surfaceContainer) {
                        Text(
                            if (speed == 1f) "1x" else "${speed}x",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            color = if (on) colors.onPrimary else colors.onSurface,
                            style = styles.button,
                        )
                    }
                }
            }
        }
        if (state.confirmMobile) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("当前是移动网络", color = Color.White, style = styles.body1)
                    Text("继续播放", modifier = Modifier.clickable { model.confirmMobile() }.padding(16.dp), color = colors.primary, style = styles.button)
                    Text("返回", modifier = Modifier.clickable(onClick = onBack).padding(8.dp), color = Color.White, style = styles.button)
                }
            }
        }
        if (linesOpen) {
            CmsChoiceOverlay("线路", state.lineNames, state.lineIndex, { linesOpen = false }) { index ->
                linesOpen = false
                model.selectLine(index)
            }
        }
        if (episodesOpen) {
            CmsChoiceOverlay("分集", state.episodeTitles, state.episodeIndex, { episodesOpen = false }) { index ->
                episodesOpen = false
                model.selectEpisode(index)
            }
        }
    }
}

@Composable
private fun CmsChoiceOverlay(
    title: String,
    labels: List<String>,
    selected: Int,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable(onClick = onDismiss)) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(MiuixTheme.colorScheme.surface)
                .clickable(enabled = false) {}
                .padding(16.dp),
        ) {
            ChoiceBlock(title, null, labels, selected, onSelect = onSelect)
        }
    }
}

@Composable
private fun CmsSeek(positionMs: Long, durationMs: Long, onSeek: (Float) -> Unit) {
    val fraction = if (durationMs <= 0L) 0f else positionMs.toFloat() / durationMs.toFloat()
    Box(
        Modifier
            .fillMaxWidth()
            .height(PlayerChrome.SEEK_BAR_DP.dp)
            .pointerInput(durationMs) {
                detectTapGestures { offset ->
                    onSeek(offset.x / size.width.toFloat())
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.35f)))
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(4.dp)
                .background(Color.White),
        )
    }
}

@Composable
internal fun CmsStill(url: String, modifier: Modifier) {
    val context = LocalContext.current
    var image by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) {
        val result = SingletonImageLoader.get(context).execute(
            ImageRequest.Builder(context).data(url).size(720).allowHardware(false).build(),
        )
        val bitmap = (result.image?.asDrawable(context.resources) as? BitmapDrawable)?.bitmap
        image = bitmap?.asImageBitmap()
    }
    val current = image
    if (current != null) Image(current, contentDescription = null, modifier = modifier)
}

private fun cmsClock(positionMs: Long, durationMs: Long): String {
    return "${cmsTime(positionMs)} / ${cmsTime(durationMs)}"
}

private fun cmsTime(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val minutes = total / 60L
    val seconds = total % 60L
    return "%d:%02d".format(minutes, seconds)
}
