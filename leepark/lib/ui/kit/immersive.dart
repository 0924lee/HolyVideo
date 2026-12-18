import 'package:flutter/material.dart';

import '../theme.dart';

/// Pages that draw edge to edge (readers, fullscreen players, the short-video feed) register here while they are
/// mounted, so the app stops painting its own strip under the system navigation bar and the
/// page's own background shows through instead.
abstract final class Immersive {
  static final depth = ValueNotifier<int>(0);
}

class _ImmersiveScope extends InheritedWidget {
  const _ImmersiveScope({required this.depth, required super.child});
  final ValueNotifier<int> depth;

  static ValueNotifier<int>? of(BuildContext context) =>
      context.getInheritedWidgetOfExactType<_ImmersiveScope>()?.depth;

  @override
  bool updateShouldNotify(_ImmersiveScope oldWidget) =>
      !identical(depth, oldWidget.depth);
}

/// Per-route system navigation bar boundary. Wrapping each page route (instead
/// of the root Navigator) keeps modal sheets and dialog scrims full-screen to
/// the physical bottom edge, and ensures pushing a regular page over an
/// immersive page gives the new route its own bottom inset immediately.
class SystemNavBoundary extends StatefulWidget {
  const SystemNavBoundary({
    super.key,
    required this.child,
    this.sideSafeArea = true,
    /// 悬浮壳层：正文铺到物理底边，不涂实心手势条、不抬高整树。
    /// 推入页 / 阅读器等保持默认 false，仍用实心垫底。
    this.extendBodyBehindSystemNav = false,
  });
  final bool sideSafeArea;

  /// When true (floating shell dock), content paints to the physical bottom.
  /// The dock clears the gesture bar itself via viewPadding; no solid strip.
  final bool extendBodyBehindSystemNav;
  final Widget child;

  @override
  State<SystemNavBoundary> createState() => _SystemNavBoundaryState();
}

class _SystemNavBoundaryState extends State<SystemNavBoundary> {
  final _depth = ValueNotifier<int>(0);

  @override
  void dispose() {
    _depth.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final mq = MediaQuery.of(context);
    final theme = Theme.of(context);
    final ios = theme.platform == TargetPlatform.iOS;
    final bottom = ios && !widget.sideSafeArea ? 0.0 : mq.viewPadding.bottom;
    final scoped = _ImmersiveScope(depth: _depth, child: widget.child);
    // Keep the tree shape stable when the system bar inset disappears in
    // fullscreen. Switching between `scoped` and the wrapper would remount the
    // page below, disposing the video page and forcing an orientation reset.
    return ValueListenableBuilder<int>(
      valueListenable: _depth,
      child: scoped,
      builder: (context, depth, child) {
        final immersive = depth > 0;
        final edgeToEdge =
            widget.extendBodyBehindSystemNav || immersive;
        final inset = edgeToEdge ? 0.0 : bottom;
        final showBarColor = !edgeToEdge && bottom > 0;

        // Keep one tree shape. 1.7.179 returned a different MediaQuery/SafeArea
        // subtree for edge-to-edge; that remounted the route child, disposed
        // VideoPage, and restoreDefaultOrientations snapped fullscreen back.
        final MediaQueryData data;
        if (edgeToEdge) {
          // 铺满物理底边：保留 viewPadding 供悬浮胶囊避开手势条；
          // padding.bottom 置 0，避免列表既吃系统 inset 又吃 dock reserve。
          data = mq.copyWith(
            padding: mq.padding.copyWith(bottom: 0),
          );
        } else if (bottom <= 0) {
          data = mq;
        } else {
          data = mq.copyWith(
            padding: mq.padding.copyWith(bottom: 0),
            viewPadding: mq.viewPadding.copyWith(bottom: 0),
            viewInsets: mq.viewInsets.copyWith(
              bottom: (mq.viewInsets.bottom - bottom).clamp(
                0,
                double.infinity,
              ),
            ),
          );
        }

        return Stack(
          fit: StackFit.expand,
          children: [
            // 只给系统导航栏/手势条下的留白垫底色；页面正文保持透明，
            // 让根部 CatalogWashHost 的带色调 wash 从第一帧直接透出。
            Positioned(
              left: 0,
              right: 0,
              bottom: 0,
              height: inset,
              child: IgnorePointer(
                child: ColoredBox(
                  color: showBarColor
                      ? ParkTheme.navigationColor(theme.colorScheme)
                      : Colors.transparent,
                ),
              ),
            ),
            Positioned.fill(
              child: Padding(
                padding: EdgeInsets.only(bottom: inset),
                child: MediaQuery(
                  data: data,
                  child: SafeArea(
                    top: false,
                    bottom: false,
                    left: ios && widget.sideSafeArea && !immersive,
                    right: ios && widget.sideSafeArea && !immersive,
                    child: child!,
                  ),
                ),
              ),
            ),
          ],
        );
      },
    );
  }
}

class ImmersiveRegion extends StatefulWidget {
  const ImmersiveRegion({super.key, required this.child, this.enabled = true});
  final bool enabled;
  final Widget child;

  @override
  State<ImmersiveRegion> createState() => _ImmersiveRegionState();
}

class _ImmersiveRegionState extends State<ImmersiveRegion> {
  ValueNotifier<int>? _localDepth;
  bool _registered = false;

  static void _change(ValueNotifier<int>? local, int delta) {
    WidgetsBinding.instance
      ..addPostFrameCallback((_) {
        Immersive.depth.value = (Immersive.depth.value + delta).clamp(0, 9999);
        if (local != null) {
          try {
            local.value = (local.value + delta).clamp(0, 9999);
          } catch (_) {}
        }
      })
      ..scheduleFrame();
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final nextLocal = _ImmersiveScope.of(context);
    if (!identical(nextLocal, _localDepth)) {
      if (_registered) {
        _change(_localDepth, -1);
        _registered = false;
      }
      _localDepth = nextLocal;
    }
    if (widget.enabled && !_registered) {
      _registered = true;
      _change(_localDepth, 1);
    }
  }

  @override
  void didUpdateWidget(ImmersiveRegion oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.enabled && !_registered) {
      _registered = true;
      _change(_localDepth, 1);
    } else if (!widget.enabled && _registered) {
      _registered = false;
      _change(_localDepth, -1);
    }
  }

  @override
  void dispose() {
    if (_registered) {
      _registered = false;
      _change(_localDepth, -1);
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => widget.child;
}
