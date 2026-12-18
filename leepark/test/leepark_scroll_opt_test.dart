import 'dart:async';
import 'dart:io';
import 'dart:ui' show DartPerformanceMode;

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:Lee_park/core/models.dart';
import 'package:Lee_park/images/cover_decoded_cache.dart';
import 'package:Lee_park/images/cover_retention.dart';
import 'package:Lee_park/images/image_tasks.dart';
import 'package:Lee_park/ui/widgets/image_scroll_binder.dart';
import 'package:Lee_park/ui/widgets/paged_grid.dart';

WorkItem _item(String id) =>
    WorkItem({'id': id, 'title': id, 'cover': ''}, 's');

WorkPage _page(List<String> ids, {bool hasNext = true, int page = 1}) =>
    WorkPage(
      items: [for (final id in ids) _item(id)],
      page: page,
      hasNext: hasNext,
    );

Future<void> _flushFrames() async {
  final binding = TestWidgetsFlutterBinding.ensureInitialized();
  binding.handleBeginFrame(Duration.zero);
  binding.handleDrawFrame();
  await pumpEventQueue();
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  tearDown(() {
    ImageScrollPressure.useSchedulerPerformanceMode = false;
    ImageScrollPressure.onPerformanceMode = null;
    ImageScrollPressure.debugReset();
    CoverRecycleScheduler.debugReset();
    CoverDecodedCache.debugReset();
  });

  setUp(() {
    ImageScrollPressure.useSchedulerPerformanceMode = false;
  });

  test('ImageScrollPressure notifies only on enter/leave edges', () {
    var ticks = 0;
    void tick() => ticks++;
    ImageScrollPressure.listenable.addListener(tick);
    addTearDown(() => ImageScrollPressure.listenable.removeListener(tick));

    expect(ImageScrollPressure.active, isFalse);
    ImageScrollPressure.enter();
    expect(ImageScrollPressure.active, isTrue);
    expect(ticks, 1);
    ImageScrollPressure.enter();
    expect(ticks, 1);
    ImageScrollPressure.leave();
    expect(ImageScrollPressure.active, isTrue);
    expect(ticks, 1);
    ImageScrollPressure.leave();
    expect(ImageScrollPressure.active, isFalse);
    expect(ticks, 2);
  });

  test('gridItemsPrefixHash stays stable for unchanged prefix', () {
    final items = [for (var i = 0; i < 5; i++) _item('id-$i')];
    final first = gridItemsPrefixHash(items, 3);
    final grown = [...items, _item('id-5')];
    expect(gridItemsPrefixHash(grown, 3), first);
    expect(gridItemsPrefixHash(grown, 6), isNot(first));
  });

  test('resolveAppendedGridTextExtent only measures new rows', () {
    final items = [for (var i = 0; i < 4; i++) _item('id-$i')];
    final layoutKey = Object();
    final measured = <int>[];
    double measure(Iterable<WorkItem> batch) {
      measured.add(batch.length);
      return batch.length * 10.0;
    }

    final firstHeight = resolveAppendedGridTextExtent(
      cached: null,
      layoutKey: layoutKey,
      items: items.take(2).toList(),
      measure: measure,
    );
    expect(firstHeight, 20);
    expect(measured, [2]);

    final cached = GridTextExtentCache(
      layoutKey: layoutKey,
      height: firstHeight,
      itemCount: 2,
      prefixHash: gridItemsPrefixHash(items, 2),
    );
    measured.clear();
    final appended = resolveAppendedGridTextExtent(
      cached: cached,
      layoutKey: layoutKey,
      items: items,
      measure: measure,
    );
    expect(appended, 20);
    expect(measured, [2]);

    measured.clear();
    final replaced = [_item('other-0'), _item('other-1'), ...items.skip(2)];
    final full = resolveAppendedGridTextExtent(
      cached: cached,
      layoutKey: layoutKey,
      items: replaced,
      measure: measure,
    );
    expect(full, 40);
    expect(measured, [4]);
  });

  test('loadMore does not start JS request while scroll busy', () async {
    var busy = true;
    final idle = <void Function()>[];
    var loaderCalls = 0;
    final controller = PagedController((page, cursor) async {
      loaderCalls++;
      return _page(['a', 'b'], page: 1, hasNext: false);
    }, source: 's');
    controller.attachScrollGate(
      isBusy: () => busy,
      scheduleIdle: (action) => idle.add(action),
    );

    await controller.loadMore();
    expect(loaderCalls, 0);
    expect(controller.items, isEmpty);
    expect(idle, isNotEmpty);

    busy = false;
    final queued = List<void Function()>.of(idle);
    idle.clear();
    for (final action in queued) {
      action();
    }
    await pumpEventQueue();
    expect(loaderCalls, 1);
    expect(controller.items.map((e) => e.id), ['a', 'b']);
    controller.dispose();
  });

  test('idle gate waits until every busy signal clears', () async {
    var outerBusy = true;
    var innerBusy = true;
    final idle = <void Function()>[];
    final controller = PagedController(
      (page, cursor) async => _page(['n1', 'n2'], page: 1, hasNext: false),
      source: 's',
    );
    controller.attachScrollGate(
      isBusy: () => outerBusy || innerBusy,
      scheduleIdle: (action) => idle.add(action),
    );

    await controller.loadMore();
    expect(controller.items, isEmpty);
    expect(idle, isNotEmpty);

    outerBusy = false;
    final first = List<void Function()>.of(idle);
    idle.clear();
    for (final action in first) {
      action();
    }
    await pumpEventQueue();
    expect(controller.items, isEmpty);
    expect(idle, isNotEmpty);

    innerBusy = false;
    final second = List<void Function()>.of(idle);
    idle.clear();
    for (final action in second) {
      action();
    }
    await pumpEventQueue();
    expect(controller.items.map((e) => e.id), ['n1', 'n2']);
    controller.dispose();
  });

  test('forceApply bypasses scroll deferral', () async {
    final controller = PagedController(
      (page, cursor) async => _page(['x'], page: 1, hasNext: false),
      source: 's',
    );
    controller.deferContentApply = () => true;
    await controller.loadMore(forceApply: true);
    expect(controller.hasDeferredContent, isFalse);
    expect(controller.items.map((e) => e.id), ['x']);
    controller.dispose();
  });

  test('CoverRevealGate allows scroll-disk claims with budget', () {
    CoverRevealGate.debugReset();
    ImageScrollPressure.enter();
    expect(CoverRevealGate.tryClaim(), isFalse);
    for (var i = 0; i < CoverRevealGate.perFrame; i++) {
      expect(CoverRevealGate.tryClaim(allowWhileScrolling: true), isTrue);
    }
    expect(CoverRevealGate.tryClaim(allowWhileScrolling: true), isFalse);
    ImageScrollPressure.leave();
  });

  test('CoverRevealGate blocks claims while scrolling', () {
    expect(CoverRevealGate.tryClaim(), isTrue);
    ImageScrollPressure.enter();
    expect(CoverRevealGate.tryClaim(), isFalse);
    ImageScrollPressure.leave();
  });

  test('CoverRevealGate budgets claims per frame', () async {
    CoverRevealGate.debugReset();
    for (var i = 0; i < CoverRevealGate.perFrame; i++) {
      expect(CoverRevealGate.tryClaim(), isTrue);
    }
    expect(CoverRevealGate.tryClaim(), isFalse);
    expect(CoverRevealGate.debugClaimedThisFrame, CoverRevealGate.perFrame);

    var released = 0;
    for (var i = 0; i < 3; i++) {
      CoverRevealGate.schedule(() {
        if (CoverRevealGate.tryClaim()) released++;
      });
    }

    await _flushFrames();
    expect(released, lessThanOrEqualTo(CoverRevealGate.perFrame));
    expect(released, greaterThan(0));
  });

  test('in-flight page still defers apply if scroll turns busy', () async {
    var busy = false;
    final idle = <void Function()>[];
    final pending = <Completer<WorkPage>>[];
    final controller = PagedController((page, cursor) async {
      final completer = Completer<WorkPage>();
      pending.add(completer);
      return completer.future;
    }, source: 's');
    controller.attachScrollGate(
      isBusy: () => busy,
      scheduleIdle: (action) => idle.add(action),
    );

    final load = controller.loadMore();
    await pumpEventQueue();
    expect(pending, hasLength(1));
    busy = true;
    pending.single.complete(_page(['d1'], page: 1, hasNext: false));
    await load;
    expect(controller.hasDeferredContent, isTrue);
    expect(controller.items, isEmpty);

    busy = false;
    final queued = List<void Function()>.of(idle);
    idle.clear();
    for (final action in queued) {
      action();
    }
    expect(controller.hasDeferredContent, isFalse);
    expect(controller.items.map((e) => e.id), ['d1']);
    controller.dispose();
  });

  test('source home no longer uses NestedScrollView coordination', () {
    final source = File('lib/ui/source/source_page.dart').readAsStringSync();
    expect(source.contains('NestedScrollView'), isFalse);
    expect(source.contains('SliverOverlapAbsorber'), isFalse);
    expect(source.contains('SliverOverlapInjector'), isFalse);
    expect(source.contains('floating: true'), isFalse);
    expect(source.contains('snap: true'), isFalse);
    expect(source.contains('appBar: AppBar('), isTrue);
    expect(source.contains('TabBarView('), isTrue);

    final subscription = File(
      'lib/ui/subscriptions/subscription_source_page.dart',
    ).readAsStringSync();
    expect(subscription.contains('SliverOverlapInjector'), isFalse);
    expect(subscription.contains('NestedScrollView'), isFalse);
  });

  testWidgets('collectScrollPositions reads single-layer scrollables', (
    tester,
  ) async {
    late List<ScrollPosition> positions;
    final controller = ScrollController();
    addTearDown(controller.dispose);
    await tester.pumpWidget(
      Directionality(
        textDirection: TextDirection.ltr,
        child: PrimaryScrollController(
          controller: controller,
          child: Builder(
            builder: (context) {
              return NotificationListener<ScrollNotification>(
                onNotification: (_) => false,
                child: CustomScrollView(
                  controller: controller,
                  slivers: [
                    SliverList(
                      delegate: SliverChildBuilderDelegate((context, index) {
                        if (index == 0) {
                          positions = collectScrollPositions(context);
                        }
                        return SizedBox(height: 80, child: Text('row-$index'));
                      }, childCount: 20),
                    ),
                  ],
                ),
              );
            },
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(positions, isNotEmpty);
    expect(positions.length, 1);
    expect(scrollPositionsBusy(positions), isFalse);
    final gesture = await tester.startGesture(const Offset(200, 300));
    await gesture.moveBy(const Offset(0, -80));
    await tester.pump();
    expect(scrollPositionsBusy(positions), isTrue);
    await gesture.up();
    await tester.pumpAndSettle();
    expect(scrollPositionsBusy(positions), isFalse);
  });

  test('scroll pressure switches dart performance mode latency/balanced', () {
    final modes = <DartPerformanceMode>[];
    ImageScrollPressure.onPerformanceMode = modes.add;
    ImageScrollPressure.useSchedulerPerformanceMode = false;

    ImageScrollPressure.enter();
    expect(
      ImageScrollPressure.debugPerformanceMode,
      DartPerformanceMode.latency,
    );
    expect(modes, [DartPerformanceMode.latency]);
    ImageScrollPressure.enter();
    expect(modes, [DartPerformanceMode.latency]); // nested: no second request
    ImageScrollPressure.leave();
    expect(ImageScrollPressure.active, isTrue);
    expect(modes, [DartPerformanceMode.latency]);
    ImageScrollPressure.leave();
    expect(
      ImageScrollPressure.debugPerformanceMode,
      DartPerformanceMode.balanced,
    );
    expect(modes, [DartPerformanceMode.latency, DartPerformanceMode.balanced]);
  });

  test('cover tile drops hover scale and keeps CoverHero tree stable', () {
    final tile = File('lib/ui/widgets/cover_tile.dart').readAsStringSync();
    expect(tile.contains('AnimatedScale'), isFalse);
    expect(tile.contains('_hovered'), isFalse);
    expect(tile.contains('CoverHero('), isTrue);
    // 滑动中不再拆掉/挂回 Hero，避免封面子树闪烁。
    expect(
      tile.contains('if (ImageScrollPressure.active) return cover;'),
      isFalse,
    );
    expect(tile.contains('tag: coverHeroTag'), isTrue);
    expect(
      tile.contains('ListenableBuilder(') &&
          tile.contains('ImageScrollPressure.listenable'),
      isFalse,
    );
  });

  test('cover image uses single-layer rounded container', () {
    final common = File('lib/ui/widgets/common.dart').readAsStringSync();
    expect(common.contains('DecorationPosition.foreground'), isFalse);
    expect(common.contains('clipBehavior: Clip.antiAlias'), isTrue);
    expect(common.contains('CoverRetention.retainOf'), isTrue);
  });

  test('cover image unload does not evict ImageCache', () {
    final common = File('lib/ui/widgets/common.dart').readAsStringSync();
    expect(common.contains('_hasDisplayed'), isTrue);
    expect(common.contains('不清 ImageCache'), isTrue);
    expect(common.contains('unawaited(provider.evict())'), isFalse);
    expect(
      common.contains(
        'unawaited(ParkImage.url(widget.source, widget.url).evict())',
      ),
      isFalse,
    );
  });

  test('idle feed tabs schedule cover recycle but keep KeepAlive', () {
    final source = File('lib/ui/source/source_page.dart').readAsStringSync();
    expect(source.contains('retainDecodedCovers'), isTrue);
    expect(source.contains('CoverRecycleScheduler.schedule'), isTrue);
    expect(source.contains('bool get wantKeepAlive => true;'), isTrue);
    expect(source.contains('CoverRetention('), isTrue);
    // 远 tab 回收不再调用 evictDecodedCovers，保留共享 ImageCache。
    expect(source.contains('await evictDecodedCovers('), isFalse);
  });

  test('evictDecodedCovers skips empty urls and respects abort', () async {
    final calls = <String>[];
    final count = await evictDecodedCovers(
      [
        (source: 's', url: ''),
        (source: 's', url: 'a.jpg'),
        (source: 's', url: 'b.jpg'),
      ],
      evict: (source, url) async {
        calls.add(url);
        return true;
      },
      shouldAbort: () => calls.length >= 1,
    );
    expect(calls, ['a.jpg']);
    expect(count, 1);
  });

  test('evictDecodedCovers skips protected visible or adjacent urls', () async {
    final calls = <String>[];
    final count = await evictDecodedCovers(
      [(source: 's', url: 'keep.jpg'), (source: 's', url: 'drop.jpg')],
      evict: (source, url) async {
        calls.add(url);
        return true;
      },
      isProtected: (source, url) => url == 'keep.jpg',
    );
    expect(calls, ['drop.jpg']);
    expect(count, 1);
  });

  test('CoverRecycleScheduler waits for scroll idle', () async {
    CoverRecycleScheduler.debugReset();
    var recycled = 0;
    ImageScrollPressure.enter();
    CoverRecycleScheduler.schedule(
      shouldAbort: () => false,
      recycle: () async {
        recycled++;
      },
    );
    expect(CoverRecycleScheduler.debugScheduleCount, 1);
    expect(recycled, 0);
    ImageScrollPressure.leave();
    await pumpEventQueue();
    expect(recycled, 1);
  });

  test('cover image pins decoded cache and uses RepaintBoundary', () {
    final common = File('lib/ui/widgets/common.dart').readAsStringSync();
    expect(common.contains('CoverDecodedCache.pin'), isTrue);
    expect(common.contains('RepaintBoundary('), isTrue);
    expect(common.contains('filterQuality: FilterQuality.low'), isTrue);
    // 隐私模糊不再挂 ImageScrollPressure ListenableBuilder（滑动起停不拆挂模糊层）。
    expect(
      common.contains('listenable: ImageScrollPressure.listenable'),
      isFalse,
    );
    expect(common.contains('SnapshotWidget'), isFalse);
  });

  test('main configures CoverDecodedCache image limits', () {
    final main = File('lib/main.dart').readAsStringSync();
    expect(main.contains('CoverDecodedCache.ensureConfigured()'), isTrue);
    final cache = File('lib/images/cover_decoded_cache.dart')
        .readAsStringSync();
    expect(cache.contains('maximumSizeBytes'), isTrue);
    expect(cache.contains('keepAlive()'), isTrue);
    expect(cache.contains('maxPins = 600'), isTrue);
  });

  test('CoverDecodedCache.ensureConfigured raises ImageCache limits', () {
    TestWidgetsFlutterBinding.ensureInitialized();
    CoverDecodedCache.debugReset();
    expect(CoverDecodedCache.debugConfigured, isFalse);
    CoverDecodedCache.ensureConfigured();
    expect(CoverDecodedCache.debugConfigured, isTrue);
    final imageCache = PaintingBinding.instance.imageCache;
    expect(imageCache.maximumSize, greaterThanOrEqualTo(3000));
    expect(
      imageCache.maximumSizeBytes,
      greaterThanOrEqualTo(384 * 1024 * 1024),
    );
  });

  test('CoverImage sync memory hit and scroll disk gate', () {
    final common = File('lib/ui/widgets/common.dart').readAsStringSync();
    expect(common.contains('_memoryHitSync'), isTrue);
    expect(common.contains('statusForKey'), isTrue);
    expect(common.contains('existsOnDisk'), isTrue);
    expect(common.contains('allowWhileScrolling: true'), isTrue);
    expect(common.contains('imageNetwork'), isTrue);
  });

  test('ContentTranslation skips OnVisible when translation idle', () {
    final source = File('lib/ui/widgets/content_translation.dart')
        .readAsStringSync();
    expect(source.contains('needsRemoteMt'), isTrue);
    expect(source.contains('needsTagGuide'), isTrue);
    expect(source.contains('if (!needsRemoteMt && !needsTagGuide)'), isTrue);
  });

  test('ImageStore lazy index and sharded disk access', () {
    final store = File('lib/images/image_store.dart').readAsStringSync();
    expect(store.contains('existsOnDisk'), isTrue);
    expect(store.contains('_shardCount = 16'), isTrue);
    expect(store.contains('fileFor(cacheKey, partition: partition)'), isTrue);
    expect(store.contains('await Isolate.run'), isTrue);
    expect(store.contains('return Isolate.run'), isFalse);
    expect(store.contains('readAsBytes()'), isTrue);
    expect(store.contains('_ImageStoreRwLock'), isTrue);
    expect(store.contains('await _index();'), isTrue);
    final cachedBlock = store
        .split('Future<Uint8List?> cached(')[1]
        .split('Future<void> invalidate(')[0];
    expect(cachedBlock.contains('await _index()'), isFalse);
  });

  test('SubscriptionPostsPage caches visible posts and lazy-builds', () {
    final source = File('lib/ui/subscriptions/subscription_posts_page.dart')
        .readAsStringSync();
    expect(source.contains('_visiblePosts'), isTrue);
    expect(source.contains('_rebuildVisiblePosts'), isTrue);
    expect(source.contains('ListView.builder'), isTrue);
    expect(source.contains('posts.where(_isVisible).toList()'), isFalse);
    expect(source.contains('_SubscriptionPostMediaStrip'), isTrue);
    expect(source.contains("static const _foldAt = 9"), isTrue);
    final tile = source
        .split('class SubscriptionMediaTile')[1]
        .split('class SubscriptionGalleryPage')[0];
    expect(tile.contains('CoverImage('), isTrue);
    expect(tile.contains('ParkImage.url(source, media.preview)'), isFalse);
    expect(tile.contains('fit: BoxFit.cover'), isTrue);
  });

  test('CoverImage defaults to cover; galleries keep contain', () {
    final common = File('lib/ui/widgets/common.dart').readAsStringSync();
    expect(common.contains('this.fit = BoxFit.cover,'), isTrue);
    expect(common.contains('this.fit = BoxFit.contain,'), isFalse);
    expect(common.contains('clipBehavior: Clip.antiAlias'), isTrue);
    expect(common.contains('RepaintBoundary('), isTrue);
    expect(common.contains('CoverDecodedCache.pin'), isTrue);
    final sub = File('lib/ui/subscriptions/subscription_posts_page.dart')
        .readAsStringSync();
    expect(sub.contains('fit: BoxFit.cover,'), isTrue);
    expect(sub.contains('fit: BoxFit.contain,'), isTrue);
    final meta = File('lib/ui/metadata/metadata_sections.dart')
        .readAsStringSync();
    final gallery = meta
        .split('class _MetadataImagePageState')[1]
        .split('class MetadataMagnets')[0];
    expect(gallery.contains('fit: BoxFit.contain,'), isTrue);
  });

  test('PagedController locks aspect and tracks post presentation', () {
    final source = File('lib/ui/widgets/paged_grid.dart').readAsStringSync();
    expect(source.contains('hasPostPresentation'), isTrue);
    expect(source.contains('aspectRatioFor'), isTrue);
    expect(source.contains('_lockedGridAspect'), isTrue);
    expect(
      source.contains(
        "c.items.any((item) => item.json['presentation'] == 'post')",
      ),
      isFalse,
    );
    expect(
      source.contains('final aspect = gridAspectFor(c.items, kind);'),
      isFalse,
    );
    expect(source.contains('c.aspectRatioFor(kind)'), isTrue);
  });

  test(
    'ImageScrollPressure dedupes scroll tokens and prunes disposed ones',
    () {
      final token = Object();
      final other = Object();
      var alive = true;
      ImageScrollPressure.beginScroll(token, () => alive);
      // 根级与子级 binder 收到同一条通知只计一次。
      ImageScrollPressure.beginScroll(token, () => alive);
      expect(ImageScrollPressure.active, isTrue);
      ImageScrollPressure.endScroll(token);
      expect(ImageScrollPressure.active, isFalse);
      ImageScrollPressure.endScroll(token);
      expect(ImageScrollPressure.active, isFalse);

      // 滚动组件被销毁、结束通知丢失时，下一次通知会清理残留计数。
      ImageScrollPressure.beginScroll(other, () => alive);
      expect(ImageScrollPressure.active, isTrue);
      alive = false;
      // keepAlive prunes dead tokens every 32 notifications.
      for (var i = 0; i < 32; i++) {
        ImageScrollPressure.keepAlive();
      }
      expect(ImageScrollPressure.active, isFalse);

      alive = true;
      ImageScrollPressure.beginScroll(other, () => alive);
      ImageScrollPressure.enter();
      ImageScrollPressure.reset(immediate: true);
      expect(ImageScrollPressure.active, isFalse);
    },
  );

  testWidgets('paged grid auto-loads despite stale global scroll pressure', (
    tester,
  ) async {
    ImageScrollPressure.debugReset();
    ImageScrollPressure.enter(); // 模拟上一页残留的忙碌计数
    tester.view.physicalSize = const Size(1080, 2400);
    tester.view.devicePixelRatio = 3;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    var calls = 0;
    final controller = PagedController((page, cursor) async {
      calls++;
      return _page(
        [for (var i = 0; i < 24; i++) 'p$page-$i'],
        page: page,
        hasNext: page < 4,
      );
    }, source: 's');
    addTearDown(controller.dispose);
    await controller.refresh();
    await tester.pumpWidget(
      MaterialApp(
        builder: (context, child) =>
            ImageScrollBinder(allDepths: true, child: child!),
        home: Scaffold(
          body: ImageScrollBinder(
            child: CustomScrollView(
              slivers: [
                PagedSliverGrid(controller: controller, kind: MediaKind.video),
              ],
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    await tester.fling(
      find.byType(CustomScrollView),
      const Offset(0, -4000),
      2000,
    );
    await tester.pumpAndSettle();
    for (var i = 0; i < 20; i++) {
      await tester.pump(const Duration(milliseconds: 50));
    }
    expect(calls, greaterThanOrEqualTo(2));
    expect(ImageScrollPressure.active, isTrue); // 全局残留仍在，但不影响翻页
    ImageScrollPressure.debugReset();
  });

  testWidgets('paged grid preloads next page shortly before the end', (
    tester,
  ) async {
    ImageScrollPressure.debugReset();
    tester.view.physicalSize = const Size(1080, 2400);
    tester.view.devicePixelRatio = 3;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    var calls = 0;
    final controller = PagedController((page, cursor) async {
      calls++;
      return _page(
        [for (var i = 0; i < 48; i++) 'p$page-$i'],
        page: page,
        hasNext: page < 4,
      );
    }, source: 's');
    addTearDown(controller.dispose);
    await controller.refresh();
    final scroll = ScrollController();
    addTearDown(scroll.dispose);
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: CustomScrollView(
            controller: scroll,
            slivers: [
              PagedSliverGrid(controller: controller, kind: MediaKind.video),
            ],
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(calls, 1);
    // 停在底部之前一段距离，OnVisible 的纵向预加载范围应提前触发翻页。
    final target = scroll.position.maxScrollExtent - 300;
    scroll.jumpTo(target < 0 ? 0 : target);
    await tester.pump();
    await tester.pumpAndSettle();
    for (var i = 0; i < 10; i++) {
      await tester.pump(const Duration(milliseconds: 50));
    }
    expect(calls, greaterThanOrEqualTo(2));
    ImageScrollPressure.debugReset();
  });

  testWidgets('root and nested scroll binders keep pressure balanced', (
    tester,
  ) async {
    ImageScrollPressure.debugReset();
    tester.view.physicalSize = const Size(1080, 2400);
    tester.view.devicePixelRatio = 3;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    await tester.pumpWidget(
      MaterialApp(
        builder: (context, child) =>
            ImageScrollBinder(allDepths: true, child: child!),
        home: Scaffold(
          body: ImageScrollBinder(
            child: ListView.builder(
              itemCount: 50,
              itemBuilder: (_, i) => SizedBox(height: 80, child: Text('$i')),
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(ImageScrollPressure.active, isFalse);
    final gesture = await tester.startGesture(const Offset(200, 500));
    await gesture.moveBy(const Offset(0, -160));
    await tester.pump(const Duration(milliseconds: 16));
    expect(ImageScrollPressure.active, isTrue);
    await gesture.up();
    await tester.pumpAndSettle();
    expect(ImageScrollPressure.active, isFalse);
    ImageScrollPressure.debugReset();
  });

  test('1.7.166 pipeline binder root and decrypt pool', () {
    final main = File('lib/main.dart').readAsStringSync();
    expect(main.contains('ImageScrollBinder('), isTrue);
    expect(main.contains('allDepths: true'), isTrue);
    expect(main.contains('Duration(seconds: 3)'), isTrue);
    final decrypt = File('lib/images/image_decryption.dart').readAsStringSync();
    expect(decrypt.contains('_DecryptIsolatePool'), isTrue);
    expect(decrypt.contains('leepark-decrypt-'), isTrue);
    expect(decrypt.contains('await Isolate.run'), isFalse);
    expect(decrypt.contains('Isolate.spawn'), isTrue);
    final binder = File('lib/ui/widgets/image_scroll_binder.dart')
        .readAsStringSync();
    expect(binder.contains('allDepths'), isTrue);
    final common = File('lib/ui/widgets/common.dart').readAsStringSync();
    expect(common.contains('不再 unpin'), isTrue);
    expect(common.contains('decodeSize'), isTrue);
    final video = File('lib/ui/video/video_stage.dart').readAsStringSync();
    expect(video.contains('listenable: session'), isTrue);
    expect(video.contains('animation: session.playerUpdates'), isTrue);
    final thumbs = File('lib/ui/detail/thumbnail_grid.dart').readAsStringSync();
    expect(thumbs.contains('SliverGrid'), isTrue);
    expect(thumbs.contains('SliverChildBuilderDelegate'), isTrue);
    expect(thumbs.contains('GridView.builder'), isFalse);
  });
}
