import 'dart:async';
import 'dart:isolate';
import 'dart:typed_data';

import 'package:dio/dio.dart';

import '../core/models.dart';
import '../engine/media_transport.dart';
import 'hls.dart';
import 'rou_hls_wrapper.dart';

Uint8List _decodeSegmentBytes(
  Uint8List input,
  Uint8List? key,
  Uint8List? iv,
  HlsResourceKind kind,
) {
  var bytes = unwrapRouHlsIfWrapped(input);
  if (key != null) {
    bytes = decryptHlsAes128(bytes, key, iv!);
  }
  validateHlsResource(bytes, kind);
  return bytes;
}

/// 长驻分片解码 worker：避免每个 HLS 分片都新建/销毁临时 isolate。
class _SegmentDecodePool {
  static const _workers = 2;
  static final _ready = <SendPort>[];
  static final _waiters = <Completer<SendPort>>[];
  static final _pending = <int, Completer<Uint8List>>{};
  static final _inbox = ReceivePort();
  static bool _listening = false;
  static Future<void>? _booting;
  static int _nextId = 0;

  static void _ensureListen() {
    if (_listening) return;
    _listening = true;
    _inbox.listen((message) {
      if (message is SendPort) {
        if (_waiters.isNotEmpty) {
          _waiters.removeAt(0).complete(message);
        } else {
          _ready.add(message);
        }
        return;
      }
      if (message is List && message.length == 2) {
        final id = message[0] as int;
        final payload = message[1];
        final completer = _pending.remove(id);
        if (completer == null || completer.isCompleted) return;
        if (payload is TransferableTypedData) {
          completer.complete(payload.materialize().asUint8List());
        } else if (payload is Uint8List) {
          completer.complete(payload);
        } else if (payload is List<int>) {
          completer.complete(Uint8List.fromList(payload));
        } else if (payload is String) {
          completer.completeError(StateError(payload));
        } else {
          completer.completeError(StateError('segment decode failed'));
        }
      }
    });
  }

  static Future<void> _boot() {
    return _booting ??= () async {
      _ensureListen();
      // 并行拉起局部 worker，首分片解密不用等待多次串行 spawn。
      await Future.wait([
        for (var i = 0; i < _workers; i++)
          Isolate.spawn(
            _segmentWorkerMain,
            _inbox.sendPort,
            debugName: 'leepark-hls-$i',
          ),
      ]);
    }();
  }

  static Future<SendPort> _takeWorker() async {
    if (_ready.isNotEmpty) return _ready.removeAt(0);
    await _boot();
    if (_ready.isNotEmpty) return _ready.removeAt(0);
    final gate = Completer<SendPort>();
    _waiters.add(gate);
    return gate.future;
  }

  static void _releaseWorker(SendPort port) {
    if (_waiters.isNotEmpty) {
      _waiters.removeAt(0).complete(port);
    } else {
      _ready.add(port);
    }
  }

  static Future<Uint8List> decode(
    Uint8List bytes,
    Uint8List? key,
    Uint8List? iv,
    HlsResourceKind kind,
  ) async {
    final worker = await _takeWorker();
    final id = _nextId++;
    final completer = Completer<Uint8List>();
    _pending[id] = completer;
    worker.send(<Object?>[
      _inbox.sendPort,
      id,
      TransferableTypedData.fromList([bytes]),
      key == null ? null : TransferableTypedData.fromList([key]),
      iv == null ? null : Uint8List.fromList(iv),
      kind.index,
    ]);
    try {
      return await completer.future;
    } finally {
      _releaseWorker(worker);
    }
  }
}

void _segmentWorkerMain(SendPort bootstrap) {
  final inbox = ReceivePort();
  bootstrap.send(inbox.sendPort);
  inbox.listen((message) {
    if (message is! List || message.length != 6) return;
    final reply = message[0] as SendPort;
    final id = message[1] as int;
    final data = message[2];
    final bytes = data is TransferableTypedData
        ? data.materialize().asUint8List()
        : Uint8List.fromList(List<int>.from(data as List));
    final rawKey = message[3];
    final key = rawKey == null
        ? null
        : rawKey is TransferableTypedData
        ? rawKey.materialize().asUint8List()
        : Uint8List.fromList(List<int>.from(rawKey as List));
    final rawIv = message[4];
    final iv = rawIv == null
        ? null
        : rawIv is Uint8List
        ? rawIv
        : Uint8List.fromList(List<int>.from(rawIv as List));
    final kind = HlsResourceKind.values[message[5] as int];
    try {
      final decoded = _decodeSegmentBytes(bytes, key, iv, kind);
      reply.send([
        id,
        TransferableTypedData.fromList([decoded]),
      ]);
    } catch (e) {
      reply.send([id, e.toString()]);
    }
  });
}

/// Both playback and downloads consume the same validated plaintext resources.
/// Keys belong to this media session and are never written to disk or served.
class HlsResources {
  HlsResources(this.transport, this.cancelToken);
  final MediaTransport transport;
  final CancelToken cancelToken;
  final _keys = <Uri, Future<Uint8List>>{};

  void validate(HlsPlaylist playlist) {
    for (final segment in playlist.resources) {
      authorizeMediaResource(transport, segment.url);
      if (segment.key case final key?) authorizeMediaResource(transport, key);
    }
  }

  void _check([CancelToken? token]) {
    if (cancelToken.cancelError case final error?) throw error;
    if (token?.cancelError case final error?) throw error;
  }

  Future<Uint8List> read(
    HlsSegment segment, {
    CancelToken? requestToken,
  }) async {
    _check(requestToken);
    final response = await transport.fetch(
      segment.url,
      maxBytes: 32 * 1024 * 1024,
      cancelToken: requestToken ?? cancelToken,
    );
    _check(requestToken);
    if (segment.key case final keyUrl?) {
      final pending = _keys.putIfAbsent(keyUrl, () async {
        final response = await transport.fetch(
          keyUrl,
          maxBytes: 16,
          cancelToken: requestToken ?? cancelToken,
        );
        _check(requestToken);
        if (response.bytes.length != 16) {
          throw SourceError('NETWORK', 'HLS 加密密钥无效');
        }
        return response.bytes;
      });
      Uint8List key;
      try {
        key = await pending;
      } catch (_) {
        if (identical(_keys[keyUrl], pending)) _keys.remove(keyUrl)?.ignore();
        rethrow;
      }
      _check(requestToken);
      // AES 分段可能达到数 MB；在长驻 worker isolate 中解密，不阻塞界面线程。
      final plaintext = await _SegmentDecodePool.decode(
        response.bytes,
        key,
        segment.iv!,
        segment.kind,
      );
      _check(requestToken);
      return plaintext;
    }
    if (isRouHlsWrapped(response.bytes)) {
      final plaintext = await _SegmentDecodePool.decode(
        response.bytes,
        null,
        null,
        segment.kind,
      );
      _check();
      return plaintext;
    }
    validateHlsResource(response.bytes, segment.kind);
    return response.bytes;
  }

  void clear() => _keys.clear();

  void retainKeys(Set<Uri> keys) {
    _keys.removeWhere((url, _) => !keys.contains(url));
  }
}
