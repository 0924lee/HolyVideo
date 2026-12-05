package com.holyvideo.app.cms

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource

/**
 * Data source factory for plugin playback that uses the Android system network stack
 * instead of rustls. This allows HTTP/2 negotiation and system TLS fingerprints
 * while maintaining the same request headers (Referer and Origin).
 *
 * The system stack does not access WebView cookies, ensuring authentication tokens
 * from challenge pages remain isolated.
 */
@OptIn(UnstableApi::class)
class PluginHttpDataSourceFactory(
    private val headers: Map<String, String>,
) : DataSource.Factory {
    override fun createDataSource(): DataSource {
        return DefaultHttpDataSource.Factory()
            .setUserAgent(CmsHeaderPolicy.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers)
            .createDataSource()
    }
}
