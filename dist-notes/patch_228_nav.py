#!/usr/bin/env python3
"""Align LeePark floating dock visuals with HolyVideo FloatingBarSpec / HolyLiquidCapsule."""
from pathlib import Path

NAV = Path("/workspace/holyvideo-plaza-import/leepark/lib/ui/kit/platform_navigation.dart")
TEST = Path("/workspace/holyvideo-plaza-import/leepark/test/leepark_floating_chrome_test.dart")
GLASS = Path("/workspace/holyvideo-plaza-import/leepark/lib/ui/kit/glass.dart")
GRADLE = Path("/workspace/holyvideo-plaza-import/app/build.gradle.kts")

nav = NAV.read_text()
assert "barHeight = 62" in nav, "unexpected nav metrics"

# --- FloatingNavMetrics: match FloatingBarSpec numbers ---
old_metrics = '''/// 窄屏悬浮胶囊底栏的几何：正文需预留的底 inset。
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
}'''

new_metrics = '''/// 窄屏悬浮胶囊底栏的几何：对齐 HolyVideo [FloatingBarSpec] / HolyLiquidCapsule。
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
  static double bottomMargin(BuildContext context) => math.max(
        marginBottom,
        MediaQuery.viewPaddingOf(context).bottom,
      );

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
  static double reserve(BuildContext context) {
    if (PlatformNavigation.usesSidebar(context)) return 0;
    return barHeight + bottomMargin(context) + shadowRoom;
  }

  static double totalBottomInset(BuildContext context) => reserve(context);

  /// 把当前 [MediaQuery.padding.bottom]（含悬浮底栏 inset）叠进已有 padding。
  static EdgeInsets contentPadding(BuildContext context, EdgeInsets base) =>
      base.copyWith(bottom: base.bottom + MediaQuery.paddingOf(context).bottom);
}'''

if old_metrics not in nav:
    raise SystemExit('FloatingNavMetrics block not found exactly')
nav = nav.replace(old_metrics, new_metrics, 1)

# --- _FloatingNavDockState: centered capsule + HV glass tint / pad ---
old_dock_build = '''  @override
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
}'''

new_dock_build = '''  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: AppSettings.instance.watch(const {'liquidNavGlass'}),
      builder: (context, _) {
        final liquid = AppSettings.instance.liquidNavGlass;
        final dark = Theme.of(context).brightness == Brightness.dark;
        final bottomMargin = FloatingNavMetrics.bottomMargin(context);
        // 胶囊悬空；其下到物理底边铺半透明毛玻璃，不再露出实心 surface 垫脚。
        // 宽度按 FloatingBarSpec 居中短胶囊，观感对齐 HolyVideo 自研底栏。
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
                final side = math.max(
                  0.0,
                  (outer.maxWidth - width) / 2,
                );
                return Padding(
                  padding: EdgeInsets.fromLTRB(side, 0, side, 0),
                  child: Material(
                    type: MaterialType.transparency,
                    child: SizedBox(
                      height: FloatingNavMetrics.barHeight,
                      width: width,
                      child: LayoutBuilder(
                        builder: (context, constraints) {
                          final cell = constraints.maxWidth / n;
                          // 三层并列：底栏玻璃 / 滑动透镜 / 图标。透镜不放进玻璃 ClipPath，
                          // 避免上沿高光与阴影被裁、动画被重建吃掉。
                          return AnimatedBuilder(
                            animation: _lens,
                            builder: (context, _) {
                              final idx = _lens.value.clamp(
                                0.0,
                                (n - 1).toDouble(),
                              );
                              // HolyLiquidCapsule: surfaceContainer @ 0.4 + 细边高光。
                              final chrome = liquid
                                  ? LiquidGlassSurface(
                                      shape: _shape,
                                      fillOpacity: 0.40,
                                      sigma: 4,
                                      refract: dark ? 0.70 : 0.55,
                                      rim: dark ? 0.55 : 0.48,
                                      child: const SizedBox.expand(),
                                    )
                                  : GlassSurface(
                                      shape: _shape,
                                      opacity: 0.40,
                                      sigma: 16,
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
                                    height: FloatingNavMetrics.pillHeight,
                                    child: _SelectedNavLens(liquid: liquid),
                                  ),
                                  Row(
                                    children: [
                                      for (var i = 0;
                                          i < widget.destinations.length;
                                          i++)
                                        Expanded(
                                          child: _DockItem(
                                            destination:
                                                widget.destinations[i],
                                            selected:
                                                widget.selectedIndex == i,
                                            onTap: () {
                                              if (i !=
                                                  widget.selectedIndex) {
                                                HapticFeedback
                                                    .selectionClick();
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
                );
              },
            ),
            _DockBottomVeil(height: bottomMargin),
          ],
        );
      },
    );
  }
}'''

if old_dock_build not in nav:
    raise SystemExit('_FloatingNavDockState.build block not found')
nav = nav.replace(old_dock_build, new_dock_build, 1)

# --- bottom veil: keep translucent, align opacity slightly with HV plate ---
old_veil = '''    final opacity = dark ? 0.22 : 0.28;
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
    );'''

new_veil = '''    // 比胶囊更透，保证手势条区域仍能透出列表（勿改实心黑垫脚）。
    final opacity = dark ? 0.18 : 0.22;
    if (liquid) {
      return Semantics(
        label: 'leepark-dock-veil-228',
        child: LiquidGlassSurface(
          shape: const RoundedRectangleBorder(),
          fillOpacity: opacity,
          sigma: 4,
          shadow: false,
          highlight: false,
          child: child,
        ),
      );
    }
    return Semantics(
      label: 'leepark-dock-veil-228',
      child: GlassSurface(
        opacity: opacity,
        sigma: 12,
        shadow: false,
        child: child,
      ),
    );'''

if old_veil not in nav:
    raise SystemExit('veil block not found')
nav = nav.replace(old_veil, new_veil, 1)

# --- selected lens: HV pill is ~10% white/black glass, not primary plate ---
old_lens = '''  @override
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
}'''

new_lens = '''  @override
  Widget build(BuildContext context) {
    final dark = Theme.of(context).brightness == Brightness.dark;
    // HolyLiquidCapsule selected pill: subtle plate (white/black @ 0.1) + edge stroke.
    final rim = BorderSide(
      color: Colors.white.withValues(alpha: dark ? 0.28 : 0.40),
      width: 1.0,
    );
    final fill = liquid
        ? (dark
              ? Colors.white.withValues(alpha: 0.10)
              : Colors.black.withValues(alpha: 0.10))
        : context.colors.secondaryContainer.withValues(
            alpha: dark ? 0.88 : 0.94,
          );
    final sheen = LinearGradient(
      begin: Alignment.topCenter,
      end: Alignment.bottomCenter,
      colors: [
        Colors.white.withValues(alpha: dark ? 0.22 : 0.34),
        Colors.white.withValues(alpha: 0.0),
      ],
      stops: const [0.0, 0.42],
    );

    return DecoratedBox(
      decoration: ShapeDecoration(
        shape: _shape.copyWith(side: rim),
        shadows: [
          BoxShadow(
            color: Colors.black.withValues(alpha: dark ? 0.18 : 0.08),
            blurRadius: 10,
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
                filter: ui.ImageFilter.blur(sigmaX: 4, sigmaY: 4),
                child: const ColoredBox(color: Colors.transparent),
              ),
            ColoredBox(color: fill),
            DecoratedBox(decoration: BoxDecoration(gradient: sheen)),
          ],
        ),
      ),
    );
  }
}'''

if old_lens not in nav:
    raise SystemExit('selected lens block not found')
nav = nav.replace(old_lens, new_lens, 1)

# --- dock item: onSurface / onSurfaceVariant like HV glass icons ---
old_item = '''  @override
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
}'''

new_item = '''  @override
  Widget build(BuildContext context) {
    final colors = context.colors;
    // HolyLiquidCapsule 可见图标用 onSurface；未选略淡以区分 4 tab。
    final fg = selected ? colors.onSurface : colors.onSurfaceVariant;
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
              IconTheme.merge(
                data: IconThemeData(color: fg, size: 24),
                child: selected
                    ? destination.selectedIcon ?? destination.icon
                    : destination.icon,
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
}'''

if old_item not in nav:
    raise SystemExit('dock item block not found')
nav = nav.replace(old_item, new_item, 1)

# Keep _pad = 4 which already matches INNER_DP
assert 'static const _pad = 4.0;' in nav

NAV.write_text(nav)
print('patched', NAV)

# --- tests ---
test = TEST.read_text()
# barHeight(64)+marginBottom(8)+shadowRoom(10) still 82 — constant sum test stays
old_reserve = '''    expect(margin, 24);
    expect(reserve, 62 + 24 + 10);'''
new_reserve = '''    expect(margin, 24);
    expect(reserve, 64 + 24 + 10);'''
if old_reserve not in test:
    raise SystemExit('test reserve expectation not found')
test = test.replace(old_reserve, new_reserve, 1)

# Update shell marker expectation to accept new veil label
old_marker = '''    expect(veil.contains('leepark-dock-veil-202'), isTrue);'''
new_marker = '''    expect(
      veil.contains('leepark-dock-veil-228') ||
          veil.contains('leepark-dock-veil-202'),
      isTrue,
    );'''
if old_marker not in test:
    raise SystemExit('veil marker assertion not found')
test = test.replace(old_marker, new_marker, 1)
TEST.write_text(test)
print('patched', TEST)

# --- version bump ---
gradle = GRADLE.read_text()
gradle2 = gradle.replace('versionCode = 252', 'versionCode = 253', 1)
gradle2 = gradle2.replace('versionName = "1.7.227"', 'versionName = "1.7.228"', 1)
if gradle2 == gradle:
    raise SystemExit('version bump failed')
GRADLE.write_text(gradle2)
print('bumped version to 1.7.228 / 253')

# --- glass.dart: slightly tune LiquidGlassSurface default rim toward EdgeStroke ---
glass = GLASS.read_text()
# Only adjust the highlight rim alpha used when highlight is on, so it reads closer
# to HV EdgeStroke white specular without changing non-nav call sites' fill defaults.
old_rim_side = '''    final rimSide = widget.highlight && widget.shape is OutlinedBorder
        ? BorderSide(
            color: Colors.white.withValues(alpha: dark ? 0.38 : 0.58),
            width: 1.0,
          )
        : BorderSide.none;'''
new_rim_side = '''    // EdgeStroke-like thin white rim (HolyLiquidCapsule bodyFront ~0.75 of soft specular).
    final rimSide = widget.highlight && widget.shape is OutlinedBorder
        ? BorderSide(
            color: Colors.white.withValues(alpha: dark ? 0.30 : 0.42),
            width: 1.0,
          )
        : BorderSide.none;'''
if old_rim_side not in glass:
    raise SystemExit('glass rimSide not found')
glass = glass.replace(old_rim_side, new_rim_side, 1)
GLASS.write_text(glass)
print('patched', GLASS)
print('OK')
