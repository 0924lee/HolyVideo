import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:Lee_park/core/models.dart';
import 'package:Lee_park/core/performance_governor.dart';
import 'package:Lee_park/ui/kit/components.dart';
import 'package:Lee_park/ui/kit/glass.dart';
import 'package:Lee_park/ui/reader/reader_views.dart';
import 'package:Lee_park/ui/search/aggregate_search_controller.dart';
import 'package:Lee_park/ui/theme.dart';

void main() {
  testWidgets('PageHeader uses glass blur when motion is allowed', (
    tester,
  ) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(appBar: const PageHeader(titleWidget: Text('title'))),
      ),
    );
    expect(
      find.descendant(
        of: find.byType(PageHeader),
        matching: find.byType(BackdropFilter),
      ),
      findsOneWidget,
    );

    await tester.pumpWidget(
      MaterialApp(
        home: Builder(
          builder: (context) => MediaQuery(
            data: MediaQuery.of(context).copyWith(disableAnimations: true),
            child: Scaffold(
              appBar: const PageHeader(titleWidget: Text('title')),
            ),
          ),
        ),
      ),
    );
    await tester.pump();
    expect(
      find.descendant(
        of: find.byType(PageHeader),
        matching: find.byType(BackdropFilter),
      ),
      findsNothing,
    );
  });

  testWidgets('GlassSurface with sigma 0 stays lightweight', (tester) async {
    await tester.pumpWidget(
      const MaterialApp(
        home: Scaffold(
          body: GlassSurface(
            sigma: 0,
            shape: StadiumBorder(),
            child: SizedBox(width: 40, height: 40),
          ),
        ),
      ),
    );
    expect(find.byType(BackdropFilter), findsNothing);
  });

  test('Android route transitions use the lightweight builder', () {
    final theme = ParkTheme.of(
      Brightness.light,
      Color(ParkTheme.defaultAccent),
    );
    expect(
      theme.pageTransitionsTheme.builders[TargetPlatform.android],
      isA<ParkPageTransitionsBuilder>(),
    );
  });

  test('PerformanceGovernor degrades after sustained long frames', () {
    final governor = PerformanceGovernor.instance;
    governor.setReducedForTest(false);
    governor.updateRefreshRate(60);
    expect(governor.reducedEffects, isFalse);

    governor.recordFrames([
      for (var i = 0; i < 12; i++)
        const FrameSample(
          build: Duration(milliseconds: 12),
          raster: Duration(milliseconds: 9),
        ),
    ]);
    expect(governor.reducedEffects, isTrue);
    governor.setReducedForTest(false);
  });

  test('PerformanceGovernor keeps full effects for healthy frames', () {
    final governor = PerformanceGovernor.instance;
    governor.setReducedForTest(false);
    governor.updateRefreshRate(60);
    governor.recordFrames([
      for (var i = 0; i < 12; i++)
        const FrameSample(
          build: Duration(milliseconds: 3),
          raster: Duration(milliseconds: 3),
        ),
    ]);
    expect(governor.reducedEffects, isFalse);
  });

  testWidgets('ReaderFilters skips filter layers when disabled', (
    tester,
  ) async {
    await tester.pumpWidget(
      const MaterialApp(home: ReaderFilters(child: SizedBox())),
    );
    expect(find.byType(ColorFiltered), findsNothing);
    expect(
      find.descendant(
        of: find.byType(ReaderFilters),
        matching: find.byType(Stack),
      ),
      findsNothing,
    );
  });

  test(
    'AggregateSearchController notifies each source result separately',
    () async {
      final controller = AggregateSearchController();
      final first = Completer<WorkPage>();
      final second = Completer<WorkPage>();
      controller.start(['first', 'second'], (source, _) {
        return source == 'first' ? first.future : second.future;
      });
      var firstNotified = 0;
      var secondNotified = 0;
      controller.resultOf('first').addListener(() => firstNotified++);
      controller.resultOf('second').addListener(() => secondNotified++);

      first.complete(WorkPage(items: const [], page: 1, hasNext: false));
      await Future<void>.delayed(const Duration(milliseconds: 10));
      expect(firstNotified, greaterThanOrEqualTo(1));
      expect(secondNotified, 0);
      expect(controller.results['first']!.loading, isFalse);
      expect(controller.results['second']!.loading, isTrue);

      second.complete(WorkPage(items: const [], page: 1, hasNext: false));
      await Future<void>.delayed(const Duration(milliseconds: 10));
      expect(secondNotified, greaterThanOrEqualTo(1));
      controller.dispose();
    },
  );
}
