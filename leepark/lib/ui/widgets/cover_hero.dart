import 'dart:ui' show lerpDouble;

import 'package:flutter/material.dart';

import '../kit/tokens.dart';

/// 封面只与发起导航的入口配对；飞行时保持两端解码尺寸并渐变换图，
/// 圆角连续过渡，飞行中略压暗以衔接底层缩小。
class CoverHero extends StatelessWidget {
  const CoverHero({super.key, required this.tag, required this.child});

  final Object? tag;
  final Widget child;

  @override
  Widget build(BuildContext context) => tag == null
      ? child
      : Hero(tag: tag!, flightShuttleBuilder: _flight, child: child);

  static Widget _flight(
    BuildContext context,
    Animation<double> animation,
    HeroFlightDirection direction,
    BuildContext fromContext,
    BuildContext toContext,
  ) {
    final from = fromContext.widget as Hero;
    final to = toContext.widget as Hero;
    Size sizeOf(BuildContext context) {
      final box = context.findRenderObject();
      return box is RenderBox && box.hasSize ? box.size : Size.zero;
    }

    final fromSize = sizeOf(fromContext);
    final toSize = sizeOf(toContext);
    Widget endpoint(Widget child, Size size) => FittedBox(
      child: SizedBox.fromSize(size: size, child: child),
    );
    // 端点尺寸与子树在飞行开始时缓存，弹簧动画期间不再查询 RenderBox 或重建两端。
    return RepaintBoundary(
      child: _CoverHeroFlight(
        animation: animation,
        direction: direction,
        from: endpoint(from.child, fromSize),
        to: endpoint(to.child, toSize),
      ),
    );
  }
}

class _CoverHeroFlight extends StatefulWidget {
  const _CoverHeroFlight({
    required this.animation,
    required this.direction,
    required this.from,
    required this.to,
  });

  final Animation<double> animation;
  final HeroFlightDirection direction;
  final Widget from;
  final Widget to;

  @override
  State<_CoverHeroFlight> createState() => _CoverHeroFlightState();
}

class _CoverHeroFlightState extends State<_CoverHeroFlight> {
  late final CurvedAnimation _curved = CurvedAnimation(
    parent: widget.animation,
    curve: Motion.springIn,
    reverseCurve: Motion.springOut,
  );

  @override
  void dispose() {
    _curved.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: _curved,
    child: null,
    builder: (context, _) {
      final raw = widget.direction == HeroFlightDirection.push
          ? _curved.value
          : 1 - _curved.value;
      final radius = BorderRadius.lerp(Radii.small, Radii.medium, raw)!;
      final dim = 0.10 * (1 - (raw - 0.5).abs() * 2).clamp(0.0, 1.0);
      final scale = lerpDouble(1.0, 1.02, raw)!;
      final fade = widget.direction == HeroFlightDirection.push
          ? _curved
          : ReverseAnimation(_curved);
      return Transform.scale(
        scale: scale,
        filterQuality: FilterQuality.low,
        child: ClipRSuperellipse(
          borderRadius: radius,
          child: Stack(
            fit: StackFit.expand,
            children: [
              widget.from,
              FadeTransition(opacity: fade, child: widget.to),
              if (dim > 0.001)
                IgnorePointer(
                  child: ColoredBox(color: Colors.black.withValues(alpha: dim)),
                ),
            ],
          ),
        ),
      );
    },
  );
}
