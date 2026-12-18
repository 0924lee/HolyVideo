import 'dart:ui' as ui;

import 'package:flutter/material.dart';

import '../../core/performance_diagnostics.dart';
import '../miuix/miuix.dart';
import '../theme.dart';
import 'catalog_wash.dart';
import 'tokens.dart';

/// The three host glass materials used across LeePark.
///
/// - [card]: grouped content cards (settings groups, list panels, grid cards).
/// - [control]: chips, buttons and search fields.
/// - [overlay]: menus, sheets and dialogs that sit above page content.
enum HolyGlassVariant { card, control, overlay }

/// Host Miuix glass tokens shared by every glass surface.
///
/// Card values follow host `GlassCardDefaults`: 20dp corner radius, a thin
/// dark veil (white ~7.8%) and a ~55% light veil, with a low-contrast edge and
/// no extra drop shadow.
abstract final class HolyGlass {
  static bool _dark(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark;

  /// Translucent glass fill derived from a semantic [base] color.
  static Color fill(
    BuildContext context, {
    required Color base,
    HolyGlassVariant variant = HolyGlassVariant.control,
    double? alpha,
  }) {
    final dark = _dark(context);
    if (alpha != null) return base.withValues(alpha: alpha);
    switch (variant) {
      case HolyGlassVariant.card:
        // Host GlassCard: dark uses onSurfaceContainer (white 90%) at ~7.8%;
        // light uses surfaceContainer at ~54.9%.
        if (dark) return Colors.white.withValues(alpha: .078);
        return base.withValues(alpha: .549);
      case HolyGlassVariant.control:
        if (dark) {
          return Color.alphaBlend(
            Colors.white.withValues(alpha: .05),
            base.withValues(alpha: .42),
          );
        }
        return base.withValues(alpha: .74);
      case HolyGlassVariant.overlay:
        return base.withValues(alpha: dark ? .62 : .70);
    }
  }

  /// Subtle vertical sheen applied over the base fill.
  static LinearGradient sheenGradient(
    BuildContext context, {
    required Color base,
    bool selected = false,
  }) {
    final dark = _dark(context);
    final lift = dark ? (selected ? .10 : .06) : (selected ? .12 : .16);
    final top = Color.alphaBlend(Colors.white.withValues(alpha: lift), base);
    return LinearGradient(
      begin: Alignment.topCenter,
      end: Alignment.bottomCenter,
      colors: [top, base],
      stops: const [0.0, 1.0],
    );
  }

  static double sheenStrength(bool dark, HolyGlassVariant variant) {
    switch (variant) {
      case HolyGlassVariant.card:
        return dark ? .03 : .07;
      case HolyGlassVariant.control:
        return dark ? .04 : .10;
      case HolyGlassVariant.overlay:
        return dark ? .05 : .10;
    }
  }

  static double rimStrength(bool dark, HolyGlassVariant variant) {
    switch (variant) {
      case HolyGlassVariant.card:
        return dark ? .06 : .10;
      case HolyGlassVariant.control:
        return dark ? .08 : .14;
      case HolyGlassVariant.overlay:
        return dark ? .10 : .16;
    }
  }

  /// Thin highlight rim shared by glass shapes.
  static Color rimColor(BuildContext context, {bool strong = false}) {
    final dark = _dark(context);
    final light = dark ? (strong ? .16 : .10) : (strong ? .24 : .16);
    return Colors.white.withValues(alpha: light);
  }

  static List<BoxShadow> shadows(
    BuildContext context, {
    HolyGlassVariant variant = HolyGlassVariant.card,
  }) {
    final dark = _dark(context);
    switch (variant) {
      case HolyGlassVariant.control:
      case HolyGlassVariant.card:
        // Host GlassCard draws no floating drop shadow.
        return const [];
      case HolyGlassVariant.overlay:
        return [
          BoxShadow(
            color: Colors.black.withValues(alpha: dark ? .18 : .08),
            blurRadius: 16,
            offset: const Offset(0, 6),
          ),
        ];
    }
  }

  static MiuixGlassStroke glassStroke(bool dark, HolyGlassVariant variant) {
    final cardLike = variant == HolyGlassVariant.card;
    final light = dark ? (cardLike ? .08 : .12) : (cardLike ? .12 : .18);
    return MiuixGlassStroke(
      width: .7,
      bevel: 1.2,
      color: Colors.white.withValues(alpha: light * .5),
      primary: MiuixGlassStrokeLight(
        .2,
        .5,
        0,
        Colors.white.withValues(alpha: light),
      ),
      secondary: MiuixGlassStrokeLight(
        .6,
        .9,
        -.4,
        Colors.white.withValues(alpha: light * .35),
      ),
    );
  }
}

/// Shared real-time glass surface.
///
/// Cards and controls use the official `flutter_miuix` `MiuixGlassPanel`
/// material when the page wash backdrop is available (all app pages), with
/// host GlassCard tokens: 20dp radius, dark/light thin veil and low-contrast
/// edge. Floating overlays keep a live `BackdropFilter` so menus/sheets sample
/// the moving content behind them. The lightweight painter remains only as a
/// fallback when no backdrop exists (isolated previews/tests).
class HolyGlassSurface extends StatelessWidget {
  const HolyGlassSurface({
    super.key,
    required this.child,
    this.variant = HolyGlassVariant.control,
    this.shape = const MiuixSquircleBorder(cornerRadius: Radii.md),
    this.fillColor,
    this.fillAlpha,
    this.liveBlur = false,
    this.blurSigma = 24,
    this.shadows = true,
    this.clip = false,
  });

  final Widget child;
  final HolyGlassVariant variant;
  final ShapeBorder shape;

  /// Semantic base fill color; defaults to the Miuix `surfaceContainer`.
  final Color? fillColor;
  final double? fillAlpha;

  /// Blur the content behind this surface. Use only for floating/overlay layers.
  final bool liveBlur;
  final double blurSigma;
  final bool shadows;
  final bool clip;

  double _shapeRadius(BuildContext context) {
    final s = shape;
    if (s is MiuixSquircleBorder) return s.cornerRadius;
    if (s is StadiumBorder) return 9999;
    if (s is RoundedSuperellipseBorder) {
      final r = s.borderRadius.resolve(Directionality.of(context));
      return r.topLeft.x;
    }
    if (s is RoundedRectangleBorder) {
      final r = s.borderRadius.resolve(Directionality.of(context));
      return r.topLeft.x;
    }
    return Radii.md;
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final dark = theme.brightness == Brightness.dark;
    final base = fillColor ?? scheme.surfaceContainer;
    final fill = HolyGlass.fill(
      context,
      base: base,
      variant: variant,
      alpha: fillAlpha,
    );
    final shadowList = shadows
        ? HolyGlass.shadows(context, variant: variant)
        : const <BoxShadow>[];
    final backdrop = CatalogWashScope.maybeOf(context)?.backdrop;

    // Official flutter_miuix real-time glass material for every card/control
    // including items inside scrolling grids and horizontal shelves.
    if (!liveBlur && backdrop != null) {
      final radius = _shapeRadius(context);
      final panel = MiuixGlassPanel(
        backdrop: backdrop,
        style: MiuixGlassStyles.forTheme(dark),
        shape: MiuixGlassShape(cornerRadius: radius),
        tint: fill,
        fill: fill,
        stroke: HolyGlass.glassStroke(dark, variant),
        shadow: null,
        shading: true,
        child: child,
      );
      if (shadowList.isEmpty) return panel;
      return DecoratedBox(
        decoration: ShapeDecoration(
          shape: MiuixGlassShape(cornerRadius: radius),
          shadows: shadowList,
        ),
        child: panel,
      );
    }

    final painter = _HolyGlassFillPainter(
      shape: shape,
      fill: fill,
      sheen: HolyGlass.sheenStrength(dark, variant),
      rim: HolyGlass.rimStrength(dark, variant),
      textDirection: Directionality.of(context),
    );
    final blur = liveBlur && blurSigma > 0;

    if (!blur) {
      Widget painted = CustomPaint(painter: painter, child: child);
      if (clip) {
        painted = ClipPath(
          clipper: ShapeBorderClipper(shape: shape),
          child: painted,
        );
      }
      if (shadowList.isEmpty) return painted;
      return DecoratedBox(
        decoration: ShapeDecoration(shape: shape, shadows: shadowList),
        child: painted,
      );
    }

    final blurred = Stack(
      fit: StackFit.passthrough,
      children: [
        Positioned.fill(
          child: BackdropFilter(
            filter: ui.ImageFilter.blur(sigmaX: blurSigma, sigmaY: blurSigma),
            child: CustomPaint(painter: painter),
          ),
        ),
        child,
      ],
    );
    final clipped = ClipPath(
      clipper: ShapeBorderClipper(shape: shape),
      child: blurred,
    );
    if (shadowList.isEmpty) return clipped;
    return DecoratedBox(
      decoration: ShapeDecoration(shape: shape, shadows: shadowList),
      child: clipped,
    );
  }
}

class _HolyGlassFillPainter extends CustomPainter {
  const _HolyGlassFillPainter({
    required this.shape,
    required this.fill,
    required this.sheen,
    required this.rim,
    required this.textDirection,
  });

  final ShapeBorder shape;
  final Color fill;
  final double sheen;
  final double rim;
  final TextDirection textDirection;

  @override
  void paint(Canvas canvas, Size size) {
    if (size.isEmpty) return;
    final rect = Offset.zero & size;
    final path = shape.getOuterPath(rect, textDirection: textDirection);
    canvas.drawPath(path, Paint()..color = fill);
    canvas.save();
    canvas.clipPath(path);
    final sheenShader = LinearGradient(
      begin: Alignment.topCenter,
      end: Alignment.bottomCenter,
      colors: [
        Colors.white.withValues(alpha: sheen),
        Colors.white.withValues(alpha: 0),
      ],
      stops: const [0.0, 0.62],
    ).createShader(rect);
    canvas.drawRect(rect, Paint()..shader = sheenShader);
    canvas.restore();
    final inset = rect.deflate(.45);
    if (inset.width <= 0 || inset.height <= 0) return;
    final rimPath = shape.getOuterPath(inset, textDirection: textDirection);
    final rimShader = LinearGradient(
      begin: Alignment.topLeft,
      end: Alignment.bottomRight,
      colors: [
        Colors.white.withValues(alpha: rim),
        Colors.white.withValues(alpha: rim * 0.22),
      ],
    ).createShader(rect);
    canvas.drawPath(
      rimPath,
      Paint()
        ..shader = rimShader
        ..style = PaintingStyle.stroke
        ..strokeWidth = .7,
    );
  }

  @override
  bool shouldRepaint(covariant _HolyGlassFillPainter oldDelegate) =>
      oldDelegate.shape != shape ||
      oldDelegate.fill != fill ||
      oldDelegate.sheen != sheen ||
      oldDelegate.rim != rim ||
      oldDelegate.textDirection != textDirection;
}

/// 固定壳层上的局部毛玻璃：半透明底 + 背景模糊 + 细边缘。
class GlassSurface extends StatelessWidget {
  const GlassSurface({
    super.key,
    required this.child,
    this.edge = GlassEdge.none,
    this.sigma = 22,
    this.opacity,
    this.color,
    this.shape,
    this.shadow = true,
    this.minimal = false,
  });

  final Widget child;
  final GlassEdge edge;
  final double sigma;

  /// 覆盖默认半透明表面色；null 时按明暗主题取 surface。
  final double? opacity;

  /// 覆盖填充色（底栏用 surfaceContainer 对齐 HolyLiquid）。
  final Color? color;

  /// 非空时按形状裁剪（悬浮胶囊用）。
  final ShapeBorder? shape;

  /// 阴影画在裁剪外；嵌套透镜时应关掉，避免双影或被上层挡住。
  final bool shadow;

  /// 无 sheen/rim 的裸模糊面（宿主 BlurOnly 底栏）。
  final bool minimal;

  @override
  Widget build(BuildContext context) {
    final scheme = context.colors;
    final dark = Theme.of(context).brightness == Brightness.dark;
    final blur = MediaQuery.disableAnimationsOf(context) ? 0.0 : sigma;
    if (minimal) {
      final alpha = opacity ?? (dark ? 0.64 : 0.70);
      final fill = (color ?? scheme.surfaceContainer).withValues(alpha: alpha);
      final painted = shape != null
          ? ClipPath(
              clipper: ShapeBorderClipper(shape: shape!),
              child: ColoredBox(color: fill, child: child),
            )
          : ColoredBox(color: fill, child: child);
      if (blur <= 0) return painted;
      Widget blurred = BackdropFilter(
        filter: ui.ImageFilter.blur(sigmaX: blur, sigmaY: blur),
        child: painted,
      );
      if (shape != null) {
        blurred = ClipPath(
          clipper: ShapeBorderClipper(shape: shape!),
          child: blurred,
        );
      }
      return blurred;
    }
    if (shape != null) {
      return HolyGlassSurface(
        variant: HolyGlassVariant.control,
        shape: shape!,
        fillColor: color ?? scheme.surfaceContainer,
        fillAlpha: opacity ?? (dark ? 0.64 : 0.70),
        liveBlur: blur > 0,
        blurSigma: blur,
        shadows: shadow,
        clip: true,
        child: child,
      );
    }

    final alpha = opacity ?? (dark ? 0.64 : 0.70);
    final fill = (color ?? scheme.surfaceContainer).withValues(alpha: alpha);
    final border = HolyGlass.rimColor(context);
    final side = switch (edge) {
      GlassEdge.top => Border(top: BorderSide(color: border, width: 0.5)),
      GlassEdge.bottom => Border(bottom: BorderSide(color: border, width: 0.5)),
      GlassEdge.none => null,
    };
    final painted = DecoratedBox(
      decoration: BoxDecoration(color: fill, border: side),
      child: child,
    );
    if (blur <= 0) return painted;
    return ClipRect(
      child: BackdropFilter(
        filter: ui.ImageFilter.blur(sigmaX: blur, sigmaY: blur),
        child: painted,
      ),
    );
  }
}

enum GlassEdge { none, top, bottom }

/// 悬浮底栏液态玻璃：边缘折射带 + blur(4) + 薄 tint；不支持时回落 [GlassSurface]。
class LiquidGlassSurface extends StatefulWidget {
  const LiquidGlassSurface({
    super.key,
    required this.child,
    required this.shape,
    this.enabled = true,
    this.sigma = 4,
    this.fillOpacity,
    this.tint,
    this.refract,
    this.rim,
    this.sheen,
    this.rimAlpha,
    this.shadow = false,
    this.highlight = true,
    this.lightDirection = const Offset(0, -1),
  });

  final Widget child;
  final ShapeBorder shape;
  final bool enabled;
  final double sigma;
  final double? fillOpacity;

  /// 覆盖着色（HolyLiquid 用 surfaceContainer；默认 surface）。
  final Color? tint;

  /// 覆盖默认折射强度（0..1）。
  final double? refract;

  /// 覆盖默认边缘高光（0..1）。
  final double? rim;

  /// 顶部白色 sheen 强度（0..1）；默认关闭以对齐宿主。
  final double? sheen;

  /// 细边高光不透明度；对齐 EdgeStroke white@0.12。
  final double? rimAlpha;

  /// 阴影画在裁剪外；宿主胶囊默认无阴影。
  final bool shadow;

  /// 方向性细边光开关。
  final bool highlight;

  /// 重力/方向光在表面上的入射方向（归一化前的 x/y）。
  final Offset lightDirection;

  @override
  State<LiquidGlassSurface> createState() => _LiquidGlassSurfaceState();
}

class _LiquidGlassSurfaceState extends State<LiquidGlassSurface> {
  static ui.FragmentProgram? _program;
  static Future<ui.FragmentProgram>? _loading;
  static bool _failed = false;

  ui.FragmentShader? _shader;

  @override
  void initState() {
    super.initState();
    _ensureProgram();
  }

  @override
  void dispose() {
    _shader?.dispose();
    super.dispose();
  }

  Future<void> _ensureProgram() async {
    if (!widget.enabled || _failed) return;
    if (!ui.ImageFilter.isShaderFilterSupported) {
      _failed = true;
      return;
    }
    try {
      _loading ??= ui.FragmentProgram.fromAsset(
        'shaders/nav_liquid_glass.frag',
      );
      _program ??= await _loading;
      if (!mounted) return;
      PerformanceDiagnostics.countGlassShaderSwitch();
      setState(() {
        _shader?.dispose();
        _shader = _program!.fragmentShader();
      });
    } catch (_) {
      _failed = true;
      _loading = null;
      if (mounted) setState(() {});
    }
  }

  @override
  Widget build(BuildContext context) {
    if (!widget.enabled ||
        _failed ||
        _shader == null ||
        !ui.ImageFilter.isShaderFilterSupported ||
        MediaQuery.disableAnimationsOf(context)) {
      return GlassSurface(
        shape: widget.shape,
        sigma: widget.sigma,
        opacity: widget.fillOpacity ?? .40,
        color: widget.tint ?? context.colors.surfaceContainer,
        shadow: widget.shadow,
        minimal: true,
        child: widget.child,
      );
    }

    final scheme = context.colors;
    final dark = Theme.of(context).brightness == Brightness.dark;
    // Host liquid capsule: surfaceContainer @0.4, tint mixed inside shader.
    final alpha = widget.fillOpacity ?? 0.40;
    final tint = widget.tint ?? scheme.surfaceContainer;
    final shader = _shader!;
    // u_size (0,1) 由引擎写入；其后是自写 uniform。
    shader.setFloat(2, (widget.refract ?? (dark ? 0.28 : 0.55)).clamp(0, 2));
    shader.setFloat(3, (widget.rim ?? (dark ? 0.18 : 0.42)).clamp(0, 2));
    shader.setFloat(4, tint.r);
    shader.setFloat(5, tint.g);
    shader.setFloat(6, tint.b);
    shader.setFloat(7, alpha);

    final blur = widget.sigma;
    final filter = ui.ImageFilter.compose(
      outer: ui.ImageFilter.shader(shader, filterQuality: FilterQuality.low),
      inner: ui.ImageFilter.blur(sigmaX: blur, sigmaY: blur),
    );

    final rimA = widget.rimAlpha ?? 0.12;
    final sheenA = (widget.sheen ?? 0.0).clamp(0.0, 1.0);

    final pane = Stack(
      fit: StackFit.passthrough,
      clipBehavior: Clip.none,
      children: [
        Positioned.fill(
          child: ClipPath(
            clipper: ShapeBorderClipper(shape: widget.shape),
            child: BackdropFilter(
              filter: filter,
              child: const SizedBox.expand(),
            ),
          ),
        ),
        if (widget.highlight && sheenA > 0)
          Positioned.fill(
            child: IgnorePointer(
              child: ClipPath(
                clipper: ShapeBorderClipper(shape: widget.shape),
                child: DecoratedBox(
                  decoration: BoxDecoration(
                    gradient: LinearGradient(
                      begin: Alignment.topCenter,
                      end: Alignment.bottomCenter,
                      colors: [
                        Colors.white.withValues(alpha: sheenA),
                        Colors.white.withValues(alpha: 0),
                      ],
                      stops: const [0.0, 0.42],
                    ),
                  ),
                ),
              ),
            ),
          ),
        if (widget.highlight && rimA > 0)
          Positioned.fill(
            child: IgnorePointer(
              child: CustomPaint(
                painter: _DirectionalEdgePainter(
                  shape: widget.shape,
                  rimAlpha: rimA,
                  direction: widget.lightDirection,
                ),
              ),
            ),
          ),
        widget.child,
      ],
    );

    if (!widget.shadow) return pane;
    return DecoratedBox(
      decoration: ShapeDecoration(
        shape: widget.shape,
        shadows: [
          BoxShadow(
            color: Colors.black.withValues(alpha: dark ? .16 : .08),
            blurRadius: 12,
            offset: const Offset(0, 4),
          ),
        ],
      ),
      child: pane,
    );
  }
}

/// EdgeStroke-like directional rim: white 12% base with a light-facing peak.
class _DirectionalEdgePainter extends CustomPainter {
  const _DirectionalEdgePainter({
    required this.shape,
    required this.rimAlpha,
    required this.direction,
  });

  final ShapeBorder shape;
  final double rimAlpha;
  final Offset direction;

  @override
  void paint(Canvas canvas, Size size) {
    if (size.isEmpty) return;
    final rect = Offset.zero & size;
    final path = shape.getOuterPath(rect);
    final d = direction.distance > 0.001
        ? direction / direction.distance
        : const Offset(0, -1);
    final begin = Alignment(d.dx, d.dy);
    final end = Alignment(-d.dx, -d.dy);
    final shader = LinearGradient(
      begin: begin,
      end: end,
      colors: [
        Colors.white.withValues(alpha: rimAlpha),
        Colors.white.withValues(alpha: rimAlpha * 0.12),
      ],
    ).createShader(rect);
    canvas.drawPath(
      path,
      Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.0
        ..shader = shader,
    );
  }

  @override
  bool shouldRepaint(covariant _DirectionalEdgePainter oldDelegate) =>
      oldDelegate.shape != shape ||
      oldDelegate.rimAlpha != rimAlpha ||
      oldDelegate.direction != direction;
}
