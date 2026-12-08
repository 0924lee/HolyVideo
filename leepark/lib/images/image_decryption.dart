import 'dart:async';
import 'dart:convert';
import 'dart:isolate';
import 'dart:typed_data';

import 'package:crypto/crypto.dart';

import '../core/crypto.dart';
import '../core/models.dart';

/// Source-declared payload decryption, applied before image validation and caching.
class ImageDecryption {
  ImageDecryption._(this._key, this._iv, this.identity);

  final Uint8List _key;
  final Uint8List _iv;
  final String identity;

  static ImageDecryption? fromJson(Object? value) {
    if (value == null || value is Map && value.isEmpty) return null;
    if (value is! Map ||
        value['type'] != 'aes-cbc' ||
        value['key'] is! String ||
        value['iv'] is! String) {
      throw SourceError('CONFIG', '图片解密配置无效');
    }
    final key = Uint8List.fromList(utf8.encode(value['key'] as String));
    final iv = Uint8List.fromList(utf8.encode(value['iv'] as String));
    if (!const [16, 24, 32].contains(key.length) || iv.length != 16) {
      throw SourceError('CONFIG', '图片解密配置无效');
    }
    final identity = sha256
        .convert(
          utf8.encode(jsonEncode(['aes-cbc', value['key'], value['iv']])),
        )
        .toString();
    return ImageDecryption._(key, iv, identity);
  }

  String cacheKey(String key) => '$key:decrypt:$identity';

  /// 通过内容格式区分明文图片与密文，不依赖 CDN 主机。
  Uint8List decode(
    Uint8List bytes, {
    required bool Function(Uint8List) looksLikeImage,
  }) {
    if (looksLikeImage(bytes)) return bytes;
    try {
      final decoded = aesCbcDecrypt(bytes, _key, _iv);
      if (looksLikeImage(decoded)) return decoded;
    } catch (_) {}
    throw SourceError('PARSE', '图片解密失败');
  }

  /// 与 [decode] 相同，但 AES 放到长驻 worker isolate，避免堵 UI isolate。
  Future<Uint8List> decodeAsync(
    Uint8List bytes, {
    required bool Function(Uint8List) looksLikeImage,
  }) async {
    if (looksLikeImage(bytes)) return bytes;
    final key = _key;
    final iv = _iv;
    try {
      final decoded = await _DecryptIsolatePool.decrypt(bytes, key, iv);
      if (looksLikeImage(decoded)) return decoded;
    } catch (_) {}
    throw SourceError('PARSE', '图片解密失败');
  }
}

/// 长驻解密 worker（默认 4），不再每次 Isolate.run 新建销毁。
class _DecryptIsolatePool {
  static const _workers = 4;
  static final _ready = <SendPort>[];
  static final _waiters = <Completer<SendPort>>[];
  static var _booting = false;
  static var _nextId = 0;
  static final _pending = <int, Completer<Uint8List>>{};
  static final _inbox = ReceivePort();
  static var _listening = false;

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
        if (payload is Uint8List) {
          completer.complete(payload);
        } else if (payload is List<int>) {
          completer.complete(Uint8List.fromList(payload));
        } else if (payload is String) {
          completer.completeError(StateError(payload));
        } else {
          completer.completeError(StateError('decrypt failed'));
        }
      }
    });
  }

  static Future<void> _boot() async {
    if (_booting) return;
    _booting = true;
    _ensureListen();
    for (var i = 0; i < _workers; i++) {
      await Isolate.spawn(
        _decryptWorkerMain,
        _inbox.sendPort,
        debugName: 'leepark-decrypt-$i',
      );
    }
  }

  static Future<SendPort> _takeWorker() async {
    if (_ready.isNotEmpty) return _ready.removeAt(0);
    await _boot();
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

  static Future<Uint8List> decrypt(
    Uint8List bytes,
    Uint8List key,
    Uint8List iv,
  ) async {
    final worker = await _takeWorker();
    final id = _nextId++;
    final completer = Completer<Uint8List>();
    _pending[id] = completer;
    worker.send([_inbox.sendPort, id, bytes, key, iv]);
    try {
      return await completer.future;
    } finally {
      _releaseWorker(worker);
    }
  }
}

void _decryptWorkerMain(SendPort bootstrap) {
  final inbox = ReceivePort();
  bootstrap.send(inbox.sendPort);
  inbox.listen((message) {
    if (message is! List || message.length != 5) return;
    final reply = message[0] as SendPort;
    final id = message[1] as int;
    final bytes = message[2] is Uint8List
        ? message[2] as Uint8List
        : Uint8List.fromList(List<int>.from(message[2] as List));
    final key = message[3] is Uint8List
        ? message[3] as Uint8List
        : Uint8List.fromList(List<int>.from(message[3] as List));
    final iv = message[4] is Uint8List
        ? message[4] as Uint8List
        : Uint8List.fromList(List<int>.from(message[4] as List));
    try {
      final decoded = aesCbcDecrypt(bytes, key, iv);
      reply.send([id, decoded]);
    } catch (e) {
      reply.send([id, e.toString()]);
    }
  });
}
