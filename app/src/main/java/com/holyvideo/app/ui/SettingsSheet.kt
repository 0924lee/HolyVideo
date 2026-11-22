package com.holyvideo.app.ui

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.widget.AppCompatSeekBar
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.holyvideo.app.R
import com.holyvideo.app.catalog.PlayerChrome
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.catalog.ScaleMode

object SettingsSheet {
    fun show(
        activity: AppCompatActivity,
        settings: PlayerSettings,
        muted: Boolean,
        landscape: Boolean,
        topInsetPx: Int,
        bottomInsetPx: Int,
        startInsetPx: Int,
        endInsetPx: Int,
        onSettings: (PlayerSettings) -> Unit,
        onMuted: (Boolean) -> Unit,
        onClearCache: () -> Unit,
        onExportDebug: () -> Unit,
        onDismiss: () -> Unit = {},
    ): Dialog {
        val density = activity.resources.displayMetrics.density
        val dp = { value: Int -> (value * density).toInt() }
        val metrics = activity.resources.displayMetrics
        val frame = PlayerChrome.settingsPanel(
            landscape = landscape,
            screenWidthDp = (metrics.widthPixels / density).toInt(),
            screenHeightDp = (metrics.heightPixels / density).toInt(),
            topInsetDp = (topInsetPx / density).toInt(),
            bottomInsetDp = (bottomInsetPx / density).toInt(),
            startInsetDp = (startInsetPx / density).toInt(),
            endInsetDp = (endInsetPx / density).toInt(),
        )
        var current = settings.normalized()
        val dialog = Dialog(activity, com.google.android.material.R.style.Theme_Material3_Dark_Dialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(20))
        }
        fun push(next: PlayerSettings) {
            current = next.normalized()
            onSettings(current)
        }

        column.addView(section(activity, dp, "播放"))
        column.addView(choiceLine(activity, dp, "倍速", "立刻作用在正在播放的这条上") {
            PlayerSettings.SPEEDS.map { speed ->
                chip(activity, dp, PlayerSettings.speedLabel(speed), current.speed == speed) {
                    push(current.copy(speed = speed))
                }
            }
        })
        column.addView(toggle(activity, dp, "循环当前", "关掉后，这一条播完就停住，再点画面从头播", current.loop) {
            push(current.copy(loop = it))
        })
        column.addView(toggle(activity, dp, "长按二倍速", "默认关闭。打开后按住画面临时 2×，松手恢复上面的倍速，不会抢走上下滑", current.longPressSpeed) {
            push(current.copy(longPressSpeed = it))
        })
        column.addView(toggle(activity, dp, "滑到新的一条就播放", "关掉后停在画面上，要点一下才播", current.autoplay) {
            push(current.copy(autoplay = it))
        })
        column.addView(toggle(activity, dp, "记住每条的进度", "再次滑回这条时从上次继续。默认关闭，所以现在仍是从头播", current.resumePosition) {
            push(current.copy(resumePosition = it))
        })
        column.addView(toggle(activity, dp, "预取下一条", "缓存相邻一条的开头。X 要等当前这条开始播放。预热打开时，下一条交给下面的静音播放器；预热关掉时按所选清晰度的真实码率写入缓存，大约 2.5 秒，最多约 3MB，没有码率时仍约 768KB。上一条始终按码率写入，上限约 1MB。当前这条重新缓冲时会先停掉这次预取。Telegram 先把正在播的这条缓冲到大约 8MB，再给下一条大约 1MB，最多大约 8MB，不会整段下载", current.prefetch) {
            push(current.copy(prefetch = it))
        })
        column.addView(toggle(activity, dp, "X 播放器预热", "默认打开。只给 X 的下一条准备一个播放器，大约 2.5 秒、最多约 3MB，不下载整段。滑到这条时如果还是它，就直接接着播，不再重新准备；只有正在看的这一条能出声。对不上就仍按原来的方式关掉再准备。关掉后不再使用这个播放器。Telegram 不用。预取关掉时这里也不会下载", current.xWarm) {
            push(current.copy(xWarm = it))
        })

        column.addView(section(activity, dp, "声音"))
        column.addView(toggle(activity, dp, "静音", "和画面右侧的声音按钮是同一个开关。音量仍用系统音量键", muted) {
            onMuted(it)
        })
        column.addView(toggle(activity, dp, "其他应用占用音频时停止", "打开时会停掉并释放播放器，这是现在的行为。关掉则只暂停", current.releaseOnAudioFocusLoss) {
            push(current.copy(releaseOnAudioFocusLoss = it))
        })
        column.addView(toggle(activity, dp, "移动网络播放前提示", "默认直接播放。打开后，蜂窝网络会先询问", current.confirmMobileData) {
            push(current.copy(confirmMobileData = it))
        })

        column.addView(section(activity, dp, "画面"))
        column.addView(note(activity, dp, "自动是现在的规则：竖屏和正方形铺满，比画面更宽的片子在竖屏里完整显示，横屏界面始终完整。"))
        column.addView(choiceLine(activity, dp, "比例", null) {
            listOf(
                ScaleMode.AUTO to "自动",
                ScaleMode.CONTAIN to "完整",
                ScaleMode.COVER to "铺满",
            ).map { (mode, label) ->
                chip(activity, dp, label, current.scale == mode) { push(current.copy(scale = mode)) }
            }
        })

        column.addView(section(activity, dp, "界面"))
        column.addView(choiceLine(activity, dp, "横屏自动隐藏", "竖屏仍然只靠右上角的隐藏 / 显示") {
            PlayerSettings.HIDE_OPTIONS_MS.map { ms ->
                val label = if (ms <= 0L) "不隐藏" else "${ms / 1000} 秒"
                chip(activity, dp, label, current.landscapeHideMs == ms) {
                    push(current.copy(landscapeHideMs = ms))
                }
            }
        })
        column.addView(toggle(activity, dp, "跟随传感器旋转", "默认关闭，仍用横屏 / 竖屏按钮。打开后手机怎么拿就怎么转", current.followSensor) {
            push(current.copy(followSensor = it))
        })
        column.addView(toggle(activity, dp, "播放页保持屏幕常亮", "默认关闭，跟系统休眠。打开后停在这个页面时屏幕不灭", current.keepScreenOn) {
            push(current.copy(keepScreenOn = it))
        })

        column.addView(section(activity, dp, "清晰度"))
        column.addView(toggle(activity, dp, "记住清晰度", "只使用实际存在的档，默认最高。X 用目录里的地址，Telegram 用这条消息里的原文件和它提供的其它清晰度。关掉后，下次打开仍从最高开始", current.rememberQuality) {
            push(current.copy(rememberQuality = it))
        })

        column.addView(section(activity, dp, "缓存"))
        column.addView(note(activity, dp, "缓存上限在下次启动应用时生效。正在播放的地址不会被改掉。"))
        column.addView(cacheLimit(activity, dp, current.cacheLimitMb) { mb ->
            push(current.copy(cacheLimitMb = mb))
        })
        column.addView(action(activity, dp, "清除播放缓存") {
            onClearCache()
        })

        column.addView(section(activity, dp, "调试"))
        column.addView(toggle(activity, dp, "调试日志", "默认关闭。打开后按上海时间记到本机文件，播放页底部显示阶段耗时。关掉应用后再打开还在。不记录登录、密钥、私聊或带参数的地址，也不会自动上传", current.debugLog) {
            push(current.copy(debugLog = it))
        })
        column.addView(action(activity, dp, "导出调试日志") {
            onExportDebug()
        })
        column.addView(note(activity, dp, "导出和导出播放列表一样，保存到你选的位置，成功后会告诉你路径。文件是去掉敏感内容的文本。关掉开关后不再写入新的明细，已经记下的仍可以导出。不会自动上传，也不会弹出系统分享。"))
        column.addView(note(activity, dp, "没有单独的音量条，也没有亮度或左右滑快进，避免和上下滑换片抢手势。解码器开关只对另一种内核有用，这里使用的是 Media3，所以不提供。"))

        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = true
            addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val titleRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(12), dp(8), dp(4))
                addView(TextView(activity).apply {
                    text = "设置"
                    setTextColor(activity.getColor(R.color.paper))
                    textSize = 18f
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(TextView(activity).apply {
                    text = "关闭"
                    setTextColor(activity.getColor(R.color.brass))
                    textSize = 16f
                    minHeight = dp(48)
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    setOnClickListener { dialog.dismiss() }
                })
            }
            addView(titleRow)
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        dialog.setContentView(panel, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        dialog.setOnDismissListener { onDismiss() }
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(GradientDrawable().apply {
                setColor(activity.getColor(R.color.ink))
                cornerRadius = dp(16).toFloat()
            })
            decorView.setPadding(0, 0, 0, 0)
            setGravity(if (frame.anchorEnd) Gravity.TOP or Gravity.END else Gravity.BOTTOM or Gravity.START)
            val attr = attributes
            attr.width = dp(frame.widthDp)
            attr.height = dp(frame.heightDp)
            if (frame.anchorEnd) {
                attr.x = endInsetPx + dp(8)
                attr.y = topInsetPx + dp(4)
            } else {
                attr.x = startInsetPx + dp(8)
                attr.y = bottomInsetPx
            }
            attributes = attr
            setDimAmount(0.45f)
        }
        return dialog
    }

    private fun section(activity: AppCompatActivity, dp: (Int) -> Int, title: String): TextView {
        return TextView(activity).apply {
            text = title
            setTextColor(activity.getColor(R.color.brass))
            textSize = 13f
            setPadding(0, dp(16), 0, dp(4))
        }
    }

    private fun note(activity: AppCompatActivity, dp: (Int) -> Int, text: String): TextView {
        return TextView(activity).apply {
            this.text = text
            setTextColor(activity.getColor(R.color.muted))
            textSize = 12f
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(2), 0, dp(6))
        }
    }

    private fun toggle(
        activity: AppCompatActivity,
        dp: (Int) -> Int,
        title: String,
        summary: String,
        checked: Boolean,
        onChange: (Boolean) -> Unit,
    ): LinearLayout {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(0, dp(6), 0, dp(6))
        }
        val text = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(activity).apply {
                this.text = title
                setTextColor(activity.getColor(R.color.paper))
                textSize = 16f
            })
            addView(TextView(activity).apply {
                this.text = summary
                setTextColor(activity.getColor(R.color.muted))
                textSize = 12f
                setPadding(0, dp(2), dp(8), 0)
            })
        }
        val switch = SwitchCompat(activity).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, value -> onChange(value) }
        }
        row.addView(text)
        row.addView(switch)
        return row
    }

    private fun choiceLine(
        activity: AppCompatActivity,
        dp: (Int) -> Int,
        title: String,
        summary: String?,
        chips: () -> List<View>,
    ): LinearLayout {
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            addView(TextView(activity).apply {
                text = title
                setTextColor(activity.getColor(R.color.paper))
                textSize = 16f
            })
            if (!summary.isNullOrBlank()) {
                addView(TextView(activity).apply {
                    text = summary
                    setTextColor(activity.getColor(R.color.muted))
                    textSize = 12f
                    setPadding(0, dp(2), 0, dp(4))
                })
            }
            val strip = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                chips().forEach { addView(it) }
            }
            addView(HorizontalScrollView(activity).apply {
                isHorizontalScrollBarEnabled = false
                addView(strip)
            })
        }
    }

    private fun chip(
        activity: AppCompatActivity,
        dp: (Int) -> Int,
        label: String,
        selected: Boolean,
        onClick: () -> Unit,
    ): TextView {
        return TextView(activity).apply {
            text = label
            minHeight = dp(40)
            minWidth = dp(48)
            gravity = Gravity.CENTER
            textSize = 14f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setTextColor(activity.getColor(if (selected) R.color.black else R.color.paper))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(activity.getColor(if (selected) R.color.brass else R.color.chip))
            }
            val margin = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            margin.marginEnd = dp(8)
            margin.topMargin = dp(6)
            layoutParams = margin
            setOnClickListener {
                onClick()
                refreshChips(activity, this)
            }
        }
    }

    private fun refreshChips(activity: AppCompatActivity, selected: TextView) {
        val parent = selected.parent as? LinearLayout ?: return
        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index) as? TextView ?: continue
            val on = child === selected
            child.setTextColor(activity.getColor(if (on) R.color.black else R.color.paper))
            (child.background as? GradientDrawable)?.setColor(activity.getColor(if (on) R.color.brass else R.color.chip))
        }
    }

    private fun cacheLimit(
        activity: AppCompatActivity,
        dp: (Int) -> Int,
        initialMb: Int,
        onChange: (Int) -> Unit,
    ): LinearLayout {
        val value = TextView(activity).apply {
            text = PlayerSettings.cacheLabel(initialMb)
            setTextColor(activity.getColor(R.color.brass))
            textSize = 16f
            gravity = Gravity.END
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(activity).apply {
                text = "缓存上限"
                setTextColor(activity.getColor(R.color.paper))
                textSize = 16f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(value)
        }
        val slider = AppCompatSeekBar(activity).apply {
            max = PlayerSettings.CACHE_STEP_COUNT - 1
            progress = PlayerSettings.cacheStepIndex(initialMb)
            minimumHeight = dp(48)
            progressTintList = ColorStateList.valueOf(activity.getColor(R.color.brass))
            thumbTintList = ColorStateList.valueOf(activity.getColor(R.color.brass))
            progressBackgroundTintList = ColorStateList.valueOf(activity.getColor(R.color.chip))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val mb = PlayerSettings.cacheMbForStep(progress)
                    value.text = PlayerSettings.cacheLabel(mb)
                    if (fromUser) onChange(mb)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    val mb = PlayerSettings.cacheMbForStep(seekBar?.progress ?: return)
                    value.text = PlayerSettings.cacheLabel(mb)
                    onChange(mb)
                }
            })
        }
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            addView(header)
            addView(slider)
            addView(note(activity, dp, "从 128 MB 到 10 GB，每档 128 MB。"))
        }
    }

    private fun action(activity: AppCompatActivity, dp: (Int) -> Int, label: String, onClick: () -> Unit): TextView {
        return TextView(activity).apply {
            text = label
            setTextColor(activity.getColor(R.color.brass))
            textSize = 16f
            minHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { onClick() }
        }
    }
}
