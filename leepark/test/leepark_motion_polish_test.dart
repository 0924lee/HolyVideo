import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:Lee_park/ui/kit/glass.dart';
import 'package:Lee_park/ui/kit/spring_page_transitions.dart';
import 'package:Lee_park/ui/kit/sticky_segmented.dart';
import 'package:Lee_park/ui/kit/theme_fade.dart';
import 'package:Lee_park/ui/kit/tokens.dart';
import 'package:Lee_park/ui/widgets/cover_hero.dart';

void main() {
  test('Radii exposes superellipse shapes', () {
    expect(Radii.superellipseSmall, isA<RoundedSuperellipseBorder>());
    expect(Radii.superellipseMedium.borderRadius, Radii.medium);
  });

  testWidgets('GlassSurface wraps child without laying BackdropFilter on null child',
      (tester) async {
    await tester.pumpWidget(
      const MaterialApp(
        home: Scaffold(
          body: GlassSurface(
            edge: GlassEdge.top,
            child: SizedBox(height: 48, child: Text('bar')),
          ),
        ),
      ),
    );
    expect(find.text('bar'), findsOneWidget);
    expect(find.byType(BackdropFilter), findsOneWidget);
  });

  testWidgets('StickySegmented moves selection', (tester) async {
    var value = 'a';
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: StatefulBuilder(
            builder: (context, setState) => StickySegmented<String>(
              expanded: true,
              values: const ['a', 'b', 'c'],
              value: value,
              labelOf: (v) => v.toUpperCase(),
              onChanged: (v) => setState(() => value = v),
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text('B'));
    await tester.pumpAndSettle();
    expect(value, 'b');
  });

  testWidgets('ThemeSwitchFade shows a veil after brightness flip', (tester) async {
    var brightness = Brightness.light;
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: StatefulBuilder(
            builder: (context, setState) {
              final surface = Theme.of(context).colorScheme.surface;
              return Stack(
                children: [
                  ThemeSwitchFade(
                    brightness: brightness,
                    surface: surface,
                    child: Center(child: Text(brightness.name)),
                  ),
                  Align(
                    alignment: Alignment.bottomCenter,
                    child: TextButton(
                      onPressed: () => setState(() {
                        brightness = Brightness.dark;
                      }),
                      child: const Text('flip'),
                    ),
                  ),
                ],
              );
            },
          ),
        ),
      ),
    );
    await tester.tap(find.text('flip'));
    await tester.pump();
    expect(find.byType(FadeTransition), findsWidgets);
  });

  test('SpringPageTransitionsBuilder exposes motion durations', () {
    const builder = SpringPageTransitionsBuilder();
    expect(builder.transitionDuration, Motion.long);
    expect(builder.reverseTransitionDuration, Motion.medium);
  });

  testWidgets('CoverHero without tag is a passthrough', (tester) async {
    await tester.pumpWidget(
      const MaterialApp(
        home: CoverHero(tag: null, child: Text('plain')),
      ),
    );
    expect(find.byType(Hero), findsNothing);
    expect(find.text('plain'), findsOneWidget);
  });
}
