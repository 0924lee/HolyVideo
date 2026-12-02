package com.holyvideo.app.cms

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.URLEncoder

fun interface CmsTransport {
    fun get(url: String, timeoutMs: Long): String
}

class MacCmsClient(private val transport: CmsTransport) {
    fun categories(api: String): List<CmsCategory> = MacCmsJson.categories(call(api, mapOf("ac" to "list")))

    fun browse(api: String, typeId: String?, page: Int): CmsPage {
        val query = linkedMapOf("ac" to "detail", "pg" to page.coerceAtLeast(1).toString())
        if (!typeId.isNullOrBlank()) query["t"] = typeId
        return MacCmsJson.page(call(api, query), api)
    }

    fun search(api: String, word: String, page: Int): CmsPage {
        val trimmed = word.trim()
        if (trimmed.isEmpty()) throw CmsError.Protocol("空的搜索词不会发出请求。")
        return MacCmsJson.page(call(api, mapOf("ac" to "detail", "wd" to trimmed, "pg" to page.coerceAtLeast(1).toString())), api)
    }

    fun detail(api: String, vodId: String): CmsDetail {
        if (vodId.isBlank()) throw CmsError.Protocol("缺少片子 id。")
        return MacCmsJson.detail(call(api, mapOf("ac" to "detail", "ids" to vodId)), api, vodId)
    }

    fun endpoint(api: String, query: Map<String, String>): String {
        val joiner = if ('?' in api) "&" else "?"
        val encoded = query.entries.joinToString("&") { (key, value) ->
            "${encode(key)}=${encode(value)}"
        }
        return api + joiner + encoded
    }

    private fun call(api: String, query: Map<String, String>): String {
        val url = endpoint(api, query)
        return try {
            transport.get(url, 10_000)
        } catch (error: CmsError) {
            throw error
        } catch (error: Exception) {
            throw CmsError.from(error)
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())
}

data class CmsProbeResult(
    val api: String,
    val ok: Boolean,
    val detail: String,
    val elapsedMs: Long = 0L,
    val count: Int = 0,
)

object CmsProbe {
    const val LIMIT = 6
    const val TIMEOUT_MS = 6_000L

    fun detail(ok: Boolean, elapsedMs: Long, count: Int, failure: String): String {
        val ms = elapsedMs.coerceAtLeast(0L)
        return if (ok) "可用 · ${ms}ms · $count 条" else "$failure · ${ms}ms"
    }

    fun progress(done: Int, total: Int, passed: Int, failed: Int): String {
        return "已检测 $done/$total · 通过 $passed · 未通过 $failed"
    }

    suspend fun run(
        apis: List<String>,
        transport: CmsTransport,
        onEach: (CmsProbeResult) -> Unit = {},
    ): List<CmsProbeResult> = withContext(Dispatchers.IO) {
        val client = MacCmsClient(transport)
        val gate = Semaphore(LIMIT)
        coroutineScope {
            apis.map { api ->
                async {
                    gate.withPermit {
                        val started = System.nanoTime()
                        val result = try {
                            val body = transport.get(
                                client.endpoint(api, mapOf("ac" to "detail", "pg" to "1")),
                                TIMEOUT_MS,
                            )
                            val page = MacCmsJson.page(body, api)
                            val count = page.total.takeIf { it > 0 } ?: page.items.size
                            val elapsed = (System.nanoTime() - started) / 1_000_000L
                            CmsProbeResult(api, true, detail(true, elapsed, count, ""), elapsed, count)
                        } catch (error: Exception) {
                            val text = (if (error is CmsError) error else CmsError.from(error)).message ?: "连不上"
                            val elapsed = (System.nanoTime() - started) / 1_000_000L
                            CmsProbeResult(api, false, detail(false, elapsed, 0, text), elapsed, 0)
                        }
                        onEach(result)
                        result
                    }
                }
            }.awaitAll()
        }
    }
}

class OkHttpCmsTransport(
    private val connector: CmsConnector = CmsConnector(),
) : CmsTransport {
    override fun get(url: String, timeoutMs: Long): String {
        var current = url
        repeat(SubscriptionFetcher.MAX_HOPS) {
            val hop = connector.execute(current, timeoutMs)
            if (hop.code in 300..399) {
                val location = hop.location?.trim().orEmpty()
                if (location.isBlank()) throw CmsError.Rejected("重定向没有目标地址。")
                val next = SubscriptionFetcher.resolve(current, location)
                if (!next.startsWith("https://") && !next.startsWith("http://")) {
                    throw CmsError.Rejected("重定向到了无法识别的地址。")
                }
                if (CmsUrls.blockedHost(CmsUrls.host(next))) throw CmsError.Rejected("重定向到了内网或本机地址。")
                current = next
                return@repeat
            }
            if (hop.code !in 200..299) throw CmsError.Http(hop.code)
            if (hop.body.size > 4 * 1024 * 1024) throw CmsError.Rejected("响应太大。")
            val text = hop.body.toString(Charsets.UTF_8).removePrefix("\uFEFF")
            if (text.isBlank()) throw CmsError.NotJson("响应是空的。")
            return text
        }
        throw CmsError.Rejected("重定向次数太多。")
    }
}
