import 'dart:async';
import 'dart:io';
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:path/path.dart' as p;

import '../../core/host_theme.dart';
import '../../core/storage.dart';
import '../miuix/miuix.dart';

/// Host HolyVideo `CatalogWashTone`: page wash behind catalog/settings content.
/// Light: cool edges + warm middle; dark: deep blue edges + violet middle.
abstract final class CatalogWashTone {
  static const Color darkEdge = Color(0xFF152033);
  static const Color darkMiddle = Color(0xFF2A2438);
  static const Color lightEdge = Color(0xFFC5D9EE);
  static const Color lightMiddle = Color(0xFFF7F4EE);

  static Color edge(bool dark) => dark ? darkEdge : lightEdge;
  static Color middle(bool dark) => dark ? darkMiddle : lightMiddle;

  static List<Color> gradient(bool dark) => [
    edge(dark),
    middle(dark),
    edge(dark),
  ];
}

/// Published catalog wash state for pages and transition surfaces.
///
/// [washSnapshot] is a cheap raster copy of the fully rendered glass wash,
/// used by tab/route transitions so transparent pages can cover the pages
/// underneath without rebuilding the full-page glass shader every switch.
class CatalogWashScope extends InheritedWidget {
  const CatalogWashScope({
    super.key,
    required this.backdrop,
    required this.washSnapshot,
    required this.glassActive,
    required this.dark,
    required this.backgroundPath,
    required this.photoOpacity,
    required super.child,
  });

  final MiuixBackdrop? backdrop;
  final ui.Image? washSnapshot;
  final bool glassActive;
  final bool dark;
  final String? backgroundPath;
  final double photoOpacity;

  static CatalogWashScope? maybeOf(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<CatalogWashScope>();

  @override
  bool updateShouldNotify(CatalogWashScope oldWidget) =>
      !identical(backdrop, oldWidget.backdrop) ||
      !identical(washSnapshot, oldWidget.washSnapshot) ||
      glassActive != oldWidget.glassActive ||
      dark != oldWidget.dark ||
      backgroundPath != oldWidget.backgroundPath ||
      photoOpacity != oldWidget.photoOpacity;
}

/// Stable catalog wash sampling for glass panels.
///
/// Miuix's glass texture cache is keyed by the panel's global origin. Scrolling
/// chips/cards would rebuild that offscreen texture every frame, so this
/// backdrop maps each surface onto the wash center. The texture depends only
/// on the surface size and the captured wash, keeping scrolling smooth.
class _StableCatalogBackdrop extends MiuixBackdrop {
  _StableCatalogBackdrop(this._source) {
    _source.addListener(_forward);
  }

  final MiuixLayerBackdrop _source;

  void _forward() => notifyListeners();

  @override
  bool get isCoordinatesDependent => false;

  @override
  ui.Image? get snapshot => _source.snapshot;

  @override
  Offset? get globalOffset => _source.globalOffset;

  @override
  double get pixelRatio => _source.pixelRatio;

  @override
  bool get hasContent => _source.hasContent;

  @override
  Object? cacheKey(Offset surfaceGlobalOrigin) =>
      (snapshot, pixelRatio, hasContent);

  @override
  void paintBackdrop(
    Canvas canvas,
    Offset surfaceGlobalOrigin,
    Size surfaceSize,
    double padding,
  ) {
    final image = snapshot;
    final offset = globalOffset;
    if (image == null || offset == null) return;
    final logical = Size(image.width / pixelRatio, image.height / pixelRatio);
    final centerGlobal = offset + Offset(logical.width / 2, logical.height / 2);
    final sampleOrigin =
        centerGlobal - Offset(surfaceSize.width / 2, surfaceSize.height / 2);
    _source.paintBackdrop(canvas, sampleOrigin, surfaceSize, padding);
  }

  @override
  void dispose() {
    _source.removeListener(_forward);
    super.dispose();
  }
}

/// Raw host-compatible wash artwork: CatalogWash gradient, optionally with the
/// host's custom `catalog-background.jpg` at the host opacity.
class _CatalogWashArtwork extends StatelessWidget {
  const _CatalogWashArtwork({
    required this.dark,
    this.backgroundPath,
    this.photoOpacity = 1,
  });

  final bool dark;
  final String? backgroundPath;
  final double photoOpacity;

  @override
  Widget build(BuildContext context) {
    final path = backgroundPath;
    final photo = photoOpacity.clamp(0.0, 1.0);
    return RepaintBoundary(
      child: Stack(
        fit: StackFit.expand,
        children: [
          DecoratedBox(
            decoration: BoxDecoration(
              gradient: LinearGradient(
                begin: Alignment.topCenter,
                end: Alignment.bottomCenter,
                colors: CatalogWashTone.gradient(dark),
                stops: const [0.0, 0.5, 1.0],
              ),
            ),
            child: const SizedBox.expand(),
          ),
          if (path != null && photo > 0)
            Positioned.fill(
              child: IgnorePointer(
                child: Opacity(
                  opacity: photo,
                  child: _WashBackgroundImage(path: path),
                ),
              ),
            ),
        ],
      ),
    );
  }
}

/// Decodes the picked catalog background at the display resolution only.
class _WashBackgroundImage extends StatelessWidget {
  const _WashBackgroundImage({required this.path});

  final String path;

  @override
  Widget build(BuildContext context) {
    final size = MediaQuery.maybeSizeOf(context);
    final dpr = MediaQuery.maybeDevicePixelRatioOf(context) ?? 1.0;
    final file = File(path);
    final ImageProvider provider;
    if (size != null && size.width > 0 && size.height > 0) {
      provider = ResizeImage(
        FileImage(file),
        width: (size.width * dpr).clamp(1, 4096).round(),
        height: (size.height * dpr).clamp(1, 4096).round(),
        policy: ResizeImagePolicy.fit,
        allowUpscaling: false,
      );
    } else {
      provider = FileImage(file);
    }
    return Image(
      image: provider,
      fit: BoxFit.cover,
      gaplessPlayback: true,
      filterQuality: FilterQuality.medium,
      errorBuilder: (_, _, _) => const SizedBox.shrink(),
    );
  }
}

/// Host `catalogPageGlass`: full-page Miuix glass over the fixed wash.
///
/// The wash stays as the backdrop recording; this layer only adds the host's
/// Miuix glass shading/refraction and never samples scroll content. Fill is
/// transparent so the raw wash remains visible until the backdrop is captured.
class _FullPageGlass extends StatelessWidget {
  const _FullPageGlass({required this.backdrop, required this.dark});

  final MiuixBackdrop backdrop;
  final bool dark;

  @override
  Widget build(BuildContext context) => MiuixGlassPanel(
    backdrop: backdrop,
    style: MiuixGlassStyles.forTheme(dark),
    shape: const MiuixGlassShape(cornerRadius: 0),
    shadow: null,
    shading: true,
    fill: Colors.transparent,
    child: const SizedBox.expand(),
  );
}

/// Root host wash: captures the fixed wash, applies the host page glass, and
/// publishes a resolved snapshot for fast transition covers.
class CatalogWashHost extends StatefulWidget {
  const CatalogWashHost({super.key, required this.child});

  final Widget child;

  @override
  State<CatalogWashHost> createState() => _CatalogWashHostState();
}

class _CatalogWashHostState extends State<CatalogWashHost> {
  final GlobalKey _layerKey = GlobalKey();
  final MiuixLayerBackdrop _capture = MiuixLayerBackdrop();
  late final _StableCatalogBackdrop _stable = _StableCatalogBackdrop(_capture);

  ui.Image? _washSnapshot;
  Object? _sourceKey;
  Object? _capturedSourceKey;
  bool _captureFresh = false;
  bool _shaderSettled = false;
  bool _snapshotScheduled = false;

  bool _glassActive = true;
  String? _backgroundPath;
  bool _loadingBackground = false;
  int _backgroundGeneration = 0;

  @override
  void initState() {
    super.initState();
    _shaderSettled = MiuixGlassRendering.isLoaded;
    _capture.addListener(_onBackdropChanged);
    unawaited(
      MiuixGlassRendering.load().whenComplete(() {
        if (!mounted) return;
        _shaderSettled = true;
        _scheduleSnapshot();
      }),
    );
    _syncBackground();
  }

  @override
  void didUpdateWidget(covariant CatalogWashHost oldWidget) {
    super.didUpdateWidget(oldWidget);
    _syncBackground();
  }

  @override
  void dispose() {
    _backgroundGeneration++;
    _capture.removeListener(_onBackdropChanged);
    _stable.dispose();
    _capture.dispose();
    _washSnapshot?.dispose();
    super.dispose();
  }

  void _onBackdropChanged() {
    if (!mounted || _sourceKey == null) return;
    _captureFresh = true;
    _scheduleSnapshot();
  }

  /// Host stores its picked background in the app's `filesDir`; LeePark shares
  /// the same application sandbox and reads the exact file the host renders.
  void _syncBackground() {
    final want = HostTheme.current?.customBackground == true;
    if (!want) {
      _backgroundGeneration++;
      _loadingBackground = false;
      // Called from initState/didUpdateWidget; the following build reads it.
      _backgroundPath = null;
      return;
    }
    if (_loadingBackground) return;
    _loadingBackground = true;
    final generation = ++_backgroundGeneration;
    unawaited(() async {
      String? path;
      try {
        final file = File(
          p.join(AppPaths.data.parent.path, 'catalog-background.jpg'),
        );
        if (await file.exists() && await file.length() > 0) path = file.path;
      } catch (_) {
        // Host background is optional; tests and standalone builds keep the wash.
      }
      if (!mounted || generation != _backgroundGeneration) return;
      _loadingBackground = false;
      if (path != _backgroundPath) {
        setState(() => _backgroundPath = path);
      }
    }());
  }

  void _scheduleSnapshot() {
    if (_snapshotScheduled || !mounted) return;
    _snapshotScheduled = true;
    // Wait two stable frames after a theme/size/background change so the
    // synchronous snapshot never competes with the rebuild that triggered it.
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) {
        _snapshotScheduled = false;
        return;
      }
      WidgetsBinding.instance.addPostFrameCallback((_) {
        _snapshotScheduled = false;
        _takeSnapshot();
      });
      // 第二帧必须自己排队，不能等下一次用户交互/转场帧才补拍快照。
      WidgetsBinding.instance.ensureVisualUpdate();
    });
    WidgetsBinding.instance.ensureVisualUpdate();
  }

  void _takeSnapshot() {
    if (!mounted) return;
    final sourceKey = _sourceKey;
    if (sourceKey == null || _capturedSourceKey == sourceKey) return;
    // Wait for a fresh backdrop capture and, when active, loaded glass
    // shaders so the cached surface matches the live glass exactly.
    if (!_captureFresh || _capture.snapshot == null) return;
    if (_glassActive && !_shaderSettled) return;
    final boundary = _layerKey.currentContext?.findRenderObject();
    if (boundary is! RenderRepaintBoundary || !boundary.hasSize) return;
    ui.Image image;
    try {
      final ratio = math.min(
        MediaQuery.maybeDevicePixelRatioOf(context) ?? 1.0,
        2.0,
      );
      image = boundary.toImageSync(pixelRatio: ratio);
    } catch (_) {
      return;
    }
    if (!mounted) {
      image.dispose();
      return;
    }
    final old = _washSnapshot;
    setState(() {
      _washSnapshot = image;
      _capturedSourceKey = sourceKey;
    });
    if (old != null) {
      // Let replicas bind the new image before releasing the old texture.
      WidgetsBinding.instance.addPostFrameCallback((_) => old.dispose());
    }
  }

  @override
  Widget build(BuildContext context) {
    final dark = Theme.of(context).brightness == Brightness.dark;
    final host = HostTheme.current;
    final custom = host?.customBackground == true;
    final path = custom ? _backgroundPath : null;
    final photo = ((host?.backgroundOpacity ?? 100).clamp(0, 100)) / 100.0;
    final size = MediaQuery.maybeSizeOf(context);
    // Host paints the picked background as a bare wash (no page glass); the
    // built-in gradient uses the full-page glass shader.
    final glassActive = !custom;
    _glassActive = glassActive;
    _backgroundPath = path;
    final sourceKey = (dark, glassActive, path, photo, size);
    if (_sourceKey != sourceKey) {
      _sourceKey = sourceKey;
      _captureFresh = false;
    }
    final haveSnapshot =
        _washSnapshot != null && _capturedSourceKey == sourceKey;
    if (glassActive && !haveSnapshot) _scheduleSnapshot();

    Widget background;
    if (!glassActive) {
      // Bare custom photo/gradient (host custom background path): draw the
      // artwork directly at full resolution; no glass capture is needed.
      background = _CatalogWashArtwork(
        dark: dark,
        backgroundPath: path,
        photoOpacity: photo,
      );
    } else if (haveSnapshot) {
      // Steady state: one textured quad instead of re-running the full-page
      // glass shaders and backdrop capture every frame.
      background = RepaintBoundary(
        child: SizedBox.expand(
          child: RawImage(
            image: _washSnapshot,
            fit: BoxFit.cover,
            alignment: Alignment.center,
            filterQuality: FilterQuality.low,
          ),
        ),
      );
    } else {
      final artwork = _CatalogWashArtwork(
        dark: dark,
        backgroundPath: path,
        photoOpacity: photo,
      );
      background = RepaintBoundary(
        key: _layerKey,
        child: Stack(
          fit: StackFit.expand,
          clipBehavior: Clip.none,
          children: [
            Positioned.fill(
              child: MiuixLayerBackdropCapture(
                backdrop: _capture,
                // The wash is soft; 1x is enough for glass sampling and
                // keeps the full-screen snapshot small.
                pixelRatio: 1.0,
                child: artwork,
              ),
            ),
            if (glassActive)
              Positioned(
                left: -24,
                top: -24,
                right: -24,
                bottom: -24,
                child: IgnorePointer(
                  child: _FullPageGlass(backdrop: _stable, dark: dark),
                ),
              ),
          ],
        ),
      );
    }
    return CatalogWashScope(
      backdrop: glassActive ? _stable : null,
      washSnapshot: glassActive && haveSnapshot ? _washSnapshot : null,
      glassActive: glassActive,
      dark: dark,
      backgroundPath: path,
      photoOpacity: photo,
      child: Stack(
        fit: StackFit.expand,
        children: [
          Positioned.fill(child: background),
          Positioned.fill(child: widget.child),
        ],
      ),
    );
  }
}

/// Cheap opaque replica of the current root wash, used inside tab/route
/// transitions so sliding transparent pages never show content underneath.
class CatalogWashReplica extends StatelessWidget {
  const CatalogWashReplica({super.key});

  @override
  Widget build(BuildContext context) {
    final scope = CatalogWashScope.maybeOf(context);
    final snapshot = scope?.washSnapshot;
    if (snapshot != null) {
      return RepaintBoundary(
        child: SizedBox.expand(
          child: RawImage(
            image: snapshot,
            fit: BoxFit.cover,
            alignment: Alignment.center,
            filterQuality: FilterQuality.low,
          ),
        ),
      );
    }
    final dark =
        scope?.dark ?? (Theme.of(context).brightness == Brightness.dark);
    final artwork = _CatalogWashArtwork(
      dark: dark,
      backgroundPath: scope?.backgroundPath,
      photoOpacity: scope?.photoOpacity ?? 1,
    );
    final backdrop = scope?.backdrop;
    if (scope?.glassActive == true && backdrop != null) {
      // 快照尚未就绪（例如首帧/着色器仍在加载）时，用与根部相同的全页玻璃
      // 绘制，避免转场副本退化成未着色的裸渐变而造成跳色。
      return RepaintBoundary(
        child: Stack(
          fit: StackFit.expand,
          clipBehavior: Clip.none,
          children: [
            Positioned.fill(child: artwork),
            Positioned(
              left: -24,
              top: -24,
              right: -24,
              bottom: -24,
              child: IgnorePointer(
                child: _FullPageGlass(backdrop: backdrop, dark: dark),
              ),
            ),
          ],
        ),
      );
    }
    return artwork;
  }
}

/// Full-screen default wash matching host `CatalogWash` (without glass).
///
/// Kept for standalone previews/tests; the app root uses [CatalogWashHost].
class CatalogWashBackground extends StatelessWidget {
  const CatalogWashBackground({super.key});

  @override
  Widget build(BuildContext context) {
    final dark = Theme.of(context).brightness == Brightness.dark;
    return _CatalogWashArtwork(dark: dark);
  }
}
