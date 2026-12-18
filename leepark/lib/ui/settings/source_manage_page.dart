import 'package:file_picker/file_picker.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:path/path.dart' as p;

import '../../core/localization.dart';
import '../../core/models.dart';
import '../../core/settings.dart';
import '../../engine/source_manager.dart';
import '../../engine/source_updater.dart';
import '../nav.dart';
import '../theme.dart';
import '../updates/update_prompt.dart';
import '../widgets/common.dart';
import '../widgets/confirm_reset.dart';
import '../widgets/progress_ring.dart';
import 'domain_order_page.dart';
import 'source_display_order_controls.dart';
import 'source_install.dart';

/// Enable/disable and edit the persistent baseline order of sources,
/// and install new source plugins from a URL or a repository index.
class SourceManagePage extends StatefulWidget {
  const SourceManagePage({super.key, this.updater});

  final SourceUpdater? updater;

  @override
  State<SourceManagePage> createState() => _SourceManagePageState();
}

class _SourceManagePageState extends State<SourceManagePage> {
  SourceCategory? _category;

  @override
  Widget build(BuildContext context) {
    final sm = SourceManager.instance;
    final settings = AppSettings.instance;
    final updates = widget.updater ?? SourceUpdater.instance;
    return Scaffold(
      appBar: AppBar(title: Text(tr('站点管理'))),
      floatingActionButton: FloatingActionButton.extended(
        onPressed: () => _install(context),
        icon: const Icon(Icons.add_rounded),
        label: SelectionContainer.disabled(child: Text(tr('添加站点'))),
      ),
      body: SettingsBody(
        child: ListenableBuilder(
          listenable: Listenable.merge([sm, settings, updates]),
          builder: (context, _) {
            final all = sm.all;
            final list = _category == null
                ? all
                : all
                      .where(
                        (s) =>
                            (s.manifest?.category ?? SourceCategory.other) ==
                            _category,
                      )
                      .toList();
            return ReorderableListView.builder(
              padding: const EdgeInsets.fromLTRB(0, 8, 0, 96),
              header: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  SourceDisplayOrderControls(
                    sorter: sm.displayOrder,
                    loaded: sm.loaded,
                  ),
                  RowGroup(
                    title: tr('站点设置'),
                    children: [
                      ListTile(
                        leading: const Icon(Icons.swap_vert_rounded),
                        title: SelectionContainer.disabled(
                          child: Text(tr('分类顺序')),
                        ),
                        trailing: const Icon(Icons.chevron_right_rounded),
                        onTap: () => Nav.push(context, const DomainOrderPage()),
                      ),
                      ListTile(
                        leading: const Icon(Icons.restore_rounded),
                        trailing: const Icon(Icons.chevron_right_rounded),
                        title: SelectionContainer.disabled(
                          child: Text(tr('恢复站点默认顺序')),
                        ),
                        subtitle: SelectionContainer.disabled(
                          child: Text(tr('按内容质量、站点口碑和接入完整度推荐排列。')),
                        ),
                        onTap: () => confirmReset(
                          context,
                          title: '恢复站点默认顺序',
                          message: '将替换当前手动排列的站点顺序，是否继续？',
                          reset: () async {
                            sm.resetOrderToDefault();
                            await sm.flush();
                          },
                        ),
                      ),
                      ListTile(
                        leading: const Icon(
                          Icons.settings_backup_restore_rounded,
                        ),
                        trailing: const Icon(Icons.chevron_right_rounded),
                        title: SelectionContainer.disabled(
                          child: Text(tr('一键恢复内置')),
                        ),
                        subtitle: SelectionContainer.disabled(
                          child: Text(tr('将所有内置站点恢复为安装包内置版本，保留账号与设置。')),
                        ),
                        onTap: () => _resetAllBuiltins(context, sm),
                      ),
                    ],
                  ),
                  RowGroup(
                    title: tr('检查更新'),
                    children: [
                      SwitchListTile.adaptive(
                        title: SelectionContainer.disabled(
                          child: Text(tr('启动时检查插件更新')),
                        ),
                        subtitle: SelectionContainer.disabled(
                          child: Text(tr('每次启动检查官方插件，有更新时提示，确认后才安装。')),
                        ),
                        value: settings.autoSourceUpdates,
                        onChanged: (value) =>
                            settings.autoSourceUpdates = value,
                      ),
                      Padding(
                        padding: const EdgeInsets.fromLTRB(16, 0, 16, 12),
                        child: OutlinedButton.icon(
                          onPressed: updates.running
                              ? null
                              : () => _update(context, updates),
                          icon: updates.running
                              ? const SizedBox(
                                  width: 18,
                                  height: 18,
                                  child: CircularProgressIndicator(
                                    strokeWidth: 2,
                                  ),
                                )
                              : const Icon(Icons.system_update_alt_rounded),
                          label: SelectionContainer.disabled(
                            child: Text(
                              tr(updates.running ? '正在检查官方站点更新…' : '立即检查更新'),
                            ),
                          ),
                        ),
                      ),
                      if (updates.lastResult?.available.isNotEmpty ?? false)
                        Padding(
                          padding: const EdgeInsets.fromLTRB(16, 0, 16, 12),
                          child: OutlinedButton.icon(
                            onPressed: updates.running
                                ? null
                                : () => _update(context, updates),
                            icon: const Icon(Icons.new_releases_outlined),
                            label: SelectionContainer.disabled(
                              child: Text(
                                tr('发现 {count} 个插件更新', {
                                  'count': updates.lastResult!.available.length,
                                }),
                              ),
                            ),
                          ),
                        ),
                    ],
                  ),
                  Padding(
                    padding: const EdgeInsets.only(bottom: Gap.s),
                    child: SizedBox(
                      height: 48,
                      child: ListView(
                        scrollDirection: Axis.horizontal,
                        padding: const EdgeInsets.symmetric(
                          horizontal: Gap.page,
                        ),
                        children: [
                          SelectionChip(
                            label: tr('全部'),
                            selected: _category == null,
                            onSelected: (_) => setState(() => _category = null),
                          ),
                          for (final category in settings.domainOrder)
                            Padding(
                              padding: const EdgeInsetsDirectional.only(
                                start: Gap.s,
                              ),
                              child: SelectionChip(
                                label: category.label,
                                selected: _category == category,
                                onSelected: (_) =>
                                    setState(() => _category = category),
                              ),
                            ),
                        ],
                      ),
                    ),
                  ),
                  Padding(
                    padding: const EdgeInsets.fromLTRB(
                      Gap.page,
                      0,
                      Gap.page,
                      Gap.s,
                    ),
                    child: Text(
                      tr('拖动修改保存的站点顺序。测速只临时调整显示，恢复原显示顺序后按此排列。'),
                      style: context.text.bodySmall?.copyWith(
                        color: context.colors.onSurfaceVariant,
                      ),
                    ),
                  ),
                ],
              ),
              itemCount: list.length,
              onReorderItem: (oldIndex, newIndex) => sm.reorder(
                all.indexOf(list[oldIndex]),
                all.indexOf(list[newIndex]),
              ),
              itemBuilder: (context, i) {
                final s = list[i];
                final m = s.manifest;
                final probe = sm.displayOrder.results[s.key];
                return HairlineItem(
                  key: ValueKey(s.key),
                  child: ListTile(
                    leading: SourceAvatar(s.key, size: 40),
                    title: SelectionContainer.disabled(
                      child: Text(
                        s.name,
                        style: const TextStyle(fontWeight: FontWeight.w600),
                      ),
                    ),
                    subtitle: SelectionContainer.disabled(
                      child: Text(
                        s.loadError != null
                            ? tr('加载失败：{value0}', {'value0': s.loadError})
                            : 'v${s.version} · ${(m?.category ?? SourceCategory.other).label}${s.origin == 'official'
                                  ? ' · ${tr('官方')}'
                                  : s.origin == 'builtin'
                                  ? ' · ${tr('内置')}'
                                  : ''}${s.sha256.isNotEmpty ? ' · ${s.sha256.substring(0, 8)}' : ''}${probe == null ? '' : ' · ${sourceProbeLabel(probe)}'}',
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: s.loadError != null
                            ? TextStyle(color: context.colors.error)
                            : null,
                      ),
                    ),
                    onTap: m == null
                        ? null
                        : () => Nav.openSourceSettings(context, s.key),
                    trailing: SelectionContainer.disabled(
                      child: Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          Switch.adaptive(
                            value: s.enabled,
                            onChanged: (v) => sm.setEnabled(s.key, v),
                          ),
                          if (m != null)
                            const Icon(Icons.chevron_right_rounded),
                          ReorderableDragStartListener(
                            index: i,
                            child: const Padding(
                              padding: EdgeInsets.all(8),
                              child: Icon(Icons.drag_handle_rounded),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                );
              },
            );
          },
        ),
      ),
    );
  }

  Future<void> _resetAllBuiltins(BuildContext context, SourceManager sm) async {
    final confirmed = await confirmAction(
      context,
      title: tr('一键恢复内置'),
      message: tr('将使用安装包内置的站点插件替换全部内置站点，账号与设置保留。是否继续？'),
      confirmLabel: tr('恢复'),
    );
    if (!confirmed || !context.mounted) return;
    try {
      final failures = await showProgressOperation<Map<String, String>>(
        context,
        tr('正在恢复内置站点'),
        (report) => sm.resetAllBuiltins(onProgress: report),
      );
      if (!context.mounted) return;
      if (failures.isNotEmpty) {
        await showDialog<void>(
          context: context,
          builder: (ctx) => AlertDialog(
            scrollable: true,
            title: Text(tr('恢复内置站点失败')),
            content: SingleChildScrollView(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  for (final failure in failures.entries)
                    Padding(
                      padding: const EdgeInsets.only(bottom: Gap.s),
                      child: Text('${failure.key}\n${failure.value}'),
                    ),
                ],
              ),
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(ctx),
                child: SelectionContainer.disabled(child: Text(tr('关闭'))),
              ),
            ],
          ),
        );
        return;
      }
      context.toast(tr('已恢复'));
    } catch (_) {
      if (context.mounted) context.toast(tr('恢复失败，请重试'));
    }
  }

  Future<void> _update(BuildContext context, SourceUpdater updates) async {
    try {
      final result = await updates.checkNow();
      if (!context.mounted) return;
      if (result.hasChanges) {
        await showSourceUpdatePrompt(context, result, updates);
      } else {
        await showSourceUpdateResult(context, result);
      }
    } catch (_) {
      if (context.mounted) {
        context.toast(tr('无法检查官方插件更新，请检查网络后重试'));
      }
    }
  }

  Future<void> _install(BuildContext context) async {
    final choice = await showDialog<_InstallChoice>(
      context: context,
      builder: (_) => const _InstallDialog(),
    );
    if (choice == null || !context.mounted) return;
    if (choice is _LocalFileChoice) {
      await installSourceFromFile(context, choice.bytes, fileName: choice.name);
      return;
    }
    final url = (choice as _UrlChoice).url;
    if (url.isEmpty) return;
    try {
      if (Uri.tryParse(url)?.path.toLowerCase().endsWith('.json') == true) {
        final entries = await SourceManager.instance.fetchRepository(url);
        if (context.mounted) {
          await Nav.push(context, _RepoPage(url: url, entries: entries));
        }
      } else {
        await installSourceFromUrl(context, url);
      }
    } catch (e) {
      if (context.mounted) {
        context.toast(tr('安装失败：{value0}', {'value0': e.asSourceError.message}));
      }
    }
  }
}

class _RepoPage extends StatefulWidget {
  const _RepoPage({required this.url, required this.entries});
  final String url;
  final List<RepoEntry> entries;

  @override
  State<_RepoPage> createState() => _RepoPageState();
}

class _RepoPageState extends State<_RepoPage> {
  final Set<String> _busy = {};

  @override
  Widget build(BuildContext context) {
    final sm = SourceManager.instance;
    return Scaffold(
      appBar: AppBar(title: Text(Uri.parse(widget.url).host)),
      body: SettingsBody(
        child: ListenableBuilder(
          listenable: sm,
          builder: (context, _) => ListView.builder(
            padding: const EdgeInsets.symmetric(vertical: Gap.m),
            itemCount: widget.entries.length,
            itemBuilder: (context, i) {
              final e = widget.entries[i];
              final installed = sm[e.key];
              final canUpdate =
                  installed != null &&
                  SourceManager.isNewer(e.version, installed.version);
              return RowGroup(
                children: [
                  ListTile(
                    title: SelectionContainer.disabled(
                      child: Text(
                        e.name,
                        style: const TextStyle(fontWeight: FontWeight.w600),
                      ),
                    ),
                    subtitle: SelectionContainer.disabled(
                      child: Text(
                        'v${e.version}${e.description.isNotEmpty ? ' · ${e.description}' : ''}',
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                      ),
                    ),
                    trailing: SelectionContainer.disabled(
                      child: _busy.contains(e.key)
                          ? const SizedBox(
                              width: 20,
                              height: 20,
                              child: CircularProgressIndicator(strokeWidth: 2),
                            )
                          : installed != null && !canUpdate
                          ? Tag(tr('已安装'))
                          : FilledButton.tonal(
                              onPressed: () async {
                                setState(() => _busy.add(e.key));
                                try {
                                  await installSourceFromUrl(
                                    context,
                                    e.url,
                                    expectedSha256: e.sha256,
                                    expectedKey: e.key,
                                  );
                                } finally {
                                  if (mounted) {
                                    setState(() => _busy.remove(e.key));
                                  }
                                }
                              },
                              child: Text(canUpdate ? tr('更新') : tr('安装')),
                            ),
                    ),
                  ),
                ],
              );
            },
          ),
        ),
      ),
    );
  }
}

/// What the user chose in the "添加站点" dialog: a URL, or a local .js file already read into memory.
sealed class _InstallChoice {
  const _InstallChoice();
}

class _UrlChoice extends _InstallChoice {
  const _UrlChoice(this.url);
  final String url;
}

class _LocalFileChoice extends _InstallChoice {
  const _LocalFileChoice(this.bytes, this.name);
  final Uint8List bytes;
  final String name;
}

/// Scripts are small; refuse anything implausibly large before decoding it.
const _maxLocalScriptBytes = 8 * 1024 * 1024;

class _InstallDialog extends StatefulWidget {
  const _InstallDialog();
  @override
  State<_InstallDialog> createState() => _InstallDialogState();
}

class _InstallDialogState extends State<_InstallDialog> {
  final c = TextEditingController();

  @override
  void dispose() {
    c.dispose();
    super.dispose();
  }

  Future<void> _paste() async {
    try {
      final text = (await Clipboard.getData(Clipboard.kTextPlain))?.text;
      if (mounted && text != null) c.text = text.trim();
    } catch (_) {
      if (mounted) context.toast(tr('无法读取剪贴板，请重试'));
    }
  }

  bool _picking = false;

  Future<void> _pickLocalFile() async {
    if (_picking) return;
    setState(() => _picking = true);
    try {
      final file = await FilePicker.pickFile(
        dialogTitle: tr('选择 .js 文件'),
        type: FileType.custom,
        allowedExtensions: const ['js'],
      );
      if (file == null || !mounted) return;
      final name = p.basename(file.xFile.name);
      // Some Android pickers ignore the extension filter; check it here.
      if (!name.toLowerCase().endsWith('.js')) {
        context.toast(tr('请选择 .js 文件'));
        return;
      }
      if (await file.xFile.length() > _maxLocalScriptBytes) {
        if (mounted) context.toast(tr('文件过大，请选择站点脚本（.js）文件'));
        return;
      }
      final bytes = await file.xFile.readAsBytes();
      if (mounted) Navigator.pop(context, _LocalFileChoice(bytes, name));
    } catch (_) {
      if (mounted) context.toast(tr('无法读取文件，请重试'));
    } finally {
      if (mounted) setState(() => _picking = false);
    }
  }

  @override
  Widget build(BuildContext context) => AlertDialog(
    title: Text(tr('添加站点')),
    content: SingleChildScrollView(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(tr('输入站点脚本（.js）或站点仓库（index.json）的地址。')),
          const SizedBox(height: 12),
          TextField(
            controller: c,
            autofocus: true,
            keyboardType: TextInputType.url,
            decoration: InputDecoration(
              hintText: tr('https://…/source.js 或 …/index.json'),
              suffixIcon: IconButton(
                tooltip: tr('粘贴'),
                icon: const Icon(Icons.content_paste_rounded),
                onPressed: _paste,
              ),
            ),
          ),
          const SizedBox(height: 12),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: OutlinedButton.icon(
              onPressed: _picking ? null : _pickLocalFile,
              icon: const Icon(Icons.folder_open_rounded),
              label: SelectionContainer.disabled(child: Text(tr('选择 .js 文件'))),
            ),
          ),
          const SizedBox(height: 8),
          Text(
            tr('只安装你信任的站点：站点脚本可以访问网络，并读取它所属站点的登录信息。'),
            style: Theme.of(context).textTheme.bodySmall
                ?.copyWith(color: Theme.of(context).colorScheme.error),
          ),
        ],
      ),
    ),
    actions: [
      TextButton(
        onPressed: () => Navigator.pop(context),
        child: SelectionContainer.disabled(child: Text(tr('取消'))),
      ),
      FilledButton(
        onPressed: () => Navigator.pop(context, _UrlChoice(c.text.trim())),
        child: SelectionContainer.disabled(child: Text(tr('下一步'))),
      ),
    ],
  );
}
