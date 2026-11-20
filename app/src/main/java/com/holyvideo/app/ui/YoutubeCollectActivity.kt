package com.holyvideo.app.ui

import android.content.Intent
import android.os.Bundle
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
import kotlinx.coroutines.launch

class YoutubeCollectActivity : AppCompatActivity() {
    private lateinit var binding: ActivityYoutubeCollectBinding
    private val model: YoutubeCollectViewModel by viewModels()
    private var launchedVerify = false
    private val youtubeVerify = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) model.retryAfterVerification() else model.verificationCancelled()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        binding.start.setOnClickListener { model.start(binding.urlInput.text?.toString().orEmpty()) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.ui.collect { state ->
                    binding.status.text = state.status
                    if (state.running) launchedVerify = false
                    val verifyUrl = state.verifyUrl
                    if (!state.running && !verifyUrl.isNullOrBlank() && !launchedVerify) {
                        launchedVerify = true
                        youtubeVerify.launch(YoutubeVerifyActivity.intent(this@YoutubeCollectActivity, verifyUrl, ""))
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
                    "直播、年龄限制、地区限制、会员或付费的内容不会假装已经能播，也不会绕过。如果 YouTube 要求确认不是机器人，会打开它自己的页面，由你完成。取消不会写入。",
            )
            .setPositiveButton("知道了", null)
            .show()
    }

    companion object {
        const val EXTRA_CATALOG_ID = "catalogId"
    }
}
