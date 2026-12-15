import 'dart:async';

import 'package:flutter/foundation.dart';

import 'async_tasks.dart';

/// 前台交互优先的后台工作调度器。
///
/// 滚动/转场期间暂停后台自动更新、缓存裁剪和预取；交互结束后再串行补做，
/// 避免多个运行时启动、磁盘扫描和网络任务同时争抢 UI 线程。
class WorkScheduler extends ChangeNotifier {
  WorkScheduler._();
  static final WorkScheduler instance = WorkScheduler._();

  int _interactionDepth = 0;
  Timer? _idleTimer;
  Timer? _taskTimer;
  bool _runningTask = false;
  final _idleWaiters = <VoidCallback>[];
  final _tasks = <String, _BackgroundTask>{};
  final _queue = SerialExecutor();

  bool get interactive => _interactionDepth > 0;

  /// 是否允许做低优先级预取/后台工作（滚动或切页期间为 false）。
  bool get allowBackground => _interactionDepth == 0;

  void beginInteraction() {
    _interactionDepth++;
    _idleTimer?.cancel();
    _idleTimer = null;
  }

  void endInteraction() {
    if (_interactionDepth == 0) return;
    _interactionDepth--;
    if (_interactionDepth != 0) return;
    _idleTimer?.cancel();
    _idleTimer = Timer(const Duration(milliseconds: 180), _onIdle);
  }

  void resetInteractions() {
    _interactionDepth = 0;
    _onIdle();
  }

  void _onIdle() {
    if (_interactionDepth > 0) return;
    _idleTimer?.cancel();
    _idleTimer = null;
    notifyListeners();
    if (_idleWaiters.isNotEmpty) {
      final waiters = List<VoidCallback>.of(_idleWaiters);
      _idleWaiters.clear();
      for (final waiter in waiters) {
        waiter();
      }
    }
    _pumpBackground();
  }

  /// 等待当前滚动/转场停稳后执行；已空闲时直接执行。
  void whenIdle(VoidCallback action) {
    if (_interactionDepth == 0) {
      action();
      return;
    }
    _idleWaiters.add(action);
  }

  /// 注册可去重的后台任务（例如自动更新、备份、启动后补加载）。
  void scheduleBackground(
    String key,
    Future<void> Function() action, {
    Duration delay = Duration.zero,
  }) {
    _tasks[key] = _BackgroundTask(DateTime.now().add(delay), action);
    _pumpBackground();
  }

  void cancelBackground(String key) {
    _tasks.remove(key);
    _taskTimer?.cancel();
    _taskTimer = null;
  }

  void _pumpBackground() {
    if (_interactionDepth > 0 || _runningTask) return;
    _taskTimer?.cancel();
    _taskTimer = null;
    final now = DateTime.now();
    _BackgroundTask? ready;
    DateTime? nextDue;
    for (final task in _tasks.values) {
      if (!task.due.isAfter(now)) {
        if (ready == null || task.due.isBefore(ready.due)) {
          ready = task;
        }
      } else if (nextDue == null || task.due.isBefore(nextDue)) {
        nextDue = task.due;
      }
    }
    if (ready == null) {
      if (nextDue != null) {
        _taskTimer = Timer(nextDue.difference(now), _pumpBackground);
      }
      return;
    }
    final selected = ready;
    _tasks.removeWhere((_, task) => identical(task, selected));
    _runningTask = true;
    unawaited(
      _queue.run(selected.action).catchError((Object _) {}).whenComplete(() {
        _runningTask = false;
        _pumpBackground();
      }),
    );
  }

  void debugReset() {
    _interactionDepth = 0;
    _idleTimer?.cancel();
    _idleTimer = null;
    _taskTimer?.cancel();
    _taskTimer = null;
    _idleWaiters.clear();
    _tasks.clear();
    _runningTask = false;
  }
}

class _BackgroundTask {
  _BackgroundTask(this.due, this.action);
  final DateTime due;
  final Future<void> Function() action;
}
