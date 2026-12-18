import 'dart:async';
import 'dart:ui' show DartPerformanceMode;

import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/scheduler.dart';

import '../core/work_scheduler.dart';
import '../engine/cancellation.dart';

enum ImagePriority { visible, preload, background }

/// 列表滑动时压低非可见封面的调度；不改变 imageConcurrency 上限。
/// 同时也作为封面模糊降载信号，并在忙时请求 Dart latency 模式。
class ImageScrollPressure {
  /// 非滚动来源的引用计数（例如分类 Tab 切换、测试）。
  static int _manualDepth = 0;

  /// 正在滚动的 Scrollable 通知上下文。以通知上下文去重，根级与子级
  /// ImageScrollBinder 会收到同一条通知，不能重复计数；回调用于清理已经
  /// 销毁的滚动组件残留的计数。
  static final Map<Object, bool Function()> _scrollTokens = {};
  static final listenable = _PressureNotifier();
  static bool get active => _manualDepth > 0 || _scrollTokens.isNotEmpty;

  static PerformanceModeRequestHandle? _performanceHandle;

  /// 为 false 时不调用 SchedulerBinding（单元测试用），仍更新 [debugPerformanceMode]。
  @visibleForTesting
  static bool useSchedulerPerformanceMode = true;

  @visibleForTesting
  static void Function(DartPerformanceMode)? onPerformanceMode;

  @visibleForTesting
  static DartPerformanceMode? debugPerformanceMode;

  static void _setBusy(bool busy) {
    final mode = busy
        ? DartPerformanceMode.latency
        : DartPerformanceMode.balanced;
    debugPerformanceMode = mode;
    onPerformanceMode?.call(mode);
    if (!useSchedulerPerformanceMode) {
      _performanceHandle?.dispose();
      _performanceHandle = null;
      return;
    }
    if (busy) {
      _performanceHandle ??= SchedulerBinding.instance.requestPerformanceMode(
        DartPerformanceMode.latency,
      );
    } else {
      _performanceHandle?.dispose();
      _performanceHandle = null;
    }
  }

  static Timer? _watchdog;
  static DateTime? _lastActivity;
  static int _keepAliveTicks = 0;

  @visibleForTesting
  static int debugTimerCreations = 0;

  /// 单个 watchdog 定时器：keepAlive 只更新时间戳，到期时若仍有近期滚动则顺延。
  static void _armWatchdog() {
    _lastActivity = DateTime.now();
    if (_watchdog != null) return;
    debugTimerCreations++;
    _watchdog = Timer(const Duration(seconds: 6), _onWatchdog);
  }

  static void _onWatchdog() {
    _watchdog = null;
    if (!active) {
      _lastActivity = null;
      return;
    }
    final last = _lastActivity;
    final elapsed = last == null
        ? const Duration(seconds: 6)
        : DateTime.now().difference(last);
    if (elapsed < const Duration(seconds: 6)) {
      final remaining = const Duration(seconds: 6) - elapsed;
      debugTimerCreations++;
      _watchdog = Timer(remaining, _onWatchdog);
      return;
    }
    _lastActivity = null;
    reset();
  }

  static void _becomeBusy() {
    _setBusy(true);
    WorkScheduler.instance.beginInteraction();
    listenable.ping();
    _armWatchdog();
  }

  static void _becomeIdle({required bool immediate}) {
    _watchdog?.cancel();
    _watchdog = null;
    _lastActivity = null;
    _keepAliveTicks = 0;
    _setBusy(false);
    if (immediate) {
      WorkScheduler.instance.resetInteractions();
    } else {
      WorkScheduler.instance.endInteraction();
    }
    listenable.ping();
    CoverRevealGate.onScrollIdle();
  }

  static void _pruneDeadScrolls() {
    if (_scrollTokens.isEmpty) return;
    _scrollTokens.removeWhere((_, isAlive) {
      try {
        return !isAlive();
      } catch (_) {
        return true;
      }
    });
  }

  /// 滚动通知持续到达时续期；只在每 N 条通知或起止时清理已销毁的滚动组件。
  static void keepAlive() {
    final was = active;
    _keepAliveTicks++;
    if (_scrollTokens.isNotEmpty && _keepAliveTicks % 32 == 0) {
      _pruneDeadScrolls();
    }
    if (was && !active) {
      _becomeIdle(immediate: false);
    } else if (active) {
      _armWatchdog();
    }
  }

  /// 按滚动组件通知上下文登记一次滚动；重复通知只登记一次。
  static void beginScroll(Object token, bool Function() isAlive) {
    final was = active;
    _pruneDeadScrolls();
    _scrollTokens[token] = isAlive;
    if (!was && active) {
      _becomeBusy();
    } else if (active) {
      _armWatchdog();
    }
  }

  /// 与 [beginScroll] 配对；不同绑定器重复收到同一条结束通知时只释放一次。
  static void endScroll(Object token) {
    if (_scrollTokens.isEmpty) return;
    final was = active;
    _scrollTokens.remove(token);
    _pruneDeadScrolls();
    if (was && !active) {
      _becomeIdle(immediate: false);
    } else if (active) {
      _armWatchdog();
    }
  }

  /// 手动进入忙碌（没有滚动通知对象时使用）。
  static void enter() {
    final was = active;
    _manualDepth++;
    if (!was) {
      _becomeBusy();
    } else {
      _armWatchdog();
    }
  }

  /// 与 [enter] 配对。
  static void leave() {
    if (_manualDepth <= 0) return;
    final was = active;
    _manualDepth--;
    if (was && !active) {
      _becomeIdle(immediate: false);
    } else if (active) {
      _armWatchdog();
    }
  }

  /// 强制复位：路由切换/兜底清理在滚动中销毁而收不到结束通知的滚动。
  /// [immediate] 为 false 时仍保留短暂的交互冷却，避免转场期间立刻拉起后台任务。
  static void reset({bool immediate = true}) {
    _watchdog?.cancel();
    _watchdog = null;
    final was = active;
    _manualDepth = 0;
    _scrollTokens.clear();
    if (was) _becomeIdle(immediate: immediate);
  }

  @visibleForTesting
  static void debugReset() {
    _watchdog?.cancel();
    _watchdog = null;
    _lastActivity = null;
    _keepAliveTicks = 0;
    debugTimerCreations = 0;
    _manualDepth = 0;
    _scrollTokens.clear();
    CoverRevealGate.debugReset();
    useSchedulerPerformanceMode = true;
    onPerformanceMode = null;
    _setBusy(false);
    WorkScheduler.instance.debugReset();
    listenable.ping();
  }
}

class _PressureNotifier extends ChangeNotifier {
  void ping() => notifyListeners();
}

/// 停稳后按帧放行封面解码，避免一帧内整页同时 decode / 上传。
/// 滑动中仅允许「磁盘命中」类 waiter 走 perFrame 配额，网络/解密仍等停手。
class CoverRevealGate {
  static const int perFrame = 8;
  static int _claimed = 0;
  static bool _frameArmed = false;
  static final List<VoidCallback> _waiters = <VoidCallback>[];
  static final List<VoidCallback> _scrollDiskWaiters = <VoidCallback>[];

  @visibleForTesting
  static int get debugClaimedThisFrame => _claimed;

  @visibleForTesting
  static int get debugWaiting => _waiters.length + _scrollDiskWaiters.length;

  @visibleForTesting
  static void debugReset() {
    _claimed = 0;
    _frameArmed = false;
    _waiters.clear();
    _scrollDiskWaiters.clear();
  }

  static bool tryClaim({bool allowWhileScrolling = false}) {
    if (ImageScrollPressure.active && !allowWhileScrolling) return false;
    if (_claimed >= perFrame) {
      _armNextFrame(allowWhileScrolling: allowWhileScrolling);
      return false;
    }
    _claimed++;
    if (_claimed >= perFrame) {
      _armNextFrame(allowWhileScrolling: allowWhileScrolling);
    }
    return true;
  }

  static void schedule(
    VoidCallback waiter, {
    bool allowWhileScrolling = false,
  }) {
    if (allowWhileScrolling) {
      _scrollDiskWaiters.add(waiter);
    } else {
      _waiters.add(waiter);
    }
    if (!ImageScrollPressure.active || allowWhileScrolling) {
      _armNextFrame(allowWhileScrolling: allowWhileScrolling);
    }
  }

  static void onScrollIdle() {
    if (_waiters.isEmpty && _scrollDiskWaiters.isEmpty) return;
    _armNextFrame();
  }

  static void _armNextFrame({bool allowWhileScrolling = false}) {
    if (_frameArmed) return;
    _frameArmed = true;
    SchedulerBinding.instance.addPostFrameCallback((_) {
      _frameArmed = false;
      _claimed = 0;
      if (ImageScrollPressure.active) {
        if (_scrollDiskWaiters.isEmpty) return;
        final batch = List<VoidCallback>.of(_scrollDiskWaiters);
        _scrollDiskWaiters.clear();
        for (final waiter in batch) {
          waiter();
        }
        return;
      }
      final batch = <VoidCallback>[..._scrollDiskWaiters, ..._waiters];
      _scrollDiskWaiters.clear();
      _waiters.clear();
      if (batch.isEmpty) return;
      for (final waiter in batch) {
        waiter();
      }
    });
    SchedulerBinding.instance.ensureVisualUpdate();
  }
}

/// 调用者各自取消；只有最后一个使用者离开才终止共享操作。
class ImageTasks<T> {
  final _tasks = <String, _SharedTask<T>>{};

  Future<T> run(
    String key,
    Future<T> Function(CancelToken, ImagePriority Function()) action, {
    required ImagePriority priority,
    CancelToken? cancelToken,
    void Function()? onPromoted,
  }) async {
    if (cancelToken?.cancelError case final error?) throw error;
    final task = _tasks.putIfAbsent(key, () {
      final task = _SharedTask<T>(priority);
      task.result = Future.sync(() => action(task.token, () => task.priority));
      task.result.then<void>(
        (_) => _remove(key, task),
        onError: (Object _, StackTrace _) => _remove(key, task),
      );
      return task;
    });
    task.users++;
    if (priority.index < task.priority.index) {
      task.priority = priority;
      onPromoted?.call();
    }
    try {
      return await awaitCancelled(task.result, cancelToken);
    } finally {
      if (--task.users == 0) {
        _remove(key, task);
        task.token.cancel();
      }
    }
  }

  void _remove(String key, _SharedTask<T> task) {
    if (identical(_tasks[key], task)) _tasks.remove(key);
  }
}

class _SharedTask<T> {
  _SharedTask(this.priority);
  ImagePriority priority;
  final token = CancelToken();
  late Future<T> result;
  int users = 0;
}

/// 同时取得全局、主机和浏览器额度，等待期间不占用任何一种额度。
class ImageScheduler {
  ImageScheduler({required this.hostLimit, this.maximum = 16});
  final int Function() hostLimit;
  final int maximum;
  final _waiting = <_WaitingImage>[];
  final _hosts = <String, int>{};
  final _sessions = <String, int>{};
  int _running = 0, _browser = 0, _preferred = 0;

  Future<void Function()> acquire(
    String host, {
    required ImagePriority Function() priority,
    required CancelToken token,
    String? browserSession,
  }) async {
    if (token.cancelError case final error?) throw error;
    final entry = _WaitingImage(host, priority, browserSession);
    _waiting.add(entry);
    refresh();
    try {
      await awaitCancelled(entry.ready.future, token);
      if (token.cancelError case final error?) throw error;
    } catch (_) {
      if (!_waiting.remove(entry)) _release(entry);
      rethrow;
    }
    var released = false;
    return () {
      if (released) return;
      released = true;
      _release(entry);
    };
  }

  /// 滚动中仍允许少量可见优先级下载，避免快滑新区域只能干等占位。
  static const int scrollVisibleLimit = 3;

  void refresh() {
    while (_running < maximum) {
      final scrolling = ImageScrollPressure.active;
      final eligible = _waiting
          .where(
            (e) =>
                (_hosts[e.host] ?? 0) < hostLimit() &&
                (e.session == null ||
                    (_browser < 4 && (_sessions[e.session] ?? 0) < 2)) &&
                (!scrolling ||
                    (_running < scrollVisibleLimit &&
                        e.priority() == ImagePriority.visible)),
          )
          .toList();
      if (eligible.isEmpty) return;
      // 每八个优先任务让出一次给最早的可运行任务，避免后台长期饥饿。
      var next = eligible.first;
      if (_preferred < 8) {
        for (final entry in eligible) {
          if (entry.priority().index < next.priority().index) next = entry;
        }
        _preferred++;
      } else {
        _preferred = 0;
      }
      _waiting.remove(next);
      _running++;
      _hosts.update(next.host, (n) => n + 1, ifAbsent: () => 1);
      if (next.session case final session?) {
        _browser++;
        _sessions.update(session, (n) => n + 1, ifAbsent: () => 1);
      }
      next.ready.complete();
    }
  }

  void _release(_WaitingImage entry) {
    _running--;
    if (_hosts.update(entry.host, (n) => n - 1) == 0) _hosts.remove(entry.host);
    if (entry.session case final session?) {
      _browser--;
      if (_sessions.update(session, (n) => n - 1) == 0) {
        _sessions.remove(session);
      }
    }
    refresh();
  }
}

class _WaitingImage {
  _WaitingImage(this.host, this.priority, this.session);
  final String host;
  final ImagePriority Function() priority;
  final String? session;
  final ready = Completer<void>();
}
