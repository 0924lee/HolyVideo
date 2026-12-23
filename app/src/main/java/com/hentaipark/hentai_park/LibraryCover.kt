package com.hentaipark.hentai_park

import com.holyvideo.app.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import com.holyvideo.app.leepark.miuix3.MaterialTheme
import com.holyvideo.app.leepark.miuix3.Icon
import com.holyvideo.app.leepark.miuix3.Text
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import uniffi.park_ffi.LibraryWork
import uniffi.park_ffi.ProgressStore
import com.holyvideo.app.leepark.miuix3.CircularProgressIndicator
import com.holyvideo.app.leepark.miuix3.TextButton
import uniffi.park_ffi.ChapterKey

@Composable
internal fun LibraryCover(
    store: ProgressStore,
    row: LibraryWork,
    prefs: ReaderPreferences,
    modifier: Modifier,
    description: String? = null,
    subduedPlaceholder: Boolean = false,
    targetWidthPx: Int = 0,
    targetHeightPx: Int = 0,
) {
    val context = LocalContext.current
    val memory = LocalDecodedCovers.current
    val saving = prefs.dataSaver
    val source = row.source
    val id = row.workId
    var attempt by remember(source, id) { mutableIntStateOf(0) }
    var pending by remember(source, id, attempt) { mutableStateOf(false) }
    var failed by remember(source, id, attempt) { mutableStateOf(false) }
    var image by remember(source, id, row.downloaded, saving, attempt, targetWidthPx, targetHeightPx) {
        mutableStateOf<Pair<CoverLoad, Boolean>?>(null)
    }
    LaunchedEffect(store, source, id, row.downloaded, saving, attempt, targetWidthPx, targetHeightPx) {
        failed = false
        pending = false
        if (saving && source != "local") return@LaunchedEffect
        try {
            val work = withContext(Dispatchers.IO) { store.storedWork(source, id)?.let(::JSONObject) }
            val cover = work?.optString("cover").orEmpty()
            val blurred = work?.optBoolean("coverBlurred") == true
            if (source == "local" && row.downloaded && cover.startsWith("file:") && row.media == "comic") {
                val chapter = row.chapters.firstOrNull() ?: return@LaunchedEffect
                val bitmap = nativeRequest { request ->
                    store.chapterImages(ChapterKey(source,id,chapter.id),context.cacheDir.path).use { pages ->
                        pages.image(0,false,false,request).use { asset -> readBitmap(asset.path(),400_000L) }
                    }
                }
                if (bitmap != null) image = CoverLoad(bitmap, true) to blurred
                return@LaunchedEffect
            }
            if (saving || !cover.startsWith("https://")) return@LaunchedEffect
            // 每次先按当前站点授权；网络拉取与两路有界解码分别调度，保持租约安全释放。
            pending = true
            val loaded = coroutineScope {
                val request = uniffi.park_ffi.Request()
                val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
                    try { awaitCancellation() } finally { request.cancel() }
                }
                try {
                    withContext(Dispatchers.IO) {
                        val service = try { AndroidSources.get(context) }
                        catch (e: Exception) {
                            RuntimeJournal.sourceFailure(RuntimeJournal.Event.SourceHost, e)
                            throw e
                        }
                        service.sourceImages(source, store, request).use { loader ->
                            try {
                                loader.load(cover, request).use { asset ->
                                    val path = asset.path()
                                    fun decode() = readBitmapInfoForTarget(path, targetWidthPx, targetHeightPx)
                                        ?: run { asset.invalidate(); throw java.io.IOException() }
                                    withContext(coverDecodeDispatcher) {
                                        memory?.loadImage(
                                            key = CoverKey(source, "", cover),
                                            row = null,
                                            loader = loader,
                                            path = path,
                                            minWidthPx = targetWidthPx,
                                            minHeightPx = targetHeightPx,
                                            decode = ::decode,
                                        ) ?: decode().let { CoverLoad(it.bitmap, false, it.isFullQuality) }
                                    }
                                }
                            } catch (cancel: CancellationException) { throw cancel }
                            catch (_: Exception) { null }
                        }
                    }
                } finally {
                    withContext(NonCancellable) {
                        watcher.cancelAndJoin()
                        request.close()
                    }
                }
            }
            if (loaded == null) failed = true else image = loaded to blurred
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 未安装或已停用的源仍保留书库条目与详情入口。
        } finally {
            pending = false
        }
    }
    val shape = RoundedCornerShape(ParkRadii.small)
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
        .border(coverBorderStroke(MaterialTheme.colorScheme), shape),
        contentAlignment = Alignment.Center) {
        val loaded = image
        when {
            loaded != null -> LoadedCover(loaded.first.bitmap, description ?: row.title, prefs, loaded.second, loaded.first.reused)
            failed -> TextButton(onClick = { attempt++ }) { Text(prefs.tr("重试")) }
            pending -> {
                val show by produceState(false) { delay(150); value = true }
                if (show) CircularProgressIndicator(Modifier.size(24.dp))
                else CoverPlaceholder(row.media, description, Modifier.fillMaxSize(), subduedPlaceholder)
            }
            else -> CoverPlaceholder(row.media, description, Modifier.fillMaxSize(), subduedPlaceholder)
        }
    }
}

@Composable
internal fun CoverPlaceholder(kind: String, description: String?, modifier: Modifier, subdued: Boolean = false) {
    val icon = when (kind) {
        "novel", "comic", "manga" -> R.drawable.settings_read
        "video", "live" -> R.drawable.settings_video
        "voice", "audio", "asmr" -> R.drawable.audio_cover
        "game" -> R.drawable.game_cover
        else -> R.drawable.nav_discovery
    }
    Box(modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), description, Modifier.size(28.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (subdued) .4f else 1f))
    }
}

@Composable
internal fun SiteMark(key: String, site: JSONObject?, prefs: ReaderPreferences, size: Dp) {
    val name = if(key=="local") prefs.tr("本地") else site?.optString("name",key) ?: key
    val color = remember(site) { site?.optString("color")?.takeIf { it.matches(Regex("#[0-9a-fA-F]{6}")) }
        ?.let { Color(android.graphics.Color.parseColor(it)) } } ?: MaterialTheme.colorScheme.outline
    val clean = name.filter { it.isLetterOrDigit() }
    val caps = clean.filter { it in 'A'..'Z' }
    val mark = when {
        clean.firstOrNull()?.let { it in '\u4e00'..'\u9fff' } == true -> clean.take(1)
        caps.length>=2 -> caps.take(2)
        else -> clean.take(2).uppercase().ifEmpty { "?" }
    }
    Box(Modifier.size(size).semantics { contentDescription=name }.background(color,RoundedCornerShape(size*.28f)),
        contentAlignment=Alignment.Center) {
        val ink = if(color.luminance()>.4f) Color.Black else Color.White
        if(key=="local") Icon(painterResource(R.drawable.settings_read),null,Modifier.size(size*.65f),tint=ink)
        else Text(mark,style=MaterialTheme.typography.labelSmall.copy(fontSize=(size.value*.48f).sp,lineHeight=(size.value*.55f).sp),
            maxLines=1,color=ink,fontWeight=FontWeight.SemiBold)
    }
}
