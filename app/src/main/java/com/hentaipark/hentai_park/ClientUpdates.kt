package com.hentaipark.hentai_park

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.holyvideo.app.leepark.miuix3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import org.json.JSONObject
import uniffi.park_ffi.*

/**
 * 插件更新检查与启动时提醒。LeePark 自身的应用更新功能已移除，
 * 这里只保留站点插件的更新检查；手动检查与开关位于站点管理的“检查更新”。
 */
@Composable
internal fun ClientUpdates(
    prefs: ReaderPreferences,
    homeVisible: Boolean,
    onReview: (List<PluginChange>) -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val current = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf(emptyList<PluginChange>()) }
    fun clearPending() {
        pending.forEach { it.close() }
        pending = emptyList()
    }
    DisposableEffect(Unit) { onDispose { clearPending() } }
    LaunchedEffect(Unit) {
        if (prefs.incognito || !prefs.autoSourceUpdates) return@LaunchedEffect
        try {
            sourceCall(context) { service, request -> service.checkAllPluginUpdates(current, request) }.use { changes ->
                clearPending()
                pending = changes.items().filter { change ->
                    val entry = JSONObject(change.description()).optJSONObject("entry")
                    val keep = prefs.autoSourceUpdates &&
                        (entry == null || prefs.ignoredPluginVersions.optString(entry.getString("key")) != entry.getString("version"))
                    if (!keep) change.close()
                    keep
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 启动时未取得官方清单，下次检查仍使用原有插件。
        }
    }
    if (resumed && pending.isNotEmpty() && homeVisible && prefs.autoSourceUpdates) {
        val updates = remember(pending) {
            pending.mapNotNull { change ->
                JSONObject(change.description()).optJSONObject("entry")?.let { change to it }
            }.toMap()
        }
        var saving by remember(pending) { mutableStateOf(false) }
        var saveFailed by remember(pending) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!saving) clearPending() },
            title = { Text(prefs.tr("发现 {count} 个插件更新", mapOf("count" to pending.size.toString()))) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(prefs.tr("确认前请核对插件来源和版本。"))
                    if (updates.isNotEmpty()) TextButton(enabled = !saving, onClick = {
                        saving = true
                        scope.launch {
                            try {
                                prefs.ignorePluginUpdates(updates.values.associate { it.getString("key") to it.getString("version") })
                                pending = pending.filterNot { it in updates }
                                updates.keys.forEach { it.close() }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                saveFailed = true
                            } finally {
                                saving = false
                            }
                        }
                    }) { Text(prefs.tr("不再提醒")) }
                    if (saveFailed) Text(prefs.tr("无法保存提醒设置，请重试"))
                }
            },
            confirmButton = {
                TextButton(enabled = !saving, onClick = {
                    val transfer = pending
                    pending = emptyList()
                    onReview(transfer)
                }) { Text(prefs.tr("预览")) }
            },
            dismissButton = {
                TextButton(enabled = !saving, onClick = { clearPending() }) { Text(prefs.tr("稍后")) }
            },
        )
    }
}
