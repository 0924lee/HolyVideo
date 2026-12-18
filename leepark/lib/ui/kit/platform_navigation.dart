import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/physics.dart';
import 'package:flutter/services.dart';

import '../../core/host_theme.dart';
import '../../core/platform_capabilities.dart';
import '../../core/settings.dart';
import '../../engine/platform_bridge.dart';
import '../theme.dart';
import 'glass.dart';
import 'immersive.dart';
import 'tokens.dart';

/// 窄屏悬浮胶囊底栏的几何：对齐 HolyVideo [FloatingBarSpec] / HolyLiquidCapsule。
/// 只改观感数字与布局；标签与切页仍由壳层控制。
abstract final class FloatingNavMetrics {
  /// FloatingBarSpec.CAPSULE_DP
  static const double barHeight = 64;

  /// FloatingBarSpec.INNER_DP — 胶囊内边距 / 选中滑块上下留白。
  static const double innerPad = 4;

  /// FloatingBarSpec.PILL_DP — 选中滑块高度。
  static const double pillHeight = 56;

  /// FloatingBarSpec.ITEM_DP — 单 tab 参考宽度（四 tab 参考条）。
  static const double itemFloor = 76;

  /// FloatingBarSpec.SIDE_DP — 胶囊外侧最少留白（居中短胶囊）。
  static const double sideMin = 28;

  /// 旧全宽边距兜底；有足够宽度时改用 [capsuleWidth] 居中。
  static const double marginH = 18;

  /// FloatingBarSpec.BOTTOM_GAP_DP
  static const double marginBottom = 8;

  static const double shadowRoom = 10;

  /// 胶囊底外边距：max(设计边距, 系统手势条 inset)。
  static double bottomMargin(BuildContext context) =>
      math.max(marginBottom, MediaQuery.viewPaddingOf(context).bottom);

  /// 按 FloatingBarSpec.metrics 算胶囊宽：优先 itemFloor×n+inner×2，放不下再压缩。
  static double capsuleWidth(double availableWidth, int tabCount) {
    final n = tabCount.clamp(1, 99);
    final inner = innerPad * 2;
    final maxCapsule = math.max(0.0, availableWidth - sideMin * 2);
    var item = itemFloor;
    var capsule = item * n + inner;
    if (capsule > maxCapsule) {
      item = math.max(0.0, (maxCapsule - inner) / n);
      capsule = item * n + inner;
    }
    return math.min(capsule, availableWidth);
  }

  /// 正文需预留的底 inset：胶囊高 + 底外边距 + 阴影余量。
  /// 壳层 edge-to-edge 时 viewPadding 仍在，底外边距已含系统 inset。
  /// 宿主关闭悬浮底栏时使用固定栏：64 + 系统底部安全区，不再加胶囊阴影余量。
  static double reserve(BuildContext context) {
    if (PlatformNavigation.usesSidebar(context)) return 0;
    if (HostTheme.current?.floatingBar == false) {
      return barHeight + MediaQuery.viewPaddingOf(context).bottom;
    }
    return barHeight + bottomMargin(context) + shadowRoom;
  }

  static double totalBottomInset(BuildContext context) => reserve(context);

  /// 把当前 [MediaQuery.padding.bottom]（含悬浮底栏 inset）叠进已有 padding。
  static EdgeInsets contentPadding(BuildContext context, EdgeInsets base) =>
      base.copyWith(bottom: base.bottom + MediaQuery.paddingOf(context).bottom);
}

/// 列表末尾垫高：额外间距 + 当前 MediaQuery.padding.bottom（含悬浮底栏）。
class DockAwareBottomSpacer extends StatelessWidget {
  const DockAwareBottomSpacer({super.key, this.extra = Gap.xl});

  final double extra;

  @override
  Widget build(BuildContext context) =>
      SizedBox(height: extra + MediaQuery.paddingOf(context).bottom);
}

/// 导航先遵循设备平台，再根据窗口空间调整密度。
class PlatformNavigation extends StatelessWidget {
  const PlatformNavigation({
    super.key,
    required this.destinations,
    required this.selectedIndex,
    required this.onSelected,
    required this.wide,
    this.floating = false,
  });

  final List<NavigationDestination> destinations;
  final int selectedIndex;
  final ValueChanged<int> onSelected;
  final bool wide;

  /// 窄屏悬浮胶囊；宽屏 / 桌面忽略。
  final bool floating;

  static bool expandedSidebar(BuildContext context) {
    final size = MediaQuery.sizeOf(context);
    return size.width >= 840 &&
        (PlatformCapabilities.desktop || size.shortestSide >= 600);
  }

  static bool usesSidebar(BuildContext context) =>
      PlatformCapabilities.desktop || expandedSidebar(context);

  @override
  Widget build(BuildContext context) {
    if (PlatformCapabilities.desktop) {
      return SizedBox(
        width: wide ? 224 : 56,
        child: ListView(
          padding: const EdgeInsets.symmetric(vertical: Gap.l),
          children: [
            for (var i = 0; i < destinations.length; i++)
              Tooltip(
                message: destinations[i].tooltip ?? destinations[i].label,
                child: Semantics(
                  selected: i == selectedIndex,
                  child: Padding(
                    padding: const EdgeInsets.symmetric(
                      horizontal: Gap.xs,
                      vertical: Gap.xs,
                    ),
                    child: Material(
                      color: i == selectedIndex
                          ? context.colors.secondaryContainer
                          : Colors.transparent,
                      shape: Radii.superellipseSmall,
                      clipBehavior: Clip.antiAlias,
                      child: InkWell(
                        customBorder: Radii.superellipseSmall,
                        onTap: () => onSelected(i),
                        child: ConstrainedBox(
                          constraints: const BoxConstraints(minHeight: 40),
                          child: Padding(
                            padding: EdgeInsets.symmetric(
                              horizontal: wide ? Gap.l : Gap.s,
                            ),
                            child: Row(
                              mainAxisAlignment: wide
                                  ? MainAxisAlignment.start
                                  : MainAxisAlignment.center,
                              children: [
                                IconTheme.merge(
                                  data: IconThemeData(
                                    color: i == selectedIndex
                                        ? context.colors.onSecondaryContainer
                                        : context.colors.onSurfaceVariant,
                                  ),
                                  child: i == selectedIndex
                                      ? destinations[i].selectedIcon ??
                                            destinations[i].icon
                                      : destinations[i].icon,
                                ),
                                if (wide) ...[
                                  const SizedBox(width: Gap.m),
                                  Expanded(
                                    child: SelectionContainer.disabled(
                                      child: Text(destinations[i].label),
                                    ),
                                  ),
                                ],
                              ],
                            ),
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
              ),
          ],
        ),
      );
    }
    if (wide) {
      return NavigationRail(
        scrollable: true,
        selectedIndex: selectedIndex,
        onDestinationSelected: onSelected,
        labelType: NavigationRailLabelType.all,
        groupAlignment: -.9,
        destinations: [
          for (final destination in destinations)
            NavigationRailDestination(
              icon: destination.icon,
              selectedIcon: destination.selectedIcon,
              label: SelectionContainer.disabled(
                child: Text(destination.label),
              ),
            ),
        ],
      );
    }
    if (floating) {
      return _FloatingNavDock(
        destinations: destinations,
        selectedIndex: selectedIndex,
        onSelected: onSelected,
      );
    }
    return Theme(
      data: Theme.of(context).copyWith(
        navigationBarTheme: Theme.of(context).navigationBarTheme
            .copyWith(backgroundColor: Colors.transparent),
      ),
      child: GlassSurface(
        edge: GlassEdge.top,
        sigma: 0,
        child: NavigationBar(
          selectedIndex: selectedIndex,
          onDestinationSelected: onSelected,
          labelBehavior: NavigationDestinationLabelBehavior.alwaysShow,
          destinations: destinations,
        ),
      ),
    );
  }
}

/// 底栏方向光：随窗口方向/旋转改变边缘高光入射方向，对齐宿主的重力高光。
abstract final class DockGravity {
  @visibleForTesting
  static Offset? debugOverride;

  static Offset lightDirectionOf(BuildContext context) {
    final debug = debugOverride;
    if (debug != null) return debug;
    final landscape =
        MediaQuery.orientationOf(context) == Orientation.landscape;
    if (!landscape) return const Offset(0, -1);
    return Directionality.of(context) == TextDirection.rtl
        ? const Offset(1, -0.35)
        : const Offset(-1, -0.35);
  }
}

class _FloatingNavDock extends StatefulWidget {
  const _FloatingNavDock({
    required this.destinations,
    required this.selectedIndex,
    required this.onSelected,
  });

  final List<NavigationDestination> destinations;
  final int selectedIndex;
  final ValueChanged<int> onSelected;

  @override
  State<_FloatingNavDock> createState() => _FloatingNavDockState();
}

class _FloatingNavDockState extends State<_FloatingNavDock>
    with TickerProviderStateMixin {
  static const _shape = StadiumBorder();
  static const _pad = 4.0;

  /// Unbounded so a spring can drive the lens across tab indices.
  late final AnimationController _lens;

  /// 按压进度：驱动胶囊拉伸、透镜放大、图标 1.2x 与边缘折射增强。
  late final AnimationController _press;

  static const _spring = SpringDescription(
    mass: 0.85,
    stiffness: 170,
    damping: 17,
  );

  bool _dragging = false;
  double _dragStartValue = 0;
  double _dragDx = 0;
  int? _dragTarget;

  @override
  void initState() {
    super.initState();
    _lens = AnimationController.unbounded(
      vsync: this,
      value: widget.selectedIndex.toDouble(),
    );
    _press = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 140),
      reverseDuration: const Duration(milliseconds: 180),
    );
  }

  @override
  void didUpdateWidget(covariant _FloatingNavDock oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.selectedIndex == widget.selectedIndex) return;
    if (_dragging) return;
    _springTo(widget.selectedIndex.toDouble());
  }

  void _springTo(double target) {
    if (MediaQuery.disableAnimationsOf(context)) {
      _lens.value = target;
      return;
    }
    final velocity = _lens.isAnimating ? _lens.velocity : 0.0;
    _lens.animateWith(SpringSimulation(_spring, _lens.value, target, velocity));
  }

  void _onDragStart(int count, double cell) {
    _press.forward();
    if (count < 2 || cell <= 0) return;
    _dragging = true;
    _dragStartValue = _lens.value;
    _dragDx = 0;
    _dragTarget = widget.selectedIndex;
  }

  void _onDragUpdate(DragUpdateDetails details, int count, double cell) {
    if (!_dragging || cell <= 0) return;
    _dragDx += details.delta.dx;
    final value = (_dragStartValue + _dragDx / cell).clamp(
      0.0,
      (count - 1).toDouble(),
    );
    _lens.value = value;
    final nearest = value.round().clamp(0, count - 1);
    if (nearest != _dragTarget) {
      _dragTarget = nearest;
      HapticFeedback.selectionClick();
      widget.onSelected(nearest);
    }
  }

  void _onDragEnd(int count) {
    _press.reverse();
    if (!_dragging) return;
    _dragging = false;
    final target = (_dragTarget ?? widget.selectedIndex).clamp(0, count - 1);
    _springTo(target.toDouble());
  }

  @override
  void dispose() {
    _press.dispose();
    _lens.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: AppSettings.instance.watch(const {'liquidNavGlass'}),
      builder: (context, _) {
        final host = HostTheme.current;
        final colors = context.colors;
        final dark = Theme.of(context).brightness == Brightness.dark;
        final disableAnimations = MediaQuery.disableAnimationsOf(context);
        final liquid =
            (host != null ? host.glass : AppSettings.instance.liquidNavGlass) &&
            !disableAnimations;
        final blur = host?.blur ?? false;
        final light = DockGravity.lightDirectionOf(context);

        if (host != null && !host.floatingBar) {
          final bottom = MediaQuery.viewPaddingOf(context).bottom;
          final shape = const RoundedRectangleBorder(
            borderRadius: BorderRadius.vertical(
              top: Radius.circular(Radii.card),
            ),
          );
          final Widget chrome;
          if (liquid) {
            chrome = AnimatedBuilder(
              animation: _press,
              builder: (context, _) {
                final p = _press.value;
                return LiquidGlassSurface(
                  shape: shape,
                  fillOpacity: .40,
                  tint: colors.surfaceContainer,
                  sigma: 4,
                  refract: (dark ? 0.28 : 0.55) + p * 0.16,
                  rim: dark ? 0.18 : 0.42,
                  sheen: 0,
                  rimAlpha: .12,
                  shadow: false,
                  lightDirection: light,
                  child: const SizedBox.expand(),
                );
              },
            );
          } else {
            chrome = GlassSurface(
              shape: shape,
              opacity: blur ? .40 : (dark ? .88 : .92),
              color: colors.surfaceContainer,
              sigma: blur ? 16 : 0,
              shadow: false,
              minimal: true,
              child: const SizedBox.expand(),
            );
          }
          return Listener(
            onPointerDown: (_) => _press.forward(),
            onPointerUp: (_) => _press.reverse(),
            onPointerCancel: (_) => _press.reverse(),
            child: SizedBox(
              height: FloatingNavMetrics.barHeight + bottom,
              child: Stack(
                children: [
                  Positioned.fill(child: RepaintBoundary(child: chrome)),
                  Column(
                    children: [
                      SizedBox(
                        height: FloatingNavMetrics.barHeight,
                        child: Row(
                          children: [
                            for (var i = 0; i < widget.destinations.length; i++)
                              Expanded(
                                child: _DockItem(
                                  destination: widget.destinations[i],
                                  selected: widget.selectedIndex == i,
                                  accent: false,
                                  press: _press,
                                  onTap: () {
                                    if (i != widget.selectedIndex) {
                                      HapticFeedback.selectionClick();
                                    }
                                    widget.onSelected(i);
                                  },
                                ),
                              ),
                          ],
                        ),
                      ),
                      SizedBox(height: bottom),
                    ],
                  ),
                ],
              ),
            ),
          );
        }

        final bottomMargin = FloatingNavMetrics.bottomMargin(context);
        final Widget chrome;
        if (liquid) {
          chrome = AnimatedBuilder(
            animation: _press,
            builder: (context, _) {
              final p = _press.value;
              return LiquidGlassSurface(
                shape: _shape,
                fillOpacity: .40,
                tint: colors.surfaceContainer,
                sigma: 4,
                refract: (dark ? 0.28 : 0.55) + p * 0.16,
                rim: dark ? 0.18 : 0.42,
                sheen: 0,
                rimAlpha: .12,
                shadow: false,
                lightDirection: light,
                child: const SizedBox.expand(),
              );
            },
          );
        } else {
          chrome = GlassSurface(
            shape: _shape,
            opacity: blur ? .40 : (dark ? .88 : .92),
            color: colors.surfaceContainer,
            sigma: blur ? 16 : 0,
            shadow: false,
            minimal: true,
            child: const SizedBox.expand(),
          );
        }
        return Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            LayoutBuilder(
              builder: (context, outer) {
                final n = widget.destinations.length.clamp(1, 99);
                final width = FloatingNavMetrics.capsuleWidth(
                  outer.maxWidth,
                  n,
                );
                final side = math.max(0.0, (outer.maxWidth - width) / 2);
                final cell = width / n;
                final content = SizedBox(
                  height: FloatingNavMetrics.barHeight,
                  width: width,
                  child: Stack(
                    clipBehavior: Clip.none,
                    children: [
                      Positioned.fill(child: RepaintBoundary(child: chrome)),
                      Positioned(
                        left: _pad,
                        top: _pad,
                        width: cell - _pad * 2,
                        height: FloatingNavMetrics.pillHeight,
                        child: AnimatedBuilder(
                          animation: Listenable.merge([_lens, _press]),
                          child: _SelectedNavLens(
                            liquid: liquid,
                            lightDirection: light,
                          ),
                          builder: (context, child) {
                            final idx = _lens.value.clamp(
                              0.0,
                              (n - 1).toDouble(),
                            );
                            final press = _press.value;
                            final scale =
                                1 + .12 * press + (_dragging ? .04 : 0);
                            return Transform.translate(
                              offset: Offset(idx * cell, 0),
                              child: Transform.scale(
                                scaleX: scale,
                                scaleY: scale,
                                alignment: Alignment.center,
                                child: child,
                              ),
                            );
                          },
                        ),
                      ),
                      RepaintBoundary(
                        child: Row(
                          children: [
                            for (var i = 0; i < widget.destinations.length; i++)
                              Expanded(
                                child: _DockItem(
                                  destination: widget.destinations[i],
                                  selected: widget.selectedIndex == i,
                                  press: _press,
                                  onTap: () {
                                    if (i != widget.selectedIndex) {
                                      HapticFeedback.selectionClick();
                                    }
                                    widget.onSelected(i);
                                  },
                                ),
                              ),
                          ],
                        ),
                      ),
                    ],
                  ),
                );
                return Padding(
                  padding: EdgeInsets.fromLTRB(side, 0, side, 0),
                  child: Material(
                    type: MaterialType.transparency,
                    child: Listener(
                      onPointerDown: (_) => _press.forward(),
                      onPointerUp: (_) => _press.reverse(),
                      onPointerCancel: (_) => _press.reverse(),
                      child: GestureDetector(
                        behavior: HitTestBehavior.translucent,
                        onHorizontalDragStart: (details) =>
                            _onDragStart(n, cell),
                        onHorizontalDragUpdate: (details) =>
                            _onDragUpdate(details, n, cell),
                        onHorizontalDragEnd: (_) => _onDragEnd(n),
                        onHorizontalDragCancel: () => _onDragEnd(n),
                        child: AnimatedBuilder(
                          animation: _press,
                          child: content,
                          builder: (context, child) {
                            final p = _press.value;
                            final scaleX = 1 + (16 / math.max(width, 1)) * p;
                            return Transform.scale(
                              scaleX: scaleX,
                              scaleY: 1,
                              alignment: Alignment.center,
                              child: child,
                            );
                          },
                        ),
                      ),
                    ),
                  ),
                );
              },
            ),
            Semantics(
              label: 'leepark-dock-clear-229',
              child: SizedBox(height: bottomMargin, width: double.infinity),
            ),
          ],
        );
      },
    );
  }
}

/// 选中指示胶囊：宿主 pillSurface（暗白 10% / 亮黑 10%）+ 细边，随弹簧滑动。
class _SelectedNavLens extends StatelessWidget {
  const _SelectedNavLens({required this.liquid, required this.lightDirection});

  final bool liquid;
  final Offset lightDirection;

  static const _shape = StadiumBorder();

  @override
  Widget build(BuildContext context) {
    final dark = Theme.of(context).brightness == Brightness.dark;
    final c = context.colors;
    final fill = liquid
        ? (dark
              ? Colors.white.withValues(alpha: 0.10)
              : Colors.black.withValues(alpha: 0.10))
        : c.secondaryContainer;
    final rim = liquid
        ? Colors.white.withValues(alpha: dark ? .12 : .14)
        : c.primary.withValues(alpha: dark ? .22 : .26);
    return DecoratedBox(
      decoration: ShapeDecoration(
        shape: _shape.copyWith(side: BorderSide(color: rim, width: 1)),
        shadows: const [],
      ),
      child: ClipPath(
        clipper: ShapeBorderClipper(shape: _shape),
        child: Stack(
          fit: StackFit.expand,
          children: [
            ColoredBox(color: fill),
            if (liquid)
              IgnorePointer(
                child: CustomPaint(
                  painter: _LensEdgePainter(
                    rimAlpha: dark ? .10 : .12,
                    direction: lightDirection,
                  ),
                ),
              ),
          ],
        ),
      ),
    );
  }
}

class _LensEdgePainter extends CustomPainter {
  const _LensEdgePainter({required this.rimAlpha, required this.direction});

  final double rimAlpha;
  final Offset direction;

  @override
  void paint(Canvas canvas, Size size) {
    if (size.isEmpty) return;
    final rect = Offset.zero & size;
    final d = direction.distance > 0.001
        ? direction / direction.distance
        : const Offset(0, -1);
    final shader = LinearGradient(
      begin: Alignment(d.dx, d.dy),
      end: Alignment(-d.dx, -d.dy),
      colors: [
        Colors.white.withValues(alpha: rimAlpha),
        Colors.white.withValues(alpha: 0),
      ],
    ).createShader(rect);
    final path = const StadiumBorder().getOuterPath(rect);
    canvas.drawPath(
      path,
      Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.0
        ..shader = shader,
    );
  }

  @override
  bool shouldRepaint(covariant _LensEdgePainter oldDelegate) =>
      oldDelegate.rimAlpha != rimAlpha || oldDelegate.direction != direction;
}

class _DockItem extends StatelessWidget {
  const _DockItem({
    required this.destination,
    required this.selected,
    required this.onTap,
    this.accent = true,
    this.press,
  });

  final NavigationDestination destination;
  final bool selected;
  final VoidCallback onTap;
  final Animation<double>? press;

  /// 悬浮胶囊选中项使用强调色；宿主固定栏遵循 Miuix NavigationBar 的实色前景。
  final bool accent;

  @override
  Widget build(BuildContext context) {
    final colors = context.colors;
    // HolyLiquidCapsule 可见图标用 onSurface；未选略淡以区分 4 tab。
    final fg = selected
        ? (accent ? colors.onSecondaryContainer : colors.onSurface)
        : colors.onSurfaceVariant;
    return Semantics(
      selected: selected,
      button: true,
      label: destination.tooltip ?? destination.label,
      child: InkWell(
        customBorder: const StadiumBorder(),
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.symmetric(vertical: 4),
          child: Column(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              AnimatedBuilder(
                animation: press ?? kAlwaysCompleteAnimation,
                builder: (context, child) {
                  final p = press?.value ?? 0;
                  return Transform.scale(scale: 1 + 0.2 * p, child: child);
                },
                child: IconTheme.merge(
                  data: IconThemeData(color: fg, size: 24),
                  child: selected
                      ? destination.selectedIcon ?? destination.icon
                      : destination.icon,
                ),
              ),
              const SizedBox(height: 1),
              SelectionContainer.disabled(
                child: Text(
                  destination.label,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: context.text.labelSmall?.copyWith(
                    color: fg,
                    fontWeight: selected ? FontWeight.w600 : FontWeight.w500,
                    // FloatingBarSpec.LABEL_SP / LABEL_LINE_SP
                    fontSize: 11,
                    height: 14 / 11,
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// 同一正文槽跨越底栏、宽屏侧栏与 UIKit 竖栏，保留已访问页面的状态。
class AdaptiveNavigationScaffold extends StatelessWidget {
  const AdaptiveNavigationScaffold({
    super.key,
    required this.destinations,
    required this.selectedIndex,
    required this.onSelected,
    required this.body,
  });
  final List<NavigationDestination> destinations;
  final int selectedIndex;
  final ValueChanged<int> onSelected;
  final Widget body;

  @override
  Widget build(BuildContext context) => _RootMediaQueryScopeBuilder(
    child: ValueListenableBuilder<SystemBarRegion?>(
      valueListenable: PlatformBridge.barRegion,
      child: body,
      builder: (context, reported, child) {
        final ios = Theme.of(context).platform == TargetPlatform.iOS;
        final size = MediaQuery.sizeOf(context);
        final region =
            ios &&
                reported?.window == size &&
                MediaQuery.viewInsetsOf(context).bottom == 0
            ? reported
            : null;
        final sidebar =
            region == null && PlatformNavigation.usesSidebar(context);
        final phoneDock = region == null && !sidebar;
        final navigation = PlatformNavigation(
          destinations: destinations,
          selectedIndex: selectedIndex,
          onSelected: onSelected,
          wide: PlatformNavigation.expandedSidebar(context),
          floating: phoneDock,
        );
        final rect = region?.bounds;
        return ValueListenableBuilder<int>(
          valueListenable: Immersive.depth,
          child: child,
          builder: (context, immersiveDepth, pages) {
            final hideDock = immersiveDepth > 0;
            final dockReserve = phoneDock && !hideDock
                ? FloatingNavMetrics.reserve(context)
                : 0.0;
            final pagesLayer = _AdaptivePagesFrame(
              pages: pages!,
              navigation: navigation,
              sidebar: sidebar,
              ios: ios,
              region: region,
              dockReserve: dockReserve,
            );
            return Scaffold(
              // 悬浮底栏：Scaffold 不涂实心底，避免胶囊下露出一块不透的垫脚。
              backgroundColor: Colors.transparent,
              extendBody: phoneDock,
              // 悬浮胶囊用 Stack 叠，不再占 Scaffold.bottomNavigationBar 实心条。
              bottomNavigationBar: null,
              body: Stack(
                children: [
                  Positioned.fill(child: pagesLayer),
                  if (phoneDock && !hideDock)
                    Positioned(left: 0, right: 0, bottom: 0, child: navigation),
                  if (rect != null)
                    Positioned.fromRect(
                      rect: rect,
                      child: Align(
                        alignment: Alignment.bottomCenter,
                        child: Material(
                          color: Colors.transparent,
                          shape: const StadiumBorder(),
                          clipBehavior: Clip.antiAlias,
                          child: GlassSurface(
                            sigma: 0,
                            opacity:
                                Theme.of(context).brightness == Brightness.dark
                                ? 0.78
                                : 0.84,
                            child: SingleChildScrollView(
                              child: Column(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  for (var i = 0; i < destinations.length; i++)
                                    Semantics(
                                      selected: selectedIndex == i,
                                      child: IconButton(
                                        tooltip:
                                            destinations[i].tooltip ??
                                            destinations[i].label,
                                        onPressed: () => onSelected(i),
                                        isSelected: selectedIndex == i,
                                        selectedIcon:
                                            destinations[i].selectedIcon,
                                        icon: destinations[i].icon,
                                      ),
                                    ),
                                ],
                              ),
                            ),
                          ),
                        ),
                      ),
                    ),
                ],
              ),
            );
          },
        );
      },
    ),
  );
}

/// 在 Scaffold 之上缓存根部 MediaQueryData，只通知真正需要的轻量包装组件。
class _RootMediaQueryScopeBuilder extends StatelessWidget {
  const _RootMediaQueryScopeBuilder({required this.child});

  final Widget child;

  @override
  Widget build(BuildContext context) =>
      _RootMediaQueryScope(data: MediaQuery.of(context), child: child);
}

class _RootMediaQueryScope extends InheritedWidget {
  const _RootMediaQueryScope({required this.data, required super.child});

  final MediaQueryData data;

  static MediaQueryData of(BuildContext context) {
    final scope = context
        .dependOnInheritedWidgetOfExactType<_RootMediaQueryScope>();
    assert(scope != null, 'AdaptiveNavigationScaffold requires MediaQuery');
    return scope!.data;
  }

  @override
  bool updateShouldNotify(_RootMediaQueryScope oldWidget) =>
      data != oldWidget.data;
}

/// 页面层包装：不订阅完整 MediaQuery，仅轻量子项在需要时更新。
class _AdaptivePagesFrame extends StatelessWidget {
  const _AdaptivePagesFrame({
    required this.pages,
    required this.navigation,
    required this.sidebar,
    required this.ios,
    required this.region,
    required this.dockReserve,
  });

  final Widget pages;
  final Widget navigation;
  final bool sidebar;
  final bool ios;
  final SystemBarRegion? region;
  final double dockReserve;

  @override
  Widget build(BuildContext context) {
    final row = Row(
      children: [
        if (sidebar) ...[
          SafeArea(right: false, child: navigation),
          const VerticalDivider(width: 1, thickness: .8),
        ],
        Expanded(
          key: const ValueKey('pages'),
          child: _DockReservedPages(dockReserve: dockReserve, child: pages),
        ),
      ],
    );
    final content = _PagesMediaQuery(removeHorizontalPadding: ios, child: row);
    return ios ? _IosPagesInset(region: region, child: content) : content;
  }
}

/// 真悬浮：页面铺满（不缩矮），把 dock 高度写进 MediaQuery.padding.bottom，
/// 列表用 DockAwareBottomSpacer / contentPadding 自行垫高。
/// 禁止再用物理 Padding 缩正文——那会在胶囊周围露出 Scaffold 实心底板。
class _DockReservedPages extends StatelessWidget {
  const _DockReservedPages({required this.dockReserve, required this.child});

  final double dockReserve;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    if (dockReserve <= 0) return child;
    final mq = _RootMediaQueryScope.of(context);
    return MediaQuery(
      data: mq.copyWith(
        padding: mq.padding.copyWith(bottom: mq.padding.bottom + dockReserve),
      ),
      child: child,
    );
  }
}

/// 将根部 MediaQuery 重新注入页面层（iOS 时去掉横向安全区），
/// 保持与原 MediaQuery.removePadding 包装读取到的数据一致。
class _PagesMediaQuery extends StatelessWidget {
  const _PagesMediaQuery({
    required this.removeHorizontalPadding,
    required this.child,
  });

  final bool removeHorizontalPadding;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final mq = _RootMediaQueryScope.of(context);
    return MediaQuery(
      data: removeHorizontalPadding
          ? mq.removePadding(removeLeft: true, removeRight: true)
          : mq,
      child: child,
    );
  }
}

class _IosPagesInset extends StatelessWidget {
  const _IosPagesInset({required this.region, required this.child});

  final SystemBarRegion? region;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final mq = _RootMediaQueryScope.of(context);
    final size = mq.size;
    final safe = mq.padding;
    final rect = region?.bounds;
    final left = region?.left == true;
    final reserved = rect == null
        ? 0.0
        : left
        ? rect.right
        : size.width - rect.left;
    final inset = EdgeInsets.only(
      left: left ? reserved.clamp(safe.left, size.width) : safe.left,
      right: region != null && !left
          ? reserved.clamp(safe.right, size.width)
          : safe.right,
    );
    return Padding(padding: inset, child: child);
  }
}
