import 'dart:async';
import 'dart:io';

import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:Lee_park/core/performance_diagnostics.dart';
import 'package:Lee_park/core/performance_governor.dart';
import 'package:Lee_park/images/image_tasks.dart';
import 'package:Lee_park/images/park_image.dart';
import 'package:Lee_park/ui/history/recent_history.dart';
import 'package:Lee_park/ui/kit/catalog_wash.dart';
import 'package:Lee_park/ui/kit/components.dart';
import 'package:Lee_park/ui/kit/glass.dart';
import 'package:Lee_park/ui/kit/glass_menu_button.dart';
import 'package:Lee_park/ui/kit/live_glass_scope.dart';
import 'package:Lee_park/ui/kit/motion.dart';
import 'package:Lee_park/ui/kit/page_activity.dart';
import 'package:Lee_park/ui/kit/platform_navigation.dart';
import 'package:Lee_park/ui/kit/selection_chip.dart';
import 'package:Lee_park/ui/kit/tokens.dart';
import 'package:Lee_park/ui/miuix/miuix.dart';
import 'package:Lee_park/ui/reader/page_preloader.dart';
import 'package:Lee_park/ui/theme.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  testWidgets('PageActivityScope pauses inactive listener and refreshes once', (
    tester,
  ) async {
    final source = ValueNotifier<int>(0);
    final enabled = ValueNotifier<bool>(false);
    final key = GlobalKey<_ActivityProbeState>();
    addTearDown(() {
      source.dispose();
      enabled.dispose();
    });
    await tester.pumpWidget(
      MaterialApp(
        home: ValueListenableBuilder<bool>(
          valueListenable: enabled,
          builder: (context, active, _) => PageActivityScope(
            enabled: active,
            child: _ActivityProbe(key: key, source: source),
          ),
        ),
      ),
    );
    await tester.pump();
    final initialBuilds = key.currentState!.builds;
    expect(key.currentState!.listening, isFalse);

    source.value++;
    await tester.pump();
    expect(key.currentState!.builds, initialBuilds);

    enabled.value = true;
    await tester.pump();
    await tester.pump();
    expect(key.currentState!.listening, isTrue);
    final afterActivate = key.currentState!.builds;
    expect(afterActivate, greaterThan(initialBuilds));

    source.value++;
    await tester.pump();
    expect(key.currentState!.builds, afterActivate + 1);
  });

  testWidgets(
    'ParkPageSwitcher keeps untouched pages un-rebuilt and one replica',
    (tester) async {
      final index = ValueNotifier<int>(0);
      addTearDown(index.dispose);
      final builds = <String, int>{'A': 0, 'B': 0};
      final pages = [
        _CountedPage('A', (n) => builds['A'] = n),
        _CountedPage('B', (n) => builds['B'] = n),
      ];
      await tester.pumpWidget(
        MaterialApp(
          theme: ParkTheme.of(
            Brightness.light,
            const Color(ParkTheme.defaultAccent),
          ),
          home: ValueListenableBuilder<int>(
            valueListenable: index,
            builder: (context, current, _) => Scaffold(
              body: ParkPageSwitcher(index: current, children: pages),
            ),
          ),
        ),
      );
      await tester.pump();
      final aInitial = builds['A']!;
      final bInitial = builds['B']!;

      index.value = 1;
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 100));
      expect(builds['A'], aInitial);
      expect(builds['B'], bInitial);
      expect(find.byType(CatalogWashReplica), findsOneWidget);
      final heroModes = tester.widgetList<HeroMode>(find.byType(HeroMode));
      expect(heroModes.where((h) => !h.enabled), isNotEmpty);

      await tester.pumpAndSettle();
      expect(find.byType(CatalogWashReplica), findsNothing);
    },
  );

  testWidgets('ParkReveal slides without a full-page FadeTransition', (
    tester,
  ) async {
    await tester.pumpWidget(
      const MaterialApp(
        home: ParkReveal(identity: 'a', child: Text('reveal-content')),
      ),
    );
    expect(
      find.descendant(
        of: find.byType(ParkReveal),
        matching: find.byType(FadeTransition),
      ),
      findsNothing,
    );
    expect(
      find.descendant(
        of: find.byType(ParkReveal),
        matching: find.byType(SlideTransition),
      ),
      findsOneWidget,
    );
  });

  test('RecentHistoryExtentCache measures once per key', () {
    final cache = RecentHistoryExtentCache();
    var measures = 0;
    double measure() {
      measures++;
      return 42;
    }

    expect(cache.resolve('a', measure), 42);
    expect(cache.resolve('a', measure), 42);
    expect(measures, 1);
    expect(cache.resolve('b', measure), 42);
    expect(measures, 2);
    cache.clear();
    expect(cache.length, 0);
  });

  test('reader computeTargetImageSize caps width/height without upscaling', () {
    final longStrip = computeTargetImageSize(900, 12000, maxWidth: 1080);
    expect(longStrip.width, isNull);
    expect(longStrip.height, isNull);
    final wide = computeTargetImageSize(4000, 8000, maxWidth: 1080);
    expect(wide.width, 1080);
    expect(wide.height, isNull);
    final paged = computeTargetImageSize(
      4000,
      6000,
      maxWidth: 1170,
      maxHeight: 2532,
    );
    expect(paged.width, lessThanOrEqualTo(1170));
    expect(paged.height, lessThanOrEqualTo(2532));
    expect((paged.width! / paged.height!), closeTo(4000 / 6000, 0.01));
    final small = computeTargetImageSize(
      300,
      400,
      maxWidth: 1080,
      maxHeight: 2400,
    );
    expect(small.width, isNull);
    expect(small.height, isNull);
  });

  test('PagePreloader limits concurrency and cancels leaving window', () async {
    final started = <int>[];
    final tokens = <int, CancelToken>{};
    final completers = <int, Completer<void>>{};
    final preloader = PagePreloader((index, token) {
      started.add(index);
      tokens[index] = token;
      final completer = Completer<void>();
      completers[index] = completer;
      return completer.future;
    }, maxConcurrent: 2);

    preloader.update(page: 0, count: 10, window: 4);
    expect(started, [0, 1]);
    expect(preloader.debugActive, 2);
    expect(preloader.debugPending, 3);

    completers[0]!.complete();
    await pumpEventQueue();
    expect(started, [0, 1, 2]);
    expect(preloader.debugActive, 2);

    preloader.update(page: 6, count: 10, window: 1);
    expect(tokens[1]!.isCancelled, isTrue);
    expect(tokens[2]!.isCancelled, isTrue);
    completers[1]!.complete();
    completers[2]!.complete();
    await pumpEventQueue();
    expect(started, contains(6));
    preloader.clear();
    for (final completer in completers.values) {
      if (!completer.isCompleted) completer.complete();
    }
    await pumpEventQueue();
  });

  test('PerformanceDiagnostics aggregates samples without disk writes', () {
    PerformanceDiagnostics.enabled = true;
    PerformanceDiagnostics.reset();
    PerformanceDiagnostics.recordFrameDurations(
      build: const Duration(milliseconds: 20),
      raster: const Duration(milliseconds: 10),
      budgetMicros: 16667,
    );
    PerformanceDiagnostics.countImageDecode();
    final snapshot = PerformanceDiagnostics.snapshot();
    expect(snapshot['frames'], 1);
    expect(snapshot['missedFrames'], 1);
    expect(snapshot['imageDecodes'], 1);
    PerformanceDiagnostics.reset();
  });

  testWidgets(
    'rolling glass stays lightweight while dock keeps legacy shader',
    (tester) async {
      final glass = File('lib/ui/kit/glass.dart').readAsStringSync();
      final nav = File('lib/ui/kit/platform_navigation.dart')
          .readAsStringSync();
      final header = File('lib/ui/kit/components.dart').readAsStringSync();
      final shader = File('shaders/nav_liquid_glass.frag').readAsStringSync();
      expect(header.contains('PerformanceGovernor'), isFalse);
      // Rolling cards/controls match 1.7.256: painter-only, no real-time panel.
      expect(glass.contains('MiuixGlassPanel('), isFalse);
      expect(glass.contains('LiveGlassScope'), isFalse);
      expect(glass.contains('_HolyGlassFillPainter'), isTrue);
      expect(glass.contains('BackdropFilter'), isTrue);
      expect(nav.contains('LiquidGlassSurface'), isTrue);
      expect(shader.contains('u_refract * edge * edge * 0.072'), isTrue);
      expect(shader.contains('pow(edge, 1.85) * u_rim'), isTrue);
      expect(Radii.card, 20);
      expect(Radii.dialog, 16);
    },
  );

  testWidgets(
    'ParkPageSwitcher cards stay lightweight and pause header glass',
    (tester) async {
      final index = ValueNotifier<int>(0);
      addTearDown(index.dispose);
      Widget page(String label) => Builder(
        builder: (context) {
          final paused = LiveGlassScope.isPausedOf(context);
          return Center(
            child: HolyGlassSurface(
              variant: HolyGlassVariant.card,
              shape: const MiuixSquircleBorder(cornerRadius: Radii.card),
              fillColor: Colors.white,
              child: Padding(
                padding: const EdgeInsets.all(8),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Text(label),
                    Text(
                      paused ? 'paused' : 'active',
                      textDirection: TextDirection.ltr,
                    ),
                  ],
                ),
              ),
            ),
          );
        },
      );
      await tester.pumpWidget(
        MaterialApp(
          theme: ParkTheme.of(
            Brightness.light,
            const Color(ParkTheme.defaultAccent),
          ),
          home: HolyMiuixTheme(
            brightness: Brightness.light,
            accent: const Color(ParkTheme.defaultAccent),
            monet: false,
            materialThemeBuilder: ParkTheme.fromScheme,
            child: CatalogWashHost(
              child: Scaffold(
                body: ValueListenableBuilder<int>(
                  valueListenable: index,
                  builder: (context, current, _) => ParkPageSwitcher(
                    index: current,
                    children: [page('A'), page('B')],
                  ),
                ),
              ),
            ),
          ),
        ),
      );
      await tester.pump();
      final cardHit = find.byType(HolyGlassSurface);
      expect(cardHit, findsWidgets);
      expect(
        find.descendant(
          of: cardHit,
          matching: find.byType(MiuixGlassPanel, skipOffstage: false),
          skipOffstage: false,
        ),
        findsNothing,
      );
      expect(
        find.descendant(
          of: cardHit,
          matching: find.byType(BackdropFilter, skipOffstage: false),
          skipOffstage: false,
        ),
        findsNothing,
      );
      expect(find.text('active'), findsWidgets);
      expect(find.text('paused'), findsNothing);

      index.value = 1;
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 100));
      expect(find.text('paused'), findsWidgets);

      await tester.pumpAndSettle();
      expect(find.text('paused'), findsNothing);
      expect(find.text('active'), findsWidgets);
      expect(
        find.descendant(
          of: cardHit,
          matching: find.byType(MiuixGlassPanel, skipOffstage: false),
          skipOffstage: false,
        ),
        findsNothing,
      );
    },
  );

  testWidgets('ParkReveal cards stay lightweight and pause header glass', (
    tester,
  ) async {
    var identity = 0;
    late StateSetter setHostState;
    await tester.pumpWidget(
      MaterialApp(
        theme: ParkTheme.of(
          Brightness.light,
          const Color(ParkTheme.defaultAccent),
        ),
        home: HolyMiuixTheme(
          brightness: Brightness.light,
          accent: const Color(ParkTheme.defaultAccent),
          monet: false,
          materialThemeBuilder: ParkTheme.fromScheme,
          child: CatalogWashHost(
            child: StatefulBuilder(
              builder: (context, setState) {
                setHostState = setState;
                return Scaffold(
                  body: ParkReveal(
                    identity: identity,
                    child: Builder(
                      builder: (context) => Center(
                        child: HolyGlassSurface(
                          variant: HolyGlassVariant.card,
                          shape: const MiuixSquircleBorder(
                            cornerRadius: Radii.card,
                          ),
                          fillColor: Colors.white,
                          child: Padding(
                            padding: const EdgeInsets.all(8),
                            child: Column(
                              mainAxisSize: MainAxisSize.min,
                              children: [
                                const Text('内容'),
                                Text(
                                  LiveGlassScope.isPausedOf(context)
                                      ? 'paused'
                                      : 'active',
                                ),
                              ],
                            ),
                          ),
                        ),
                      ),
                    ),
                  ),
                );
              },
            ),
          ),
        ),
      ),
    );
    await tester.pump();
    expect(find.text('active'), findsOneWidget);
    expect(
      find.descendant(
        of: find.byType(HolyGlassSurface),
        matching: find.byType(MiuixGlassPanel),
      ),
      findsNothing,
    );
    expect(
      find.descendant(
        of: find.byType(HolyGlassSurface),
        matching: find.byType(BackdropFilter),
      ),
      findsNothing,
    );

    setHostState(() => identity++);
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 60));
    expect(find.text('paused'), findsOneWidget);

    await tester.pumpAndSettle();
    expect(find.text('active'), findsOneWidget);
    expect(
      find.descendant(
        of: find.byType(HolyGlassSurface),
        matching: find.byType(MiuixGlassPanel),
      ),
      findsNothing,
    );
  });

  testWidgets(
    'route transition pauses header glass and keeps cards lightweight',
    (tester) async {
      Widget glassPage(String label) => Scaffold(
        body: Center(
          child: Builder(
            builder: (context) => HolyGlassSurface(
              variant: HolyGlassVariant.card,
              shape: const MiuixSquircleBorder(cornerRadius: Radii.card),
              fillColor: Colors.white,
              child: Padding(
                padding: const EdgeInsets.all(8),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Text(label),
                    Text(
                      LiveGlassScope.isPausedOf(context) ? 'paused' : 'active',
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
      );
      await tester.pumpWidget(
        MaterialApp(
          theme: ParkTheme.of(
            Brightness.light,
            const Color(ParkTheme.defaultAccent),
          ),
          builder: (context, child) => HolyMiuixTheme(
            brightness: Brightness.light,
            accent: const Color(ParkTheme.defaultAccent),
            monet: false,
            materialThemeBuilder: ParkTheme.fromScheme,
            child: CatalogWashHost(child: child ?? const SizedBox.shrink()),
          ),
          home: glassPage('首页'),
        ),
      );
      await tester.pump();
      expect(find.text('active'), findsOneWidget);
      expect(
        find.descendant(
          of: find.byType(HolyGlassSurface),
          matching: find.byType(MiuixGlassPanel),
        ),
        findsNothing,
      );
      expect(
        find.descendant(
          of: find.byType(HolyGlassSurface),
          matching: find.byType(BackdropFilter),
        ),
        findsNothing,
      );

      final navigator = Navigator.of(tester.element(find.text('首页')));
      unawaited(
        navigator.push(
          MaterialPageRoute<void>(builder: (_) => glassPage('下一页')),
        ),
      );
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 100));
      expect(find.text('paused'), findsWidgets);
      expect(
        find.descendant(
          of: find.byType(HolyGlassSurface),
          matching: find.byType(MiuixGlassPanel),
        ),
        findsNothing,
      );

      await tester.pumpAndSettle();
      expect(find.text('下一页'), findsOneWidget);
      final activeCount = find
          .descendant(
            of: find.byType(HolyGlassSurface),
            matching: find.byType(MiuixGlassPanel),
          )
          .evaluate()
          .length;
      expect(activeCount, 0);
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets('HolyGlassSurface cards use lightweight GlassCard tokens', (
    tester,
  ) async {
    await tester.pumpWidget(
      MaterialApp(
        theme: ParkTheme.of(
          Brightness.light,
          const Color(ParkTheme.defaultAccent),
        ),
        home: HolyMiuixTheme(
          brightness: Brightness.light,
          accent: const Color(ParkTheme.defaultAccent),
          monet: false,
          materialThemeBuilder: ParkTheme.fromScheme,
          child: CatalogWashHost(
            child: Scaffold(
              body: RowGroup(children: [ListRow(title: '设置项')]),
            ),
          ),
        ),
      ),
    );
    await tester.pump();
    final card = find.byType(HolyGlassSurface);
    expect(card, findsOneWidget);
    final surface = tester.widget<HolyGlassSurface>(card);
    expect(surface.variant, HolyGlassVariant.card);
    expect(
      find.descendant(of: card, matching: find.byType(MiuixGlassPanel)),
      findsNothing,
    );
    expect(
      find.descendant(of: card, matching: find.byType(BackdropFilter)),
      findsNothing,
    );
    final paints = tester
        .widgetList<CustomPaint>(
          find.descendant(of: card, matching: find.byType(CustomPaint)),
        )
        .where(
          (paint) =>
              paint.painter?.runtimeType.toString() == '_HolyGlassFillPainter',
        );
    expect(paints, isNotEmpty);
  });

  testWidgets('SelectionChip selected state uses neutral accent container', (
    tester,
  ) async {
    final theme = ParkTheme.of(
      Brightness.dark,
      const Color(ParkTheme.defaultAccent),
    );
    await tester.pumpWidget(
      MaterialApp(
        theme: theme,
        home: const Scaffold(
          body: SelectionChip(label: '选项', selected: true, onSelected: _noop),
        ),
      ),
    );
    final container = tester.widget<AnimatedContainer>(
      find.descendant(
        of: find.byType(SelectionChip),
        matching: find.byType(AnimatedContainer),
      ),
    );
    final shape = (container.decoration! as ShapeDecoration);
    final gradient = shape.gradient! as LinearGradient;
    expect(gradient.colors, contains(theme.colorScheme.secondaryContainer));
    final text = tester.widget<Text>(find.text('选项'));
    expect(text.style?.color, theme.colorScheme.onSecondaryContainer);
  });

  testWidgets('GlassMenuButton opens a real-time glass menu and selects', (
    tester,
  ) async {
    String? picked;
    await tester.pumpWidget(
      MaterialApp(
        theme: ParkTheme.of(
          Brightness.light,
          const Color(ParkTheme.defaultAccent),
        ),
        home: Scaffold(
          body: Center(
            child: GlassMenuButton<String>(
              tooltip: '更多',
              itemBuilder: (_) => const [
                PopupMenuItem(value: 'a', child: Text('A项')),
                PopupMenuItem(value: 'b', child: Text('B项')),
              ],
              onSelected: (value) => picked = value,
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.byIcon(Icons.more_vert));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 180));
    expect(find.text('A项'), findsOneWidget);
    expect(find.byType(BackdropFilter), findsOneWidget);
    await tester.tap(find.text('B项'));
    await tester.pump(const Duration(milliseconds: 140));
    expect(picked, 'b');
  });

  testWidgets('floating dock keeps spring lens and switches tabs', (
    tester,
  ) async {
    var index = 0;
    final destinations = const [
      NavigationDestination(
        icon: Icon(Icons.explore_outlined),
        selectedIcon: Icon(Icons.explore),
        label: '发现',
      ),
      NavigationDestination(
        icon: Icon(Icons.collections_bookmark_outlined),
        selectedIcon: Icon(Icons.collections_bookmark),
        label: '收藏',
      ),
      NavigationDestination(
        icon: Icon(Icons.person_outline),
        selectedIcon: Icon(Icons.person),
        label: '我的',
      ),
    ];
    await tester.pumpWidget(
      MaterialApp(
        theme: ParkTheme.of(
          Brightness.light,
          const Color(ParkTheme.defaultAccent),
        ),
        home: StatefulBuilder(
          builder: (context, setState) => Scaffold(
            backgroundColor: Colors.transparent,
            body: Stack(
              children: [
                const ColoredBox(color: Colors.blue, child: SizedBox.expand()),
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
    expect(
      find.byType(LiquidGlassSurface).evaluate().isNotEmpty ||
          find.byType(GlassSurface).evaluate().isNotEmpty,
      isTrue,
    );
    await tester.tap(find.text('收藏'));
    await tester.pumpAndSettle();
    expect(index, 1);
  });

  test('public UI no longer instantiates Material PopupMenuButton', () {
    for (final file in Directory('lib/ui').listSync(recursive: true)) {
      if (file is! File || !file.path.endsWith('.dart')) continue;
      if (file.path.endsWith('glass_menu_button.dart')) continue;
      final source = file.readAsStringSync();
      expect(
        source.contains('PopupMenuButton<'),
        isFalse,
        reason: '${file.path} should use GlassMenuButton',
      );
    }
  });

  test('menu chip overlay does not wrap blur in Opacity', () {
    final source = File('lib/ui/kit/menu_chip.dart').readAsStringSync();
    expect(source.contains('Opacity('), isFalse);
    expect(source.contains('liveBlur: true'), isTrue);
  });

  test('ImageScrollPressure reuses one watchdog timer while scrolling', () {
    ImageScrollPressure.debugReset();
    ImageScrollPressure.useSchedulerPerformanceMode = false;
    ImageScrollPressure.enter();
    for (var i = 0; i < 1000; i++) {
      ImageScrollPressure.keepAlive();
    }
    expect(ImageScrollPressure.debugTimerCreations, 1);
    ImageScrollPressure.leave();
    ImageScrollPressure.debugReset();
  });

  test('default glass card tokens match host GlassCard', () {
    // Light card uses surfaceContainer around 55%; dark uses ~7.8% white.
    expect(Radii.card, 20);
    expect(Radii.dialog, 16);
    final session = <String>[];
    expect(session, isEmpty);
    // Verify the numeric tokens exist in the implementation source.
    final source = File('lib/ui/kit/glass.dart').readAsStringSync();
    expect(source.contains('.078'), isTrue);
    expect(source.contains('.549'), isTrue);
  });

  test('performance governor state reflects reduced non-glass animations', () {
    final governor = PerformanceGovernor.instance;
    governor.setReducedForTest(false);
    governor.updateRefreshRate(60);
    governor.recordFrames([
      for (var i = 0; i < 12; i++)
        const FrameSample(
          build: Duration(milliseconds: 12),
          raster: Duration(milliseconds: 9),
        ),
    ]);
    expect(governor.reducedEffects, isTrue);
    governor.setReducedForTest(false);
    governor.flushNotifyForTest();
  });
}

void _noop(bool _) {}

class _ActivityProbe extends StatefulWidget {
  const _ActivityProbe({super.key, required this.source});

  final ValueNotifier<int> source;

  @override
  State<_ActivityProbe> createState() => _ActivityProbeState();
}

class _ActivityProbeState extends State<_ActivityProbe> with PageActivityAware {
  int builds = 0;
  bool listening = false;

  @override
  void initState() {
    super.initState();
    _listen();
  }

  void _listen() {
    if (listening) return;
    widget.source.addListener(_changed);
    listening = true;
  }

  void _unlisten() {
    if (!listening) return;
    widget.source.removeListener(_changed);
    listening = false;
  }

  void _changed() {
    if (!mounted || !pageActive) return;
    setState(() => builds++);
  }

  @override
  void onPageActivityChanged(bool active) {
    if (active) {
      _listen();
      if (mounted) setState(() => builds++);
    } else {
      _unlisten();
    }
  }

  @override
  void dispose() {
    _unlisten();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return const SizedBox.shrink();
  }
}

class _CountedPage extends StatefulWidget {
  const _CountedPage(this.label, this.onBuild);

  final String label;
  final ValueChanged<int> onBuild;

  @override
  State<_CountedPage> createState() => _CountedPageState();
}

class _CountedPageState extends State<_CountedPage> {
  int _builds = 0;

  @override
  Widget build(BuildContext context) {
    _builds++;
    widget.onBuild(_builds);
    return Center(child: Text(widget.label));
  }
}
