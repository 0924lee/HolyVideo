package com.holyvideo.app.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.asDrawable
import coil3.request.ImageRequest
import coil3.request.allowHardware
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Uses the production singleton, so the OkHttp network fetcher has to come from
 * Coil's service loader. The bytes are a local PNG, not a remote cover.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], application = android.app.Application::class)
@OptIn(DelicateCoilApi::class)
class CoilNetworkHostTest {
    @After
    fun resetLoader() {
        SingletonImageLoader.reset()
    }

    @Test
    fun httpUrlDecodesThroughTheOkHttpFetcher() {
        val raw = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        raw.eraseColor(Color.rgb(20, 40, 200))
        val png = ByteArrayOutputStream().use { out ->
            raw.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/cover.png") { exchange ->
            exchange.responseHeaders.add("Content-Type", "image/png")
            exchange.sendResponseHeaders(200, png.size.toLong())
            exchange.responseBody.use { it.write(png) }
        }
        server.start()
        try {
            val context = RuntimeEnvironment.getApplication()
            val result = runBlocking {
                SingletonImageLoader.get(context).execute(
                    ImageRequest.Builder(context)
                        .data("http://127.0.0.1:${server.address.port}/cover.png")
                        .size(8)
                        .allowHardware(false)
                        .build(),
                )
            }
            val bitmap = (result.image?.asDrawable(context.resources) as? BitmapDrawable)?.bitmap
            checkNotNull(bitmap) { "network cover did not decode: $result" }
            val pixel = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
            assertTrue("decoded ${Integer.toHexString(pixel)}", Color.blue(pixel) > 150)
        } finally {
            server.stop(0)
        }
    }
}
