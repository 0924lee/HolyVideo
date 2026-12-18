import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/foundation.dart';
import 'package:flutter/scheduler.dart';

import 'performance_diagnostics.dart';

/// 监听真实帧耗时，在持续掉帧时降低非玻璃动画（骨架流光等）的成本。
///
/// 根据用户决定，液态玻璃与实时模糊始终跟随宿主外观，不因自动降级而关闭；
/// 这里只控制可安全降级的骨架/装饰动画。通知延迟到帧与动画趋于稳定的边界，
/// 避免在卡顿序列中间触发一次大批量重建。
class PerformanceGovernor extends ChangeNotifier {
  PerformanceGovernor._();

  static final PerformanceGovernor instance = PerformanceGovernor._();

  bool _started = false;
  bool _reduced = false;
  DateTime? _reducedAt;
  int _healthyBatches = 0;
  int _samples = 0;
  Timer? _notifyTimer;
  DateTime? _pendingSince;

  /// 当前是否处于非玻璃动画降级状态（只影响骨架/装饰动画）。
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
  static const Duration _notifySettleDelay = Duration(milliseconds: 160);
  static const Duration _notifyMaxWait = Duration(seconds: 2);

  /// 在 `main` 完成 binding 初始化后调用一次。
  void start() {
    if (_started) return;
    _started = true;
    SchedulerBinding.instance.addTimingsCallback(_onTimings);
  }

  void _onTimings(List<FrameTiming> timings) {
    if (timings.isEmpty) return;
    if (PerformanceDiagnostics.enabled) {
      PerformanceDiagnostics.recordTimings(timings, _budget());
    }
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
        _scheduleNotify();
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
        _scheduleNotify();
      }
    } else {
      _healthyBatches = 0;
      _reducedAt = now;
    }
  }

  void _scheduleNotify() {
    _pendingSince ??= DateTime.now();
    _notifyTimer?.cancel();
    _notifyTimer = Timer(_notifySettleDelay, _flushNotify);
  }

  void _flushNotify() {
    _notifyTimer = null;
    final binding = SchedulerBinding.instance;
    final busy =
        binding.schedulerPhase == SchedulerPhase.persistentCallbacks ||
        binding.transientCallbackCount > 0;
    final since = _pendingSince;
    if (busy &&
        since != null &&
        DateTime.now().difference(since) < _notifyMaxWait) {
      _notifyTimer = Timer(const Duration(milliseconds: 90), _flushNotify);
      return;
    }
    _pendingSince = null;
    notifyListeners();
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
    _scheduleNotify();
  }

  @visibleForTesting
  void flushNotifyForTest() {
    _notifyTimer?.cancel();
    _notifyTimer = null;
    _pendingSince = null;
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
