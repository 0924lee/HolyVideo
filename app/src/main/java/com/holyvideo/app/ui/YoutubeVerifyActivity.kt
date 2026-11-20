package com.holyvideo.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.holyvideo.app.databinding.ActivityYoutubeVerifyBinding
import com.holyvideo.app.youtube.YoutubeChallenge
import com.holyvideo.app.youtube.YoutubeHandoff
import com.holyvideo.app.youtube.YoutubeLinks
import com.holyvideo.app.youtube.YoutubeSession
import com.holyvideo.app.youtube.YoutubeSessionStore
import com.holyvideo.app.youtube.YoutubeTokenPage

class YoutubeVerifyActivity : AppCompatActivity() {
    private lateinit var binding: ActivityYoutubeVerifyBinding
    private var tokenPage: YoutubeTokenPage? = null
    private var finished = false
    private var completing = false
    private var openingTarget = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityYoutubeVerifyBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }
        val pageUrl = YoutubeLinks.verificationPage(intent.getStringExtra(EXTRA_URL).orEmpty())
        if (!pageUrl.startsWith("http")) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        val videoId = intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty()
            .ifBlank { YoutubeLinks.videoIdOf(pageUrl).orEmpty() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = cancel()
        })
        binding.backButton.setOnClickListener { cancel() }
        binding.cancel.setOnClickListener { cancel() }
        binding.done.setOnClickListener { complete() }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(binding.page, true)
        binding.page.settings.javaScriptEnabled = true
        binding.page.settings.domStorageEnabled = true
        binding.page.settings.userAgentString = com.holyvideo.app.youtube.YoutubePlaybackRequest.WEB_USER_AGENT
        binding.page.webViewClient = object : WebViewClient() {
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (!request.isForMainFrame || finished) return
                binding.status.text = "这个页面有一次加载错误。如果已经看完确认，点「完成」会继续读取。取消不会改目录。"
            }
        }
        binding.page.loadUrl(pageUrl)
        tokenPage = YoutubeTokenPage(this) { result ->
            if (!finished && !completing && result != null) YoutubeSession.commit(null, result)
            if (!finished && !completing) {
                binding.status.text = if (result == null) {
                    "自动的网页令牌没有生成。如果页面里还有 YouTube 的确认，完成后点「完成」。取消不会改目录。"
                } else {
                    "网页令牌已准备好。如果页面里还有确认，完成后点「完成」。"
                }
            }
        }.also { it.start(videoId) }
    }

    private fun complete() {
        if (finished || completing) return
        completing = true
        binding.done.isEnabled = false
        val videoId = intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty()
            .ifBlank { YoutubeLinks.videoIdOf(intent.getStringExtra(EXTRA_URL).orEmpty()).orEmpty() }
        val target = YoutubeHandoff.watchToOpen(binding.page.url, videoId)
        if (target != null) {
            openingTarget = true
            binding.status.text = "正在打开这条视频，再把登录交给读取。"
            binding.page.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    if (!openingTarget || finished) return
                    if (YoutubeLinks.videoIdOf(url) != videoId && YoutubeLinks.videoIdOf(view.url.orEmpty()) != videoId) return
                    openingTarget = false
                    captureAndMint(videoId)
                }
            }
            binding.page.postDelayed({
                if (!openingTarget || finished) return@postDelayed
                openingTarget = false
                captureAndMint(videoId)
            }, 12_000L)
            binding.page.loadUrl(target)
            return
        }
        captureAndMint(videoId)
    }

    private fun captureAndMint(videoId: String, attempt: Int = 0) {
        if (finished) return
        binding.status.text = "正在把这次登录交给读取。"
        binding.page.evaluateJavascript(YoutubeHandoff.PAGE_JS) { raw ->
            if (finished) return@evaluateJavascript
            val page = YoutubeHandoff.pageContext(raw)
            val visitor = page.visitor
            if (visitor.isBlank() && attempt < 1) {
                binding.page.postDelayed({ captureAndMint(videoId, attempt + 1) }, 800L)
                return@evaluateJavascript
            }
            val manager = CookieManager.getInstance()
            runCatching { manager.flush() }
            val cookies = YoutubeChallenge.cookiesForSession { url ->
                runCatching { manager.getCookie(url) }.getOrNull()
            }
            YoutubeSession.beginConfirmedSession(cookies)
            YoutubeSession.noteWatchPage(page.clientVersion, page.signatureTimestamp)
            tokenPage?.close()
            tokenPage = null
            tokenPage = YoutubeTokenPage(this) { mint ->
                if (!finished && mint != null) YoutubeSession.commit(null, mint)
                runCatching {
                    YoutubeSessionStore(applicationContext).save(
                        YoutubeSession.cookie(),
                        YoutubeSession.visitorData(),
                    )
                }
                succeed()
            }.also { it.start(videoId, visitor) }
        }
    }

    private fun succeed() {
        if (finished) return
        finished = true
        setResult(
            RESULT_OK,
            Intent().putExtra(EXTRA_CATALOG_ID, intent.getStringExtra(EXTRA_CATALOG_ID).orEmpty()),
        )
        finish()
    }

    private fun cancel() {
        if (finished) return
        finished = true
        setResult(RESULT_CANCELED)
        finish()
    }

    override fun onDestroy() {
        tokenPage?.close()
        tokenPage = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_VIDEO_ID = "videoId"
        const val EXTRA_CATALOG_ID = "catalogId"

        fun intent(context: Context, url: String, videoId: String, catalogId: String = ""): Intent =
            Intent(context, YoutubeVerifyActivity::class.java)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_VIDEO_ID, videoId)
                .putExtra(EXTRA_CATALOG_ID, catalogId)
    }
}
