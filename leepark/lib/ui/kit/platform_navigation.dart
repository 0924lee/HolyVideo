import 'package:flutter/material.dart';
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

  /// 底栏 + 底外边距（不含系统安全区）。
  static double reserve(BuildContext context) {
    if (PlatformNavigation.usesSidebar(context)) return 0;
    return barHeight + marginBottom + shadowRoom;
  }

  static double totalBottomInset(BuildContext context) =>
      reserve(context) + MediaQuery.viewPaddingOf(context).bottom;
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

class _FloatingNavDock extends StatelessWidget {
  const _FloatingNavDock({
    required this.destinations,
    required this.selectedIndex,
    required this.onSelected,
  });

  final List<NavigationDestination> destinations;
  final int selectedIndex;
  final ValueChanged<int> onSelected;

  static const _shape = StadiumBorder();

  @override
  Widget build(BuildContext context) {
    final safe = MediaQuery.viewPaddingOf(context).bottom;
    return ListenableBuilder(
      listenable: AppSettings.instance.watch(const {'liquidNavGlass'}),
      builder: (context, _) {
        final liquid = AppSettings.instance.liquidNavGlass;
        final bar = Row(
          children: [
            for (var i = 0; i < destinations.length; i++)
              Expanded(
                child: _DockItem(
                  destination: destinations[i],
                  selected: i == selectedIndex,
                  onTap: () {
                    if (i != selectedIndex) {
                      HapticFeedback.selectionClick();
                    }
                    onSelected(i);
                  },
                ),
              ),
          ],
        );
        final glass = liquid
            ? LiquidGlassSurface(
                shape: _shape,
                child: SizedBox(
                  height: FloatingNavMetrics.barHeight,
                  child: bar,
                ),
              )
            : GlassSurface(
                shape: _shape,
                opacity: Theme.of(context).brightness == Brightness.dark
                    ? 0.78
                    : 0.84,
                child: SizedBox(
                  height: FloatingNavMetrics.barHeight,
                  child: bar,
                ),
              );
        return Padding(
          padding: EdgeInsets.fromLTRB(
            FloatingNavMetrics.marginH,
            0,
            FloatingNavMetrics.marginH,
            FloatingNavMetrics.marginBottom + safe,
          ),
          child: Material(
            type: MaterialType.transparency,
            child: glass,
          ),
        );
      },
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
              final dockReserve = phoneDock && !hideDock
                  ? FloatingNavMetrics.reserve(context)
                  : 0.0;
              final mq = MediaQuery.of(context);
              final paddedPages = dockReserve > 0
                  ? MediaQuery(
                      data: mq.copyWith(
                        padding: mq.padding.copyWith(
                          bottom: mq.padding.bottom + dockReserve,
                        ),
                        viewPadding: mq.viewPadding.copyWith(
                          bottom: mq.viewPadding.bottom + dockReserve,
                        ),
                      ),
                      child: pages!,
                    )
                  : pages!;

              return Scaffold(
                extendBody: phoneDock,
                // 悬浮胶囊用 Stack 叠，不再占 Scaffold.bottomNavigationBar 实心条。
                bottomNavigationBar: null,
                body: Stack(
                  children: [
                    Positioned.fill(
                      child: Padding(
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
                                child: paddedPages,
                              ),
                            ],
                          ),
                        ),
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
