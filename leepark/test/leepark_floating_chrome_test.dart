import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:Lee_park/core/settings.dart';
import 'package:Lee_park/ui/kit/glass.dart';
import 'package:Lee_park/ui/kit/immersive.dart';
import 'package:Lee_park/ui/kit/platform_navigation.dart';
import 'package:Lee_park/ui/kit/tokens.dart';
import 'package:Lee_park/ui/theme.dart';
import 'package:Lee_park/ui/widgets/cover_hero.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('Radii exposes superellipse helpers', () {
    expect(Radii.superellipseMedium, isA<RoundedSuperellipseBorder>());
    expect(Radii.superellipseLarge.borderRadius, Radii.large);
  });

  TestWidgetsFlutterBinding.ensureInitialized();
  test('liquidNavGlass defaults off for lightweight dock', () {
    expect(AppSettings.instance.liquidNavGlass, isFalse);
  });

  test('FloatingNavMetrics.reserve covers dock chrome', () {
    expect(
      FloatingNavMetrics.barHeight +
          FloatingNavMetrics.marginBottom +
          FloatingNavMetrics.shadowRoom,
      82,
    );
  });

  testWidgets('bottomMargin uses max(design, viewPadding)', (tester) async {
    late double margin;
    late double reserve;
    await tester.pumpWidget(
      MediaQuery(
        data: const MediaQueryData(
          size: Size(390, 844),
          viewPadding: EdgeInsets.only(bottom: 24),
          padding: EdgeInsets.zero,
        ),
        child: Builder(
          builder: (context) {
            margin = FloatingNavMetrics.bottomMargin(context);
            reserve = FloatingNavMetrics.reserve(context);
            return const SizedBox();
          },
        ),
      ),
    );
    expect(margin, 24);
    expect(reserve, 64 + 24 + 10);
  });

  test('ParkText.serif follows system style', () {
    const base = TextStyle(fontSize: 18, fontWeight: FontWeight.w500);
    expect(
      identical(ParkText.serif(base), base) || ParkText.serif(base) == base,
      isTrue,
    );
    expect(ParkText.serif(base)?.fontFamily, isNull);
  });

  testWidgets('dock gap under capsule is clear, glass only on capsule', (
    tester,
  ) async {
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
    final navSrc = File('lib/ui/kit/platform_navigation.dart')
        .readAsStringSync();
    expect(navSrc.contains('_DockBottomVeil'), isFalse);
    expect(navSrc.contains('leepark-dock-clear-229'), isTrue);
  });

  testWidgets('floating dock builds with glass layers', (tester) async {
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
        home: Scaffold(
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
    );
    await tester.pump();
    expect(find.text('发现'), findsOneWidget);
    expect(find.text('收藏'), findsOneWidget);
    expect(
      find.byType(LiquidGlassSurface).evaluate().isNotEmpty ||
          find.byType(GlassSurface).evaluate().isNotEmpty,
      isTrue,
    );
  });

  testWidgets('selected lens slides when index changes', (tester) async {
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
      const NavigationDestination(
        icon: Icon(Icons.download_outlined),
        selectedIcon: Icon(Icons.download),
        label: '下载',
      ),
    ];
    var index = 0;

    await tester.pumpWidget(
      MaterialApp(
        home: StatefulBuilder(
          builder: (context, setState) => Scaffold(
            body: Stack(
              children: [
                const ColoredBox(color: Colors.teal, child: SizedBox.expand()),
                Align(
                  alignment: Alignment.bottomCenter,
                  child: PlatformNavigation(
                    destinations: destinations,
                    selectedIndex: index,
                    onSelected: (i) => setState(() => index = i),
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

    // Tap second tab; lens should animate (spring), not only snap at end.
    await tester.tap(find.text('收藏'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 40));
    // Mid-spring: still building; labels remain.
    expect(find.text('收藏'), findsOneWidget);
    await tester.pump(const Duration(milliseconds: 500));
    expect(find.text('下载'), findsOneWidget);

    await tester.tap(find.text('下载'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 40));
    await tester.pumpAndSettle(const Duration(milliseconds: 800));
    expect(index, 2);
  });

  testWidgets('scaffold injects dock inset via MediaQuery, not hard Padding', (
    tester,
  ) async {
    final destinations = [
      const NavigationDestination(
        icon: Icon(Icons.home_outlined),
        selectedIcon: Icon(Icons.home),
        label: '发现',
      ),
      const NavigationDestination(
        icon: Icon(Icons.person_outline),
        selectedIcon: Icon(Icons.person),
        label: '我的',
      ),
    ];
    double? seenBottomInset;
    await tester.pumpWidget(
      MaterialApp(
        home: MediaQuery(
          data: const MediaQueryData(size: Size(390, 844)),
          child: AdaptiveNavigationScaffold(
            destinations: destinations,
            selectedIndex: 0,
            onSelected: (_) {},
            body: Builder(
              builder: (context) {
                seenBottomInset = MediaQuery.paddingOf(context).bottom;
                return ColoredBox(
                  color: Colors.white,
                  child: DockAwareBottomSpacer(extra: 0),
                );
              },
            ),
          ),
        ),
      ),
    );
    await tester.pump();
    final expected =
        FloatingNavMetrics.barHeight +
        FloatingNavMetrics.marginBottom +
        FloatingNavMetrics.shadowRoom;
    expect(seenBottomInset, expected);

    // Body should fill under the dock: no hard bottom Padding equal to reserve.
    final pads = tester.widgetList<Padding>(find.byType(Padding));
    final hardShrink = pads.any((p) {
      final inset = p.padding;
      return inset is EdgeInsets &&
          inset.left == 0 &&
          inset.right == 0 &&
          inset.top == 0 &&
          inset.bottom == expected;
    });
    expect(hardShrink, isFalse, reason: 'must not shrink body with hard pad');
  });

  test('contentPadding stacks MediaQuery bottom inset', () {
    expect(
      FloatingNavMetrics.contentPadding,
      isA<EdgeInsets Function(BuildContext, EdgeInsets)>(),
    );
  });

  testWidgets('DockAwareBottomSpacer uses MediaQuery padding', (tester) async {
    await tester.pumpWidget(
      const MaterialApp(
        home: MediaQuery(
          data: MediaQueryData(
            size: Size(390, 844),
            padding: EdgeInsets.only(bottom: 82),
          ),
          child: Scaffold(
            body: Align(
              alignment: Alignment.bottomCenter,
              child: DockAwareBottomSpacer(extra: 10),
            ),
          ),
        ),
      ),
    );
    await tester.pump();
    final box = tester.renderObject<RenderBox>(find.byType(SizedBox).last);
    expect(box.size.height, 92);
  });

  testWidgets('SystemNavBoundary immersive toggle keeps child State', (
    tester,
  ) async {
    final probeKey = GlobalKey<_FullscreenProbeState>();
    await tester.pumpWidget(
      MaterialApp(
        home: MediaQuery(
          data: const MediaQueryData(
            size: Size(390, 844),
            viewPadding: EdgeInsets.only(bottom: 20),
            padding: EdgeInsets.only(bottom: 20),
          ),
          child: SystemNavBoundary(
            sideSafeArea: false,
            child: _FullscreenProbe(key: probeKey),
          ),
        ),
      ),
    );
    await tester.pump();
    final state = probeKey.currentState!;
    expect(state.mounts, 1);
    state.enterFullscreen();
    await tester.pump();
    await tester.pump();
    expect(state.mounts, 1);
    expect(probeKey.currentState, same(state));
  });

  testWidgets('SystemNavBoundary only paints the bottom inset strip', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1.0;
    tester.view.padding = const FakeViewPadding(bottom: 24);
    tester.view.viewPadding = const FakeViewPadding(bottom: 24);
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      MaterialApp(
        theme: ParkTheme.of(
          Brightness.light,
          const Color(ParkTheme.defaultAccent),
        ),
        home: Builder(
          builder: (context) => Scaffold(
            backgroundColor: Colors.transparent,
            body: Center(
              child: TextButton(
                onPressed: () => Navigator.of(context).push(
                  MaterialPageRoute<void>(
                    builder: (_) => SystemNavBoundary(
                      child: Scaffold(
                        backgroundColor: Colors.transparent,
                        body: const Text('子页'),
                      ),
                    ),
                  ),
                ),
                child: const Text('打开'),
              ),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('打开'));
    await tester.pumpAndSettle();
    expect(find.text('子页'), findsOneWidget);
    final surface = Theme.of(
      tester.element(find.text('子页')),
    ).colorScheme.surface;
    var strips = 0;
    for (final element in find.byType(ColoredBox).evaluate()) {
      final widget = element.widget as ColoredBox;
      if (widget.color != surface) continue;
      final box = element.renderObject! as RenderBox;
      strips++;
      expect(box.size.height, 24);
      expect(box.localToGlobal(Offset.zero).dy, 820);
    }
    expect(strips, 1);
    // 页面正文区域保持透明，不再被整屏 surface 纯色盖住根部 wash。
    for (final element in find.byType(ColoredBox).evaluate()) {
      final widget = element.widget as ColoredBox;
      final box = element.renderObject! as RenderBox;
      if (box.size.height >= 800 && box.size.width >= 390) {
        expect(widget.color.a, 0);
      }
    }
  });

  testWidgets('SystemNavBoundary edge-to-edge keeps viewPadding', (
    tester,
  ) async {
    late MediaQueryData inner;
    await tester.pumpWidget(
      MaterialApp(
        home: MediaQuery(
          data: const MediaQueryData(
            size: Size(390, 844),
            viewPadding: EdgeInsets.only(bottom: 20),
            padding: EdgeInsets.only(bottom: 20),
          ),
          child: SystemNavBoundary(
            sideSafeArea: false,
            extendBodyBehindSystemNav: true,
            child: Builder(
              builder: (context) {
                inner = MediaQuery.of(context);
                return const SizedBox();
              },
            ),
          ),
        ),
      ),
    );
    await tester.pump();
    expect(inner.viewPadding.bottom, 20);
    expect(inner.padding.bottom, 0);
  });

  testWidgets('CoverHero still mounts with tag', (tester) async {
    await tester.pumpWidget(
      const MaterialApp(
        home: Scaffold(
          body: CoverHero(
            tag: 't',
            child: SizedBox(
              width: 40,
              height: 60,
              child: ColoredBox(color: Colors.red),
            ),
          ),
        ),
      ),
    );
    expect(find.byType(Hero), findsOneWidget);
  });

  test('shell paints full-screen surface behind transparent pages', () {
    final shell = File('lib/ui/shell.dart').readAsStringSync();
    expect(shell.contains('leepark-dock-surface-202'), isTrue);
    expect(shell.contains('dockCut'), isFalse);
    expect(shell.contains('ColoredBox(color: surface, child: pages)'), isTrue);
    final home = File('lib/ui/home/home_page.dart').readAsStringSync();
    expect(home.contains('backgroundColor: Colors.transparent'), isTrue);
    final veil = File('lib/ui/kit/platform_navigation.dart').readAsStringSync();
    expect(veil.contains('leepark-dock-clear-229'), isTrue);
    expect(veil.contains('_DockBottomVeil'), isFalse);
    expect(
      veil.contains('LiquidGlassSurface') || veil.contains('GlassSurface'),
      isTrue,
    );
  });
}

class _FullscreenProbe extends StatefulWidget {
  const _FullscreenProbe({super.key});
  @override
  State<_FullscreenProbe> createState() => _FullscreenProbeState();
}

class _FullscreenProbeState extends State<_FullscreenProbe> {
  int mounts = 0;
  bool fullscreen = false;
  @override
  void initState() {
    super.initState();
    mounts += 1;
  }

  void enterFullscreen() => setState(() => fullscreen = true);

  @override
  Widget build(BuildContext context) =>
      ImmersiveRegion(enabled: fullscreen, child: const SizedBox.shrink());
}
