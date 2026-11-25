package com.holyvideo.app.ui

import android.graphics.Bitmap
import android.os.Looper
import android.view.View.MeasureSpec
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import android.view.View
import com.holyvideo.app.pikpak.PikPakFolder
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.GroupedSurface
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.PikPakCollectForm
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Host renders of the folder picker. These are not phone screenshots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class PikPakFolderHostTest {
    @Test
    fun lightFolderCardShowsTheImportActionBeforeTheLongNames() {
        val text = render("pikpak-folders-light.png", light = true)
        assertTrue(text, text.contains("用这个文件夹"))
        assertTrue(text, text.contains("上一级"))
        assertTrue(text, text.contains("251196161613132"))
        assertTrue(text.indexOf("用这个文件夹") < text.indexOf("251196161613132"))
        assertTrue(text, text.contains("退出登录"))
        assertTrue(text, text.contains("清除登录"))
    }

    @Test
    fun loginFormIsTheStageBeforeTheFolderList() {
        val light = render("pikpak-login-light-not-a-phone.png", light = true, loggedIn = false)
        val dark = render("pikpak-login-dark-not-a-phone.png", light = false, loggedIn = false)
        assertTrue(light, light.contains("登录"))
        assertTrue(light, !light.contains("用这个文件夹"))
        assertTrue(dark, dark.contains("账号"))
    }

    @Test
    fun darkFolderCardKeepsTheSameActions() {
        val text = render("pikpak-folders-dark.png", light = false)
        assertTrue(text, text.contains("用这个文件夹"))
        assertTrue(text, text.contains("子文件夹"))
        assertTrue(text.contains("2512225421313"))
    }

    private fun render(name: String, light: Boolean, loggedIn: Boolean = true): String {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val state = PikPakCollectUi(
            loggedIn = loggedIn,
            account = "账号",
            path = listOf(PikPakFolder("pack", "Pack From Shared"), PikPakFolder("nested", "当前文件夹")),
            folders = listOf(
                PikPakFolder("1", "123"),
                PikPakFolder("2", "251196161613132"),
                PikPakFolder("3", "2512225421313"),
                PikPakFolder("4", "2610234645688651123"),
            ),
        )
        page.setContent {
            HolyTheme(Appearance(choice = if (light) ThemeChoice.Light else ThemeChoice.Dark)) {
                androidx.compose.foundation.layout.Column(
                    Modifier
                        .fillMaxSize()
                        .background(GroupedSurface.page(top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme))
                        .verticalScroll(rememberScrollState()),
                ) {
                    PikPakCollectForm(
                        state = state,
                        onLogin = { _, _, _ -> },
                        onLogout = {},
                        onForget = {},
                        onOpen = {},
                        onUp = {},
                        onImport = {},
                        onCancel = {},
                        onRetry = {},
                        onPlay = {},
                    )
                }
            }
        }
        pump(page)
        val shown = visibleText(page)
        val bitmap = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
        page.draw(android.graphics.Canvas(bitmap))
        val dir = File(repoRoot(), "build/pikpak-folder-previews")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(bitmap.getPixel(540, 400) != 0)
        return shown
    }

    private fun pump(host: ComposeView) {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        val width = 1080
        val height = 1920
        val widthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
        val heightSpec = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
        val root = host.rootView
        repeat(12) {
            shadowOf(Looper.getMainLooper()).idleFor(32, TimeUnit.MILLISECONDS)
            root.measure(widthSpec, heightSpec)
            root.layout(0, 0, width, height)
        }
    }

    private fun visibleText(host: View): String {
        val android = findCompose(host) ?: return ""
        val owner = android.javaClass.methods.first { it.name == "getSemanticsOwner" && it.parameterCount == 0 }.invoke(android)
        val root = owner.javaClass.methods.first { it.name == "getUnmergedRootSemanticsNode" && it.parameterCount == 0 }.invoke(owner)
        val found = ArrayList<String>()
        fun walk(node: Any) {
            val config = node.javaClass.getMethod("getConfig").invoke(node) as SemanticsConfiguration
            config.getOrNull(SemanticsProperties.Text)?.joinToString("")?.takeIf { it.isNotBlank() }?.let { found += it }
            val children = node.javaClass.methods.first { it.name == "getChildren" && it.parameterCount == 0 }.invoke(node) as List<*>
            children.filterNotNull().forEach { walk(it) }
        }
        walk(root)
        return found.joinToString("\n")
    }

    private fun findCompose(view: View): View? {
        if (view.javaClass.name == "androidx.compose.ui.platform.AndroidComposeView") return view
        if (view is android.view.ViewGroup) {
            for (index in 0 until view.childCount) {
                findCompose(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    private fun repoRoot(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "settings.gradle.kts").exists()) dir = dir.parentFile
        return dir
    }

    class HostActivity : AppCompatActivity()
}
