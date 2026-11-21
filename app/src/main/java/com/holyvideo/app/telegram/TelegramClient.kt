package com.holyvideo.app.telegram

import android.content.Context
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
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
    private val phaseFlow = MutableStateFlow(initialPhase())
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
    private val previewJobs = HashMap<String, Job>()
    private val thumbFiles = HashMap<String, Int>()
    private val previewReads = Semaphore(4)
    private val previewDownloads = Semaphore(2)
    private var gridVisible = emptySet<String>()
    private var gridNearby = emptySet<String>()
    private var pinnedPreviews = emptySet<String>()
    private var gridHolding = false
    private var balanceJob: Job? = null
    private var yielding = false
    private val playbackGate = TelegramPlaybackGate()
    private var currentFileId = 0
    private val streamCursor = HashMap<Int, Long>()
    private val tailDecided = HashSet<Int>()
    private val tailSeen = HashMap<Int, Long>()
    @Volatile private var neighborsArmed = false
    @Volatile private var playbackOpening = false
    @Volatile private var playbackTrace = 0L

    init {
        TelegramFiles.onGap = { fileId, position -> ensureStream(fileId, position) }
    }

    val phase: StateFlow<TelegramPhase> = phaseFlow

    /** The newest tap. Older playback work must stop before it moves a download. */
    fun bumpPlayback(): Long = playbackGate.bump()

    /** Thumbnails and neighbor messages wait until this tap has asked for its file. */
    fun holdSideLoads() {
        playbackOpening = true
    }

    fun releaseSideLoads() {
        playbackOpening = false
    }

    fun hasCredentials(): Boolean = store.hasApi()

    fun loggedIn(): Boolean = store.isReady() && phaseFlow.value == TelegramPhase.Ready

    suspend fun start() {
        TelegramNative.requireLoaded()
        if (!store.hasApi()) {
            phaseFlow.value = TelegramPhase.NeedCredentials
            return
        }
        ensureClient()
        if (liveReady.value) return
        withTimeoutOrNull(20_000) { liveReady.first { it } }
    }

    suspend fun saveCredentials(apiId: Int, apiHash: String) {
        store.saveApi(apiId, apiHash)
        phaseFlow.value = TelegramPhase.NeedPhone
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
            TelegramPhase.NeedPassword -> send(TdApi.CheckAuthenticationPassword(text))
            else -> throw TelegramException(TelegramAuth.prompt(phaseFlow.value))
        }.let { result ->
            if (result is TdApi.Error) throw explain(result)
        }
    }

    suspend fun logout() {
        val current = client
        if (current != null && phaseFlow.value == TelegramPhase.Ready) {
            runCatching { send(TdApi.LogOut()) }
            withTimeoutOrNull(15_000) { phaseFlow.first { it == TelegramPhase.Closed } }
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
        synchronized(previewLock) {
            previewWaiters.clear()
            previewJobs.values.forEach { it.cancel() }
            previewJobs.clear()
            thumbFiles.clear()
            gridVisible = emptySet()
            gridNearby = emptySet()
            pinnedPreviews = emptySet()
            gridHolding = false
        }
        TelegramFiles.clear()
        deleteFiles()
        store.clearSession()
        phaseFlow.value = if (store.hasApi()) TelegramPhase.NeedPhone else TelegramPhase.NeedCredentials
    }

    suspend fun forgetCredentials() {
        logout()
        store.clearApi()
        phaseFlow.value = TelegramPhase.NeedCredentials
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
        val chat = openChat(target, allowJoin)
        if (chat.hasProtectedContent) {
            throw TelegramException("这个频道开了内容保护。这里不下载，也不会绕过。")
        }
        val username = channelUsername(chat)
        val title = chat.title.orEmpty().ifBlank { TelegramLinks.accountLabel(username, "", chat.id) }
        val kept = mutableListOf<TelegramVideoMessage>()
        var blocked = 0
        var from = 0L
        var waited = false
        while (shouldContinue()) {
            val page = send(TdApi.GetChatHistory(chat.id, from, 0, 100, false))
            if (page is TdApi.Error) {
                val flood = TelegramFlood.seconds(page.code, page.message.orEmpty())
                if (flood != null && !waited && TelegramFlood.canWait(flood)) {
                    waited = true
                    onProgress("Telegram 要求等待 $flood 秒")
                    delay(flood * 1000L)
                    continue
                }
                if (page.message.orEmpty().contains("CHANNEL_PRIVATE") && !allowJoin) {
                    return TelegramCollectResult("", title, false, kept.size, blocked, "需要你确认加入「$title」后才能读取。没有改目录。")
                }
                return TelegramCollectResult("", title, false, kept.size, blocked, explain(page).message ?: "没有读完。")
            }
            waited = false
            val messages = (page as? TdApi.Messages)?.messages?.filterNotNull().orEmpty()
            val videos = messages.mapNotNull { message -> videoOf(message, username) }
            val accepted = TelegramHistory.accept(kept, videos)
            kept.clear()
            kept += accepted.first
            blocked += accepted.second
            onProgress("已有 ${kept.size} 条")
            val oldest = messages.minOfOrNull { it.id } ?: 0L
            from = TelegramHistory.nextFrom(from, oldest, messages.size) ?: break
        }
        val complete = shouldContinue()
        val json = if (complete) TelegramCatalog.document(title, username, chat.id, kept) else ""
        return TelegramCollectResult(
            json = json,
            title = title,
            complete = complete,
            kept = kept.size,
            blocked = blocked,
            message = TelegramCatalog.summarize(title, kept.size, blocked, complete),
        )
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
        }
        yielding = false
        drop.forEach { cancelFile(it) }
        applyWindowPriorities(yielding = false)
    }

    /**
     * If this swipe's file already has a readable prefix, return its stream
     * url immediately and keep the download going. No catalog write.
     */
    fun promoteIfReady(mediaKey: String, tier: QualityTier = QualityTier.HIGHEST): String? {
        val chosen = TelegramQualities.select(qualities(mediaKey), tier) ?: return null
        if (chosen.fileId <= 0) return null
        val snapshot = TelegramFiles.peek(chosen.fileId)
        if (!TelegramPlayback.canStart(snapshot)) return null
        val cursor = synchronized(playbackLock) {
            currentFileId = chosen.fileId
            streamCursor[chosen.fileId] ?: 0L
        }
        preempt(chosen.fileId)
        remember(mediaKey, chosen.fileId)
        requestDownloadAsync(
            chosen.fileId,
            TelegramPlayback.PRIORITY_CURRENT,
            0L,
            cursor,
        )
        scheduleBalance(mediaKey, chosen.fileId)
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
        return options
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
        val trace = TelegramTapTrace.current()
        playbackTrace = trace
        if (!stillPlaying(generation, shouldContinue)) throw TelegramException("已取消。")
        var fileId = 0
        try {
            val opened = openMedia(mediaKey, tier)
            fileId = opened.fileId
            if (!stillPlaying(generation, shouldContinue)) throw TelegramException("已取消。")
            synchronized(playbackLock) {
                currentFileId = opened.fileId
                streamCursor[opened.fileId] = 0L
                tailDecided.remove(opened.fileId)
                tailSeen.remove(opened.fileId)
            }
            preempt(opened.fileId)
            remember(mediaKey, opened.fileId)
            val file = requestDownload(opened.fileId, TelegramPlayback.PRIORITY_CURRENT, 0L, 0L)
            val snapshot = toSnapshot(file)
            TelegramFiles.update(snapshot)
            if (snapshot.complete || snapshot.prefix > 0L) TelegramTapTrace.mark(TelegramTapTrace.BYTE, trace)
            considerTail(opened.fileId)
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
            playbackOpening = false
            if (fileId != 0 && slotOf(mediaKey) != TelegramSlot.Current) {
                releaseIfOutside(mediaKey, fileId)
            }
        }
    }

    private fun stillPlaying(generation: Long, shouldContinue: () -> Boolean): Boolean {
        return playbackGate.isCurrent(generation) && shouldContinue()
    }

    /** Warms a neighbor prefix. A cancelled or unwanted key does not replace a catalog. */
    suspend fun preload(mediaKey: String, tier: QualityTier = QualityTier.HIGHEST) {
        if (slotOf(mediaKey) == null || slotOf(mediaKey) == TelegramSlot.Current) return
        var idle = 0
        while (!playbackHeadReady()) {
            if (slotOf(mediaKey) == null || slotOf(mediaKey) == TelegramSlot.Current) return
            delay(200)
            if (playbackOpening) {
                idle = 0
            } else {
                idle++
                if (idle >= 40) return
            }
        }
        awaitReady()
        val slot = slotOf(mediaKey) ?: return
        if (slot == TelegramSlot.Current) return
        val opened = openMedia(mediaKey, tier)
        val now = slotOf(mediaKey) ?: return
        if (now == TelegramSlot.Current) return
        remember(mediaKey, opened.fileId)
        if (!playbackHeadReady()) return
        val file = requestDownload(
            opened.fileId,
            TelegramPlayback.priority(now, yielding),
            TelegramPlayback.downloadLimit(now, opened.expected),
        )
        TelegramFiles.update(toSnapshot(file))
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
        synchronized(playbackLock) { qualities[mediaKey] = options }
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

    /**
     * If the bytes already saved show mdat before moov, move the one cursor
     * to the tail while it is still at the start. The check and the move
     * share the playback lock, so a seek the player already made is kept.
     */
    private fun considerTail(fileId: Int) {
        if (fileId <= 0) return
        val cursor = synchronized(playbackLock) { streamCursor[fileId] ?: 0L }
        if (cursor != 0L || synchronized(playbackLock) { fileId in tailDecided }) return
        val snapshot = TelegramFiles.peek(fileId)
        if (snapshot.complete) return
        val size = snapshot.expected
        if (size <= TelegramStreamPlan.TAIL || snapshot.path.isBlank()) return
        val have = TelegramFiles.localBytes(fileId, 0L)
        if (have < 16L) return
        val grown = synchronized(playbackLock) {
            val seen = tailSeen[fileId] ?: 0L
            if (have <= seen) {
                false
            } else {
                tailSeen[fileId] = have
                true
            }
        }
        if (!grown) return
        val bytes = readHead(snapshot.path, minOf(have, TelegramMoovHint.SNIFF_MAX.toLong()).toInt()) ?: return
        val place = TelegramMoovHint.place(bytes)
        val next = TelegramStreamPlan.tailWarm(
            place,
            size,
            synchronized(playbackLock) { streamCursor[fileId] ?: 0L },
        )
        if (next == null) {
            if (place != TelegramMoovHint.Place.UNKNOWN || bytes.size >= TelegramMoovHint.SNIFF_MAX) {
                synchronized(playbackLock) { tailDecided += fileId }
            }
            return
        }
        val moved = synchronized(playbackLock) {
            tailDecided += fileId
            if (currentFileId != fileId || (streamCursor[fileId] ?: 0L) != 0L) {
                false
            } else {
                streamCursor[fileId] = next
                true
            }
        }
        if (!moved) return
        requestDownloadAsync(fileId, TelegramPlayback.PRIORITY_CURRENT, 0L, next)
    }

    private fun readHead(path: String, want: Int): ByteArray? {
        if (want < 16) return null
        return try {
            File(path).inputStream().use { input ->
                val buffer = ByteArray(want)
                var filled = 0
                while (filled < want) {
                    val count = input.read(buffer, filled, want - filled)
                    if (count < 0) break
                    filled += count
                }
                if (filled < 16) null else buffer.copyOf(filled)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun ensureStream(fileId: Int, position: Long) {
        val active = synchronized(playbackLock) { currentFileId }
        if (!TelegramStreamPlan.allowsSeek(active, fileId)) return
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
        requestDownloadAsync(fileId, TelegramPlayback.PRIORITY_CURRENT, 0L, next)
    }

    private fun preempt(exceptFileId: Int) {
        val videos = synchronized(playbackLock) {
            tracked.values.filter { it != exceptFileId }.distinct()
        }
        videos.forEach { cancelFile(it) }
        val thumbs = synchronized(previewLock) {
            val ids = thumbFiles.values.toList()
            thumbFiles.clear()
            ids
        }
        thumbs.forEach { cancelFile(it) }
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
                val wantYield = TelegramPlayback.shouldYield(snapshot.prefix, snapshot.expected, nextReady)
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
        val entries = synchronized(playbackLock) { window.map { it.key to it.value } }
        entries.forEach { (key, slot) ->
            val fileId = synchronized(playbackLock) { tracked[key] } ?: return@forEach
            if (slot != TelegramSlot.Current && !playbackHeadReady()) return@forEach
            val snapshot = TelegramFiles.peek(fileId)
            val limit = if (slot == TelegramSlot.Current) {
                TelegramPlayback.gridHoldLimit(snapshot.prefix, snapshot.expected, holding)
            } else {
                TelegramPlayback.downloadLimit(slot, snapshot.expected)
            }
            val offset = if (slot == TelegramSlot.Current) {
                synchronized(playbackLock) { streamCursor[fileId] ?: 0L }
            } else {
                0L
            }
            requestDownloadAsync(fileId, TelegramPlayback.slotPriority(slot, yielding, holding), limit, offset)
        }
    }

    fun cachedPreview(mediaKey: String): String? = TelegramThumbs.existing(thumbDir(), mediaKey)

    /** Playback covers stay pinned so the grid window does not cancel them. */
    fun pinPreviews(keys: Collection<String>) {
        synchronized(previewLock) {
            pinnedPreviews = keys.filter { it.isNotBlank() }.toSet()
        }
    }

    /**
     * Visible cells first, then the nearer rows. Cells that leave the window
     * stop their thumbnail download. An empty window restores video priorities.
     */
    fun focusPreviews(visible: List<String>, nearby: List<String>) {
        val visibleKeys = visible.filter { it.isNotBlank() }.distinct()
        val nearbyKeys = nearby.filter { it.isNotBlank() && it !in visibleKeys }.distinct()
        synchronized(previewLock) {
            gridVisible = visibleKeys.toSet()
            gridNearby = nearbyKeys.toSet()
            gridHolding = gridVisible.isNotEmpty() || gridNearby.isNotEmpty()
        }
        cancelUnfocusedThumbs()
        applyWindowPriorities(yielding)
        (visibleKeys + nearbyKeys).forEach { key -> requestPreview(key) { } }
    }

    fun requestPreview(mediaKey: String, onReady: (String) -> Unit) {
        if (mediaKey.isBlank()) return
        val cached = cachedPreview(mediaKey)
        val stage = TelegramThumbs.stage(thumbDir(), mediaKey)
        if (stage == ThumbStage.STILL && cached != null) {
            onReady(cached)
            return
        }
        if (stage == ThumbStage.MINI && cached != null) onReady(cached)
        synchronized(previewLock) {
            previewWaiters.getOrPut(mediaKey) { mutableListOf() }.add(onReady)
            if (previewJobs[mediaKey]?.isActive == true) return
            val holder = arrayOfNulls<Job>(1)
            val job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    runCatching { runPreview(mediaKey) }
                } finally {
                    synchronized(previewLock) {
                        if (previewJobs[mediaKey] === holder[0]) {
                            previewJobs.remove(mediaKey)
                            previewWaiters.remove(mediaKey)
                        }
                    }
                }
            }
            holder[0] = job
            previewJobs[mediaKey] = job
            job.start()
        }
    }

    private suspend fun runPreview(mediaKey: String) {
        if (!previewWanted(mediaKey)) return
        waitForPlaybackTurn()
        if (!previewWanted(mediaKey)) return
        if (client == null || !liveReady.value) runCatching { start() }
        if (client == null || !TelegramRead.requestsAllowed(store.isReady(), liveReady.value)) return
        if (!previewWanted(mediaKey)) return
        val (chatId, messageId) = TelegramRef.parseMediaKey(mediaKey) ?: return
        previewReads.acquire()
        val message = try {
            if (previewWanted(mediaKey)) readMessageQuiet(chatId, messageId) else null
        } finally {
            previewReads.release()
        } ?: return
        if (message.content is TdApi.MessagePaidMedia || !message.canBeSaved) return
        val options = qualitiesOf(message)
        if (options.isNotEmpty()) synchronized(playbackLock) { qualities[mediaKey] = options }
        stashMini(message)?.let { deliverPreview(mediaKey, it) }
        if (TelegramThumbs.stage(thumbDir(), mediaKey) == ThumbStage.STILL) {
            cachedPreview(mediaKey)?.let { deliverPreview(mediaKey, it) }
            return
        }
        if (!previewWanted(mediaKey)) return
        previewDownloads.acquire()
        try {
            if (!previewWanted(mediaKey)) return
            downloadStill(message, mediaKey)?.let { deliverPreview(mediaKey, it) }
        } finally {
            previewDownloads.release()
        }
    }

    private fun previewWanted(mediaKey: String): Boolean = synchronized(previewLock) {
        if (mediaKey in pinnedPreviews) return true
        val gridOn = gridVisible.isNotEmpty() || gridNearby.isNotEmpty()
        if (!gridOn) return true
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
        val (fileId, cursor, opening) = synchronized(playbackLock) {
            Triple(currentFileId, streamCursor[currentFileId] ?: 0L, playbackOpening)
        }
        val readable = if (fileId > 0) TelegramFiles.localBytes(fileId, cursor) else 0L
        val complete = fileId > 0 && TelegramFiles.peek(fileId).complete
        return TelegramSideLoad.shouldWait(fileId, complete, readable, opening)
    }

    private suspend fun waitForPlaybackTurn() {
        val deadline = SystemClock.elapsedRealtime() + TelegramSideLoad.WAIT_MS
        while (SystemClock.elapsedRealtime() < deadline) {
            if (!playbackHungry()) return
            val (fileId, cursor, opening) = synchronized(playbackLock) {
                Triple(currentFileId, streamCursor[currentFileId] ?: 0L, playbackOpening)
            }
            if (fileId > 0 && !opening) {
                withContext(Dispatchers.IO) { TelegramFiles.awaitLocal(fileId, cursor, 200) }
            } else {
                delay(40)
            }
        }
    }

    private fun deliverPreview(mediaKey: String, path: String) {
        if (path.isBlank()) return
        val waiters = synchronized(previewLock) { previewWaiters[mediaKey]?.toList().orEmpty() }
        waiters.forEach { waiter -> waiter(path) }
    }

    private suspend fun readMessageQuiet(chatId: Long, messageId: Long): TdApi.Message? = runCatching {
        if (client == null) return null
        ensureChat(chatId)
        var message = send(TdApi.GetMessage(chatId, messageId))
        if (message is TdApi.Error && TelegramRead.sessionNotReady(message.code, message.message.orEmpty())) {
            runCatching { start() }
            if (client == null) return null
            message = send(TdApi.GetMessage(chatId, messageId))
        }
        if (message is TdApi.Error && TelegramRead.missingMessage(message.code, message.message.orEmpty())) {
            reopenChat(chatId)
            message = send(TdApi.GetMessage(chatId, messageId))
        }
        message as? TdApi.Message
    }.getOrNull()

    private suspend fun downloadStill(message: TdApi.Message, mediaKey: String): String? {
        val still = stillThumbnail(message) ?: return cachedPreview(mediaKey)
        synchronized(previewLock) { thumbFiles[mediaKey] = still.id }
        if (!previewWanted(mediaKey)) {
            cancelThumb(still.id)
            return cachedPreview(mediaKey)
        }
        val downloaded = runCatching { requestDownload(still.id, thumbPriority(mediaKey), 0L) }.getOrNull()
            ?: return cachedPreview(mediaKey)
        TelegramFiles.update(toSnapshot(downloaded))
        var waits = 0
        while (!TelegramFiles.peek(still.id).complete && waits < 20) {
            if (!previewWanted(mediaKey)) {
                cancelThumb(still.id)
                return cachedPreview(mediaKey)
            }
            withContext(Dispatchers.IO) { TelegramFiles.awaitChange(still.id, 300) }
            waits++
        }
        val snapshot = TelegramFiles.peek(still.id)
        if (!snapshot.complete || snapshot.path.isBlank()) return cachedPreview(mediaKey)
        val ext = when (stillFormat(message)) {
            "png" -> "png"
            "webp" -> "webp"
            else -> "jpg"
        }
        val dest = TelegramThumbs.destination(thumbDir(), mediaKey, ext)
        val copied = runCatching {
            withContext(Dispatchers.IO) {
                File(snapshot.path).inputStream().use { input -> dest.outputStream().use { input.copyTo(it) } }
            }
            TelegramThumbs.noteStill(thumbDir(), mediaKey)
            true
        }.getOrDefault(false)
        synchronized(previewLock) {
            if (thumbFiles[mediaKey] == still.id) thumbFiles.remove(mediaKey)
        }
        return if (copied) dest.absolutePath else cachedPreview(mediaKey)
    }

    private fun cancelUnfocusedThumbs() {
        val drop = synchronized(previewLock) {
            val keep = gridVisible + gridNearby + pinnedPreviews
            thumbFiles.filterKeys { it !in keep }.map { (key, fileId) ->
                thumbFiles.remove(key)
                fileId
            }
        }
        drop.forEach { cancelThumb(it) }
    }

    private fun cancelThumb(fileId: Int) {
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
        val dest = TelegramThumbs.destination(thumbDir(), key, "jpg")
        if (TelegramThumbs.stage(thumbDir(), key) == ThumbStage.STILL) return cachedPreview(key)
        if (dest.isFile && dest.length() >= data.size.toLong()) return dest.absolutePath
        runCatching { dest.writeBytes(data) }
        return dest.takeIf { it.isFile && it.length() > 32L }?.absolutePath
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

    private fun thumbDir(): File = File(appContext.cacheDir, "telegram-thumbs").apply { mkdirs() }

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

    private fun initialPhase(): TelegramPhase = when {
        !store.hasApi() -> TelegramPhase.NeedCredentials
        store.isReady() -> TelegramPhase.Ready
        else -> TelegramPhase.NeedPhone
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
                val trace = playbackTrace
                if (file.id == playing && (snapshot.complete || snapshot.prefix > 0L || TelegramFiles.localBytes(playing, 0L) > 0L)) {
                    TelegramTapTrace.mark(TelegramTapTrace.BYTE, trace)
                }
                if (file.id == playing) considerTail(playing)
            }
        }
    }

    private fun onAuthorization(state: TdApi.AuthorizationState) {
        if (state !is TdApi.AuthorizationStateReady) liveReady.value = false
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> client?.send(parameters(), { result ->
                if (result is TdApi.Error) phaseFlow.value = TelegramPhase.Unsupported
            }, null)
            is TdApi.AuthorizationStateWaitPhoneNumber -> phaseFlow.value = TelegramPhase.NeedPhone
            is TdApi.AuthorizationStateWaitCode -> phaseFlow.value = TelegramPhase.NeedCode
            is TdApi.AuthorizationStateWaitEmailAddress -> phaseFlow.value = TelegramPhase.NeedEmail
            is TdApi.AuthorizationStateWaitEmailCode -> phaseFlow.value = TelegramPhase.NeedEmailCode
            is TdApi.AuthorizationStateWaitPassword -> phaseFlow.value = TelegramPhase.NeedPassword
            is TdApi.AuthorizationStateWaitOtherDeviceConfirmation -> phaseFlow.value = TelegramPhase.NeedOtherDevice
            is TdApi.AuthorizationStateWaitRegistration -> phaseFlow.value = TelegramPhase.NeedRegistration
            is TdApi.AuthorizationStateReady -> {
                store.markReady(true)
                liveReady.value = true
                phaseFlow.value = TelegramPhase.Ready
            }
            is TdApi.AuthorizationStateLoggingOut,
            is TdApi.AuthorizationStateClosing,
            -> phaseFlow.value = TelegramPhase.LoggingOut
            is TdApi.AuthorizationStateClosed -> {
                client = null
                liveReady.value = false
                phaseFlow.value = TelegramPhase.Closed
            }
            else -> phaseFlow.value = TelegramPhase.Unsupported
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
            "1.7.9",
        )
    }

    private fun deleteFiles() {
        File(appContext.noBackupFilesDir, "tdlib").deleteRecursively()
        File(appContext.cacheDir, "tdlib-files").deleteRecursively()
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
            message.contains("CHANNEL_PRIVATE") -> TelegramException("这个频道当前账号读不到。", needsJoin = true)
            message.contains("INVITE_HASH") -> TelegramException("这个邀请链接无效。")
            else -> TelegramException("Telegram 没有完成这次请求（${error.code}）。")
        }
    }

    private data class OpenedMedia(val fileId: Int, val expected: Long)

    companion object {
        private const val STALL_MS = 25_000L
        @Volatile private var instance: TelegramClient? = null

        fun get(context: Context): TelegramClient {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: TelegramClient(context.applicationContext).also { instance = it }
            }
        }
    }
}
