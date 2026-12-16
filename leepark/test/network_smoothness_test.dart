import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:Lee_park/core/models.dart';
import 'package:Lee_park/engine/home_cache.dart';
import 'package:Lee_park/engine/media_transport.dart';
import 'package:Lee_park/ui/search/aggregate_search_controller.dart';
import 'package:Lee_park/ui/widgets/paged_grid.dart';
import 'package:Lee_park/video/hls_sources.dart';

class _FakeMediaTransport implements MediaTransport {
  _FakeMediaTransport(this.policy, this.routes);

  @override
  final MediaPolicy policy;
  final Map<String, String> routes;
  final List<String> requests = [];
  bool closed = false;

  @override
  void validate(Uri url) {}

  @override
  Future<MediaResponse> fetch(
    Uri url, {
    required int maxBytes,
    CancelToken? cancelToken,
  }) async {
    requests.add(url.toString());
    final body = routes[url.toString()];
    if (body == null) {
      throw SourceError('NETWORK', 'missing test route');
    }
    return MediaResponse(Uint8List.fromList(utf8.encode(body)), url);
  }

  @override
  Future<void> close() async {
    closed = true;
  }
}

SourceManifest _videoManifest(String mode) => SourceManifest({
  'key': 'hls-test',
  'name': 'HLS Test',
  'version': '1.0.0',
  'type': 'video',
  'domains': ['cdn.test.com'],
  'media': {
    'mode': mode,
    'origin': 'https://cdn.test.com',
    'domains': ['cdn.test.com'],
  },
});

void main() {
  test('HomeCache serves memory hits synchronously and survives restart', () async {
    final directory = await Directory.systemTemp.createTemp('leepark-cache-');
    addTearDown(() => directory.delete(recursive: true));
    final now = DateTime(2026, 1, 1, 12);
    var loads = 0;
    Future<Map<String, dynamic>> load() async {
      loads++;
      return {
        'items': [
          {'id': 'a', 'title': 'A'},
        ],
        'page': 1,
      };
    }

    final cache = HomeCache(directory: directory, clock: () => now);
    final first = await cache.request(
      ['feed', 1],
      load,
      source: 'demo',
      serialize: (data) => data,
    );
    expect(first.data['items'], hasLength(1));
    expect(loads, 1);
    expect(cache.debugMemoryEntries, 1);

    Map<String, dynamic>? preview;
    var cachedCalls = 0;
    final second = await cache.request(
      ['feed', 1],
      load,
      source: 'demo',
      serialize: (data) => data,
      onCached: (data) {
        preview = data;
        cachedCalls++;
      },
    );
    // onCached fires before the first await; the network refresh still runs.
    expect(cachedCalls, 1);
    expect(preview, isNotNull);
    expect(second.data['items'], hasLength(1));
    expect(loads, 2);

    // A fresh cache with no callback returns from memory without touching disk
    // or the network.
    final third = await cache.request(
      ['feed', 1],
      load,
      source: 'demo',
      serialize: (data) => data,
    );
    expect(third.data['items'], hasLength(1));
    expect(loads, 2);

    // A new instance reads the sharded JSON file and gives network failures
    // the cached stale fallback.
    var restartLoads = 0;
    final restarted = HomeCache(directory: directory, clock: () => now);
    final disk = await restarted.request(['feed', 1], () async {
      restartLoads++;
      return {'items': const [], 'page': 1};
    }, source: 'demo');
    expect(restartLoads, 0);
    expect(disk.data['items'], hasLength(1));
    expect(restarted.debugMemoryEntries, 1);

    final offline = HomeCache(
      directory: directory,
      clock: () => now.add(const Duration(minutes: 20)),
    );
    final stale = await offline.request(
      ['feed', 1],
      () async => throw SourceError('NETWORK', 'offline'),
      refresh: false,
      source: 'demo',
    );
    expect(stale.stale, isTrue);
    expect(stale.data['items'], hasLength(1));
  });

  test('HomeCache clearSource drops memory and files', () async {
    final directory = await Directory.systemTemp.createTemp('leepark-cache-');
    addTearDown(() => directory.delete(recursive: true));
    final cache = HomeCache(directory: directory, clock: () => DateTime(2026));
    await cache.request(['a'], () async => {'items': const []}, source: 'one');
    await cache.request(['a'], () async => {'items': const []}, source: 'two');
    expect(cache.debugMemoryEntries, 2);
    await cache.clearSource('one');
    expect(cache.debugMemoryEntries, 1);
    expect(await File('${directory.path}/one').exists(), isFalse);
    expect(await Directory('${directory.path}/two').exists(), isTrue);
  });

  test('AggregateSearchController runs prioritized sources first', () async {
    final controller = AggregateSearchController();
    final gates = <String, Completer<WorkPage>>{};
    final invoked = <String>[];
    controller.start(
      ['browser', 'slow', 'native', 'cached', 'tail'],
      (source, token) {
        invoked.add(source);
        return (gates[source] ??= Completer<WorkPage>()).future;
      },
      priorityOf: (source) => switch (source) {
        'cached' => 0,
        'native' => 10,
        'slow' => 50,
        'browser' => 200,
        _ => 100,
      },
    );
    expect(invoked, ['cached', 'native', 'slow', 'tail']);
    for (final name in invoked.toList()) {
      gates[name] ??= Completer<WorkPage>();
      gates[name]!.complete(WorkPage(items: const [], page: 1, hasNext: false));
    }
    await pumpEventQueue();
    expect(invoked, contains('browser'));
    controller.dispose();
  });

  test(
    'PagedController retains content during refresh and replaces silently',
    () async {
      final gate = Completer<WorkPage>();
      var calls = 0;
      final controller = PagedController((page, cursor) async {
        calls++;
        if (calls == 1) {
          return WorkPage(
            items: [
              WorkItem({'id': 'old', 'title': 'old'}, 's'),
            ],
            page: 1,
            hasNext: false,
          );
        }
        return gate.future;
      }, source: 's');
      addTearDown(controller.dispose);
      await controller.refresh();
      expect(controller.items.single.id, 'old');

      final refreshing = controller.refresh();
      expect(controller.items.single.id, 'old');
      expect(controller.loading, isTrue);
      expect(controller.error, isNull);
      gate.complete(
        WorkPage(
          items: [
            WorkItem({'id': 'new', 'title': 'new'}, 's'),
          ],
          page: 1,
          hasNext: false,
        ),
      );
      await refreshing;
      expect(controller.items.single.id, 'new');
    },
  );

  test(
    'HlsSources prefetches preferred media playlist for native masters',
    () async {
      final manifest = _videoManifest('native');
      final policy = MediaPolicy.fromManifest(manifest);
      final routes = {
        'https://cdn.test.com/master.m3u8':
            '#EXTM3U\n'
            '#EXT-X-STREAM-INF:BANDWIDTH=1000000,RESOLUTION=1280x720\n'
            'low/index.m3u8\n'
            '#EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1920x1080\n'
            'high/index.m3u8\n',
        'https://cdn.test.com/high/index.m3u8': '#EXTM3U\n#EXT-X-ENDLIST\n#EXTINF:4,\nhttps://cdn.test.com/high/0.ts\n',
        'https://cdn.test.com/low/index.m3u8': '#EXTM3U\n#EXT-X-ENDLIST\n#EXTINF:4,\nhttps://cdn.test.com/low/0.ts\n',
      };
      final transport = _FakeMediaTransport(policy, routes);
      final sources = await HlsSources(transport).resolve([
        VideoSource({
          'url': 'https://cdn.test.com/master.m3u8',
          'quality': 1080,
          'label': '1080P',
          'format': 'hls',
          'preferred': true,
        }),
      ]);
      expect(sources, hasLength(2));
      final high = sources.firstWhere((s) => s.quality == 1080);
      final low = sources.firstWhere((s) => s.quality == 720);
      expect(high.preferred, isTrue);
      expect(high.hls, isNotNull);
      expect(high.hls!.manifest, contains('high/0.ts'));
      expect(low.hls, isNull);
      expect(transport.closed, isTrue);
      expect(transport.requests, hasLength(2));
    },
  );

  test('native HTTP channel keeps JNI-free compression codecs', () {
    final http = File(
      '../app/src/main/java/com/Leepark/Lee_park/LeeParkHttp.kt',
    ).readAsStringSync();
    expect(http.contains('okhttp3.zstd'), isFalse);
    expect(http.contains('Zstd'), isFalse);
    final gradle = File('../app/build.gradle.kts').readAsStringSync();
    expect(
      RegExp(r'^\s*implementation\([^)]*okhttp-zstd', multiLine: true)
          .hasMatch(gradle),
      isFalse,
    );
  });

  test('JS bridge keeps __value wrapper while avoiding double JSON encode', () {
    final source = File('lib/engine/js_engine.dart').readAsStringSync();
    expect(source.contains("return {'__value': await body()};"), isTrue);
    expect(source.contains("return r ? r.__value : null;"), isTrue);
    expect(
      source.contains('JSON.parse(await window.flutter_inappwebview'),
      isFalse,
    );
    final runtime = File('assets/runtime/park_runtime.js').readAsStringSync();
    expect(runtime.contains('__parkBrowserPreferred'), isTrue);
  });

  test('HlsSources does not prefetch with browser media policy', () async {
    final manifest = _videoManifest('browser');
    final policy = MediaPolicy.fromManifest(manifest);
    final routes = {
      'https://cdn.test.com/master.m3u8':
          '#EXTM3U\n'
          '#EXT-X-STREAM-INF:BANDWIDTH=1000000,RESOLUTION=1280x720\n'
          'low/index.m3u8\n',
    };
    final transport = _FakeMediaTransport(policy, routes);
    final sources = await HlsSources(transport).resolve([
      VideoSource({
        'url': 'https://cdn.test.com/master.m3u8',
        'quality': 720,
        'format': 'hls',
      }),
    ]);
    expect(sources.single.hls, isNull);
    expect(transport.requests, hasLength(1));
  });
}
