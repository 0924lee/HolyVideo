package com.holyvideo.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.data.ImportFile
import com.holyvideo.app.xcollect.AndroidXTransport
import com.holyvideo.app.xcollect.XCollectException
import com.holyvideo.app.xcollect.XCollectRequest
import com.holyvideo.app.xcollect.XCollector
import com.holyvideo.app.xcollect.XCollectCopy
import com.holyvideo.app.xcollect.XCookiePaste
import com.holyvideo.app.xcollect.XCookieStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class XCollectUi(
    val running: Boolean = false,
    val status: String = "",
    val canExport: Boolean = false,
    val canPlay: Boolean = false,
    val hasSavedLogin: Boolean = false,
    val clearPaste: Int = 0,
)

class XCollectViewModel(app: Application) : AndroidViewModel(app) {
    private val graph get() = getApplication<HolyVideoApp>()
    private val cookies = XCookieStore(app)
    private val _ui = MutableStateFlow(XCollectUi())
    val ui: StateFlow<XCollectUi> = _ui.asStateFlow()
    private var json: String = ""
    private var markdown: String = ""
    private var catalogId: String? = null
    private var account: String = ""
    private var job: Job? = null

    init {
        val saved = try {
            cookies.hasSaved()
        } catch (_: XCollectException) {
            false
        }
        if (saved) _ui.value = _ui.value.copy(hasSavedLogin = true)
    }

    fun savedHint(): String? = try {
        if (cookies.hasSaved()) XCollectCopy.saved else null
    } catch (error: XCollectException) {
        error.message
    }

    fun forget() {
        try {
            cookies.forget()
            _ui.update {
                it.copy(
                    status = "已忘记这台手机上的登录状态。",
                    hasSavedLogin = false,
                    clearPaste = it.clearPaste + 1,
                )
            }
        } catch (error: XCollectException) {
            _ui.update { it.copy(status = error.message ?: "无法清除登录状态。") }
        }
    }

    fun start(
        handle: String,
        userId: String,
        cookiePaste: String,
        authToken: String,
        ct0: String,
        remember: Boolean,
        skipReplies: Boolean,
        includeRetweets: Boolean,
        keepForeignVideos: Boolean,
        limit: Int,
    ) {
        if (_ui.value.running) return
        job?.cancel()
        job = viewModelScope.launch {
            json = ""
            markdown = ""
            catalogId = null
            _ui.update { it.copy(running = true, status = "开始读取", canExport = false, canPlay = false) }
            try {
                val session = resolveSession(cookiePaste, authToken, ct0, remember)
                val outcome = withContext(Dispatchers.IO) {
                    XCollector(AndroidXTransport()).collect(
                        XCollectRequest(
                            handle = handle,
                            userId = userId,
                            session = session,
                            includeRetweets = includeRetweets,
                            skipReplies = skipReplies,
                            keepForeignVideos = keepForeignVideos,
                            limit = limit,
                        ),
                    ) { line ->
                        _ui.update { it.copy(status = line) }
                    }
                }
                json = outcome.json
                markdown = outcome.markdown
                account = outcome.account
                if (outcome.kept == 0) {
                    _ui.update { it.copy(running = false, status = "没有可播放的原视频。\n${outcome.summary()}", canExport = false) }
                    return@launch
                }
                val summary = graph.repository.import(
                    listOf(ImportFile("${outcome.account}.json", outcome.json.toByteArray(Charsets.UTF_8))),
                )
                catalogId = summary.catalogIds.lastOrNull()
                catalogId?.let { graph.settings.setCatalog(it) }
                _ui.update {
                    it.copy(
                        running = false,
                        status = "已加入目录「${outcome.account}」。\n${outcome.summary()}\n${summary.message()}",
                        canExport = true,
                        canPlay = catalogId != null,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: XCollectException) {
                if (error.invalidatesLogin) {
                    try {
                        cookies.forget()
                    } catch (_: XCollectException) {
                        // The message below already asks for a new cookie.
                    }
                    _ui.update {
                        it.copy(
                            running = false,
                            status = error.message ?: "登录已失效。请再贴一次新的 cookie。",
                            hasSavedLogin = false,
                            clearPaste = it.clearPaste + 1,
                        )
                    }
                } else {
                    _ui.update { it.copy(running = false, status = error.message ?: "生成失败") }
                }
            } catch (error: Exception) {
                _ui.update { it.copy(running = false, status = "生成失败：${error.message ?: "未知错误"}") }
            }
        }
    }

    fun exportJson(): Pair<String, String>? = json.takeIf { it.isNotBlank() }?.let { "$account.json" to it }

    fun exportMarkdown(): Pair<String, String>? = markdown.takeIf { it.isNotBlank() }?.let { "${account}目录.md" to it }

    fun catalogId(): String? = catalogId

    private fun resolveSession(paste: String, authToken: String, ct0: String, remember: Boolean): com.holyvideo.app.xcollect.XSession {
        val saved = try {
            cookies.load()
        } catch (error: XCollectException) {
            if (paste.isBlank() && authToken.isBlank() && ct0.isBlank()) throw error
            null
        }
        val choice = XCookiePaste.choose(
            paste = paste,
            authToken = authToken,
            ct0 = ct0,
            saved = saved,
            remember = remember,
            now = java.time.Instant.now(),
        )
        choice.session.validate()
        if (choice.save) {
            try {
                cookies.save(choice.session, choice.expiresAtMillis)
                _ui.update { it.copy(hasSavedLogin = true, clearPaste = it.clearPaste + 1) }
            } catch (error: XCollectException) {
                _ui.update { it.copy(status = error.message ?: it.status) }
            }
        }
        return choice.session
    }
}
