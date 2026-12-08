import 'dart:ui' show lerpDouble;

import 'package:flutter/material.dart';

import 'tokens.dart';

/// 弹簧感推入 / 返回：新页略滑入淡入，被盖住的底层轻微缩小并压暗。
class SpringPageTransitionsBuilder extends PageTransitionsBuilder {
  const SpringPageTransitionsBuilder();

  @override
  Duration get transitionDuration => Motion.long;

  @override
  Duration get reverseTransitionDuration => Motion.medium;

  @override
  Widget buildTransitions<T>(
    PageRoute<T> route,
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
    Widget child,
  ) {
    if (MediaQuery.disableAnimationsOf(context)) return child;

    final incoming = CurvedAnimation(
      parent: animation,
      curve: Motion.springIn,
      reverseCurve: Motion.springOut,
    );
    final covered = CurvedAnimation(
      parent: secondaryAnimation,
      curve: Motion.emphasized,
      reverseCurve: Motion.curve,
    );

    return AnimatedBuilder(
      animation: Listenable.merge([incoming, covered]),
      child: child,
      builder: (context, child) {
        final t = incoming.value;
        final s = covered.value;
        final width = MediaQuery.sizeOf(context).width;
        final dx = (1 - t) * width * 0.055;
        final enterScale = lerpDouble(0.985, 1, t)!;
        final underScale = lerpDouble(1, 0.965, s)!;
        final dim = 0.20 * s;
        return Stack(
          fit: StackFit.expand,
          children: [
            Transform.translate(
              offset: Offset(dx, 0),
              child: Transform.scale(
                scale: enterScale * underScale,
                filterQuality: FilterQuality.low,
                child: child,
              ),
            ),
            if (dim > 0.001)
              IgnorePointer(
                child: ColoredBox(
                  color: Colors.black.withValues(alpha: dim),
                ),
              ),
          ],
        );
      },
    );
  }
}
