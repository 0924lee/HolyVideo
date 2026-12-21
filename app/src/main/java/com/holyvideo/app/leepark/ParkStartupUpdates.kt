package com.holyvideo.app.leepark

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject

import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.park_ffi.PluginChange

/** 从 PluginChange.description() JSON 中读取 (key, 新版本)；兼容 entry/existing 两种结构。 */
internal fun pluginChangeIdentity(descriptionJson: String): Pair<String, String>? {
    val desc = runCatching { JSONObject(descriptionJson) }.getOrNull() ?: return null
    val entry = desc.optJSONObject("entry")
    val existing = desc.optJSONObject("existing")
    val key = entry?.optString("key").orEmpty().ifBlank { existing?.optString("key").orEmpty() }
    val version = entry?.optString("version").orEmpty().ifBlank { existing?.optString("version").orEmpty() }
    if (key.isBlank() || version.isBlank()) return null
    return key to version
}

/** 已忽略版本判定：ignoredSourceUpdates[key] == 新版本时跳过提醒（大小写/空白按原值）。 */
internal fun isIgnoredSourceUpdate(key: String, newVersion: String, ignored: Map<String, String>): Boolean =
    key.isNotBlank() && newVersion.isNotBlank() && ignored[key] == newVersion

/**
 * 启动时自动插件更新提醒（旧 LeePark `StartupUpdateCheck` / 上游 `ClientUpdates` 的原生版）：
 * 仅在 prefs.autoSourceUpdates 开启时、由 ParkShell 启动检查后显示；已忽略版本在进入前被过滤，
 * 用户可核对后更新所选、全部不再提醒或稍后；只更新插件脚本，不下载/安装 APK，不触碰宿主 OTA。
 */
@Composable
fun StartupPluginUpdatesSheet(
    updates: List<PluginChange>?,
    selectedKeys: Set<String>,
    busy: Boolean,
    message: String?,
    onToggle: (String, Boolean) -> Unit,
    onLater: () -> Unit,
    onIgnoreAll: () -> Unit,
    onApply: (List<PluginChange>) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    ParkBottomSheet(
        show = updates != null,
        onDismiss = { if (!busy) onLater() },
        title = "发现 ${updates?.size ?: 0} 个插件更新",
    ) {
        if (updates != null) {
            val rows = remember(updates) {
                updates.map { change ->
                    val desc = runCatching { JSONObject(change.description()) }.getOrDefault(JSONObject())
                    val existing = desc.optJSONObject("existing")
                    val entry = desc.optJSONObject("entry")
                    Triple(change, existing, entry)
                }
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    "启动时检查插件更新已开启（可在「插件管理 → 更新提醒」关闭或管理忽略版本）。确认前请核对插件来源与版本；更新会逐个预览校验后安装，不安装 APK、不覆盖宿主 OTA。",
                    color = colors.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote1,
                )
                rows.forEach { (_, existing, entry) ->
                    val key = entry?.optString("key").orEmpty().ifBlank { existing?.optString("key").orEmpty() }
                    val selected = key in selectedKeys
                    ParkCheckboxRow(
                        title = entry?.optString("name").orEmpty().ifBlank { existing?.optString("name").orEmpty().ifBlank { key } },
                        summary = "${existing?.optString("version").orEmpty().ifBlank { "?" }} → ${entry?.optString("version").orEmpty().ifBlank { "?" }} · $key",
                        checked = selected,
                        enabled = !busy,
                        onCheckedChange = { checked -> if (key.isNotBlank()) onToggle(key, checked) },
                    )
                }
                message?.let {
                    Text(
                        it,
                        modifier = Modifier.padding(top = 6.dp).fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        color = colors.error,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                }
                Text(
                    "「不再提醒」会记录这些插件版本到忽略列表，后续启动/检查不再提示同版本；「稍后」仅本次关闭。",
                    modifier = Modifier.padding(top = 6.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote2,
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ParkButton("稍后", onLater, Modifier.weight(1f).height(40.dp), enabled = !busy, primary = false)
                    ParkButton("不再提醒", onIgnoreAll, Modifier.weight(1f).height(40.dp), enabled = !busy, primary = false)
                    val chosen = rows.mapNotNull { (change, _, entry) ->
                        val key = entry?.optString("key").orEmpty()
                        if (key.isNotBlank() && key in selectedKeys) change else null
                    }
                    ParkButton(
                        if (busy) "正在更新…" else "更新所选（${chosen.size}）",
                        { if (!busy && chosen.isNotEmpty()) onApply(chosen) },
                        Modifier.weight(1f).height(40.dp),
                        enabled = !busy && chosen.isNotEmpty(),
                    )
                }
            }
        }
    }
}
