package com.holyvideo.app.cms

import org.junit.Assert.assertEquals
import org.junit.Test

class HostBusinessUrlsComparisonTest {
    @Test
    fun cmsUrlsHelpersMatchLegacy() {
        val hosts = listOf(
            "",
            "  ",
            "https://Example.com/a/b?x=1",
            "http://cdn.example:8080/p",
            "//cdn.example/path",
            "www.example.com/index.html",
            "cdn.example/a",
            "https://[2001:db8::1]:443/a",
            "ftp://example.com",
            "not a url",
        )
        hosts.forEach { raw ->
            assertEquals("host($raw)", CmsUrls.hostLegacy(raw), CmsUrls.host(raw))
            assertEquals("origin($raw)", CmsUrls.originLegacy(raw), CmsUrls.origin(raw))
            assertEquals(
                "resolveCover($raw)",
                CmsUrls.resolveCoverLegacy(raw, "/a.jpg"),
                CmsUrls.resolveCover(raw, "/a.jpg"),
            )
            assertEquals(
                "resolveCoverRel($raw)",
                CmsUrls.resolveCoverLegacy(raw, "images/b.jpg"),
                CmsUrls.resolveCover(raw, "images/b.jpg"),
            )
            assertEquals(
                "resolveCoverAbs($raw)",
                CmsUrls.resolveCoverLegacy(raw, "//cdn2.example/x.jpg"),
                CmsUrls.resolveCover(raw, "//cdn2.example/x.jpg"),
            )
        }
        val blocked = listOf(
            "",
            " ",
            "localhost",
            "sub.localhost",
            "printer.local",
            "127.0.0.1",
            "10.0.0.5",
            "172.16.3.4",
            "192.168.1.2",
            "169.254.1.1",
            "8.8.8.8",
            "::1",
            "[::1]",
            "fc00::1",
            "fd12::1",
            "fe80::1",
            "2001:db8::1",
            "example.com",
            "EXAMPLE.COM",
        )
        blocked.forEach { host ->
            assertEquals("blockedHost($host)", CmsUrls.blockedHostLegacy(host), CmsUrls.blockedHost(host))
        }
        val apis = listOf(
            "",
            "  ",
            "https://Example.com/api.php/",
            "http://example.com/a",
            "http://127.0.0.1/a",
            "https://user:pw@example.com/a",
            "https://localhost/a",
            "ftp://example.com/a",
            "not a url",
            "https://",
            "https://example.com:8443/a?x=1#f",
        )
        apis.forEach { raw ->
            assertEquals("classify($raw)", ApiClassSnapshot.of(CmsUrls.classifyApiLegacy(raw)), ApiClassSnapshot.of(CmsUrls.classifyApi(raw)))
        }
        val lists = listOf(
            "",
            "  ",
            "example.com/api.php",
            "//example.com/api.php/",
            "https://Example.com/api.php/",
            "https://example.com:8443/a/?x=1",
            "http://example.com/a",
            "https://localhost/a",
            "https://127.0.0.1/a",
            "https://user:pw@example.com/a",
            "ftp://example.com/a",
            "not a url",
        )
        lists.forEach { raw ->
            assertEquals("normalize($raw)", outcome { CmsUrls.normalizeListUrlLegacy(raw) }, outcome { CmsUrls.normalizeListUrl(raw) })
        }
    }

    private data class ApiClassSnapshot(val kind: String, val value: String) {
        companion object {
            fun of(value: ApiClass): ApiClassSnapshot = when (value) {
                is ApiClass.Https -> ApiClassSnapshot("https", value.canonical)
                is ApiClass.Http -> ApiClassSnapshot("http", value.canonical)
                is ApiClass.Rejected -> ApiClassSnapshot("rejected", value.reason)
            }
        }
    }

    private fun outcome(block: () -> Any?): String = try {
        "OK:" + block()
    } catch (error: CmsError.Rejected) {
        "REJECTED:" + error.message
    } catch (error: Throwable) {
        "ERR:" + error.javaClass.name + ":" + error.message
    }
}
