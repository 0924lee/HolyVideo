package com.holyvideo.app.ui

import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.holyvideo.app.databinding.ItemFeedBinding
import com.holyvideo.app.telegram.TelegramSurface
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Opening the current list re-delivers a cached still. The playing surface stays visible.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], application = android.app.Application::class)
class TelegramListCoverHostTest {
    @Test
    fun openingAndClosingTheListLeavesThePlayingSurfaceUncovered() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val activity = controller.get()
        val binding = ItemFeedBinding.inflate(activity.layoutInflater, null, false)
        activity.setContentView(binding.root)
        binding.player.visibility = View.VISIBLE
        binding.cover.visibility = View.GONE

        val revealedOnOpen = TelegramSurface.showIncoming(binding.cover, frameVisible = true)
        assertEquals(false, revealedOnOpen)
        assertEquals(View.VISIBLE, binding.player.visibility)
        assertEquals(View.GONE, binding.cover.visibility)

        val revealedOnClose = TelegramSurface.showIncoming(binding.cover, frameVisible = true)
        assertEquals(false, revealedOnClose)
        assertEquals(View.VISIBLE, binding.player.visibility)
        assertEquals(View.GONE, binding.cover.visibility)

        val revealedBeforeFrame = TelegramSurface.showIncoming(binding.cover, frameVisible = false)
        assertEquals(true, revealedBeforeFrame)
        assertEquals(View.VISIBLE, binding.cover.visibility)

        if (TelegramSurface.hideCover(stream = true, keepCover = true, rendered = true)) {
            binding.cover.visibility = View.GONE
        }
        assertEquals(View.VISIBLE, binding.player.visibility)
        assertEquals(View.GONE, binding.cover.visibility)
        controller.pause().stop().destroy()
    }
}
