import 'dart:ui';

import 'package:flutter/foundation.dart';

/// 聚合性能诊断计数器：默认关闭，只在 debug/测试中按需开启。
/// 只在内存中累计，不逐帧写盘或打印，也不记录任何内容字段。
class PerformanceDiagnostics {
  PerformanceDiagnostics._();

  static bool enabled = kDebugMode;

  static int frames = 0;
  static int missedFrames = 0;
  static int slowBuildFrames = 0;
  static int slowRasterFrames = 0;
  static Duration maxBuild = Duration.zero;
  static Duration maxRaster = Duration.zero;
  static int imageDecodes = 0;
  static int glassShaderSwitches = 0;

  static void recordFrameDurations({
    required Duration build,
    required Duration raster,
    required int budgetMicros,
  }) {
    if (!enabled) return;
    frames++;
    if (build + raster > Duration(microseconds: budgetMicros)) missedFrames++;
    if (build.inMicroseconds > budgetMicros) slowBuildFrames++;
    if (raster.inMicroseconds > budgetMicros * .78) slowRasterFrames++;
    if (build > maxBuild) maxBuild = build;
    if (raster > maxRaster) maxRaster = raster;
  }

  static void recordTimings(List<FrameTiming> timings, int budgetMicros) {
    if (!enabled) return;
    for (final t in timings) {
      recordFrameDurations(
        build: t.buildDuration,
        raster: t.rasterDuration,
        budgetMicros: budgetMicros,
      );
    }
  }

  static void countImageDecode() {
    if (enabled) imageDecodes++;
  }

  static void countGlassShaderSwitch() {
    if (enabled) glassShaderSwitches++;
  }

  static Map<String, Object> snapshot() => {
    'enabled': enabled,
    'frames': frames,
    'missedFrames': missedFrames,
    'slowBuildFrames': slowBuildFrames,
    'slowRasterFrames': slowRasterFrames,
    'maxBuildUs': maxBuild.inMicroseconds,
    'maxRasterUs': maxRaster.inMicroseconds,
    'imageDecodes': imageDecodes,
    'glassShaderSwitches': glassShaderSwitches,
  };

  @visibleForTesting
  static void reset() {
    frames = 0;
    missedFrames = 0;
    slowBuildFrames = 0;
    slowRasterFrames = 0;
    maxBuild = Duration.zero;
    maxRaster = Duration.zero;
    imageDecodes = 0;
    glassShaderSwitches = 0;
  }
}
