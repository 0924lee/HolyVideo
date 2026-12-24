package com.hentaipark.hentai_park

import android.webkit.CookieManager
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * LeePark 专属持久化 WebView Profile，在单进程合并后与宿主默认 CookieManager 物理隔离。
 *
 * 已有专用临时 Profile 的场景（[PlayerProfiles]、[OnlineGame]、[SiteDocumentPage]）继续保持独立，
 * 这里仅保护未绑定专属 Profile 的通用 Cookie 读写（如 [AndroidRecoveryBrowser]）以及
 * 不支持 [WebViewFeature.MULTI_PROFILE] 时的 Cookie 全量清理降级。
 */
internal object LeeParkWebProfile {
    const val DEFAULT_PROFILE_NAME = "leepark_default"

    fun isMultiProfileSupported(): Boolean = try {
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    } catch (_: Throwable) {
        false
    }

    /** 将尚未指定独立 Profile 的 LeePark 通用 WebView 绑定到 [DEFAULT_PROFILE_NAME]。 */
    fun bind(view: WebView) {
        if (!isMultiProfileSupported()) return
        try {
            WebViewCompat.setProfile(view, DEFAULT_PROFILE_NAME)
        } catch (_: Throwable) {
            // 某些旧版厂商 WebView 实现可能在声明特性后仍抛异常，降级沿用默认配置。
        }
    }

    /**
     * 获取 LeePark 专属 [CookieManager]。
     * 支持 MULTI_PROFILE 时严格走 [DEFAULT_PROFILE_NAME]，避免污染宿主默认 Cookie 库。
     */
    fun cookieManager(): CookieManager {
        if (isMultiProfileSupported()) {
            try {
                return ProfileStore.getInstance()
                    .getOrCreateProfile(DEFAULT_PROFILE_NAME)
                    .cookieManager
            } catch (_: Throwable) {
                // 降级到系统默认实例。
            }
        }
        return CookieManager.getInstance()
    }

    /**
     * 仅当 [manager] 属于独立隔离 Profile 时才允许执行 `removeAllCookies`；
     * 在不支持 MULTI_PROFILE 的设备上，禁止对共享的宿主默认 CookieManager 做全量清空。
     */
    fun canClearAllCookies(): Boolean = isMultiProfileSupported()
}
