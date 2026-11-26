package com.holyvideo.app.ui.compose

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.appcompat.app.AppCompatActivity
import android.content.pm.PackageManager
import android.os.Build
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.ui.DeveloperDetailSheet
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun AboutScreen(
    onBack: () -> Unit,
    extraBottom: Dp = 0.dp,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val dark = colors.background.luminance() < 0.5f
    val context = LocalContext.current
    val activity = context as? AppCompatActivity
    val versionName = remember(context) { installedVersionName(context) }
    val icon = remember(context) { installedIcon(context) }
    val backdrop = if (Build.VERSION.SDK_INT >= Appearance.BLUR_SDK && isRuntimeShaderSupported()) {
        rememberLayerBackdrop()
    } else {
        null
    }
    Box(Modifier.fillMaxSize()) {
        AboutBackdrop(
            dark = dark,
            modifier = Modifier
                .fillMaxSize()
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier),
        )
        HolyPage(
            title = "关于",
            onBack = onBack,
            extraBottom = extraBottom,
            canvas = Color.Transparent,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(top = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    bitmap = icon,
                    contentDescription = "HolyVideo",
                    modifier = Modifier.size(96.dp).clip(RoundedCornerShape(24.dp)),
                    contentScale = ContentScale.Fit,
                )
                Text(
                    versionName,
                    modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = styles.body2,
                    maxLines = 1,
                )
            }
            DeveloperSection(backdrop = backdrop) { developer ->
                val host = activity ?: return@DeveloperSection
                DeveloperDetailSheet.show(host, developer)
            }
        }
    }
}

internal fun installedIcon(context: android.content.Context): androidx.compose.ui.graphics.ImageBitmap {
    val installed = runCatching { context.packageManager.getApplicationIcon(context.packageName) }.getOrNull()
    val bitmap = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    if (installed != null) {
        installed.setBounds(0, 0, canvas.width, canvas.height)
        installed.draw(canvas)
    } else {
        canvas.drawColor(context.getColor(com.holyvideo.app.R.color.ic_launcher_background))
        val foreground = context.getDrawable(com.holyvideo.app.R.drawable.ic_launcher_foreground)
        foreground?.setBounds(0, 0, canvas.width, canvas.height)
        foreground?.draw(canvas)
    }
    return bitmap.asImageBitmap()
}

internal fun installedVersionName(context: android.content.Context): String {
    val modern = if (Build.VERSION.SDK_INT >= 33) {
        runCatching {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0),
            ).versionName
        }.getOrNull()
    } else {
        null
    }
    if (!modern.isNullOrBlank()) return modern
    @Suppress("DEPRECATION")
    val legacy = context.packageManager.getPackageInfo(context.packageName, 0).versionName
    return legacy?.takeIf { it.isNotBlank() } ?: ""
}
