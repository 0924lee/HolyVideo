package com.holyvideo.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.data.ImportFile
import com.holyvideo.app.telegram.TelegramAuth
import com.holyvideo.app.telegram.TelegramChatChoice
import com.holyvideo.app.telegram.TelegramClient
import com.holyvideo.app.telegram.TelegramException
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
    val status: String = "",
    val phase: TelegramPhase = TelegramPhase.NeedCredentials,
    val primary: String = "继续",
    val canPlay: Boolean = false,
    val showCancel: Boolean = false,
    val pendingJoin: String = "",
)

class TelegramCollectViewModel(app: Application) : AndroidViewModel(app) {
    private val graph get() = getApplication<HolyVideoApp>()
    private val client = TelegramClient.get(app)
    private val _ui = MutableStateFlow(TelegramCollectUi())
    val ui: StateFlow<TelegramCollectUi> = _ui.asStateFlow()
    private var job: Job? = null
    private var catalogId: String? = null
    private var allowJoin = false

    init {
        viewModelScope.launch {
            client.phase.collect { phase ->
                _ui.update {
                    it.copy(
                        phase = phase,
                        status = if (it.running) it.status else TelegramAuth.prompt(phase),
                        primary = primaryFor(phase, it.running),
                    )
                }
            }
        }
        viewModelScope.launch {
            runCatching { client.start() }.onFailure { error ->
                _ui.update { it.copy(status = error.message ?: "Telegram 没有启动。") }
            }
        }
    }

    fun catalogId(): String? = catalogId

    fun saveApi(apiId: String, apiHash: String) {
        launch {
            client.saveCredentials(apiId.trim().toIntOrNull() ?: 0, apiHash)
            _ui.update { it.copy(status = TelegramAuth.prompt(client.phase.value)) }
        }
    }

    fun submitSecret(value: String) {
        launch { client.submit(value) }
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
        launch {
            client.logout()
            catalogId = null
            _ui.update { it.copy(canPlay = false, status = "已退出，这台手机上的 Telegram 会话已删除。") }
        }
    }

    fun forgetApi() {
        launch {
            client.forgetCredentials()
            _ui.update { it.copy(canPlay = false, status = "已清除本机的 api_id、api_hash 和会话。") }
        }
    }

    suspend fun channels(): List<TelegramChatChoice> = client.joinedChannels()

    private fun read(target: String) {
        job?.cancel()
        job = viewModelScope.launch {
            _ui.update { it.copy(running = true, showCancel = true, canPlay = false, status = "开始读取", primary = "读取中") }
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
                            primary = primaryFor(client.phase.value, false),
                        )
                    }
                    return@launch
                }
                if (outcome.kept == 0) {
                    _ui.update { it.copy(running = false, showCancel = false, status = outcome.message, primary = primaryFor(client.phase.value, false)) }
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
                        primary = primaryFor(client.phase.value, false),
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

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: TelegramException) {
                _ui.update { it.copy(status = error.message ?: "没有完成。") }
            } catch (_: Exception) {
                _ui.update { it.copy(status = "没有完成。") }
            }
        }
    }

    private fun primaryFor(phase: TelegramPhase, running: Boolean): String {
        if (running) return "读取中"
        return when (phase) {
            TelegramPhase.NeedCredentials -> "保存密钥"
            TelegramPhase.Ready -> "读取频道"
            else -> "提交"
        }
    }
}
