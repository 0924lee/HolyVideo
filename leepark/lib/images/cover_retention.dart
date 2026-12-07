import 'package:flutter/material.dart';

import 'image_tasks.dart';
import 'park_image.dart';

/// 源首页分类是否保留已解码封面；非当前且非邻接 tab 为 false。
class CoverRetention extends InheritedWidget {
  const CoverRetention({
    super.key,
    required this.retain,
    required super.child,
  });

  final bool retain;

  static CoverRetention? maybeOf(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<CoverRetention>();

  static bool retainOf(BuildContext context) =>
      maybeOf(context)?.retain ?? true;

  @override
  bool updateShouldNotify(covariant CoverRetention oldWidget) =>
      retain != oldWidget.retain;
}

/// 闲置分类回收封面：异步逐条 evict，滑动中不应调用（由调度方保证）。
/// [isProtected] 为 true 的项跳过（当前/邻接 tab 或共享 URL 不得清缓存）。
Future<int> evictDecodedCovers(
  Iterable<({String source, String url})> covers, {
  Future<bool> Function(String source, String url)? evict,
  bool Function()? shouldAbort,
  bool Function(String source, String url)? isProtected,
}) async {
  final action = evict ??
      ((source, url) => ParkImage.url(source, url).evict());
  var count = 0;
  for (final cover in covers) {
    if (shouldAbort?.call() ?? false) break;
    final url = cover.url;
    if (url.isEmpty) continue;
    if (isProtected?.call(cover.source, url) ?? false) continue;
    try {
      final ok = await action(cover.source, url);
      if (ok) count++;
    } catch (_) {
      // 单项失败不影响其余回收。
    }
  }
  return count;
}

/// 从作品条目收集可回收封面 URL（主封面 + coverImages）。
List<({String source, String url})> coverEvictionTargets(
  Iterable<dynamic> items,
) {
  final out = <({String source, String url})>[];
  final seen = <String>{};
  for (final item in items) {
    final source = item.source as String;
    void add(String url) {
      if (url.isEmpty) return;
      final key = '$source|$url';
      if (!seen.add(key)) return;
      out.add((source: source, url: url));
    }

    add(item.cover as String);
    final images = item.coverImages;
    if (images is List) {
      for (final url in images) {
        if (url is String) add(url);
      }
    }
  }
  return out;
}

/// 测试用：记录一次闲置回收调度是否发生。
class CoverRecycleScheduler {
  CoverRecycleScheduler._();

  @visibleForTesting
  static int debugScheduleCount = 0;

  @visibleForTesting
  static void debugReset() => debugScheduleCount = 0;

  /// 滑动忙时挂起，空闲后再回收；[retain] 变回 true 则取消。
  static void schedule({
    required bool Function() shouldAbort,
    required Future<void> Function() recycle,
    Listenable? pressure,
  }) {
    debugScheduleCount++;
    final listenable = pressure ?? ImageScrollPressure.listenable;
    void attempt() {
      if (shouldAbort()) {
        listenable.removeListener(attempt);
        return;
      }
      if (ImageScrollPressure.active) return;
      listenable.removeListener(attempt);
      recycle();
    }

    if (!ImageScrollPressure.active) {
      attempt();
      return;
    }
    listenable.addListener(attempt);
  }
}
