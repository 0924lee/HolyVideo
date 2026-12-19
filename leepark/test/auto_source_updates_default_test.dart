import 'dart:convert';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:Lee_park/core/settings.dart';
import 'package:Lee_park/core/storage.dart';
import 'package:Lee_park/engine/source_repository.dart';
import 'package:Lee_park/engine/source_updater.dart';
import 'package:Lee_park/ui/settings/update_settings.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  // 在 FakeAsync 测试区域外创建单例，避免其序列队列被绑定到测试时钟。
  AppSettings.instance;

  late Directory temp;

  setUp(() async {
    temp = await Directory.systemTemp.createTemp('holyvideo-auto-updates-');
    final data = Directory('${temp.path}/park');
    await data.create(recursive: true);
    AppPaths.data = data;
    AppPaths.cache = Directory('${temp.path}/cache');
    AppPaths.downloads = Directory('${temp.path}/downloads');
    AppPaths.backups = Directory('${temp.path}/backups');
    AppPaths.downloadRoot = AppPaths.downloads;
  });

  tearDown(() async {
    try {
      await temp.delete(recursive: true);
    } catch (_) {}
  });

  testWidgets('站点管理开关默认显示关闭', (tester) async {
    expect(AppSettings.instance.autoSourceUpdates, isFalse);
    await tester.pumpWidget(
      const MaterialApp(home: Scaffold(body: UpdateSettings())),
    );
    expect(
      tester.widget<SwitchListTile>(find.byType(SwitchListTile)).value,
      isFalse,
    );
  });

  test('启动时检查插件更新默认关闭且启动不自动检测', () async {
    await AppSettings.instance.load();
    expect(AppSettings.instance.autoSourceUpdates, isFalse);

    var reads = 0;
    var attempts = 0;
    final updater = SourceUpdater(
      repository: SourceRepository(
        read: (url) async {
          reads++;
          return '{}';
        },
      ),
      ready: () async {},
      sources: () => const [],
      recordAttempt: (timestamp) async {
        attempts++;
      },
      currentVersion: () async => '1.0.0',
    );

    await updater.autoCheckIfDue(force: true);

    expect(reads, 0);
    expect(attempts, 0);
    expect(updater.lastResult, isNull);
  });

  test('手动开启后持久化并在启动时检测', () async {
    await AppSettings.instance.load();
    final settings = AppSettings.instance;
    expect(settings.autoSourceUpdates, isFalse);

    settings.autoSourceUpdates = true;
    await settings.flush();
    final stored =
        jsonDecode(await AppPaths.dataFile('settings.json').readAsString())
            as Map;
    expect(stored['autoSourceUpdates'], isTrue);

    await settings.load();
    expect(settings.autoSourceUpdates, isTrue);

    var attempts = 0;
    final index = jsonEncode({
      'apiVersion': SourceRepository.supportedApiVersion,
      'sources': <Object>[],
    });
    final updater = SourceUpdater(
      repository: SourceRepository(read: (url) async => index),
      ready: () async {},
      sources: () => const [],
      recordAttempt: (timestamp) async {
        attempts++;
      },
      currentVersion: () async => '1.0.0',
    );

    await updater.autoCheckIfDue(force: true);

    expect(attempts, 1);
    expect(updater.lastResult, isNotNull);
  });
}
