import 'dart:math' as math;

import 'package:flutter/foundation.dart';
import 'package:flutter/scheduler.dart';

/// 监听真实帧耗时，在持续掉帧时自动降低重效果（液态玻璃、模糊、骨架流光等）的成本。
///
/// 只做单向保守降级：正常帧不会主动打开任何昂贵效果；降级后至少保持一段冷却时间，
/// 连续健康帧达到阈值后才恢复。设置页里的用户选择（如液态玻璃）仍由用户控制。
class PerformanceGovernor extends ChangeNotifier {
  PerformanceGovernor._();

  static final PerformanceGovernor instance = PerformanceGovernor._();

  bool _started = false;
  bool _reduced = false;
  DateTime? _reducedAt;
  int _healthyBatches = 0;
  int _samples = 0;

  /// 当前是否处于重效果降级状态。
  bool get reducedEffects => _reduced;

  /// 最近一次根据帧耗时估算的刷新率预算（Hz）。
  int get refreshRate => _refreshRate;
  int _refreshRate = 60;

  /// 自动降级的阈值：一批帧里耗时超出预算的比例。
  static const double _enterMissedRatio = 0.08;
  static const double _exitMissedRatio = 0.015;
  static const double _enterRasterRatio = 0.78;
  static const int _minBatchFrames = 12;
  static const int _recoverBatches = 4;
  static const Duration _minReducedHold = Duration(seconds: 8);

  /// 在 `main` 完成 binding 初始化后调用一次。
  void start() {
    if (_started) return;
    _started = true;
    SchedulerBinding.instance.addTimingsCallback(_onTimings);
  }

  void _onTimings(List<FrameTiming> timings) {
    if (timings.isEmpty) return;
    final frames = <FrameSample>[];
    for (final t in timings) {
      frames.add(
        FrameSample(
          build: t.buildDuration,
          raster: t.rasterDuration,
          total: t.totalSpan,
        ),
      );
    }
    recordFrames(frames);
  }

  /// 记录一批帧样本并决定是否切换降级状态。测试可直接调用。
  @visibleForTesting
  void recordFrames(List<FrameSample> frames) {
    if (frames.isEmpty) return;
    _samples += frames.length;
    if (_samples < _minBatchFrames) return;
    _samples = 0;

    var missed = 0;
    var rasterOver = 0;
    for (final frame in frames) {
      final budget = _budget();
      final build = frame.build.inMicroseconds;
      final raster = frame.raster.inMicroseconds;
      if (build + raster > budget) missed++;
      if (raster > budget * _enterRasterRatio) rasterOver++;
    }
    final missedRatio = missed / frames.length;
    final rasterRatio = rasterOver / frames.length;
    final now = DateTime.now();

    if (!_reduced) {
      if (missedRatio >= _enterMissedRatio || rasterRatio >= 0.25) {
        _reduced = true;
        _reducedAt = now;
        _healthyBatches = 0;
        notifyListeners();
      }
      return;
    }

    // 刚降级时给渲染管线一点时间适应，避免在动画峰值里抖动恢复。
    if (_reducedAt != null && now.difference(_reducedAt!) < _minReducedHold) {
      return;
    }
    if (missedRatio <= _exitMissedRatio && rasterRatio <= 0.05) {
      _healthyBatches++;
      if (_healthyBatches >= _recoverBatches) {
        _reduced = false;
        _reducedAt = null;
        _healthyBatches = 0;
        notifyListeners();
      }
    } else {
      _healthyBatches = 0;
      _reducedAt = now;
    }
  }

  int _budget() {
    // 低端/省电设备可能没有刷新率信息；按估算的显示刷新率计算单帧预算。
    final rate = _refreshRate.clamp(60, 144);
    return 1000000 ~/ rate;
  }

  /// 让外部（例如首帧后的显示信息）更新刷新率估算。
  void updateRefreshRate(double hz) {
    if (!hz.isFinite || hz < 30) return;
    final rounded = hz.round().clamp(30, 240);
    // 常见档位归一到 60 / 90 / 120 / 144，避免 59.94 抖动。
    final normalized = rounded >= 130
        ? 144
        : rounded >= 100
        ? 120
        : rounded >= 75
        ? 90
        : 60;
    _refreshRate = math.max(30, normalized);
  }

  @visibleForTesting
  void setReducedForTest(bool value) {
    if (_reduced == value) return;
    _reduced = value;
    _reducedAt = value ? DateTime.now() : null;
    _healthyBatches = 0;
    notifyListeners();
  }

  @override
  void notifyListeners() {
    super.notifyListeners();
  }
}

/// 单帧耗时样本（微秒由 [Duration] 承载）。
@immutable
class FrameSample {
  const FrameSample({
    required this.build,
    required this.raster,
    Duration? total,
  }) : _total = total;

  final Duration build;
  final Duration raster;
  final Duration? _total;

  Duration get total => _total ?? build + raster;
}
