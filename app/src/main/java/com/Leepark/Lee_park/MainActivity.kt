package com.Leepark.Lee_park

import com.holyvideo.app.R

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.Surface
import android.view.SurfaceControl
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.core.app.ActivityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.pichillilorenzo.flutter_inappwebview_android.InAppWebViewFlutterPlugin
import io.flutter.embedding.android.FlutterFragmentActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.embedding.engine.FlutterJNI
import io.flutter.plugin.common.MethodChannel

/**
 * Native hooks used by lib/ui/platform.dart: FLAG_SECURE, volume-key paging in the reader and
 * plain system notifications (library updates) without an extra plugin, and the preferred
 * display refresh rate (many 90/120/144 Hz phones keep apps at 60 Hz unless they ask).
 *
 * HolyVideo 的 Compose 页不改窗口模式，ColorOS 按应用的高刷新设置给主进程 120Hz。
 * 这一页不是启动 Activity，又跑在 :leepark 进程里，系统不会自动给满。
 */
class MainActivity : FlutterFragmentActivity() {
    private var channel: MethodChannel? = null
    private var leeParkHttp: LeeParkHttp? = null
    private var mediaRemuxer: MediaRemuxer? = null
    private var interceptVolume = false
    private var launchPayload: String? = null
    private var videoBrightness: Float? = null
    private var videoFullscreen = false
    private var videoKeepNavigationBar = false
    private var readerImmersive = false
    private val videoOrientation by lazy { VideoOrientation(this) }
    private var downloadsChannel: MethodChannel? = null
    private var videoSystemUi: VideoSystemUi? = null
    private val pendingNotificationPermission = mutableListOf<MethodChannel.Result>()

    private data class VideoSystemUi(val visibleTypes: Int, val behavior: Int, val lightNavigation: Boolean)

    /** Requested refresh rate in Hz; 0 = the highest the display offers at the current resolution. */
    private var refreshRate = 0.0
    private var appliedModeId = Int.MIN_VALUE
    private var appliedRate = -1f
    private var flutterAlignedHz = -1f
    private var engineReady = false
    private var loggedModes = false
    private var loggedSurfaceHz = -1f
    private var displayListenerRegistered = false
    private var applyingRefresh = false
    /** onStart 到 onStop 之间才投票。后台清掉 Surface 票，避免停手后还钉着高刷。 */
    private var acceptingFrameRate = false
    /** true = FIXED_SOURCE（默认）；false = AT_LEAST，方便真机对比。 */
    private var fixedSourceFrameRate = true
    private var refreshRangeLookupDone = false
    private var refreshRangeFields: Pair<java.lang.reflect.Field, java.lang.reflect.Field>? = null
    private var watchedDecor: View? = null
    private val hookedSurfaces = java.util.Collections.newSetFromMap(java.util.WeakHashMap<SurfaceView, Boolean>())
    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) = pushSurfaceFrameRate(holder)
        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = pushSurfaceFrameRate(holder)
        override fun surfaceDestroyed(holder: SurfaceHolder) {
            surfaceViewFor(holder)?.let { clearSurfaceVote(it) }
        }
    }
    private val decorLayoutListener = android.view.ViewTreeObserver.OnGlobalLayoutListener { bindFlutterSurfaces() }
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            if (applyingRefresh) return
            val refresh = currentDisplay()?.refreshRate
            if (!acceptingFrameRate) {
                Log.i(TAG, "displayChanged id=$displayId refresh=$refresh ignored")
                return
            }
            // 分辨率或模式被系统改掉时马上再钉一次，不等下一次滑动才爬回来。
            Log.i(TAG, "displayChanged id=$displayId refresh=$refresh reapply")
            applyRefreshRate()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 窗口在 attach 之后就存在。先写高刷新，再让 FlutterFragmentActivity 换主题、建容器。
        // 这时还不能碰 decorView，否则会用启动主题提前装上窗口。
        // 引擎要到 onStart 里的 Fragment 事务才创建，所以这里还来得及。
        applyRefreshRate(includeSurfaces = false)
        super.onCreate(savedInstanceState)
        // setTheme 可能清掉上面的 attributes，引擎仍未创建，再写一次。
        applyRefreshRate()
        registerDisplayListener()
        ensureSurfaceWatch()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        applyRefreshRate()
    }

    override fun onStart() {
        acceptingFrameRate = true
        applyRefreshRate()
        super.onStart()
        applyRefreshRate()
        ensureSurfaceWatch()
    }

    override fun onStop() {
        acceptingFrameRate = false
        clearFrameRateVotes()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        applyRefreshRate()
        ensureSurfaceWatch()
    }

    override fun onPostResume() {
        super.onPostResume()
        videoOrientation.resume()
        if (videoFullscreen || readerImmersive) hideVideoSystemBars()
    }

    override fun onPause() {
        videoOrientation.pause()
        // Keep the fullscreen preference, but release the window while backgrounded.
        restoreVideoSystemBars(clear = false)
        resetVideoBrightness()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyRefreshRate()
            ensureSurfaceWatch()
        }
        if (hasFocus && (videoFullscreen || readerImmersive)) hideVideoSystemBars()
    }

    /**
     * API 30+ 的 Activity.display 在窗口挂上显示器之前是空的。
     * super.onCreate 之前要退回 defaultDisplay，否则第一次请求会直接跳过。
     */
    @Suppress("DEPRECATION")
    private fun currentDisplay(): Display? {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                display?.let { return it }
            } catch (_: Throwable) {
            }
        }
        return try {
            windowManager.defaultDisplay
        } catch (_: Throwable) {
            null
        }
    }

    /** Modes with the current resolution (switching resolution would recreate surfaces). */
    private fun sameSizeModes(): List<Display.Mode> {
        if (Build.VERSION.SDK_INT < 23) return emptyList()
        val d = currentDisplay() ?: return emptyList()
        val cur = d.mode
        return d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
    }

    private fun listedModes(): List<RefreshMode> {
        val d = currentDisplay() ?: return emptyList()
        if (Build.VERSION.SDK_INT < 23) return emptyList()
        return d.supportedModes.map { RefreshMode(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate) }
    }

    private fun applyRefreshRate(includeSurfaces: Boolean = true) {
        if (Build.VERSION.SDK_INT < 23 || applyingRefresh) return
        applyingRefresh = true
        try {
            val display = currentDisplay() ?: return
            val modes = listedModes()
            if (!loggedModes && modes.isNotEmpty()) {
                loggedModes = true
                Log.i(TAG, "modes " + modes.joinToString { "#${it.id} ${it.width}x${it.height}@${it.refreshRate}" })
            }
            val current = display.mode
            val target = pickRefreshMode(modes, current.physicalWidth, current.physicalHeight, refreshRate) ?: return
            val attrs = window.attributes
            pinHiddenRefreshRange(attrs, target.refreshRate)
            var boostChanged = false
            if (Build.VERSION.SDK_INT >= 35) {
                boostChanged = !attrs.frameRateBoostOnTouchEnabled || attrs.isFrameRatePowerSavingsBalanced
                attrs.setFrameRateBoostOnTouchEnabled(true)
                attrs.setFrameRatePowerSavingsBalanced(false)
            }
            val unchanged = !boostChanged &&
                attrs.preferredDisplayModeId == target.id &&
                sameRefreshHz(attrs.preferredRefreshRate, target.refreshRate) &&
                appliedModeId == target.id
            if (!unchanged) {
                attrs.preferredDisplayModeId = target.id
                attrs.preferredRefreshRate = target.refreshRate
                window.attributes = attrs
                appliedModeId = target.id
                appliedRate = target.refreshRate
                Log.i(
                    TAG,
                    "strategy=${frameRateStrategyLabel()} window ${target.refreshRate}Hz mode=${target.id} " +
                        "${target.width}x${target.height} displayNow=${display.refreshRate} requested=$refreshRate",
                )
                Handler(Looper.getMainLooper()).post {
                    Log.i(TAG, "displayAfter=${currentDisplay()?.refreshRate} window=${appliedRate}")
                }
            } else if (appliedRate < 0f) {
                appliedRate = target.refreshRate
            }
            alignFlutterVsync(target.refreshRate)
            if (includeSurfaces) bindFlutterSurfaces()
        } catch (error: Throwable) {
            Log.w(TAG, "applyRefreshRate failed", error)
        } finally {
            applyingRefresh = false
        }
    }

    /** 部分厂商仍读这两个未公开字段。公开 SDK 没有时记一次然后跳过。 */
    private fun pinHiddenRefreshRange(attrs: WindowManager.LayoutParams, hz: Float) {
        if (Build.VERSION.SDK_INT < 31) return
        if (!refreshRangeLookupDone) {
            refreshRangeLookupDone = true
            refreshRangeFields = findRefreshRangeFields(attrs.javaClass)
        }
        val fields = refreshRangeFields ?: return
        try {
            fields.first.setFloat(attrs, hz)
            fields.second.setFloat(attrs, hz)
        } catch (error: Throwable) {
            refreshRangeFields = null
            Log.w(TAG, "refresh range not pinned", error)
        }
    }

    private fun findRefreshRangeFields(start: Class<*>): Pair<java.lang.reflect.Field, java.lang.reflect.Field>? {
        var type: Class<*>? = start
        while (type != null && type != Any::class.java) {
            try {
                val min = type.getDeclaredField("preferredMinDisplayRefreshRate")
                val max = type.getDeclaredField("preferredMaxDisplayRefreshRate")
                min.isAccessible = true
                max.isAccessible = true
                return min to max
            } catch (_: NoSuchFieldException) {
                type = type.superclass
            } catch (error: Throwable) {
                Log.w(TAG, "refresh range unavailable", error)
                return null
            }
        }
        return null
    }

    /**
     * Flutter 3.47 在 API 29+ 用 NDK Choreographer，帧预算仍看 g_refresh_rate_（默认 60）。
     * Java 注释写 API 30+ 会忽略 setRefreshRateFPS，这条路径实际上还在用。
     * 库加载前调用只改静态字段，所以等引擎起来再写。
     */
    private fun alignFlutterVsync(hz: Float) {
        if (!engineReady || hz <= 1f || sameRefreshHz(flutterAlignedHz, hz)) return
        try {
            FlutterJNI().setRefreshRateFPS(hz)
            flutterAlignedHz = hz
            Log.i(TAG, "flutter vsync ${hz}Hz")
        } catch (error: Throwable) {
            Log.w(TAG, "flutter vsync not aligned", error)
        }
    }

    private fun registerDisplayListener() {
        if (displayListenerRegistered) return
        val manager = getSystemService(DisplayManager::class.java) ?: return
        manager.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        displayListenerRegistered = true
    }

    private fun ensureSurfaceWatch() {
        val decor = window?.decorView ?: return
        if (watchedDecor !== decor) {
            watchedDecor?.viewTreeObserver?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(decorLayoutListener)
            watchedDecor = decor
            decor.viewTreeObserver.addOnGlobalLayoutListener(decorLayoutListener)
        }
        decor.post { bindFlutterSurfaces() }
    }

    private fun bindFlutterSurfaces() {
        val decor = window?.decorView ?: return
        val hz = appliedRate
        if (hz > 1f) requestViewFrameRate(decor, hz)
        walkForSurfaces(decor, hz)
    }

    private fun walkForSurfaces(view: View, hz: Float) {
        if (hz > 1f && (view is SurfaceView || view.javaClass.name.contains("Flutter"))) {
            requestViewFrameRate(view, hz)
        }
        if (view is SurfaceView && hookedSurfaces.add(view)) {
            view.holder.addCallback(surfaceCallback)
            pushSurfaceFrameRate(view.holder, hz)
        } else if (view is SurfaceView) {
            pushSurfaceFrameRate(view.holder, hz)
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) walkForSurfaces(view.getChildAt(index), hz)
        }
    }

    private fun requestViewFrameRate(view: View, hz: Float) {
        if (Build.VERSION.SDK_INT < 35 || hz <= 1f) return
        try {
            if (!sameRefreshHz(view.requestedFrameRate, hz)) view.setRequestedFrameRate(hz)
        } catch (error: Throwable) {
            Log.w(TAG, "setRequestedFrameRate failed", error)
        }
    }


    private fun frameRateCompatibility(): Int =
        if (fixedSourceFrameRate) Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE
        else Surface.FRAME_RATE_COMPATIBILITY_AT_LEAST

    private fun frameRateStrategyLabel(): String =
        if (fixedSourceFrameRate) "fixed-source" else "at-least"

    /**
     * 前台把 Surface 和 SurfaceControl 都投成固定源。
     * AT_LEAST 只表示“至少这么高”，ColorOS 停手后仍会降到 60，下一滑再爬。
     * FIXED_SOURCE 表示内容就按这个帧率出，不跟着省电策略漂。
     * 设置里选手动 60Hz 时，这里钉的就是 60，不会强行拉回最高档。
     */
    private fun pushSurfaceFrameRate(holder: SurfaceHolder, hz: Float = appliedRate) {
        if (!acceptingFrameRate || Build.VERSION.SDK_INT < 30 || hz <= 1f) return
        val surface = holder.surface ?: return
        if (!surface.isValid) return
        val view = surfaceViewFor(holder)
        try {
            val compatibility = frameRateCompatibility()
            if (Build.VERSION.SDK_INT >= 31) {
                surface.setFrameRate(
                    hz,
                    compatibility,
                    Surface.CHANGE_FRAME_RATE_ALWAYS,
                )
            } else {
                surface.setFrameRate(hz, compatibility)
            }
            val controlVoted = view?.let { voteSurfaceControl(it, hz) } == true
            if (!sameRefreshHz(loggedSurfaceHz, hz)) {
                loggedSurfaceHz = hz
                Log.i(TAG, "strategy=${frameRateStrategyLabel()} surface ${hz}Hz control=$controlVoted")
            }
        } catch (error: Throwable) {
            Log.w(TAG, "surface setFrameRate failed", error)
        }
    }

    /** API 34+ 的 SurfaceView 才能拿到 SurfaceControl。票合并进这一帧后马上关掉事务。 */
    private fun voteSurfaceControl(view: SurfaceView, hz: Float): Boolean {
        if (Build.VERSION.SDK_INT < 34 || hz <= 1f) return false
        val control = view.surfaceControl ?: return false
        if (!control.isValid) return false
        val transaction = SurfaceControl.Transaction()
        return try {
            transaction.setFrameRate(
                control,
                hz,
                frameRateCompatibility(),
                Surface.CHANGE_FRAME_RATE_ALWAYS,
            )
            view.applyTransactionToFrame(transaction)
            true
        } catch (error: Throwable) {
            Log.w(TAG, "surfaceControl setFrameRate failed", error)
            false
        } finally {
            transaction.close()
        }
    }

    private fun surfaceViewFor(holder: SurfaceHolder): SurfaceView? =
        hookedSurfaces.firstOrNull { it.holder === holder }

    /** 离开前台就撤票，让系统可以降刷新。回到前台再由 onStart 重新钉上。 */
    private fun clearFrameRateVotes() {
        val decor = try {
            window?.decorView
        } catch (_: Throwable) {
            null
        } ?: return
        clearFrameRateTree(decor)
        loggedSurfaceHz = -1f
        Log.i(TAG, "strategy=clear")
    }

    private fun clearFrameRateTree(view: View) {
        if (view is SurfaceView) clearSurfaceVote(view)
        if (Build.VERSION.SDK_INT >= 35) {
            runCatching { view.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE) }
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) clearFrameRateTree(view.getChildAt(index))
        }
    }

    private fun clearSurfaceVote(view: SurfaceView) {
        val surface = view.holder.surface
        if (surface != null && surface.isValid && Build.VERSION.SDK_INT >= 30) {
            runCatching {
                if (Build.VERSION.SDK_INT >= 34) {
                    surface.clearFrameRate()
                } else if (Build.VERSION.SDK_INT >= 31) {
                    surface.setFrameRate(
                        0f,
                        Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                        Surface.CHANGE_FRAME_RATE_ALWAYS,
                    )
                } else {
                    surface.setFrameRate(0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
                }
            }
        }
        if (Build.VERSION.SDK_INT < 34) return
        val control = view.surfaceControl ?: return
        if (!control.isValid) return
        val transaction = SurfaceControl.Transaction()
        try {
            transaction.clearFrameRate(control)
            view.applyTransactionToFrame(transaction)
        } catch (error: Throwable) {
            Log.w(TAG, "strategy=clear failed", error)
        } finally {
            transaction.close()
        }
    }

    /**
     * 1.7.151 曾缓存 FlutterEngine 供二次进入复用，但退出后再进会在插件/channel
     * 二次附着上崩溃。这里改回随 Activity 销毁引擎，再进秘密基地冷启动，避免崩。
     */
    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        engineReady = true
        flutterAlignedHz = -1f
        applyRefreshRate()
        super.configureFlutterEngine(flutterEngine)
        leeParkHttp?.dispose()
        leeParkHttp = LeeParkHttp(flutterEngine.dartExecutor.binaryMessenger)
        DownloadService.setEventListener { method -> downloadsChannel?.invokeMethod(method, null) }
        downloadsChannel = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "Lee_park/downloads").also { channel ->
            channel.setMethodCallHandler { call, result ->
                if (call.method == "progress") {
                    val value = call.argument<Number>("value")?.toDouble()
                    if (value != null && !value.isFinite()) {
                        result.error("ARGUMENT", null, null)
                    } else {
                        DownloadService.progress(value)
                        result.success(null)
                    }
                    return@setMethodCallHandler
                }
                if (call.method != "update") {
                    result.notImplemented()
                    return@setMethodCallHandler
                }
                val count = call.argument<Int>("count")
                val title = call.argument<String>("title")
                val text = call.argument<String>("text")
                if (count == null || count < 0 || title == null || text == null) {
                    result.error("ARGUMENT", null, null)
                    return@setMethodCallHandler
                }
                DownloadService.update(applicationContext, count, title, text) { error ->
                    if (error == null) result.success(null) else result.error(error, null, null)
                }
            }
        }
        mediaRemuxer?.shutdown()
        mediaRemuxer = MediaRemuxer(applicationContext, flutterEngine.dartExecutor.binaryMessenger)
        launchPayload = intent?.getStringExtra(EXTRA_PAYLOAD)
        val webVideoProfiles = WebVideoProfiles(flutterEngine)
        val webGameProfiles = WebGameProfiles(flutterEngine)
        val browserChallengeInput = BrowserChallengeInput { id ->
            val plugin = flutterEngine.plugins.get(InAppWebViewFlutterPlugin::class.java) as? InAppWebViewFlutterPlugin
            plugin?.headlessInAppWebViewManager?.webViews?.get(id)?.flutterWebView?.webView
                ?: webVideoProfiles.challengeView(id)
                ?: webGameProfiles.challengeView(id)
        }
        channel = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "Lee_park/platform").also {
            it.setMethodCallHandler { call, result ->
                when (call.method) {
                    "startVoicePlayback" -> {
                        val args = call.arguments as? Map<*, *>
                        val id = args?.get("id") as? String
                        val text = args?.get("text") as? String
                        if (id.isNullOrBlank() || text.isNullOrBlank()) result.success(false)
                        else VoicePlaybackService.start(applicationContext, id, text,
                            args["play"] as? String ?: text, args["pause"] as? String ?: text,
                            { ok -> result.success(ok) }) { action ->
                            channel?.invokeMethod("voiceControl", mapOf("id" to id, "action" to action))
                        }
                    }
                    "stopVoicePlayback" -> {
                        val id = call.arguments as? String
                        if (id != null) VoicePlaybackService.stop(applicationContext, id)
                        result.success(null)
                    }
                    "updateVoicePlayback" -> {
                        val args = call.arguments as? Map<*, *>
                        val id = args?.get("id") as? String
                        val playing = args?.get("playing") as? Boolean
                        if (id != null && playing != null) VoicePlaybackService.setPlaying(id, playing, args["available"] == true)
                        result.success(null)
                    }
                    "clickBrowserChallenge" -> browserChallengeInput.click(call.arguments as? Map<*, *>, result)
                    "readCrashDiagnostics" -> NativeCrashLog.read(applicationContext) { entries, error ->
                        runOnUiThread {
                            if (error == null) result.success(entries)
                            else result.error("NATIVE_DIAGNOSTICS", "NATIVE_DIAGNOSTICS", null)
                        }
                    }
                    "isolateWebVideo" -> {
                        try {
                            val args = call.arguments
                            val id = (args as? Map<*, *>)?.get("id") as? String ?: args as? String
                            val profile = (args as? Map<*, *>)?.get("profile") as? String
                            result.success(id != null && webVideoProfiles.isolate(id, profile))
                        } catch (_: Exception) { result.success(false) }
                    }
                    "attachWebGame" -> {
                        val args = call.arguments as? Map<*, *>
                        val id = args?.get("id") as? String
                        val key = args?.get("key") as? String
                        result.success(id != null && key != null && webGameProfiles.attach(id, key))
                    }
                    "releaseWebGame" -> {
                        try {
                            webGameProfiles.release(call.arguments as String)
                            result.success(null)
                        } catch (_: Exception) { result.error("WEB_GAME", "WEB_GAME", null) }
                    }
                    "sendWebGameKey" -> {
                        val args = call.arguments as? Map<*, *>
                        val id = args?.get("id") as? String
                        val code = args?.get("code") as? String
                        val down = args?.get("down") as? Boolean
                        val ctrl = args?.get("ctrl") == true
                        result.success(id != null && code != null && down != null && webGameProfiles.sendKey(id, code, down, ctrl))
                    }
                    "releaseWebVideo" -> {
                        try {
                            webVideoProfiles.release(call.arguments as String)
                            result.success(null)
                        } catch (_: Exception) { result.error("WEB_VIDEO", "WEB_VIDEO", null) }
                    }
                    "getHostTheme" -> result.success(LeeParkThemeSnapshot.read(applicationContext))
                    "getHostAppearance" -> result.success(LeeParkThemeSnapshot.readMap(applicationContext))
                    "claimSourceEngine" -> SubscriptionJob.claim(result)
                    "scheduleSubscriptions" -> {
                        try {
                            SubscriptionJob.schedule(this, (call.arguments as Number).toInt())
                            result.success(null)
                        } catch (_: Exception) { result.error("SCHEDULE", "SCHEDULE", null) }
                    }
                    "notifyChecked" -> {
                        try { result.success(SubscriptionNotifications.send(this, call.arguments as Map<*, *>)) }
                        catch (_: Exception) { result.success(false) }
                    }
                    "appUpdateAbis" -> result.success(Build.SUPPORTED_ABIS.toList())
                    "appUpdatePermission" -> {
                        try {
                            AppInstaller(this).openPermission()
                            result.success(null)
                        } catch (_: Exception) { result.error("UPDATE_PERMISSION", "UPDATE_PERMISSION", null) }
                    }
                    "appUpdateInstall" -> {
                        try {
                            val args = call.arguments as Map<*, *>
                            result.success(AppInstaller(this).install(args["path"] as String, args["version"] as String))
                        } catch (_: Exception) { result.error("UPDATE_INSTALL", "UPDATE_INSTALL", null) }
                    }
                    "terminateSourceRenderer" -> {
                        val id = call.arguments as? String
                        val plugin = flutterEngine.plugins.get(InAppWebViewFlutterPlugin::class.java) as? InAppWebViewFlutterPlugin
                        val view = plugin?.headlessInAppWebViewManager?.webViews?.get(id)?.flutterWebView?.webView
                        val terminated = view != null &&
                            WebViewFeature.isFeatureSupported(WebViewFeature.WEB_VIEW_RENDERER_TERMINATE) &&
                            WebViewCompat.getWebViewRenderProcess(view)?.terminate() == true
                        result.success(terminated)
                    }
                    "setSecure" -> {
                        if (call.arguments == true) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        result.success(null)
                    }
                    "setWebViewProxy" -> WebViewProxy.apply(call.arguments, result)
                    "interceptVolume" -> {
                        interceptVolume = call.arguments == true
                        result.success(null)
                    }
                    "videoLevels" -> {
                        val override = window.attributes.screenBrightness
                        val brightness = if (override >= 0) override.toDouble() else
                            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255.0
                        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        result.success(mapOf(
                            "brightness" to brightness.coerceIn(0.0, 1.0),
                            "volume" to audio.getStreamVolume(AudioManager.STREAM_MUSIC).toDouble() / max
                        ))
                    }
                    "setVideoBrightness" -> {
                        val attrs = window.attributes
                        if (videoBrightness == null) videoBrightness = attrs.screenBrightness
                        attrs.screenBrightness = (call.arguments as Number).toFloat().coerceIn(0f, 1f)
                        window.attributes = attrs
                        result.success(null)
                    }
                    "setVideoVolume" -> {
                        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                        val level = (call.arguments as Number).toDouble().coerceIn(0.0, 1.0)
                        val target = Math.round(level * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).toInt()
                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                        result.success(null)
                    }
                    "resetVideoBrightness" -> {
                        resetVideoBrightness()
                        result.success(null)
                    }
                    "setVideoFullscreen" -> {
                        try {
                            val args = call.arguments as Map<*, *>
                            videoFullscreen = args["enabled"] == true
                            videoKeepNavigationBar = args["keepNavigationBar"] == true
                            if (videoFullscreen) videoOrientation.start(args["landscape"] == true)
                            else videoOrientation.stop()
                            if (videoFullscreen || readerImmersive) hideVideoSystemBars()
                            else restoreVideoSystemBars(clear = true)
                            result.success(null)
                        } catch (error: Exception) {
                            videoFullscreen = false
                            videoOrientation.stop()
                            if (!readerImmersive) runCatching { restoreVideoSystemBars(clear = true) }
                            result.error("SYSTEM_UI", error.message, null)
                        }
                    }
                    "setSystemBarsHidden" -> {
                        try {
                            readerImmersive = call.arguments == true
                            if (videoFullscreen || readerImmersive) hideVideoSystemBars()
                            else restoreVideoSystemBars(clear = true)
                            result.success(null)
                        } catch (error: Exception) {
                            readerImmersive = false
                            if (!videoFullscreen) runCatching { restoreVideoSystemBars(clear = true) }
                            result.error("SYSTEM_UI", error.message, null)
                        }
                    }
                    "notify" -> {
                        notify(call.arguments as Map<*, *>)
                        result.success(null)
                    }
                    "cancelNotification" -> {
                        manager().cancel((call.arguments as Number).toInt())
                        result.success(null)
                    }
                    "requestNotificationPermission" -> requestNotificationPermission(result)
                    "refreshRates" -> result.success(
                        sameSizeModes().map { Math.round(it.refreshRate).toInt() }.distinct().sorted()
                    )
                    "currentRefreshRate" -> result.success(currentDisplay()?.refreshRate?.toDouble() ?: 60.0)
                    "setRefreshRate" -> {
                        refreshRate = (call.arguments as? Number)?.toDouble() ?: 0.0
                        applyRefreshRate()
                        result.success(null)
                    }
                    "setFrameRateStrategy" -> {
                        val name = call.arguments as? String
                        fixedSourceFrameRate = name != "atLeast"
                        loggedSurfaceHz = -1f
                        applyRefreshRate()
                        result.success(null)
                    }
                    "takeLaunchPayload" -> {
                        result.success(launchPayload)
                        launchPayload = null
                    }
                    else -> result.notImplemented()
                }
            }
        }
        SubscriptionJob.foreground = channel
    }

    override fun cleanUpFlutterEngine(flutterEngine: FlutterEngine) {
        engineReady = false
        flutterAlignedHz = -1f
        leeParkHttp?.dispose()
        leeParkHttp = null
        DownloadService.detach()
        downloadsChannel?.setMethodCallHandler(null)
        downloadsChannel = null
        if (SubscriptionJob.foreground === channel) SubscriptionJob.foreground = null
        mediaRemuxer?.shutdown()
        mediaRemuxer = null
        super.cleanUpFlutterEngine(flutterEngine)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_PAYLOAD)?.let { channel?.invokeMethod("notificationTap", it) }
    }

    private fun resetVideoBrightness() {
        val original = videoBrightness ?: return
        val attrs = window.attributes
        attrs.screenBrightness = original
        window.attributes = attrs
        videoBrightness = null
    }

    private fun hideVideoSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (videoSystemUi == null) {
            val insets = ViewCompat.getRootWindowInsets(window.decorView)
            var visibleTypes = 0
            if (insets?.isVisible(WindowInsetsCompat.Type.statusBars()) != false) visibleTypes = visibleTypes or WindowInsetsCompat.Type.statusBars()
            if (insets?.isVisible(WindowInsetsCompat.Type.navigationBars()) != false) visibleTypes = visibleTypes or WindowInsetsCompat.Type.navigationBars()
            if (insets?.isVisible(WindowInsetsCompat.Type.captionBar()) == true) visibleTypes = visibleTypes or WindowInsetsCompat.Type.captionBar()
            videoSystemUi = VideoSystemUi(visibleTypes, controller.systemBarsBehavior, controller.isAppearanceLightNavigationBars)
        }
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (videoFullscreen && videoKeepNavigationBar) {
            controller.hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.captionBar())
            controller.isAppearanceLightNavigationBars = false
            controller.show(WindowInsetsCompat.Type.navigationBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun restoreVideoSystemBars(clear: Boolean) {
        val original = videoSystemUi ?: return
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val hiddenTypes = WindowInsetsCompat.Type.systemBars() and original.visibleTypes.inv()
        controller.systemBarsBehavior = original.behavior
        controller.isAppearanceLightNavigationBars = original.lightNavigation
        if (original.visibleTypes != 0) controller.show(original.visibleTypes)
        if (hiddenTypes != 0) controller.hide(hiddenTypes)
        if (clear) videoSystemUi = null
    }

    override fun onDestroy() {
        if (displayListenerRegistered) {
            getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(displayListener)
            displayListenerRegistered = false
        }
        watchedDecor?.viewTreeObserver?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(decorLayoutListener)
        watchedDecor = null
        val pending = pendingNotificationPermission.toList()
        pendingNotificationPermission.clear()
        pending.forEach { it.success(false) }
        VoicePlaybackService.stopAll(applicationContext)
        videoFullscreen = false
        readerImmersive = false
        videoOrientation.stop()
        restoreVideoSystemBars(clear = true)
        resetVideoBrightness()
        super.onDestroy()
    }

    private fun manager() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun requestNotificationPermission(result: MethodChannel.Result) {
        if (Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            result.success(true)
            return
        }
        val first = pendingNotificationPermission.isEmpty()
        pendingNotificationPermission.add(result)
        if (first) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_NOTIFICATION_PERMISSION
            )
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_NOTIFICATION_PERMISSION) {
            val granted = Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            val callbacks = pendingNotificationPermission.toList()
            pendingNotificationPermission.clear()
            callbacks.forEach { it.success(granted) }
        }
    }

    private fun notify(args: Map<*, *>) {
        val id = (args["id"] as Number).toInt()
        val channelId = args["channel"] as? String ?: "library"
        if (Build.VERSION.SDK_INT >= 26) {
            val name = args["channelName"] as? String ?: "书库更新"
            val importance = if (args["ongoing"] == true) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_DEFAULT
            manager().createNotificationChannel(NotificationChannel(channelId, name, importance))
        }
        val open = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            (args["payload"] as? String)?.let { putExtra(EXTRA_PAYLOAD, it) }
        }
        val pending = PendingIntent.getActivity(this, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        builder
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle(args["title"] as? String ?: "")
            .setContentText(args["text"] as? String ?: "")
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(pending)
            .setOngoing(args["ongoing"] == true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(args["ongoing"] != true)
        val max = (args["max"] as? Number)?.toInt() ?: 0
        if (max > 0) builder.setProgress(max, (args["progress"] as? Number)?.toInt() ?: 0, false)
        (args["text"] as? String)?.let { builder.setStyle(Notification.BigTextStyle().bigText(it)) }
        manager().notify(id, builder.build())
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (interceptVolume && (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP)) {
            channel?.invokeMethod("volumeKey", if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) 1 else -1)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (interceptVolume && (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP)) return true
        val handled = super.onKeyUp(keyCode, event)
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            channel?.invokeMethod("mediaVolume", audio.getStreamVolume(AudioManager.STREAM_MUSIC).toDouble() / max)
        }
        return handled
    }

    companion object {
        const val EXTRA_PAYLOAD = "park_payload"
        private const val REQUEST_NOTIFICATION_PERMISSION = 7001
        private const val TAG = "LeeParkRefresh"
    }
}
