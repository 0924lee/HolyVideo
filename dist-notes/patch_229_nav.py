#!/usr/bin/env python3
"""1.7.229: remove dock bottom veil band; dark liquid glass closer to HolyLiquidCapsule."""
from pathlib import Path

NAV = Path("/workspace/holyvideo-plaza-import/leepark/lib/ui/kit/platform_navigation.dart")
GLASS = Path("/workspace/holyvideo-plaza-import/leepark/lib/ui/kit/glass.dart")
TEST = Path("/workspace/holyvideo-plaza-import/leepark/test/leepark_floating_chrome_test.dart")
GRADLE = Path("/workspace/holyvideo-plaza-import/app/build.gradle.kts")

nav = NAV.read_text()
glass = GLASS.read_text()
test = TEST.read_text()

# --- 1) Replace painted _DockBottomVeil with clear spacer; dark-adapted chrome ---
old_chrome = '''                              // HolyLiquidCapsule: surfaceContainer @ 0.4 + 细边高光。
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
                                    );'''

new_chrome = '''                              // 对齐 HolyLiquidCapsule：surfaceContainer@0.4；深色压低折射/高光，避免灰白发亮。
                              final scheme = context.colors;
                              final chrome = liquid
                                  ? LiquidGlassSurface(
                                      shape: _shape,
                                      fillOpacity: 0.40,
                                      tint: scheme.surfaceContainer,
                                      sigma: 4,
                                      refract: dark ? 0.28 : 0.55,
                                      rim: dark ? 0.18 : 0.42,
                                      sheen: dark ? 0.08 : 0.40,
                                      rimAlpha: dark ? 0.12 : 0.42,
                                      child: const SizedBox.expand(),
                                    )
                                  : GlassSurface(
                                      shape: _shape,
                                      opacity: 0.40,
                                      color: scheme.surfaceContainer,
                                      sigma: 16,
                                      child: const SizedBox.expand(),
                                    );'''

if old_chrome not in nav:
    raise SystemExit('chrome block not found')
nav = nav.replace(old_chrome, new_chrome, 1)

old_veil_call = '''            _DockBottomVeil(height: bottomMargin),'''
new_veil_call = '''            // 只要透明垫高把胶囊抬离手势条；不要再铺全宽毛玻璃条（1.7.228 那条横贯遮挡）。
            Semantics(
              label: 'leepark-dock-clear-229',
              child: SizedBox(height: bottomMargin, width: double.infinity),
            ),'''

if old_veil_call not in nav:
    raise SystemExit('veil call not found')
nav = nav.replace(old_veil_call, new_veil_call, 1)

# Remove the whole _DockBottomVeil class (no longer used)
old_veil_class = '''/// 胶囊下方到物理底边：与胶囊同一套毛玻璃，更低不透明度，透出背后列表。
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
    // 比胶囊更透，保证手势条区域仍能透出列表（勿改实心黑垫脚）。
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
    );
  }
}

'''

if old_veil_class not in nav:
    raise SystemExit('veil class not found')
nav = nav.replace(old_veil_class, '', 1)

# Soften selected lens sheen/rim in dark (match EdgeStroke white@~0.12 feel)
old_lens_rim = '''    final rim = BorderSide(
      color: Colors.white.withValues(alpha: dark ? 0.28 : 0.40),
      width: 1.0,
    );'''
new_lens_rim = '''    final rim = BorderSide(
      // HolyLiquid EdgeStroke base is white@0.12; keep light mode a bit stronger for read.
      color: Colors.white.withValues(alpha: dark ? 0.14 : 0.40),
      width: 1.0,
    );'''
if old_lens_rim not in nav:
    raise SystemExit('lens rim not found')
nav = nav.replace(old_lens_rim, new_lens_rim, 1)

old_sheen = '''    final sheen = LinearGradient(
      begin: Alignment.topCenter,
      end: Alignment.bottomCenter,
      colors: [
        Colors.white.withValues(alpha: dark ? 0.22 : 0.34),
        Colors.white.withValues(alpha: 0.0),
      ],
      stops: const [0.0, 0.42],
    );'''
new_sheen = '''    final sheen = LinearGradient(
      begin: Alignment.topCenter,
      end: Alignment.bottomCenter,
      colors: [
        Colors.white.withValues(alpha: dark ? 0.08 : 0.34),
        Colors.white.withValues(alpha: 0.0),
      ],
      stops: const [0.0, 0.42],
    );'''
if old_sheen not in nav:
    raise SystemExit('lens sheen not found')
nav = nav.replace(old_sheen, new_sheen, 1)

NAV.write_text(nav)
print('patched nav')

# --- 2) glass.dart: optional tint / sheen / rimAlpha; GlassSurface optional color ---
old_gs = '''class GlassSurface extends StatelessWidget {
  const GlassSurface({
    super.key,
    required this.child,
    this.edge = GlassEdge.none,
    this.sigma = 22,
    this.opacity,
    this.shape,
    this.shadow = true,
  });

  final Widget child;
  final GlassEdge edge;
  final double sigma;

  /// 覆盖默认半透明表面色；null 时按明暗主题取 surface。
  final double? opacity;

  /// 非空时按形状裁剪（悬浮胶囊用）。
  final ShapeBorder? shape;

  /// 阴影画在裁剪外；嵌套透镜时应关掉，避免双影或被上层挡住。
  final bool shadow;

  @override
  Widget build(BuildContext context) {
    final scheme = context.colors;
    final dark = Theme.of(context).brightness == Brightness.dark;
    final alpha = opacity ?? (dark ? 0.64 : 0.70);
    final fill = scheme.surface.withValues(alpha: alpha);'''

new_gs = '''class GlassSurface extends StatelessWidget {
  const GlassSurface({
    super.key,
    required this.child,
    this.edge = GlassEdge.none,
    this.sigma = 22,
    this.opacity,
    this.color,
    this.shape,
    this.shadow = true,
  });

  final Widget child;
  final GlassEdge edge;
  final double sigma;

  /// 覆盖默认半透明表面色；null 时按明暗主题取 surface。
  final double? opacity;

  /// 覆盖填充色（底栏用 surfaceContainer 对齐 HolyLiquid）。
  final Color? color;

  /// 非空时按形状裁剪（悬浮胶囊用）。
  final ShapeBorder? shape;

  /// 阴影画在裁剪外；嵌套透镜时应关掉，避免双影或被上层挡住。
  final bool shadow;

  @override
  Widget build(BuildContext context) {
    final scheme = context.colors;
    final dark = Theme.of(context).brightness == Brightness.dark;
    final alpha = opacity ?? (dark ? 0.64 : 0.70);
    final fill = (color ?? scheme.surface).withValues(alpha: alpha);'''

if old_gs not in glass:
    raise SystemExit('GlassSurface header not found')
glass = glass.replace(old_gs, new_gs, 1)

old_lgs = '''class LiquidGlassSurface extends StatefulWidget {
  const LiquidGlassSurface({
    super.key,
    required this.child,
    required this.shape,
    this.enabled = true,
    this.sigma = 16,
    this.fillOpacity,
    this.refract,
    this.rim,
    this.shadow = true,
    this.highlight = true,
  });

  final Widget child;
  final ShapeBorder shape;
  final bool enabled;
  final double sigma;
  final double? fillOpacity;

  /// 覆盖默认折射强度（0..1）。
  final double? refract;

  /// 覆盖默认边缘高光（0..1）。
  final double? rim;

  /// 阴影画在裁剪外。
  final bool shadow;

  /// 细白描边，增强分层可读性。
  final bool highlight;'''

new_lgs = '''class LiquidGlassSurface extends StatefulWidget {
  const LiquidGlassSurface({
    super.key,
    required this.child,
    required this.shape,
    this.enabled = true,
    this.sigma = 16,
    this.fillOpacity,
    this.tint,
    this.refract,
    this.rim,
    this.sheen,
    this.rimAlpha,
    this.shadow = true,
    this.highlight = true,
  });

  final Widget child;
  final ShapeBorder shape;
  final bool enabled;
  final double sigma;
  final double? fillOpacity;

  /// 覆盖着色（HolyLiquid 用 surfaceContainer；默认 surface）。
  final Color? tint;

  /// 覆盖默认折射强度（0..1）。
  final double? refract;

  /// 覆盖默认边缘高光（0..1）。
  final double? rim;

  /// 顶部白色 sheen 强度（0..1）；深色底栏应压低，避免灰白发亮。
  final double? sheen;

  /// 细白描边不透明度；对齐 EdgeStroke white@0.12。
  final double? rimAlpha;

  /// 阴影画在裁剪外。
  final bool shadow;

  /// 细白描边，增强分层可读性。
  final bool highlight;'''

if old_lgs not in glass:
    raise SystemExit('LiquidGlassSurface header not found')
glass = glass.replace(old_lgs, new_lgs, 1)

# Update GlassSurface fallback inside LiquidGlass to pass tint as color
old_fallback = '''      return GlassSurface(
        shape: widget.shape,
        sigma: widget.sigma,
        opacity: widget.fillOpacity,
        shadow: widget.shadow,
        child: widget.child,
      );'''
new_fallback = '''      return GlassSurface(
        shape: widget.shape,
        sigma: widget.sigma,
        opacity: widget.fillOpacity,
        color: widget.tint,
        shadow: widget.shadow,
        child: widget.child,
      );'''
if old_fallback not in glass:
    raise SystemExit('liquid fallback not found')
glass = glass.replace(old_fallback, new_fallback, 1)

old_build_tint = '''    final scheme = context.colors;
    final dark = Theme.of(context).brightness == Brightness.dark;
    // 更透的填充，让背后内容与边缘折射可读；过实会像实心胶囊。
    final alpha = widget.fillOpacity ?? (dark ? 0.26 : 0.28);
    final tint = scheme.surface;
    final shader = _shader!;
    // u_size (0,1) 由引擎写入；其后是自写 uniform。
    shader.setFloat(2, widget.refract ?? (dark ? 1.05 : 0.92)); // u_refract
    shader.setFloat(3, widget.rim ?? (dark ? 0.62 : 0.55)); // u_rim
    shader.setFloat(4, tint.r);
    shader.setFloat(5, tint.g);
    shader.setFloat(6, tint.b);
    shader.setFloat(7, alpha);

    final blur = widget.sigma;
    final filter = ui.ImageFilter.compose(
      outer: ui.ImageFilter.shader(shader, filterQuality: FilterQuality.low),
      inner: ui.ImageFilter.blur(sigmaX: blur, sigmaY: blur),
    );

    // EdgeStroke-like thin white rim (HolyLiquidCapsule bodyFront ~0.75 of soft specular).
    final rimSide = widget.highlight && widget.shape is OutlinedBorder
        ? BorderSide(
            color: Colors.white.withValues(alpha: dark ? 0.30 : 0.42),
            width: 1.0,
          )
        : BorderSide.none;

    // 分层：模糊裁进形状；描边与顶缘高光叠在裁剪之上，避免「上半截断」。
    final pane = Stack(
      fit: StackFit.passthrough,
      clipBehavior: Clip.none,
      children: [
        Positioned.fill(
          child: ClipPath(
            clipper: ShapeBorderClipper(shape: widget.shape),
            child: BackdropFilter(
              filter: filter,
              child: ColoredBox(
                color: tint.withValues(alpha: alpha * 0.38),
              ),
            ),
          ),
        ),
        if (widget.highlight)
          Positioned.fill(
            child: IgnorePointer(
              child: ClipPath(
                clipper: ShapeBorderClipper(shape: widget.shape),
                child: const DecoratedBox(
                  decoration: BoxDecoration(
                    gradient: LinearGradient(
                      begin: Alignment.topCenter,
                      end: Alignment.bottomCenter,
                      colors: [
                        Color(0x66FFFFFF),
                        Color(0x00FFFFFF),
                      ],
                      stops: [0.0, 0.42],
                    ),
                  ),
                ),
              ),
            ),
          ),'''

new_build_tint = '''    final scheme = context.colors;
    final dark = Theme.of(context).brightness == Brightness.dark;
    // 更透的填充，让背后内容与边缘折射可读；过实会像实心胶囊。
    final alpha = widget.fillOpacity ?? (dark ? 0.26 : 0.28);
    final tint = widget.tint ?? scheme.surface;
    final shader = _shader!;
    // u_size (0,1) 由引擎写入；其后是自写 uniform。
    shader.setFloat(2, widget.refract ?? (dark ? 1.05 : 0.92)); // u_refract
    shader.setFloat(3, widget.rim ?? (dark ? 0.62 : 0.55)); // u_rim
    shader.setFloat(4, tint.r);
    shader.setFloat(5, tint.g);
    shader.setFloat(6, tint.b);
    shader.setFloat(7, alpha);

    final blur = widget.sigma;
    final filter = ui.ImageFilter.compose(
      outer: ui.ImageFilter.shader(shader, filterQuality: FilterQuality.low),
      inner: ui.ImageFilter.blur(sigmaX: blur, sigmaY: blur),
    );

    // EdgeStroke-like thin white rim (HolyLiquidCapsule ~ white@0.12).
    final rimA = widget.rimAlpha ?? (dark ? 0.30 : 0.42);
    final rimSide = widget.highlight && widget.shape is OutlinedBorder
        ? BorderSide(
            color: Colors.white.withValues(alpha: rimA),
            width: 1.0,
          )
        : BorderSide.none;

    final sheenA = (widget.sheen ?? (dark ? 0.28 : 0.40)).clamp(0.0, 1.0);
    final sheenTop = Color.fromRGBO(255, 255, 255, sheenA);

    // 分层：模糊裁进形状；描边与顶缘高光叠在裁剪之上，避免「上半截断」。
    final pane = Stack(
      fit: StackFit.passthrough,
      clipBehavior: Clip.none,
      children: [
        Positioned.fill(
          child: ClipPath(
            clipper: ShapeBorderClipper(shape: widget.shape),
            child: BackdropFilter(
              filter: filter,
              child: ColoredBox(
                color: tint.withValues(alpha: alpha * 0.38),
              ),
            ),
          ),
        ),
        if (widget.highlight && sheenA > 0)
          Positioned.fill(
            child: IgnorePointer(
              child: ClipPath(
                clipper: ShapeBorderClipper(shape: widget.shape),
                child: DecoratedBox(
                  decoration: BoxDecoration(
                    gradient: LinearGradient(
                      begin: Alignment.topCenter,
                      end: Alignment.bottomCenter,
                      colors: [
                        sheenTop,
                        const Color(0x00FFFFFF),
                      ],
                      stops: const [0.0, 0.42],
                    ),
                  ),
                ),
              ),
            ),
          ),'''

if old_build_tint not in glass:
    raise SystemExit('liquid build tint block not found')
glass = glass.replace(old_build_tint, new_build_tint, 1)

GLASS.write_text(glass)
print('patched glass')

# --- 3) tests ---
old_veil_test = '''  testWidgets('bottom veil frosts the system inset strip', (tester) async {
    final destinations = [
      const NavigationDestination(
        icon: Icon(Icons.home_outlined),
        selectedIcon: Icon(Icons.home),
        label: '发现',
      ),
      const NavigationDestination(
        icon: Icon(Icons.favorite_outline),
        selectedIcon: Icon(Icons.favorite),
        label: '收藏',
      ),
    ];
    await tester.pumpWidget(
      MaterialApp(
        home: MediaQuery(
          data: const MediaQueryData(
            size: Size(390, 844),
            viewPadding: EdgeInsets.only(bottom: 34),
          ),
          child: Scaffold(
            backgroundColor: Colors.transparent,
            body: Stack(
              children: [
                const ColoredBox(color: Colors.blue, child: SizedBox.expand()),
                Align(
                  alignment: Alignment.bottomCenter,
                  child: PlatformNavigation(
                    destinations: destinations,
                    selectedIndex: 0,
                    onSelected: (_) {},
                    wide: false,
                    floating: true,
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
    await tester.pump();
    // Capsule + bottom veil share GlassSurface / LiquidGlassSurface (BackdropFilter inside).
    expect(
      find.byType(LiquidGlassSurface).evaluate().isNotEmpty ||
          find.byType(GlassSurface).evaluate().isNotEmpty,
      isTrue,
    );
    expect(find.byType(BackdropFilter), findsWidgets);
    expect(find.text('发现'), findsOneWidget);
  });'''

new_veil_test = '''  testWidgets('dock gap under capsule is clear, glass only on capsule', (tester) async {
    final destinations = [
      const NavigationDestination(
        icon: Icon(Icons.home_outlined),
        selectedIcon: Icon(Icons.home),
        label: '发现',
      ),
      const NavigationDestination(
        icon: Icon(Icons.favorite_outline),
        selectedIcon: Icon(Icons.favorite),
        label: '收藏',
      ),
    ];
    await tester.pumpWidget(
      MaterialApp(
        home: MediaQuery(
          data: const MediaQueryData(
            size: Size(390, 844),
            viewPadding: EdgeInsets.only(bottom: 34),
          ),
          child: Scaffold(
            backgroundColor: Colors.transparent,
            body: Stack(
              children: [
                const ColoredBox(color: Colors.blue, child: SizedBox.expand()),
                Align(
                  alignment: Alignment.bottomCenter,
                  child: PlatformNavigation(
                    destinations: destinations,
                    selectedIndex: 0,
                    onSelected: (_) {},
                    wide: false,
                    floating: true,
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
    await tester.pump();
    // Capsule still frosts; the under-capsule gap must not paint another full-width glass strip.
    expect(
      find.byType(LiquidGlassSurface).evaluate().isNotEmpty ||
          find.byType(GlassSurface).evaluate().isNotEmpty,
      isTrue,
    );
    expect(find.bySemanticsLabel('leepark-dock-clear-229'), findsOneWidget);
    expect(find.text('发现'), findsOneWidget);
    final navSrc = File('lib/ui/kit/platform_navigation.dart').readAsStringSync();
    expect(navSrc.contains('_DockBottomVeil'), isFalse);
    expect(navSrc.contains('leepark-dock-clear-229'), isTrue);
  });'''

if old_veil_test not in test:
    raise SystemExit('veil test not found')
test = test.replace(old_veil_test, new_veil_test, 1)

old_marker = '''    final veil = File('lib/ui/kit/platform_navigation.dart').readAsStringSync();
    expect(
      veil.contains('leepark-dock-veil-228') ||
          veil.contains('leepark-dock-veil-202'),
      isTrue,
    );
    expect(veil.contains('fillOpacity: opacity') || veil.contains('GlassSurface'), isTrue);'''

new_marker = '''    final veil = File('lib/ui/kit/platform_navigation.dart').readAsStringSync();
    expect(veil.contains('leepark-dock-clear-229'), isTrue);
    expect(veil.contains('_DockBottomVeil'), isFalse);
    expect(veil.contains('LiquidGlassSurface') || veil.contains('GlassSurface'), isTrue);'''

if old_marker not in test:
    raise SystemExit('marker assertion not found')
test = test.replace(old_marker, new_marker, 1)
TEST.write_text(test)
print('patched test')

gradle = GRADLE.read_text()
g2 = gradle.replace('versionCode = 253', 'versionCode = 254', 1)
g2 = g2.replace('versionName = "1.7.228"', 'versionName = "1.7.229"', 1)
if g2 == gradle:
    raise SystemExit('version bump failed')
GRADLE.write_text(g2)
print('bumped 1.7.229 / 254')
print('OK')
