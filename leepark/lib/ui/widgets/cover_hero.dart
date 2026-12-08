import 'package:flutter/material.dart';

import '../kit/tokens.dart';

/// 封面只与发起导航的入口配对。
///
/// 飞行期只用起点封面，避免 Stack 叠两端造成转场双解码/合成掉帧。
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
    final box = fromContext.findRenderObject();
    final size = box is RenderBox && box.hasSize ? box.size : Size.zero;
    return ClipRRect(
      borderRadius: Radii.small,
      child: size == Size.zero
          ? from.child
          : FittedBox(
              child: SizedBox.fromSize(size: size, child: from.child),
            ),
    );
  }
}
