package com.holyvideo.app.cms

import android.content.Context
import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectBooleanValue
import com.holyvideo.app.business.expectIntValue
import com.holyvideo.app.business.expectJsonArray
import com.holyvideo.app.business.expectJsonObject
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.objBool
import com.holyvideo.app.business.objInt
import com.holyvideo.app.business.objString
import com.holyvideo.app.business.requiredField
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.plugin.PluginPlayResult
import com.holyvideo.app.plugin.PluginRepository
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.holyvideo.app.business.HostBusinessCaller

/**
 * Process-wide play-URL + media-head warm for CMS / plugin playback.
 *
 * The player Activity always cold-opens a new [CmsPlayerViewModel], so an
 * in-ViewModel map cannot carry work done on the detail page. This object is
 * the bridge: detail resolves and warms the opening window before launch;
 * [CmsPlayerViewModel.resolveLazy] / open then reuse the same entries.
 *
 * Inspired by HGhubX-style head-range preheat; implemented independently.
 */
internal object CmsPlayPreheat {
    private val resolved = ConcurrentHashMap<String, PluginPlayResult>()
    private val resolving = ConcurrentHashMap<String, CompletableDeferred<PluginPlayResult?>>()
    /** One in-flight [warmMedia] per play URL so detail auto-warm and onPlay do not double-fetch. */
    private val warming = ConcurrentHashMap<String, CompletableFuture<Unit>>()
    /**
     * URLs the live player has claimed. New warms skip these; an in-flight warm
     * still finishes but must not keep looking like open progress (see [CmsTransfer.suppressing]).
     */
    private val playerOwned = ConcurrentHashMap<String, MutableSet<Any>>()
    /**
     * Live player sessions (one token per [CmsPlayerViewModel]). CmsPlayerActivity has no
     * launchMode, so a double tap on play can stack two; claims are shared across them.
     */
    private val livePlayers = ConcurrentHashMap.newKeySet<Any>()

    fun key(
        catalogId: String,
        vodId: String,
        lineIndex: Int,
        episodeIndex: Int,
        token: String,
    ): String = "$catalogId\u0000$vodId\u0000$lineIndex\u0000$episodeIndex\u0000$token"

    fun peek(key: String): PluginPlayResult? = resolved[key]

    fun put(key: String, play: PluginPlayResult, caller: HostBusinessCaller = HostBusinessNative) {
        if (key.isBlank() || play.url.isBlank()) return
        resolved[key] = play
        rememberCacheKey(key, play.url, caller)
        while (resolved.size > 24) {
            val victim = resolved.keys.firstOrNull { it != key } ?: break
            resolved.remove(victim)
        }
    }

    internal data class CacheKeyParts(
        val catalogId: String,
        val vodId: String,
        val lineIndex: Int,
        val episodeIndex: Int,
    )

    private fun rememberCacheKey(key: String, url: String, caller: HostBusinessCaller = HostBusinessNative) {
        when (val result = caller.call("cmsPlayPreheat.parseCacheKey", buildJsonObject {
            put("key", key)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsPlayPreheat.parseCacheKey") { data ->
                    if (data is JsonNull) {
                        null
                    } else {
                        val obj = expectJsonObject(data, "cmsPlayPreheat.parseCacheKey")
                        val what = "cmsPlayPreheat.parseCacheKey"
                        CacheKeyParts(
                            catalogId = objString(obj, "catalogId", what),
                            vodId = objString(obj, "vodId", what),
                            lineIndex = objInt(obj, "lineIndex", what),
                            episodeIndex = objInt(obj, "episodeIndex", what),
                        )
                    }
                }
                if (mapped.isSuccess) {
                    mapped.getOrNull()?.let {
                        CmsPlayCacheKey.rememberEpisode(url, it.catalogId, it.vodId, it.lineIndex, it.episodeIndex, caller = caller)
                    }
                    return
                }
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        rememberCacheKeyLegacy(key, url)
    }

    internal fun rememberCacheKeyLegacy(key: String, url: String) {
        val parts = key.split('\u0000')
        if (parts.size < 5) return
        val catalogId = parts[0]
        val vodId = parts[1]
        val lineIndex = parts[2].toIntOrNull() ?: return
        val episodeIndex = parts[3].toIntOrNull() ?: return
        CmsPlayCacheKey.rememberEpisodeLegacy(url, catalogId, vodId, lineIndex, episodeIndex)
    }

    fun forget(key: String) {
        resolved.remove(key)
    }

    fun forgetSource(catalogId: String) {
        if (catalogId.isBlank()) return
        val prefix = catalogId + "\u0000"
        resolved.keys.filter { it.startsWith(prefix) }.forEach { resolved.remove(it) }
        resolving.keys.filter { it.startsWith(prefix) }.forEach { resolving.remove(it) }
        CmsPlayCacheKey.forgetSource(catalogId)
    }

    /** Guards [playerOwned] / [livePlayers] so a claim and a session end cannot interleave. */
    private val ownershipLock = Any()
    private val noPlayerSession = Any()

    /**
     * Live Exo open owns this URL — stop starting competing head-range warms.
     * Only the Exo data sources call this, never the detail page's play tap: the tap
     * also launches a warm that should be allowed to finish before Exo opens.
     *
     * The claim is recorded against every live player session (usually one).
     */
    fun playerTaking(url: String) {
        if (url.isBlank()) return
        synchronized(ownershipLock) {
            val owners = playerOwned.getOrPut(url) { ConcurrentHashMap.newKeySet<Any>() }
            if (livePlayers.isEmpty()) owners.add(noPlayerSession) else owners.addAll(livePlayers)
            while (playerOwned.size > 16) {
                val victim = playerOwned.keys.firstOrNull { it != url } ?: break
                playerOwned.remove(victim)
            }
        }
    }

    fun playerOwns(url: String): Boolean =
        url.isNotBlank() && synchronized(ownershipLock) { playerOwned.containsKey(url) }

    /** A player ViewModel was created. Pairs with [playerSessionEnded]. */
    fun playerSessionStarted(owner: Any) {
        synchronized(ownershipLock) { livePlayers.add(owner) }
    }

    /**
     * The player ViewModel is gone. Release every URL this session claimed, unless
     * another live player session also claimed the same URL.
     */
    fun playerSessionEnded(owner: Any) {
        synchronized(ownershipLock) {
            livePlayers.remove(owner)
            val iterator = playerOwned.entries.iterator()
            while (iterator.hasNext()) {
                val owners = iterator.next().value
                owners.remove(owner)
                // Claimed while no session was registered (not expected for Exo opens).
                if (livePlayers.isEmpty()) owners.remove(noPlayerSession)
                if (owners.isEmpty()) iterator.remove()
            }
        }
    }

    /**
     * Release [url] unless a live player session still claims it. Session teardown goes
     * through [playerSessionEnded]; this is for releasing one URL explicitly.
     */
    fun playerReleased(url: String) {
        if (url.isBlank()) return
        synchronized(ownershipLock) {
            val owners = playerOwned[url] ?: return
            owners.retainAll(livePlayers)
            if (owners.isEmpty()) playerOwned.remove(url, owners)
        }
    }

    /**
     * Wait until detail/onPlay warm has pinned a usable head (playlist or progressive
     * prefix) for [url], or until [timeoutMs]. First cold open used to call
     * [playerTaking] while the warm Range was still mid-body; cancel dropped the
     * incomplete window and Exo restarted with no KB/s. Prefer finishing the head.
     */
    fun awaitWarmHead(url: String, timeoutMs: Long): Boolean {
        if (url.isBlank() || timeoutMs <= 0L) return false
        if (warmHeadReady(url)) return true
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val future = warming[url]
            if (future == null) return warmHeadReady(url)
            val left = deadline - System.currentTimeMillis()
            if (left <= 0L) return warmHeadReady(url)
            try {
                future.get(minOf(left, 50L), TimeUnit.MILLISECONDS)
                return warmHeadReady(url)
            } catch (_: TimeoutException) {
                if (warmHeadReady(url)) return true
            } catch (_: Exception) {
                return warmHeadReady(url)
            }
        }
    }

    fun warmHeadReady(url: String): Boolean {
        if (url.isBlank()) return false
        if (CmsMediaHeadCache.get(url) != null) return true
        return CmsRangeCache.prefix(url, 0L, 1) != null
    }

    /**
     * Start [warmMedia] on a worker if nothing is in flight. Returns immediately so
     * [awaitWarmHead] can wait for the playlist/head without blocking on every
     * initial HLS segment.
     */
    fun kickWarmMedia(
        appContext: Context,
        apiOrigin: String,
        attachSite: Boolean,
        play: PluginPlayResult,
    ) {
        if (play.url.isBlank()) return
        if (playerOwns(play.url)) return
        val created = CompletableFuture<Unit>()
        val prior = warming.putIfAbsent(play.url, created)
        if (prior != null) return
        // Register before the worker runs so [awaitWarmHead] can join immediately.
        CompletableFuture.runAsync {
            try {
                if (playerOwns(play.url)) return@runAsync
                CmsTransfer.suppressing {
                    warmMediaUnlocked(appContext, apiOrigin, attachSite, play)
                }
            } catch (_: Exception) {
                // Detail/onPlay warm is best-effort; Exo open still proceeds.
            } finally {
                warming.remove(play.url, created)
                created.complete(Unit)
            }
        }
    }


    /**
     * Await an in-flight resolve for [key], or run [block] once and publish.
     * Callers that already hold a cached hit should use [peek] first.
     */
    suspend fun resolveOrRun(key: String, block: suspend () -> PluginPlayResult?): PluginPlayResult? {
        peek(key)?.let { return it }
        val created = CompletableDeferred<PluginPlayResult?>()
        val prior = resolving.putIfAbsent(key, created)
        if (prior != null) return prior.await()
        return try {
            val play = block()
            if (play == null || play.url.isBlank()) {
                created.complete(null)
                null
            } else {
                put(key, play)
                if (play.headers.isNotEmpty()) CmsPlayHeaders.remember(play.url, play.headers)
                created.complete(play)
                play
            }
        } catch (error: Exception) {
            created.completeExceptionally(error)
            throw error
        } finally {
            resolving.remove(key, created)
        }
    }

    /**
     * Resolve the target episode (plugin) or use the listed URL (CMS), then warm
     * CENC / HLS / progressive head bytes into the process caches.
     */
    suspend fun preheatEpisode(
        appContext: Context,
        plugins: PluginRepository,
        session: CmsPlaybackSession,
        episodeIndex: Int = session.episodeIndex,
    ) {
        val line = session.lines.getOrNull(session.lineIndex) ?: return
        val episode = line.episodes.getOrNull(episodeIndex) ?: return
        val cacheKey = key(session.catalogId, session.vodId, session.lineIndex, episodeIndex, episode.token)
        val play = if (session.lazyPlayback) {
            resolveOrRun(cacheKey) {
                val result = plugins.resolvePlay(
                    session.catalogId,
                    session.vodId,
                    episode.token.ifBlank { (episodeIndex + 1).toString() },
                    session.stream,
                )
                result.takeIf { it.url.isNotBlank() }
            }
        } else {
            val url = episode.url.trim()
            if (url.isEmpty()) null
            else {
                val listed = PluginPlayResult(url = url)
                put(cacheKey, listed)
                listed
            }
        } ?: return
        // warmMedia uses blocking OkHttp / range fetches — never leave that on Main.
        withContext(Dispatchers.IO) {
            warmMedia(
                appContext = appContext,
                apiOrigin = session.apiOrigin,
                attachSite = session.attachSite,
                play = play,
            )
        }
    }

    fun warmMedia(
        appContext: Context,
        apiOrigin: String,
        attachSite: Boolean,
        play: PluginPlayResult,
        cancelIf: () -> Boolean = { false },
    ) {
        if (play.url.isBlank()) return
        if (playerOwns(play.url) || cancelIf()) return
        val created = CompletableFuture<Unit>()
        val prior = warming.putIfAbsent(play.url, created)
        if (prior != null) {
            // Another warm for this URL is already in flight (detail auto + onPlay).
            // Do not join — waiting would keep a second coroutine parked on the same
            // 2 MiB fetch while the player is already opening.
            return
        }
        try {
            if (playerOwns(play.url) || cancelIf()) return
            // Preheat shares CmsRustls with the live player. Hide those bytes from
            // the spinner speed + open watchdog so a lingering detail warm cannot
            // look like Exo progress after [CmsPlayerActivity] has started.
            CmsTransfer.suppressing {
                warmMediaUnlocked(appContext, apiOrigin, attachSite, play, cancelIf)
            }
        } finally {
            warming.remove(play.url, created)
            created.complete(Unit)
        }
    }

    internal data class WarmHeader(val name: String, val value: String)

    internal data class WarmPlan(
        val headers: List<WarmHeader>,
        val useBrowser: Boolean,
        val mode: String,
    )

    private fun headerArray(entries: Collection<Map.Entry<String, String>>) = buildJsonArray {
        entries.forEach { (name, value) ->
            add(buildJsonObject {
                put("name", name)
                put("value", value)
            })
        }
    }

    internal fun warmPlan(play: PluginPlayResult, apiOrigin: String, attachSite: Boolean, caller: HostBusinessCaller = HostBusinessNative): WarmPlan? {
        val payload = buildJsonObject {
            put("url", play.url)
            val decrypt = play.decrypt
            put("decryptKind", if (decrypt != null) JsonPrimitive(decrypt.kind) else JsonNull)
            put("decryptKeySize", decrypt?.key?.size ?: 0)
            put("apiOrigin", apiOrigin)
            put("attachSite", attachSite)
            put("extraHeaders", headerArray(CmsPlayHeaders.extra(play.url).entries))
            put("playHeaders", headerArray(play.headers.entries))
        }
        return when (val result = caller.call("cmsPlayPreheat.planWarm", payload)) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsPlayPreheat.planWarm") { data ->
                    val obj = expectJsonObject(data, "cmsPlayPreheat.planWarm")
                    val what = "cmsPlayPreheat.planWarm"
                    val headers = expectJsonArray(requiredField(obj, "headers", what), "$what.headers")
                        .mapIndexed { index, row ->
                            val item = expectJsonObject(row, "$what.headers[$index]")
                            val rowWhat = "$what.headers[$index]"
                            WarmHeader(
                                name = objString(item, "name", rowWhat),
                                value = objString(item, "value", rowWhat),
                            )
                        }
                    val useBrowser = objBool(obj, "useBrowser", what)
                    val mode = objString(obj, "mode", what)
                    if (mode !in setOf("cenc", "hls", "hlsAndHead", "head", "skip")) {
                        invalidShape("$what.mode=$mode")
                    }
                    val decrypt = play.decrypt?.takeIf { it.isMp4Cenc && it.key.size == 16 }
                    if (decrypt != null && mode != "cenc") invalidShape("$what.mode 与解密结果不符")
                    if (decrypt == null && mode == "cenc") invalidShape("$what.mode=cenc 缺少解密参数")
                    if (useBrowser && (!attachSite || !apiOrigin.startsWith("https://"))) {
                        invalidShape("$what.useBrowser 不允许")
                    }
                    WarmPlan(headers, useBrowser, mode)
                }
                mapped.getOrNull()
            }
            is HostBusinessResult.Failure -> null
            HostBusinessResult.Unavailable -> null
        }
    }

    internal fun warmPlanLegacy(play: PluginPlayResult, apiOrigin: String, attachSite: Boolean): WarmPlan {
        val headers = linkedMapOf<String, String>()
        CmsPlayHeaders.extra(play.url).forEach { (key, value) ->
            if (key.equals("Range", true) || key.equals("Host", true)) return@forEach
            if (value.isBlank()) return@forEach
            headers[key] = value
        }
        play.headers.forEach { (key, value) ->
            if (key.equals("Range", true) || key.equals("Host", true)) return@forEach
            if (value.isBlank()) return@forEach
            headers[key] = value
        }
        val browser = attachSite &&
            apiOrigin.startsWith("https://") &&
            !CmsHeaderPolicy.forbidden(apiOrigin)
        val decrypt = play.decrypt?.takeIf { it.isMp4Cenc && it.key.size == 16 }
        val kind = CmsContentSniffer.classify(play.url)
        val http = play.url.startsWith("http://") || play.url.startsWith("https://")
        val mode = when {
            decrypt != null -> "cenc"
            kind == CmsMediaKind.Hls -> if (http) "hls" else "skip"
            kind == CmsMediaKind.Unknown -> if (http) "hlsAndHead" else "skip"
            kind == CmsMediaKind.Progressive -> if (http) "head" else "skip"
            else -> "skip"
        }
        return WarmPlan(headers.map { WarmHeader(it.key, it.value) }, browser, mode)
    }

    private fun warmMediaUnlocked(
        appContext: Context,
        apiOrigin: String,
        attachSite: Boolean,
        play: PluginPlayResult,
        cancelIf: () -> Boolean = { false },
    ) {
        if (playerOwns(play.url) || cancelIf()) return
        val plan = warmPlan(play, apiOrigin, attachSite)
        if (plan != null) {
            warmMediaWithPlan(appContext, apiOrigin, attachSite, play, plan, cancelIf)
            return
        }
        warmMediaUnlockedLegacy(appContext, apiOrigin, attachSite, play, cancelIf)
    }

    private fun warmMediaWithPlan(
        appContext: Context,
        apiOrigin: String,
        attachSite: Boolean,
        play: PluginPlayResult,
        plan: WarmPlan,
        cancelIf: () -> Boolean,
    ) {
        val headers = LinkedHashMap<String, String>()
        plan.headers.forEach { headers[it.name] = it.value }
        val browser = if (plan.useBrowser) WebViewMediaFetch.forOrigin(appContext, apiOrigin) else null
        val decrypt = play.decrypt?.takeIf { it.isMp4Cenc && it.key.size == 16 }
        val owns = { CmsPlayPreheat.playerOwns(play.url) || cancelIf() }
        if (plan.mode == "cenc" && decrypt != null) {
            runCatching {
                CmsCencSessions.warm(
                    url = play.url,
                    headers = headers,
                    browser = browser,
                    connector = CmsConnector(),
                    keySet = CmsMp4Cenc.KeySet(decrypt.key, decrypt.kid),
                    headBytes = CmsCencOpenPlan.WARM_HEAD_BYTES,
                    cancelIf = owns,
                )
            }
            return
        }
        if (plan.mode == "hls" || plan.mode == "hlsAndHead") {
            runCatching {
                CmsHlsPreheat.warm(
                    playlistUrl = play.url,
                    headers = headers,
                    browser = browser,
                    connector = CmsConnector(),
                    cancelIf = owns,
                )
            }
            if (plan.mode == "hls") return
        }
        if (plan.mode == "head" || plan.mode == "hlsAndHead") {
            runCatching {
                CmsMediaHeadCache.warm(
                    url = play.url,
                    headers = headers,
                    browser = browser,
                    connector = CmsConnector(),
                    headBytes = CmsCencOpenPlan.WARM_HEAD_BYTES,
                    cancelIf = owns,
                )
            }
        }
    }

    private fun warmMediaUnlockedLegacy(
        appContext: Context,
        apiOrigin: String,
        attachSite: Boolean,
        play: PluginPlayResult,
        cancelIf: () -> Boolean = { false },
    ) {
        if (playerOwns(play.url) || cancelIf()) return
        val headers = LinkedHashMap<String, String>()
        CmsPlayHeaders.extra(play.url).forEach { (key, value) ->
            if (key.equals("Range", true) || key.equals("Host", true)) return@forEach
            if (value.isBlank()) return@forEach
            headers[key] = value
        }
        play.headers.forEach { (key, value) ->
            if (key.equals("Range", true) || key.equals("Host", true)) return@forEach
            if (value.isBlank()) return@forEach
            headers[key] = value
        }
        val browser = if (
            attachSite &&
            apiOrigin.startsWith("https://") &&
            !CmsHeaderPolicy.forbidden(apiOrigin)
        ) {
            WebViewMediaFetch.forOrigin(appContext, apiOrigin)
        } else {
            null
        }
        val decrypt = play.decrypt?.takeIf { it.isMp4Cenc && it.key.size == 16 }
        if (decrypt != null) {
            runCatching {
                CmsCencSessions.warm(
                    url = play.url,
                    headers = headers,
                    browser = browser,
                    connector = CmsConnector(),
                    keySet = CmsMp4Cenc.KeySet(decrypt.key, decrypt.kid),
                    headBytes = CmsCencOpenPlan.WARM_HEAD_BYTES,
                    cancelIf = { CmsPlayPreheat.playerOwns(play.url) || cancelIf() },
                )
            }
            return
        }
        val kind = CmsContentSniffer.classify(play.url)
        if (kind == CmsMediaKind.Hls || kind == CmsMediaKind.Unknown) {
            if (play.url.startsWith("http://") || play.url.startsWith("https://")) {
                runCatching {
                    CmsHlsPreheat.warm(
                        playlistUrl = play.url,
                        headers = headers,
                        browser = browser,
                        connector = CmsConnector(),
                        cancelIf = { CmsPlayPreheat.playerOwns(play.url) || cancelIf() },
                    )
                }
                if (kind == CmsMediaKind.Hls) return
            }
        }
        if (!(play.url.startsWith("http://") || play.url.startsWith("https://"))) return
        if (kind == CmsMediaKind.Hls) return
        runCatching {
            CmsMediaHeadCache.warm(
                url = play.url,
                headers = headers,
                browser = browser,
                connector = CmsConnector(),
                headBytes = CmsCencOpenPlan.WARM_HEAD_BYTES,
                cancelIf = { CmsPlayPreheat.playerOwns(play.url) || cancelIf() },
            )
        }
    }
}
