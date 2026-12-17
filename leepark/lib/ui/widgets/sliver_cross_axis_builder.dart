import 'package:flutter/rendering.dart';
import 'package:flutter/widgets.dart';

/// 网格类 Sliver 真正关心的布局信息。
///
/// 不包含 [SliverConstraints.scrollOffset] 等滚动字段，避免纵向滚动时每帧
/// 触发 builder 重建整个 Sliver 子树。
@immutable
class SliverCrossAxisMetrics {
  const SliverCrossAxisMetrics({
    required this.crossAxisExtent,
    required this.axisDirection,
    required this.growthDirection,
    required this.crossAxisDirection,
  });

  final double crossAxisExtent;
  final AxisDirection axisDirection;
  final GrowthDirection growthDirection;
  final AxisDirection crossAxisDirection;

  @override
  bool operator ==(Object other) =>
      identical(this, other) ||
      other is SliverCrossAxisMetrics &&
          other.crossAxisExtent == crossAxisExtent &&
          other.axisDirection == axisDirection &&
          other.growthDirection == growthDirection &&
          other.crossAxisDirection == crossAxisDirection;

  @override
  int get hashCode =>
      Object.hash(crossAxisExtent, axisDirection, growthDirection, crossAxisDirection);
}

typedef SliverCrossAxisWidgetBuilder =
    Widget Function(BuildContext context, SliverCrossAxisMetrics constraints);

/// 只在横向宽度（以及轴向）变化时重建的 Sliver builder。
///
/// [SliverLayoutBuilder] 会比较完整的 [SliverConstraints]，其中 scrollOffset
/// 每帧变化，导致 builder 和内部 [SliverChildBuilderDelegate] 随滚动反复重建。
class SliverCrossAxisBuilder
    extends AbstractLayoutBuilder<SliverCrossAxisMetrics> {
  const SliverCrossAxisBuilder({super.key, required this.builder});

  @override
  final SliverCrossAxisWidgetBuilder builder;

  @override
  RenderAbstractLayoutBuilderMixin<SliverCrossAxisMetrics, RenderSliver>
  createRenderObject(BuildContext context) => _RenderSliverCrossAxisBuilder();
}

class _RenderSliverCrossAxisBuilder extends RenderSliver
    with
        RenderObjectWithChildMixin<RenderSliver>,
        RenderObjectWithLayoutCallbackMixin,
        RenderAbstractLayoutBuilderMixin<SliverCrossAxisMetrics, RenderSliver> {
  @override
  SliverCrossAxisMetrics get layoutInfo {
    final constraints = this.constraints;
    return SliverCrossAxisMetrics(
      crossAxisExtent: constraints.crossAxisExtent,
      axisDirection: constraints.axisDirection,
      growthDirection: constraints.growthDirection,
      crossAxisDirection: constraints.crossAxisDirection,
    );
  }

  @override
  void performLayout() {
    runLayoutCallback();
    child?.layout(constraints, parentUsesSize: true);
    geometry = child?.geometry ?? SliverGeometry.zero;
  }

  @override
  double childMainAxisPosition(RenderObject child) {
    assert(child == this.child);
    return 0;
  }

  @override
  void applyPaintTransform(RenderObject child, Matrix4 transform) {
    assert(child == this.child);
  }

  @override
  void paint(PaintingContext context, Offset offset) {
    if (child?.geometry?.visible ?? false) {
      context.paintChild(child!, offset);
    }
  }

  @override
  bool hitTestChildren(
    SliverHitTestResult result, {
    required double mainAxisPosition,
    required double crossAxisPosition,
  }) {
    return child != null &&
        child!.geometry!.hitTestExtent > 0 &&
        child!.hitTest(
          result,
          mainAxisPosition: mainAxisPosition,
          crossAxisPosition: crossAxisPosition,
        );
  }
}
