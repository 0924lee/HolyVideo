package com.holyvideo.app.challenge

import android.app.Activity
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import com.holyvideo.app.plugin.PluginChallenge
import com.holyvideo.app.plugin.PluginHttpRequest
import com.holyvideo.app.plugin.PluginHttpResponse
import com.holyvideo.app.plugin.PluginWire
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.async
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// Its own SDK keeps this activity out of the sandbox the Compose host tests share.
@Config(sdk = [35], application = android.app.Application::class)
class ChallengeShellHostTest {
    private val challenge = PluginChallenge("https://guarded.example", "https://guarded.example/list?page=1")

    @Test
    fun theSitePageOpensOverTheFrontScreenAndOnlyACleanReloadResumesTheCall() {
        val app = RuntimeEnvironment.getApplication()
        val session = SiteWire()
        val coordinator = ChallengeCenter.install(app, ChallengeCoordinator(sessionWire = { session }))
        val host = Robolectric.buildActivity(Activity::class.java).setup()
        val front = host.get()

        val waiting = verifyInBackground(coordinator)
        val started = idleUntil { shadowOf(front).peekNextStartedActivity() }
        assertEquals(ChallengeActivity::class.java.name, started.component?.className)
        shadowOf(front).nextStartedActivity

        val controller = Robolectric.buildActivity(ChallengeActivity::class.java, started).setup()
        val shell = controller.get()
        val page = idleUntil { find(shell.window.decorView) }
        assertEquals(challenge.pageUrl, shadowOf(page).lastLoadedUrl)
        val client = shadowOf(page).webViewClient

        client.onPageStarted(page, challenge.pageUrl, null)
        client.onReceivedHttpError(page, mainFrame(challenge.pageUrl), challengeResponse())
        client.onPageFinished(page, challenge.pageUrl)
        idle()
        assertEquals(0, session.requests.get())
        assertFalse(waiting.isCompleted)

        client.onPageStarted(page, "https://elsewhere.example/help", null)
        client.onPageFinished(page, "https://elsewhere.example/help")
        idle()
        assertEquals(0, session.requests.get())

        session.challenged = true
        client.onPageStarted(page, challenge.pageUrl, null)
        client.onPageFinished(page, challenge.pageUrl)
        idleUntil { session.requests.get().takeIf { it == 1 } }
        repeat(5) {
            Thread.sleep(20)
            idle()
        }
        assertFalse(waiting.isCompleted)
        assertNotNull(coordinator.current())

        session.challenged = false
        client.onPageStarted(page, challenge.pageUrl, null)
        client.onPageFinished(page, challenge.pageUrl)
        idleUntil { waiting.takeIf { it.isCompleted } }
        assertTrue(kotlinx.coroutines.runBlocking { waiting.await() })
        idleUntil { shell.takeIf { it.isFinishing } }
        assertNotNull(coordinator.wireFor("https://guarded.example/list?page=2"))
        controller.pause().stop().destroy()

        val again = verifyInBackground(coordinator)
        val reopened = idleUntil { shadowOf(front).peekNextStartedActivity() }
        assertEquals(ChallengeActivity::class.java.name, reopened.component?.className)
        val second = Robolectric.buildActivity(ChallengeActivity::class.java, reopened).setup()
        idle()
        second.get().onBackPressedDispatcher.onBackPressed()
        idleUntil { again.takeIf { it.isCompleted } }
        assertFalse(kotlinx.coroutines.runBlocking { again.await() })
        idleUntil { second.get().takeIf { it.isFinishing } }
        assertTrue(coordinator.tickets.value.isEmpty())
        second.pause().stop().destroy()
        host.pause().stop().destroy()
    }

    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
    private fun verifyInBackground(coordinator: ChallengeCoordinator): Deferred<Boolean> =
        GlobalScope.async(Dispatchers.IO) { coordinator.verify(challenge) }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun <T : Any> idleUntil(read: () -> T?): T {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            idle()
            read()?.let { return it }
            Thread.sleep(10)
        }
        throw AssertionError("condition not reached")
    }

    private fun find(view: View): WebView? {
        if (view is WebView) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) find(view.getChildAt(index))?.let { return it }
        }
        return null
    }

    private fun mainFrame(url: String) = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(url)
        override fun isForMainFrame() = true
        override fun isRedirect() = false
        override fun hasGesture() = false
        override fun getMethod() = "GET"
        override fun getRequestHeaders(): Map<String, String> = emptyMap()
    }

    private fun challengeResponse() = WebResourceResponse(
        "text/html",
        "utf-8",
        403,
        "Forbidden",
        mapOf("cf-mitigated" to "challenge", "server" to "cloudflare"),
        null,
    )

    private class SiteWire : PluginWire {
        @Volatile var challenged = false
        val requests = AtomicInteger(0)

        override fun exchange(request: PluginHttpRequest): PluginHttpResponse {
            requests.incrementAndGet()
            return if (challenged) {
                PluginHttpResponse(false, 403, request.url, mapOf("cf-mitigated" to "challenge"), ByteArray(0))
            } else {
                PluginHttpResponse(true, 200, request.url, emptyMap(), "ok".toByteArray())
            }
        }
    }
}
