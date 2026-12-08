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
  });

  final Widget child;
  final GlassEdge edge;
  final double sigma;

  /// 覆盖默认半透明表面色；null 时按明暗主题取 surface。
  final double? opacity;

  /// 非空时按形状裁剪（悬浮胶囊用）。
  final ShapeBorder? shape;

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
      return shape == null
          ? painted
          : ClipPath(clipper: ShapeBorderClipper(shape: shape!), child: painted);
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
      child: ClipPath(
        clipper: ShapeBorderClipper(shape: shape!),
        child: BackdropFilter(
          filter: ui.ImageFilter.blur(sigmaX: blur, sigmaY: blur),
          child: DecoratedBox(
            decoration: ShapeDecoration(color: fill, shape: shape!),
            child: child,
          ),
        ),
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
  });

  final Widget child;
  final ShapeBorder shape;
  final bool enabled;
  final double sigma;
  final double? fillOpacity;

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
        child: widget.child,
      );
    }

    final scheme = context.colors;
    final dark = Theme.of(context).brightness == Brightness.dark;
    final alpha = widget.fillOpacity ?? (dark ? 0.38 : 0.42);
    final tint = scheme.surface;
    final shader = _shader!;
    // u_size (0,1) 由引擎写入；其后是自写 uniform。
    shader.setFloat(2, dark ? 0.85 : 0.7); // u_refract
    shader.setFloat(3, dark ? 0.35 : 0.28); // u_rim
    shader.setFloat(4, tint.r);
    shader.setFloat(5, tint.g);
    shader.setFloat(6, tint.b);
    shader.setFloat(7, alpha);

    final blur = widget.sigma;
    final filter = ui.ImageFilter.compose(
      outer: ui.ImageFilter.shader(shader, filterQuality: FilterQuality.low),
      inner: ui.ImageFilter.blur(sigmaX: blur, sigmaY: blur),
    );

    return ClipPath(
      clipper: ShapeBorderClipper(shape: widget.shape),
      child: BackdropFilter(
        filter: filter,
        child: DecoratedBox(
          decoration: ShapeDecoration(
            color: tint.withValues(alpha: alpha * 0.55),
            shape: widget.shape,
            shadows: [
              BoxShadow(
                color: Colors.black.withValues(alpha: dark ? 0.32 : 0.14),
                blurRadius: 22,
                offset: const Offset(0, 8),
              ),
            ],
          ),
          child: Stack(
            fit: StackFit.passthrough,
            children: [
              // 细高光描边（不依赖着色器也能读出玻璃边）。
              Positioned.fill(
                child: IgnorePointer(
                  child: DecoratedBox(
                    decoration: ShapeDecoration(
                      shape: widget.shape is OutlinedBorder
                          ? (widget.shape as OutlinedBorder).copyWith(
                              side: BorderSide(
                                color: Colors.white.withValues(
                                  alpha: dark ? 0.22 : 0.45,
                                ),
                                width: 0.7,
                              ),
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
  }
}
