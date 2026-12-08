import 'dart:ui' as ui;

import 'package:flutter/material.dart';

import '../theme.dart';

/// 固定壳层上的局部毛玻璃：半透明底 + 背景模糊 + 细边缘。
/// 只用于底栏 / 顶栏等不随列表滚动的壳，禁止铺进封面墙 item。
class GlassSurface extends StatelessWidget {
  const GlassSurface({
    super.key,
    required this.child,
    this.edge = GlassEdge.none,
    this.sigma = 22,
    this.opacity,
    this.shape,
    this.shadow = true,
  });

  final Widget child;
  final GlassEdge edge;
  final double sigma;

  /// 覆盖默认半透明表面色；null 时按明暗主题取 surface。
  final double? opacity;

  /// 非空时按形状裁剪（悬浮胶囊用）。
  final ShapeBorder? shape;

  /// 阴影画在裁剪外；嵌套透镜时应关掉，避免双影或被上层挡住。
  final bool shadow;

  @override
  Widget build(BuildContext context) {
    final scheme = context.colors;
    final dark = Theme.of(context).brightness == Brightness.dark;
    final alpha = opacity ?? (dark ? 0.72 : 0.78);
    final fill = scheme.surface.withValues(alpha: alpha);
    final border = scheme.outlineVariant.withValues(alpha: dark ? 0.45 : 0.55);
    final blur = MediaQuery.disableAnimationsOf(context) ? 0.0 : sigma;
    final side = switch (edge) {
      GlassEdge.top => Border(top: BorderSide(color: border, width: 0.5)),
      GlassEdge.bottom => Border(bottom: BorderSide(color: border, width: 0.5)),
      GlassEdge.none => null,
    };

    final painted = shape == null
        ? DecoratedBox(
            decoration: BoxDecoration(color: fill, border: side),
            child: child,
          )
        : DecoratedBox(
            decoration: ShapeDecoration(color: fill, shape: shape!),
            child: child,
          );

    if (blur <= 0) {
      final clipped = shape == null
          ? painted
          : ClipPath(
              clipper: ShapeBorderClipper(shape: shape!),
              child: painted,
            );
      return _maybeElevate(context, clipped);
    }

    if (shape == null) {
      return ClipRect(
        child: BackdropFilter(
          filter: ui.ImageFilter.blur(sigmaX: blur, sigmaY: blur),
          child: painted,
        ),
      );
    }

    // 阴影放在裁剪外，避免胶囊投影被 ClipPath 吃掉。
    final clipped = ClipPath(
      clipper: ShapeBorderClipper(shape: shape!),
      child: BackdropFilter(
        filter: ui.ImageFilter.blur(sigmaX: blur, sigmaY: blur),
        child: DecoratedBox(
          decoration: ShapeDecoration(color: fill, shape: shape!),
          child: child,
        ),
      ),
    );
    return _maybeElevate(context, clipped);
  }

  Widget _maybeElevate(BuildContext context, Widget child) {
    if (!shadow || shape == null) return child;
    final dark = Theme.of(context).brightness == Brightness.dark;
    return DecoratedBox(
      decoration: ShapeDecoration(
        shape: shape!,
        shadows: [
          BoxShadow(
            color: Colors.black.withValues(alpha: dark ? 0.28 : 0.12),
            blurRadius: 18,
            offset: const Offset(0, 6),
          ),
        ],
      ),
      child: child,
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
    this.refract,
    this.rim,
    this.shadow = true,
    this.highlight = true,
  });

  final Widget child;
  final ShapeBorder shape;
  final bool enabled;
  final double sigma;
  final double? fillOpacity;

  /// 覆盖默认折射强度（0..1）。
  final double? refract;

  /// 覆盖默认边缘高光（0..1）。
  final double? rim;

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
        shadow: widget.shadow,
        child: widget.child,
      );
    }

    final scheme = context.colors;
    final dark = Theme.of(context).brightness == Brightness.dark;
    final alpha = widget.fillOpacity ?? (dark ? 0.34 : 0.38);
    final tint = scheme.surface;
    final shader = _shader!;
    // u_size (0,1) 由引擎写入；其后是自写 uniform。
    shader.setFloat(2, widget.refract ?? (dark ? 0.95 : 0.82)); // u_refract
    shader.setFloat(3, widget.rim ?? (dark ? 0.48 : 0.4)); // u_rim
    shader.setFloat(4, tint.r);
    shader.setFloat(5, tint.g);
    shader.setFloat(6, tint.b);
    shader.setFloat(7, alpha);

    final blur = widget.sigma;
    final filter = ui.ImageFilter.compose(
      outer: ui.ImageFilter.shader(shader, filterQuality: FilterQuality.low),
      inner: ui.ImageFilter.blur(sigmaX: blur, sigmaY: blur),
    );

    final rimSide = widget.highlight && widget.shape is OutlinedBorder
        ? BorderSide(
            color: Colors.white.withValues(alpha: dark ? 0.28 : 0.5),
            width: 0.85,
          )
        : BorderSide.none;

    final clipped = ClipPath(
      clipper: ShapeBorderClipper(shape: widget.shape),
      child: BackdropFilter(
        filter: filter,
        child: DecoratedBox(
          decoration: ShapeDecoration(
            color: tint.withValues(alpha: alpha * 0.45),
            shape: widget.shape,
          ),
          child: Stack(
            fit: StackFit.passthrough,
            children: [
              if (widget.highlight)
                Positioned.fill(
                  child: IgnorePointer(
                    child: DecoratedBox(
                      decoration: ShapeDecoration(
                        shape: widget.shape is OutlinedBorder
                            ? (widget.shape as OutlinedBorder).copyWith(
                                side: rimSide,
                              )
                            : widget.shape,
                      ),
                    ),
                  ),
                ),
              widget.child,
            ],
          ),
        ),
      ),
    );

    if (!widget.shadow) return clipped;
    return DecoratedBox(
      decoration: ShapeDecoration(
        shape: widget.shape,
        shadows: [
          BoxShadow(
            color: Colors.black.withValues(alpha: dark ? 0.34 : 0.16),
            blurRadius: 22,
            offset: const Offset(0, 8),
          ),
        ],
      ),
      child: clipped,
    );
  }
}
