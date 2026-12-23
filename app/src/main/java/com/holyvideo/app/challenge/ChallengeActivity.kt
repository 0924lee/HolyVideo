package com.holyvideo.app.challenge

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import com.holyvideo.app.cms.CmsUrls
import com.holyvideo.app.plugin.PluginChallengeSniffer
import com.holyvideo.app.ui.compose.GroupedSurface
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.SyncSystemBars
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

enum class ChallengeStage(val note: String) {
    Opening("正在打开站点的验证页…"),
    Waiting("请在下方页面里完成验证。通过后会自动回到刚才的位置继续加载。"),
    Checking("正在确认验证结果…"),
    NotYet("还没有通过。请先完成页面里的验证。"),
}

/**
 * Shows the site's own check page. The user answers it; the app never fills, clicks or
 * reads anything on that page. Passing is decided by asking the same stack for the page.
 */
class ChallengeActivity : AppCompatActivity() {
    private var page: WebView? = null
    private var shown: ChallengeTicket? = null
    private var challengeSeen = false
    private var confirming: Job? = null
    private val stage = mutableStateOf(ChallengeStage.Opening)
    private val site = mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val coordinator = ChallengeCenter.coordinator
        if (coordinator == null) {
            finish()
            return
        }
        val view = try {
            buildPage()
        } catch (_: Exception) {
            coordinator.current()?.let { coordinator.cancel(it.id) }
            finish()
            return
        }
        page = view
        enableEdgeToEdge()
        onBackPressedDispatcher.addCallback(this) { cancelShown() }
        setContent {
            HolyTheme {
                com.holyvideo.app.ui.compose.HostLocalization(
                    com.holyvideo.app.leepark.ParkLanguage.selected(this),
                ) {
                SyncSystemBars()
                ChallengeScreen(
                    site = site.value,
                    stage = stage.value,
                    page = view,
                    onCancel = ::cancelShown,
                    onReload = { shown?.let { view.loadUrl(it.pageUrl) } },
                    onDone = { confirm(auto = false) },
                )
                }
            }
        }
        lifecycleScope.launch {
            coordinator.tickets.collect { tickets ->
                val next = tickets.firstOrNull()
                when {
                    next == null -> finish()
                    next.id != shown?.id -> show(next)
                }
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) shown?.let { ChallengeCenter.coordinator?.cancel(it.id) }
        page?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            view.stopLoading()
            view.destroy()
        }
        page = null
        CookieManager.getInstance().flush()
        super.onDestroy()
    }

    private fun show(ticket: ChallengeTicket) {
        confirming?.cancel()
        shown = ticket
        site.value = CmsUrls.host(ticket.origin)
        stage.value = ChallengeStage.Opening
        challengeSeen = false
        page?.loadUrl(ticket.pageUrl)
    }

    private fun cancelShown() {
        val ticket = shown
        if (ticket == null) finish() else ChallengeCenter.coordinator?.cancel(ticket.id)
    }

    private fun confirm(auto: Boolean) {
        val ticket = shown ?: return
        val coordinator = ChallengeCenter.coordinator ?: return
        if (confirming?.isActive == true) return
        stage.value = ChallengeStage.Checking
        confirming = lifecycleScope.launch {
            val passed = coordinator.confirm(ticket.id)
            if (!passed && shown?.id == ticket.id) {
                stage.value = if (auto) ChallengeStage.Waiting else ChallengeStage.NotYet
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildPage(): WebView {
        val view = WebView(this)
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.settings.allowFileAccess = false
        view.settings.allowContentAccess = false
        view.settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        view.settings.setSupportMultipleWindows(false)
        CookieManager.getInstance().setAcceptCookie(true)
        // The check widget runs in a frame served by the check provider.
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                return !request.url.scheme.equals("https", ignoreCase = true)
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                challengeSeen = false
                if (confirming?.isActive != true) stage.value = ChallengeStage.Opening
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse,
            ) {
                if (!request.isForMainFrame) return
                val headers = errorResponse.responseHeaders.orEmpty()
                if (PluginChallengeSniffer.challengedHeaders(errorResponse.statusCode, headers)) challengeSeen = true
            }

            override fun onPageFinished(view: WebView, url: String?) {
                val ticket = shown ?: return
                if (challengeSeen || CmsUrls.origin(url.orEmpty()) != ticket.origin) {
                    if (confirming?.isActive != true) stage.value = ChallengeStage.Waiting
                    return
                }
                confirm(auto = true)
            }
        }
        return view
    }
}

@Composable
private fun ChallengeScreen(
    site: String,
    stage: ChallengeStage,
    page: WebView,
    onCancel: () -> Unit,
    onReload: () -> Unit,
    onDone: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Column(
        Modifier
            .fillMaxSize()
            .background(GroupedSurface.page(colors))
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text("安全验证", style = styles.title2, color = colors.onSurface)
            Text(
                if (site.isBlank()) "站点要求先确认你是真人。" else "$site 要求先确认你是真人。",
                style = styles.body2,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                stage.note,
                style = styles.footnote1,
                color = if (stage == ChallengeStage.NotYet) colors.error else colors.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StageButton("取消", onCancel, Modifier.weight(1f))
                StageButton("重新载入", onReload, Modifier.weight(1f))
                StageButton("我已完成", onDone, Modifier.weight(1f), primary = true, enabled = stage != ChallengeStage.Checking)
            }
        }
        AndroidView(factory = { page }, modifier = Modifier.weight(1f).fillMaxWidth())
    }
}

@Composable
private fun StageButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = if (primary) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors(),
    ) {
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
