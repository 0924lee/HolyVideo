package com.holyvideo.app.telegram

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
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
    private var client: Client? = null
    private var pumping = false
    private var liveFileId = 0
    private var lastCachedFileId = 0
    private var progress: ((String) -> Unit)? = null

    val phase: StateFlow<TelegramPhase> = phaseFlow

    fun hasCredentials(): Boolean = store.hasApi()

    fun loggedIn(): Boolean = store.isReady() && phaseFlow.value == TelegramPhase.Ready

    suspend fun start() {
        TelegramNative.requireLoaded()
        if (!store.hasApi()) {
            phaseFlow.value = TelegramPhase.NeedCredentials
            return
        }
        ensureClient()
        withTimeoutOrNull(20_000) {
            phaseFlow.first { it != TelegramPhase.NeedCredentials && it != TelegramPhase.LoggingOut }
        }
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

    suspend fun cacheVideo(
        mediaKey: String,
        onProgress: (String) -> Unit,
        shouldContinue: () -> Boolean,
    ): File {
        awaitReady()
        val (chatId, messageId) = TelegramRef.parseMediaKey(mediaKey)
            ?: throw TelegramException("这条没有频道和消息编号，没法播放。")
        onProgress("正在确认这条视频")
        val message = send(TdApi.GetMessage(chatId, messageId))
        if (message is TdApi.Error) {
            throw TelegramException("这条在当前登录里读不到。换设备需要用能看这个频道的账号登录。没有改目录。")
        }
        val found = message as? TdApi.Message ?: throw TelegramException("这条没有视频。")
        if (found.content is TdApi.MessagePaidMedia || !found.canBeSaved) {
            throw TelegramException("这条开了内容保护或是付费内容。这里不会绕过。")
        }
        val fileId = fileIdOf(found) ?: throw TelegramException("这条没有可播放的视频文件。")
        onProgress(TelegramPlayback.BUFFER_NOTE)
        progress = onProgress
        liveFileId = fileId
        try {
            if (!shouldContinue()) throw TelegramException("已取消。")
            val downloaded = downloadFile(fileId)
            if (!shouldContinue()) {
                runCatching { send(TdApi.CancelDownloadFile(fileId, false)) }
                throw TelegramException("已取消。")
            }
            if (downloaded is TdApi.Error) throw explain(downloaded)
            val file = downloaded as? TdApi.File ?: throw TelegramException("没有拿到视频文件。")
            if (!file.local.isDownloadingCompleted || file.local.path.isNullOrBlank()) {
                throw TelegramException("这一条没有缓存完。")
            }
            forgetOtherFiles(file.id)
            liveFileId = file.id
            return File(file.local.path)
        } finally {
            progress = null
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

    private fun fileIdOf(message: TdApi.Message): Int? = when (val content = message.content) {
        is TdApi.MessageVideo -> content.video?.video?.id
        is TdApi.MessageDocument -> content.document?.document?.id?.takeIf {
            content.document?.mimeType.orEmpty().startsWith("video/")
        }
        else -> null
    }

    private suspend fun forgetOtherFiles(keep: Int) {
        val previous = lastCachedFileId
        lastCachedFileId = keep
        if (previous != 0 && previous != keep) {
            runCatching { send(TdApi.DeleteFile(previous)) }
        }
    }

    private suspend fun downloadFile(fileId: Int): TdApi.Object {
        val current = client ?: throw TelegramException("Telegram 还没有启动。")
        return suspendCancellableCoroutine { continuation ->
            current.send(
                TdApi.DownloadFile(fileId, 32, 0, 0, true),
                { result -> if (continuation.isActive) continuation.resume(result) },
                { _ ->
                    if (continuation.isActive) continuation.resumeWithException(TelegramException("这一条没有缓存完。"))
                },
            )
            continuation.invokeOnCancellation {
                current.send(TdApi.CancelDownloadFile(fileId, false), { _ -> }, { _ -> })
            }
        }
    }

    private suspend fun awaitReady() {
        start()
        if (phaseFlow.value != TelegramPhase.Ready) {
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
                if (file.id == liveFileId && file.expectedSize > 0) {
                    val done = file.local?.downloadedSize ?: 0
                    progress?.invoke("正在缓存 ${(done * 100 / file.expectedSize).coerceIn(0, 100)}%")
                }
            }
        }
    }

    private fun onAuthorization(state: TdApi.AuthorizationState) {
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
                phaseFlow.value = TelegramPhase.Ready
            }
            is TdApi.AuthorizationStateLoggingOut,
            is TdApi.AuthorizationStateClosing,
            -> phaseFlow.value = TelegramPhase.LoggingOut
            is TdApi.AuthorizationStateClosed -> {
                client = null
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
            "1.7.0",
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

    companion object {
        @Volatile private var instance: TelegramClient? = null

        fun get(context: Context): TelegramClient {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: TelegramClient(context.applicationContext).also { instance = it }
            }
        }
    }
}
