package com.holyvideo.app.cms

import java.net.SocketTimeoutException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

sealed class CmsError(message: String) : Exception(message) {
    class Rejected(message: String) : CmsError(message)
    class Timeout(message: String = "连接超时。") : CmsError(message)
    class Http(val code: Int) : CmsError("站点返回 HTTP $code。")
    class NotJson(message: String = "响应不是 JSON。") : CmsError(message)
    class Html(message: String = "这是网页，不是订阅清单。") : CmsError(message)
    class Certificate(message: String = "证书不被信任。") : CmsError(message)
    class Network(message: String) : CmsError(message)
    class Protocol(message: String) : CmsError(message)
    class NoPlayable(message: String = "没有可播地址。") : CmsError(message)

    companion object {
        fun from(error: Throwable): CmsError {
            if (error is CmsError) return error
            val cause = generateSequence(error) { it.cause }.firstOrNull {
                it is SSLHandshakeException || it is SSLPeerUnverifiedException || it is CertificateException
            }
            if (cause != null || error is SSLException && error.message.orEmpty().contains("cert", true)) {
                return Certificate()
            }
            if (error is SocketTimeoutException || error.message.orEmpty().contains("timeout", true)) {
                return Timeout()
            }
            return Network(error.message?.takeIf { it.isNotBlank() } ?: "网络失败。")
        }
    }
}
