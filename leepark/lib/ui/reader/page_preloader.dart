import 'dart:async';

import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart';

/// Windowed preloader with a small concurrency budget.
///
/// The current page is requested first, then neighbors in the reading
/// direction. Leaving the window cancels queued work immediately and cancels
/// in-flight tokens so fast page turns never keep stale decodes alive.
class PagePreloader {
  PagePreloader(this.load, {this.maxConcurrent = 2});

  final Future<void> Function(int, CancelToken) load;
  final int maxConcurrent;

  final _requests = <int, _PreloadRequest>{};
  final _queue = <int>[];
  int _active = 0;
  int? _page;
  int _direction = 1;

  @visibleForTesting
  int get debugActive => _active;

  @visibleForTesting
  int get debugPending => _queue.length;

  @visibleForTesting
  int get debugTracked => _requests.length;

  void update({required int page, required int count, required int window}) {
    if (_page != null && page != _page) _direction = page > _page! ? 1 : -1;
    _page = page;
    final wanted = <int>[];
    if (count > 0) {
      final p = page.clamp(0, count - 1);
      wanted.add(p);
      final limit = window < 0 ? 0 : window;
      for (var offset = 1; offset <= limit; offset++) {
        final next = p + offset * _direction;
        if (next >= 0 && next < count) wanted.add(next);
      }
    }
    final wantedSet = wanted.toSet();
    for (final entry in _requests.entries.toList()) {
      if (wantedSet.contains(entry.key)) continue;
      _requests.remove(entry.key);
      entry.value.token.cancel();
      if (!entry.value.started) _queue.remove(entry.key);
    }
    _queue.removeWhere((index) => !wantedSet.contains(index));
    for (final index in wanted) {
      if (_requests.containsKey(index)) continue;
      _requests[index] = _PreloadRequest();
      _queue.add(index);
    }
    final order = <int, int>{
      for (var i = 0; i < wanted.length; i++) wanted[i]: i,
    };
    _queue.sort((a, b) => (order[a] ?? 1 << 30).compareTo(order[b] ?? 1 << 30));
    _pump();
  }

  void _pump() {
    while (_active < maxConcurrent && _queue.isNotEmpty) {
      final index = _queue.removeAt(0);
      final request = _requests[index];
      if (request == null || request.token.isCancelled) {
        if (identical(_requests[index], request)) _requests.remove(index);
        continue;
      }
      request.started = true;
      _active++;
      final token = request.token;
      unawaited(
        Future<void>.sync(() => load(index, token))
            .then<void>((_) {}, onError: (Object _, StackTrace __) {})
            .whenComplete(() {
              _active--;
              if (identical(_requests[index], request)) {
                _requests.remove(index);
              }
              _pump();
            }),
      );
    }
  }

  void clear() {
    for (final request in _requests.values) {
      request.token.cancel();
    }
    _requests.clear();
    _queue.clear();
    _page = null;
    _direction = 1;
  }
}

class _PreloadRequest {
  final token = CancelToken();
  bool started = false;
}
