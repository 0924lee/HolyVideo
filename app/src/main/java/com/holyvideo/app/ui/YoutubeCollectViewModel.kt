package com.holyvideo.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.data.ImportFile
import com.holyvideo.app.youtube.YoutubeChallenge
import com.holyvideo.app.youtube.YoutubeEngine
import com.holyvideo.app.youtube.YoutubeHandoff
import com.holyvideo.app.youtube.YoutubeException
import com.holyvideo.app.youtube.YoutubeLinks
import com.holyvideo.app.youtube.YoutubeSession
import com.holyvideo.app.youtube.YoutubeVerifyFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class YoutubeCollectUi(
    val running: Boolean = false,
    val status: String = "",
    val done: Boolean = false,
    val verifyUrl: String? = null,
)

class YoutubeCollectViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app as HolyVideoApp
    private val _ui = MutableStateFlow(YoutubeCollectUi())
    val ui: StateFlow<YoutubeCollectUi> = _ui.asStateFlow()
    private var job: Job? = null
    private var catalogId: String? = null
    private var offeredVerification = false
    private var resumeStarted = false
    private var pendingRaw: String = ""

    fun start(raw: String) {
        offeredVerification = false
        resumeStarted = false
        begin(raw, afterVerification = false)
    }

    fun retryAfterVerification() {
        if (pendingRaw.isBlank()) return
        resumeStarted = true
        val videoId = YoutubeLinks.videoIdOf(pendingRaw).orEmpty()
        if (!YoutubeHandoff.canExtract(
                YoutubeSession.cookie(),
                YoutubeSession.visitorData(),
                videoId,
                YoutubeSession.playerPot(videoId),
            )
        ) {
            val note = YoutubeHandoff.statusAfterMint(YoutubeHandoff.lastOutcome)
                .ifBlank { YoutubeHandoff.TOKEN_MISSING }
            _ui.update { it.copy(running = false, verifyUrl = null, status = note) }
            return
        }
        begin(pendingRaw, afterVerification = true)
    }

    fun verificationCancelled() {
        if (resumeStarted) return
        job?.cancel()
        _ui.update { it.copy(running = false, verifyUrl = null, status = YoutubeChallenge.CANCELLED) }
    }

    fun noteVerificationLaunched() {
        _ui.update { it.copy(verifyUrl = null) }
    }

    fun noteYoutubeForgotten() {
        if (_ui.value.running) return
        _ui.update { it.copy(status = "已忘记这台手机上保存的 YouTube 登录。目录没有改。") }
    }

    private fun begin(raw: String, afterVerification: Boolean) {
        if (_ui.value.running) return
        pendingRaw = raw
        job?.cancel()
        job = viewModelScope.launch {
            val attempt = coroutineContext.job
            catalogId = null
            _ui.update { it.copy(running = true, done = false, verifyUrl = null, status = "开始读取") }
            try {
                val outcome = withContext(Dispatchers.IO) {
                    YoutubeEngine.collect(raw, shouldContinue = { YoutubeVerifyFlow.shouldContinue(attempt.isActive) }) { line ->
                        _ui.update { it.copy(status = line) }
                    }
                }
                if (!outcome.complete && outcome.json.contains(""""posts":[]""")) {
                    _ui.update { it.copy(running = false, status = outcome.message) }
                    return@launch
                }
                val parsedEmpty = outcome.json.contains(""""posts":[]""")
                if (parsedEmpty) {
                    _ui.update {
                        it.copy(running = false, status = "这次没有公开视频。${outcome.message}")
                    }
                    return@launch
                }
                val summary = graph.repository.import(
                    listOf(ImportFile("youtube.json", outcome.json.toByteArray(Charsets.UTF_8))),
                )
                catalogId = summary.catalogIds.lastOrNull()
                catalogId?.let { graph.settings.setCatalog(it) }
                val partial = if (outcome.complete) "" else "\n还没读到结尾，所以只保存了这次拿到的视频。之后更新如果仍然读不完，不会清掉这些。"
                _ui.update {
                    it.copy(
                        running = false,
                        done = catalogId != null,
                        status = "已加入目录。\n${outcome.message}${summary.message()}$partial",
                    )
                }
            } catch (error: CancellationException) {
                _ui.update { it.copy(running = false, status = "已取消，没有写入目录。") }
            } catch (error: YoutubeException) {
                if (error.needsVerification && !afterVerification && !offeredVerification) {
                    offeredVerification = true
                    val page = YoutubeLinks.verificationPage(raw)
                    _ui.update {
                        it.copy(
                            running = false,
                            verifyUrl = page.ifBlank { null },
                            status = error.message ?: "需要验证",
                        )
                    }
                    return@launch
                }
                _ui.update {
                    it.copy(
                        running = false,
                        verifyUrl = null,
                        status = YoutubeVerifyFlow.statusAfterAttempt(
                            afterVerification,
                            error,
                            sessionAttached = YoutubeHandoff.canExtract(
                                YoutubeSession.cookie(),
                                YoutubeSession.visitorData(),
                                YoutubeLinks.videoIdOf(pendingRaw).orEmpty(),
                                YoutubeSession.playerPot(YoutubeLinks.videoIdOf(pendingRaw).orEmpty()),
                            ),
                        ),
                    )
                }
            } catch (error: Exception) {
                _ui.update { it.copy(running = false, status = "没有生成：${YoutubeEngine.redact(error.message ?: "未知错误")}") }
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    fun catalogId(): String? = catalogId
}
