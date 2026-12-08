import 'package:flutter/foundation.dart';
import 'package:flutter/painting.dart';

/// 已解码封面的 ImageCache 钉扎与上限，避免滑动/远 tab 卸 widget 后被 LRU 挤掉再闪回。
class CoverDecodedCache {
  CoverDecodedCache._();

  static bool _configured = false;

  /// 同时钉住的封面上限；超出按最久未触碰淘汰。
  /// 1.7.168：在 166 基线上继续放大钉扎（独立进程 LMK 风险更高）。
  static const int maxPins = 2400;

  static final Map<Object, _Pin> _pins = <Object, _Pin>{};
  static int _clock = 0;

  @visibleForTesting
  static int get debugPinCount => _pins.length;

  @visibleForTesting
  static bool get debugConfigured => _configured;

  @visibleForTesting
  static void debugReset() {
    for (final pin in _pins.values) {
      pin.dispose();
    }
    _pins.clear();
    _configured = false;
    _clock = 0;
  }

  /// 提高 ImageCache 容量，容纳源首页网格 + 邻接分类封面。
  static void ensureConfigured() {
    if (_configured) return;
    _configured = true;
    final cache = PaintingBinding.instance.imageCache;
    // 1.7.168：吃内存换跟手 — 约 3GB / 10000 张已解码图（相对 166 再翻倍）。
    if (cache.maximumSize < 10000) cache.maximumSize = 10000;
    const targetBytes = 3072 * 1024 * 1024; // 3 GiB
    if (cache.maximumSizeBytes < targetBytes) {
      cache.maximumSizeBytes = targetBytes;
    }
  }

  /// 保持 [provider] 对应解码图存活；同一 key 重复调用只刷新触碰时间。
  static void pin(ImageProvider provider, ImageConfiguration configuration) {
    ensureConfigured();
    final key = provider;
    final existing = _pins[key];
    if (existing != null) {
      existing.touch(++_clock);
      return;
    }
    final stream = provider.resolve(configuration);
    late ImageStreamListener listener;
    listener = ImageStreamListener((ImageInfo info, bool synchronous) {
      final completer = stream.completer;
      if (completer == null) return;
      if (_pins.containsKey(key)) return;
      final handle = completer.keepAlive();
      _pins[key] = _Pin(
        handle: handle,
        stream: stream,
        listener: listener,
        touched: ++_clock,
      );
      _trim();
    }, onError: (Object _, StackTrace? __) {});
    stream.addListener(listener);
  }

  static void unpin(ImageProvider provider) {
    _pins.remove(provider)?.dispose();
  }

  static void _trim() {
    if (_pins.length <= maxPins) return;
    final ordered = _pins.entries.toList()
      ..sort((a, b) => a.value.touched.compareTo(b.value.touched));
    final overflow = _pins.length - maxPins;
    for (var i = 0; i < overflow; i++) {
      _pins.remove(ordered[i].key)?.dispose();
    }
  }
}

class _Pin {
  _Pin({
    required this.handle,
    required this.stream,
    required this.listener,
    required this.touched,
  });

  final ImageStreamCompleterHandle handle;
  final ImageStream stream;
  final ImageStreamListener listener;
  int touched;

  void touch(int clock) => touched = clock;

  void dispose() {
    stream.removeListener(listener);
    handle.dispose();
  }
}
