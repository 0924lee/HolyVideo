package com.holyvideo.app.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.holyvideo.app.databinding.ActivityYoutubeCollectBinding
import com.holyvideo.app.youtube.YoutubeLinks
import com.holyvideo.app.youtube.YoutubeSession
import com.holyvideo.app.youtube.YoutubeSessionStore
import com.holyvideo.app.youtube.YoutubeVerifyFlow
import kotlinx.coroutines.launch

class YoutubeCollectActivity : AppCompatActivity() {
    private lateinit var binding: ActivityYoutubeCollectBinding
    private val model: YoutubeCollectViewModel by viewModels()
    private var launchedVerify = false
    private var resumeStarted = false
    private val youtubeVerify = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        when (YoutubeVerifyFlow.onResult(result.resultCode == RESULT_OK, resumeStarted)) {
            YoutubeVerifyFlow.Step.Resume -> {
                resumeStarted = true
                model.retryAfterVerification()
            }
            YoutubeVerifyFlow.Step.Cancel -> model.verificationCancelled()
            YoutubeVerifyFlow.Step.Ignore -> Unit
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        launchedVerify = savedInstanceState?.getBoolean(STATE_LAUNCHED) == true
        resumeStarted = savedInstanceState?.getBoolean(STATE_RESUME) == true
        enableEdgeToEdge()
        binding = ActivityYoutubeCollectBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }
        binding.backButton.setOnClickListener {
            model.cancel()
            finish()
        }
        binding.helpButton.setOnClickListener { showHelp() }
        binding.cancel.setOnClickListener { model.cancel() }
        binding.start.setOnClickListener {
            val shown = binding.urlInput.text?.toString().orEmpty()
            val normalized = YoutubeLinks.normalizeInput(shown)
            if (normalized != shown) binding.urlInput.setText(normalized)
            model.start(normalized)
        }
        binding.forgetYoutube.setOnClickListener { forgetYoutubeLogin() }
        refreshForgetButton()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.ui.collect { state ->
                    binding.status.text = state.status
                    binding.forgetYoutube.isEnabled = !state.running
                    if (!state.running) refreshForgetButton()
                    if (state.running) launchedVerify = false
                    val verifyUrl = state.verifyUrl
                    if (!state.running && !verifyUrl.isNullOrBlank() && !launchedVerify) {
                        launchedVerify = true
                        resumeStarted = false
                        model.noteVerificationLaunched()
                        youtubeVerify.launch(
                            YoutubeVerifyActivity.intent(
                                this@YoutubeCollectActivity,
                                verifyUrl,
                                YoutubeLinks.videoIdOf(verifyUrl).orEmpty(),
                            ),
                        )
                    }
                    binding.start.isEnabled = !state.running
                    binding.cancel.isEnabled = state.running
                    binding.urlInput.isEnabled = !state.running
                    if (state.done) {
                        setResult(RESULT_OK, Intent().putExtra(EXTRA_CATALOG_ID, model.catalogId()))
                    }
                }
            }
        }
    }

    private fun showHelp() {
        MaterialAlertDialogBuilder(this)
            .setTitle("从 YouTube 生成")
            .setMessage(
                "可以贴公开视频、Shorts、播放列表或频道链接。只保存视频编号和观看页地址，不保存会过期的播放地址。\n\n" +
                    "播放列表和频道会分页读取，可以取消。取消不会写入。读不完时只保存已经拿到的，并说明没有读完。\n\n" +
                    "直播、年龄限制、地区限制、会员或付费的内容不会假装已经能播，也不会绕过。如果 YouTube 要求确认不是机器人，会打开它自己的页面，由你完成。点「完成」会用这次登录继续读取。取消不会写入。",
            )
            .setPositiveButton("知道了", null)
            .show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_LAUNCHED, launchedVerify)
        outState.putBoolean(STATE_RESUME, resumeStarted)
    }

    private fun refreshForgetButton() {
        val remembered = YoutubeSession.cookie().isNotBlank() || YoutubeSessionStore(this).hasSaved()
        binding.forgetYoutube.visibility = if (remembered) View.VISIBLE else View.GONE
    }

    private fun forgetYoutubeLogin() {
        YoutubeSession.clear()
        runCatching { YoutubeSessionStore(this).forget() }
        refreshForgetButton()
        model.noteYoutubeForgotten()
    }

    companion object {
        const val EXTRA_CATALOG_ID = "catalogId"
        private const val STATE_LAUNCHED = "youtubeVerifyLaunched"
        private const val STATE_RESUME = "youtubeResumeStarted"
    }
}
