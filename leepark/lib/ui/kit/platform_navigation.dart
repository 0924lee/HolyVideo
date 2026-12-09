import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/physics.dart';
import 'package:flutter/services.dart';

import '../../core/platform_capabilities.dart';
import '../../core/settings.dart';
import '../../engine/platform_bridge.dart';
import '../theme.dart';
import 'glass.dart';
import 'immersive.dart';
import 'tokens.dart';

/// 窄屏悬浮胶囊底栏的几何：正文需预留的底 inset。
abstract final class FloatingNavMetrics {
  static const double barHeight = 62;
  static const double marginH = 18;
  static const double marginBottom = 10;
  static const double shadowRoom = 10;

  /// 胶囊底外边距：max(设计边距, 系统手势条 inset)。
  static double bottomMargin(BuildContext context) => math.max(
        marginBottom,
        MediaQuery.viewPaddingOf(context).bottom,
      );

  /// 正文需预留的底 inset：胶囊高 + 底外边距 + 阴影余量。
  /// 壳层 edge-to-edge 时 viewPadding 仍在，底外边距已含系统 inset。
  static double reserve(BuildContext context) {
    if (PlatformNavigation.usesSidebar(context)) return 0;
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
                      shape: Radii.superellipseTiny,
                      clipBehavior: Clip.antiAlias,
                      child: InkWell(
                        customBorder: Radii.superellipseTiny,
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
        navigationBarTheme: Theme.of(context).navigationBarTheme.copyWith(
          backgroundColor: Colors.transparent,
        ),
      ),
      child: GlassSurface(
        edge: GlassEdge.top,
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
    with SingleTickerProviderStateMixin {
  static const _shape = StadiumBorder();
  static const _pad = 4.0;

  /// Unbounded so a spring can drive the lens across tab indices.
  late final AnimationController _lens;

  static const _spring = SpringDescription(
    mass: 0.85,
    stiffness: 170,
    damping: 17,
  );

  @override
  void initState() {
    super.initState();
    _lens = AnimationController.unbounded(
      vsync: this,
      value: widget.selectedIndex.toDouble(),
    );
  }

  @override
  void didUpdateWidget(covariant _FloatingNavDock oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.selectedIndex == widget.selectedIndex) return;
    final target = widget.selectedIndex.toDouble();
    if (MediaQuery.disableAnimationsOf(context)) {
      _lens.value = target;
      return;
    }
    final velocity = _lens.isAnimating ? _lens.velocity : 0.0;
    _lens.animateWith(
      SpringSimulation(_spring, _lens.value, target, velocity),
    );
  }

  @override
  void dispose() {
    _lens.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: AppSettings.instance.watch(const {'liquidNavGlass'}),
      builder: (context, _) {
        final liquid = AppSettings.instance.liquidNavGlass;
        final dark = Theme.of(context).brightness == Brightness.dark;
        final bottomMargin = FloatingNavMetrics.bottomMargin(context);
        // 胶囊悬空；其下到物理底边铺半透明毛玻璃，不再露出实心 surface 垫脚。
        return Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(
                FloatingNavMetrics.marginH,
                0,
                FloatingNavMetrics.marginH,
                0,
              ),
              child: Material(
                type: MaterialType.transparency,
                child: SizedBox(
                  height: FloatingNavMetrics.barHeight,
                  child: LayoutBuilder(
                    builder: (context, constraints) {
                      final n = widget.destinations.length.clamp(1, 99);
                      final cell = constraints.maxWidth / n;
                      // 三层并列：底栏玻璃 / 滑动透镜 / 图标。透镜不放进玻璃 ClipPath，
                      // 避免上沿高光与阴影被裁、动画被重建吃掉。
                      return AnimatedBuilder(
                        animation: _lens,
                        builder: (context, _) {
                          final idx = _lens.value.clamp(0.0, (n - 1).toDouble());
                          final chrome = liquid
                              ? LiquidGlassSurface(
                                  shape: _shape,
                                  child: const SizedBox.expand(),
                                )
                              : GlassSurface(
                                  shape: _shape,
                                  opacity: dark ? 0.72 : 0.78,
                                  child: const SizedBox.expand(),
                                );
                          return Stack(
                            clipBehavior: Clip.none,
                            children: [
                              Positioned.fill(child: chrome),
                              Positioned(
                                left: idx * cell + _pad,
                                top: _pad,
                                width: cell - _pad * 2,
                                height: FloatingNavMetrics.barHeight - _pad * 2,
                                child: _SelectedNavLens(liquid: liquid),
                              ),
                              Row(
                                children: [
                                  for (var i = 0;
                                      i < widget.destinations.length;
                                      i++)
                                    Expanded(
                                      child: _DockItem(
                                        destination: widget.destinations[i],
                                        selected: widget.selectedIndex == i,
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
                            ],
                          );
                        },
                      );
                    },
                  ),
                ),
              ),
            ),
            _DockBottomVeil(height: bottomMargin),
          ],
        );
      },
    );
  }
}

/// 胶囊下方到物理底边：与胶囊同一套毛玻璃，更低不透明度，透出背后列表。
/// 不再自绘 surface@0.46 叠在壳层实心 surface 上（那样观感仍是实色垫脚）。
class _DockBottomVeil extends StatelessWidget {
  const _DockBottomVeil({required this.height});

  final double height;

  @override
  Widget build(BuildContext context) {
    if (height <= 0) return const SizedBox.shrink();
    final dark = Theme.of(context).brightness == Brightness.dark;
    final liquid = AppSettings.instance.liquidNavGlass;
    final child = SizedBox(height: height, width: double.infinity);
    final opacity = dark ? 0.22 : 0.28;
    if (liquid) {
      return Semantics(
        label: 'leepark-dock-veil-202',
        child: LiquidGlassSurface(
          shape: const RoundedRectangleBorder(),
          fillOpacity: opacity,
          shadow: false,
          highlight: false,
          child: child,
        ),
      );
    }
    return Semantics(
      label: 'leepark-dock-veil-202',
      child: GlassSurface(
        opacity: opacity,
        shadow: false,
        child: child,
      ),
    );
  }
}

/// 选中指示胶囊：半透明 primary 透镜 + 高光边；随 [_FloatingNavDockState] 弹簧滑动。
class _SelectedNavLens extends StatelessWidget {
  const _SelectedNavLens({required this.liquid});

  final bool liquid;

  static const _shape = StadiumBorder();

  @override
  Widget build(BuildContext context) {
    final scheme = context.colors;
    final dark = Theme.of(context).brightness == Brightness.dark;
    final rim = BorderSide(
      color: Colors.white.withValues(alpha: dark ? 0.42 : 0.62),
      width: 0.9,
    );
    final fill = liquid
        ? scheme.primary.withValues(alpha: dark ? 0.28 : 0.20)
        : scheme.secondaryContainer.withValues(alpha: dark ? 0.92 : 0.98);
    final sheen = liquid
        ? LinearGradient(
            begin: Alignment.topCenter,
            end: Alignment.bottomCenter,
            colors: [
              Colors.white.withValues(alpha: dark ? 0.28 : 0.45),
              Colors.white.withValues(alpha: 0.0),
            ],
            stops: const [0.0, 0.55],
          )
        : null;

    return DecoratedBox(
      decoration: ShapeDecoration(
        shape: _shape.copyWith(side: rim),
        shadows: [
          BoxShadow(
            color: scheme.primary.withValues(alpha: dark ? 0.32 : 0.20),
            blurRadius: 12,
            offset: const Offset(0, 3),
          ),
          BoxShadow(
            color: Colors.black.withValues(alpha: dark ? 0.22 : 0.10),
            blurRadius: 8,
            offset: const Offset(0, 2),
          ),
        ],
      ),
      child: ClipPath(
        clipper: ShapeBorderClipper(shape: _shape),
        child: Stack(
          fit: StackFit.expand,
          children: [
            if (liquid)
              BackdropFilter(
                filter: ui.ImageFilter.blur(sigmaX: 10, sigmaY: 10),
                child: const ColoredBox(color: Colors.transparent),
              ),
            ColoredBox(color: fill),
            if (sheen != null)
              DecoratedBox(
                decoration: BoxDecoration(gradient: sheen),
              ),
            if (liquid)
              ColoredBox(
                color: scheme.primary.withValues(alpha: dark ? 0.18 : 0.12),
              ),
          ],
        ),
      ),
    );
  }
}

class _DockItem extends StatelessWidget {
  const _DockItem({
    required this.destination,
    required this.selected,
    required this.onTap,
  });

  final NavigationDestination destination;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = context.colors;
    final fg = selected ? colors.primary : colors.onSurfaceVariant;
    return Semantics(
      selected: selected,
      button: true,
      label: destination.tooltip ?? destination.label,
      child: InkWell(
        customBorder: const StadiumBorder(),
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.symmetric(vertical: 6),
          child: Column(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              IconTheme.merge(
                data: IconThemeData(color: fg, size: 24),
                child: selected
                    ? destination.selectedIcon ?? destination.icon
                    : destination.icon,
              ),
              const SizedBox(height: 2),
              SelectionContainer.disabled(
                child: Text(
                  destination.label,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: context.text.labelSmall?.copyWith(
                    color: fg,
                    fontWeight: selected ? FontWeight.w600 : FontWeight.w500,
                    fontSize: 11,
                    height: 1.1,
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
  Widget build(BuildContext context) =>
      ValueListenableBuilder<SystemBarRegion?>(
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
          final safe = MediaQuery.paddingOf(context);
          final left = region?.left == true;
          final reserved = rect == null
              ? 0.0
              : left
              ? rect.right
              : size.width - rect.left;
          final inset = EdgeInsets.only(
            left: ios
                ? (left ? reserved.clamp(safe.left, size.width) : safe.left)
                : 0,
            right: ios
                ? (region != null && !left
                      ? reserved.clamp(safe.right, size.width)
                      : safe.right)
                : 0,
          );
          return ValueListenableBuilder<int>(
            valueListenable: Immersive.depth,
            child: child,
            builder: (context, immersiveDepth, pages) {
              final hideDock = immersiveDepth > 0;
              // 真悬浮：页面铺满（不缩矮），把 dock 高度写进 MediaQuery.padding.bottom，
              // 列表用 DockAwareBottomSpacer / contentPadding 自行垫高。
              // 禁止再用物理 Padding 缩正文——那会在胶囊周围露出 Scaffold 实心底板。
              final dockReserve = phoneDock && !hideDock
                  ? FloatingNavMetrics.reserve(context)
                  : 0.0;
              final mq = MediaQuery.of(context);
              final insetPages = dockReserve > 0
                  ? MediaQuery(
                      data: mq.copyWith(
                        padding: mq.padding.copyWith(
                          bottom: mq.padding.bottom + dockReserve,
                        ),
                      ),
                      child: pages!,
                    )
                  : pages!;
              final scheme = Theme.of(context).colorScheme;

              final pagesLayer = Padding(
                padding: inset,
                child: MediaQuery.removePadding(
                  context: context,
                  removeLeft: ios,
                  removeRight: ios,
                  child: Row(
                    children: [
                      if (sidebar) ...[
                        SafeArea(right: false, child: navigation),
                        const VerticalDivider(width: 1, thickness: .8),
                      ],
                      Expanded(
                        key: const ValueKey('pages'),
                        child: insetPages,
                      ),
                    ],
                  ),
                ),
              );
              return Scaffold(
                // 悬浮底栏：Scaffold 不涂实心底，避免胶囊下露出一块不透的垫脚。
                backgroundColor: phoneDock ? Colors.transparent : scheme.surface,
                extendBody: phoneDock,
                // 悬浮胶囊用 Stack 叠，不再占 Scaffold.bottomNavigationBar 实心条。
                bottomNavigationBar: null,
                body: Stack(
                  children: [
                    Positioned.fill(
                      child: phoneDock
                          ? pagesLayer
                          : ColoredBox(
                              color: scheme.surface,
                              child: pagesLayer,
                            ),
                    ),
                    if (phoneDock && !hideDock)
                      Positioned(
                        left: 0,
                        right: 0,
                        bottom: 0,
                        child: navigation,
                      ),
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
                              opacity:
                                  Theme.of(context).brightness ==
                                      Brightness.dark
                                  ? 0.78
                                  : 0.84,
                              child: SingleChildScrollView(
                                child: Column(
                                  mainAxisSize: MainAxisSize.min,
                                  children: [
                                    for (var i = 0;
                                        i < destinations.length;
                                        i++)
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
      );
}
