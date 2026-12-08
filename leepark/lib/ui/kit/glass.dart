import 'dart:ui';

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
  });

  final Widget child;
  final GlassEdge edge;
  final double sigma;

  /// 覆盖默认半透明表面色；null 时按明暗主题取 surface。
  final double? opacity;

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

    final painted = DecoratedBox(
      decoration: BoxDecoration(color: fill, border: side),
      child: child,
    );

    if (blur <= 0) return painted;

    return ClipRect(
      child: BackdropFilter(
        filter: ImageFilter.blur(sigmaX: blur, sigmaY: blur),
        child: painted,
      ),
    );
  }
}

enum GlassEdge { none, top, bottom }
