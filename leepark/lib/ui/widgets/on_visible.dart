import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/scheduler.dart';

/// Reports visibility after layout, clipped by every enclosing scroll viewport.
/// A built item in a shrink-wrapped or cached list is not necessarily visible.
///
/// When [preload] > 0 the element is also reported visible when its enclosing
/// vertical scrollable is within that many logical pixels of the end. This is
/// used by bottom sentinels to start loading the next page early without
/// marking horizontally hidden TabBarView pages visible.
class OnVisible extends StatefulWidget {
  const OnVisible({
    super.key,
    required this.child,
    required this.onVisible,
    this.preload = 0,
  });
  final Widget child;
  final ValueChanged<bool> onVisible;
  final double preload;

  @override
  State<OnVisible> createState() => _OnVisibleState();
}

class _OnVisibleState extends State<OnVisible> {
  final Set<ScrollPosition> _positions = {};
  bool? _visible;
  bool _scheduled = false;
  bool _routeCurrent = true;
  Animation<double>? _routeAnimation;
  Animation<double>? _coverAnimation;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _routeCurrent = ModalRoute.isCurrentOf(context) ?? true;
    final route = ModalRoute.of(context);
    if (_routeAnimation != route?.animation ||
        _coverAnimation != route?.secondaryAnimation) {
      _routeAnimation?.removeListener(_schedule);
      _coverAnimation?.removeListener(_schedule);
      _routeAnimation = route?.animation;
      _coverAnimation = route?.secondaryAnimation;
      _routeAnimation?.addListener(_schedule);
      _coverAnimation?.addListener(_schedule);
    }
    _listen();
    _schedule();
  }

  void _listen() {
    final next = <ScrollPosition>{};
    context.visitAncestorElements((element) {
      if (element is StatefulElement && element.state is ScrollableState) {
        next.add((element.state as ScrollableState).position);
      }
      return true;
    });
    for (final position in _positions.difference(next)) {
      position.removeListener(_schedule);
      position.isScrollingNotifier.removeListener(_schedule);
    }
    for (final position in next.difference(_positions)) {
      position.addListener(_schedule);
      position.isScrollingNotifier.addListener(_schedule);
    }
    _positions
      ..clear()
      ..addAll(next);
  }

  @override
  void didUpdateWidget(OnVisible oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.preload != widget.preload) _visible = null;
    _schedule();
  }

  void _schedule() {
    if (!mounted) return;
    // 只等待自身所在滚动组件停稳；全局图片压力来自其他页面/列表时不应阻塞
    // 当前页面的可见性判断和自动翻页。
    if (_positions.any((position) => position.isScrollingNotifier.value)) {
      return;
    }
    if (_scheduled) return;
    _scheduled = true;
    _VisibilityBatch.enqueue(() {
      _scheduled = false;
      if (!mounted) return;
      if (!_routeCurrent) {
        if (_visible != false) {
          _visible = false;
          widget.onVisible(false);
        }
        return;
      }
      _listen();
      if (_positions.any((position) => position.isScrollingNotifier.value)) {
        return;
      }
      final box = context.findRenderObject();
      if (box is! RenderBox || !box.attached || !box.hasSize) return;
      var rect = MatrixUtils.transformRect(
        box.getTransformTo(null),
        Offset.zero & box.size,
      );
      final preload = widget.preload > 0 ? widget.preload : 0.0;
      RenderObject? ancestor = box.parent;
      RenderObject child = box;
      while (ancestor != null) {
        var painted = ancestor.paintsChild(child);
        // IndexedStack 给隐藏子项也保留布局与坐标，不能仅凭矩形判断。
        if (ancestor is RenderIndexedStack) {
          RenderBox? selected = ancestor.firstChild;
          for (var i = 0; i < (ancestor.index ?? -1) && selected != null; i++) {
            selected = ancestor.childAfter(selected);
          }
          painted = ancestor.index != null && identical(selected, child);
        }
        if (!painted) {
          rect = Rect.zero;
          break;
        }
        if (ancestor is RenderAbstractViewport) {
          final bounds = MatrixUtils.transformRect(
            ancestor.getTransformTo(null),
            ancestor.paintBounds,
          );
          rect = rect.intersect(bounds);
        }
        child = ancestor;
        ancestor = ancestor.parent;
      }
      final view = View.of(context);
      final screen = Offset.zero & (view.physicalSize / view.devicePixelRatio);
      rect = rect.intersect(screen);
      var visible = rect.width > 0 && rect.height > 0;
      if (!visible && preload > 0 && rect.width > 0) {
        // Sliver 子项的局部坐标在未进入视口时被固定在视口边缘，不能靠扩大
        // 几何裁剪区预加载；改用当前滚动位置距末尾的距离判断。宽度仍为正是
        // 为了排除横向不可见的 TabBarView 页面。
        visible = _positions.any(
          (position) =>
              position.hasContentDimensions && position.extentAfter <= preload,
        );
      }
      if (_visible != visible) {
        _visible = visible;
        widget.onVisible(visible);
      }
    });
  }

  @override
  void dispose() {
    _routeAnimation?.removeListener(_schedule);
    _coverAnimation?.removeListener(_schedule);
    for (final position in _positions) {
      position.removeListener(_schedule);
      position.isScrollingNotifier.removeListener(_schedule);
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) =>
      _LayoutObserver(onLayout: _schedule, child: widget.child);
}

class _LayoutObserver extends SingleChildRenderObjectWidget {
  const _LayoutObserver({required this.onLayout, required super.child});
  final VoidCallback onLayout;

  @override
  RenderObject createRenderObject(BuildContext context) =>
      _ObservedBox(onLayout);

  @override
  void updateRenderObject(
    BuildContext context,
    covariant _ObservedBox renderObject,
  ) {
    renderObject.onLayout = onLayout;
  }
}

/// 停稳后把同一帧集中到达的可见性几何探测拆到多帧处理，避免一次性卡顿。
class _VisibilityBatch {
  static final _queue = <void Function()>[];
  static bool _armed = false;
  static const int _perFrame = 8;

  static void enqueue(void Function() task) {
    _queue.add(task);
    if (_armed) return;
    _armed = true;
    SchedulerBinding.instance.addPostFrameCallback(_drain);
    SchedulerBinding.instance.ensureVisualUpdate();
  }

  static void _drain(Duration _) {
    _armed = false;
    var count = 0;
    while (_queue.isNotEmpty && count < _perFrame) {
      final task = _queue.removeAt(0);
      count++;
      task();
    }
    if (_queue.isNotEmpty) {
      _armed = true;
      SchedulerBinding.instance.addPostFrameCallback(_drain);
      SchedulerBinding.instance.ensureVisualUpdate();
    }
  }
}

class _ObservedBox extends RenderProxyBox {
  _ObservedBox(this.onLayout);
  VoidCallback onLayout;
  bool _painted = false;

  @override
  void performLayout() {
    super.performLayout();
    onLayout();
  }

  @override
  void paint(PaintingContext context, Offset offset) {
    // 下拉菜单淡入只重绘、不重新布局；仅首次真正绘制时补一次判断，避免每帧重绘都触发几何遍历。
    if (!_painted) {
      _painted = true;
      onLayout();
    }
    super.paint(context, offset);
  }
}
