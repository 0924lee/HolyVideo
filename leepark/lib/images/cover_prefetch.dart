import 'dart:async';

import 'package:flutter/widgets.dart';

import '../ui/widgets/common.dart';
import 'cover_decoded_cache.dart';
import 'image_tasks.dart';
import 'park_image.dart';

/// 跟手预解码封面并钉住：滑动中前方约 1 屏（降并发），停稳前方约 3 屏。
class CoverPrefetch {
  CoverPrefetch._();

  /// 停稳时前方预解码屏数。
  static const screensAheadIdle = 3;

  /// 滑动中前方预解码屏数（降载）。
  static const screensAheadScrolling = 1;

  static const perScreen = 12;

  /// 同时进行的 warm 上限，避免主线程/解码队列被打爆。
  static const maxInflightScrolling = 4;
  static const maxInflightIdle = 12;

  static int _inflight = 0;
  static int _lastScrollWarmMs = 0;
  static const _scrollWarmMinIntervalMs = 48;

  static Future<void> warm(
    BuildContext context, {
    required String source,
    required String url,
    required Size logicalSize,
    BoxFit fit = BoxFit.cover,
    bool allowWhileScrolling = false,
  }) async {
    if (url.isEmpty || logicalSize.width <= 0 || logicalSize.height <= 0) {
      return;
    }
    if (ImageScrollPressure.active && !allowWhileScrolling) return;
    final limit = ImageScrollPressure.active ? maxInflightScrolling : maxInflightIdle;
    if (_inflight >= limit) return;
    _inflight++;
    try {
      final ratio = MediaQuery.devicePixelRatioOf(context);
      final pixel = Size(
        logicalSize.width * ratio,
        logicalSize.height * ratio,
      );
      final provider = CoverDecodeProvider(
        ParkImage.url(source, url),
        pixel,
        fit,
      );
      final config = createLocalImageConfiguration(context);
      CoverDecodedCache.pin(provider, config);
      try {
        await precacheImage(provider, context);
      } catch (_) {
        // 预解码失败由可见封面正常路径重试。
      }
    } finally {
      _inflight--;
    }
  }

  /// 从 [start] 起预热最多 [screens]*[perScreen] 张。
  static void warmRange(
    BuildContext context, {
    required List<({String source, String url})> covers,
    required int start,
    required Size logicalSize,
    BoxFit fit = BoxFit.cover,
    int? screens,
    bool allowWhileScrolling = false,
  }) {
    if (!allowWhileScrolling && ImageScrollPressure.active) return;
    final ahead = screens ??
        (ImageScrollPressure.active ? screensAheadScrolling : screensAheadIdle);
    final end = (start + ahead * perScreen).clamp(0, covers.length);
    for (var i = start; i < end; i++) {
      final cover = covers[i];
      unawaited(
        warm(
          context,
          source: cover.source,
          url: cover.url,
          logicalSize: logicalSize,
          fit: fit,
          allowWhileScrolling: allowWhileScrolling,
        ),
      );
    }
  }

  /// 根据滚动方向与 firstVisible，预热前方（或回滑时后方）封面。
  /// 滑动中节流；与 [ImageScrollPressure] 配合降并发。
  static void warmFromScroll(
    BuildContext context, {
    required List<({String source, String url})> covers,
    required int firstVisible,
    required int visibleCount,
    required bool forward,
    required Size logicalSize,
    BoxFit fit = BoxFit.cover,
    bool scrolling = true,
  }) {
    if (covers.isEmpty || !context.mounted) return;
    if (scrolling) {
      final now = DateTime.now().millisecondsSinceEpoch;
      if (now - _lastScrollWarmMs < _scrollWarmMinIntervalMs) return;
      _lastScrollWarmMs = now;
    }
    final screens = scrolling ? screensAheadScrolling : screensAheadIdle;
    final int start;
    if (forward) {
      start = (firstVisible + visibleCount).clamp(0, covers.length);
    } else {
      final window = screens * perScreen;
      start = (firstVisible - window).clamp(0, covers.length);
    }
    warmRange(
      context,
      covers: covers,
      start: start,
      logicalSize: logicalSize,
      fit: fit,
      screens: screens,
      allowWhileScrolling: scrolling,
    );
  }

  @visibleForTesting
  static void debugReset() {
    _inflight = 0;
    _lastScrollWarmMs = 0;
  }

  @visibleForTesting
  static int get debugInflight => _inflight;
}
