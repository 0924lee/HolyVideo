import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:package_info_plus/package_info_plus.dart';

import 'package:Lee_park/core/models.dart';
import 'package:Lee_park/core/storage.dart';
import 'package:Lee_park/engine/source_manager.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('resetAllBuiltins restores an outdated built-in source', () async {
    PackageInfo.setMockInitialValues(
      appName: 'LeePark',
      packageName: 'com.Leepark.Lee_park',
      version: '1.7.256',
      buildNumber: '281',
      buildSignature: '',
    );
    final temp = await Directory.systemTemp.createTemp('holyvideo-reset-');
    addTearDown(() async {
      try {
        await temp.delete(recursive: true);
      } catch (_) {}
    });
    final data = Directory('${temp.path}/park');
    await data.create(recursive: true);
    AppPaths.data = data;
    AppPaths.cache = Directory('${temp.path}/cache');
    AppPaths.downloads = Directory('${temp.path}/downloads');
    AppPaths.backups = Directory('${temp.path}/backups');
    AppPaths.downloadRoot = AppPaths.downloads;

    final raw = jsonDecode(
      await rootBundle.loadString('assets/sources/index.json'),
    ) as Map;
    final entries = {
      for (final entry in (raw['sources'] as List).cast<Map>())
        entry['key'].toString(): entry,
    };

    SourceManifest manifestFor(String key, String code) {
      final entry = entries[key]!;
      return SourceManifest({
        'key': key,
        'name': entry['name'],
        'version': code == '// modified' ? '9.9.9' : entry['version'],
        'type': entry['type'],
        'category': entry['category'],
        'apiVersion': 2,
        'minAppVersion': entry['minAppVersion'],
      });
    }

    final manager = SourceManager(
      loader: (key, code, state) async => manifestFor(key, code),
    );
    addTearDown(() async {
      await manager.flush();
      manager.dispose();
    });
    await manager.init();
    expect(manager.all.length, entries.length);

    final installed = manager['chub']!;
    expect(installed.origin, 'builtin');
    expect(installed.version, entries['chub']!['version']);

    final preview = InstallPreview(
      code: '// modified',
      url: 'https://example.com/chub.js',
      key: 'chub',
      manifest: manifestFor('chub', '// modified'),
      sha256: sha256Hex('// modified'),
      domains: const [],
      warnings: const [],
      existing: installed,
    );
    await manager.install(preview, official: true);
    expect(manager['chub']!.origin, 'official');
    expect(manager['chub']!.version, '9.9.9');

    final progress = <(int, int)>[];
    final failures = await manager.resetAllBuiltins(
      onProgress: (completed, total) => progress.add((completed, total)),
    );

    expect(failures, isEmpty);
    expect(manager['chub']!.origin, 'builtin');
    expect(manager['chub']!.version, entries['chub']!['version']);
    expect(progress.first, (0, 1));
    expect(progress.last, (1, 1));
  });
}
