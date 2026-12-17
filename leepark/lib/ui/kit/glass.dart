import 'dart:ui' as ui;

import 'package:flutter/material.dart';

import '../../core/performance_governor.dart';
import '../miuix/miuix.dart';
import '../theme.dart';
import 'tokens.dart';

/// The three host glass materials used across LeePark.
///
/// - [card]: grouped content cards (settings groups, list panels).
/// - [control]: chips, buttons and search fields.
/// - [overlay]: menus, sheets and dialogs that sit above page content.
enum HolyGlassVariant { card, control, overlay }

/// Host Miuix glass tokens shared by every lightweight glass surface.
///
/// Fill colors keep each component's semantic base color while borrowing the
/// host GlassCard / glassPanel translucency, top sheen and thin bloom rim.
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
        if (dark) {
          // Host GlassCard uses onSurfaceContainer at ~8% over the page glass.
          // Keep a faint surfaceContainer body so dark cards stay legible.
          return Color.alphaBlend(
            Colors.white.withValues(alpha: .075),
            base.withValues(alpha: .46),
          );
        }
        return base.withValues(alpha: .58);
      case HolyGlassVariant.control:
        if (dark) {
          return Color.alphaBlend(
            Colors.white.withValues(alpha: .07),
            base.withValues(alpha: .48),
          );
        }
        return base.withValues(alpha: .78);
      case HolyGlassVariant.overlay:
        return base.withValues(alpha: dark ? .80 : .84);
    }
  }

  /// Subtle vertical sheen applied over the base fill.
  static LinearGradient sheenGradient(
    BuildContext context, {
    required Color base,
    bool selected = false,
  }) {
    final dark = _dark(context);
    final lift = dark ? (selected ? .14 : .10) : (selected ? .20 : .26);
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
        return dark ? .075 : .28;
      case HolyGlassVariant.control:
        return dark ? .11 : .34;
      case HolyGlassVariant.overlay:
        return dark ? .08 : .24;
    }
  }

  static double rimStrength(bool dark, HolyGlassVariant variant) {
    switch (variant) {
      case HolyGlassVariant.card:
        return dark ? .22 : .62;
      case HolyGlassVariant.control:
        return dark ? .26 : .68;
      case HolyGlassVariant.overlay:
        return dark ? .28 : .66;
    }
  }

  /// Thin highlight rim shared by glass shapes.
  static Color rimColor(BuildContext context, {bool strong = false}) {
    final dark = _dark(context);
    final light = dark ? (strong ? .34 : .25) : (strong ? .78 : .64);
    return Colors.white.withValues(alpha: light);
  }

  static List<BoxShadow> shadows(
    BuildContext context, {
    HolyGlassVariant variant = HolyGlassVariant.card,
  }) {
    final dark = _dark(context);
    switch (variant) {
      case HolyGlassVariant.control:
        return const [];
      case HolyGlassVariant.overlay:
        return [
          BoxShadow(
            color: Colors.black.withValues(alpha: dark ? .42 : .16),
            blurRadius: 22,
            offset: const Offset(0, 8),
          ),
          BoxShadow(
            color: Colors.black.withValues(alpha: dark ? .18 : .06),
            blurRadius: 5,
            offset: const Offset(0, 1),
          ),
        ];
      case HolyGlassVariant.card:
        return [
          BoxShadow(
            color: Colors.black.withValues(alpha: dark ? .20 : .07),
            blurRadius: 16,
            offset: const Offset(0, 4),
          ),
          BoxShadow(
            color: Colors.black.withValues(alpha: dark ? .10 : .035),
            blurRadius: 4,
            offset: const Offset(0, 1),
          ),
        ];
    }
  }
}

/// Shared lightweight glass surface: semantic translucent fill, vertical sheen,
/// thin highlight rim and optional live backdrop blur for floating layers.
///
/// Scrolling cards/chips deliberately avoid per-widget [BackdropFilter] and
/// backdrop shader textures; the page wash underneath is already glass-shaded,
/// so the translucent fill yields the host look without per-frame sampling.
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
    final painter = _HolyGlassFillPainter(
      shape: shape,
      fill: fill,
      sheen: HolyGlass.sheenStrength(dark, variant),
      rim: HolyGlass.rimStrength(dark, variant),
      textDirection: Directionality.of(context),
    );
    final blur =
        liveBlur &&
        blurSigma > 0 &&
        !PerformanceGovernor.instance.reducedEffects;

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
        ..strokeWidth = .9,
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
/// 只用于底栏 / 顶栏等不随列表滚动的壳，禁止铺进封面墙 item。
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

  @override
  Widget build(BuildContext context) {
    final scheme = context.colors;
    final dark = Theme.of(context).brightness == Brightness.dark;
    // Preserve the original lightweight behavior for explicit zero-sigma or
    // reduced-animation cases.
    final blur = MediaQuery.disableAnimationsOf(context) ? 0.0 : sigma;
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

/// 悬浮底栏二档：自写 RuntimeShader 边缘折射 + 高光；不支持时回落 [GlassSurface]。
class LiquidGlassSurface extends StatefulWidget {
  const LiquidGlassSurface({
    super.key,
    required this.child,
    required this.shape,
    this.enabled = true,
    this.sigma = 16,
    this.fillOpacity,
    this.tint,
    this.refract,
    this.rim,
    this.sheen,
    this.rimAlpha,
    this.shadow = true,
    this.highlight = true,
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

  /// 顶部白色 sheen 强度（0..1）；深色底栏应压低，避免灰白发亮。
  final double? sheen;

  /// 细白描边不透明度；对齐 EdgeStroke white@0.12。
  final double? rimAlpha;

  /// 阴影画在裁剪外。
  final bool shadow;

  /// 细白描边，增强分层可读性。
  final bool highlight;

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
        opacity: widget.fillOpacity,
        color: widget.tint,
        shadow: widget.shadow,
        child: widget.child,
      );
    }

    final scheme = context.colors;
    final dark = Theme.of(context).brightness == Brightness.dark;
    // 更透的填充，让背后内容与边缘折射可读；过实会像实心胶囊。
    final alpha = widget.fillOpacity ?? (dark ? 0.26 : 0.28);
    final tint = widget.tint ?? scheme.surface;
    final shader = _shader!;
    // u_size (0,1) 由引擎写入；其后是自写 uniform。
    shader.setFloat(2, widget.refract ?? (dark ? 1.05 : 0.92)); // u_refract
    shader.setFloat(3, widget.rim ?? (dark ? 0.62 : 0.55)); // u_rim
    shader.setFloat(4, tint.r);
    shader.setFloat(5, tint.g);
    shader.setFloat(6, tint.b);
    shader.setFloat(7, alpha);

    final blur = widget.sigma;
    final filter = ui.ImageFilter.compose(
      outer: ui.ImageFilter.shader(shader, filterQuality: FilterQuality.low),
      inner: ui.ImageFilter.blur(sigmaX: blur, sigmaY: blur),
    );

    // EdgeStroke-like thin white rim (HolyLiquidCapsule ~ white@0.12).
    final rimA = widget.rimAlpha ?? (dark ? 0.30 : 0.42);
    final rimSide = widget.highlight && widget.shape is OutlinedBorder
        ? BorderSide(color: Colors.white.withValues(alpha: rimA), width: 1.0)
        : BorderSide.none;

    final sheenA = (widget.sheen ?? (dark ? 0.28 : 0.40)).clamp(0.0, 1.0);
    final sheenTop = Color.fromRGBO(255, 255, 255, sheenA);

    // 分层：模糊裁进形状；描边与顶缘高光叠在裁剪之上，避免「上半截断」。
    final pane = Stack(
      fit: StackFit.passthrough,
      clipBehavior: Clip.none,
      children: [
        Positioned.fill(
          child: ClipPath(
            clipper: ShapeBorderClipper(shape: widget.shape),
            child: BackdropFilter(
              filter: filter,
              child: ColoredBox(color: tint.withValues(alpha: alpha * 0.38)),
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
                      colors: [sheenTop, const Color(0x00FFFFFF)],
                      stops: const [0.0, 0.42],
                    ),
                  ),
                ),
              ),
            ),
          ),
        if (widget.highlight && rimSide != BorderSide.none)
          Positioned.fill(
            child: IgnorePointer(
              child: DecoratedBox(
                decoration: ShapeDecoration(
                  shape: (widget.shape as OutlinedBorder).copyWith(
                    side: rimSide,
                  ),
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
            color: Colors.black.withValues(alpha: dark ? 0.36 : 0.14),
            blurRadius: 24,
            spreadRadius: -2,
            offset: const Offset(0, 8),
          ),
          BoxShadow(
            color: Colors.black.withValues(alpha: dark ? 0.18 : 0.06),
            blurRadius: 8,
            offset: const Offset(0, 2),
          ),
        ],
      ),
      child: pane,
    );
  }
}
