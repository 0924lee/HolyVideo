import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:Lee_park/core/host_theme.dart';
import 'package:Lee_park/core/platform_capabilities.dart';
import 'package:Lee_park/ui/kit/catalog_wash.dart';
import 'package:Lee_park/ui/kit/components.dart';
import 'package:Lee_park/ui/kit/glass.dart';
import 'package:Lee_park/ui/kit/menu_chip.dart';
import 'package:Lee_park/ui/kit/motion.dart';
import 'package:Lee_park/ui/kit/platform_navigation.dart';
import 'package:Lee_park/ui/kit/selection_chip.dart';
import 'package:Lee_park/ui/miuix/miuix.dart';
import 'package:Lee_park/ui/theme.dart';

void main() {
  test('default accent and Miuix palette match host HolyVideo', () {
    expect(ParkTheme.defaultAccent, 0xFF3482FF);
    expect(ParkTheme.accents.containsKey(ParkTheme.defaultAccent), isTrue);

    final light = ParkTheme.scheme(
      Brightness.light,
      const Color(ParkTheme.defaultAccent),
    );
    final miuixLight = lightColorScheme();
    expect(light.primary, miuixLight.primary);
    expect(light.surface, const Color(0xFFF7F7F7));
    expect(light.surfaceContainer, miuixLight.surfaceContainer);

    final dark = ParkTheme.scheme(
      Brightness.dark,
      const Color(ParkTheme.defaultAccent),
    );
    final miuixDark = darkColorScheme();
    expect(dark.primary, miuixDark.primary);
    expect(dark.surface, const Color(0xFF000000));
    expect(dark.surfaceContainer, miuixDark.surfaceContainer);
  });

  test('Material theme uses Miuix surfaces, radii and typography', () {
    final theme = ParkTheme.of(
      Brightness.light,
      const Color(ParkTheme.defaultAccent),
    );
    // 页面底色由根 CatalogWash 渐变提供，Scaffold 使用透明背景。
    expect(theme.scaffoldBackgroundColor, Colors.transparent);
    expect(theme.cardColor, const Color(0xFFFFFFFF));
    expect(theme.dialogTheme.backgroundColor, const Color(0xFFFFFFFF));
    expect(theme.dialogTheme.shape, isA<MiuixSquircleBorder>());
    expect(theme.bottomSheetTheme.backgroundColor, const Color(0xFFFFFFFF));
    expect(theme.textTheme.headlineSmall?.fontSize, 24);
    expect(theme.textTheme.titleLarge?.fontSize, 18);
    expect(theme.textTheme.labelLarge?.fontWeight, FontWeight.w500);
  });

  test('CatalogWash matches host light and dark gradient stops', () {
    final light = CatalogWashTone.gradient(false);
    final dark = CatalogWashTone.gradient(true);
    expect(light, const [
      Color(0xFFC5D9EE),
      Color(0xFFF7F4EE),
      Color(0xFFC5D9EE),
    ]);
    expect(dark, const [
      Color(0xFF152033),
      Color(0xFF2A2438),
      Color(0xFF152033),
    ]);
  });

  test('HostAppearance parses the host snapshot map', () {
    final parsed = HostAppearance.fromMap(const {
      'theme': 'dark',
      'monet': true,
      'blur': true,
      'glass': false,
      'floatingBar': false,
      'customBackground': true,
      'backgroundOpacity': 65,
      'accent': 0xFF3482FF,
    });
    expect(parsed, isNotNull);
    expect(parsed!.mode, ThemeMode.dark);
    expect(parsed.accent, 0xFF3482FF);
    expect(parsed.monet, isTrue);
    expect(parsed.blur, isTrue);
    expect(parsed.glass, isFalse);
    expect(parsed.floatingBar, isFalse);
    expect(parsed.customBackground, isTrue);
    expect(parsed.backgroundOpacity, 65);
    expect(HostAppearance.fromMap(const {'theme': 'blue'}), isNull);
  });

  testWidgets('HolyMiuixTheme keeps Miuix and Material colors in sync', (
    tester,
  ) async {
    MiuixThemeData? miuix;
    ColorScheme? scheme;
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
          child: Builder(
            builder: (context) {
              miuix = MiuixTheme.of(context);
              scheme = Theme.of(context).colorScheme;
              return const SizedBox.shrink();
            },
          ),
        ),
      ),
    );
    expect(miuix, isNotNull);
    expect(scheme, isNotNull);
    expect(scheme!.primary, miuix!.colors.primary);
    expect(scheme!.surface, HolyMiuix.groupedPage(miuix!.colors));
    expect(scheme!.surfaceContainer, miuix!.colors.surfaceContainer);
  });

  testWidgets(
    'SelectionChip uses tertiary container when selected and remains tappable',
    (tester) async {
      bool? toggled;
      final theme = ParkTheme.of(
        Brightness.light,
        const Color(ParkTheme.defaultAccent),
      );
      await tester.pumpWidget(
        MaterialApp(
          theme: theme,
          home: Scaffold(
            body: SelectionChip(
              label: '选项',
              selected: true,
              onSelected: (value) => toggled = value,
            ),
          ),
        ),
      );
      final container = tester.widget<AnimatedContainer>(
        find.descendant(
          of: find.byType(SelectionChip),
          matching: find.byType(AnimatedContainer),
        ),
      );
      final decoration = container.decoration! as ShapeDecoration;
      final gradient = decoration.gradient! as LinearGradient;
      expect(gradient.colors, contains(theme.colorScheme.secondaryContainer));
      // 胶囊按内容收缩，不再在 Wrap/列表中撑满整行。
      expect(tester.getSize(find.byType(SelectionChip)).width, lessThan(160));
      await tester.tap(find.text('选项'));
      expect(toggled, isFalse);
    },
  );

  testWidgets('RowGroup uses a glass card surface', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        theme: ParkTheme.of(
          Brightness.light,
          const Color(ParkTheme.defaultAccent),
        ),
        home: const Scaffold(
          body: RowGroup(children: [ListRow(title: '设置项')]),
        ),
      ),
    );
    expect(find.byType(HolyGlassSurface), findsOneWidget);
    expect(find.text('设置项'), findsOneWidget);
  });

  testWidgets('CatalogWashHost keeps content interactive under glass wash', (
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
              appBar: const PageHeader(title: '标题'),
              body: Builder(
                builder: (context) => Text(
                  CatalogWashScope.maybeOf(context) == null ? 'none' : 'wash',
                ),
              ),
            ),
          ),
        ),
      ),
    );
    await tester.pump();
    expect(find.text('标题'), findsOneWidget);
    expect(find.text('wash'), findsOneWidget);
    expect(find.byType(MiuixGlassPanel), findsOneWidget);
    await tester.runAsync(() async {
      await MiuixGlassRendering.load().timeout(
        const Duration(seconds: 12),
        onTimeout: () {},
      );
    });
    for (var i = 0; i < 4; i++) {
      await tester.pump(const Duration(milliseconds: 50));
    }
    final scope = CatalogWashScope.maybeOf(tester.element(find.text('wash')));
    expect(scope?.washSnapshot, isNotNull);
    // 稳态只保留缓存贴图，不再持续挂载全屏玻璃 shader 与背景捕获。
    expect(find.byType(MiuixGlassPanel), findsNothing);
    expect(find.byType(RawImage), findsOneWidget);
  });

  testWidgets('CatalogWashHost snapshots on its own scheduled frames', (
    tester,
  ) async {
    await tester.runAsync(() async {
      await MiuixGlassRendering.load().timeout(
        const Duration(seconds: 12),
        onTimeout: () {},
      );
    });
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
            child: Builder(
              builder: (context) {
                final scope = CatalogWashScope.maybeOf(context);
                return Column(
                  children: [
                    Text(scope?.washSnapshot == null ? 'pending' : 'ready'),
                    const Expanded(child: CatalogWashReplica()),
                  ],
                );
              },
            ),
          ),
        ),
      ),
    );
    await tester.pump();
    // 快照尚未就绪时，转场副本用同一套全页玻璃绘制，不退化成裸渐变。
    expect(find.byType(MiuixGlassPanel), findsNWidgets(2));
    await tester.pumpAndSettle();
    expect(find.text('ready'), findsOneWidget);
    expect(find.byType(MiuixGlassPanel), findsNothing);
    expect(find.byType(RawImage), findsNWidgets(2));
  });

  testWidgets('ParkPageSwitcher animates while keeping page state', (
    tester,
  ) async {
    final index = ValueNotifier<int>(0);
    addTearDown(index.dispose);
    await tester.pumpWidget(
      MaterialApp(
        theme: ParkTheme.of(
          Brightness.light,
          const Color(ParkTheme.defaultAccent),
        ),
        home: ValueListenableBuilder<int>(
          valueListenable: index,
          builder: (context, current, _) => Scaffold(
            body: ParkPageSwitcher(
              index: current,
              children: const [_CounterPage('A'), _CounterPage('B')],
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('A+'));
    await tester.pump();
    expect(find.text('A 1'), findsOneWidget);

    index.value = 1;
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 100));
    expect(find.text('A 1'), findsOneWidget);
    expect(find.text('B 0'), findsOneWidget);

    await tester.pumpAndSettle();
    expect(find.text('A 1'), findsNothing);
    expect(find.text('B 0'), findsOneWidget);

    index.value = 0;
    await tester.pumpAndSettle();
    expect(find.text('A 1'), findsOneWidget);
  });

  testWidgets('MaterialPageRoute slides with a wash replica and settles', (
    tester,
  ) async {
    await tester.pumpWidget(
      MaterialApp(
        theme: ParkTheme.of(
          Brightness.light,
          const Color(ParkTheme.defaultAccent),
        ),
        home: Builder(
          builder: (context) => Scaffold(
            body: Center(
              child: TextButton(
                onPressed: () => Navigator.of(context).push(
                  MaterialPageRoute<void>(
                    builder: (_) => const Scaffold(body: Text('下一页')),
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
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 100));
    expect(find.text('下一页'), findsOneWidget);
    expect(find.byType(CatalogWashReplica), findsOneWidget);
    await tester.pumpAndSettle();
    expect(find.text('下一页'), findsOneWidget);
    expect(find.byType(CatalogWashReplica), findsNothing);
    expect(
      const ParkPageTransitionsBuilder().transitionDuration,
      const Duration(milliseconds: 528),
    );
    expect(
      const ParkPageTransitionsBuilder().reverseTransitionDuration,
      const Duration(milliseconds: 429),
    );
  });

  testWidgets('ParkPageTransitionsBuilder returns fast then slow', (
    tester,
  ) async {
    await tester.pumpWidget(
      MaterialApp(
        theme: ParkTheme.of(
          Brightness.light,
          const Color(ParkTheme.defaultAccent),
        ),
        home: Builder(
          builder: (context) => Scaffold(
            body: Center(
              child: TextButton(
                onPressed: () => Navigator.of(context).push(
                  MaterialPageRoute<void>(
                    builder: (_) =>
                        const Scaffold(body: Center(child: Text('下一页'))),
                  ),
                ),
                child: const Text('首页'),
              ),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('首页'));
    await tester.pumpAndSettle();

    double offsetOf(Finder text) {
      final values = tester
          .widgetList<SlideTransition>(
            find.ancestor(of: text, matching: find.byType(SlideTransition)),
          )
          .map((transition) => transition.position.value.dx);
      return values.fold<double>(
        0,
        (best, dx) => dx.abs() > best.abs() ? dx : best,
      );
    }

    expect(find.text('下一页'), findsOneWidget);
    final topStart = offsetOf(find.text('下一页'));
    expect(topStart.abs(), lessThan(0.001));

    Navigator.of(tester.element(find.text('下一页'))).pop();
    await tester.pump();
    final homeStart = offsetOf(find.text('首页'));
    expect(homeStart, closeTo(-0.10, 0.001));
    // 退出时长 429ms，先走一半时间。
    await tester.pump(const Duration(microseconds: 214500));
    final topHalf = offsetOf(find.text('下一页'));
    final homeHalf = offsetOf(find.text('首页'));

    // 返回前半段已经完成大半位移：先快后慢。
    expect(topHalf, greaterThan(0.5));
    expect(topHalf - topStart, greaterThan(1.0 - topHalf));
    // 下层页面的视差同样按时间减速。
    expect(homeHalf, greaterThan(homeStart));
    expect(homeHalf - homeStart, greaterThan(0 - homeHalf));

    await tester.pumpAndSettle();
    expect(find.text('下一页'), findsNothing);
  });

  testWidgets('ListRow renders switches with MiuixSwitch and keeps callbacks', (
    tester,
  ) async {
    bool? changed;
    await tester.pumpWidget(
      MaterialApp(
        theme: ParkTheme.of(
          Brightness.light,
          const Color(ParkTheme.defaultAccent),
        ),
        home: Scaffold(
          body: ListRow(
            title: '开关',
            trailing: Switch.adaptive(
              value: true,
              onChanged: (value) => changed = value,
            ),
          ),
        ),
      ),
    );
    expect(find.byType(MiuixSwitch), findsOneWidget);
    await tester.tap(find.byType(MiuixSwitch));
    expect(changed, isFalse);
  });

  testWidgets('confirmAction and showChoiceSheet keep their results', (
    tester,
  ) async {
    late BuildContext pageContext;
    await tester.pumpWidget(
      MaterialApp(
        theme: ParkTheme.of(
          Brightness.light,
          const Color(ParkTheme.defaultAccent),
        ),
        home: Builder(
          builder: (context) {
            pageContext = context;
            return const Scaffold(body: Text('home'));
          },
        ),
      ),
    );

    final confirm = confirmAction(
      pageContext,
      title: '确认',
      message: '继续操作？',
      confirmLabel: '确定',
    );
    await tester.pumpAndSettle();
    expect(find.byType(AlertDialog), findsOneWidget);
    await tester.tap(find.text('确定'));
    await tester.pumpAndSettle();
    expect(await confirm, isTrue);

    final choice = showChoiceSheet<String>(
      pageContext,
      title: '选择',
      options: const ['A', 'B'],
      selected: 'A',
      label: (value) => value,
    );
    await tester.pumpAndSettle();
    expect(find.text('选择'), findsOneWidget);
    await tester.tap(find.text('B'));
    await tester.pumpAndSettle();
    expect(await choice, 'B');
  });

  testWidgets('showChoiceSheet works in the compact bottom sheet layout', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(400, 800);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    late BuildContext pageContext;
    await tester.pumpWidget(
      MaterialApp(
        theme: ParkTheme.of(
          Brightness.light,
          const Color(ParkTheme.defaultAccent),
        ),
        home: Builder(
          builder: (context) {
            pageContext = context;
            return const Scaffold(body: Text('home'));
          },
        ),
      ),
    );
    final choice = showChoiceSheet<String>(
      pageContext,
      title: '选择',
      options: const ['A', 'B'],
      selected: 'A',
      label: (value) => value,
    );
    await tester.pumpAndSettle();
    expect(find.text('选择'), findsOneWidget);
    expect(find.byType(HolyGlassSurface), findsOneWidget);
    await tester.tap(find.text('B'));
    await tester.pumpAndSettle();
    expect(await choice, 'B');
  });

  testWidgets('bodyTopInset does not double count Scaffold body padding', (
    tester,
  ) async {
    double? inset;
    await tester.pumpWidget(
      MaterialApp(
        home: MediaQuery(
          data: const MediaQueryData(
            size: Size(390, 844),
            padding: EdgeInsets.only(top: 40),
            viewPadding: EdgeInsets.only(top: 40),
          ),
          child: Scaffold(
            extendBodyBehindAppBar: true,
            appBar: const PageHeader(title: '标题'),
            body: Builder(
              builder: (context) {
                inset = PageHeader.bodyTopInset(context, toolbarHeight: 64);
                return const SizedBox.shrink();
              },
            ),
          ),
        ),
      ),
    );
    expect(inset, 40 + (PlatformCapabilities.desktop ? 48 : 64));
  });

  testWidgets('MenuChip opens a lightweight overlay and returns selections', (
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
            child: MenuChip<String>(
              label: '全部域',
              selected: 'all',
              options: const {'all': '全部域', 'comic': '漫画'},
              onSelected: (value) => picked = value,
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('全部域'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 180));
    expect(find.text('漫画'), findsOneWidget);
    await tester.tap(find.text('漫画'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 160));
    expect(picked, 'comic');
    expect(find.text('漫画'), findsNothing);
  });

  testWidgets('host non-floating bar stays solid and keeps tab switches', (
    tester,
  ) async {
    HostTheme.appearance.value = const HostAppearance(
      mode: ThemeMode.light,
      floatingBar: false,
    );
    HostTheme.override.value = ThemeMode.light;
    addTearDown(() {
      HostTheme.appearance.value = null;
      HostTheme.override.value = null;
    });
    int? selected;
    await tester.pumpWidget(
      MaterialApp(
        theme: ParkTheme.of(
          Brightness.light,
          const Color(ParkTheme.defaultAccent),
        ),
        home: Scaffold(
          body: PlatformNavigation(
            destinations: const [
              NavigationDestination(
                icon: Icon(Icons.explore_outlined),
                label: '发现',
              ),
              NavigationDestination(
                icon: Icon(Icons.person_outline),
                label: '我的',
              ),
            ],
            selectedIndex: 0,
            onSelected: (index) => selected = index,
            wide: false,
            floating: true,
          ),
        ),
      ),
    );
    expect(find.byType(GlassSurface), findsNothing);
    expect(find.text('发现'), findsOneWidget);
    await tester.tap(find.text('我的'));
    expect(selected, 1);
  });
}

class _CounterPage extends StatefulWidget {
  const _CounterPage(this.label);

  final String label;

  @override
  State<_CounterPage> createState() => _CounterPageState();
}

class _CounterPageState extends State<_CounterPage> {
  int _count = 0;

  @override
  Widget build(BuildContext context) => Center(
    child: Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        Text('${widget.label} $_count'),
        TextButton(
          onPressed: () => setState(() => _count++),
          child: Text('${widget.label}+'),
        ),
      ],
    ),
  );
}
