import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:isolate';
import 'dart:typed_data';

import 'package:crypto/crypto.dart';
import 'package:path/path.dart' as p;

import '../core/app_log.dart';
import '../core/async_tasks.dart';
import '../core/models.dart';
import '../core/storage.dart';
import '../core/work_scheduler.dart';

class HomeCacheResult {
  const HomeCacheResult(this.data, {this.stale = false});
  final Map<String, dynamic> data;
  final bool stale;
}

class _MemoryEntry {
  const _MemoryEntry({
    required this.data,
    required this.written,
    required this.bytes,
    required this.source,
  });
  final Map<String, dynamic> data;
  final int written;
  final int bytes;
  final String? source;
}

/// 管理可重建的作品与访问地址缓存，与媒体文件、离线下载分开计量和清理。
///
/// 热路径先查内存 LRU，再按哈希分片读磁盘；大 JSON 编解码交给单一后台
/// isolate 队列，不再每次缓存命中都启动一个新的 isolate。所有磁盘写入仍然
/// 走原子替换，账号/ Cookie 失效时同时丢弃内存和磁盘条目。
class HomeCache {
  HomeCache({
    Directory? directory,
    DateTime Function()? clock,
    this.budget = 32 * 1024 * 1024,
    this.memoryBudget = 8 * 1024 * 1024,
  }) // ignore: prefer_initializing_formals
  : _directory = directory,
       _clock = clock ?? DateTime.now;
  static final instance = HomeCache();
  static const lifetime = Duration(minutes: 15);
  static bool invalidatesContent(Object error) =>
      error is SourceError &&
      {'LOGIN_REQUIRED', 'AUTH', 'NOT_FOUND'}.contains(error.code);

  static const _shardCount = 8;
  static const _isolateThreshold = 96 * 1024;

  final Directory? _directory;
  final DateTime Function() _clock;
  final int budget;
  final int memoryBudget;
  final _disk = SerialExecutor();
  final List<SerialExecutor> _shards = List<SerialExecutor>.generate(
    _shardCount,
    (_) => SerialExecutor(),
  );
  final _codec = SerialExecutor();
  final _memory = <String, _MemoryEntry>{};
  int _memoryBytes = 0;
  DateTime? _lastTrim;
  int _approxBytes = 0;
  final _pending = <String, Future<HomeCacheResult>>{};
  final _refreshes = <String, int>{};
  int _requestSequence = 0;
  int _generation = 0;
  final _sourceGenerations = <String, int>{};
  Directory get directory =>
      _directory ?? Directory(p.join(AppPaths.cache.path, 'home_metadata'));

  int get debugMemoryBytes => _memoryBytes;
  int get debugMemoryEntries => _memory.length;

  static Object? _canonical(Object? value) {
    if (value is Map) {
      final keys = value.keys.map((k) => k.toString()).toList()..sort();
      return {for (final key in keys) key: _canonical(value[key])};
    }
    if (value is List) return value.map(_canonical).toList();
    return value;
  }

  Future<HomeCacheResult> request(
    List<Object?> identity,
    Future<Map<String, dynamic>> Function() load, {
    bool refresh = false,
    String requestGroup = 'foreground',
    bool Function(Map<String, dynamic>)? shouldCache,
    Map<String, dynamic> Function(Map<String, dynamic>)? serialize,
    void Function(Map<String, dynamic>)? onCached,
    String? source,
  }) {
    if (source != null && !RegExp(r'^[a-zA-Z0-9_-]+$').hasMatch(source)) {
      throw ArgumentError.value(source, 'source');
    }
    // 网络/会话原值只参与摘要，不进入文件名、正文或诊断日志。
    final key = sha256
        .convert(utf8.encode(jsonEncode(_canonical([source, ...identity]))))
        .toString();
    final generation = _generation;
    final sourceGeneration = _sourceGenerations[source] ?? 0;
    bool current() =>
        generation == _generation &&
        sourceGeneration == (_sourceGenerations[source] ?? 0);
    final rootPath = source == null
        ? directory.path
        : p.join(directory.path, source);
    final filePath = p.join(rootPath, '$key.json');
    final pendingKey =
        '${directory.path}/$generation/$source/$sourceGeneration/$key/$refresh/$requestGroup/${onCached == null ? 0 : ++_requestSequence}';
    final existing = _pending[pendingKey];
    if (existing != null) return existing;
    final sequence = ++_requestSequence;
    return _pending[pendingKey] ??=
        _request(
          key,
          filePath,
          rootPath,
          current,
          load,
          refresh,
          shouldCache,
          serialize,
          sequence,
          onCached,
          requestGroup == 'foreground' || refresh,
          source,
        ).whenComplete(() {
          _pending.remove(pendingKey);
          if (!_pending.keys.any((pending) => pending.contains('/$key/'))) {
            _refreshes.remove(key);
          }
        });
  }

  bool _fresh(int written) {
    final now = _clock();
    return !now.isBefore(DateTime.fromMillisecondsSinceEpoch(written)) &&
        now.difference(DateTime.fromMillisecondsSinceEpoch(written)) < lifetime;
  }

  _MemoryEntry? _memoryHit(String path, bool Function() current) {
    final entry = _memory.remove(path);
    if (entry == null) return null;
    if (!current()) return null;
    // Re-insert to refresh LRU order.
    _memory[path] = entry;
    return entry;
  }

  void _remember(
    String filePath,
    String? source,
    Map<String, dynamic> data,
    int written,
    int bytes,
  ) {
    final previous = _memory.remove(filePath);
    if (previous != null) _memoryBytes -= previous.bytes;
    if (bytes > memoryBudget || bytes <= 0) return;
    _memory[filePath] = _MemoryEntry(
      data: data,
      written: written,
      bytes: bytes,
      source: source,
    );
    _memoryBytes += bytes;
    while (_memoryBytes > memoryBudget && _memory.isNotEmpty) {
      final key = _memory.keys.first;
      final removed = _memory.remove(key);
      if (removed != null) _memoryBytes -= removed.bytes;
    }
  }

  void _forgetMemory(String filePath) {
    final removed = _memory.remove(filePath);
    if (removed != null) _memoryBytes -= removed.bytes;
  }

  Future<HomeCacheResult> _request(
    String key,
    String filePath,
    String rootPath,
    bool Function() current,
    Future<Map<String, dynamic>> Function() load,
    bool refresh,
    bool Function(Map<String, dynamic>)? shouldCache,
    Map<String, dynamic> Function(Map<String, dynamic>)? serialize,
    int sequence,
    void Function(Map<String, dynamic>)? onCached,
    bool foreground,
    String? source,
  ) async {
    final root = Directory(rootPath);
    final file = File(filePath);
    final shard = _shards[_stableHash(key) & (_shardCount - 1)];

    // Memory hit runs before the first await, so cached content can render in
    // the same frame that navigation starts.
    final memory = _memoryHit(filePath, current);
    if (memory != null) {
      AppLog.debug({
        'event': 'metadata_cache',
        'site': source,
        'outcome': 'success',
      });
      onCached?.call(memory.data);
      if (onCached == null && !refresh && _fresh(memory.written)) {
        return HomeCacheResult(memory.data);
      }
    }

    ({int written, Map<String, dynamic> data})? cached;
    if (memory != null) {
      cached = (written: memory.written, data: memory.data);
    } else {
      cached = await shard.run(() async {
        try {
          final nowMs = _clock().millisecondsSinceEpoch;
          final entry = await _readCacheEntryAsync(filePath, budget, nowMs);
          if (entry == null) return null;
          final written = entry['written'];
          final data = entry['data'];
          if (written is! int || data is! Map) return null;
          return (written: written, data: data.cast<String, dynamic>());
        } on FileSystemException {
          return null;
        }
      });
      if (cached != null && current()) {
        final size = _estimateValue(cached.data);
        _remember(filePath, source, cached.data, cached.written, size);
        AppLog.debug({
          'event': 'metadata_cache',
          'site': source,
          'outcome': 'success',
        });
        onCached?.call(cached.data);
        if (onCached == null && !refresh && _fresh(cached.written)) {
          return HomeCacheResult(cached.data);
        }
      } else if (cached != null) {
        cached = null;
      }
    }

    Map<String, dynamic> data;
    AppLog.debug({
      'event': 'metadata_refresh',
      'site': source,
      'outcome': 'started',
    });
    // 只读取已有缓存不会让正在进行的最新请求失去写入资格。
    if (foreground && sequence > (_refreshes[key] ?? 0)) {
      _refreshes[key] = sequence;
    } else {
      _refreshes.putIfAbsent(key, () => sequence);
    }
    try {
      data = await load();
    } on SourceError catch (error) {
      if (invalidatesContent(error)) {
        _forgetMemory(filePath);
        try {
          await shard.run(() async {
            if (current() &&
                (_refreshes[key] ?? 0) == sequence &&
                await file.exists()) {
              await file.delete();
            }
          });
        } on FileSystemException {
          /* 不掩盖原始权限错误。 */
        }
      }
      if ({'NETWORK', 'TIMEOUT'}.contains(error.code) &&
          !refresh &&
          cached != null &&
          current()) {
        return HomeCacheResult(cached.data, stale: true);
      }
      rethrow;
    }
    if (shouldCache?.call(data) == false) return HomeCacheResult(data);
    final written = _clock().millisecondsSinceEpoch;
    final serialized = serialize?.call(data) ?? data;
    final entry = <String, dynamic>{'written': written, 'data': serialized};
    Uint8List bytes;
    try {
      bytes = await _encodeEntry(entry);
    } catch (_) {
      bytes = Uint8List.fromList(utf8.encode(jsonEncode(entry)));
    }
    if (current()) {
      _remember(filePath, source, serialized, written, bytes.length);
    }
    // 缓存写入失败不得使已成功的主页网络读取失败。
    var trimDue = false;
    try {
      await shard.run(() async {
        if (!current() ||
            (_refreshes[key] ?? 0) != sequence ||
            bytes.length > budget) {
          return;
        }
        await root.create(recursive: true);
        await writeFileAtomic(
          file,
          bytes,
          canCommit: () => current() && (_refreshes[key] ?? 0) == sequence,
          flush: false,
        );
        _approxBytes += bytes.length;
        // 只有估算容量超过预算或隔一段时间才扫描目录，且只在后台空闲时做。
        final now = _clock();
        _lastTrim ??= now;
        if (_approxBytes > budget ||
            now.difference(_lastTrim!) >= const Duration(minutes: 3)) {
          _lastTrim = now;
          _approxBytes = 0;
          trimDue = true;
        }
      });
    } on FileSystemException {
      /* 可重建缓存，保留网络结果。 */
    } catch (_) {
      /* 单条缓存写入失败不影响网络结果。 */
    }
    if (trimDue) {
      WorkScheduler.instance.scheduleBackground('home-cache-trim', () async {
        try {
          await _disk.run(() => _trim(directory));
        } on FileSystemException {
          /* 可重建缓存，下次再清理。 */
        }
      });
    }
    return HomeCacheResult(data);
  }

  Future<Uint8List> _encodeEntry(Map<String, dynamic> entry) async {
    final encoded = jsonEncode(entry);
    final bytes = utf8.encode(encoded);
    if (bytes.length <= _isolateThreshold) return Uint8List.fromList(bytes);
    return _codec.run(
      () =>
          Isolate.run(() => Uint8List.fromList(utf8.encode(jsonEncode(entry)))),
    );
  }

  Future<List<(File, FileStat)>> _files(Directory root) async {
    if (!await root.exists()) return [];
    final files = <(File, FileStat)>[];
    await for (final entity in root.list(recursive: true, followLinks: false)) {
      if (entity is! File || !entity.path.endsWith('.json')) continue;
      try {
        files.add((entity, await entity.stat()));
      } on FileSystemException {
        /* 并发清理。 */
      }
    }
    return files;
  }

  Future<void> _trim(Directory root) async {
    final files = await _files(root)
      ..sort((a, b) => a.$2.modified.compareTo(b.$2.modified));
    var bytes = files.fold(0, (sum, file) => sum + file.$2.size);
    for (final file in files) {
      if (bytes <= budget) break;
      await file.$1.delete();
      bytes -= file.$2.size;
    }
  }

  Future<int> size() => _disk.run(
    () async =>
        (await _files(directory))
            .fold<int>(0, (sum, file) => sum + file.$2.size),
  );

  Future<void> clear() {
    _generation++;
    _memory.clear();
    _memoryBytes = 0;
    final root = directory;
    return () async {
      await Future.wait([for (final shard in _shards) shard.settled]);
      await _disk.run(() async {
        if (await root.exists()) await root.delete(recursive: true);
      });
    }();
  }

  Future<void> clearSource(String source) {
    if (!RegExp(r'^[a-zA-Z0-9_-]+$').hasMatch(source)) {
      throw ArgumentError.value(source, 'source');
    }
    _sourceGenerations[source] = (_sourceGenerations[source] ?? 0) + 1;
    _memory.removeWhere((path, entry) {
      if (entry.source == source) {
        _memoryBytes -= entry.bytes;
        return true;
      }
      return false;
    });
    if (_memoryBytes < 0) _memoryBytes = 0;
    final root = Directory(p.join(directory.path, source));
    return () async {
      await Future.wait([for (final shard in _shards) shard.settled]);
      await _disk.run(() async {
        if (await root.exists()) await root.delete(recursive: true);
      });
    }();
  }
}

int _stableHash(String value) {
  var hash = 0;
  for (final unit in value.codeUnits) {
    hash = ((hash * 31) + unit) & 0x7fffffff;
  }
  return hash;
}

int _estimateValue(Object? value) {
  if (value is String) return value.length * 2 + 8;
  if (value is num || value is bool || value == null) return 8;
  if (value is List) {
    var total = 16;
    for (final item in value) {
      total += 8 + _estimateValue(item);
    }
    return total;
  }
  if (value is Map) {
    var total = 24;
    for (final entry in value.entries) {
      total += 16 + _estimateValue(entry.key) + _estimateValue(entry.value);
    }
    return total;
  }
  return 32;
}

Future<Map<String, dynamic>?> _readCacheEntryAsync(
  String path,
  int budget,
  int nowMs,
) async {
  final file = File(path);
  try {
    if (!await file.exists()) return null;
    final stat = await file.stat();
    if (stat.size > budget) {
      await file.delete();
      return null;
    }
    if (stat.size <= HomeCache._isolateThreshold) {
      final decoded = jsonDecode(await file.readAsString());
      final entry = _normalizeCacheEntry(decoded);
      if (entry == null) return null;
      await file.setLastModified(DateTime.fromMillisecondsSinceEpoch(nowMs));
      return entry;
    }
    final entry = await Isolate.run(() => _readCacheEntry(path, budget, nowMs));
    return entry;
  } on FileSystemException {
    return null;
  } on FormatException {
    return null;
  }
}

Map<String, dynamic>? _normalizeCacheEntry(Object? entry) {
  if (entry is! Map ||
      entry['written'] is! int ||
      entry['written'] < -8640000000000000 ||
      entry['written'] > 8640000000000000 ||
      entry['data'] is! Map) {
    return null;
  }
  return {
    'written': entry['written'],
    'data': (entry['data'] as Map).cast<String, dynamic>(),
  };
}

Future<Map<String, dynamic>?> _readCacheEntry(
  String path,
  int budget,
  int nowMs,
) async {
  final file = File(path);
  try {
    if (!await file.exists()) return null;
    if (await file.length() > budget) {
      await file.delete();
      return null;
    }
    final entry = _normalizeCacheEntry(jsonDecode(await file.readAsString()));
    if (entry == null) return null;
    await file.setLastModified(DateTime.fromMillisecondsSinceEpoch(nowMs));
    return entry;
  } on FileSystemException {
    return null;
  } on FormatException {
    return null;
  }
}
