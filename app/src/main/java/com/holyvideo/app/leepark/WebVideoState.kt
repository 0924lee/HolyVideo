package com.holyvideo.app.leepark

import org.json.JSONObject
import org.json.JSONTokener

/**
 * 网页视频（WebPlayback WebView）的播放位置/暂停记忆与后台暂停脚本。
 *
 * 位置同时写入本地 `chapters.position`（秒）与 WebView 视频设置；暂停状态由原生偏好保存。
 * 参考旧 LeePark `web_video_page.dart` 的恢复/暂停语义与上游 `WebVideo.kt` 的媒体状态脚本。
 */
object WebVideoState {
    /** 页面隐藏时暂停所有媒体，避免后台继续出声（对应旧版 `_pauseHiddenMedia`）。 */
    const val PAUSE_ON_HIDDEN_SCRIPT: String = """
        (() => {
          if (window.__leeparkPauseHiddenInstalled) return;
          window.__leeparkPauseHiddenInstalled = true;
          document.addEventListener('visibilitychange', () => {
            if (document.hidden) {
              document.querySelectorAll('video,audio').forEach(media => { try { media.pause(); } catch (_) {} });
            }
          });
          document.addEventListener('play', event => {
            if (document.hidden && event.target instanceof HTMLMediaElement) {
              try { event.target.pause(); } catch (_) {}
            }
          }, true);
        })();
    """.trimIndent()

    /** 恢复脚本：把首个 video/audio 的 currentTime 设为保存位置，并按 paused 状态播放/暂停。 */
    fun restoreScript(positionSeconds: Double, paused: Boolean): String {
        val safePosition = if (positionSeconds.isFinite() && positionSeconds > 0.0) positionSeconds else 0.0
        return """(function(){
            try {
                var media = document.querySelector('video,audio');
                if (!media) return false;
                var target = ${String.format(java.util.Locale.US, "%.3f", safePosition)};
                if (target > 0.25) {
                    try {
                        if (!isFinite(media.duration) || media.duration <= 0 || target < media.duration - 0.25) {
                            media.currentTime = target;
                        }
                    } catch (_) {}
                }
                if (${if (paused) "true" else "false"}) {
                    try { media.pause(); } catch (_) {}
                } else {
                    try {
                        var p = media.play();
                        if (p && typeof p.catch === 'function') p.catch(function(){});
                    } catch (_) {}
                }
                return true;
            } catch (_) { return false; }
        })()"""
    }

    /** 读取当前媒体状态，返回 `{position: 秒, paused: bool}` 的 JSON 字符串。 */
    const val READ_STATE_SCRIPT: String = """(function(){
        try {
            var media = document.querySelector('video,audio');
            if (!media) return JSON.stringify({position: 0, paused: true, missing: true});
            var pos = isFinite(media.currentTime) && media.currentTime > 0 ? media.currentTime : 0;
            return JSON.stringify({position: pos, paused: !!media.paused});
        } catch (_) { return JSON.stringify({position: 0, paused: true, error: true}); }
    })()"""

    /** 媒体/方向键到页面媒体操作的映射（不可处理返回 null，交给 WebView 正常处理）。 */
    fun mediaKeyAction(keyCode: Int): String? = when (keyCode) {
        android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        android.view.KeyEvent.KEYCODE_MEDIA_PLAY,
        android.view.KeyEvent.KEYCODE_MEDIA_PAUSE,
        android.view.KeyEvent.KEYCODE_HEADSETHOOK -> "toggle"
        android.view.KeyEvent.KEYCODE_MEDIA_REWIND,
        android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        android.view.KeyEvent.KEYCODE_DPAD_LEFT -> "rewind"
        android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
        android.view.KeyEvent.KEYCODE_MEDIA_NEXT,
        android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> "forward"
        android.view.KeyEvent.KEYCODE_MEDIA_STOP -> "pause"
        else -> null
    }

    /** 生成键盘/媒体键转发脚本：控制页面首个 video/audio 元素。 */
    fun mediaKeyScript(action: String): String = when (action) {
        "toggle" -> """(function(){try{var m=document.querySelector('video,audio');if(!m)return false;if(m.paused){var p=m.play();if(p&&p.catch)p.catch(function(){});}else{m.pause();}return true;}catch(_){return false;}})()"""
        "rewind" -> """(function(){try{var m=document.querySelector('video,audio');if(!m)return false;m.currentTime=Math.max(0,(isFinite(m.currentTime)?m.currentTime:0)-10);return true;}catch(_){return false;}})()"""
        "forward" -> """(function(){try{var m=document.querySelector('video,audio');if(!m)return false;m.currentTime=Math.max(0,(isFinite(m.currentTime)?m.currentTime:0)+10);return true;}catch(_){return false;}})()"""
        "pause" -> """(function(){try{var m=document.querySelector('video,audio');if(!m)return false;m.pause();return true;}catch(_){return false;}})()"""
        else -> "false"
    }

    /** 页面挑战/Cloudflare 人机验证特征检测（标题 + 常见 challenge DOM）。 */
    const val CHALLENGE_CHECK_SCRIPT: String = """(function(){try{
        var t=(document.title||'').toLowerCase();
        var danger=t.indexOf('just a moment')>=0 || t.indexOf('attention required')>=0 || t.indexOf('checking your browser')>=0 || t.indexOf('请稍候')>=0 || t.indexOf('安全验证')>=0;
        var dom=!!document.querySelector('iframe[src*="challenges.cloudflare.com"], #challenge-form, #cf-challenge-running, form[action*="cdn-cgi/challenge"]');
        return JSON.stringify({challenge: danger||dom, title: document.title||''});
    }catch(_){return JSON.stringify({challenge:false,title:''});}})()"""

    fun parseChallengeState(raw: String?): Boolean {
        if (raw.isNullOrBlank() || raw == "null") return false
        fun unwrap(value: Any?): JSONObject? = when (value) {
            is JSONObject -> value
            is String -> runCatching { JSONObject(value) }.getOrNull()
            else -> null
        }
        val first = runCatching { JSONTokener(raw).nextValue() }.getOrNull()
        val obj = unwrap(first)
        return obj?.optBoolean("challenge", false) == true
    }

    /** 解析 evaluateJavascript 返回的状态（可能是已引用的 JSON 字符串）。 */
    fun parseMediaState(raw: String?): Pair<Double, Boolean>? {
        if (raw.isNullOrBlank() || raw == "null") return null
        val first = runCatching { JSONTokener(raw).nextValue() }.getOrNull()
        val payload = when (first) {
            is String -> first
            is JSONObject -> first.toString()
            else -> raw
        }
        return runCatching {
            val obj = JSONObject(payload)
            if (obj.optBoolean("missing", false)) return@runCatching null
            val position = obj.optDouble("position", 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            position to obj.optBoolean("paused", true)
        }.getOrNull()
    }
}

/**
 * 在线游戏的 localStorage 存档校验与脚本（对应上游 `GameSave.kt`）：
 * 只保存/恢复当前 origin 下的 localStorage 字符串键值，限制 8MB，不包含 IndexedDB。
 */
object GameSaveLogic {
    const val LIMIT = 8 * 1024 * 1024

    fun parseSnapshot(raw: String?): JSONObject? {
        if (raw.isNullOrBlank() || raw == "null") return null
        val first = runCatching { JSONTokener(raw).nextValue() }.getOrNull()
        val payload = when (first) {
            is String -> first
            is JSONObject -> first.toString()
            else -> raw
        }
        return runCatching { JSONObject(payload) }.getOrNull()
    }

    /** origin 必须是 `https://<host>`（不含端口/路径/非默认端口），与上游一致。 */
    fun normalizedOrigin(address: String): String? = runCatching {
        val uri = java.net.URI(address)
        if (!uri.scheme.equals("https", true) || uri.userInfo != null) return null
        if (uri.port != -1 && uri.port != 443) return null
        val host = uri.host?.lowercase() ?: return null
        "https://$host"
    }.getOrNull()

    fun buildSave(source: String, gameStorageId: String, origin: String, localStorage: JSONObject): JSONObject =
        JSONObject()
            .put("source", source)
            .put("game", gameStorageId)
            .put("origin", origin)
            .put("localStorage", localStorage)

    /** 校验导出的存档是否可用于当前源/游戏/站点；失败抛 IllegalArgumentException。 */
    fun validate(data: JSONObject, source: String, gameStorageId: String, allowsDocument: (String) -> Boolean) {
        require(data.optString("source") == source) { "存档来源不匹配" }
        require(data.optString("game") == gameStorageId) { "存档游戏不匹配" }
        val origin = data.opt("origin") as? String ?: throw IllegalArgumentException("存档缺少站点 origin")
        require(normalizedOrigin(origin) == origin) { "存档 origin 无效" }
        require(allowsDocument(origin)) { "存档站点未被当前游戏允许" }
        val entries = data.optJSONObject("localStorage") ?: throw IllegalArgumentException("存档缺少 localStorage")
        for (key in entries.keys()) {
            require(entries.opt(key) is String) { "localStorage 值必须是字符串" }
        }
        require(data.toString().toByteArray().size <= LIMIT) { "存档超过大小限制" }
    }

    fun snapshotScript(expectedOrigin: String): String = """(function(){
        if (location.origin !== ${JSONObject.quote(expectedOrigin)}) return null;
        var items = {};
        try {
            for (var i = 0; i < localStorage.length; i++) {
                var k = localStorage.key(i);
                items[k] = localStorage.getItem(k);
            }
            var json = JSON.stringify(items);
            if (json.length > $LIMIT) return null;
            return JSON.stringify({origin: location.origin, localStorage: items});
        } catch (_) { return null; }
    })()"""

    fun applyScript(origin: String, previousJson: String, incomingJson: String): String = """(function(){
        if (location.origin !== ${JSONObject.quote(origin)}) return false;
        var oldItems = JSON.parse(${JSONObject.quote(previousJson)});
        var nextItems = JSON.parse(${JSONObject.quote(incomingJson)});
        try {
            if (Object.keys(oldItems).length !== localStorage.length) return false;
            for (var i = 0; i < localStorage.length; i++) {
                var k = localStorage.key(i);
                if (oldItems[k] !== localStorage.getItem(k)) return false;
            }
        } catch (_) { return false; }
        function replace(items) {
            localStorage.clear();
            for (var key in items) { if (Object.prototype.hasOwnProperty.call(items, key)) localStorage.setItem(key, items[key]); }
        }
        try { replace(nextItems); return true; }
        catch (_) { try { replace(oldItems); } catch (__) {} return false; }
    })()"""
}
