package com.holyvideo.app.ui.compose

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.ui.DeveloperDetailSheet
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal const val AboutRepositoryUrl = "https://github.com/0924lee/HolyVideo"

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
    var termsOpen by rememberSaveable { mutableStateOf(false) }
    val backdrop = if (Build.VERSION.SDK_INT >= Appearance.BLUR_SDK && isRuntimeShaderSupported()) {
        rememberLayerBackdrop()
    } else {
        null
    }
    BackHandler(enabled = termsOpen) { termsOpen = false }
    Box(Modifier.fillMaxSize()) {
        AboutBackdrop(
            dark = dark,
            modifier = Modifier
                .fillMaxSize()
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier),
        )
        if (termsOpen) {
            TermsPage(
                onBack = { termsOpen = false },
                extraBottom = extraBottom,
            )
        } else {
            HolyPage(
                title = hostTr("关于"),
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
                CatalogGlassCard(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    NavRow(
                        title = hostTr("项目仓库"),
                        summary = "github.com/0924lee/HolyVideo",
                        icon = HolyIcons.GitHub,
                        onClick = { openRepository(context) },
                    )
                    Hairline()
                    NavRow(
                        title = hostTr("使用条款与免责声明"),
                        summary = hostTr("中国大陆下载与传播限制与免责边界"),
                        icon = HolyIcons.WarningCircle,
                        onClick = { termsOpen = true },
                    )
                }
                DeveloperSection(backdrop = backdrop) { developer ->
                    val host = activity ?: return@DeveloperSection
                    DeveloperDetailSheet.show(host, developer)
                }
            }
        }
    }
}

@Composable
private fun TermsPage(
    onBack: () -> Unit,
    extraBottom: Dp,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    HolyPage(
        title = hostTr("使用条款与免责声明"),
        onBack = onBack,
        extraBottom = extraBottom,
        canvas = Color.Transparent,
    ) {
        Text(
            "请在使用前阅读以下条款，尤其是中国大陆下载与传播限制。本页与 LICENSE 中的许可及链接例外共同适用；如有冲突，以 LICENSE 的正式文本为准。",
            modifier = Modifier.padding(top = 8.dp, bottom = 14.dp),
            color = colors.onSurfaceVariantSummary,
            style = styles.footnote1,
        )
        CatalogGlassCard {
            TermsSection(
                title = hostTr("1. 中国大陆下载与传播限制"),
                body = "禁止在中国大陆地区下载、复制、分享或传播 HolyVideo 及通过本软件获取的相关资源，也不得提供相关下载链接或传播服务。本条也适用于安装包、更新包、镜像与转发。",
            )
            Hairline()
            TermsSection(
                title = hostTr("2. 年龄与使用资格"),
                body = "HolyVideo 仅面向年满 18 周岁且达到所在地法律要求年龄的用户。请自行确认使用行为符合当地法律、内容来源服务条款和平台规则；不符合条件时，请停止使用。",
            )
            Hairline()
            TermsSection(
                title = hostTr("3. 第三方内容与权利"),
                body = "应用展示的内容、封面、标签和媒体地址由第三方提供，相关权利属于各自权利人。可访问不代表已获得复制、下载或传播授权，请只访问你有权访问的内容。本项目按 GPLv3 许可，并包含 LICENSE 中列明的 OpenSSL 与 Google Play 服务库链接例外；软件许可不改变第三方内容及库的权利归属。",
            )
            Hairline()
            TermsSection(
                title = hostTr("4. 使用风险与责任"),
                body = "第三方内容、网络线路和服务可能变更、失效或中断，HolyVideo 不保证其准确性、完整性、适宜性或持续可用性。请自行备份重要数据，并对自己使用本软件的操作以及违法、侵权行为负责。",
            )
            Hairline()
            TermsSection(
                title = hostTr("5. 免责边界"),
                body = "在适用法律允许的范围内，项目维护者对第三方内容、服务中断及并非由其造成的损失不承担责任。本页不排除或限制依法不得免除的责任。",
            )
            Hairline()
            TermsSection(
                title = hostTr("6. 协议确认"),
                body = "本页为阅读说明，不设签署或勾选流程，也不改变 LICENSE 的许可条款。请在使用前确认已阅读并理解上述限制与免责说明；如不同意，请停止使用并卸载应用。",
            )
        }
    }
}

@Composable
private fun TermsSection(
    title: String,
    body: String,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(
            title,
            color = colors.primary,
            style = styles.footnote1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            body,
            modifier = Modifier.padding(top = 6.dp),
            color = colors.onSurface,
            style = styles.body2,
        )
    }
}

private fun openRepository(context: Context) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(AboutRepositoryUrl)).apply {
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
        ScreenLog.action("settings", "repository")
    } catch (_: ActivityNotFoundException) {
        ScreenLog.fail("settings", "repository")
        Toast.makeText(context, hostText(context, "没有可以打开链接的浏览器"), Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        ScreenLog.fail("settings", "repository")
        Toast.makeText(context, hostText(context, "无法打开项目仓库"), Toast.LENGTH_SHORT).show()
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
