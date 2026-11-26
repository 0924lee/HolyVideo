package com.holyvideo.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.data.ImportFile
import com.holyvideo.app.telegram.TelegramChannelList
import com.holyvideo.app.telegram.TelegramAuthGuide
import com.holyvideo.app.telegram.TelegramChatChoice
import com.holyvideo.app.telegram.TelegramClient
import com.holyvideo.app.telegram.TelegramException
import com.holyvideo.app.telegram.TelegramInput
import com.holyvideo.app.telegram.TelegramLoginGuide
import com.holyvideo.app.telegram.TelegramPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TelegramCollectUi(
    val running: Boolean = false,
    val busy: Boolean = false,
    val status: String = "",
    val failed: Boolean = false,
    val phase: TelegramPhase = TelegramPhase.NeedCredentials,
    val guide: TelegramLoginGuide = TelegramAuthGuide.credentials(),
    val canPlay: Boolean = false,
    val showCancel: Boolean = false,
    val pendingJoin: String = "",
    val hasApi: Boolean = false,
    val listingChannels: Boolean = false,
    val channels: List<TelegramChatChoice>? = null,
)

class TelegramCollectViewModel(app: Application) : AndroidViewModel(app) {
    private val graph get() = getApplication<HolyVideoApp>()
    private val client = TelegramClient.get(app)
    private val _ui = MutableStateFlow(TelegramCollectUi())
    val ui: StateFlow<TelegramCollectUi> = _ui.asStateFlow()
    private var job: Job? = null
    private var channelJob: Job? = null
    private var knownChannels: List<TelegramChatChoice> = emptyList()
    private var catalogId: String? = null
    private var allowJoin = false

    init {
        viewModelScope.launch {
            client.guide.collect { guide ->
                _ui.update { current ->
                    val moved = current.phase != guide.phase || current.guide.field != guide.field
                    current.copy(
                        phase = guide.phase,
                        guide = guide,
                        hasApi = client.hasCredentials(),
                        failed = if (moved) false else current.failed,
                        status = when {
                            current.running || current.listingChannels -> current.status
                            !moved && current.failed -> current.status
                            else -> guide.body
                        },
                    )
                }
            }
        }
        viewModelScope.launch {
            _ui.update { it.copy(busy = true) }
            runCatching { client.start() }.onFailure { error ->
                _ui.update { it.copy(failed = true, status = error.message ?: "Telegram 没有启动。") }
            }
            _ui.update { it.copy(busy = false, hasApi = client.hasCredentials()) }
        }
    }

    fun catalogId(): String? = catalogId

    fun saveApi(apiId: String, apiHash: String) {
        if (!guard()) return
        val id = apiId.trim().toIntOrNull()
        if (id == null || id <= 0 || apiHash.isBlank()) {
            fail("api_id 和 api_hash 都要填。api_id 是数字。")
            return
        }
        launchBusy {
            client.saveCredentials(id, apiHash)
        }
    }

    fun submitSecret(value: String) {
        if (!guard()) return
        val text = value.trim()
        val guide = _ui.value.guide
        if (guide.field == TelegramInput.Phone && !phoneLooksDialable(text)) {
            fail("需要国际区号，例如 +8613800138000。")
            return
        }
        if (text.isBlank()) {
            fail("这里还空着。")
            return
        }
        launchBusy { client.submit(text) }
    }

    fun resend() {
        if (!guard()) return
        if (_ui.value.guide.resendLabel == null) return
        launchBusy { client.resend() }
    }

    fun sendRecovery() {
        if (!guard()) return
        launchBusy { client.sendPasswordRecovery() }
    }

    fun retryAuthorization() {
        if (!guard()) return
        launchBusy { client.retryAuthorization() }
    }

    fun restartLogin() {
        if (!guard()) return
        launchBusy { client.logout() }
    }

    fun startRead(target: String) {
        if (_ui.value.running) return
        allowJoin = false
        read(target)
    }

    fun consumeJoin() {
        _ui.update { it.copy(pendingJoin = "") }
    }

    fun confirmJoin(target: String) {
        allowJoin = true
        read(target)
    }

    fun cancel() {
        job?.cancel()
        _ui.update { it.copy(running = false, showCancel = false, status = "已取消。没有改目录。") }
    }

    fun logout() {
        if (!guard()) return
        launchBusy {
            client.logout()
            catalogId = null
            _ui.update { it.copy(canPlay = false, failed = false, status = "已退出。这台手机上的 Telegram 会话已删除，应用密钥还在。") }
        }
    }

    fun forgetApi() {
        if (!guard()) return
        launchBusy {
            client.forgetCredentials()
            catalogId = null
            _ui.update { it.copy(canPlay = false, failed = false, status = "已清除本机的 api_id、api_hash 和会话。目录没有改。") }
        }
    }

    fun loadChannels() {
        val known = knownChannels
        if (known.isNotEmpty()) {
            _ui.update { it.copy(channels = known, listingChannels = false) }
        }
        if (!TelegramChannelList.start(channelJob?.isActive == true)) return
        channelJob = viewModelScope.launch {
            try {
                val choices = client.joinedChannels()
                knownChannels = choices
                _ui.update { current ->
                    current.copy(
                        listingChannels = false,
                        channels = choices.takeIf { found -> found.isNotEmpty() },
                        failed = false,
                        status = when {
                            current.running -> current.status
                            choices.isEmpty() -> TelegramChannelList.EMPTY
                            else -> "已列出 ${choices.size} 个频道。"
                        },
                    )
                }
            } catch (error: CancellationException) {
                _ui.update { current ->
                    current.copy(
                        listingChannels = false,
                        channels = null,
                        failed = false,
                        status = when {
                            current.running -> current.status
                            current.status == TelegramChannelList.LISTING -> current.guide.body
                            else -> current.status
                        },
                    )
                }
                throw error
            } catch (error: Exception) {
                val message = TelegramChannelList.visibleFailure(error) ?: return@launch
                _ui.update { current ->
                    val kept = knownChannels.takeIf { it.isNotEmpty() }
                    current.copy(
                        listingChannels = false,
                        channels = kept,
                        failed = !current.running,
                        status = if (current.running) current.status else message,
                    )
                }
            }
        }
    }

    fun dismissChannels() {
        _ui.update { it.copy(channels = null) }
    }

    fun cancelChannelList() {
        channelJob?.cancel()
        channelJob = null
        _ui.update { current ->
            current.copy(
                listingChannels = false,
                channels = null,
                failed = false,
                status = when {
                    current.running -> current.status
                    current.status == TelegramChannelList.LISTING -> current.guide.body
                    else -> current.status
                },
            )
        }
    }

    private fun read(target: String) {
        job?.cancel()
        job = viewModelScope.launch {
            _ui.update { it.copy(running = true, showCancel = true, canPlay = false, status = "开始读取") }
            try {
                val outcome = client.collect(target, allowJoin, { line ->
                    _ui.update { it.copy(status = line) }
                }) { coroutineContext[Job]?.isActive == true }
                if (!outcome.complete) {
                    val join = if (outcome.message.contains("确认加入")) target else ""
                    _ui.update {
                        it.copy(
                            running = false,
                            showCancel = false,
                            status = outcome.message,
                            pendingJoin = join,
                        )
                    }
                    return@launch
                }
                if (outcome.kept == 0) {
                    _ui.update { it.copy(running = false, showCancel = false, status = outcome.message) }
                    return@launch
                }
                val summary = graph.repository.import(
                    listOf(ImportFile("${outcome.title}.json", outcome.json.toByteArray(Charsets.UTF_8))),
                )
                catalogId = summary.catalogIds.lastOrNull()
                catalogId?.let { graph.settings.setCatalog(it) }
                _ui.update {
                    it.copy(
                        running = false,
                        showCancel = false,
                        canPlay = catalogId != null,
                        status = "${outcome.message}\n${summary.message()}",
                    )
                }
            } catch (error: CancellationException) {
                _ui.update { it.copy(running = false, showCancel = false, status = "已取消。没有改目录。") }
            } catch (error: TelegramException) {
                _ui.update { it.copy(running = false, showCancel = false, status = error.message ?: "没有读完。没有改目录。") }
            } catch (error: Exception) {
                _ui.update { it.copy(running = false, showCancel = false, status = "没有读完。没有改目录。") }
            }
        }
    }

    private fun guard(): Boolean = !_ui.value.busy && !_ui.value.running

    private fun fail(message: String) {
        _ui.update { it.copy(failed = true, status = message) }
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: TelegramException) {
                _ui.update { it.copy(failed = true, status = error.message ?: "没有完成。") }
            } catch (_: Exception) {
                _ui.update { it.copy(failed = true, status = "没有完成。") }
            }
        }
    }

    private fun launchBusy(block: suspend () -> Unit) {
        if (!guard()) return
        _ui.update { it.copy(busy = true, failed = false) }
        viewModelScope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: TelegramException) {
                _ui.update { it.copy(failed = true, status = error.message ?: "没有完成。") }
            } catch (_: Exception) {
                _ui.update { it.copy(failed = true, status = "没有完成。") }
            } finally {
                _ui.update { it.copy(busy = false, hasApi = client.hasCredentials()) }
            }
        }
    }

    private fun phoneLooksDialable(text: String): Boolean {
        if (!text.startsWith("+")) return false
        return text.count { it.isDigit() } >= 8
    }
}
