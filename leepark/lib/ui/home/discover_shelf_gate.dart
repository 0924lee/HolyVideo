import 'package:flutter/foundation.dart';

/// 发现页多货架并发闸门：限制同时「激活」（拉 feed / 预解码）的货架数。
///
/// 首屏 eager 货架优先占坑；其余进视口后再排队。不替代
/// [ImageScrollPressure] / CoverRevealGate，只在货架级挡住雪崩。
class DiscoverShelfGate {
  DiscoverShelfGate._();

  /// 同时允许激活的货架上限（含首屏预热）。
  static const maxActive = 3;

  static final _active = <Object>{};
  static final _queue = <_Waiter>[];

  @visibleForTesting
  static int get debugActiveCount => _active.length;

  @visibleForTesting
  static int get debugQueuedCount => _queue.length;

  @visibleForTesting
  static void debugReset() {
    _active.clear();
    _queue.clear();
  }

  /// 已持有或成功占坑时返回 true。
  static bool tryAcquire(Object key) {
    if (_active.contains(key)) return true;
    if (_active.length >= maxActive) return false;
    _active.add(key);
    return true;
  }

  static void release(Object key) {
    if (!_active.remove(key)) return;
    _drain();
  }

  /// 占不到坑时排队；[priority] 越小越先（首屏 ordinal 优先）。
  static void request(
    Object key,
    VoidCallback onGranted, {
    int priority = 1 << 20,
  }) {
    if (tryAcquire(key)) {
      onGranted();
      return;
    }
    _queue.removeWhere((w) => w.key == key);
    _queue.add(_Waiter(key, onGranted, priority));
    _queue.sort((a, b) => a.priority.compareTo(b.priority));
  }

  static void cancel(Object key) {
    _queue.removeWhere((w) => w.key == key);
    release(key);
  }

  static void _drain() {
    while (_active.length < maxActive && _queue.isNotEmpty) {
      final next = _queue.removeAt(0);
      if (_active.contains(next.key)) {
        next.onGranted();
        continue;
      }
      _active.add(next.key);
      next.onGranted();
    }
  }
}

class _Waiter {
  _Waiter(this.key, this.onGranted, this.priority);
  final Object key;
  final VoidCallback onGranted;
  final int priority;
}
