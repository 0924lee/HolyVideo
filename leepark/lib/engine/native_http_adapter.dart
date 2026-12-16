import 'dart:async';
import 'dart:io';

import 'package:dio/dio.dart';
import 'package:flutter/services.dart';

/// Dio adapter backed by the host Android OkHttp channel (HTTP/2, gzip,
/// brotli, zstd and a shared connection pool). One hop only: redirects,
/// domains, cookies, TLS policy and retries stay in Dart's HttpService.
///
/// Falls back to the regular IO adapter on other platforms or when the host
/// does not provide the channel (tests/desktop).
class NativeHttpAdapter implements HttpClientAdapter {
  NativeHttpAdapter({required this.fallback, required this.proxy});

  final HttpClientAdapter fallback;
  final String Function() proxy;
  static const _channel = MethodChannel('Lee_park/http');
  static int _sequence = 0;

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) async {
    if (!Platform.isAndroid) {
      return fallback.fetch(options, requestStream, cancelFuture);
    }
    final id = '${++_sequence}';
    final body = <int>[];
    if (requestStream != null) {
      await for (final chunk in requestStream) {
        if (body.length + chunk.length > 4 * 1024 * 1024) {
          throw DioException(
            requestOptions: options,
            type: DioExceptionType.connectionError,
            error: const SocketException('request body too large'),
          );
        }
        body.addAll(chunk);
      }
    }
    final bytes = body.isEmpty ? null : Uint8List.fromList(body);
    final headers = <String, String>{};
    options.headers.forEach((key, value) {
      if (value == null) return;
      final name = key.toString();
      if (name.startsWith('__')) return;
      headers[name] = value.toString();
    });
    if (bytes != null &&
        !headers.keys.any((k) => k.toLowerCase() == 'content-type')) {
      headers['content-type'] = options.data is String
          ? 'text/plain; charset=utf-8'
          : 'application/octet-stream';
    }
    final timeout =
        options.receiveTimeout ??
        options.sendTimeout ??
        const Duration(seconds: 60);
    final timeoutMs = timeout.inMilliseconds.clamp(1000, 120000);
    final payload = <String, Object?>{
      'id': id,
      'method': options.method,
      'url': options.uri.toString(),
      'headers': headers,
      'body': bytes,
      'timeoutMs': timeoutMs,
      'proxy': _proxyPayload(proxy()),
    };
    var finished = false;
    unawaited(
      cancelFuture?.then((_) {
        if (finished) return;
        _channel.invokeMethod<void>('cancel', {'id': id}).catchError((_) {});
      }, onError: (_) {}),
    );
    Map<Object?, Object?>? result;
    try {
      result = await _channel.invokeMethod<Map<Object?, Object?>>(
        'request',
        payload,
      );
      finished = true;
    } on MissingPluginException {
      finished = true;
      return fallback.fetch(
        options,
        bytes == null ? null : Stream<Uint8List>.value(bytes),
        cancelFuture,
      );
    } on PlatformException catch (error) {
      finished = true;
      throw DioException(
        requestOptions: options,
        type: DioExceptionType.connectionError,
        error: SocketException(error.code),
      );
    }
    if (result == null) {
      throw DioException(
        requestOptions: options,
        type: DioExceptionType.connectionError,
        error: const SocketException('empty native response'),
      );
    }
    final failure = result['error'];
    if (failure != null) {
      _throwFailure(options, failure.toString());
    }
    final status = (result['status'] as num?)?.toInt() ?? 0;
    final rawBytes = result['bytes'];
    final responseBytes = rawBytes is Uint8List
        ? rawBytes
        : rawBytes is List<int>
        ? Uint8List.fromList(rawBytes)
        : Uint8List(0);
    final responseHeaders = <String, List<String>>{};
    final rawHeaders = result['headers'];
    if (rawHeaders is Map) {
      rawHeaders.forEach((key, value) {
        if (key is! String) return;
        final name = key.toLowerCase();
        if (value is List) {
          responseHeaders[name] = [for (final item in value) '$item'];
        } else if (value != null) {
          responseHeaders[name] = ['$value'];
        }
      });
    }
    final response = ResponseBody.fromBytes(
      responseBytes,
      status,
      statusMessage: '',
      headers: responseHeaders,
    );
    final protocol = result['protocol']?.toString();
    response.extra[HttpClientAdapter.extraKeyHttpVersion] =
        protocol == 'h2' || protocol == 'h2c'
        ? '2.0'
        : protocol == 'http/1.0'
        ? '1.0'
        : '1.1';
    return response;
  }

  Never _throwFailure(RequestOptions options, String kind) {
    switch (kind) {
      case 'CANCELLED':
        throw DioException.requestCancelled(
          requestOptions: options,
          reason: 'cancelled',
        );
      case 'CONNECT_TIMEOUT':
        throw DioException(
          requestOptions: options,
          type: DioExceptionType.connectionTimeout,
          error: const SocketException('connect timeout'),
        );
      case 'RECEIVE_TIMEOUT':
        throw DioException(
          requestOptions: options,
          type: DioExceptionType.receiveTimeout,
          error: const SocketException('receive timeout'),
        );
      case 'SEND_TIMEOUT':
        throw DioException(
          requestOptions: options,
          type: DioExceptionType.sendTimeout,
          error: const SocketException('send timeout'),
        );
      case 'TLS_CERTIFICATE':
        throw DioException(
          requestOptions: options,
          error: const HandshakeException('CERTIFICATE_VERIFY_FAILED'),
        );
      case 'TLS_HANDSHAKE_TERMINATED':
        throw DioException(
          requestOptions: options,
          error: const HandshakeException(
            'Connection terminated during handshake',
          ),
        );
      case 'TLS_HANDSHAKE':
        throw DioException(
          requestOptions: options,
          error: const HandshakeException('TLS handshake failed'),
        );
      case 'DNS':
        throw DioException(
          requestOptions: options,
          type: DioExceptionType.connectionError,
          error: const SocketException('host lookup failed'),
        );
      case 'CONNECTION':
        throw DioException(
          requestOptions: options,
          type: DioExceptionType.connectionError,
          error: HttpException('connection failed'),
        );
      default:
        throw DioException(
          requestOptions: options,
          error: const SocketException('native network error'),
        );
    }
  }

  Map<String, Object?>? _proxyPayload(String raw) {
    final trimmed = raw.trim();
    if (trimmed.isEmpty) return null;
    final normalized =
        RegExp(r'^https?://', caseSensitive: false).hasMatch(trimmed)
        ? trimmed
        : 'http://$trimmed';
    final uri = Uri.tryParse(normalized);
    if (uri == null || uri.host.isEmpty || !uri.hasPort) return null;
    if (uri.port < 1 || uri.port > 65535) return null;
    var username = '';
    var password = '';
    if (uri.userInfo.isNotEmpty) {
      final sep = uri.userInfo.indexOf(':');
      if (sep < 0) {
        username = Uri.decodeComponent(uri.userInfo);
      } else {
        username = Uri.decodeComponent(uri.userInfo.substring(0, sep));
        password = Uri.decodeComponent(uri.userInfo.substring(sep + 1));
      }
    }
    return {
      'host': uri.host,
      'port': uri.port,
      if (username.isNotEmpty) 'username': username,
      if (password.isNotEmpty) 'password': password,
    };
  }

  @override
  void close({bool force = false}) {
    fallback.close(force: force);
    if (Platform.isAndroid) {
      _channel.invokeMethod<void>('clearPool').catchError((_) {});
    }
  }
}
