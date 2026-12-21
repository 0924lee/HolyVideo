package com.holyvideo.app.leepark

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.CookieManagerCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.park_ffi.SiteDocumentSession
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.resume

/**
 * 可见站点文档/登录/人工验证页的纯逻辑（可在 JVM 单测验证）。
 * 对应上游 `SiteDocumentPage.kt` 与 `ManualSiteReader.kt` 中的域名/挑战/localStorage 规则。
 */
object SiteDocumentLogic {
    private val loginCaptchaDomains = listOf(
        "challenges.cloudflare.com",
        "google.com",
        "recaptcha.net",
        "hcaptcha.com",
        "newassets.hcaptcha.com",
        "gstatic.com",
    )

    fun isLoginChallenge(status: Int, headers: Map<String, String>?): Boolean =
        status in setOf(403, 429, 503) && headers?.any { (name, value) ->
            name.equals("cf-mitigated", ignoreCase = true) &&
                value.trim().equals("challenge", ignoreCase = true)
        } == true

    /** 挑战/验证码 iframe/CDN 子资源放行（主框架不放行）。 */
    fun challengeAllowedSubresource(raw: String, login: Boolean): Boolean = runCatching {
        val uri = java.net.URI(raw)
        if (!uri.scheme.equals("https", true) || uri.rawUserInfo != null || uri.port !in listOf(-1, 443)) return@runCatching false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return@runCatching false
        if (login) {
            loginCaptchaDomains.any { host == it || host.endsWith(".$it") }
        } else {
            host == "challenges.cloudflare.com"
        }
    }.getOrDefault(false)

    private fun publicHttpsHost(uri: java.net.URI): String? {
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (!uri.scheme.equals("https", true) || uri.rawUserInfo != null || uri.port !in listOf(-1, 443)) return null
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".localhost") || host.contains(':')) return null
        if (host.all { it.isDigit() || it == '.' }) return null
        return host
    }

    /** 与上游 allowedSiteDocument 一致：匹配 loginDomains（支持 *.domain 仅一级子域）。 */
    fun allowedWithLoginDomains(raw: String, domains: List<String>): Boolean = runCatching {
        if (domains.isEmpty()) return@runCatching false
        val uri = java.net.URI(raw)
        val host = publicHttpsHost(uri) ?: return@runCatching false
        if ('.' !in host) return@runCatching false
        domains.any { domain ->
            val d = domain.trim().removePrefix("*.").lowercase(Locale.ROOT)
            if (d.isEmpty()) false
            else if (domain.trim().startsWith("*.")) {
                host.endsWith(".$d") && '.' !in host.dropLast(d.length + 1)
            } else host == d || host.endsWith(".$d")
        }
    }.getOrDefault(false)

    /** 在页面同源前提下读取登录 localStorage 键值（最多 256KB/项）。 */
    fun loginStorageScript(origin: String, keys: List<String>): String = """
        (() => {
            if (location.origin !== ${JSONObject.quote(origin)}) return null;
            return ${JSONArray(keys)}.map(key => {
                const value = localStorage.getItem(key);
                return value && value.length <= 262144 ? value : null;
            });
        })()
    """.trimIndent()

    fun parseLoginStorage(raw: String?, keys: List<String>): Map<String, String> {
        if (raw.isNullOrBlank() || raw == "null" || keys.isEmpty()) return emptyMap()
        val value = runCatching { JSONTokener(raw).nextValue() }.getOrNull() ?: return emptyMap()
        val array = when (value) {
            is JSONArray -> value
            is String -> runCatching { JSONArray(value) }.getOrNull()
            else -> null
        } ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        keys.forEachIndexed { index, key ->
            val item = if (index < array.length()) array.opt(index) else null
            if (item is String && item.isNotBlank()) out[key] = item
        }
        return out
    }

    /** 回退解析 CookieManager.getCookie 的 `name=value; name2=value2` 格式。 */
    fun parseCookiePairs(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(';').map { it.trim() }.filter { '=' in it && it.substringBefore('=').isNotBlank() }
    }

    fun hashProfile(source: String): String =
        MessageDigest.getInstance("SHA-256").digest(source.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(20)
}

private suspend fun WebView.evaluateScript(script: String): String? = suspendCancellableCoroutine { cont ->
    evaluateJavascript(script) { value -> if (cont.isActive) cont.resume(value) }
}

private fun WebView.cookieManagerCompat(): CookieManager = runCatching {
    if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
        WebViewCompat.getProfile(this).cookieManager
    } else CookieManager.getInstance()
}.getOrElse { CookieManager.getInstance() }

private fun WebView.siteSessionCookies(address: String): List<String> {
    val host = runCatching { java.net.URI(address).host }.getOrNull() ?: return emptyList()
    val manager = cookieManagerCompat()
    val info = runCatching { CookieManagerCompat.getCookieInfo(manager, address) }.getOrNull()
    if (!info.isNullOrEmpty()) {
        return info.map { header ->
            // Chromium 对 host-only cookie 会写入无前导点的 Domain；恢复为主机范围。
            header.split(';').filterIndexed { index, field ->
                val hostOnlyDomain = field.substringBefore('=').trim().equals("domain", ignoreCase = true) &&
                    field.substringAfter('=', "").trim().equals(host, ignoreCase = true)
                index == 0 || !hostOnlyDomain
            }.joinToString(";")
        }
    }
    return SiteDocumentLogic.parseCookiePairs(runCatching { manager.getCookie(address) }.getOrNull())
}

private suspend fun extractLoginStorage(view: WebView, address: String, keys: List<String>): Map<String, String> {
    val host = runCatching { java.net.URI(address).host?.lowercase(Locale.ROOT) }.getOrNull() ?: return emptyMap()
    val origin = "https://$host"
    val raw = view.evaluateScript(SiteDocumentLogic.loginStorageScript(origin, keys))
    val currentHost = runCatching { java.net.URI(view.url.orEmpty()).host?.lowercase(Locale.ROOT) }.getOrNull()
    if (currentHost != host) return emptyMap()
    return SiteDocumentLogic.parseLoginStorage(raw, keys)
}

@Composable
fun SiteDocumentScreen(
    runtime: LeeParkRuntime,
    source: String,
    address: String,
    login: Boolean,
    title: String,
    onBack: () -> Unit,
    onCompleted: () -> Unit = onBack,
) {
    SiteDocumentContent(
        runtime = runtime,
        source = source,
        address = address,
        login = login,
        title = title,
        verification = false,
        onBack = onBack,
        onCompleted = onCompleted,
    )
}

/**
 * 可见全屏站点文档页（WebView）。支持三类用途：
 * 1) 登录：`siteDocument(source, loginUrl, login=true)`，完成后读取 localStorage/cookies 并调用
 *    `finishLogin` / `confirmWebLogin` 写回隔离会话；
 * 2) 人工验证：传入 `obtainSession = { manualRead.session(req) }` 且 `verification=true`，
 *    完成后检查 `verificationCookiesReady` 并调用 `finishVerification`；
 * 3) 普通站点页面浏览：`siteDocument(source, homepage, login=false)`，只隔离展示与拦截。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SiteDocumentContent(
    runtime: LeeParkRuntime,
    source: String,
    address: String,
    login: Boolean,
    title: String,
    verification: Boolean = false,
    obtainSession: (suspend () -> SiteDocumentSession)? = null,
    onBack: () -> Unit,
    onCompleted: () -> Unit = onBack,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var attempt by remember { mutableIntStateOf(0) }
    var session by remember { mutableStateOf<SiteDocumentSession?>(null) }
    var sessionLoading by remember { mutableStateOf(true) }
    var sessionError by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var loginDomains by remember { mutableStateOf<List<String>>(emptyList()) }
    var mainView by remember { mutableStateOf<WebView?>(null) }
    var popupView by remember { mutableStateOf<WebView?>(null) }
    var customView by remember { mutableStateOf<View?>(null) }
    var customCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var currentPage by remember { mutableStateOf(address) }
    var pageTitle by remember { mutableStateOf(title) }
    val profileName = remember(source) { "park_doc_" + SiteDocumentLogic.hashProfile(source) }

    fun closePopup() {
        val pv = popupView ?: return
        popupView = null
        runCatching { pv.stopLoading() }
        runCatching { pv.destroy() }
        loaded = mainView?.url?.let { it.isNotBlank() } ?: false
        failure = false
        notice = null
    }

    fun clearCustomView() {
        val v = customView
        if (v != null) (v.parent as? ViewGroup)?.removeView(v)
        customView = null
        customCallback = null
    }

    BackHandler {
        when {
            customView != null -> {
                val cb = customCallback
                clearCustomView()
                runCatching { cb?.onCustomViewHidden() }
            }
            popupView != null -> closePopup()
            mainView?.canGoBack() == true -> mainView?.goBack()
            else -> onBack()
        }
    }

    LaunchedEffect(source, address, login) {
        loginDomains = withContext(Dispatchers.IO) {
            runCatching {
                val manifest = JSONObject(runtime.sourceManifestJson(source))
                val arr = manifest.optJSONObject("account")?.optJSONArray("loginDomains") ?: JSONArray()
                (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { d -> d.isNotBlank() } }
            }.getOrDefault(emptyList())
        }
    }

    LaunchedEffect(source, address, attempt) {
        sessionLoading = true
        sessionError = null
        try {
            val acquired = withContext(Dispatchers.IO) {
                val provider = obtainSession
                if (provider != null) provider()
                else runtime.withRequest { req -> runtime.source.siteDocument(source, address, login, req) }
            }
            session = acquired
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            session = null
            sessionError = sourceErrorText(t)
        } finally {
            sessionLoading = false
        }
    }

    // 会话对象随 attempt 更换或页面离开时关闭（释放 Rust 侧隔离窗口）。
    DisposableEffect(session) {
        val owned = session
        onDispose { runCatching { owned?.close() } }
    }

    DisposableEffect(Unit) {
        onDispose { clearCustomView() }
    }

    val grant = session

    fun siteUrlAllowed(raw: String): Boolean {
        val g = grant ?: return false
        if (runCatching { g.allows(raw) }.getOrDefault(false)) return true
        return login && SiteDocumentLogic.allowedWithLoginDomains(raw, loginDomains)
    }

    fun configure(view: WebView, child: Boolean, current: SiteDocumentSession?) {
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(login)
            javaScriptCanOpenWindowsAutomatically = false
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            runCatching { WebViewCompat.setProfile(view, profileName) }
        }
        // 登录窗口仅允许第三方验证/SSO Cookie；普通站点窗口保持隔离。
        runCatching { view.cookieManagerCompat().setAcceptThirdPartyCookies(view, login) }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                val raw = request.url.toString()
                if (request.isForMainFrame && siteUrlAllowed(raw)) return false
                if (!request.isForMainFrame && SiteDocumentLogic.challengeAllowedSubresource(raw, login)) return false
                if (siteUrlAllowed(raw)) return false
                if (request.isForMainFrame) notice = "已拦截未授权的站点跳转：${request.url.host.orEmpty()}"
                return true
            }

            override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse? {
                val raw = request.url.toString()
                val challenge = !request.isForMainFrame && SiteDocumentLogic.challengeAllowedSubresource(raw, login)
                val allowed = challenge || siteUrlAllowed(raw)
                if (allowed) return null
                return WebResourceResponse(
                    "text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)),
                )
            }

            override fun onPageStarted(v: WebView, url: String?, favicon: Bitmap?) {
                if (child && url == "about:blank") return
                if (url != null && !siteUrlAllowed(url)) {
                    v.stopLoading()
                    return
                }
                if (!child) {
                    loaded = false
                    failure = false
                }
                if (url != null) {
                    currentPage = url
                    if (child) notice = null
                }
            }

            override fun onPageFinished(v: WebView, url: String?) {
                val target = url ?: return
                if (child || popupView == null) {
                    if (siteUrlAllowed(target)) {
                        currentPage = target
                        loaded = true
                        failure = false
                    }
                }
                if (!child) {
                    pageTitle = v.title?.takeIf { it.isNotBlank() } ?: title
                }
            }

            override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    loaded = false
                    failure = true
                }
            }

            override fun onReceivedHttpError(v: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (!request.isForMainFrame) return
                if (login && SiteDocumentLogic.isLoginChallenge(response.statusCode, response.responseHeaders)) {
                    // 交互式挑战页保持可见，不当作加载失败，也不视为完成。
                    notice = "站点要求完成人机验证，请按页面提示操作后点击完成"
                    loaded = false
                } else if (response.statusCode >= 400) {
                    loaded = false
                    failure = true
                }
            }

            override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (!child) {
                    loaded = false
                    failure = true
                }
                return true
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                request.deny()
            }

            override fun onCreateWindow(v: WebView, dialog: Boolean, gesture: Boolean, result: Message): Boolean {
                if (!login || !gesture || child || popupView != null) return false
                if (!siteUrlAllowed(v.url.orEmpty())) return false
                val transport = result.obj as? WebView.WebViewTransport ?: return false
                val next = WebView(context)
                configure(next, true, current)
                popupView = next
                transport.webView = next
                result.sendToTarget()
                notice = null
                return true
            }

            override fun onCloseWindow(v: WebView) {
                if (v === popupView) closePopup()
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                clearCustomView()
                customView = view
                customCallback = callback
            }

            override fun onHideCustomView() {
                clearCustomView()
            }
        }
        // 保留引用，避免内联对象被回收；同时保证主/子 WebView 的 Cookie 同步到所选 profile。
        if (!child) mainView = view
    }

    LaunchedEffect(mainView, grant) {
        val view = mainView ?: return@LaunchedEffect
        val current = grant ?: return@LaunchedEffect
        try {
            current.userAgent()?.takeIf { it.isNotBlank() }?.let { view.settings.userAgentString = it }
            val manager = view.cookieManagerCompat()
            val cookies = withContext(Dispatchers.IO) { current.forWebview() }
            for (row in cookies) {
                runCatching { manager.setCookie(row.address, row.header) }
            }
            runCatching { manager.flush() }
            val headers = withContext(Dispatchers.IO) { current.requestHeaders() }
            if (current.active()) {
                view.loadUrl(address, headers)
            } else {
                failure = true
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            sessionError = sourceErrorText(t)
        }
    }

    fun finishInteraction() {
        if (checking || !loaded) return
        val view = popupView ?: mainView ?: return
        val current = grant ?: return
        val actual = runCatching { view.url }.getOrNull()?.takeIf { it.isNotBlank() } ?: currentPage
        if (!siteUrlAllowed(actual)) {
            notice = "当前页面不在允许的站点域名范围内"
            return
        }
        checking = true
        notice = null
        scope.launch {
            try {
                val cookies = withContext(Dispatchers.IO) { view.siteSessionCookies(actual) }
                val ua = runCatching { view.settings.userAgentString }.getOrNull().orEmpty().ifBlank { "Mozilla/5.0" }
                if (verification) {
                    val ready = withContext(Dispatchers.IO) {
                        runCatching { current.verificationCookiesReady(actual, cookies) }.getOrDefault(false)
                    }
                    if (!ready) {
                        notice = "尚未检测到验证完成：请确认页面已通过验证（必要 Cookie 未就绪）后重试"
                        return@launch
                    }
                    withContext(Dispatchers.IO) { current.finishVerification(actual, cookies, ua) }
                    runCatching {
                        withContext(Dispatchers.IO) {
                            runtime.withRequest { req -> runtime.source.siteAccount(source, req) }
                        }
                    }
                    onCompleted()
                } else if (login) {
                    val keys = withContext(Dispatchers.IO) {
                        runCatching { current.loginStorageKeys(actual) }.getOrDefault(emptyList())
                    }
                    val values = if (keys.isNotEmpty()) {
                        withContext(Dispatchers.IO) { extractLoginStorage(view, actual, keys) }
                    } else emptyMap()
                    // 先把 WebView Cookie 同步进隔离会话：优先 finishLogin，失败时回退 finishVerification。
                    var synced = false
                    runCatching {
                        withContext(Dispatchers.IO) { current.finishLogin(actual, cookies) }
                    }.onSuccess { synced = true }
                    if (!synced) {
                        runCatching {
                            withContext(Dispatchers.IO) { current.finishVerification(actual, cookies, ua) }
                        }.onSuccess { synced = true }
                    }
                    if (!synced) throw IllegalStateException("登录 Cookie 同步失败，请刷新页面后重试")
                    val loggedIn = if (keys.isNotEmpty() && values.isNotEmpty()) {
                        withContext(Dispatchers.IO) {
                            runtime.withRequest { req -> current.confirmWebLogin(actual, values, req) }
                        }
                    } else {
                        withContext(Dispatchers.IO) {
                            runtime.withRequest { req -> runtime.source.siteAccount(source, req).loggedIn }
                        }
                    }
                    if (loggedIn) {
                        onCompleted()
                    } else {
                        notice = "尚未识别到登录：请确认网页已登录原站账号后点击完成；如有验证提示请先完成验证"
                    }
                } else {
                    notice = "当前为站点页面浏览模式（未要求登录或写回会话）；可刷新查看页面内容"
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                notice = "处理失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                checking = false
            }
        }
    }

    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { ParkIcon("back", colors.onSurface, Modifier.size(22.dp)) }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(
                    pageTitle.ifBlank { title.ifBlank { "站点页面" } },
                    color = colors.onSurface,
                    style = MiuixTheme.textStyles.title4,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when {
                        login -> "网页登录 · 登录会话保存在本机隔离站点分区"
                        verification -> "人工验证 · 完成后将同步站点 Cookie 并重试"
                        else -> "站点页面浏览"
                    },
                    color = colors.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ParkTextButton(
                "刷新",
                {
                    if (failure) attempt++
                    else {
                        loaded = false
                        failure = false
                        (popupView ?: mainView)?.reload()
                    }
                },
                enabled = !checking && grant != null,
            )
            if (login || verification) {
                ParkTextButton(
                    if (checking) "检查中…" else "完成",
                    { finishInteraction() },
                    enabled = loaded && !checking && !failure && grant != null,
                )
            }
            ParkTextButton("关闭", onBack)
        }
        notice?.let {
            Text(
                it,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp)).background(colors.secondaryContainer).padding(8.dp),
                color = colors.onSecondaryContainer,
                style = MiuixTheme.textStyles.footnote1,
            )
        }
        when {
            sessionError != null -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    sessionError ?: "站点会话创建失败",
                    color = colors.error,
                    style = MiuixTheme.textStyles.body1,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    ParkButton("重试", { attempt++ }, Modifier.height(42.dp))
                    ParkButton("返回", onBack, Modifier.height(42.dp), primary = false)
                }
            }
            sessionLoading || grant == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在准备站点会话…", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
            }
            else -> Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                if (failure) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "站点加载失败，请检查网络后重试",
                            modifier = Modifier.weight(1f),
                            color = colors.error,
                            style = MiuixTheme.textStyles.footnote1,
                        )
                        ParkTextButton("重试", { attempt++ })
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    key(grant) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                WebView(ctx).also { view ->
                                    configure(view, false, grant)
                                    mainView = view
                                }
                            },
                            onRelease = { view ->
                                if (mainView === view) mainView = null
                                runCatching { view.stopLoading() }
                                runCatching { view.destroy() }
                            },
                        )
                    }
                    popupView?.let { popup ->
                        key(popup) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize().background(Color.White),
                                factory = { popup },
                                onRelease = { view ->
                                    if (popupView === view) popupView = null
                                    runCatching { view.stopLoading() }
                                    runCatching { view.destroy() }
                                },
                            )
                        }
                    }
                    customView?.let { embedded ->
                        AndroidView(
                            modifier = Modifier.fillMaxSize().background(Color.Black),
                            factory = { ctx -> android.widget.FrameLayout(ctx).apply { setBackgroundColor(android.graphics.Color.BLACK) } },
                            update = { container ->
                                if (embedded.parent !== container) {
                                    (embedded.parent as? ViewGroup)?.removeView(embedded)
                                    container.removeAllViews()
                                    container.addView(
                                        embedded,
                                        android.widget.FrameLayout.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            android.view.Gravity.CENTER,
                                        ),
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
