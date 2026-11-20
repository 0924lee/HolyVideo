package com.holyvideo.app.ui

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.holyvideo.app.databinding.ActivityTelegramCollectBinding
import com.holyvideo.app.telegram.TelegramAuth
import com.holyvideo.app.telegram.TelegramPhase
import kotlinx.coroutines.launch

class TelegramCollectActivity : AppCompatActivity() {
    private lateinit var binding: ActivityTelegramCollectBinding
    private val model: TelegramCollectViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityTelegramCollectBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }
        binding.backButton.setOnClickListener { finish() }
        binding.helpButton.setOnClickListener { showHelp() }
        binding.primaryButton.setOnClickListener { onPrimary() }
        binding.channelsButton.setOnClickListener { showChannels() }
        binding.cancelButton.setOnClickListener { model.cancel() }
        binding.logoutButton.setOnClickListener { model.logout() }
        binding.forgetButton.setOnClickListener { model.forgetApi() }
        binding.playButton.setOnClickListener {
            val id = model.catalogId() ?: return@setOnClickListener
            setResult(RESULT_OK, Intent().putExtra(EXTRA_CATALOG_ID, id))
            finish()
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.ui.collect { state ->
                    binding.progress.visibility = if (state.running) View.VISIBLE else View.GONE
                    binding.statusText.text = state.status.ifBlank { TelegramAuth.prompt(state.phase) }
                    binding.primaryButton.text = state.primary
                    binding.primaryButton.isEnabled = !state.running
                    if (state.pendingJoin.isNotBlank()) {
                        val target = state.pendingJoin
                        model.consumeJoin()
                        confirmJoin(target, state.status)
                    }
                    binding.cancelButton.visibility = if (state.showCancel) View.VISIBLE else View.GONE
                    binding.playButton.visibility = if (state.canPlay) View.VISIBLE else View.GONE
                    val needsSecret = state.phase == TelegramPhase.NeedPhone ||
                        state.phase == TelegramPhase.NeedCode ||
                        state.phase == TelegramPhase.NeedEmail ||
                        state.phase == TelegramPhase.NeedEmailCode ||
                        state.phase == TelegramPhase.NeedPassword
                    binding.secretInput.hint = when (state.phase) {
                        TelegramPhase.NeedPhone -> "手机号，含国际区号"
                        TelegramPhase.NeedCode -> "验证码"
                        TelegramPhase.NeedEmail -> "邮箱"
                        TelegramPhase.NeedEmailCode -> "邮箱验证码"
                        TelegramPhase.NeedPassword -> "两步验证密码"
                        else -> ""
                    }
                    binding.secretInput.inputType = when (state.phase) {
                        TelegramPhase.NeedPassword -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                        TelegramPhase.NeedPhone -> InputType.TYPE_CLASS_PHONE
                        TelegramPhase.NeedEmail -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                        else -> InputType.TYPE_CLASS_TEXT
                    }
                    val ready = state.phase == TelegramPhase.Ready
                    binding.apiIdInput.visibility = if (state.phase == TelegramPhase.NeedCredentials) View.VISIBLE else View.GONE
                    binding.apiHashInput.visibility = if (state.phase == TelegramPhase.NeedCredentials) View.VISIBLE else View.GONE
                    binding.secretInput.visibility = if (needsSecret) View.VISIBLE else View.GONE
                    binding.channelInput.visibility = if (ready) View.VISIBLE else View.GONE
                    binding.channelsButton.visibility = if (ready) View.VISIBLE else View.GONE
                }
            }
        }
    }

    private fun onPrimary() {
        val state = model.ui.value
        when (state.phase) {
            TelegramPhase.NeedCredentials -> model.saveApi(binding.apiIdInput.text?.toString().orEmpty(), binding.apiHashInput.text?.toString().orEmpty())
            TelegramPhase.Ready -> {
                val target = binding.channelInput.text?.toString().orEmpty()
                if (target.contains("t.me/+") || target.contains("joinchat/")) {
                    confirmJoin(target, "这是邀请链接。加入后才会读取。")
                } else {
                    model.startRead(target)
                }
            }
            TelegramPhase.NeedPhone,
            TelegramPhase.NeedCode,
            TelegramPhase.NeedEmail,
            TelegramPhase.NeedEmailCode,
            TelegramPhase.NeedPassword,
            -> {
                model.submitSecret(binding.secretInput.text?.toString().orEmpty())
                binding.secretInput.text?.clear()
            }
            else -> Unit
        }
    }

    private fun showChannels() {
        lifecycleScope.launch {
            val choices = runCatching { model.channels() }.getOrElse { error ->
                Toast.makeText(this@TelegramCollectActivity, error.message ?: "没有列出频道", Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (choices.isEmpty()) {
                Toast.makeText(this@TelegramCollectActivity, "还没有已加入的频道。", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val labels = choices.map { it.title.ifBlank { it.username } }.toTypedArray()
            MaterialAlertDialogBuilder(this@TelegramCollectActivity)
                .setTitle("已加入的频道")
                .setItems(labels) { _, which ->
                    val choice = choices[which]
                    val target = choice.username.ifBlank { choice.chatId.toString() }
                    binding.channelInput.setText(if (choice.username.isNotBlank()) "@${choice.username}" else choice.chatId.toString())
                    model.startRead(if (choice.username.isNotBlank()) "@${choice.username}" else target)
                }
                .show()
        }
    }

    private fun confirmJoin(target: String, message: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle("加入频道")
            .setMessage(message)
            .setPositiveButton("加入并读取") { _, _ -> model.confirmJoin(target) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showHelp() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Telegram")
            .setMessage(
                "用你自己的 Telegram 登录。验证码可能出现在 Telegram 里，不一定是短信。\n\n" +
                    "只读取你已经能看的频道。邀请链接和未加入的私有频道会先问你，不会自动加入。\n\n" +
                    "目录只保存频道和消息编号。登录、密钥和视频文件不会写进目录。换一台手机要重新登录。",
            )
            .setPositiveButton("知道了", null)
            .show()
    }

    companion object {
        const val EXTRA_CATALOG_ID = "catalogId"
    }
}
