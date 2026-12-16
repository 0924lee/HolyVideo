import 'dart:async';

import 'package:flutter/widgets.dart';

import '../core/work_scheduler.dart';
import '../ui/widgets/common.dart';
import 'cover_decoded_cache.dart';
import 'image_tasks.dart';
import 'park_image.dart';

/// 停稳后按滚动方向预解码封面并钉住，换内存换滑入零等待。
class CoverPrefetch {
  CoverPrefetch._();

  /// 前方预解码屏数（按「一屏约 [perScreen] 张」估算）。
  static const screensAhead = 2;
  static const perScreen = 8;
  static const _maxConcurrent = 4;
  static int _active = 0;
  static final List<Completer<void>> _waiters = <Completer<void>>[];

  static Future<void> _acquire() async {
    while (_active >= _maxConcurrent) {
      final gate = Completer<void>();
      _waiters.add(gate);
      await gate.future;
    }
    _active++;
  }

  static void _release() {
    _active--;
    if (_waiters.isNotEmpty) {
      final gate = _waiters.removeAt(0);
      if (!gate.isCompleted) gate.complete();
    }
  }

  static Future<void> warm(
    BuildContext context, {
    required String source,
    required String url,
    required Size logicalSize,
    BoxFit fit = BoxFit.cover,
  }) async {
    if (url.isEmpty || logicalSize.width <= 0 || logicalSize.height <= 0) {
      return;
    }
    if (ImageScrollPressure.active || !WorkScheduler.instance.allowBackground) {
      return;
    }
    final ratio = MediaQuery.devicePixelRatioOf(context);
    final pixel = Size(logicalSize.width * ratio, logicalSize.height * ratio);
    final provider = CoverDecodeProvider(
      ParkImage.url(source, url),
      pixel,
      fit,
    );
    if (CoverDecodedCache.isPinned(provider)) return;
    final config = createLocalImageConfiguration(context);
    await _acquire();
    try {
      if (CoverDecodedCache.isPinned(provider)) return;
      CoverDecodedCache.pin(provider, config);
      if (!context.mounted) return;
      await precacheImage(provider, context);
    } catch (_) {
      // 预解码失败由可见封面正常路径重试。
    } finally {
      _release();
    }
  }

  /// 从 [start] 起预热最多 [screensAhead]*[perScreen] 张。
  static void warmRange(
    BuildContext context, {
    required List<({String source, String url})> covers,
    required int start,
    required Size logicalSize,
    BoxFit fit = BoxFit.cover,
  }) {
    if (ImageScrollPressure.active || !WorkScheduler.instance.allowBackground) {
      return;
    }
    final end = (start + screensAhead * perScreen).clamp(0, covers.length);
    for (var i = start; i < end; i++) {
      final cover = covers[i];
      unawaited(
        warm(
          context,
          source: cover.source,
          url: cover.url,
          logicalSize: logicalSize,
          fit: fit,
        ),
      );
    }
  }
}
