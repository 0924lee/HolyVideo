package com.holyvideo.app.ui.compose

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Opens the embedded LeePark UI. Website playback stays inside that activity. */
internal fun openLeePark(context: Context) {
    val intent = Intent(context, com.Leepark.Lee_park.MainActivity::class.java)
    if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

@Composable
internal fun LeeParkImportEntry() {
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    var opened by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(
            "网站列表、分类、搜索、详情、播放和设置都在 LeePark 里。",
            color = colors.onSurfaceVariantSummary,
            style = styles.footnote1,
        )
        Column(Modifier.padding(top = 12.dp)) {
            GuideButton(
                label = "进入 LeePark",
                successCopy = "已打开",
                failureCopy = "没有打开",
                successPulse = opened,
                failurePulse = 0,
                primary = true,
                onClick = {
                    openLeePark(context)
                    opened += 1
                    true
                },
            )
        }
    }
}
