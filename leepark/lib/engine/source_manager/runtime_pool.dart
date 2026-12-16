part of '../source_manager.dart';

const _maxRuntimes = 4;
const _runtimeIdle = Duration(minutes: 2);
const _accountTtl = Duration(minutes: 10);

/// Reads manifests, starts runtimes on first use, releases idle ones and routes every call.
mixin _RuntimePool on _SourceRegistry {
  /// WebView 创建/初始化一次只允许一个，避免首屏多货架同时拉起多个渲染进程造成主线程尖刺。
  final _runtimeStartGate = SerialExecutor();

  int get _runtimeLimit {
    if (Platform.isAndroid || Platform.isIOS) return 3;
    return _maxRuntimes;
  }

  /// Reads a source's manifest without starting it: from the cache when the script and runtime
  /// are unchanged, otherwise by evaluating the script in a sandbox. Any running runtime for the
  /// key is discarded. [waitForInit] (installation) starts the runtime and waits for its `init`.
  @override
  Future<void> _load(InstalledSource s, {bool waitForInit = false}) async {
    try {
      final scriptFile = _scriptFile(s.key);
      if (loader != null) {
        final code = decodeSourceScript(await scriptFile.readAsBytes());
        s.manifest = await loader!(s.key, code, await _loadState(s.key));
      } else {
        _activations.remove(s.key)?.ignore();
        await JsEngine.instance.disposeRuntime(s.key);
        final runtimeHash = await JsEngine.instance.runtimeHash();
        final stat = await scriptFile.stat();
        final mtimeMs = stat.modified.millisecondsSinceEpoch;
        final cached = _manifestCache[s.key];
        // 脚本文件 mtime/size 与缓存一致时无需每次启动重读并哈希整份脚本。
        final cachedHit =
            !waitForInit &&
            cached is Map &&
            cached['runtime'] == runtimeHash &&
            cached['mtimeMs'] == mtimeMs &&
            cached['size'] == stat.size &&
            cached['sha256'] is String &&
            cached['manifest'] is Map;
        if (cachedHit) {
          s.manifest = SourceManifest(
            (cached['manifest'] as Map).cast<String, dynamic>(),
          );
        } else {
          final code = decodeSourceScript(await scriptFile.readAsBytes());
          final hash = sha256Hex(code);
          if (waitForInit && s.enabled) {
            final activation = _runtimeStartGate.run(
              () => _start(s, code, waitForInit: true),
            );
            _activations[s.key] = activation;
            await activation;
          } else if (cached is Map &&
              cached['sha256'] == hash &&
              cached['runtime'] == runtimeHash &&
              cached['manifest'] is Map) {
            s.manifest = SourceManifest(
              (cached['manifest'] as Map).cast<String, dynamic>(),
            );
          } else {
            final info = await JsEngine.instance.probe(code);
            if (info.key != s.key) {
              throw SourceError(
                'CONFIG',
                '脚本注册的标识（{script}）与安装记录（{installed}）不一致',
                params: {'script': info.key, 'installed': s.key},
              );
            }
            s.manifest = SourceManifest(info.manifest);
          }
          _cacheManifest(s, hash: hash, runtime: runtimeHash, stat: stat);
        }
        SourceCompatibility.validate(
          s.manifest!.json,
          await SourceCompatibility.currentVersion(),
        );
        final account = cached is Map ? cached['account'] : null;
        if (s.account == null && account is Map) {
          s.accountListenable.value = AccountStatus(
            account['loggedIn'] == true,
            (account['name'] ?? '').toString(),
            configured: account['configured'] == true,
          );
        }
      }
      await _restorePendingCookies(s.key, s.manifest!);
      s.version = s.manifest!.version;
      s.loadFailure = null;
    } catch (e) {
      _activations.remove(s.key)?.ignore();
      s.loadFailure = e is SourceError ? e : SourceError('CONFIG', '$e');
      AppLog.error(e, event: 'source_load', site: s.key);
    }
    _manifestChanges.add({s.key});
  }

  @override
  void _cacheManifest(
    InstalledSource s, {
    String? hash,
    String? runtime,
    FileStat? stat,
  }) {
    final entry = {
      ...?(_manifestCache[s.key] as Map?)?.cast<String, dynamic>(),
    };
    if (hash != null) entry['sha256'] = hash;
    if (runtime != null) entry['runtime'] = runtime;
    if (stat != null) {
      entry['mtimeMs'] = stat.modified.millisecondsSinceEpoch;
      entry['size'] = stat.size;
    }
    if (s.manifest != null) entry['manifest'] = s.manifest!.json;
    final account = s.account;
    if (account != null) {
      entry['account'] = {
        'loggedIn': account.loggedIn,
        'name': account.name,
        'configured': account.configured,
      };
    }
    _manifestCache[s.key] = entry;
    _manifestStore.save(_manifestCache);
  }

  /// Starts the runtime of an enabled source: evaluate, attach private state, run `init`.
  Future<void> _start(
    InstalledSource s,
    String code, {
    bool waitForInit = false,
  }) async {
    if (!s.enabled) throw SourceError('CONFIG', '该站点已停用');
    final state = await _loadState(s.key);
    final runtime = JsEngine.instance.runtime(s.key);
    final info = await runtime.loadScript(code);
    SourceCompatibility.validate(
      info.manifest,
      await SourceCompatibility.currentVersion(),
    );
    // Publish the installed script's verified declaration before its init
    // uses cookies; setup may wait for those browser operations to finish.
    final before = s.manifest?.json;
    s.manifest = SourceManifest(info.manifest);
    await _restorePendingCookies(s.key, s.manifest!);
    s.manifest = SourceManifest(
      await runtime.setup(state, waitForInit: waitForInit),
    );
    _lastUsed[s.key] = DateTime.now();
    _scheduleTrim();
    if (jsonEncode(before) != jsonEncode(s.manifest!.json)) {
      s.version = s.manifest!.version;
      _cacheManifest(s);
      _manifestChanges.add({s.key});
      notifyListeners();
    }
  }

  /// Makes sure the source's runtime is running before a call.
  Future<void> _ensureRuntime(String key) {
    if (loader != null) return Future.value();
    final running = _activations[key];
    if (running != null) return running;
    final s = _sources[key];
    if (s == null) return Future.error(SourceError('CONFIG', '站点未安装'));
    if (_activations.length >= _runtimeLimit) {
      _trimRuntimes(forNew: true);
    }
    late final Future<void> activation;
    activation = () async {
      final code = decodeSourceScript(await _scriptFile(key).readAsBytes());
      await _runtimeStartGate.run(() => _start(s, code));
      // 可选账号状态改为进入登录/站点设置时按需刷新，避免首次打开内容时
      // 为展示“已登录”额外串行阻塞多个浏览器请求。
    }();
    _activations[key] = activation;
    activation.catchError((Object _) {
      if (identical(_activations[key], activation)) _activations.remove(key);
      unawaited(JsEngine.instance.disposeRuntime(key));
    });
    return activation;
  }

  void _scheduleTrim() {
    _trimTimer ??= Timer.periodic(const Duration(seconds: 30), (_) {
      _trimRuntimes();
      if (_activations.isEmpty) {
        _trimTimer?.cancel();
        _trimTimer = null;
      }
    });
  }

  /// Releases runtimes that have been idle for a while, and the least recently used ones beyond
  /// [_maxRuntimes]. A runtime with calls in flight, or one retained by a visible source page,
  /// is never released.
  void _trimRuntimes({DateTime? now, bool forNew = false}) {
    now ??= DateTime.now();
    bool idle(String key) =>
        !_changingSources.contains(key) &&
        !_retainedRuntimes.containsKey(key) &&
        (_activeBySource[key]?.isEmpty ?? true);
    final running = _activations.keys.where(idle).toList()
      ..sort(
        (a, b) => (_lastUsed[a] ?? DateTime(0)).compareTo(
          _lastUsed[b] ?? DateTime(0),
        ),
      );
    var excess = _activations.length - _runtimeLimit + (forNew ? 1 : 0);
    for (final key in running) {
      final last = _lastUsed[key] ?? DateTime(0);
      final stale = now.difference(last) > _runtimeIdle;
      final over = excess > 0;
      if (!stale && !over) continue;
      excess--;
      // Removing the activation synchronously means a call that starts now builds a new runtime.
      _activations.remove(key)?.ignore();
      unawaited(JsEngine.instance.disposeRuntime(key));
    }
  }

  /// Number of runtimes currently started (diagnostics and tests).
  int get runningRuntimes => _activations.length;

  /// Whether the source runtime is already started or starting.
  bool isRuntimeRunning(String key) => _activations.containsKey(key);

  /// Starts a source runtime while the UI is idle or before its chip is tapped,
  /// so the first script call no longer pays WebView creation.
  Future<void> prewarmSource(String key) async {
    if (loader != null || key.isEmpty || !loaded) return;
    final source = _sources[key];
    if (source == null ||
        !source.enabled ||
        source.manifest == null ||
        _activations.containsKey(key)) {
      if (_activations.containsKey(key)) {
        try {
          await _activations[key];
        } catch (_) {}
      }
      return;
    }
    try {
      await _ensureRuntime(key);
    } catch (_) {
      // Prewarm failures are retried by the real request.
    }
  }

  /// 源首页仍可见时保留引擎；切走后再允许空闲回收。
  void retainRuntime(String key) {
    if (key.isEmpty) return;
    _retainedRuntimes[key] = (_retainedRuntimes[key] ?? 0) + 1;
    _lastUsed[key] = DateTime.now();
  }

  void releaseRuntime(String key) {
    final current = _retainedRuntimes[key];
    if (current == null) return;
    if (current <= 1) {
      _retainedRuntimes.remove(key);
      _scheduleTrim();
    } else {
      _retainedRuntimes[key] = current - 1;
    }
  }

  @visibleForTesting
  void debugTrimRuntimes({DateTime? now}) => _trimRuntimes(now: now);

  @visibleForTesting
  Set<String> get debugRetainedRuntimes => _retainedRuntimes.keys.toSet();

  @override
  Future<Object?> _call(
    String key,
    String method,
    List<Object?> args, {
    CancelToken? cancelToken,
  }) async {
    final trace = AppLog.nextRequestId();
    final watch = Stopwatch()..start();
    AppLog.debug({
      'event': 'source_call',
      'site': key,
      'action': method,
      'requestId': trace,
      'outcome': 'started',
    });
    if (cancelToken?.cancelError case final error?) throw error;
    await awaitCancelled(ready, cancelToken);
    await _awaitMutations(key, cancelToken);
    if (!method.startsWith('account.')) {
      await _requireAccount(key, cancelToken: cancelToken);
    }
    final finished = Completer<void>();
    if (cancelToken?.cancelError case final error?) throw error;
    // Registered before the runtime starts so an idle trim never releases it mid-call.
    _activeCalls.add(finished.future);
    (_activeBySource[key] ??= {}).add(finished.future);
    try {
      await _ensureRuntime(key);
    } catch (_) {
      _activeCalls.remove(finished.future);
      _activeBySource[key]?.remove(finished.future);
      finished.complete();
      rethrow;
    }
    final isRead = const {
      'metadataSearch',
      'metadataDetail',
      'metadataMagnets',
      'reverseSearch',
      'reverseSearchResult',
      'reverseSearchMore',
      'ranking',
      'rankingOptions',
      'filterOptions',
      'feed',
      'search',
      'searchSuggestions',
      'detail',
      'tavernAsset',
      'chapters',
      'pages',
      'videos',
      'voiceDirectory',
      'voiceResource',
    }.contains(method);
    final readToken = isRead ? CancelToken() : cancelToken;
    final cancellation = isRead
        ? cancelToken?.whenCancel.asStream().listen(readToken!.cancel)
        : null;
    // 运行时启动期间可能已取消；不能让迟到的启动继续发出列表请求。
    if (isRead && cancelToken?.isCancelled == true) {
      readToken!.cancel(cancelToken!.cancelError);
    }
    if (isRead) (_readRequests[key] ??= {}).add(readToken!);
    try {
      final result = await JsEngine.instance.invoke(
        key,
        method,
        args,
        cancelToken: readToken,
      );
      final completed = {
        'event': 'source_call',
        'site': key,
        'action': method,
        'requestId': trace,
        'elapsedMs': watch.elapsedMilliseconds,
        'outcome': 'success',
      };
      if (method == 'searchSuggestions' || method == 'filterOptions') {
        AppLog.debug(completed);
      } else {
        AppLog.record(completed);
      }
      return result;
    } on SourceError catch (error) {
      // Errors raised by the plugin are worded in its own copy.
      final copy = manifest(key)?.copy;
      final worded = copy == null ? error : error.withCopy(copy);
      AppLog.error(
        worded,
        event: 'source',
        site: key,
        action: method,
        requestId: trace,
        elapsedMs: watch.elapsedMilliseconds,
      );
      if (copy == null) rethrow;
      throw worded;
    } finally {
      _recordLatency(key, watch.elapsedMilliseconds);
      _activeCalls.remove(finished.future);
      _activeBySource[key]?.remove(finished.future);
      finished.complete();
      await cancellation?.cancel();
      if (isRead) _readRequests[key]?.remove(readToken);
      _lastUsed[key] = DateTime.now();
    }
  }
}
