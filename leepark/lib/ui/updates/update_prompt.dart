import 'package:flutter/material.dart';

import '../../core/localization.dart';
import '../../core/settings.dart';
import '../../core/versions.dart';
import '../../engine/source_updater.dart';
import '../kit/components.dart';
import '../kit/reminder_prompt.dart';
import '../kit/tokens.dart';
import '../theme.dart';
import '../widgets/progress_ring.dart';

class _UpdateSection extends StatelessWidget {
  const _UpdateSection({
    required this.title,
    required this.children,
    this.action,
  });
  final String title;
  final List<Widget> children;
  final Widget? action;

  @override
  Widget build(BuildContext context) => Column(
    mainAxisSize: MainAxisSize.min,
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      Row(
        children: [
          Expanded(child: Text(title, style: context.text.titleSmall)),
          if (action != null) ...[const SizedBox(width: Gap.s), action!],
        ],
      ),
      if (children.isNotEmpty) ...[
        const SizedBox(height: Gap.s),
        for (var i = 0; i < children.length; i++) ...[
          if (i > 0) const Divider(height: Gap.l),
          children[i],
        ],
      ],
    ],
  );
}

class _VersionTransition extends StatelessWidget {
  const _VersionTransition({
    required this.currentVersion,
    required this.latestVersion,
  });
  final String currentVersion;
  final String latestVersion;

  @override
  Widget build(BuildContext context) => Wrap(
    spacing: Gap.s,
    runSpacing: Gap.xs,
    crossAxisAlignment: WrapCrossAlignment.center,
    children: [
      Text(
        'v$currentVersion',
        style: context.text.bodySmall?.copyWith(
          color: context.colors.onSurfaceVariant,
        ),
      ),
      ExcludeSemantics(
        child: Icon(
          Icons.arrow_forward_rounded,
          size: 16,
          color: context.colors.onSurfaceVariant,
        ),
      ),
      Text(
        'v$latestVersion',
        style: context.text.bodySmall?.copyWith(fontWeight: FontWeight.w600),
      ),
    ],
  );
}

class _UpdateItem extends StatelessWidget {
  const _UpdateItem({
    required this.name,
    required this.currentVersion,
    required this.latestVersion,
  });
  final String name;
  final String currentVersion;
  final String latestVersion;

  @override
  Widget build(BuildContext context) => Column(
    mainAxisSize: MainAxisSize.min,
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      Text(name, style: context.text.bodyLarge),
      const SizedBox(height: Gap.xs),
      _VersionTransition(
        currentVersion: currentVersion,
        latestVersion: latestVersion,
      ),
    ],
  );
}

class _SelectableUpdateItem extends StatelessWidget {
  const _SelectableUpdateItem({
    required this.name,
    required this.currentVersion,
    required this.latestVersion,
    required this.selected,
    required this.onChanged,
  });
  final String name;
  final String currentVersion;
  final String latestVersion;
  final bool selected;
  final ValueChanged<bool> onChanged;

  @override
  Widget build(BuildContext context) => CheckboxListTile(
    contentPadding: EdgeInsets.zero,
    controlAffinity: ListTileControlAffinity.leading,
    value: selected,
    onChanged: (value) => onChanged(value ?? false),
    title: SelectionContainer.disabled(
      child: Text(name, style: context.text.bodyLarge),
    ),
    subtitle: SelectionContainer.disabled(
      child: _VersionTransition(
        currentVersion: currentVersion,
        latestVersion: latestVersion,
      ),
    ),
  );
}

Future<void> showSourceUpdatePrompt(
  BuildContext context,
  SourceUpdateResult result,
  SourceUpdater updater,
) async {
  if (!context.mounted || !result.hasChanges) return;
  if (result.removed.isNotEmpty) {
    final confirmed = await confirmAction(
      context,
      title: tr('官方插件已撤回'),
      content: SingleChildScrollView(
        child: Text(
          '${result.removed.map((source) => source.name).join(tr('、'))}\n\n${tr('删除这些插件及其配置、登录状态和持久化文件，已下载内容保留。个人插件不受影响。')}',
          style: context.text.bodyMedium,
        ),
      ),
      confirmLabel: tr('删除'),
      destructive: true,
    );
    if (confirmed) {
      if (!context.mounted) return;
      final failures = await showProgressOperation(context, tr('正在删除插件'), (
        report,
      ) async {
        var completed = 0;
        report(0, result.removed.length);
        return updater.removeWithdrawn(
          result.removed,
          onProgress: () => report(++completed, result.removed.length),
        );
      });
      if (failures.isNotEmpty && context.mounted) {
        await showSourceUpdateResult(
          context,
          SourceUpdateResult(failures: failures),
        );
      }
    }
  }
  if (!context.mounted || !result.hasUpdates) return;
  final requirements = <String, List<SourceUpdateCandidate>>{};
  for (final candidate in result.requiresAppUpdate) {
    (requirements[candidate.entry.minAppVersion] ??= []).add(candidate);
  }
  final versions = requirements.keys.toList()..sort(compareReleaseVersions);
  final selected = <String>{
    for (final candidate in result.available) candidate.entry.key,
  };
  final confirmed = await showDialog<bool>(
    context: context,
    builder: (ctx) => StatefulBuilder(
      builder: (ctx, setDialogState) {
        final selectedCount = result.available
            .where((candidate) => selected.contains(candidate.entry.key))
            .length;
        final allSelected =
            result.available.isNotEmpty &&
            selectedCount == result.available.length;
        return ReminderPromptDialog(
          icon: Icons.extension_outlined,
          title: tr('发现 {count} 个插件更新', {'count': result.allUpdates.length}),
          primaryLabel: result.available.isEmpty
              ? null
              : selectedCount == 0
              ? tr('请选择要更新的插件')
              : tr('更新 {count} 个插件', {'count': selectedCount}),
          primaryEnabled: selectedCount > 0,
          onIgnore: () => AppSettings.instance.ignoreSourceUpdates({
            for (final candidate in result.allUpdates)
              candidate.entry.key: candidate.entry.version,
          }),
          children: [
            if (result.available.isNotEmpty)
              _UpdateSection(
                title: tr('可直接更新 {count} 个插件', {
                  'count': result.available.length,
                }),
                action: result.available.length > 1
                    ? TextButton(
                        onPressed: () => setDialogState(() {
                          if (allSelected) {
                            selected.clear();
                          } else {
                            selected.addAll(
                              result.available.map(
                                (candidate) => candidate.entry.key,
                              ),
                            );
                          }
                        }),
                        child: SelectionContainer.disabled(
                          child: Text(tr(allSelected ? '全不选' : '全选')),
                        ),
                      )
                    : null,
                children: [
                  for (final candidate in result.available)
                    _SelectableUpdateItem(
                      name: candidate.entry.name,
                      currentVersion: candidate.version,
                      latestVersion: candidate.entry.version,
                      selected: selected.contains(candidate.entry.key),
                      onChanged: (value) => setDialogState(() {
                        if (value) {
                          selected.add(candidate.entry.key);
                        } else {
                          selected.remove(candidate.entry.key);
                        }
                      }),
                    ),
                ],
              ),
            for (final version in versions) ...[
              const SizedBox(height: Gap.l),
              _UpdateSection(
                title: tr('{count} 个插件需要先将本体升级至 {version} 或更高版本', {
                  'count': requirements[version]!.length,
                  'version': version,
                }),
                children: [
                  for (final candidate in requirements[version]!)
                    _UpdateItem(
                      name: candidate.entry.name,
                      currentVersion: candidate.version,
                      latestVersion: candidate.entry.version,
                    ),
                ],
              ),
            ],
            if (result.available.isNotEmpty) ...[
              const SizedBox(height: Gap.l),
              Text(
                tr('确认后仅更新所选的官方插件，登录状态与设置保留。'),
                style: ctx.text.bodyMedium?.copyWith(
                  color: ctx.colors.onSurfaceVariant,
                ),
              ),
            ],
            if (result.failures.isNotEmpty) ...[
              const SizedBox(height: Gap.l),
              ..._failures(result),
            ],
          ],
        );
      },
    ),
  );
  if (confirmed != true) return;
  final chosen = [
    for (final candidate in result.available)
      if (selected.contains(candidate.entry.key)) candidate,
  ];
  if (chosen.isEmpty || !context.mounted) return;
  final applied = await showProgressOperation(context, tr('正在更新站点插件'), (
    report,
  ) async {
    void changed() => report(updater.completedSteps, updater.totalSteps);
    updater.addListener(changed);
    try {
      final future = updater.applyUpdates(chosen);
      changed();
      return await future;
    } finally {
      updater.removeListener(changed);
    }
  });
  if (context.mounted) await showSourceUpdateResult(context, applied);
}

Iterable<Widget> _failures(SourceUpdateResult result) sync* {
  for (final failure in result.failures.entries) {
    yield Padding(
      padding: const EdgeInsets.only(bottom: 8),
      child: Text('${failure.key}\n${tr(failure.value)}'),
    );
  }
}

Future<void> showSourceUpdateResult(
  BuildContext context,
  SourceUpdateResult result,
) async {
  if (!context.mounted) return;
  if (result.failures.isNotEmpty) {
    await showDialog<void>(
      context: context,
      builder: (ctx) => AlertDialog(
        scrollable: true,
        title: Text(tr('官方站点更新失败')),
        content: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              if (result.updated.isNotEmpty) ...[
                Text(tr('已更新 {count} 个官方站点', {'count': result.updated.length})),
                const SizedBox(height: 12),
              ],
              ..._failures(result),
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
  _message(
    context,
    result.updated.isNotEmpty
        ? tr('已更新 {count} 个官方站点', {'count': result.updated.length})
        : tr(result.checked == 0 ? '没有可检查的官方站点' : '官方站点已是最新版本'),
  );
}

void _message(BuildContext context, String text) {
  ScaffoldMessenger.maybeOf(context)
      ?.showSnackBar(SnackBar(content: Text(text)));
}
