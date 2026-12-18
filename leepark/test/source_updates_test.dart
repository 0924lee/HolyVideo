import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:Lee_park/core/models.dart';
import 'package:Lee_park/engine/source_manager.dart';
import 'package:Lee_park/engine/source_repository.dart';
import 'package:Lee_park/engine/source_updater.dart';
import 'package:Lee_park/ui/theme.dart';
import 'package:Lee_park/ui/updates/update_prompt.dart';

const _sha = 'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa';

SourceUpdateCandidate _candidate(String key, String name) {
  final source = InstalledSource(key: key, origin: 'builtin', version: '1.0.0')
    ..manifest = SourceManifest({
      'key': key,
      'name': name,
      'version': '1.0.0',
      'type': 'video',
      'category': 'jav',
      'apiVersion': 2,
      'minAppVersion': '0.1.0',
    });
  return SourceUpdateCandidate(
    entry: SourceRepositoryEntry(
      key: key,
      name: name,
      version: '1.1.0',
      url: 'https://example.com/$key.js',
      sha256: _sha,
      apiVersion: 2,
      minAppVersion: '0.1.0',
    ),
    source: source,
  );
}

SourceUpdater _updater(
  List<SourceUpdateCandidate> candidates,
  List<String> installed,
) => SourceUpdater(
  ready: () async {},
  sources: () => [for (final candidate in candidates) candidate.source],
  preview: (entry) async => InstallPreview(
    code: 'code-${entry.key}',
    url: entry.url,
    key: entry.key,
    manifest: SourceManifest({
      'key': entry.key,
      'name': entry.name,
      'version': entry.version,
      'type': 'video',
      'category': 'jav',
      'apiVersion': 2,
      'minAppVersion': entry.minAppVersion,
    }),
    sha256: entry.sha256,
    domains: const [],
    warnings: const [],
  ),
  install: (preview) async {
    installed.add(preview.key);
    return preview.key;
  },
  currentVersion: () async => '1.7.256',
);

Widget _app(void Function(BuildContext) onReady) => MaterialApp(
  theme: ParkTheme.of(Brightness.light, const Color(ParkTheme.defaultAccent)),
  home: Builder(
    builder: (context) {
      onReady(context);
      return const Scaffold(body: SizedBox.shrink());
    },
  ),
);

void main() {
  testWidgets('plugin update prompt updates only selected sources', (
    tester,
  ) async {
    final alpha = _candidate('alpha', 'Alpha');
    final beta = _candidate('beta', 'Beta');
    final result = SourceUpdateResult(available: [alpha, beta], checked: 2);
    final installed = <String>[];
    final updater = _updater([alpha, beta], installed);
    late BuildContext pageContext;
    await tester.pumpWidget(_app((context) => pageContext = context));
    await tester.pumpAndSettle();

    final prompt = showSourceUpdatePrompt(pageContext, result, updater);
    await tester.pumpAndSettle();

    expect(find.byType(Checkbox), findsNWidgets(2));
    expect(
      tester.widgetList<Checkbox>(find.byType(Checkbox)).map((c) => c.value),
      [true, true],
    );
    expect(find.text('更新 2 个插件'), findsOneWidget);

    await tester.tap(find.byType(Checkbox).at(1));
    await tester.pumpAndSettle();
    expect(find.text('更新 1 个插件'), findsOneWidget);
    expect(
      tester.widgetList<Checkbox>(find.byType(Checkbox)).map((c) => c.value),
      [true, false],
    );

    await tester.tap(find.text('更新 1 个插件'));
    await tester.pumpAndSettle();
    expect(installed, ['alpha']);
    await prompt;
  });

  testWidgets(
    'plugin update prompt disables confirm when nothing is selected',
    (tester) async {
      final alpha = _candidate('alpha', 'Alpha');
      final beta = _candidate('beta', 'Beta');
      final result = SourceUpdateResult(available: [alpha, beta], checked: 2);
      final updater = _updater([alpha, beta], []);
      late BuildContext pageContext;
      await tester.pumpWidget(_app((context) => pageContext = context));
      await tester.pumpAndSettle();

      final prompt = showSourceUpdatePrompt(pageContext, result, updater);
      await tester.pumpAndSettle();

      await tester.tap(find.text('全不选'));
      await tester.pumpAndSettle();
      expect(find.text('请选择要更新的插件'), findsOneWidget);
      final button = tester.widget<FilledButton>(
        find.widgetWithText(FilledButton, '请选择要更新的插件'),
      );
      expect(button.onPressed, isNull);

      await tester.tap(find.text('全选'));
      await tester.pumpAndSettle();
      expect(find.text('更新 2 个插件'), findsOneWidget);

      await tester.tap(find.text('稍后'));
      await tester.pumpAndSettle();
      await prompt;
    },
  );
}
