package com.holyvideo.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.SeekBar
import androidx.compose.ui.platform.ComposeView
import com.holyvideo.app.R
import com.holyvideo.app.data.ClipEntity
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.BarSurface
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.MainTabBar
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Host rasters of the production portrait player. Not a phone.
 * The play bar is the fixed dark veil. With blur or glass on, the capsule is
 * translucent over the placeholder, not a sampled video blur.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class PortraitPlaybackPreviewTest {
    @Test
    fun portraitNormalAndScrubInLightAndDark() {
        listOf(ThemeChoice.Dark, ThemeChoice.Light).forEach { choice ->
            save(draw(choice, scrubbing = false), "portrait-play-${choice.name.lowercase()}-normal-host-not-a-phone.png")
            save(draw(choice, scrubbing = true), "portrait-play-${choice.name.lowercase()}-scrub-host-not-a-phone.png")
        }
    }

    @Test
    fun landscapeNormalAndScrub() {
        save(draw(ThemeChoice.Dark, scrubbing = false, width = 1920, height = 1080, landscape = true), "landscape-play-normal-host-not-a-phone.png")
        save(draw(ThemeChoice.Light, scrubbing = true, width = 1920, height = 1080, landscape = true), "landscape-play-scrub-host-not-a-phone.png")
    }

    private fun draw(
        choice: ThemeChoice,
        scrubbing: Boolean,
        width: Int = 1080,
        height: Int = 1920,
        landscape: Boolean = false,
    ): Bitmap {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        activity.setContentView(root)
        val adapter = FeedAdapter(
            onOpen = {},
            onRematch = {},
            onToggleMute = {},
            onUserPaused = {},
            onScrubbing = {},
            onOpenPlaylist = {},
            onOpenQuality = {},
            onToggleOrientation = {},
            onVideoTap = { true },
            onChromeNudged = {},
            onToggleChrome = {},
        )
        adapter.screenLandscape = landscape
        val holder = adapter.onCreateViewHolder(root, 0)
        root.addView(holder.itemView, FrameLayout.LayoutParams(width, height))
        holder.bind(sample(), mutedNow = false)
        holder.itemView.findViewById<ImageView>(R.id.cover).setImageBitmap(placeholder(width, height))
        val bar = ComposeView(activity)
        root.addView(bar, FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        bar.setContent {
            HolyTheme(Appearance(choice = choice, blur = true, floatingBar = true, liquidGlass = true).forPlayBar()) {
                MainTabBar(
                    selected = MainTab.Play,
                    floating = true,
                    surface = BarSurface.Glass,
                    backdrop = null,
                    videoUnderlay = true,
                    onSelect = {},
                    onHeight = {},
                )
            }
        }
        val widthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
        val heightSpec = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idle()
            bar.measure(widthSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST))
            bar.layout(0, 0, width, bar.measuredHeight)
        }
        val inset = bar.measuredHeight.coerceAtLeast((96 * activity.resources.displayMetrics.density).toInt())
        adapter.bottomInset = inset
        adapter.topInset = (48 * activity.resources.displayMetrics.density).toInt()
        repeat(3) {
            holder.itemView.measure(widthSpec, heightSpec)
            holder.itemView.layout(0, 0, width, height)
            holder.layoutChrome()
            shadowOf(Looper.getMainLooper()).idle()
        }
        if (scrubbing) {
            val seek = holder.itemView.findViewById<SeekBar>(R.id.seek)
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, seek.width * 0.46f, seek.height / 2f, 0)
            seek.dispatchTouchEvent(down)
            down.recycle()
            shadowOf(Looper.getMainLooper()).idle()
            holder.itemView.measure(widthSpec, heightSpec)
            holder.itemView.layout(0, 0, width, height)
            holder.layoutChrome()
        }
        root.measure(widthSpec, heightSpec)
        root.layout(0, 0, width, height)
        bar.layout(0, height - bar.measuredHeight, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        holder.itemView.draw(canvas)
        canvas.save()
        canvas.translate(0f, (height - bar.measuredHeight).toFloat())
        bar.draw(canvas)
        canvas.restore()
        return bitmap
    }

    private fun placeholder(width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.parseColor("#7FA9C9")
        canvas.drawRect(0f, 0f, width.toFloat(), height * 0.46f, paint)
        paint.color = Color.parseColor("#C4B48A")
        canvas.drawRect(0f, height * 0.46f, width.toFloat(), height.toFloat(), paint)
        paint.color = Color.parseColor("#8A93A0")
        val tops = floatArrayOf(0.52f, 0.58f, 0.62f, 0.7f)
        val lefts = floatArrayOf(0.08f, 0.38f, 0.62f, 0.18f)
        tops.indices.forEach { index ->
            val left = width * lefts[index]
            val top = height * tops[index]
            canvas.drawRect(left, top, left + width * 0.22f, top + height * 0.12f, paint)
        }
        return bitmap
    }

    private fun sample(): ClipEntity {
        return ClipEntity(
            catalogId = "local",
            itemKey = "preview",
            postId = "preview",
            mediaKey = "preview",
            account = "placeholder",
            postUrl = "",
            caption = "厂房航拍占位，不是真实片源",
            createdAtShanghai = "2026-11-24 08:00",
            createdAtEpochMs = 0L,
            possiblySensitive = true,
            mediaType = "video",
            durationMs = 15_000L,
            durationLabel = "0:15",
            width = 1920,
            height = 1080,
            previewImageUrl = "",
            mp4Url = "https://example.com/placeholder.mp4",
            bitRate = 800_000,
            sortIndex = 0,
        )
    }

    private fun save(bitmap: Bitmap, name: String) {
        val dir = File(repoRoot(), "build/portrait-previews")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile && File(current, "app").isDirectory) return current
            dir = current.parentFile
        }
        error("repo root not found from ${System.getProperty("user.dir")}")
    }
}
