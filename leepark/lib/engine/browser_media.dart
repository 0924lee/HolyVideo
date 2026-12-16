import 'dart:async';
import 'dart:collection';
import 'dart:convert';

import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/widgets.dart' show Size;
import 'package:flutter_inappwebview/flutter_inappwebview.dart';

import '../core/app_log.dart';
import '../core/async_tasks.dart';
import '../core/models.dart';
import 'browser_interaction.dart';
import 'challenge.dart';
import 'cookie_store.dart';
import 'http_service.dart';
import 'media_transport.dart';
import 'request_lifecycle.dart';

/// One logical media session (playback/download). The hidden WebView page is
/// leased from a small per-source origin pool and returned idle on close, so
/// MissAV playlist resolution and playback reuse the same cleared browser page
/// instead of creating two WebViews (and re-running robots/challenge startup).
class BrowserMedia implements MediaTransport, MediaSessionAuthority {
  BrowserMedia(
    this.policy, {
    Map<String, String> headers = const {},
    this.concurrentRequests = false,
  }) : headers = policy.requestHeaders(headers);
  @override
  final MediaPolicy policy;
  final Map<String, String> headers;
  final bool concurrentRequests;
  bool get isClosed => _closed.isCompleted;
  final _active = <Future<void>>{};
  final _closed = Completer<void>();
  final _closingEvents = StreamController<void>.broadcast(sync: true);
  _MediaPage? _page;
  Future<_MediaPage>? _pageFuture;
  final _queue = SerialExecutor();
  Future<void>? _closing;
  int _nextId = 0;

  static bool get _guardedRedirects => false;

  /// Settings/proxy/account changes must release hidden pages so a new
  /// session never reuses a browser context opened under old routing.
  static Future<void> clearPool() => _MediaPagePool.instance.clear();

  @override
  void validate(Uri url) => policy.validate(url);

  @override
  void authorize(Uri url) => policy.authorize(url);

  Future<T> _untilClosed<T>(Future<T> work, CancelToken? token) async {
    final result = Completer<T>();
    void fail(Object error) {
      if (!result.isCompleted) result.completeError(error);
    }

    final closing = _closingEvents.stream.listen(
      (_) => fail(SourceError('CANCELLED', '媒体会话已关闭')),
    );
    final cancellation = token?.whenCancel.asStream().listen(fail);
    unawaited(
      work.then(
        (value) {
          if (!result.isCompleted) result.complete(value);
        },
        onError: (Object error, StackTrace stack) {
          if (!result.isCompleted) result.completeError(error, stack);
        },
      ),
    );
    if (_closed.isCompleted) fail(SourceError('CANCELLED', '媒体会话已关闭'));
    if (token?.cancelError case final error?) fail(error);
    try {
      return await result.future;
    } finally {
      await closing.cancel();
      await cancellation?.cancel();
    }
  }

  void _check(CancelToken? token) {
    if (token?.cancelError case final error?) throw error;
    if (_closed.isCompleted) throw SourceError('CANCELLED', '媒体会话已关闭');
  }

  Future<_MediaPage> _acquirePage() async {
    final page = await _MediaPagePool.instance.acquire(policy);
    if (_closed.isCompleted) {
      await _MediaPagePool.instance.discard(page);
      throw SourceError('CANCELLED', '媒体会话已关闭');
    }
    _page = page;
    return page;
  }

  Future<_MediaPage> _ensurePage(CancelToken? token) async {
    _check(token);
    final existing = _page;
    if (existing != null) {
      if (existing.isDisposed) {
        throw SourceError('NETWORK', '浏览器请求失败');
      }
      return existing;
    }
    var future = _pageFuture;
    if (future == null) {
      future = _pageFuture = _acquirePage();
      future.whenComplete(() {
        if (identical(_pageFuture, future)) _pageFuture = null;
      }).ignore();
    }
    return await _untilClosed(future, token);
  }

  @override
  Future<MediaResponse> fetch(
    Uri url, {
    required int maxBytes,
    CancelToken? cancelToken,
  }) {
    validate(url);
    if (maxBytes < 1 || maxBytes > 32 * 1024 * 1024) {
      throw ArgumentError.value(maxBytes, 'maxBytes');
    }
    _check(cancelToken);
    Future<MediaResponse> action() async {
      _check(cancelToken);
      final page = await _ensurePage(cancelToken);
      _check(cancelToken);
      final controller = await _untilClosed(page.controller, cancelToken);
      _check(cancelToken);
      final id = '${++_nextId}';
      var finished = false;
      final cancellation = cancelToken?.whenCancel.asStream().listen((
        error,
      ) async {
        if (!finished && !_closed.isCompleted) {
          try {
            await controller.evaluateJavascript(
              source:
                  '''const jobs = globalThis.__parkMedia ||= new Map();
const id = ${jsonEncode(id)};
if (jobs.has(id)) jobs.get(id)?.abort(); else jobs.set(id, null);''',
            );
          } catch (_) {}
        }
      });
      try {
        final result = await _untilClosed(
          controller
              .callAsyncJavaScript(
                functionBody: '''
            const jobs = globalThis.__parkMedia ||= new Map();
            if (jobs.has(id)) { jobs.delete(id); return {error: 'cancelled'}; }
            const controller = new AbortController();
            jobs.set(id, controller);
            const timer = setTimeout(() => controller.abort(), 40000);
            try {
              const response = await fetch(url, {credentials: credentialsMode, mode: 'cors', redirect: redirectMode, referrerPolicy: 'strict-origin-when-cross-origin', headers, signal: controller.signal});
              if (response.status !== 200) return {status: response.status};
              const size = Number(response.headers.get('content-length'));
              if (size > limit) throw new Error('媒体资源过大');
              if (!response.body) throw new Error('媒体响应为空');
              const reader = response.body.getReader();
              const chunks = [];
              let length = 0;
              while (true) {
                const {done, value} = await reader.read();
                if (done) break;
                length += value.length;
                if (length > limit) { await reader.cancel(); throw new Error('媒体资源过大'); }
                chunks.push(value);
              }
              let binary = '';
              for (const chunk of chunks) {
                for (let i = 0; i < chunk.length; i += 8192) binary += String.fromCharCode(...chunk.subarray(i, i + 8192));
              }
              return {status: 200, body: btoa(binary), url: response.url};
            } catch (error) { return {error: true, reason: error?.name === 'TypeError' || error?.name === 'AbortError' ? 'CONNECTION' : null}; }
            finally { clearTimeout(timer); controller.abort(); jobs.delete(id); }
          ''',
                arguments: {
                  'id': id,
                  'url': url.toString(),
                  'limit': maxBytes,
                  'redirectMode': _guardedRedirects ? 'follow' : 'error',
                  'credentialsMode': policy.sameOriginCredentials
                      ? 'same-origin'
                      : 'omit',
                  'headers': Map.of(headers)
                    ..removeWhere(
                      (name, _) => const {
                        'referer',
                        'origin',
                      }.contains(name.toLowerCase()),
                    ),
                },
              )
              .timeout(const Duration(seconds: 45)),
          cancelToken,
        );
        _check(cancelToken);
        if (result?.error != null) throw SourceError('NETWORK', result!.error!);
        final value = result?.value;
        if (value is! Map ||
            value['status'] != 200 ||
            value['body'] is! String) {
          throw SourceError(
            'NETWORK',
            '媒体请求失败：{error}',
            status: value is Map && value['status'] is int
                ? value['status'] as int
                : null,
            diagnostics: {
              if (value is Map && value['reason'] == 'CONNECTION')
                'reason': 'CONNECTION',
            },
            params: {
              'error':
                  '${value is Map ? value['error'] ?? value['status'] : 'empty'}',
            },
          );
        }
        final finalUrl = Uri.tryParse('${value['url']}');
        if (finalUrl == null) throw SourceError('NETWORK', '媒体响应地址缺失');
        validate(finalUrl);
        final encoded = value['body'] as String;
        if (encoded.length > ((maxBytes + 2) ~/ 3) * 4) {
          throw SourceError('NETWORK', '媒体资源过大');
        }
        final bytes = base64Decode(encoded);
        if (bytes.isEmpty || bytes.length > maxBytes) {
          throw SourceError('NETWORK', '媒体资源为空或过大');
        }
        return MediaResponse(bytes, finalUrl);
      } finally {
        finished = true;
        await cancellation?.cancel();
      }
    }

    final operation = concurrentRequests
        ? Future.sync(action)
        : _queue.run(action);
    final settled = operation.then<void>(
      (_) {},
      onError: (Object _, StackTrace _) {},
    );
    _active.add(settled);
    settled.then((_) => _active.remove(settled));
    return _untilClosed(operation, cancelToken);
  }

  @override
  Future<void> close() => _closing ??= () async {
    if (!_closed.isCompleted) {
      _closed.complete();
      _closingEvents.add(null);
    }
    final page = _page;
    _page = null;
    var returnedToPool = false;
    if (page != null) {
      if (!page.isReady || page.isDisposed) {
        await _MediaPagePool.instance.discard(page);
      } else {
        await page.abortJobs();
      }
    }
    try {
      await _queue.settled;
      await Future.wait(_active.toList());
      policy.revokeSession();
      if (page != null && page.isReady && !page.isDisposed) {
        _MediaPagePool.instance.release(page);
        returnedToPool = true;
      }
    } finally {
      if (page != null && !returnedToPool) {
        await _MediaPagePool.instance.discard(page);
      }
      await _closingEvents.close();
    }
  }();
}

class _IdleEntry {
  _IdleEntry(this.page, this.timer);
  final _MediaPage page;
  Timer? timer;
}

/// Hidden WebView pages are expensive to create and contain only same-origin
/// session state, so completed logical sessions return the page here. Pages
/// are keyed by source + origin + document domain scope and expire when idle.
class _MediaPagePool {
  _MediaPagePool._() {
    CookieStore.instance.registerBrowserSession((source) async {
      await invalidate(source);
    });
  }
  static final instance = _MediaPagePool._();
  static const _idleLimit = 3;
  static const _idleTimeout = Duration(minutes: 3);
  final _idle = <String, _IdleEntry>{};
  final _active = <String, Set<_MediaPage>>{};

  String _key(MediaPolicy policy) => [
    policy.site,
    policy.origin,
    policy.documentDomains.join(','),
    policy.sameOriginCredentials ? '1' : '0',
  ].join('|');

  Future<_MediaPage> acquire(MediaPolicy policy) async {
    final key = _key(policy);
    final idle = _idle.remove(key);
    if (idle != null) {
      idle.timer?.cancel();
      if (!idle.page.isDisposed) {
        (_active[key] ??= {}).add(idle.page);
        return idle.page;
      }
      await idle.page.dispose();
    }
    final page = _MediaPage(
      site: policy.site,
      origin: policy.origin,
      documentDomains: policy.documentDomains,
      poolKey: key,
    );
    (_active[key] ??= {}).add(page);
    return page;
  }

  void release(_MediaPage page) {
    final key = page.poolKey;
    final active = _active[key];
    active?.remove(page);
    if (active != null && active.isEmpty) _active.remove(key);
    if (page.isDisposed) return;
    final existing = _idle.remove(key);
    if (existing != null && !identical(existing.page, page)) {
      existing.timer?.cancel();
      unawaited(existing.page.dispose());
    }
    while (_idle.length >= _idleLimit) {
      final oldestKey = _idle.keys.first;
      final oldest = _idle.remove(oldestKey)!;
      oldest.timer?.cancel();
      unawaited(oldest.page.dispose());
    }
    final entry = _IdleEntry(page, null);
    entry.timer = Timer(_idleTimeout, () {
      if (!identical(_idle[key], entry)) return;
      _idle.remove(key);
      unawaited(page.dispose());
    });
    _idle[key] = entry;
  }

  Future<void> discard(_MediaPage page) async {
    final key = page.poolKey;
    final active = _active[key];
    active?.remove(page);
    if (active != null && active.isEmpty) _active.remove(key);
    final idle = _idle[key];
    if (idle != null && identical(idle.page, page)) {
      _idle.remove(key);
      idle.timer?.cancel();
    }
    await page.dispose();
  }

  /// Cookie clear / login changes must drop both idle and active pages.
  Future<void> invalidate(String source) async {
    final idle = _idle.entries
        .where((entry) => entry.value.page.site == source)
        .toList();
    final closing = <Future<void>>[];
    for (final entry in idle) {
      _idle.remove(entry.key);
      entry.value.timer?.cancel();
      closing.add(entry.value.page.dispose());
    }
    final active = _active.entries
        .where((entry) => entry.value.any((page) => page.site == source))
        .toList();
    for (final entry in active) {
      final pages = entry.value.toList();
      _active.remove(entry.key);
      for (final page in pages) {
        closing.add(page.dispose());
      }
    }
    await Future.wait(closing);
  }

  Future<void> clear() async {
    final pages = <_MediaPage>[
      for (final entry in _idle.values) entry.page,
      for (final set in _active.values) ...set,
    ];
    for (final entry in _idle.values) {
      entry.timer?.cancel();
    }
    _idle.clear();
    _active.clear();
    await Future.wait([for (final page in pages.toSet()) page.dispose()]);
  }
}

class _MediaPage {
  _MediaPage({
    required this.site,
    required this.origin,
    required this.documentDomains,
    required this.poolKey,
  });

  final String site;
  final String origin;
  final List<String> documentDomains;
  final String poolKey;

  HeadlessInAppWebView? _view;
  InAppWebViewController? _controller;
  Future<InAppWebViewController>? _controllerReady;
  Completer<void>? _startupReady;
  Future<void>? _starting;
  Timer? _startupPoll;
  Future<void>? _viewDisposal;
  bool _viewRunning = false;
  bool _disposed = false;
  bool _ready = false;
  bool _failed = false;

  bool get isDisposed => _disposed || _failed;
  bool get isReady => _ready && !isDisposed;

  Future<InAppWebViewController> get controller {
    if (isDisposed) {
      return Future.error(SourceError('CANCELLED', '媒体会话已关闭'));
    }
    return _controllerReady ??= _start();
  }

  bool _allowsDocument(Uri? uri) {
    final base = Uri.parse(origin);
    return uri != null &&
        uri.scheme == base.scheme &&
        uri.port == base.port &&
        uri.userInfo.isEmpty &&
        documentDomains.any(
          (domain) =>
              uri.host.toLowerCase() == domain.toLowerCase() ||
              uri.host.toLowerCase().endsWith('.${domain.toLowerCase()}'),
        );
  }

  Future<InAppWebViewController> _start() async {
    final ready = _startupReady = Completer<void>();
    var challenged = false;
    var generation = 0;
    var inspecting = false;
    Uri? document = Uri.parse('$origin/robots.txt');
    var documentStatus = 200;
    var sawChallenge = false;
    var clickedGeneration = -1;
    DateTime? challengeSince;
    DateTime? lastChallengeScan;
    String? lastState;
    void finish([Object? error]) {
      if (!ready.isCompleted) {
        _startupPoll?.cancel();
        _startupPoll = null;
        if (error == null) {
          ready.complete();
        } else {
          ready.completeError(error);
        }
      }
    }

    Future<void> inspect(InAppWebViewController controller) async {
      if (inspecting ||
          ready.isCompleted ||
          isDisposed ||
          RequestLifecycle.instance.background) {
        return;
      }
      inspecting = true;
      final inspectedGeneration = generation;
      bool current() =>
          !isDisposed &&
          !ready.isCompleted &&
          inspectedGeneration == generation &&
          _controller != null;
      try {
        // 同一快照读取实际文档地址和状态，用导航代次丢弃旧结果。
        final raw = await controller
            .evaluateJavascript(
              source:
                  '''JSON.stringify({url: location.href, title: document.title,
ready: document.readyState === 'complete',
html: document.documentElement ? document.documentElement.outerHTML.slice(0, 4194304) : ''})''',
            )
            .timeout(const Duration(seconds: 5));
        if (!current()) return;
        final state = raw is String ? jsonDecode(raw) : raw;
        if (state is! Map || state['ready'] != true) {
          return;
        }
        if (!_allowsDocument(Uri.tryParse('${state['url']}'))) {
          finish(SourceError('CONFIG', '媒体浏览器离开了站点声明的地址'));
          return;
        }
        document = Uri.tryParse('${state['url']}');
        challenged = hasChallengeMarkers(
          '${state['html'] ?? ''}',
          title: '${state['title'] ?? ''}',
        );
        final nextState = challenged ? 'challenge' : 'ready';
        if (lastState != nextState) {
          lastState = nextState;
          AppLog.debug({
            'event': 'media_document',
            'site': site,
            'generation': generation,
            'outcome': nextState,
            'status': documentStatus,
          });
        }
        if (challenged) {
          sawChallenge = true;
          final now = RequestLifecycle.instance.foregroundNow;
          challengeSince ??= now;
          if (clickedGeneration != generation &&
              now.difference(challengeSince!) >= const Duration(seconds: 5) &&
              (lastChallengeScan == null ||
                  now.difference(lastChallengeScan!) >=
                      const Duration(seconds: 3))) {
            lastChallengeScan = now;
            try {
              if (await clickCloudflareCheckbox(
                controller,
                current: current,
                headlessId: _view?.id,
                documentUrl: document.toString(),
              )) {
                clickedGeneration = inspectedGeneration;
              }
            } catch (_) {
              // 输入只帮助页面继续验证；仍以当前文档实际放行为准。
            }
          }
          return;
        }
        final missingBootstrap =
            documentStatus == 404 &&
            document == Uri.parse('$origin/robots.txt');
        if (documentStatus >= 400 && !sawChallenge && !missingBootstrap) {
          finish(SourceError('HTTP', '浏览器请求失败', status: documentStatus));
          return;
        }
        finish();
      } catch (error) {
        if (current()) finish(error);
      } finally {
        inspecting = false;
      }
    }

    final timeout = RequestLifecycle.instance.foregroundTimer(
      const Duration(seconds: 25),
      () => finish(
        challenged
            ? SourceError('CLOUDFLARE', '浏览器验证未通过', url: origin)
            : SourceError(
                'NETWORK',
                '浏览器请求超时',
                url: origin,
                diagnostics: const {
                  'transport': 'browser',
                  'reason': 'CONNECT_TIMEOUT',
                },
              ),
      ),
    );
    final view = HeadlessInAppWebView(
      initialSize: const Size(1024, 768),
      initialUrlRequest: URLRequest(url: WebUri('$origin/robots.txt')),
      initialUserScripts: defaultTargetPlatform == TargetPlatform.android
          ? UnmodifiableListView([
              UserScript(
                source: challengeDocumentScript,
                injectionTime: UserScriptInjectionTime.AT_DOCUMENT_START,
                allowedOriginRules: {
                  for (final domain in documentDomains) ...{
                    'https://$domain',
                    'https://*.$domain',
                  },
                },
              ),
            ])
          : null,
      initialSettings: InAppWebViewSettings(
        userAgent: HttpService.instance.userAgent,
        useShouldOverrideUrlLoading: true,
        useShouldInterceptRequest: false,
      ),
      onWebViewCreated: (controller) {
        if (isDisposed || ready.isCompleted) return;
        _controller = controller;
        _startupPoll = Timer.periodic(
          const Duration(milliseconds: 800),
          (_) => unawaited(inspect(controller)),
        );
      },
      onLoadStart: (controller, url) {
        generation++;
        challenged = false;
        document = Uri.tryParse('$url');
        documentStatus = 200;
        sawChallenge = false;
        challengeSince = null;
        lastChallengeScan = null;
      },
      onRenderProcessGone: (controller, detail) {
        finish(SourceError('NETWORK', '浏览器请求失败'));
        _controller = null;
        _failed = true;
        unawaited(dispose());
      },
      onLoadStop: (controller, url) async {
        if (ready.isCompleted || isDisposed) return;
        await inspect(controller);
      },
      onReceivedError: (controller, request, error) {
        if (request.isForMainFrame == true &&
            document == Uri.tryParse('${request.url}')) {
          finish(
            SourceError(
              'NETWORK',
              '浏览器请求失败',
              diagnostics: {
                'transport': 'browser',
                if ({
                  WebResourceErrorType.CANNOT_CONNECT_TO_HOST,
                  WebResourceErrorType.NETWORK_CONNECTION_LOST,
                  WebResourceErrorType.CONNECTION_ABORTED,
                  WebResourceErrorType.RESET,
                }.contains(error.type))
                  'reason': 'CONNECTION',
              },
            ),
          );
        }
      },
      onReceivedHttpError: (controller, request, response) {
        if (!ready.isCompleted &&
            request.isForMainFrame == true &&
            document == Uri.tryParse('${request.url}')) {
          documentStatus = response.statusCode ?? 200;
        }
      },
      shouldOverrideUrlLoading: (controller, action) =>
          action.isForMainFrame == false ||
              _allowsDocument(Uri.tryParse('${action.request.url}'))
          ? NavigationActionPolicy.ALLOW
          : NavigationActionPolicy.CANCEL,
    );
    _view = view;
    _viewDisposal = null;
    // Subscribe before run: onLoadStop may finish synchronously in a test host.
    ready.future.ignore();
    _viewRunning = false;
    final starting = _starting = view.run().then((_) {
      if (identical(_view, view)) _viewRunning = true;
    });
    try {
      await Future.wait([starting, ready.future], eagerError: true);
      if (isDisposed || _controller == null) {
        throw SourceError('CANCELLED', '媒体会话已关闭');
      }
      _ready = true;
      return _controller!;
    } catch (error) {
      finish(error);
      _failed = true;
      try {
        await _disposeView(view, starting);
      } finally {
        if (identical(_view, view)) {
          _view = null;
          _controller = null;
          _starting = null;
        }
      }
      rethrow;
    } finally {
      timeout.cancel();
    }
  }

  Future<void> _disposeView(
    HeadlessInAppWebView view,
    Future<void>? starting,
  ) => _viewDisposal ??= () async {
    if (!_viewRunning && starting != null) {
      unawaited(starting.then((_) => view.dispose()).catchError((Object _) {}));
      return;
    }
    try {
      await view.dispose().timeout(const Duration(seconds: 3));
    } catch (error) {
      AppLog.error(error, event: 'browser_dispose');
    }
  }();

  Future<void> abortJobs() async {
    final controller = _controller;
    if (controller == null || isDisposed) return;
    try {
      await controller
          .evaluateJavascript(
            source: 'globalThis.__parkMedia?.forEach(controller => controller?.abort()); globalThis.__parkMedia?.clear();',
          )
          .timeout(const Duration(seconds: 2));
    } catch (_) {}
  }

  Future<void> dispose() async {
    if (_disposed) return;
    _disposed = true;
    _startupPoll?.cancel();
    _startupPoll = null;
    final ready = _startupReady;
    _startupReady = null;
    if (ready != null && !ready.isCompleted) {
      ready.completeError(SourceError('CANCELLED', '媒体会话已关闭'));
    }
    final view = _view;
    final starting = _starting;
    _view = null;
    _controller = null;
    _starting = null;
    if (view != null) {
      await _disposeView(view, starting);
    }
  }
}
