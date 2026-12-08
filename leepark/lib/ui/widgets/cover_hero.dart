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
    Widget endpoint(BuildContext context, Widget child) => FittedBox(
      child: SizedBox.fromSize(
        size: (context.findRenderObject()! as RenderBox).size,
        child: child,
      ),
    );
    final curved = CurvedAnimation(
      parent: animation,
      curve: Motion.springIn,
      reverseCurve: Motion.springOut,
    );
    return AnimatedBuilder(
      animation: curved,
      builder: (context, _) {
        final raw = direction == HeroFlightDirection.push
            ? curved.value
            : 1 - curved.value;
        final radius = BorderRadius.lerp(Radii.small, Radii.medium, raw)!;
        final dim = 0.10 * (1 - (raw - 0.5).abs() * 2).clamp(0.0, 1.0);
        final scale = lerpDouble(1.0, 1.02, raw)!;
        return Transform.scale(
          scale: scale,
          filterQuality: FilterQuality.low,
          child: ClipRSuperellipse(
            borderRadius: radius,
            child: Stack(
              fit: StackFit.expand,
              children: [
                endpoint(fromContext, from.child),
                FadeTransition(
                  opacity: direction == HeroFlightDirection.push
                      ? curved
                      : ReverseAnimation(curved),
                  child: endpoint(toContext, to.child),
                ),
                if (dim > 0.001)
                  IgnorePointer(
                    child: ColoredBox(
                      color: Colors.black.withValues(alpha: dim),
                    ),
                  ),
              ],
            ),
          ),
        );
      },
    );
  }
}
