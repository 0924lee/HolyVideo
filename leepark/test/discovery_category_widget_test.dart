import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:Lee_park/core/models.dart';
import 'package:Lee_park/engine/source_manager.dart';
import 'package:Lee_park/ui/home/category_browse.dart';

class _FakeSourceManager extends SourceManager {
  _FakeSourceManager(this._map);

  final Map<String, InstalledSource> _map;
  final List<String> feedCalls = [];

  @override
  List<InstalledSource> get enabled => _map.values.toList();

  @override
  List<InstalledSource> get displayEnabled => enabled;

  @override
  SourceManifest? manifest(String key) => _map[key]?.manifest;

  @override
  bool get loaded => true;

  @override
  SourceError? get initializationError => null;

  @override
  Future<void> init({Set<String>? backgroundKeys}) async {}

  @override
  int entryFeedIndex(String key) => 0;

  @override
  Map<String, dynamic> settingsOf(String key) => const {};

  @override
  void retainRuntime(String key) {}

  @override
  void releaseRuntime(String key) {}

  @override
  Stream<String> get authenticationChanges => const Stream.empty();

  @override
  Future<WorkPage> feed(
    String key,
    String feedKey, {
    int page = 1,
    String? cursor,
    Map<String, Object?> options = const {},
    Map<String, Object?> common = const {},
    bool refresh = false,
    bool background = false,
    CancelToken? cancelToken,
    void Function(WorkPage)? onCached,
  }) async {
    feedCalls.add(key);
    return WorkPage(items: const [], page: page, hasNext: false);
  }
}

InstalledSource _source(String key, {bool catalog = false}) {
  final manifest = SourceManifest({
    'key': key,
    'name': key,
    'version': '1.0.0',
    'type': 'video',
    'category': 'jav',
    if (catalog) 'metadataOnly': true,
    if (!catalog)
      'feeds': [
        {'key': 'hot', 'label': '热门'},
      ],
  });
  return InstalledSource(key: key, origin: 'builtin', version: '1.0.0')
    ..manifest = manifest;
}

void main() {
  testWidgets('category browse loads one source and opens all sources sheet', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(1080, 2400);
    tester.view.devicePixelRatio = 3;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    final manager = _FakeSourceManager({
      'alpha': _source('alpha'),
      'beta': _source('beta'),
      'catalog': _source('catalog', catalog: true),
    });

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: CategoryBrowseBody(
            category: SourceCategory.jav,
            sourceManager: manager,
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('alpha'), findsWidgets);
    expect(find.text('beta'), findsOneWidget);
    expect(find.text('全部 3 个源'), findsOneWidget);
    expect(manager.feedCalls, ['alpha']);

    await tester.tap(find.text('beta'));
    await tester.pumpAndSettle();
    expect(manager.feedCalls, ['alpha', 'beta']);

    await tester.tap(find.text('全部 3 个源'));
    await tester.pumpAndSettle();
    expect(find.text('全部来源'), findsOneWidget);
    expect(find.text('内容来源'), findsOneWidget);
    expect(find.text('资料与排行'), findsOneWidget);
    expect(find.text('catalog'), findsOneWidget);
  });
}
