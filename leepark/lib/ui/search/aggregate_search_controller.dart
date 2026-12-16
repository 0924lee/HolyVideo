import 'dart:async';
import 'dart:collection';

import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart';

import '../../core/models.dart';

typedef AggregateLoader = Future<WorkPage> Function(
  String source,
  CancelToken token,
);

class _ResultSignal extends ChangeNotifier {
  void notify() => notifyListeners();
}

class AggregateResult {
  WorkPage? page;
  Object? error;
  bool loading = true;
}

/// 提交即调度全部站点，与列表构建无关。每轮持有自己的取消和并发状态。
///
/// 多个源几乎同时返回时合并到同一帧附近统一通知，避免几十个站点逐条完成
/// 触发整页反复重建。
class AggregateSearchController extends ChangeNotifier {
  final results = <String, AggregateResult>{};
  final Map<String, _ResultSignal> _signals = {};
  _SearchRun? _run;
  bool _disposed = false;
  Timer? _notifyTimer;

  /// 单个来源的结果更新只通知对应结果行，不重建整个搜索页。
  Listenable resultOf(String source) =>
      _signals.putIfAbsent(source, _ResultSignal.new);

  void _notifySource(String source) => _signals[source]?.notify();

  void _notifyAllSources() {
    for (final signal in _signals.values) {
      signal.notify();
    }
  }

  void start(
    Iterable<String> sources,
    AggregateLoader loader, {
    int Function(String source)? priorityOf,
  }) {
    if (_disposed) return;
    reset();
    final run = _SearchRun(loader, sources.toSet(), priorityOf: priorityOf);
    _run = run;
    for (final source in run.queue) {
      results[source] = AggregateResult();
    }
    _notifyAllSources();
    notifyListeners();
    _pump(run);
  }

  void reset() {
    _notifyTimer?.cancel();
    _notifyTimer = null;
    _run?.token.cancel();
    _run = null;
    results.clear();
  }

  void _scheduleNotify() {
    if (_disposed || _notifyTimer != null) return;
    _notifyTimer = Timer(const Duration(milliseconds: 32), () {
      _notifyTimer = null;
      if (!_disposed) notifyListeners();
    });
  }

  void retry(String source) {
    final run = _run;
    if (_disposed || run == null || results[source]?.loading != false) return;
    final result = results.putIfAbsent(source, AggregateResult.new)
      ..page = null
      ..error = null
      ..loading = true;
    if (results[source] != result) results[source] = result;
    run.queue.add(source);
    _notifySource(source);
    notifyListeners();
    _pump(run);
  }

  bool _current(_SearchRun run) => !_disposed && identical(run, _run);
  void _pump(_SearchRun run) {
    while (_current(run) && run.active < 4 && run.queue.isNotEmpty) {
      final source = run.queue.removeFirst();
      run.active++;
      unawaited(_load(run, source));
    }
  }

  Future<void> _load(_SearchRun run, String source) async {
    try {
      final page = await run.loader(source, run.token);
      if (_current(run)) results[source]!.page = page;
    } catch (e) {
      if (_current(run)) results[source]!.error = e;
    } finally {
      run.active--;
      if (_current(run)) {
        results[source]!.loading = false;
        _notifySource(source);
        _scheduleNotify();
        _pump(run);
      }
    }
  }

  @override
  void dispose() {
    _disposed = true;
    reset();
    super.dispose();
  }
}

class _SearchRun {
  _SearchRun(
    this.loader,
    Iterable<String> sources, {
    int Function(String source)? priorityOf,
  }) : queue = Queue.of(_ordered(sources, priorityOf));

  static List<String> _ordered(
    Iterable<String> sources,
    int Function(String source)? priorityOf,
  ) {
    final list = sources.toList();
    if (priorityOf == null || list.length < 2) return list;
    final index = {for (var i = 0; i < list.length; i++) list[i]: i};
    list.sort((a, b) {
      final diff = priorityOf(a).compareTo(priorityOf(b));
      if (diff != 0) return diff;
      return index[a]!.compareTo(index[b]!);
    });
    return list;
  }

  final AggregateLoader loader;
  final Queue<String> queue;
  final token = CancelToken();
  int active = 0;
}
