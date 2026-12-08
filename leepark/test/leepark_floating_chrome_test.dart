import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:Lee_park/core/settings.dart';
import 'package:Lee_park/ui/kit/glass.dart';
import 'package:Lee_park/ui/kit/platform_navigation.dart';
import 'package:Lee_park/ui/kit/tokens.dart';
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
    // 默认开液态；着色器未就绪时 LiquidGlassSurface 会回落 GlassSurface。
    expect(
      find.byType(LiquidGlassSurface).evaluate().isNotEmpty ||
          find.byType(GlassSurface).evaluate().isNotEmpty,
      isTrue,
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
