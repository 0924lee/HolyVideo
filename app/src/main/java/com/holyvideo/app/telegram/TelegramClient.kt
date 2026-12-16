package com.holyvideo.app.telegram

import android.content.Context
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.player.PlaybackDebug
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * One TDLib client for this process. The database lives in no-backup storage.
 * Catalogs keep chat and message ids, not this session.
 */
class TelegramClient private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val store = TelegramCredentialStore(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val gate = Mutex()
    private val updates = Channel<TdApi.Object>(Channel.UNLIMITED)
    private val guideFlow = MutableStateFlow(initialGuide())
    private val phaseFlow = MutableStateFlow(guideFlow.value.phase)
    private val liveReady = MutableStateFlow(false)
    private var client: Client? = null
    private var pumping = false
    private val playbackLock = Any()
    private val window = LinkedHashMap<String, TelegramSlot>()
    private val tracked = HashMap<String, Int>()
    private val qualities = HashMap<String, List<TelegramQualityOption>>()
    private val openedChats = HashSet<Long>()
    private val previewLock = Any()
    private val previewWaiters = HashMap<String, MutableList<(String) -> Unit>>()
    private val coverWaiters = HashMap<String, MutableList<(String) -> Unit>>()
    private val qualityWaiters = HashMap<String, MutableList<(String) -> Unit>>()
    private val previewJobs = HashMap<String, Job>()
    private val thumbFiles = HashMap<String, Int>()
    private val stillGate = TelegramThumbPlan.Gate()
    private val thumbIndex = TelegramThumbIndex()
    private var thumbIndexLoading = false
    private var thumbIndexLoadingAccount = ""
    private var thumbRootMigrated = false
    private val stillGrace = LinkedHashMap<String, Long>()
    private val readQueue = Channel<String>(Channel.UNLIMITED)
    private val readWake = Channel<Unit>(Channel.CONFLATED)
    private val queuedReads = HashSet<String>()
    private val readAttempts = HashMap<String, Int>()
    private val stillAttempts = HashMap<String, Int>()
    private val metas = object : LinkedHashMap<String, ThumbMeta>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ThumbMeta>?): Boolean {
            return size > TelegramThumbPlan.META_CACHE
        }
    }
    private var gridVisible = emptySet<String>()
    private var gridNearby = emptySet<String>()
    private var pinnedPreviews = emptySet<String>()
    private var gridHolding = false
    @Volatile private var previewsEnabled = true
    @Volatile private var previewEpoch = 0
    @Volatile private var thumbAccount = ""
    private var balanceJob: Job? = null
    private var yielding = false
    private val playbackGate = TelegramPlaybackGate()
    private var currentFileId = 0
    private val streamCursor = HashMap<Int, Long>()
    /** Next item fetching its MP4 tail: file id to tail start. Guarded by playbackLock. */
    private val neighborTail = HashMap<Int, Long>()
    @Volatile private var neighborsArmed = false
    @Volatile private var playbackOpening = false
    @Volatile private var warmActive = false
    @Volatile private var warmUrgent = false
    private var sideLoadHold = 0L

    init {
        TelegramFiles.onGap = { fileId, position -> ensureStream(fileId, position) }
        scope.launch {
            for (wake in readWake) {
                if (wake == Unit) {
                    // Let all cells bound in the same frame enqueue before one
                    // batched GetMessages call.
                    delay(TelegramThumbPlan.READ_BATCH_MS)
                    drainReads()
                }
            }
        }
    }

    val phase: StateFlow<TelegramPhase> = phaseFlow
    val guide: StateFlow<TelegramLoginGuide> = guideFlow

    /** The newest tap. Older playback work must stop before it moves a download. */
    fun bumpPlayback(): Long = playbackGate.bump()

    /**
     * Thumbnails and neighbor messages wait while this tap opens its file.
     * The hold belongs to one tap: a cancelled tap finishing late cannot
     * release the hold of the tap after it.
     */
    fun holdSideLoads(generation: Long) {
        synchronized(playbackLock) {
            sideLoadHold = generation
            playbackOpening = true
        }
    }

    fun releaseSideLoads(generation: Long) {
        val released = synchronized(playbackLock) {
            if (sideLoadHold != generation) false
            else {
                val was = playbackOpening
                sideLoadHold = 0L
                playbackOpening = false
                was
            }
        }
        if (released) applyWindowPriorities(yielding)
    }

    /** A tap whose file already has its head needs no hold, and drops an older one. */
    fun releaseAllSideLoads() {
        val released = synchronized(playbackLock) {
            val was = playbackOpening
            sideLoadHold = 0L
            playbackOpening = false
            was
        }
        if (released) applyWindowPriorities(yielding)
    }

    /** Returns when the playing file has its 256KB head, a newer tap starts, or [waitMs] passes. */
    suspend fun awaitPlaybackHead(generation: Long, waitMs: Long = TelegramSideLoad.HEAD_HOLD_MS) {
        val deadline = SystemClock.elapsedRealtime() + waitMs
        while (playbackGate.isCurrent(generation) && SystemClock.elapsedRealtime() < deadline) {
            if (playbackHeadReady()) return
            val fileId = synchronized(playbackLock) { currentFileId }
            if (fileId > 0) {
                withContext(Dispatchers.IO) { TelegramFiles.awaitChange(fileId, 200) }
            } else {
                delay(100)
            }
        }
    }

    fun hasCredentials(): Boolean = store.hasApi()

    fun loggedIn(): Boolean = store.isReady() && phaseFlow.value == TelegramPhase.Ready

    /** Start TDLib early so the first Telegram list/playback tap does not pay auth wake-up. */
    fun prewarm() {
        if (!store.isReady()) return
        scope.launch { runCatching { start() } }
    }

    suspend fun start() {
        TelegramNative.requireLoaded()
        if (!store.hasApi()) {
            publish(TelegramAuthGuide.credentials())
            return
        }
        ensureClient()
        if (liveReady.value) return
        withTimeoutOrNull(20_000) { liveReady.first { it } }
    }

    suspend fun saveCredentials(apiId: Int, apiHash: String) {
        store.saveApi(apiId, apiHash)
        publish(TelegramAuthGuide.phone())
        start()
    }

    suspend fun submit(value: String) {
        val text = value.trim()
        if (text.isBlank()) throw TelegramException("这里还空着。")
        ensureClient()
        when (phaseFlow.value) {
            TelegramPhase.NeedPhone -> send(
                TdApi.SetAuthenticationPhoneNumber(
                    text,
                    TdApi.PhoneNumberAuthenticationSettings(
                    false,
                    false,
                    false,
                    false,
                    false,
                    null,
                    emptyArray(),
                ),
                ),
            )
            TelegramPhase.NeedCode -> send(TdApi.CheckAuthenticationCode(text))
            TelegramPhase.NeedEmail -> send(TdApi.SetAuthenticationEmailAddress(text))
            TelegramPhase.NeedEmailCode -> send(TdApi.CheckAuthenticationEmailCode(TdApi.EmailAddressAuthenticationCode(text)))
            TelegramPhase.NeedPassword -> when (guideFlow.value.field) {
                TelegramInput.RecoveryCode -> send(TdApi.CheckAuthenticationPasswordRecoveryCode(text))
                else -> send(TdApi.CheckAuthenticationPassword(text))
            }
            else -> throw TelegramException(guideFlow.value.body)
        }.let { result ->
            if (result is TdApi.Error) throw explain(result)
        }
    }

    suspend fun resend() {
        val phase = phaseFlow.value
        if (phase != TelegramPhase.NeedCode && phase != TelegramPhase.NeedEmailCode) {
            throw TelegramException("现在不能重发。")
        }
        if (guideFlow.value.resendLabel == null) throw TelegramException("Telegram 没有提供可重发的方式。")
        val result = send(TdApi.ResendAuthenticationCode(null))
        if (result is TdApi.Error) throw explain(result)
    }

    suspend fun sendPasswordRecovery() {
        if (phaseFlow.value != TelegramPhase.NeedPassword || guideFlow.value.field != TelegramInput.Password) {
            throw TelegramException("现在不能发送恢复邮件。")
        }
        val result = send(TdApi.RequestAuthenticationPasswordRecovery())
        if (result is TdApi.Error) throw explain(result)
    }

    suspend fun retryAuthorization() {
        ensureClient()
        val result = send(parameters())
        if (result is TdApi.Error) {
            publish(TelegramAuthGuide.parametersFailed(result.code, result.message.orEmpty()))
            throw explain(result)
        }
    }

    suspend fun logout() {
        val current = client
        if (current != null && phaseFlow.value == TelegramPhase.Ready) {
            runCatching { send(TdApi.LogOut()) }
            withTimeoutOrNull(15_000) {
                phaseFlow.first {
                    it == TelegramPhase.Closed || it == TelegramPhase.NeedPhone || it == TelegramPhase.NeedCredentials
                }
            }
        }
        client = null
        balanceJob?.cancel()
        yielding = false
        synchronized(playbackLock) {
            window.clear()
            tracked.clear()
            qualities.clear()
            openedChats.clear()
            currentFileId = 0
            streamCursor.clear()
            neighborsArmed = false
        }
        previewsEnabled = false
        previewEpoch += 1
        stillGate.clear()
        synchronized(previewLock) {
            previewWaiters.clear()
            coverWaiters.clear()
            previewJobs.values.forEach { it.cancel() }
            previewJobs.clear()
            thumbFiles.clear()
            metas.clear()
            queuedReads.clear()
            readAttempts.clear()
            stillAttempts.clear()
            gridVisible = emptySet()
            gridNearby = emptySet()
            pinnedPreviews = emptySet()
            gridHolding = false
            qualityWaiters.clear()
            stillGrace.clear()
            thumbIndex.clear()
            thumbIndexLoading = false
            thumbIndexLoadingAccount = ""
            thumbAccount = ""
        }
        TelegramFiles.clear()
        deleteFiles()
        store.clearSession()
        publish(if (store.hasApi()) TelegramAuthGuide.phone() else TelegramAuthGuide.credentials())
    }

    suspend fun forgetCredentials() {
        logout()
        store.clearApi()
        publish(TelegramAuthGuide.credentials())
    }

    suspend fun joinedChannels(): List<TelegramChatChoice> {
        awaitReady()
        send(TdApi.LoadChats(TdApi.ChatListMain(), 100)).let { result ->
            if (result is TdApi.Error && result.code != 404) throw explain(result)
        }
        val chats = send(TdApi.GetChats(TdApi.ChatListMain(), 100))
        if (chats is TdApi.Error) throw explain(chats)
        val ids = (chats as? TdApi.Chats)?.chatIds ?: longArrayOf()
        val choices = mutableListOf<TelegramChatChoice>()
        for (id in ids) {
            channelChoice(id)?.let { choices += it }
        }
        return choices
    }

    suspend fun collect(
        rawTarget: String,
        allowJoin: Boolean,
        onProgress: (String) -> Unit,
        shouldContinue: () -> Boolean,
    ): TelegramCollectResult {
        awaitReady()
        val target = TelegramLinks.parseTarget(rawTarget) ?: throw TelegramException("认不出这个频道。可以填 @用户名 或 t.me 链接。")
        if (target.needsExplicitJoin && !allowJoin) {
            return TelegramCollectResult("", rawTarget, false, 0, 0, "这是邀请链接。需要你确认加入后才会读取。没有改目录。")
        }
        onProgress("正在打开频道")
        val openedAt = SystemClock.elapsedRealtime()
        val opened = withTimeoutOrNull(TelegramImport.OPEN_TIMEOUT_MS) {
            openForImport(target, allowJoin)
        }
        if (opened == null) {
            PlaybackDebug.note(
                "tg-import",
                "step" to "timeout",
                "where" to "open",
                "ms" to (SystemClock.elapsedRealtime() - openedAt).toString(),
            )
            throw TelegramException(TelegramImport.openTimeout())
        }
        val chat = opened.first
        val username = opened.second
        PlaybackDebug.note(
            "tg-import",
            "step" to "open",
            "chat" to chat.id.toString(),
            "ms" to (SystemClock.elapsedRealtime() - openedAt).toString(),
        )
        val title = chat.title.orEmpty().ifBlank { TelegramLinks.accountLabel(username, "", chat.id) }
        val kept = mutableListOf<TelegramVideoMessage>()
        var blocked = 0
        val video = pullMessages(
            title = title,
            username = username,
            kept = kept,
            blocked = blocked,
            onProgress = onProgress,
            shouldContinue = shouldContinue,
            kind = "video",
        ) { from ->
            send(TdApi.SearchChatMessages(chat.id, null, "", null, from, 0, TelegramImport.PAGE_LIMIT, TdApi.SearchMessagesFilterVideo()))
        }
        blocked = video.blocked
        video.stopped?.let { return it }
        val fallback = shouldContinue() && TelegramImport.historyFallback(video.rawMessages)
        PlaybackDebug.note(
            "tg-import",
            "step" to "scan",
            "kind" to if (fallback) "history" else "video",
            "kept" to kept.size.toString(),
        )
        if (fallback) {
            val history = pullMessages(
                title = title,
                username = username,
                kept = kept,
                blocked = blocked,
                onProgress = onProgress,
                shouldContinue = shouldContinue,
                kind = "history",
            ) { from ->
                send(TdApi.GetChatHistory(chat.id, from, 0, TelegramImport.PAGE_LIMIT, false))
            }
            blocked = history.blocked
            history.stopped?.let { return it }
        }
        val complete = shouldContinue()
        val json = if (complete) TelegramCatalog.document(title, username, chat.id, kept) else ""
        if (complete) {
            val cover = TelegramCatalog.coverMediaKey(kept)
            if (cover.isNotEmpty()) requestPreview(cover) { }
        }
        PlaybackDebug.note(
            "tg-import",
            "step" to "done",
            "kept" to kept.size.toString(),
            "complete" to complete.toString(),
        )
        return TelegramCollectResult(
            json = json,
            title = title,
            complete = complete,
            kept = kept.size,
            blocked = blocked,
            message = TelegramCatalog.summarize(title, kept.size, blocked, complete),
        )
    }

    private class Pull(
        var blocked: Int,
        var rawMessages: Int,
        var stopped: TelegramCollectResult?,
    )

    private suspend fun pullMessages(
        title: String,
        username: String,
        kept: MutableList<TelegramVideoMessage>,
        blocked: Int,
        onProgress: (String) -> Unit,
        shouldContinue: () -> Boolean,
        kind: String,
        fetch: suspend (from: Long) -> TdApi.Object,
    ): Pull {
        val pull = Pull(blocked, 0, null)
        var from = 0L
        var spentFlood = 0
        var pageIndex = 0
        while (shouldContinue()) {
            onProgress(TelegramImport.reading(kept.size))
            val started = SystemClock.elapsedRealtime()
            val page = withTimeoutOrNull(TelegramImport.PAGE_TIMEOUT_MS) { fetch(from) }
            val elapsed = SystemClock.elapsedRealtime() - started
            if (elapsed >= 3_000L) {
                PlaybackDebug.note(
                    "tg-import",
                    "step" to "stall",
                    "where" to kind,
                    "kept" to kept.size.toString(),
                    "ms" to elapsed.toString(),
                )
            }
            if (page == null) {
                PlaybackDebug.note(
                    "tg-import",
                    "step" to "timeout",
                    "where" to kind,
                    "kept" to kept.size.toString(),
                    "ms" to elapsed.toString(),
                )
                pull.stopped = TelegramCollectResult("", title, false, kept.size, pull.blocked, TelegramImport.pageTimeout(kept.size))
                return pull
            }
            if (page is TdApi.Error) {
                val flood = TelegramFlood.seconds(page.code, page.message.orEmpty())
                if (flood != null && TelegramImport.allowFlood(flood, spentFlood)) {
                    spentFlood += flood
                    onProgress(TelegramImport.flood(flood))
                    PlaybackDebug.note(
                        "tg-import",
                        "step" to "flood",
                        "where" to kind,
                        "seconds" to flood.toString(),
                        "kept" to kept.size.toString(),
                    )
                    delay(flood * 1000L)
                    continue
                }
                PlaybackDebug.note(
                    "tg-import",
                    "step" to "error",
                    "where" to kind,
                    "code" to page.code.toString(),
                    "kept" to kept.size.toString(),
                    "ms" to elapsed.toString(),
                )
                val privateChat = page.message.orEmpty().contains("CHANNEL_PRIVATE")
                if (kind == "video" && pull.rawMessages == 0 && flood == null && !privateChat) return pull
                val message = page.message.orEmpty()
                val text = when {
                    flood != null -> TelegramImport.floodStop(kept.size)
                    message.contains("CHANNEL_PRIVATE") -> "需要你确认加入「$title」后才能读取。没有改目录。"
                    else -> explain(page).message ?: "没有读完。"
                }
                pull.stopped = TelegramCollectResult("", title, false, kept.size, pull.blocked, text)
                return pull
            }
            val messages = messagesOf(page)
            if (messages == null) {
                PlaybackDebug.note("tg-import", "step" to "error", "where" to kind, "code" to "shape")
                if (kind == "video" && pull.rawMessages == 0) return pull
                pull.stopped = TelegramCollectResult("", title, false, kept.size, pull.blocked, "没有读完。")
                return pull
            }
            pull.rawMessages += messages.size
            pageIndex++
            if (messages.isEmpty()) {
                PlaybackDebug.note(
                    "tg-import",
                    "step" to "page",
                    "where" to kind,
                    "page" to pageIndex.toString(),
                    "batch" to "0",
                    "kept" to kept.size.toString(),
                    "ms" to elapsed.toString(),
                )
                break
            }
            val videos = messages.mapNotNull { message -> videoOf(message, username) }
            val accepted = TelegramHistory.accept(kept, videos)
            kept.clear()
            kept += accepted.first
            pull.blocked += accepted.second
            onProgress(TelegramImport.counted(kept.size))
            val next = cursorOf(from, messages, page)
            PlaybackDebug.note(
                "tg-import",
                "step" to "page",
                "where" to kind,
                "page" to pageIndex.toString(),
                "batch" to messages.size.toString(),
                "kept" to kept.size.toString(),
                "ms" to elapsed.toString(),
            )
            if (next == null) break
            from = next
        }
        return pull
    }

    private fun messagesOf(page: TdApi.Object): List<TdApi.Message>? {
        return when (page) {
            is TdApi.FoundChatMessages -> page.messages?.filterNotNull().orEmpty()
            is TdApi.Messages -> page.messages?.filterNotNull().orEmpty()
            else -> null
        }
    }

    private fun cursorOf(from: Long, messages: List<TdApi.Message>, page: TdApi.Object): Long? {
        if (page is TdApi.FoundChatMessages) return TelegramImport.nextCursor(from, page.nextFromMessageId)
        val oldest = messages.minOfOrNull { it.id } ?: 0L
        return TelegramHistory.nextFrom(from, oldest, messages.size)
    }

    private suspend fun openForImport(target: TelegramTarget, allowJoin: Boolean): Pair<TdApi.Chat, String> {
        val chat = openChat(target, allowJoin)
        if (chat.hasProtectedContent) {
            throw TelegramException("这个频道开了内容保护。这里不下载，也不会绕过。")
        }
        val opened = send(TdApi.OpenChat(chat.id))
        if (opened is TdApi.Error) {
            PlaybackDebug.note("tg-import", "step" to "open-chat", "code" to opened.code.toString())
        } else {
            synchronized(playbackLock) { openedChats += chat.id }
        }
        return chat to channelUsername(chat)
    }

    /**
     * Current, next, and previous media keys for this swipe. Anything else is
     * cancelled. A key that is still a neighbor is demoted instead of deleted.
     * This does not write a catalog.
     */
    fun setPlaybackWindow(current: String?, next: String?, previous: String?, ahead: String? = null) {
        val drop = mutableListOf<Int>()
        synchronized(playbackLock) {
            window.clear()
            if (!current.isNullOrBlank()) window[current] = TelegramSlot.Current
            if (!next.isNullOrBlank() && next != current) window[next] = TelegramSlot.Next
            if (!previous.isNullOrBlank() && previous != current && previous != next) window[previous] = TelegramSlot.Previous
            if (!ahead.isNullOrBlank() && ahead != current && ahead != next && ahead != previous) {
                window[ahead] = TelegramSlot.Ahead
            }
            val keep = window.keys.toSet()
            val gone = tracked.keys.filter { it !in keep }
            gone.forEach { key -> tracked.remove(key)?.let { drop += it } }
            currentFileId = if (current.isNullOrBlank()) 0 else tracked[current] ?: 0
            neighborsArmed = false
            if (current.isNullOrBlank()) {
                warmActive = false
                warmUrgent = false
            }
        }
        yielding = false
        drop.forEach { cancelFile(it) }
        applyWindowPriorities(yielding = false)
    }

    /**
     * A swipe's file already has a readable prefix: hand its stream url to the
     * warm player and keep it going. Neighbor downloads and thumbnails are not
     * cancelled here; the following setPlaybackWindow diff only cancels keys
     * that truly left the window.
     */
    fun promoteIfReady(mediaKey: String, tier: QualityTier = QualityTier.HIGHEST): String? {
        val chosen = TelegramQualities.select(qualities(mediaKey), tier) ?: return null
        if (chosen.fileId <= 0) return null
        val snapshot = TelegramFiles.peek(chosen.fileId)
        if (!TelegramPlayback.canStart(snapshot)) return null
        val cursor = synchronized(playbackLock) {
            currentFileId = chosen.fileId
            warmActive = true
            streamCursor[chosen.fileId] ?: 0L
        }
        remember(mediaKey, chosen.fileId)
        requestDownloadAsync(
            chosen.fileId,
            TelegramPlayback.PRIORITY_CURRENT,
            0L,
            cursor,
        )
        scheduleBalance(mediaKey, chosen.fileId)
        applyWindowPriorities(yielding)
        return TelegramPlayback.streamUrl(chosen.fileId)
    }

    /**
     * Starts the chosen file and returns its session stream url once TDLib
     * has a local path. The player reads bytes as they arrive, including a
     * later jump to the file tail. Strict mode still waits until the file is complete.
     */
    fun qualities(mediaKey: String): List<TelegramQualityOption> {
        return synchronized(playbackLock) { qualities[mediaKey].orEmpty() }
    }

    /** Reads the message's real files. Does not download video and does not write a catalog. */
    suspend fun loadQualities(mediaKey: String): List<TelegramQualityOption> {
        qualities(mediaKey).takeIf { it.isNotEmpty() }?.let { return it }
        val found = fetchMessage(mediaKey)
        if (found.content is TdApi.MessagePaidMedia || !found.canBeSaved) return emptyList()
        val options = qualitiesOf(found)
        synchronized(playbackLock) { qualities[mediaKey] = options }
        if (options.isNotEmpty()) noteMediaFileLocked(mediaKey, options.first().fileId)
        notifyQualityWaiters(mediaKey)
        return options
    }

    /**
     * Resolves message metadata/qualities for [keys] in one thumbnail-reader
     * batch and calls [onReady] per key once it has been attempted. The key is
     * passed back, not a potentially stale list.
     */
    fun ensureQualities(keys: Collection<String>, onReady: (String) -> Unit) {
        val distinct = keys.filter { it.isNotBlank() }.distinct()
        if (distinct.isEmpty()) return
        val readyNow = ArrayList<String>()
        val missing = ArrayList<String>()
        for (key in distinct) {
            if (qualities(key).isNotEmpty()) {
                readyNow += key
                continue
            }
            if (TelegramRef.parseMediaKey(key) == null) {
                readyNow += key
                continue
            }
            val attempted = synchronized(previewLock) {
                if (key in metas) {
                    true
                } else {
                    qualityWaiters.getOrPut(key) { mutableListOf() }.add(onReady)
                    false
                }
            }
            if (attempted) readyNow += key else missing += key
        }
        readyNow.forEach { key -> onReady(key) }
        missing.forEach { key -> enqueueRead(key) }
        if (missing.isNotEmpty()) kickReader()
    }

    private fun notifyQualityWaiters(key: String) {
        val waiters = synchronized(previewLock) {
            qualityWaiters.remove(key)?.toList().orEmpty()
        }
        waiters.forEach { waiter -> waiter(key) }
    }

    /** The page selected during a drag: raise its queued download before IDLE promotes it. */
    fun prioritizeSelection(mediaKey: String, fileId: Int) {
        if (fileId <= 0) return
        val slot = synchronized(playbackLock) {
            val found = window[mediaKey] ?: return@synchronized null
            tracked[mediaKey] = fileId
            found
        } ?: return
        if (slot == TelegramSlot.Current) return
        val snapshot = TelegramFiles.peek(fileId)
        if (snapshot.complete) return
        val cursor = synchronized(playbackLock) { streamCursor[fileId] ?: 0L }
        requestDownloadAsync(
            fileId,
            TelegramPlayback.PRIORITY_CURRENT,
            TelegramPlayback.downloadLimit(slot, snapshot.expected),
            cursor,
        )
    }

    /** Remember the file id chosen for a window key so the warm player can map its url back. */
    fun noteMediaFile(mediaKey: String, fileId: Int) {
        if (fileId <= 0) return
        val becameCurrent = synchronized(playbackLock) {
            if (mediaKey !in window) return@synchronized false
            tracked[mediaKey] = fileId
            if (window[mediaKey] == TelegramSlot.Current) {
                currentFileId = fileId
                warmActive = true
                streamCursor.putIfAbsent(fileId, 0L)
                neighborsArmed = false
                true
            } else {
                false
            }
        }
        if (becameCurrent) {
            applyWindowPriorities(yielding)
            if (balanceJob?.isActive != true) scheduleBalance(mediaKey, fileId)
        }
    }

    private fun noteMediaFileLocked(mediaKey: String, fileId: Int) {
        if (fileId <= 0) return
        synchronized(playbackLock) {
            if (mediaKey in window) tracked[mediaKey] = fileId
        }
    }

    private fun mediaKeyForFile(fileId: Int): String? = synchronized(playbackLock) {
        window.entries.firstOrNull { tracked[it.key] == fileId || currentFileId == fileId && it.value == TelegramSlot.Current }?.key
            ?: tracked.entries.firstOrNull { it.value == fileId }?.key
    }

    /** Promote an already prepared Telegram stream url into the visible slot. */
    fun warmActivate(url: String) {
        val fileId = TelegramPlayback.fileIdOfStream(url) ?: return
        val key = synchronized(playbackLock) {
            val found = mediaKeyForFile(fileId)
                ?: window.entries.firstOrNull { it.value == TelegramSlot.Current }?.key
            currentFileId = fileId
            warmActive = true
            warmUrgent = false
            streamCursor.putIfAbsent(fileId, 0L)
            if (found != null && found in window) tracked[found] = fileId
            neighborsArmed = false
            found
        }
        if (key != null) scheduleBalance(key, fileId)
        applyWindowPriorities(yielding)
        refreshStillSlots()
    }

    fun warmWaiting(url: String) {
        val fileId = TelegramPlayback.fileIdOfStream(url) ?: return
        val changed = synchronized(playbackLock) {
            val found = mediaKeyForFile(fileId)
                ?: window.entries.firstOrNull { it.value == TelegramSlot.Current }?.key
            currentFileId = fileId
            warmActive = true
            val was = warmUrgent
            warmUrgent = true
            if (found != null && found in window) tracked[found] = fileId
            !was
        }
        if (changed) {
            applyWindowPriorities(yielding)
            refreshStillSlots()
        }
    }

    fun warmPlaying(url: String) {
        val fileId = TelegramPlayback.fileIdOfStream(url) ?: return
        val (key, changed) = synchronized(playbackLock) {
            val found = mediaKeyForFile(fileId)
                ?: window.entries.firstOrNull { it.value == TelegramSlot.Current }?.key
            currentFileId = fileId
            warmActive = true
            val was = warmUrgent
            warmUrgent = false
            if (found != null && found in window) tracked[found] = fileId
            found to was
        }
        if (key != null && balanceJob?.isActive != true) scheduleBalance(key, fileId)
        if (changed) {
            applyWindowPriorities(yielding)
            refreshStillSlots()
        }
    }

    fun warmPaused(url: String) {
        val fileId = TelegramPlayback.fileIdOfStream(url) ?: return
        synchronized(playbackLock) {
            warmActive = false
            warmUrgent = false
        }
        applyWindowPriorities(yielding)
        refreshStillSlots()
    }

    /** Player buffer feedback: when the current stream runs low, throttle neighbors and thumbnails. */
    fun reportWarmBuffer(url: String, positionMs: Long, bufferedMs: Long, durationMs: Long) {
        val ahead = (bufferedMs - positionMs).coerceAtLeast(0L)
        val low = ahead < WARM_LOW_BUFFER_MS
        val comfortable = ahead >= WARM_COMFORT_BUFFER_MS
        if (low) {
            val changed = synchronized(playbackLock) {
                val was = warmUrgent
                warmUrgent = true
                !was
            }
            if (changed) {
                applyWindowPriorities(yielding)
                refreshStillSlots()
            }
        } else if (comfortable) {
            val changed = synchronized(playbackLock) {
                val was = warmUrgent
                warmUrgent = false
                was
            }
            if (changed) {
                applyWindowPriorities(yielding)
                refreshStillSlots()
            }
        }
    }

    suspend fun playWhenReady(
        mediaKey: String,
        strict: Boolean,
        onProgress: (String) -> Unit,
        shouldContinue: () -> Boolean,
        generation: Long,
        tier: QualityTier = QualityTier.HIGHEST,
    ): String {
        awaitReady()
        TelegramTapTrace.mark("ready")
        if (!stillPlaying(generation, shouldContinue)) throw TelegramException("已取消。")
        var fileId = 0
        try {
            val opened = openMedia(mediaKey, tier)
            TelegramTapTrace.mark("message")
            fileId = opened.fileId
            if (!stillPlaying(generation, shouldContinue)) throw TelegramException("已取消。")
            synchronized(playbackLock) {
                currentFileId = opened.fileId
                warmActive = true
                streamCursor[opened.fileId] = 0L
            }
            remember(mediaKey, opened.fileId)
            val file = requestDownload(opened.fileId, TelegramPlayback.PRIORITY_CURRENT, 0L, 0L)
            TelegramTapTrace.mark("request")
            val snapshot = toSnapshot(file)
            TelegramFiles.update(snapshot)
            if (snapshot.complete || snapshot.prefix > 0L) TelegramTapTrace.mark("byte")
            if (!strict && snapshot.path.isNotBlank()) {
                scheduleBalance(mediaKey, opened.fileId)
                return TelegramPlayback.streamUrl(opened.fileId)
            }
            var lastPrefix = -1L
            var movedAt = SystemClock.elapsedRealtime()
            while (stillPlaying(generation, shouldContinue)) {
                val snapshot = TelegramFiles.peek(opened.fileId)
                val ready = if (strict) {
                    snapshot.complete || (snapshot.expected > 0L && TelegramFiles.localBytes(opened.fileId, 0L) >= snapshot.expected)
                } else {
                    snapshot.path.isNotBlank()
                }
                if (ready) {
                    scheduleBalance(mediaKey, opened.fileId)
                    return TelegramPlayback.streamUrl(opened.fileId)
                }
                onProgress(TelegramPlayback.bufferLabel(snapshot.prefix, snapshot.expected, strict))
                if (snapshot.prefix != lastPrefix || snapshot.complete) {
                    lastPrefix = snapshot.prefix
                    movedAt = SystemClock.elapsedRealtime()
                } else if (SystemClock.elapsedRealtime() - movedAt > STALL_MS) {
                    throw TelegramException("这一条缓冲停住了。没有改目录。")
                }
                withContext(Dispatchers.IO) { TelegramFiles.awaitChange(opened.fileId, 400) }
            }
            throw TelegramException("已取消。")
        } finally {
            if (fileId != 0 && slotOf(mediaKey) != TelegramSlot.Current) {
                releaseIfOutside(mediaKey, fileId)
            }
        }
    }

    private fun stillPlaying(generation: Long, shouldContinue: () -> Boolean): Boolean {
        return playbackGate.isCurrent(generation) && shouldContinue()
    }

    /**
     * Warms a neighbor head and tail. A cancelled or unwanted key does not
     * replace a catalog. [onResolved] receives the stream url after the file id
     * is known, so a warm player can be prepared even when the thumbnail
     * metadata path did not run first.
     */
    suspend fun preload(
        mediaKey: String,
        tier: QualityTier = QualityTier.HIGHEST,
        onResolved: ((String) -> Unit)? = null,
    ) {
        val initial = slotOf(mediaKey) ?: return
        if (initial == TelegramSlot.Current) return
        awaitReady()
        // While a current Telegram item is still opening, let it have a very
        // short head start. A non-Telegram current has no Telegram head gate.
        val hasCurrent = synchronized(playbackLock) { window.values.any { it == TelegramSlot.Current } }
        val headDeadline = SystemClock.elapsedRealtime() + PRELOAD_HEAD_WAIT_MS
        while (hasCurrent && !playbackHeadReady() && SystemClock.elapsedRealtime() < headDeadline) {
            if (slotOf(mediaKey) == null || slotOf(mediaKey) == TelegramSlot.Current) return
            delay(25)
        }
        val slot = slotOf(mediaKey) ?: return
        if (slot == TelegramSlot.Current) return
        val opened = openMedia(mediaKey, tier)
        val now = slotOf(mediaKey) ?: return
        if (now == TelegramSlot.Current) return
        remember(mediaKey, opened.fileId)
        onResolved?.invoke(TelegramPlayback.streamUrl(opened.fileId))
        val file = requestDownload(
            opened.fileId,
            neighborPriority(now),
            TelegramPlayback.downloadLimit(now, opened.expected),
        )
        TelegramFiles.update(toSnapshot(file))
        warmTail(mediaKey, opened.fileId, opened.expected, now)
    }

    /**
     * A neighbor never runs at the visible stream's priority while the current
     * item is opening or its buffer is low. Once that clears, the balance loop
     * raises the same DownloadFile cursor again through applyWindowPriorities.
     */
    private fun neighborPriority(slot: TelegramSlot): Int {
        val urgent = synchronized(playbackLock) { warmUrgent } || playbackOpening
        if (urgent) return TelegramPlayback.THROTTLED_NEIGHBOR_PRIORITY
        return TelegramPlayback.slotPriority(slot, yielding, false)
    }

    /**
     * For every kept neighbor (next, previous, directional ahead): once its
     * head is warm, if that head shows the MP4 index after the video body,
     * fetch the tail too, then go back to the head. Without it the first open
     * after the swipe moves TDLib's single cursor to the tail and waits.
     */
    private suspend fun warmTail(
        mediaKey: String,
        fileId: Int,
        expected: Long,
        slot: TelegramSlot,
    ) {
        if (expected <= 0L || slot == TelegramSlot.Current) return
        val deadline = SystemClock.elapsedRealtime() + TAIL_WARM_WAIT_MS
        val need = minOf(TelegramPlayback.NEIGHBOR_READY, expected)
        while (TelegramFiles.localBytes(fileId, 0L) < need) {
            if (slotOf(mediaKey) != slot || SystemClock.elapsedRealtime() > deadline) return
            if (TelegramFiles.peek(fileId).complete) return
            withContext(Dispatchers.IO) { TelegramFiles.awaitChange(fileId, 400) }
        }
        val snapshot = TelegramFiles.peek(fileId)
        if (snapshot.complete || snapshot.path.isBlank()) return
        val head = TelegramFiles.localBytes(fileId, 0L)
        val start = withContext(Dispatchers.IO) {
            TelegramMp4Layout.tailAfterMdat(TelegramMp4Layout.fileReader(snapshot.path), head, expected)
        } ?: return
        val from = TelegramStreamPlan.alignDown(start)
        val limit = TelegramMp4Layout.tailLimit(from, expected, TelegramFiles.localBytes(fileId, from)) ?: return
        if (slotOf(mediaKey) != slot) return
        synchronized(playbackLock) { neighborTail[fileId] = from }
        try {
            requestDownloadAsync(fileId, neighborPriority(slot), limit, from)
            while (TelegramFiles.localBytes(fileId, from) < limit) {
                if (slotOf(mediaKey) != slot || SystemClock.elapsedRealtime() > deadline) break
                withContext(Dispatchers.IO) { TelegramFiles.awaitChange(fileId, 400) }
            }
        } finally {
            synchronized(playbackLock) { neighborTail.remove(fileId) }
            val now = slotOf(mediaKey)
            if (now != null && now != TelegramSlot.Current) {
                requestDownloadAsync(
                    fileId,
                    neighborPriority(now),
                    TelegramPlayback.downloadLimit(now, expected),
                    0L,
                )
            }
        }
    }

    private suspend fun openChat(target: TelegramTarget, allowJoin: Boolean): TdApi.Chat {
        if (target.invite.isNotBlank()) {
            if (!allowJoin) throw TelegramException("需要你确认加入后才能读取。", needsJoin = true)
            val joined = send(TdApi.JoinChatByInviteLink("https://t.me/+${target.invite}"))
            if (joined is TdApi.Error) throw explain(joined)
            val chatId = (joined as? TdApi.ChatJoinResultSuccess)?.chatId
                ?: throw TelegramException("加入申请还没有通过，所以没有读取。")
            val loaded = send(TdApi.GetChat(chatId))
            if (loaded is TdApi.Error) throw explain(loaded)
            return loaded as TdApi.Chat
        }
        val chat = if (target.chatId != 0L) {
            val loaded = send(TdApi.GetChat(target.chatId))
            if (loaded is TdApi.Error) throw explain(loaded)
            loaded as TdApi.Chat
        } else {
            val found = send(TdApi.SearchPublicChat(target.username))
            if (found is TdApi.Error) throw explain(found)
            found as TdApi.Chat
        }
        val type = chat.type
        if (type !is TdApi.ChatTypeSupergroup || !type.isChannel) {
            throw TelegramException("这不是一个频道。")
        }
        return chat
    }

    private suspend fun channelChoice(chatId: Long): TelegramChatChoice? {
        val loaded = send(TdApi.GetChat(chatId))
        val chat = loaded as? TdApi.Chat ?: return null
        val type = chat.type as? TdApi.ChatTypeSupergroup ?: return null
        if (!type.isChannel) return null
        val username = channelUsername(chat)
        return TelegramChatChoice(chat.id, chat.title.orEmpty().ifBlank { username }, username)
    }

    private suspend fun channelUsername(chat: TdApi.Chat): String {
        val type = chat.type as? TdApi.ChatTypeSupergroup ?: return ""
        val loaded = send(TdApi.GetSupergroup(type.supergroupId))
        val group = loaded as? TdApi.Supergroup ?: return ""
        return group.usernames?.activeUsernames?.firstOrNull().orEmpty()
    }

    private fun videoOf(message: TdApi.Message, username: String): TelegramVideoMessage? {
        if (message.sendingState != null || message.schedulingState != null) return null
        val video = message.content as? TdApi.MessageVideo
        val document = message.content as? TdApi.MessageDocument
        val mime = video?.video?.mimeType ?: document?.document?.mimeType.orEmpty()
        val videoFile = video != null || mime.startsWith("video/")
        val paid = message.content is TdApi.MessagePaidMedia || (videoFile && !message.canBeSaved)
        if (!videoFile) {
            if (paid) {
                return TelegramVideoMessage(
                    chatId = message.chatId,
                    messageId = message.id,
                    dateUnix = message.date.toLong(),
                    caption = "",
                    width = 0,
                    height = 0,
                    durationSec = 0,
                    mime = "",
                    albumId = message.mediaAlbumId,
                    protectedContent = true,
                    username = username,
                )
            }
            return null
        }
        val width = video?.video?.width ?: 0
        val height = video?.video?.height ?: 0
        val duration = video?.video?.duration ?: 0
        val caption = video?.caption?.text ?: document?.caption?.text ?: ""
        if (message.canBeSaved && message.content !is TdApi.MessagePaidMedia) stashMini(message)
        return TelegramVideoMessage(
            chatId = message.chatId,
            messageId = message.id,
            dateUnix = message.date.toLong(),
            caption = caption,
            width = width,
            height = height,
            durationSec = duration,
            mime = mime,
            albumId = message.mediaAlbumId,
            protectedContent = paid,
            username = username,
        )
    }

    private suspend fun openMedia(mediaKey: String, tier: QualityTier): OpenedMedia {
        val chosenKnown = TelegramQualities.select(qualities(mediaKey), tier)
        if (chosenKnown != null && chosenKnown.fileId > 0) {
            val knownSize = TelegramFiles.peek(chosenKnown.fileId).expected
            return OpenedMedia(chosenKnown.fileId, chosenKnown.expected.coerceAtLeast(knownSize))
        }
        val found = fetchMessage(mediaKey)
        if (found.content is TdApi.MessagePaidMedia || !found.canBeSaved) {
            throw TelegramException("这条开了内容保护或是付费内容。这里不会绕过。")
        }
        val options = qualitiesOf(found)
        val chosenNow = TelegramQualities.select(options, tier)
        if (options.isNotEmpty() && chosenNow != null) {
            synchronized(playbackLock) {
                qualities[mediaKey] = options
                noteMediaFileLocked(mediaKey, chosenNow.fileId)
            }
        }
        notifyQualityWaiters(mediaKey)
        val chosen = TelegramQualities.select(options, tier)
            ?: throw TelegramException("这条没有可播放的视频文件。")
        val remote = fileById(found, chosen.fileId) ?: throw TelegramException("这条没有可播放的视频文件。")
        TelegramFiles.update(toSnapshot(remote))
        return OpenedMedia(remote.id, chosen.expected)
    }

    private suspend fun fetchMessage(mediaKey: String): TdApi.Message {
        val (chatId, messageId) = TelegramRef.parseMediaKey(mediaKey)
            ?: throw TelegramException("这条没有频道和消息编号，没法播放。")
        awaitReady()
        ensureChat(chatId)
        var message = send(TdApi.GetMessage(chatId, messageId))
        if (message is TdApi.Error && TelegramRead.sessionNotReady(message.code, message.message.orEmpty())) {
            awaitReady()
            message = send(TdApi.GetMessage(chatId, messageId))
        }
        if (message is TdApi.Error && TelegramRead.missingMessage(message.code, message.message.orEmpty())) {
            reopenChat(chatId)
            message = send(TdApi.GetMessage(chatId, messageId))
        }
        if (message is TdApi.Error) {
            val text = message.message.orEmpty()
            if (TelegramRead.missingMessage(message.code, text) || text.contains("CHANNEL_PRIVATE")) {
                throw TelegramException(TelegramRead.UNREADABLE)
            }
            throw explain(message)
        }
        return message as? TdApi.Message ?: throw TelegramException("这条没有视频。")
    }

    private suspend fun ensureChat(chatId: Long) {
        if (synchronized(playbackLock) { chatId in openedChats }) return
        val result = send(TdApi.OpenChat(chatId))
        if (result !is TdApi.Error) synchronized(playbackLock) { openedChats += chatId }
    }

    private suspend fun reopenChat(chatId: Long) {
        synchronized(playbackLock) { openedChats.remove(chatId) }
        ensureChat(chatId)
    }

    private fun qualitiesOf(message: TdApi.Message): List<TelegramQualityOption> {
        val content = message.content
        val video = (content as? TdApi.MessageVideo)?.video
        val document = (content as? TdApi.MessageDocument)?.document
        val inputs = mutableListOf<TelegramQualityInput>()
        val original = video?.video ?: document?.document?.takeIf {
            document.mimeType.orEmpty().startsWith("video/")
        }
        if (original != null && original.id > 0) {
            inputs += TelegramQualityInput(
                fileId = original.id,
                width = video?.width ?: 0,
                height = video?.height ?: 0,
                original = true,
                expected = fileExpected(original),
            )
        }
        val alternatives = (content as? TdApi.MessageVideo)?.alternativeVideos.orEmpty()
        for (alternative in alternatives) {
            val file = alternative?.video ?: continue
            if (file.id <= 0) continue
            inputs += TelegramQualityInput(
                fileId = file.id,
                width = alternative.width,
                height = alternative.height,
                original = false,
                expected = fileExpected(file),
            )
        }
        return TelegramQualities.build(inputs)
    }

    private fun fileById(message: TdApi.Message, fileId: Int): TdApi.File? {
        val content = message.content
        val video = content as? TdApi.MessageVideo
        if (video?.video?.video?.id == fileId) return video.video.video
        video?.alternativeVideos?.forEach { alternative ->
            if (alternative?.video?.id == fileId) return alternative.video
        }
        val document = (content as? TdApi.MessageDocument)?.document?.document
        if (document?.id == fileId) return document
        return null
    }

    private fun fileExpected(file: TdApi.File): Long = when {
        file.size > 0L -> file.size
        file.expectedSize > 0L -> file.expectedSize
        else -> 0L
    }

    private fun remoteFile(message: TdApi.Message): TdApi.File? = when (val content = message.content) {
        is TdApi.MessageVideo -> content.video?.video
        is TdApi.MessageDocument -> content.document?.document?.takeIf {
            content.document?.mimeType.orEmpty().startsWith("video/")
        }
        else -> null
    }

    private fun slotOf(mediaKey: String): TelegramSlot? = synchronized(playbackLock) { window[mediaKey] }

    private fun remember(mediaKey: String, fileId: Int) {
        synchronized(playbackLock) {
            if (mediaKey in window) tracked[mediaKey] = fileId
        }
    }

    private fun releaseIfOutside(mediaKey: String, fileId: Int) {
        val slot = synchronized(playbackLock) {
            val current = window[mediaKey]
            if (current == null && tracked[mediaKey] == fileId) tracked.remove(mediaKey)
            current
        }
        when (slot) {
            TelegramSlot.Current -> Unit
            TelegramSlot.Next, TelegramSlot.Previous, TelegramSlot.Ahead -> {
                val expected = TelegramFiles.peek(fileId).expected
                requestDownloadAsync(
                    fileId,
                    TelegramPlayback.priority(slot, yielding),
                    TelegramPlayback.downloadLimit(slot, expected),
                )
            }
            null -> cancelFile(fileId)
        }
    }

    private suspend fun requestDownload(fileId: Int, priority: Int, limit: Long, offset: Long = 0L): TdApi.File {
        val result = send(TdApi.DownloadFile(fileId, priority, offset.coerceAtLeast(0L), limit, false))
        if (result is TdApi.Error) throw explain(result)
        return result as? TdApi.File ?: throw TelegramException("没有拿到视频文件。")
    }

    private fun requestDownloadAsync(fileId: Int, priority: Int, limit: Long, offset: Long = 0L) {
        val current = client ?: return
        current.send(TdApi.DownloadFile(fileId, priority, offset.coerceAtLeast(0L), limit, false), { result ->
            if (result is TdApi.File) TelegramFiles.update(toSnapshot(result))
        }, { _ -> })
    }

    private fun playbackHeadReady(): Boolean {
        val key = synchronized(playbackLock) {
            window.entries.firstOrNull { it.value == TelegramSlot.Current }?.key
        } ?: return false
        val fileId = synchronized(playbackLock) { tracked[key] } ?: return false
        val snapshot = TelegramFiles.peek(fileId)
        if (snapshot.complete) return true
        return TelegramFiles.localBytes(fileId, 0L) >= TelegramPlayback.startPrefix(snapshot.expected)
    }

    private fun ensureStream(fileId: Int, position: Long) {
        val slot = synchronized(playbackLock) {
            if (currentFileId == fileId) {
                TelegramSlot.Current
            } else {
                window.entries.firstOrNull { tracked[it.key] == fileId }?.value
            }
        } ?: return
        val snapshot = TelegramFiles.peek(fileId)
        if (snapshot.complete) return
        val cursor = synchronized(playbackLock) { streamCursor[fileId] ?: 0L }
        val have = TelegramFiles.localBytes(fileId, cursor)
        val next = TelegramStreamPlan.retarget(position, snapshot.expected, cursor, have) ?: return
        val changed = synchronized(playbackLock) {
            if (streamCursor[fileId] == next) {
                false
            } else {
                streamCursor[fileId] = next
                true
            }
        }
        if (!changed) return
        val limit = if (slot == TelegramSlot.Current) 0L else TelegramPlayback.downloadLimit(slot, snapshot.expected)
        val priority = when {
            slot == TelegramSlot.Current -> TelegramPlayback.PRIORITY_CURRENT
            synchronized(playbackLock) { warmUrgent } -> TelegramPlayback.THROTTLED_NEIGHBOR_PRIORITY
            else -> TelegramPlayback.priority(slot, yielding)
        }
        requestDownloadAsync(fileId, priority, limit, next)
    }

    private fun scheduleBalance(mediaKey: String, fileId: Int) {
        balanceJob?.cancel()
        balanceJob = scope.launch {
            while (true) {
                if (slotOf(mediaKey) != TelegramSlot.Current) return@launch
                val snapshot = TelegramFiles.peek(fileId)
                if (snapshot.complete) {
                    if (yielding) {
                        yielding = false
                        applyWindowPriorities(yielding = false)
                    }
                    return@launch
                }
                val nextReady = neighborReady(TelegramSlot.Next)
                val wantYield = TelegramPlayback.shouldYield(snapshot.prefix, snapshot.expected, nextReady) &&
                    !synchronized(playbackLock) { warmUrgent }
                val armNeighbors = playbackHeadReady() && !neighborsArmed
                if (armNeighbors) neighborsArmed = true
                if (wantYield != yielding || armNeighbors) {
                    yielding = wantYield
                    applyWindowPriorities(wantYield)
                }
                delay(350)
            }
        }
    }

    private fun neighborReady(slot: TelegramSlot): Boolean {
        val key = synchronized(playbackLock) { window.entries.firstOrNull { it.value == slot }?.key } ?: return true
        val fileId = synchronized(playbackLock) { tracked[key] } ?: return false
        val snapshot = TelegramFiles.peek(fileId)
        return TelegramPlayback.neighborWarmed(snapshot.prefix, snapshot.expected, snapshot.complete)
    }

    private fun applyWindowPriorities(yielding: Boolean) {
        val holding = synchronized(previewLock) { gridHolding }
        val urgent = warmUrgent || playbackOpening
        val entries = synchronized(playbackLock) { window.map { it.key to it.value } }
        entries.forEach { (key, slot) ->
            val fileId = synchronized(playbackLock) { tracked[key] } ?: return@forEach
            val snapshot = TelegramFiles.peek(fileId)
            val tail = if (slot == TelegramSlot.Current) null else synchronized(playbackLock) { neighborTail[fileId] }
            val limit = when {
                slot == TelegramSlot.Current -> TelegramPlayback.gridHoldLimit(snapshot.prefix, snapshot.expected, holding)
                tail != null && snapshot.expected > tail -> snapshot.expected - tail
                else -> TelegramPlayback.downloadLimit(slot, snapshot.expected)
            }
            val offset = when {
                slot == TelegramSlot.Current -> synchronized(playbackLock) { streamCursor[fileId] ?: 0L }
                tail != null && snapshot.expected > tail -> tail
                else -> 0L
            }
            val priority = when {
                slot != TelegramSlot.Current && urgent -> TelegramPlayback.THROTTLED_NEIGHBOR_PRIORITY
                else -> TelegramPlayback.slotPriority(slot, yielding, holding)
            }
            requestDownloadAsync(fileId, priority, limit, offset)
        }
    }

    /**
     * Sharp still path from the in-memory index. The mini image is never
     * returned as a final cover; binders get null until the real thumbnail is
     * cached, and callers subscribe through [requestPreview]/[watchCover].
     */
    fun cachedPreview(mediaKey: String): String? {
        if (mediaKey.isBlank()) return null
        scheduleThumbIndexLoad()
        val entry = thumbIndex.get(mediaKey) ?: return null
        if (entry.stage != ThumbStage.STILL) return null
        val now = System.currentTimeMillis()
        if (TelegramThumbPlan.shouldTouch(entry.modified, now)) {
            scope.launch {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val file = File(entry.path)
                        if (file.isFile && file.setLastModified(now)) thumbIndex.touch(mediaKey, now)
                    }
                }
            }
        }
        return entry.path
    }

    private fun ensureThumbRootMigrated() {
        if (thumbRootMigrated) return
        runCatching { TelegramThumbs.migrateRoot(legacyThumbRoot(), thumbRoot()) }
        thumbRootMigrated = true
    }

    private fun scheduleThumbIndexLoad() {
        if (!previewsEnabled) return
        val account = thumbAccount
        val launchNow = synchronized(previewLock) {
            if (thumbIndex.loaded && thumbIndex.account == account) {
                false
            } else if (thumbIndexLoading && thumbIndexLoadingAccount == account) {
                false
            } else {
                thumbIndexLoading = true
                thumbIndexLoadingAccount = account
                true
            }
        }
        if (!launchNow) return
        scope.launch {
            val scanned = withContext(Dispatchers.IO) {
                ensureThumbRootMigrated()
                if (account.isNotBlank()) {
                    runCatching { TelegramThumbs.adoptLegacy(thumbRoot(), account) }
                }
                TelegramThumbs.scan(File(thumbRoot(), TelegramThumbs.accountName(account)))
            }
            if (!previewsEnabled || thumbAccount != account) {
                synchronized(previewLock) {
                    if (thumbIndexLoadingAccount == account) thumbIndexLoading = false
                }
                return@launch
            }
            thumbIndex.replace(account, scanned)
            synchronized(previewLock) {
                if (thumbIndexLoadingAccount == account) thumbIndexLoading = false
            }
            val keys = synchronized(previewLock) {
                (previewWaiters.keys + coverWaiters.keys + pinnedPreviews + gridVisible + gridNearby + stillGrace.keys)
                    .filter { it.isNotBlank() }
                    .distinct()
            }
            keys.forEach { key -> ensurePreview(key) }
            kickReader()
        }
    }

    /** Playback covers stay pinned so the grid window does not cancel them. */
    fun pinPreviews(keys: Collection<String>) {
        synchronized(previewLock) {
            pinnedPreviews = keys.filter { it.isNotBlank() }.toSet()
        }
    }

    /**
     * Visible cells first, then the nearer rows. Cells that just left the
     * window keep a short grace so fast scrolling does not cancel a thumbnail
     * that is nearly complete; a waiting visible cell may still preempt them.
     */
    fun focusPreviews(visible: List<String>, nearby: List<String>) {
        val visibleKeys = visible.filter { it.isNotBlank() }.distinct()
        val nearbyKeys = nearby.filter { it.isNotBlank() && it !in visibleKeys }.distinct()
        val now = SystemClock.elapsedRealtime()
        val pinned = synchronized(previewLock) {
            val keepNow = visibleKeys.toSet() + nearbyKeys.toSet()
            (gridVisible + gridNearby).filter { it !in keepNow && it.isNotBlank() }
                .forEach { key -> stillGrace[key] = now + STILL_SCROLL_GRACE_MS }
            stillGrace.entries.removeAll { it.value <= now || it.key in keepNow }
            gridVisible = visibleKeys.toSet()
            gridNearby = nearbyKeys.toSet()
            gridHolding = gridVisible.isNotEmpty() || gridNearby.isNotEmpty()
            pinnedPreviews
        }
        scheduleThumbIndexLoad()
        val gridOn = synchronized(previewLock) { gridVisible.isNotEmpty() || gridNearby.isNotEmpty() }
        applyChange(stillGate.setSlots(TelegramThumbPlan.stillSlots(gridOn, playbackHungry())))
        val hold = synchronized(previewLock) {
            stillGrace.entries.filter { it.value > now }.map { it.key }.toSet()
        }
        val change = stillGate.focus(
            visibleKeys.toSet(),
            (nearbyKeys.toSet() + pinned) - visibleKeys.toSet(),
            hold,
        )
        applyChange(change)
        applyWindowPriorities(yielding)
        TelegramThumbPlan.ordered(visibleKeys, nearbyKeys).forEach { ensurePreview(it) }
        pinned.forEach { ensurePreview(it) }
        kickReader()
    }

    fun requestPreview(mediaKey: String, onReady: (String) -> Unit) {
        if (mediaKey.isBlank() || !previewsEnabled) return
        scheduleThumbIndexLoad()
        val still = thumbIndex.get(mediaKey)?.takeIf { it.stage == ThumbStage.STILL }?.path
        if (still != null) {
            onReady(still)
            return
        }
        synchronized(previewLock) {
            previewWaiters[mediaKey] = mutableListOf(onReady)
        }
        ensurePreview(mediaKey)
        kickReader()
    }

    /**
     * The resource card watches the same still as the playback list, for this
     * one message only. A cached still file is returned immediately. The mini
     * bitmap is deliberately not delivered as a sharp cover.
     */
    fun watchCover(mediaKey: String, onReady: (String) -> Unit) {
        if (mediaKey.isBlank() || !previewsEnabled) return
        scheduleThumbIndexLoad()
        val still = thumbIndex.get(mediaKey)?.takeIf { it.stage == ThumbStage.STILL }?.path
        if (still != null) {
            onReady(still)
            return
        }
        synchronized(previewLock) {
            coverWaiters.getOrPut(mediaKey) { mutableListOf() }.add(onReady)
        }
        ensurePreview(mediaKey)
        kickReader()
    }

    /** Drop one card's waiter. Cancel the still only when nothing else wants it. */
    fun releaseCover(mediaKey: String, onReady: (String) -> Unit) {
        val cancel = synchronized(previewLock) {
            val list = coverWaiters[mediaKey]
            if (list != null) {
                list.removeAll { it === onReady }
                if (list.isEmpty()) coverWaiters.remove(mediaKey)
            }
            val wanted = previewWaiters[mediaKey].orEmpty().isNotEmpty() ||
                coverWaiters[mediaKey].orEmpty().isNotEmpty() ||
                mediaKey in pinnedPreviews ||
                mediaKey in gridVisible ||
                mediaKey in gridNearby ||
                stillGraceActiveLocked(mediaKey)
            if (!wanted) queuedReads.remove(mediaKey)
            !wanted
        }
        if (cancel) stopStill(mediaKey)
    }

    private fun stillGraceActiveLocked(mediaKey: String): Boolean {
        val until = stillGrace[mediaKey] ?: return false
        if (SystemClock.elapsedRealtime() > until) {
            stillGrace.remove(mediaKey)
            return false
        }
        return true
    }

    private fun ensurePreview(mediaKey: String) {
        if (!previewsEnabled || mediaKey.isBlank()) return
        if (!thumbIndex.loaded || thumbIndex.account != thumbAccount) {
            scheduleThumbIndexLoad()
            return
        }
        val entry = thumbIndex.get(mediaKey)
        if (entry?.stage == ThumbStage.STILL) {
            deliverPreview(mediaKey, entry.path)
            return
        }
        val meta = synchronized(previewLock) { metas[mediaKey] }
        when {
            meta == null -> enqueueRead(mediaKey)
            meta.blocked || meta.fileId <= 0 -> Unit
            else -> offerStill(mediaKey)
        }
    }

    private fun enqueueRead(mediaKey: String) {
        if (!previewsEnabled) return
        val queued = synchronized(previewLock) {
            if (mediaKey in metas) false else queuedReads.add(mediaKey)
        }
        if (!queued) return
        readQueue.trySend(mediaKey)
    }

    private fun kickReader() {
        if (previewsEnabled) readWake.trySend(Unit)
    }

    private fun refreshStillSlots() {
        if (!previewsEnabled) return
        val gridOn = synchronized(previewLock) { gridVisible.isNotEmpty() || gridNearby.isNotEmpty() }
        applyChange(stillGate.setSlots(TelegramThumbPlan.stillSlots(gridOn, playbackHungry())))
    }

    private suspend fun drainReads() {
        val epoch = previewEpoch
        val keys = mutableListOf<String>()
        while (true) {
            val next = readQueue.tryReceive().getOrNull() ?: break
            keys += next
        }
        if (keys.isEmpty()) return
        synchronized(previewLock) { keys.forEach { queuedReads.remove(it) } }
        if (!previewsEnabled || epoch != previewEpoch) return
        if (!thumbIndex.loaded || thumbIndex.account != thumbAccount) {
            keys.forEach { key -> if (previewWanted(key) || qualityWanted(key)) enqueueRead(key) }
            scheduleThumbIndexLoad()
            return
        }
        if (client == null || !liveReady.value) runCatching { start() }
        if (client == null || !TelegramRead.requestsAllowed(store.isReady(), liveReady.value)) {
            // The queue was already drained. Put wanted keys back; authorization ready kicks the reader.
            keys.forEach { key -> if (previewWanted(key) || qualityWanted(key)) enqueueRead(key) }
            return
        }
        val need = keys.distinct().filter { key ->
            synchronized(previewLock) { key !in metas } &&
                (qualityWanted(key) || thumbIndex.get(key)?.stage != ThumbStage.STILL)
        }
        if (need.isNotEmpty()) {
            PlaybackDebug.note("tg-thumb", "step" to "read", "keys" to need.size.toString())
        }
        for (batch in TelegramThumbPlan.batches(need, TelegramRef::parseMediaKey)) {
            if (!previewsEnabled || epoch != previewEpoch) return
            val loaded = fetchBatch(batch)
            batch.keys.forEachIndexed { index, key ->
                if (!previewsEnabled || epoch != previewEpoch) return
                val message = loaded?.getOrNull(index)
                if (message == null || TelegramRef.mediaKey(message.chatId, message.id) != key) {
                    noteReadMiss(key)
                } else {
                    synchronized(previewLock) { readAttempts.remove(key) }
                    acceptMessage(key, message, epoch)
                }
            }
        }
    }

    private fun qualityWanted(key: String): Boolean =
        synchronized(previewLock) { qualityWaiters[key].orEmpty().isNotEmpty() }

    private fun noteReadMiss(key: String) {
        val failures = synchronized(previewLock) {
            val next = (readAttempts[key] ?: 0) + 1
            readAttempts[key] = next
            next
        }
        if (TelegramThumbPlan.shouldRetry(failures) && (previewWanted(key) || qualityWanted(key))) {
            enqueueRead(key)
            kickReader()
        } else if (!TelegramThumbPlan.shouldRetry(failures)) {
            notifyQualityWaiters(key)
        }
    }

    private suspend fun fetchBatch(batch: TelegramThumbPlan.MessageBatch): Array<TdApi.Message?>? {
        if (client == null) return null
        ensureChat(batch.chatId)
        var result = runCatching { send(TdApi.GetMessages(batch.chatId, batch.messageIds)) }.getOrNull() ?: return null
        if (result is TdApi.Error && TelegramRead.sessionNotReady(result.code, result.message.orEmpty())) {
            runCatching { start() }
            if (client == null) return null
            result = runCatching { send(TdApi.GetMessages(batch.chatId, batch.messageIds)) }.getOrNull() ?: return null
        }
        if (result is TdApi.Error && TelegramRead.missingMessage(result.code, result.message.orEmpty())) {
            reopenChat(batch.chatId)
            result = runCatching { send(TdApi.GetMessages(batch.chatId, batch.messageIds)) }.getOrNull() ?: return null
        }
        val messages = (result as? TdApi.Messages)?.messages ?: return null
        return Array(batch.keys.size) { index -> messages.getOrNull(index) }
    }

    private suspend fun acceptMessage(key: String, message: TdApi.Message, epoch: Int) {
        if (!previewLive(epoch)) return
        if (message.content is TdApi.MessagePaidMedia || !message.canBeSaved) {
            synchronized(previewLock) { metas[key] = ThumbMeta(0, "", blocked = true) }
            notifyQualityWaiters(key)
            return
        }
        val options = qualitiesOf(message)
        if (options.isNotEmpty()) synchronized(playbackLock) { qualities[key] = options }
        val dir = thumbDir()
        val mini = if (previewLive(epoch)) stashMini(message) else null
        if (!previewLive(epoch)) {
            if (mini != null) File(mini).delete()
            notifyQualityWaiters(key)
            return
        }
        val sharp = thumbIndex.get(key)?.takeIf { it.stage == ThumbStage.STILL && File(it.path).isFile }?.path
        if (sharp != null) {
            deliverPreview(key, sharp)
            synchronized(previewLock) { metas[key] = ThumbMeta(0, "", blocked = false) }
            notifyQualityWaiters(key)
            return
        }
        val still = stillThumbnail(message)
        val format = stillFormat(message)
        if (still == null || still.id <= 0 || !TelegramThumbs.isStillImage(format)) {
            synchronized(previewLock) { metas[key] = ThumbMeta(0, "", blocked = false) }
            notifyQualityWaiters(key)
            return
        }
        synchronized(previewLock) { metas[key] = ThumbMeta(still.id, format, blocked = false) }
        notifyQualityWaiters(key)
        val local = still.local
        if (local != null && local.isDownloadingCompleted && !local.path.isNullOrBlank()) {
            val path = withContext(Dispatchers.IO) {
                if (!previewLive(epoch)) {
                    null
                } else {
                    TelegramThumbs.publishStill(dir, key, extensionOf(format), File(local.path))?.also { published ->
                        indexStill(key, published)
                    }
                }
            }
            if (!previewLive(epoch)) {
                if (path != null) {
                    File(path).delete()
                    thumbIndex.remove(key)
                }
                return
            }
            if (path != null) {
                trimThumbs(dir)
                deliverPreview(key, path)
                return
            }
        }
        if (previewLive(epoch) && previewWanted(key)) offerStill(key)
    }

    private fun previewLive(epoch: Int): Boolean = previewsEnabled && epoch == previewEpoch

    private fun offerStill(key: String) {
        if (!previewsEnabled || !previewWanted(key)) return
        val visible = synchronized(previewLock) {
            val gridOn = gridVisible.isNotEmpty() || gridNearby.isNotEmpty()
            !gridOn || key in gridVisible || key in pinnedPreviews
        }
        applyChange(stillGate.offer(key, visible))
    }

    private fun applyChange(change: TelegramThumbPlan.Change) {
        change.stop.forEach { stopStill(it) }
        change.started.forEach { launchStill(it) }
        change.stop.forEach { key ->
            if (!previewsEnabled || !previewWanted(key)) return@forEach
            val visible = synchronized(previewLock) { key in gridVisible || key in pinnedPreviews }
            stillGate.park(key, visible)
        }
    }

    private fun launchStill(started: TelegramThumbPlan.Started) {
        if (!previewsEnabled) return
        val key = started.key
        val generation = started.generation
        val previous = synchronized(previewLock) { previewJobs.remove(key) }
        previous?.cancel()
        val holder = arrayOfNulls<Job>(1)
        val job = scope.launch {
            var retry = false
            try {
                retry = runStill(key, generation)
            } finally {
                val change = stillGate.finish(key, generation)
                applyChange(change)
                if (retry && previewsEnabled && stillGate.generationOf(key) == generation && previewWanted(key)) {
                    offerStill(key)
                }
                synchronized(previewLock) {
                    if (previewJobs[key] === holder[0]) previewJobs.remove(key)
                }
            }
        }
        holder[0] = job
        synchronized(previewLock) { previewJobs[key] = job }
    }

    private suspend fun runStill(key: String, generation: Int): Boolean {
        val epoch = previewEpoch
        if (!previewLive(epoch) || stillGate.generationOf(key) != generation) return false
        val visibleCell = synchronized(previewLock) { key in gridVisible || key in pinnedPreviews }
        waitForPlaybackTurn(if (visibleCell) VISIBLE_STILL_WAIT_MS else TelegramSideLoad.WAIT_MS)
        if (!previewLive(epoch) || stillGate.generationOf(key) != generation || !previewWanted(key)) return false
        val meta = synchronized(previewLock) { metas[key] } ?: return false
        if (meta.blocked || meta.fileId <= 0) return false
        val path = downloadStill(key, meta, generation, epoch)
        if (!previewLive(epoch) || stillGate.generationOf(key) != generation) return false
        if (path != null) {
            synchronized(previewLock) { stillAttempts.remove(key) }
            deliverPreview(key, path)
            return false
        }
        if (!previewWanted(key)) return false
        val failures = synchronized(previewLock) {
            val next = (stillAttempts[key] ?: 0) + 1
            stillAttempts[key] = next
            next
        }
        return TelegramThumbPlan.shouldRetry(failures, TelegramThumbPlan.STILL_ATTEMPTS)
    }

    private fun stopStill(key: String) {
        val job = synchronized(previewLock) { previewJobs.remove(key) }
        job?.cancel()
        val fileId = synchronized(previewLock) { thumbFiles.remove(key) }
        if (fileId != null) cancelThumb(fileId)
    }

    private fun previewWanted(mediaKey: String): Boolean = synchronized(previewLock) {
        if (mediaKey in pinnedPreviews) return@synchronized true
        if (coverWaiters[mediaKey].orEmpty().isNotEmpty()) return@synchronized true
        if (stillGraceActiveLocked(mediaKey)) return@synchronized true
        val gridOn = gridVisible.isNotEmpty() || gridNearby.isNotEmpty()
        if (!gridOn) return@synchronized true
        mediaKey in gridVisible || mediaKey in gridNearby
    }

    private fun thumbPriority(mediaKey: String): Int {
        val (onScreen, held) = synchronized(previewLock) {
            val gridOn = gridVisible.isNotEmpty() || gridNearby.isNotEmpty()
            val visible = !gridOn || mediaKey in gridVisible || mediaKey in pinnedPreviews
            visible to gridHolding
        }
        return TelegramMediaGrid.thumbPriority(onScreen, held, playbackHungry())
    }

    private fun playbackHungry(): Boolean {
        if (synchronized(playbackLock) { warmActive && warmUrgent }) return true
        val (fileId, cursor, opening) = synchronized(playbackLock) {
            Triple(currentFileId, streamCursor[currentFileId] ?: 0L, playbackOpening)
        }
        val readable = if (fileId > 0) TelegramFiles.localBytes(fileId, cursor) else 0L
        val complete = fileId > 0 && TelegramFiles.peek(fileId).complete
        val headReady = fileId <= 0 || complete || playbackHeadReady()
        return TelegramSideLoad.shouldWait(fileId, complete, readable, opening, headReady)
    }

    private suspend fun waitForPlaybackTurn(limitMs: Long = TelegramSideLoad.WAIT_MS) {
        val deadline = SystemClock.elapsedRealtime() + limitMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (!playbackHungry()) return
            val (fileId, cursor, opening) = synchronized(playbackLock) {
                Triple(currentFileId, streamCursor[currentFileId] ?: 0L, playbackOpening)
            }
            if (fileId > 0 && !opening) {
                // awaitLocal returns at once when the cursor has a byte, which would
                // spin while the head is still short. Wait for the next file update.
                withContext(Dispatchers.IO) {
                    if (TelegramFiles.localBytes(fileId, cursor) > 0L) {
                        TelegramFiles.awaitChange(fileId, 200)
                    } else {
                        TelegramFiles.awaitLocal(fileId, cursor, 200)
                    }
                }
            } else {
                delay(40)
            }
        }
    }

    private fun deliverPreview(mediaKey: String, path: String) {
        if (path.isBlank()) return
        val stillReady = thumbIndex.get(mediaKey)?.stage == ThumbStage.STILL
        val delivered = synchronized(previewLock) {
            val playback = previewWaiters[mediaKey]?.toList().orEmpty()
            val covers = coverWaiters[mediaKey]?.toList().orEmpty()
            if (!TelegramSurface.retainPlaybackWaiter(stillReady)) previewWaiters.remove(mediaKey)
            playback + covers
        }
        delivered.forEach { waiter -> waiter(path) }
    }

    private suspend fun downloadStill(key: String, meta: ThumbMeta, generation: Int, epoch: Int): String? {
        val fileId = meta.fileId
        if (fileId <= 0) return null
        synchronized(previewLock) { thumbFiles[key] = fileId }
        if (!previewLive(epoch) || stillGate.generationOf(key) != generation || !previewWanted(key)) {
            cancelThumb(fileId)
            return null
        }
        val downloaded = runCatching { requestDownload(fileId, thumbPriority(key), 0L) }.getOrNull()
        if (downloaded == null) {
            synchronized(previewLock) { if (thumbFiles[key] == fileId) thumbFiles.remove(key) }
            return null
        }
        TelegramFiles.update(toSnapshot(downloaded))
        var waits = 0
        while (!TelegramFiles.peek(fileId).complete && waits < 20) {
            if (!previewLive(epoch) || stillGate.generationOf(key) != generation || !previewWanted(key)) {
                cancelThumb(fileId)
                synchronized(previewLock) { if (thumbFiles[key] == fileId) thumbFiles.remove(key) }
                return null
            }
            withContext(Dispatchers.IO) { TelegramFiles.awaitChange(fileId, 300) }
            waits++
        }
        val snapshot = TelegramFiles.peek(fileId)
        synchronized(previewLock) { if (thumbFiles[key] == fileId) thumbFiles.remove(key) }
        if (!previewLive(epoch) || stillGate.generationOf(key) != generation) return null
        if (!snapshot.complete || snapshot.path.isBlank()) return null
        val dir = thumbDir()
        val path = runCatching {
            withContext(Dispatchers.IO) {
                if (!previewLive(epoch)) {
                    null
                } else {
                    TelegramThumbs.publishStill(dir, key, extensionOf(meta.format), File(snapshot.path))?.also { published ->
                        indexStill(key, published)
                    }
                }
            }
        }.getOrNull()
        if (!previewLive(epoch)) {
            if (path != null) {
                File(path).delete()
                thumbIndex.remove(key)
            }
            return null
        }
        if (path != null) trimThumbs(dir)
        return path
    }

    private fun cancelThumb(fileId: Int) {
        val playing = synchronized(playbackLock) { currentFileId }
        if (!TelegramThumbPlan.canCancel(fileId, playing)) return
        val current = client ?: return
        current.send(TdApi.CancelDownloadFile(fileId, false), { _ -> }, { _ -> })
    }

    private fun stashMini(message: TdApi.Message): String? {
        val data = when (val content = message.content) {
            is TdApi.MessageVideo -> content.video?.minithumbnail?.data
            is TdApi.MessageDocument -> content.document?.minithumbnail?.data
            else -> null
        } ?: return null
        if (!TelegramThumbs.isJpeg(data)) return null
        val key = TelegramRef.mediaKey(message.chatId, message.id)
        val dir = thumbDir()
        val dest = TelegramThumbs.destination(dir, key, "jpg")
        val indexed = thumbIndex.get(key)
        if (indexed?.stage == ThumbStage.STILL && File(indexed.path).isFile) return indexed.path
        if (dest.isFile && dest.length() >= data.size.toLong()) {
            indexMini(key, dest.absolutePath)
            return dest.absolutePath
        }
        runCatching { dest.writeBytes(data) }
        val path = dest.takeIf { it.isFile && it.length() > 32L }?.absolutePath ?: return null
        indexMini(key, path)
        return path
    }

    private fun indexStill(mediaKey: String, path: String) {
        if (!thumbIndex.loaded || thumbIndex.account != thumbAccount) return
        val file = File(path)
        val bytes = file.length()
        if (bytes <= 32L) return
        thumbIndex.putFor(
            thumbAccount,
            TelegramThumbEntry(
                cacheName = TelegramThumbs.cacheName(mediaKey),
                path = path,
                stage = ThumbStage.STILL,
                bytes = bytes,
                modified = file.lastModified(),
            ),
        )
    }

    private fun indexMini(mediaKey: String, path: String) {
        if (!thumbIndex.loaded || thumbIndex.account != thumbAccount) return
        val file = File(path)
        val bytes = file.length()
        if (bytes <= 32L) return
        thumbIndex.putFor(
            thumbAccount,
            TelegramThumbEntry(
                cacheName = TelegramThumbs.cacheName(mediaKey),
                path = path,
                stage = ThumbStage.MINI,
                bytes = bytes,
                modified = file.lastModified(),
            ),
        )
    }

    private fun stillThumbnail(message: TdApi.Message): TdApi.File? {
        val thumb = when (val content = message.content) {
            is TdApi.MessageVideo -> content.video?.thumbnail
            is TdApi.MessageDocument -> content.document?.thumbnail
            else -> null
        } ?: return null
        if (!TelegramThumbs.isStillImage(formatName(thumb.format))) return null
        return thumb.file
    }

    private fun stillFormat(message: TdApi.Message): String {
        val format = when (val content = message.content) {
            is TdApi.MessageVideo -> content.video?.thumbnail?.format
            is TdApi.MessageDocument -> content.document?.thumbnail?.format
            else -> null
        }
        return formatName(format)
    }

    private fun formatName(format: TdApi.ThumbnailFormat?): String = when (format) {
        is TdApi.ThumbnailFormatJpeg -> "jpeg"
        is TdApi.ThumbnailFormatPng -> "png"
        is TdApi.ThumbnailFormatWebp -> "webp"
        is TdApi.ThumbnailFormatMpeg4 -> "mpeg4"
        else -> ""
    }

    private fun thumbRoot(): File = TelegramThumbs.root(appContext.noBackupFilesDir)

    private fun legacyThumbRoot(): File = TelegramThumbs.root(appContext.cacheDir)

    private fun thumbDir(): File = TelegramThumbs.accountDir(thumbRoot(), thumbAccount)

    private fun extensionOf(format: String): String = when (format) {
        "png" -> "png"
        "webp" -> "webp"
        else -> "jpg"
    }

    private fun rememberAccount(id: Long) {
        if (id == 0L || !previewsEnabled) return
        val name = id.toString()
        val changed = thumbAccount != name
        thumbAccount = name
        if (changed) {
            synchronized(previewLock) {
                metas.clear()
                stillGrace.clear()
                thumbIndexLoading = false
                thumbIndexLoadingAccount = ""
            }
            thumbIndex.clear()
        }
        scheduleThumbIndexLoad()
        val keys = synchronized(previewLock) {
            (coverWaiters.keys + previewWaiters.keys + pinnedPreviews).filter { it.isNotBlank() }.distinct()
        }
        if (keys.isNotEmpty()) kickReader()
    }

    private fun trimThumbs(dir: File) {
        val pinned = synchronized(previewLock) {
            (gridVisible + gridNearby + pinnedPreviews).map { TelegramThumbs.cacheName(it) }.toSet()
        }
        val entries = thumbIndex.entries().map { entry ->
            TelegramThumbPlan.Cached(entry.cacheName, entry.bytes, entry.modified)
        }
        TelegramThumbPlan.victims(entries, TelegramThumbPlan.CACHE_BYTES, pinned).forEach { victim ->
            TelegramThumbs.discardNamed(dir, victim.name)
            thumbIndex.removeName(victim.name)
        }
    }

    private data class ThumbMeta(val fileId: Int, val format: String, val blocked: Boolean)

    private fun cancelFile(fileId: Int) {
        val current = client ?: return
        current.send(TdApi.CancelDownloadFile(fileId, false), { _ -> }, { _ -> })
    }

    private fun toSnapshot(file: TdApi.File): TelegramFileSnapshot {
        val local = file.local
        val expected = when {
            file.size > 0L -> file.size
            file.expectedSize > 0L -> file.expectedSize
            else -> 0L
        }
        return TelegramFileSnapshot(
            fileId = file.id,
            path = local?.path.orEmpty(),
            downloadOffset = local?.downloadOffset ?: 0L,
            prefix = local?.downloadedPrefixSize ?: 0L,
            expected = expected,
            complete = local?.isDownloadingCompleted == true,
        )
    }

    private suspend fun awaitReady() {
        start()
        if (!TelegramRead.requestsAllowed(store.isReady(), liveReady.value)) {
            throw TelegramException("还没有登录 Telegram。")
        }
    }

    private fun initialGuide(): TelegramLoginGuide = when {
        !store.hasApi() -> TelegramAuthGuide.credentials()
        store.isReady() -> TelegramAuthGuide.ready()
        else -> TelegramAuthGuide.phone()
    }

    private fun publish(guide: TelegramLoginGuide) {
        guideFlow.value = guide
        phaseFlow.value = guide.phase
    }

    private suspend fun ensureClient() {
        gate.withLock {
            if (client != null) return
            liveReady.value = false
            TelegramNative.requireLoaded()
            runCatching { Client.execute(TdApi.SetLogVerbosityLevel(0)) }
            val created = Client.create(
                { update -> updates.trySend(update) },
                { /* TDLib update failures stay off the log. */ },
                { /* Request failures are returned to the caller. */ },
            )
            client = created
            if (!pumping) {
                pumping = true
                scope.launch { pump() }
            }
        }
    }

    private suspend fun pump() {
        for (update in updates) {
            if (update is TdApi.UpdateAuthorizationState) onAuthorization(update.authorizationState)
            if (update is TdApi.UpdateFile) {
                val file = update.file ?: continue
                val snapshot = toSnapshot(file)
                TelegramFiles.update(snapshot)
                val playing = synchronized(playbackLock) { currentFileId }
                if (file.id == playing && (snapshot.complete || snapshot.prefix > 0L || TelegramFiles.localBytes(playing, 0L) > 0L)) {
                    TelegramTapTrace.mark("byte")
                }
            }
        }
    }

    private fun onAuthorization(state: TdApi.AuthorizationState) {
        if (state !is TdApi.AuthorizationStateReady) liveReady.value = false
        if (state !is TdApi.AuthorizationStateReady &&
            state !is TdApi.AuthorizationStateWaitTdlibParameters &&
            state !is TdApi.AuthorizationStateLoggingOut &&
            state !is TdApi.AuthorizationStateClosing
        ) {
            store.markReady(false)
        }
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                publish(TelegramAuthGuide.fromAuthorization(state))
                client?.send(parameters(), { result ->
                    if (result is TdApi.Error) {
                        publish(TelegramAuthGuide.parametersFailed(result.code, result.message.orEmpty()))
                    }
                }, null)
            }
            is TdApi.AuthorizationStateReady -> {
                store.markReady(true)
                liveReady.value = true
                publish(TelegramAuthGuide.ready())
                previewsEnabled = true
                kickReader()
                scope.launch {
                    val me = runCatching { send(TdApi.GetMe()) }.getOrNull()
                    if (me is TdApi.User) rememberAccount(me.id)
                }
            }
            is TdApi.AuthorizationStateClosed -> {
                client = null
                liveReady.value = false
                publish(if (store.hasApi()) TelegramAuthGuide.phone() else TelegramAuthGuide.credentials())
            }
            else -> publish(TelegramAuthGuide.fromAuthorization(state))
        }
    }

    private fun parameters(): TdApi.SetTdlibParameters {
        val database = File(appContext.noBackupFilesDir, "tdlib").apply { mkdirs() }
        val files = File(appContext.cacheDir, "tdlib-files").apply { mkdirs() }
        return TdApi.SetTdlibParameters(
            false,
            database.absolutePath,
            files.absolutePath,
            store.encryptionKey(),
            true,
            true,
            true,
            false,
            store.apiId(),
            store.apiHash(),
            "zh-CN",
            Build.MODEL.orEmpty().ifBlank { "Android" },
            Build.VERSION.RELEASE.orEmpty().ifBlank { "Android" },
            "1.7.168",
        )
    }

    private fun deleteFiles() {
        File(appContext.noBackupFilesDir, "tdlib").deleteRecursively()
        File(appContext.cacheDir, "tdlib-files").deleteRecursively()
        TelegramThumbs.deleteAll(appContext.noBackupFilesDir)
        TelegramThumbs.deleteAll(appContext.cacheDir)
        thumbIndex.clear()
    }

    private suspend fun send(function: TdApi.Function<*>): TdApi.Object {
        val current = client ?: throw TelegramException("Telegram 还没有启动。")
        return suspendCancellableCoroutine { continuation ->
            current.send(function, { result ->
                if (continuation.isActive) continuation.resume(result)
            }, { _ ->
                if (continuation.isActive) {
                    continuation.resumeWithException(TelegramException("Telegram 请求没有完成。"))
                }
            })
        }
    }

    private fun explain(error: TdApi.Error): TelegramException {
        val message = error.message.orEmpty()
        val flood = TelegramFlood.seconds(error.code, message)
        if (flood != null) return TelegramException("Telegram 要求等待 $flood 秒。这次没有继续重试。", floodSeconds = flood)
        return when {
            message.contains("PHONE_CODE_INVALID") -> TelegramException("验证码不对。")
            message.contains("PHONE_NUMBER_INVALID") -> TelegramException("手机号格式不对。需要国际区号。")
            message.contains("PASSWORD_HASH_INVALID") -> TelegramException("两步验证密码不对。")
            message.contains("API_ID_INVALID") || message.contains("API_HASH_INVALID") ->
                TelegramException("应用密钥不被接受。请核对 my.telegram.org 上的 api_id 和 api_hash。")
            message.contains("CHANNEL_PRIVATE") -> TelegramException("这个频道当前账号读不到。", needsJoin = true)
            message.contains("INVITE_HASH") -> TelegramException("这个邀请链接无效。")
            else -> TelegramException("Telegram 没有完成这次请求（${error.code}）。")
        }
    }

    private data class OpenedMedia(val fileId: Int, val expected: Long)

    companion object {
        private const val STALL_MS = 25_000L
        private const val TAIL_WARM_WAIT_MS = 20_000L
        private const val PRELOAD_HEAD_WAIT_MS = 450L
        private const val STILL_SCROLL_GRACE_MS = 500L
        private const val VISIBLE_STILL_WAIT_MS = 120L
        private const val WARM_LOW_BUFFER_MS = 2_000L
        private const val WARM_COMFORT_BUFFER_MS = 5_000L
        @Volatile private var instance: TelegramClient? = null

        fun get(context: Context): TelegramClient {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: TelegramClient(context.applicationContext).also { instance = it }
            }
        }
    }
}
