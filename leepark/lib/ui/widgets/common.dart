import 'dart:async';
import 'dart:math' as math;
import 'dart:ui';

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';

import '../../core/models.dart';
import '../../core/performance_governor.dart';
import '../../core/platform_capabilities.dart';
import '../../core/settings.dart';
import '../../engine/source_manager.dart';
import '../../images/cover_decoded_cache.dart';
import '../../images/cover_retention.dart';
import '../../images/image_store.dart';
import '../../images/image_tasks.dart';
import '../../images/park_image.dart';
import '../kit/tokens.dart';
import '../theme.dart';

export '../kit/kit.dart';

/// 编号不参与翻译；已包含编号的标题不重复添加。
String workDisplayTitle(WorkItem item, String title) {
  final code = item.json['code'];
  return code is String &&
          code.isNotEmpty &&
          !title.toUpperCase().startsWith(code.toUpperCase())
      ? '$code · $title'
      : title;
}

/// Brand monogram for a source (favicons are .ico, which Flutter cannot decode; a monogram in the
/// brand color is crisper and more consistent anyway).
class SourceAvatar extends StatelessWidget {
  const SourceAvatar(
    this.sourceKey, {
    super.key,
    this.size = 36,
    this.fontWeight = FontWeight.w600,
  });
  final String sourceKey;
  final double size;
  final FontWeight fontWeight;

  static String monogram(String name) {
    final clean = name.replaceAll(RegExp(r'[^\w一-龥]'), '');
    if (clean.isEmpty) return '?';
    if (RegExp(r'^[一-龥]').hasMatch(clean)) return clean.substring(0, 1);
    final caps = RegExp(r'[A-Z]')
        .allMatches(clean)
        .map((m) => m.group(0))
        .join();
    return (caps.length >= 2
            ? caps.substring(0, 2)
            : clean.substring(0, clean.length >= 2 ? 2 : 1))
        .toUpperCase();
  }

  @override
  Widget build(BuildContext context) {
    final m = SourceManager.instance.manifest(sourceKey);
    final local = sourceKey == 'local';
    final c = context.colors;
    // The site's own color identifies it; a flat tile keeps it from competing with covers.
    final color = local ? c.surfaceContainerHighest : (m?.color ?? c.outline);
    final ink = ThemeData.estimateBrightnessForColor(color) == Brightness.dark
        ? Scrims.onScrim
        : Colors.black87;
    return Container(
      width: size,
      height: size,
      alignment: Alignment.center,
      padding: EdgeInsets.all(size * .16),
      decoration: BoxDecoration(
        color: color,
        borderRadius: BorderRadius.all(Radius.circular(size * .28)),
      ),
      child: local
          ? Icon(
              Icons.book_rounded,
              color: c.onSurfaceVariant,
              size: size * 0.5,
            )
          : FittedBox(
              child: Text(
                monogram(m?.name ?? sourceKey),
                style: context.text.labelLarge?.copyWith(
                  color: ink,
                  fontWeight: fontWeight,
                  height: 1,
                ),
              ),
            ),
    );
  }
}

/// Network/local cover image with fade-in, placeholder, error state and optional privacy blur.
/// 内存命中同步直通；滑动中磁盘命中经 CoverRevealGate 限流；网络/解密/BrowserMedia 仍等停手。
class CoverImage extends StatefulWidget {
  const CoverImage({
    super.key,
    required this.source,
    required this.url,
    this.fit = BoxFit.cover,
    this.radius = Radii.sm,
    this.blur,
    this.sourceBlurred = false,
    this.title = '',
    this.mediaKind,
    this.onReady,
    this.decodeSize,
  });
  final String source;
  final String url;
  final BoxFit fit;
  final double radius;
  final bool? blur;

  /// 原站受限图片的模糊效果不能被用户的封面隐私设置关闭。
  final bool sourceBlurred;
  final String title;
  final MediaKind? mediaKind;
  final VoidCallback? onReady;

  /// 父级已知逻辑像素尺寸时传入，跳过 LayoutBuilder。
  final Size? decodeSize;

  @override
  State<CoverImage> createState() => _CoverImageState();
}

class _CoverImageState extends State<CoverImage> {
  bool _loadAllowed = false;
  bool _hasDisplayed = false;
  bool _pressureListening = false;
  bool _decideScheduled = false;
  ImageProvider? _pendingProvider;
  bool _unloadScheduled = false;
  ImageProvider? _pinnedProvider;
  ImageProvider? _layoutProvider;
  Size? _layoutLogicalSize;
  bool _probed = false;
  bool _heavyFetch = false;
  bool _probedDiskHit = false;

  @override
  void didUpdateWidget(covariant CoverImage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.source != widget.source || oldWidget.url != widget.url) {
      _unpinCurrent();
      _loadAllowed = false;
      _hasDisplayed = false;
      _pendingProvider = null;
      _layoutProvider = null;
      _layoutLogicalSize = null;
      _probed = false;
      _heavyFetch = false;
      _probedDiskHit = false;
      _stopPressureListen();
    }
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (!CoverRetention.retainOf(context)) {
      _scheduleUnload();
    }
  }

  void _scheduleUnload() {
    if (!_loadAllowed || _unloadScheduled) return;
    _unloadScheduled = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _unloadScheduled = false;
      if (!mounted || CoverRetention.retainOf(context)) return;
      _unloadCover();
    });
  }

  void _unloadCover() {
    // 远 tab 卸 widget 并释放 pin，但不清 ImageCache：
    // 回到邻接/当前分类仍可由 ImageCache LRU 命中，同时避免钉扎长期占内存。
    _stopPressureListen();
    _unpinCurrent();
    if (_loadAllowed) {
      setState(() => _loadAllowed = false);
    } else {
      _loadAllowed = false;
    }
  }

  void _unpinCurrent() {
    final pinned = _pinnedProvider;
    if (pinned == null) return;
    CoverDecodedCache.unpin(pinned);
    _pinnedProvider = null;
  }

  void _pinDisplayed(ImageProvider provider) {
    if (identical(_pinnedProvider, provider)) return;
    _unpinCurrent();
    CoverDecodedCache.pin(provider, createLocalImageConfiguration(context));
    _pinnedProvider = provider;
  }

  @override
  void dispose() {
    _stopPressureListen();
    // 1.7.166：钉扎改全局 LRU，dispose 不再 unpin，滑回可直接命中已解码图。
    _pinnedProvider = null;
    super.dispose();
  }

  void _notifyReady() {
    final callback = widget.onReady;
    if (callback != null) {
      WidgetsBinding.instance.addPostFrameCallback((_) => callback());
    }
  }

  void _stopPressureListen() {
    if (!_pressureListening) return;
    ImageScrollPressure.listenable.removeListener(_onPressureChanged);
    _pressureListening = false;
  }

  void _ensurePressureListen() {
    if (_pressureListening || _loadAllowed) return;
    ImageScrollPressure.listenable.addListener(_onPressureChanged);
    _pressureListening = true;
  }

  void _onPressureChanged() {
    if (_loadAllowed || !mounted) {
      _stopPressureListen();
      return;
    }
    if (ImageScrollPressure.active) return;
    final provider = _pendingProvider;
    if (provider == null) return;
    _queueDecide(provider);
  }

  void _queueDecide(ImageProvider provider) {
    _pendingProvider = provider;
    if (_loadAllowed || _decideScheduled) return;
    _decideScheduled = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _decideScheduled = false;
      if (!mounted || _loadAllowed) return;
      unawaited(_decide(provider));
    });
  }

  /// 同步查 ImageCache：key 必须是 ImageCache 实际用的 obtainKey 结果。
  bool _memoryHitSync(ImageProvider provider) {
    Object? key;
    var resolvedSync = false;
    try {
      final future = provider.obtainKey(createLocalImageConfiguration(context));
      // SynchronousFuture 的 then 会同步赋值；异步 key 则本帧不直通。
      future.then((resolved) {
        key = resolved;
        resolvedSync = true;
      });
    } catch (_) {
      return false;
    }
    if (!resolvedSync || key == null) return false;
    final status = PaintingBinding.instance.imageCache.statusForKey(key!);
    return status.keepAlive || (status.live && !status.pending);
  }

  bool _coverNeedsHeavyFetch() {
    final park = ParkImage.url(widget.source, widget.url);
    if (park.decryption != null) return true;
    final manifest = SourceManager.instance.manifest(widget.source);
    return manifest?.json['imageNetwork'] != null;
  }

  Future<bool> _plainDiskHit() async {
    if (widget.url.isEmpty) return false;
    final park = ParkImage.url(widget.source, widget.url);
    if (park.localPath != null) return true;
    if (park.decryption != null) return false;
    return ImageStore.instance.existsOnDisk(
      park.identity,
      partition: widget.source,
    );
  }

  Future<void> _decide(ImageProvider provider) async {
    if (!mounted || _loadAllowed) return;
    // Probe cache status and disk/heavy-fetch state once per cover; waiting
    // for the scroll quota must not repeat async IO every frame.
    if (!_probed) {
      try {
        final status = await provider.obtainCacheStatus(
          configuration: createLocalImageConfiguration(context),
        );
        if (!mounted || _loadAllowed) return;
        if (status != null &&
            (status.keepAlive || (status.live && !status.pending))) {
          _probed = true;
          _stopPressureListen();
          setState(() => _loadAllowed = true);
          return;
        }
      } catch (_) {
        // 缓存查询失败时按未命中处理。
      }
      if (!mounted || _loadAllowed) return;
      _heavyFetch = _coverNeedsHeavyFetch();
      _probedDiskHit = _heavyFetch ? false : await _plainDiskHitCheck();
      if (!mounted || _loadAllowed) return;
      _probed = true;
    }

    if (ImageScrollPressure.active) {
      // 滚动中：解密/浏览器抓取等重路径仍等停稳；普通封面允许少量可见优先加载，
      // 由 ImageScheduler 限制滚动期并发，滑走时取消。
      if (_heavyFetch) {
        _ensurePressureListen();
        return;
      }
      if (!_probedDiskHit) {
        // 网络封面尝试占用当前帧滚动配额；配额用完则等停稳再加载，避免逐帧重查磁盘。
        if (CoverRevealGate.tryClaim(allowWhileScrolling: true)) {
          _stopPressureListen();
          setState(() => _loadAllowed = true);
          return;
        }
        _ensurePressureListen();
        return;
      }
      if (CoverRevealGate.tryClaim(allowWhileScrolling: true)) {
        _stopPressureListen();
        setState(() => _loadAllowed = true);
        return;
      }
      _ensurePressureListen();
      CoverRevealGate.schedule(() {
        if (!mounted || _loadAllowed) return;
        unawaited(_decide(provider));
      }, allowWhileScrolling: true);
      return;
    }

    if (CoverRevealGate.tryClaim()) {
      _stopPressureListen();
      setState(() => _loadAllowed = true);
      return;
    }
    _ensurePressureListen();
    CoverRevealGate.schedule(() {
      if (!mounted || _loadAllowed) return;
      unawaited(_decide(provider));
    });
  }

  Future<bool> _plainDiskHitCheck() async {
    try {
      return await _plainDiskHit();
    } catch (_) {
      return false;
    }
  }

  ImageProvider _providerFor(BoxConstraints constraints, BuildContext context) {
    final ratio = MediaQuery.devicePixelRatioOf(context);
    // 隐私/源站模糊本身会抹掉细节，按较低分辨率解码可显著降低 GPU 模糊与纹理内存开销。
    final privacyBlur = widget.blur ?? AppSettings.instance.blurCovers;
    final blurred = widget.sourceBlurred || privacyBlur;
    final scale = blurred ? 0.55 : 1.0;
    final width = constraints.hasBoundedWidth && constraints.maxWidth > 0
        ? (constraints.maxWidth * ratio * scale).ceil()
        : null;
    final height = constraints.hasBoundedHeight && constraints.maxHeight > 0
        ? (constraints.maxHeight * ratio * scale).ceil()
        : null;
    // Pre-blur once in the decode pipeline (memory/GPU trade) so scrolling
    // covers no longer mount per-widget ImageFiltered layers.
    final sigma = blurred ? (privacyBlur ? 14.0 : 6.0) * ratio * scale : 0.0;
    final provider = ParkImage.url(widget.source, widget.url, blurSigma: sigma);
    if (width != null && height != null) {
      return CoverDecodeProvider(
        provider,
        Size(width.toDouble(), height.toDouble()),
        widget.fit,
      );
    }
    if (width == null && height == null) return provider;
    return ResizeImage(
      provider,
      width: width,
      height: height,
      policy: ResizeImagePolicy.fit,
    );
  }

  Widget _placeholder(ColorScheme c, IconData icon) => Center(
    child: Icon(icon, color: c.onSurfaceVariant.withValues(alpha: 0.4)),
  );

  @override
  Widget build(BuildContext context) {
    final colors = context.colors;
    final kind =
        widget.mediaKind ??
        SourceManager.instance.manifest(widget.source)?.kind;
    Widget child;
    if (widget.url.isEmpty) {
      _notifyReady();
      child = _placeholder(colors, switch (kind) {
        MediaKind.novel || MediaKind.comic => Icons.menu_book_rounded,
        MediaKind.voice => Icons.headphones_rounded,
        MediaKind.game => Icons.sports_esports_rounded,
        MediaKind.video => Icons.movie_outlined,
        MediaKind.article => Icons.article_outlined,
        _ => Icons.collections_bookmark_outlined,
      });
    } else {
      final retain = CoverRetention.retainOf(context);
      if (!retain) {
        if (_loadAllowed) _scheduleUnload();
        child = _placeholder(colors, switch (kind) {
          MediaKind.novel || MediaKind.comic => Icons.menu_book_rounded,
          MediaKind.voice => Icons.headphones_rounded,
          MediaKind.game => Icons.sports_esports_rounded,
          MediaKind.video => Icons.movie_outlined,
          MediaKind.article => Icons.article_outlined,
          _ => Icons.collections_bookmark_outlined,
        });
      } else {
        Widget buildCover(BoxConstraints constraints) {
          final logical = Size(
            constraints.hasBoundedWidth ? constraints.maxWidth : 0,
            constraints.hasBoundedHeight ? constraints.maxHeight : 0,
          );
          final ImageProvider provider;
          if (_layoutProvider != null && _layoutLogicalSize == logical) {
            provider = _layoutProvider!;
          } else {
            provider = _providerFor(constraints, context);
            _layoutProvider = provider;
            _layoutLogicalSize = logical;
          }
          if (!_loadAllowed) {
            // 曾显示过的封面回流时直接允许加载（缓存未 evict），避免再走占位→RevealGate。
            if (_hasDisplayed) {
              _loadAllowed = true;
              _stopPressureListen();
            } else if (_memoryHitSync(provider)) {
              // 内存已命中：同步直通，跳过占位与异步 decide 的 1～2 帧延迟。
              _loadAllowed = true;
              _stopPressureListen();
            } else {
              _queueDecide(provider);
              return _placeholder(colors, switch (kind) {
                MediaKind.novel || MediaKind.comic => Icons.menu_book_rounded,
                MediaKind.voice => Icons.headphones_rounded,
                MediaKind.game => Icons.sports_esports_rounded,
                MediaKind.video => Icons.movie_outlined,
                MediaKind.article => Icons.article_outlined,
                _ => Icons.collections_bookmark_outlined,
              });
            }
          }
          return Image(
            image: provider,
            fit: widget.fit,
            gaplessPlayback: true,
            filterQuality: FilterQuality.low,
            frameBuilder: (context, child, frame, sync) {
              if (sync || frame != null) {
                _hasDisplayed = true;
                _pinDisplayed(provider);
                _notifyReady();
              }
              // 分帧上屏时跳过批量 AnimatedOpacity，避免停稳后一页同时淡入抢帧。
              return child;
            },
            errorBuilder: (_, _, _) {
              _notifyReady();
              return _placeholder(colors, Icons.broken_image_outlined);
            },
          );
        }

        final fixed = widget.decodeSize;
        if (fixed != null && fixed.width > 0 && fixed.height > 0) {
          child = buildCover(BoxConstraints.tight(fixed));
        } else {
          child = LayoutBuilder(
            builder: (context, constraints) => buildCover(constraints),
          );
        }
        final image = child;
        // 隐私模糊已在解码管线中生成，避免每个封面常挂 ImageFiltered 离屏层。
        child = image;
      }
    }
    final radius = BorderRadius.all(Radius.circular(widget.radius));
    // 单层超椭圆圆角：装饰色+细边框+裁剪合并，去掉额外 ClipRRect。
    // RepaintBoundary：已 paint 的封面在滑动中复用光栅层，减少每帧重绘。
    return RepaintBoundary(
      child: Container(
        decoration: ShapeDecoration(
          color: colors.surfaceContainerHigh,
          shape: RoundedSuperellipseBorder(
            borderRadius: radius,
            side: BorderSide(
              color: colors.onSurface.withValues(alpha: .08),
              width: .5,
            ),
          ),
        ),
        clipBehavior: Clip.antiAlias,
        child: child,
      ),
    );
  }
}

/// Decode enough pixels for the actual fit without enlarging the original.
/// A wide image filling a tall cover needs its height, not just its width.
class CoverDecodeProvider extends ImageProvider<CoverDecodeProvider> {
  const CoverDecodeProvider(this.image, this.size, this.fit);
  final ParkImage image;
  final Size size;
  final BoxFit fit;

  @override
  Future<CoverDecodeProvider> obtainKey(ImageConfiguration configuration) =>
      SynchronousFuture(this);

  @override
  ImageStreamCompleter loadImage(
    CoverDecodeProvider key,
    ImageDecoderCallback decode,
  ) {
    final completer = image.loadImage(
      image,
      (buffer, {getTargetSize}) => decode(
        buffer,
        getTargetSize: (width, height) {
          final fitted = applyBoxFit(
            fit,
            Size(width.toDouble(), height.toDouble()),
            size,
          );
          final scale = math.min(
            1.0,
            math.max(
              fitted.destination.width / fitted.source.width,
              fitted.destination.height / fitted.source.height,
            ),
          );
          return TargetImageSize(
            width: (width * scale).round().clamp(1, width),
            height: (height * scale).round().clamp(1, height),
          );
        },
      ),
    );
    completer.addEphemeralErrorListener((error, stack) {
      scheduleMicrotask(() => PaintingBinding.instance.imageCache.evict(key));
    });
    return completer;
  }

  @override
  bool operator ==(Object other) =>
      other is CoverDecodeProvider &&
      image == other.image &&
      size == other.size &&
      fit == other.fit;

  @override
  int get hashCode => Object.hash(image, size, fit);
}

/// 普通加载只显示转圈，避免在已有内容上重复叠加状态文案。
class LoadingIndicator extends StatelessWidget {
  const LoadingIndicator({
    super.key,
    this.padding = const EdgeInsets.all(20),
    this.color,
  });
  final EdgeInsets padding;
  final Color? color;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: padding,
      child: Row(
        mainAxisAlignment: MainAxisAlignment.center,
        children: [
          SizedBox(
            width: 20,
            height: 20,
            child: CircularProgressIndicator(strokeWidth: 2.4, color: color),
          ),
        ],
      ),
    );
  }
}

/// Shimmer skeleton block.
class Skeleton extends StatefulWidget {
  const Skeleton({super.key, this.width, this.height, this.radius = Radii.sm});
  final double? width;
  final double? height;
  final double radius;

  @override
  State<Skeleton> createState() => _SkeletonState();
}

class _SkeletonState extends State<Skeleton> {
  bool _animating = false;

  bool get _disabled =>
      PlatformCapabilities.desktop || MediaQuery.disableAnimationsOf(context);

  void _syncAnimation() {
    final disabled = _disabled;
    if (disabled && _animating) {
      _animating = false;
      _SkeletonClock.detach();
    } else if (!disabled && !_animating) {
      _animating = true;
      _SkeletonClock.attach();
    }
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _syncAnimation();
  }

  @override
  void dispose() {
    if (_animating) {
      _animating = false;
      _SkeletonClock.detach();
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final base = context.colors.surfaceContainerHigh;
    final hi = context.colors.surfaceContainerHighest;
    final radius = BorderRadius.all(Radius.circular(widget.radius));
    // 桌面/减少动画下保持静态占位，避免逐帧流光。
    if (_disabled) {
      return Container(
        width: widget.width,
        height: widget.height,
        decoration: ShapeDecoration(
          color: base,
          shape: RoundedSuperellipseBorder(borderRadius: radius),
        ),
      );
    }
    // 共享时钟与降级信号直接驱动 CustomPainter 重绘，不再通过 setState
    // 响应性能治理，避免卡顿后二次触发布局重建。
    return CustomPaint(
      painter: _SkeletonPainter(
        base: base,
        highlight: hi,
        radius: widget.radius,
      ),
      child: SizedBox(width: widget.width, height: widget.height),
    );
  }
}

class _SkeletonPainter extends CustomPainter {
  _SkeletonPainter({
    required this.base,
    required this.highlight,
    required this.radius,
  }) : super(
         repaint: Listenable.merge([
           _SkeletonClock.value,
           PerformanceGovernor.instance,
         ]),
       );

  final Color base;
  final Color highlight;
  final double radius;
  Size? _cachedSize;
  Path? _cachedPath;
  Shader? _cachedShader;

  void _prepare(Size size) {
    if (_cachedSize == size && _cachedPath != null) return;
    _cachedSize = size;
    final rect = Offset.zero & size;
    _cachedPath = RoundedSuperellipseBorder(
      borderRadius: BorderRadius.all(Radius.circular(radius)),
    ).getOuterPath(rect, textDirection: TextDirection.ltr);
    _cachedShader = LinearGradient(
      begin: Alignment.centerLeft,
      end: Alignment.centerRight,
      colors: [base, highlight, base],
      stops: const [0.2, 0.5, 0.8],
    ).createShader(rect);
  }

  @override
  void paint(Canvas canvas, Size size) {
    if (size.isEmpty) return;
    _prepare(size);
    final path = _cachedPath!;
    if (PerformanceGovernor.instance.reducedEffects) {
      canvas.drawPath(path, Paint()..color = base);
      return;
    }
    final phase = _SkeletonClock.value.value;
    canvas.save();
    canvas.clipPath(path);
    // Shift the cached gradient instead of allocating a new shader each frame.
    final shift = (phase - .5) * size.width * 1.6;
    canvas.translate(shift, 0);
    canvas.drawRect(
      Rect.fromLTWH(-size.width, 0, size.width * 3, size.height),
      Paint()..shader = _cachedShader!,
    );
    canvas.restore();
  }

  @override
  bool shouldRepaint(_SkeletonPainter oldDelegate) =>
      base != oldDelegate.base ||
      highlight != oldDelegate.highlight ||
      radius != oldDelegate.radius;
}

/// 所有骨架屏共享一个约 20fps 的 ticker，滚动/降级期间不再每帧重绘。
class _SkeletonClock {
  static final ValueNotifier<double> value = ValueNotifier<double>(0);
  static Ticker? _ticker;
  static int _users = 0;
  static int _lastBucket = -1;

  static void attach() {
    _users++;
    if (_ticker?.isActive == true) return;
    _ticker ??= Ticker(_onTick);
    _ticker!.start();
  }

  static void detach() {
    if (_users > 0) _users--;
    if (_users == 0) {
      _ticker?.stop();
      _ticker?.dispose();
      _ticker = null;
      _lastBucket = -1;
      value.value = 0;
    }
  }

  static void _onTick(Duration elapsed) {
    // ~20fps quantized shimmer avoids per-vsync repaint during idle loading
    // while keeping the loading state visible; governor only dims animation.
    final bucket = elapsed.inMilliseconds ~/ 50;
    if (bucket == _lastBucket) return;
    _lastBucket = bucket;
    if (PerformanceGovernor.instance.reducedEffects) return;
    value.value = (elapsed.inMilliseconds % 1200) / 1200;
  }
}

/// Adaptive column count for cover grids.
int gridColumnsFor(BuildContext context, double width) {
  final fixed = AppSettings.instance.gridColumns;
  if (fixed > 0) return fixed;
  final scale = MediaQuery.textScalerOf(context).scale(14) / 14;
  width /= scale.clamp(1, 1.5);
  if (width >= 1200) return 7;
  if (width >= 900) return 5;
  if (width >= 600) return 4;
  if (width >= 360) return 3;
  return 2;
}

extension SourceErrorX on Object {
  SourceError get asSourceError => this is SourceError
      ? this as SourceError
      : SourceError('UNKNOWN', toString());
}

MediaKind kindOf(WorkItem item) => SourceManager.instance.kindOf(item);
