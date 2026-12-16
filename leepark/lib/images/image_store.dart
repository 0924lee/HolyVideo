import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:isolate';

import 'package:crypto/crypto.dart';
import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart';
import 'package:path/path.dart' as p;

import '../core/app_log.dart';
import '../core/async_tasks.dart';
import '../core/models.dart';
import '../core/settings.dart';
import '../core/storage.dart';
import '../core/work_scheduler.dart';
import '../engine/cancellation.dart';
import '../engine/cookie_store.dart';
import '../engine/domains.dart';
import '../engine/http_service.dart';
import '../engine/media_transport.dart';
import 'image_decryption.dart';
import 'image_network.dart';
import 'image_tasks.dart';
import 'subscription_cache.dart';

/// Disk-cached, concurrency-limited image downloads shared by covers, thumbnails and the reader.
class ImageStore {
  ImageStore._() {
    AppSettings.instance.watch(const {'cacheLimitMb'}).addListener(() {
      final limit = AppSettings.instance.cacheLimitMb;
      if (_lastLimit == limit) return;
      _lastLimit = limit;
      unawaited(
        trim().catchError((Object e) => AppLog.error(e, event: 'image_cache')),
      );
    });
  }
  static final ImageStore instance = ImageStore._();

  final _inflight = ImageTasks<Uint8List>();

  /// 原生请求失败、浏览器请求成功过的站点图片主机，后续先走浏览器。
  final _browserRoutes = <String>{};
  final _routeStore = JsonStore('image_browser_routes.json');
  bool _routesLoaded = false;
  Future<void>? _loadingRoutes;
  static const _routeLifetime = Duration(days: 14);

  Future<void> _ensureRoutesLoaded() {
    if (_routesLoaded) return Future.value();
    return _loadingRoutes ??= () async {
      try {
        final raw = await _routeStore.load();
        final now = DateTime.now().millisecondsSinceEpoch;
        if (raw is Map) {
          raw.forEach((key, value) {
            final at = value is num ? value.toInt() : 0;
            if (key is String &&
                key.length <= 512 &&
                key.contains('|') &&
                now - at < _routeLifetime.inMilliseconds) {
              _browserRoutes.add(key);
            }
          });
        }
      } catch (_) {
        // 路由偏好可重建，读取失败时按原生优先。
      } finally {
        _routesLoaded = true;
        _loadingRoutes = null;
      }
    }();
  }

  void _setBrowserRoute(String route, bool browserFirst) {
    if (browserFirst) {
      _browserRoutes.add(route);
    } else {
      _browserRoutes.remove(route);
    }
    final now = DateTime.now().millisecondsSinceEpoch;
    _routeStore.save({for (final item in _browserRoutes) item: now});
  }

  static const int _shardCount = 16;
  final List<SerialExecutor> _diskShards = List<SerialExecutor>.generate(
    _shardCount,
    (_) => SerialExecutor(),
  );
  final _rw = _ImageStoreRwLock();
  final Map<String, ({int size, DateTime modified})> _files = {};
  String? _indexedPath;
  int _bytes = 0;
  int _generation = 0;
  int? _lastLimit;
  Timer? _trimTimer;
  Future<void>? _indexing;

  int _shardOf(String cacheKey) => cacheKey.hashCode & (_shardCount - 1);

  Future<T> _withKeyRead<T>(String cacheKey, Future<T> Function() operation) =>
      _rw.read(() => _diskShards[_shardOf(cacheKey)].run(operation));

  Future<T> _withWrite<T>(Future<T> Function() operation) =>
      _rw.write(operation);

  /// 目录扫描放到 worker isolate，且不持有读写锁，扫描期间封面读取/下载照常进行。
  Future<void> _index() async {
    final path = _dir.path;
    if (_indexedPath == path) return;
    final pending = _indexing;
    if (pending != null) return pending;
    final future = _buildIndex(path);
    _indexing = future;
    try {
      await future;
    } finally {
      if (identical(_indexing, future)) _indexing = null;
    }
  }

  Future<void> _buildIndex(String path) async {
    if (!await Directory(path).exists()) {
      _files.clear();
      _bytes = 0;
      _indexedPath = path;
      return;
    }
    final rows = await Isolate.run(() => _scanImageDirectory(path));
    final merged = <String, ({int size, DateTime modified})>{};
    for (final row in rows) {
      final filePath = row[0] as String;
      merged[filePath] = (
        size: (row[1] as num).toInt(),
        modified: DateTime.fromMillisecondsSinceEpoch((row[2] as num).toInt()),
      );
    }
    // 扫描期间新写入/命中的条目不能被旧快照覆盖。
    for (final entry in _files.entries) {
      merged.putIfAbsent(entry.key, () => entry.value);
    }
    _files
      ..clear()
      ..addAll(merged);
    _bytes = _files.values.fold(0, (sum, entry) => sum + entry.size);
    _indexedPath = path;
  }

  void _forget(String path) {
    _bytes -= _files.remove(path)?.size ?? 0;
  }

  void _rememberHit(String path, int size) {
    final previous = _files[path];
    if (previous != null) {
      _bytes -= previous.size;
    }
    _files[path] = (size: size, modified: DateTime.now());
    _bytes += size;
  }

  static void _checkCancelled(CancelToken? token) {
    if (token?.cancelError case final error?) throw error;
  }

  final _scheduler = ImageScheduler(
    hostLimit: () => AppSettings.instance.imageConcurrency.clamp(2, 16),
  );

  void refreshPriorities() => _scheduler.refresh();

  Directory get _dir => Directory(p.join(AppPaths.cache.path, 'img'));

  File fileFor(String cacheKey, {String partition = CookieStore.appPartition}) {
    final hash = sha256
        .convert(utf8.encode(jsonEncode([partition, cacheKey])))
        .toString();
    return File(p.join(_dir.path, hash.substring(0, 2), hash));
  }

  /// 短 key 哈希同步算（与 [fileFor] 一致）；不再每次 Isolate.run。
  Future<File> _cacheFile(
    String cacheKey, {
    String partition = CookieStore.appPartition,
  }) async => fileFor(cacheKey, partition: partition);

  Future<Uint8List?> _readImageFile(File file) async {
    try {
      if (!await file.exists()) return null;
      final bytes = await file.readAsBytes();
      if (bytes.length >= 64 && _looksLikeImageBytes(bytes)) {
        return bytes;
      }
      try {
        await file.delete();
      } catch (_) {}
      return null;
    } catch (_) {
      return null;
    }
  }

  Future<bool> _writeImageFile(
    File file,
    Uint8List bytes, {
    bool Function()? canCommit,
  }) async {
    final path = file.path;
    final temporary = '$path.tmp-${DateTime.now().microsecondsSinceEpoch}';
    try {
      await file.parent.create(recursive: true);
      // 缓存可重建，原子改名即可，无需每张图片都 fsync。
      await File(temporary).writeAsBytes(bytes);
      if (canCommit != null && !canCommit()) {
        try {
          await File(temporary).delete();
        } catch (_) {}
        return false;
      }
      await File(temporary).rename(path);
      return true;
    } catch (_) {
      try {
        await File(temporary).delete();
      } catch (_) {}
      rethrow;
    }
  }

  /// 只查磁盘是否存在，不读字节、不全量索引。
  Future<bool> existsOnDisk(
    String cacheKey, {
    String partition = CookieStore.appPartition,
  }) async {
    final f = fileFor(cacheKey, partition: partition);
    if (_indexedPath == _dir.path && _files.containsKey(f.path)) return true;
    return _withKeyRead(cacheKey, () async {
      final file = await _cacheFile(cacheKey, partition: partition);
      return file.exists();
    });
  }

  Future<Uint8List?> cached(
    String cacheKey, {
    String partition = CookieStore.appPartition,
  }) => _withKeyRead(cacheKey, () async {
    // 热路径：按文件直探，未建索引时不全目录 stat。
    final f = await _cacheFile(cacheKey, partition: partition);
    try {
      final bytes = await _readImageFile(f);
      if (bytes == null) {
        _forget(f.path);
        return null;
      }
      _rememberHit(f.path, bytes.length);
      return bytes;
    } catch (_) {
      return null;
    }
  });

  Future<void> invalidate(
    String cacheKey, {
    String partition = CookieStore.appPartition,
  }) => _withKeyRead(cacheKey, () async {
    final file = await _cacheFile(cacheKey, partition: partition);
    if (await file.exists()) await file.delete();
    _forget(file.path);
  });

  /// Returns image bytes from cache or network. Concurrent calls for the same key share one download.
  Future<Uint8List> load({
    required String url,
    Map<String, String> headers = const {},
    String? cacheKey,
    List<String> fallbacks = const [],
    ImageDecryption? decryption,
    bool highPriority = false,
    String partition = CookieStore.appPartition,
    CancelToken? cancelToken,
    SourceManifest? manifest,
    ImagePriority? priority,
    ImagePriority Function()? priorityOf,
  }) {
    final key = decryption?.cacheKey(cacheKey ?? url) ?? cacheKey ?? url;
    final generation = _generation;
    final source = manifest?.key ?? partition;
    final sourceGeneration = imageTransportGeneration(source);
    Future<Uint8List> fetch(
      CancelToken cancelToken,
      ImagePriority Function() priority,
    ) async {
      _checkCancelled(cancelToken);
      final hit = await cached(key, partition: partition);
      _checkCancelled(cancelToken);
      if (hit != null) return hit;
      final bytes = await _download(
        [url, ...fallbacks],
        headers,
        partition,
        cancelToken,
        decryption,
        manifest,
        () {
          final inherited = priorityOf?.call();
          return inherited != null && inherited.index < priority().index
              ? inherited
              : priority();
        },
        () => sourceGeneration == imageTransportGeneration(source),
      );
      _checkCancelled(cancelToken);
      await _withKeyRead(key, () async {
        if (generation != _generation ||
            sourceGeneration != imageTransportGeneration(source)) {
          return;
        }
        final f = await _cacheFile(key, partition: partition);
        final committed = await _writeImageFile(
          f,
          bytes,
          canCommit: () {
            _checkCancelled(cancelToken);
            return generation == _generation &&
                sourceGeneration == imageTransportGeneration(source);
          },
        );
        if (!committed) return;
        _rememberHit(f.path, bytes.length);
      });
      // trim 防抖后再取写锁，避免每次下载都阻塞其它 key 的读取。
      _scheduleTrim();
      return bytes;
    }

    return _inflight.run(
      jsonEncode([
        partition,
        key,
        generation,
        sourceGeneration,
        manifest?.json['imageNetwork'],
      ]),
      fetch,
      priority:
          priority ??
          (highPriority ? ImagePriority.visible : ImagePriority.background),
      cancelToken: cancelToken,
      onPromoted: _scheduler.refresh,
    );
  }

  Future<Uint8List> _download(
    List<String> urls,
    Map<String, String> headers,
    String partition,
    CancelToken token,
    ImageDecryption? decryption,
    SourceManifest? manifest,
    ImagePriority Function() priority,
    bool Function() isCurrent,
  ) async {
    Object? lastError;
    await _ensureRoutesLoaded();
    for (final url in urls) {
      for (var attempt = 0; attempt < 2; attempt++) {
        _checkCancelled(token);
        if (!isCurrent()) throw SourceError('CANCELLED', '媒体会话已关闭');
        void Function()? release;
        try {
          final uri = Uri.parse(url);
          final declared = createImageTransport(
            manifest,
            headers: headers,
            partition: partition,
          );
          // 浏览器图片只用于声明的图片域；其他主机按普通图片原生加载。
          final browser =
              declared != null &&
                  hostInDomains(uri.host, declared.policy.domains)
              ? declared
              : null;
          if (declared != null && browser == null) await declared.close();
          Future<void> acquire(Uri uri) async {
            release?.call();
            release = null;
            release = await _scheduler.acquire(
              uri.host,
              priority: priority,
              token: token,
              browserSession: browser == null
                  ? null
                  : imageTransportIdentity(manifest!, headers, partition),
            );
          }

          Future<Uint8List> checked(Uint8List encrypted) async {
            final bytes = decryption == null
                ? encrypted
                : await decryption.decodeAsync(
                    encrypted,
                    looksLikeImage: (data) =>
                        data.length >= 64 && _looksLikeImageBytes(data),
                  );
            if (bytes.length < 64 || !_looksLikeImageBytes(bytes)) {
              throw SourceError('PARSE', '服务器返回的不是图片', url: url);
            }
            return bytes;
          }

          Future<Uint8List> viaBrowser(MediaTransport browser) async {
            await acquire(uri);
            final result = await browser.fetch(
              uri,
              maxBytes: 20 * 1024 * 1024,
              cancelToken: token,
            );
            return await checked(result.bytes);
          }

          Future<Uint8List> viaNative() async {
            final res = await HttpService.instance.send(
              method: 'GET',
              url: url,
              headers: {
                // 不主动协商各平台发布引擎尚未普遍支持的 AVIF。
                // 保留通用图片类型及源自定义请求头，由实际解码决定是否可用。
                'Accept': 'image/webp,image/apng,image/*,*/*;q=0.8',
                ...headers,
              },
              timeout: const Duration(seconds: 45),
              maxBytes: 20 * 1024 * 1024,
              partition: partition,
              detectCloudflare: false,
              cancelToken: token,
              beforeRequest: acquire,
            );
            if (!res.ok) {
              throw SourceError(
                'HTTP',
                '图片 HTTP {status}',
                params: {'status': res.status},
                status: res.status,
                url: url,
              );
            }
            return await checked(res.bytes);
          }

          final Uint8List bytes;
          if (browser == null) {
            bytes = await viaNative();
          } else {
            // 声明浏览器图片的站点也先尝试原生请求，按主机记住可用的方式；
            // 图片主机或浏览器来源页变化时不会让所有封面一起失效。
            final route = '${manifest!.key}|${uri.host}';
            final browserFirst = _browserRoutes.contains(route);
            try {
              bytes = browserFirst
                  ? await viaBrowser(browser)
                  : await viaNative();
            } on SourceError catch (first) {
              if (first.code == 'CANCELLED') rethrow;
              release?.call();
              release = null;
              final Uint8List fallback;
              try {
                fallback = browserFirst
                    ? await viaNative()
                    : await viaBrowser(browser);
              } on SourceError catch (second) {
                if (second.code == 'CANCELLED') rethrow;
                throw first.status == 404 ? first : second;
              }
              if (browserFirst) {
                _setBrowserRoute(route, false);
              } else {
                _setBrowserRoute(route, true);
              }
              return fallback;
            } finally {
              await browser.close();
            }
          }
          return bytes;
        } on SourceError catch (e) {
          release?.call();
          release = null;
          if (e.code == 'CANCELLED' || e.code == 'CONFIG') rethrow;
          lastError = e;
          if (e.status == 404 || e.status == 403) {
            break; // try next mirror instead of retrying
          }
          await awaitCancelled(
            Future<void>.delayed(Duration(milliseconds: 400 * (attempt + 1))),
            token,
          );
        } finally {
          release?.call();
        }
      }
    }
    throw lastError ?? SourceError('NETWORK', '图片加载失败');
  }

  Future<int> cacheSize() async {
    await _index();
    await _trim();
    return _bytes + await SubscriptionCache.instance.size();
  }

  Future<void> clear() {
    _generation++;
    return _withWrite(() async {
      if (await _dir.exists()) await _dir.delete(recursive: true);
      _files.clear();
      _bytes = 0;
      _indexedPath = _dir.path;
      await invalidateImageTransports();
      await SubscriptionCache.instance.clear();
    });
  }

  void _scheduleTrim() {
    if (_trimTimer != null) return;
    _trimTimer = Timer(const Duration(seconds: 4), () {
      _trimTimer = null;
      if (WorkScheduler.instance.interactive) {
        WorkScheduler.instance.whenIdle(_runScheduledTrim);
      } else {
        _runScheduledTrim();
      }
    });
  }

  void _runScheduledTrim() {
    unawaited(
      trim().catchError((Object e) => AppLog.error(e, event: 'image_cache')),
    );
  }

  /// Trims the cache to the configured size, oldest files first.
  /// 索引扫描在后台 isolate 完成，删除阶段不拿全局写锁，避免阻塞正在显示的封面。
  Future<void> trim() async {
    await _index();
    await _trim();
  }

  Future<void> _trim() async {
    final totalLimit = AppSettings.instance.cacheLimitMb * 1024 * 1024;
    final mediaSize = await SubscriptionCache.instance.size();
    if (_bytes + mediaSize <= totalLimit) return;
    final limit = (totalLimit - mediaSize).clamp(0, totalLimit);
    final files = _files.entries.toList()
      ..sort((a, b) => a.value.modified.compareTo(b.value.modified));
    for (final file in files) {
      if (_bytes <= limit * 0.8) break;
      final snapshot = _files[file.key];
      if (snapshot == null) continue;
      _forget(file.key);
      try {
        final f = File(file.key);
        if (await f.exists()) await f.delete();
      } catch (_) {}
    }
    debugPrint('image cache trimmed to ${_bytes ~/ 1048576} MB');
    await SubscriptionCache.instance.trim(
      (totalLimit - _bytes).clamp(0, totalLimit),
    );
  }
}

/// 在后台 isolate 中递归扫描图片缓存；只返回可发送的原始值。
Future<List<List<Object>>> _scanImageDirectory(String path) async {
  final dir = Directory(path);
  final out = <List<Object>>[];
  if (!await dir.exists()) return out;
  await for (final entity in dir.list(recursive: true, followLinks: false)) {
    if (entity is! File) continue;
    if (p.basename(entity.path).contains('.tmp-')) {
      try {
        await entity.delete();
      } catch (_) {}
      continue;
    }
    try {
      final stat = await entity.stat();
      out.add([entity.path, stat.size, stat.modified.millisecondsSinceEpoch]);
    } catch (_) {}
  }
  return out;
}

bool _looksLikeImageBytes(Uint8List b) {
  if (b.length < 4) return false;
  if (b[0] == 0xFF && b[1] == 0xD8) return true; // jpeg
  if (b[0] == 0x89 && b[1] == 0x50) return true; // png
  if (b[0] == 0x47 && b[1] == 0x49) return true; // gif
  if (b[0] == 0x52 && b[1] == 0x49 && b.length > 12 && b[8] == 0x57) {
    return true; // webp
  }
  if (b.length > 12 &&
      b[4] == 0x66 &&
      b[5] == 0x74 &&
      b[6] == 0x79 &&
      b[7] == 0x70) {
    return true; // avif/heic
  }
  if (b[0] == 0x42 && b[1] == 0x4D) return true; // bmp
  return false;
}

/// 多读单写：不同 key 的读可并行；trim/clear 独占写。
/// 写者优先，避免持续读请求让 trim/clear 长期饥饿。
class _ImageStoreRwLock {
  int _readers = 0;
  bool _writing = false;
  int _waitingWriters = 0;
  final List<Completer<void>> _readQueue = <Completer<void>>[];
  final List<Completer<void>> _writeQueue = <Completer<void>>[];

  Future<T> read<T>(Future<T> Function() action) async {
    while (_writing || _waitingWriters > 0) {
      final gate = Completer<void>();
      _readQueue.add(gate);
      await gate.future;
    }
    _readers++;
    try {
      return await action();
    } finally {
      _readers--;
      _drain();
    }
  }

  Future<T> write<T>(Future<T> Function() action) async {
    _waitingWriters++;
    while (_writing || _readers > 0) {
      final gate = Completer<void>();
      _writeQueue.add(gate);
      await gate.future;
    }
    _waitingWriters--;
    _writing = true;
    try {
      return await action();
    } finally {
      _writing = false;
      _drain();
    }
  }

  void _drain() {
    if (_writing) return;
    if (_waitingWriters > 0) {
      if (_readers == 0 && _writeQueue.isNotEmpty) {
        final gate = _writeQueue.removeAt(0);
        if (!gate.isCompleted) gate.complete();
      }
      return;
    }
    while (_readQueue.isNotEmpty) {
      final gate = _readQueue.removeAt(0);
      if (!gate.isCompleted) gate.complete();
    }
  }
}
