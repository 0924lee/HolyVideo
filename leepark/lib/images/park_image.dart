import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:isolate';
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/painting.dart';

import '../core/models.dart';
import '../core/performance_diagnostics.dart';
import '../engine/cancellation.dart';
import '../engine/source_manager.dart';
import 'crop_borders.dart';
import 'image_decryption.dart';
import 'image_network.dart';
import 'image_store.dart';
import 'image_tasks.dart';

/// 按 manifest 实例缓存解析后的图片请求头与解密配置，避免每次 build 重新哈希。
class _ManifestImageConfig {
  _ManifestImageConfig(SourceManifest manifest)
    : headers = {...manifest.imageHeaders},
      decryption = ImageDecryption.fromJson(manifest.json['imageDecrypt']);
  final Map<String, String> headers;
  final ImageDecryption? decryption;
}

final Expando<_ManifestImageConfig> _manifestImageConfigs =
    Expando<_ManifestImageConfig>('park-image-config');

_ManifestImageConfig? _imageConfigFor(SourceManifest? manifest) {
  if (manifest == null) return null;
  return _manifestImageConfigs[manifest] ??= _ManifestImageConfig(manifest);
}

/// Loads an image for a source: direct URL, or a page resolved lazily through the source
/// (`resolveImage`), with the source's default headers and an optional pixel transform.
@immutable
class ParkImage extends ImageProvider<ParkImage> {
  const ParkImage({
    required this.source,
    this.url = '',
    this.headers = const {},
    this.cacheKey,
    this.fallbacks = const [],
    this.transform,
    this.decryption,
    this.lazy,
    this.highPriority = false,
    this.localPath,
    this.crop = false,
    this.decodeWidth,
    this.decodeHeight,
    this.blurSigma = 0,
  });

  /// A direct image (cover, thumbnail or page with a known URL).
  factory ParkImage.url(
    String source,
    String url, {
    Map<String, String>? headers,
    double blurSigma = 0,
  }) {
    if (url.startsWith('file://')) {
      return ParkImage(
        source: source,
        localPath: Uri.parse(url).toFilePath(),
        blurSigma: blurSigma,
      );
    }
    final config = _imageConfigFor(SourceManager.instance.manifest(source));
    return ParkImage(
      source: source,
      url: url,
      headers: {...?config?.headers, ...?headers},
      decryption: config?.decryption,
      blurSigma: blurSigma,
    );
  }

  /// A reader page. Pages without a URL are resolved through the source on first load.
  factory ParkImage.page(
    String source,
    String workId,
    String? chapterId,
    int index,
    PageImage page, {
    bool crop = false,
    int? decodeWidth,
    int? decodeHeight,
  }) {
    final config = _imageConfigFor(SourceManager.instance.manifest(source));
    if (page.url.startsWith('file://')) {
      return ParkImage(
        source: source,
        localPath: Uri.parse(page.url).toFilePath(),
        transform: page.transform,
        crop: crop,
        decodeWidth: decodeWidth,
        decodeHeight: decodeHeight,
      );
    }
    return ParkImage(
      source: source,
      url: page.url,
      headers: {...?config?.headers, ...page.headers},
      decryption: config?.decryption,
      cacheKey:
          page.cacheKey ??
          (page.needsResolve
              ? '$source:$workId:${chapterId ?? ''}:$index'
              : null),
      fallbacks: page.fallbacks,
      transform: page.transform,
      lazy: page.needsResolve
          ? LazyPage(workId, chapterId, index, page.token)
          : null,
      highPriority: true,
      crop: crop,
      decodeWidth: decodeWidth,
      decodeHeight: decodeHeight,
    );
  }

  final String source;
  final String url;
  final Map<String, String> headers;
  final String? cacheKey;
  final List<String> fallbacks;
  final Map<String, dynamic>? transform;
  final ImageDecryption? decryption;
  final LazyPage? lazy;
  final bool highPriority;
  final String? localPath;

  /// Trim uniform page margins after decoding (reader "crop borders").
  final bool crop;

  /// Optional target decode bounds in physical pixels. Width-only keeps long
  /// vertical strips proportional; both constrain with contain scaling.
  final int? decodeWidth;
  final int? decodeHeight;

  /// Blur applied once during decode (privacy covers), in physical pixels.
  final double blurSigma;

  String get identity =>
      localPath ?? decryption?.cacheKey(cacheKey ?? url) ?? cacheKey ?? url;

  @override
  Future<ParkImage> obtainKey(ImageConfiguration configuration) =>
      SynchronousFuture(this);

  @override
  ImageStreamCompleter loadImage(ParkImage key, ImageDecoderCallback decode) {
    return MultiFrameImageStreamCompleter(
      codec: _loadCodec(decode),
      scale: 1,
      debugLabel: identity,
    );
  }

  Future<ui.Codec> _loadCodec(
    ImageDecoderCallback decode, {
    bool applyDecodeTarget = true,
  }) async {
    ui.Codec? codec;
    for (var attempt = 0; attempt < 2; attempt++) {
      final bytes = await loadBytes(priority: ImagePriority.visible);
      try {
        final hasTarget =
            applyDecodeTarget && (decodeWidth != null || decodeHeight != null);
        codec = await decode(
          await ui.ImmutableBuffer.fromUint8List(bytes),
          getTargetSize: hasTarget ? _decodeTargetSize : null,
        );
        PerformanceDiagnostics.countImageDecode();
        // Some decoders accept the header and fail only on the first frame.
        codec = _ReadyCodec(codec, await codec.getNextFrame());
        break;
      } catch (_) {
        codec?.dispose();
        codec = null;
        if (localPath != null || attempt > 0) rethrow;
        await ImageStore.instance.invalidate(identity, partition: source);
      }
    }
    final decoded = codec!;
    final segments = _segments;
    if (segments <= 1 && !crop && blurSigma <= 0) return decoded;
    if (decoded.frameCount > 1 && blurSigma <= 0) {
      return decoded; // animated: leave untouched
    }
    final frame = await decoded.getNextFrame();
    decoded.dispose();
    var image = frame.image;
    if (segments > 1) image = await unscrambleStrips(image, segments);
    if (crop) image = await cropBorders(image);
    if (blurSigma > 0) {
      final blurred = await blurImage(image, blurSigma);
      image.dispose();
      image = blurred;
    }
    return _SingleFrameCodec(image);
  }

  ui.TargetImageSize _decodeTargetSize(int width, int height) =>
      computeTargetImageSize(
        width,
        height,
        maxWidth: decodeWidth,
        maxHeight: decodeHeight,
      );

  int get _segments {
    final t = transform;
    if (t == null || t['type'] != 'unscramble-strips') return 0;
    return (t['segments'] as num?)?.toInt() ?? 0;
  }

  /// The bytes of the image as displayed: raw file bytes when no processing applies, otherwise
  /// the restored / cropped image encoded as PNG (used for saving and sharing pages).
  Future<Uint8List> displayBytes() async {
    if (_segments <= 1 && !crop) return loadBytes();
    final codec = await _loadCodec(
      (buffer, {getTargetSize}) => ui.instantiateImageCodecFromBuffer(buffer),
      applyDecodeTarget: false,
    );
    final frame = await codec.getNextFrame();
    codec.dispose();
    final data = await frame.image.toByteData(format: ui.ImageByteFormat.png);
    frame.image.dispose();
    return data!.buffer.asUint8List();
  }

  /// Raw (still scrambled) bytes; also used by the downloader.
  Future<Uint8List> loadBytes({
    CancelToken? cancelToken,
    ImagePriority? priority,
  }) async {
    final requestedPriority =
        priority ??
        (highPriority ? ImagePriority.visible : ImagePriority.background);
    if (cancelToken?.cancelError case final error?) throw error;
    if (localPath != null) {
      final bytes = await File(localPath!).readAsBytes();
      if (cancelToken?.cancelError case final error?) throw error;
      return bytes;
    }
    final lazyPage = lazy;
    if (lazyPage == null) {
      return ImageStore.instance.load(
        manifest: SourceManager.instance.manifest(source),
        url: url,
        headers: headers,
        cacheKey: cacheKey,
        fallbacks: fallbacks,
        decryption: decryption,
        priority: requestedPriority,
        partition: source,
        cancelToken: cancelToken,
      );
    }
    return _lazyTasks.run(
      jsonEncode([
        source,
        identity,
        lazyPage.token,
        imageTransportGeneration(source),
      ]),
      (token, priority) => _loadLazy(lazyPage, token, priority),
      priority: requestedPriority,
      cancelToken: cancelToken,
      onPromoted: () {
        _resolving.refresh();
        ImageStore.instance.refreshPriorities();
      },
    );
  }

  static final _lazyTasks = ImageTasks<Uint8List>();
  static final _resolving = ImageScheduler(hostLimit: () => 2, maximum: 4);

  Future<Uint8List> _loadLazy(
    LazyPage lazyPage,
    CancelToken cancelToken,
    ImagePriority Function() priority,
  ) async {
    final generation = imageTransportGeneration(source);
    final hit = await ImageStore.instance.cached(identity, partition: source);
    if (cancelToken.cancelError case final error?) throw error;
    if (hit != null) return hit;
    Object? lastError;
    for (var retry = 0; retry < 3; retry++) {
      if (cancelToken.cancelError case final error?) throw error;
      try {
        final release = await _resolving.acquire(
          source,
          priority: priority,
          token: cancelToken,
        );
        late PageImage page;
        try {
          page = await awaitCancelled(
            SourceManager.instance.resolveImage(
              source,
              id: lazyPage.workId,
              chapterId: lazyPage.chapterId,
              index: lazyPage.index,
              token: lazyPage.token,
              retry: retry,
              cancelToken: cancelToken,
            ),
            cancelToken,
          );
        } finally {
          release();
        }
        if (generation != imageTransportGeneration(source)) {
          throw SourceError('CANCELLED', '媒体会话已关闭');
        }
        return await ImageStore.instance.load(
          manifest: SourceManager.instance.manifest(source),
          url: page.url,
          headers: {...headers, ...page.headers},
          cacheKey: cacheKey,
          fallbacks: page.fallbacks,
          decryption: decryption,
          priority: priority(),
          priorityOf: priority,
          partition: source,
          cancelToken: cancelToken,
        );
      } on SourceError catch (e) {
        lastError = e;
        if (e.code == 'BLOCKED' ||
            e.code == 'LOGIN_REQUIRED' ||
            e.code == 'NOT_FOUND' ||
            e.code == 'CANCELLED' ||
            e.code == 'CONFIG') {
          rethrow;
        }
      }
    }
    throw lastError ?? SourceError('NETWORK', '图片加载失败');
  }

  @override
  bool operator ==(Object other) =>
      other is ParkImage &&
      other.source == source &&
      other.identity == identity &&
      other.crop == crop &&
      other.decodeWidth == decodeWidth &&
      other.decodeHeight == decodeHeight &&
      other.blurSigma == blurSigma &&
      mapEquals(other.transform, transform);

  @override
  int get hashCode =>
      Object.hash(source, identity, crop, decodeWidth, decodeHeight, blurSigma);

  @override
  String toString() => 'ParkImage($source, $identity)';
}

/// Computes a non-upscaling decode target. Width-only preserves long-strip
/// aspect ratios; both bounds fit inside the physical box.
ui.TargetImageSize computeTargetImageSize(
  int width,
  int height, {
  int? maxWidth,
  int? maxHeight,
}) {
  if (width <= 0 || height <= 0) return const ui.TargetImageSize();
  if (maxWidth == null && maxHeight == null) return const ui.TargetImageSize();
  if (maxWidth != null && maxHeight != null) {
    final scale = math.min(1.0, math.min(maxWidth / width, maxHeight / height));
    if (scale >= 1.0) return const ui.TargetImageSize();
    return ui.TargetImageSize(
      width: math.max(1, (width * scale).round()),
      height: math.max(1, (height * scale).round()),
    );
  }
  if (maxWidth != null) {
    if (width <= maxWidth) return const ui.TargetImageSize();
    return ui.TargetImageSize(width: maxWidth);
  }
  if (height <= maxHeight!) return const ui.TargetImageSize();
  return ui.TargetImageSize(height: maxHeight);
}

/// Applies a Gaussian blur once to a decoded image, for privacy covers.
Future<ui.Image> blurImage(ui.Image src, double sigma) async {
  if (sigma <= 0 || src.width <= 0 || src.height <= 0) return src;
  final w = src.width.toDouble();
  final h = src.height.toDouble();
  final recorder = ui.PictureRecorder();
  final canvas = ui.Canvas(recorder);
  final bounds = ui.Rect.fromLTWH(0, 0, w, h);
  canvas.saveLayer(
    bounds,
    ui.Paint()
      ..imageFilter = ui.ImageFilter.blur(
        sigmaX: sigma,
        sigmaY: sigma,
        tileMode: ui.TileMode.clamp,
      ),
  );
  canvas.drawImage(src, ui.Offset.zero, ui.Paint());
  canvas.restore();
  final picture = recorder.endRecording();
  final out = await picture.toImage(src.width, src.height);
  picture.dispose();
  return out;
}

@immutable
class LazyPage {
  const LazyPage(this.workId, this.chapterId, this.index, this.token);
  final String workId;
  final String? chapterId;
  final int index;
  final String? token;
}

/// Reassembles an image cut into [segments] horizontal strips stored in reverse order (JMComic).
/// Strip heights are floor(h / n) with the remainder added to the (source) first strip.
Future<ui.Image> unscrambleStrips(ui.Image src, int segments) async {
  final w = src.width.toDouble();
  final h = src.height;
  final base = h ~/ segments;
  final over = h % segments;
  final recorder = ui.PictureRecorder();
  final canvas = ui.Canvas(recorder);
  final paint = ui.Paint()..filterQuality = ui.FilterQuality.none;
  for (var i = 0; i < segments; i++) {
    var move = base;
    final ySrc = h - base * (i + 1) - over;
    var yDst = base * i;
    if (i == 0) {
      move += over;
    } else {
      yDst += over;
    }
    canvas.drawImageRect(
      src,
      ui.Rect.fromLTWH(0, ySrc.toDouble(), w, move.toDouble()),
      ui.Rect.fromLTWH(0, yDst.toDouble(), w, move.toDouble()),
      paint,
    );
  }
  final picture = recorder.endRecording();
  final out = await picture.toImage(src.width, h);
  picture.dispose();
  src.dispose();
  return out;
}

/// Crops uniform margins off [src] (detection runs on a background isolate). Returns [src] unchanged
/// when there is nothing to crop.
Future<ui.Image> cropBorders(ui.Image src) async {
  final data = await src.toByteData();
  if (data == null) return src;
  final w = src.width, h = src.height;
  final rect = await compute(_detect, (
    TransferableTypedData.fromList([data.buffer.asUint8List()]),
    w,
    h,
  ));
  if (rect == null) return src;
  final recorder = ui.PictureRecorder();
  final canvas = ui.Canvas(recorder);
  canvas.drawImageRect(
    src,
    ui.Rect.fromLTRB(
      rect.left.toDouble(),
      rect.top.toDouble(),
      rect.right.toDouble(),
      rect.bottom.toDouble(),
    ),
    ui.Rect.fromLTWH(0, 0, rect.width.toDouble(), rect.height.toDouble()),
    ui.Paint()..filterQuality = ui.FilterQuality.none,
  );
  final picture = recorder.endRecording();
  final out = await picture.toImage(rect.width, rect.height);
  picture.dispose();
  src.dispose();
  return out;
}

CropRect? _detect((TransferableTypedData, int, int) args) =>
    detectContentRect(args.$1.materialize().asUint8List(), args.$2, args.$3);

class _SingleFrameCodec implements ui.Codec {
  _SingleFrameCodec(this._image);
  final ui.Image _image;

  @override
  int get frameCount => 1;
  @override
  int get repetitionCount => 0;
  @override
  Future<ui.FrameInfo> getNextFrame() async => _Frame(_image.clone());
  @override
  void dispose() => _image.dispose();
}

class _ReadyCodec implements ui.Codec {
  _ReadyCodec(this._codec, this._first);
  final ui.Codec _codec;
  ui.FrameInfo? _first;
  @override
  int get frameCount => _codec.frameCount;
  @override
  int get repetitionCount => _codec.repetitionCount;
  @override
  Future<ui.FrameInfo> getNextFrame() async {
    final first = _first;
    _first = null;
    return first ?? await _codec.getNextFrame();
  }

  @override
  void dispose() {
    _first?.image.dispose();
    _first = null;
    _codec.dispose();
  }
}

class _Frame implements ui.FrameInfo {
  _Frame(this.image);
  @override
  final ui.Image image;
  @override
  Duration get duration => Duration.zero;
}
