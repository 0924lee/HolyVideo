import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:Lee_park/core/settings.dart';
import 'package:Lee_park/ui/kit/glass.dart';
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

  test('liquidNavGlass defaults on', () {
    expect(AppSettings.instance.liquidNavGlass, isTrue);
  });

  test('FloatingNavMetrics.reserve covers dock chrome', () {
    expect(
      FloatingNavMetrics.barHeight +
          FloatingNavMetrics.marginBottom +
          FloatingNavMetrics.shadowRoom,
      82,
    );
  });

  test('ParkText.serif follows system style', () {
    const base = TextStyle(fontSize: 18, fontWeight: FontWeight.w500);
    expect(identical(ParkText.serif(base), base) || ParkText.serif(base) == base, isTrue);
    expect(ParkText.serif(base)?.fontFamily, isNull);
  });

  testWidgets('floating dock builds', (tester) async {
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

    await tester.tap(find.text('收藏'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 360));
    expect(find.text('收藏'), findsOneWidget);
  });

  testWidgets('scaffold reserves dock inset under floating bar', (tester) async {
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
    await tester.pumpWidget(
      MaterialApp(
        home: MediaQuery(
          data: const MediaQueryData(size: Size(390, 844)),
          child: AdaptiveNavigationScaffold(
            destinations: destinations,
            selectedIndex: 0,
            onSelected: (_) {},
            body: const ColoredBox(color: Colors.white),
          ),
        ),
      ),
    );
    await tester.pump();
    final expected =
        FloatingNavMetrics.barHeight +
        FloatingNavMetrics.marginBottom +
        FloatingNavMetrics.shadowRoom;
    final pads = tester.widgetList<Padding>(find.byType(Padding));
    expect(
      pads.any((p) {
        final inset = p.padding;
        return inset is EdgeInsets && inset.bottom == expected;
      }),
      isTrue,
      reason: 'body should keep a physical bottom pad of $expected',
    );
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
}
