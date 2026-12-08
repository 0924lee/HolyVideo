import 'dart:async';
import 'dart:io';
import 'dart:ui' show DartPerformanceMode;

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:Lee_park/core/models.dart';
import 'package:Lee_park/images/cover_decoded_cache.dart';
import 'package:Lee_park/images/cover_retention.dart';
import 'package:Lee_park/images/image_tasks.dart';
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
    ImageScrollPressure.enter();
    expect(CoverRevealGate.tryClaim(), isFalse);
    expect(CoverRevealGate.tryClaim(allowWhileScrolling: true), isTrue);
    expect(CoverRevealGate.tryClaim(allowWhileScrolling: true), isTrue);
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
    expect(CoverRevealGate.tryClaim(), isTrue);
    expect(CoverRevealGate.tryClaim(), isTrue);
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
    expect(ImageScrollPressure.debugPerformanceMode, DartPerformanceMode.latency);
    expect(modes, [DartPerformanceMode.latency]);
    ImageScrollPressure.enter();
    expect(modes, [DartPerformanceMode.latency]); // nested: no second request
    ImageScrollPressure.leave();
    expect(ImageScrollPressure.active, isTrue);
    expect(modes, [DartPerformanceMode.latency]);
    ImageScrollPressure.leave();
    expect(ImageScrollPressure.debugPerformanceMode, DartPerformanceMode.balanced);
    expect(modes, [DartPerformanceMode.latency, DartPerformanceMode.balanced]);
  });

  test('cover tile drops hover scale and keeps CoverHero tree stable', () {
    final tile = File('lib/ui/widgets/cover_tile.dart').readAsStringSync();
    expect(tile.contains('AnimatedScale'), isFalse);
    expect(tile.contains('_hovered'), isFalse);
    expect(tile.contains('CoverHero('), isTrue);
    // 滑动中不再拆掉/挂回 Hero，避免封面子树闪烁。
    expect(tile.contains('if (ImageScrollPressure.active) return cover;'), isFalse);
    expect(tile.contains('tag: _coverHeroTag'), isTrue);
    expect(tile.contains('ListenableBuilder(') && tile.contains('ImageScrollPressure.listenable'), isFalse);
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
      common.contains('unawaited(ParkImage.url(widget.source, widget.url).evict())'),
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
      [
        (source: 's', url: 'keep.jpg'),
        (source: 's', url: 'drop.jpg'),
      ],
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
    final cache = File('lib/images/cover_decoded_cache.dart').readAsStringSync();
    expect(cache.contains('maximumSizeBytes'), isTrue);
    expect(cache.contains('keepAlive()'), isTrue);
    expect(cache.contains('maxPins = 1200'), isTrue);
  });

  test('CoverDecodedCache.ensureConfigured raises ImageCache limits', () {
    TestWidgetsFlutterBinding.ensureInitialized();
    CoverDecodedCache.debugReset();
    expect(CoverDecodedCache.debugConfigured, isFalse);
    CoverDecodedCache.ensureConfigured();
    expect(CoverDecodedCache.debugConfigured, isTrue);
    final imageCache = PaintingBinding.instance.imageCache;
    expect(imageCache.maximumSize, greaterThanOrEqualTo(5000));
    expect(imageCache.maximumSizeBytes, greaterThanOrEqualTo(1536 * 1024 * 1024));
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
    final source =
        File('lib/ui/widgets/content_translation.dart').readAsStringSync();
    expect(source.contains('needsRemoteMt'), isTrue);
    expect(source.contains('needsTagGuide'), isTrue);
    expect(source.contains('if (!needsRemoteMt && !needsTagGuide)'), isTrue);
  });

  test('ImageStore lazy index and sharded disk access', () {
    final store = File('lib/images/image_store.dart').readAsStringSync();
    expect(store.contains('existsOnDisk'), isTrue);
    expect(store.contains('_shardCount = 16'), isTrue);
    expect(store.contains('fileFor(cacheKey, partition: partition)'), isTrue);
    expect(store.contains('await Isolate.run'), isFalse);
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
    final source =
        File('lib/ui/subscriptions/subscription_posts_page.dart').readAsStringSync();
    expect(source.contains('_visiblePosts'), isTrue);
    expect(source.contains('_rebuildVisiblePosts'), isTrue);
    expect(source.contains('ListView.builder'), isTrue);
    expect(source.contains('posts.where(_isVisible).toList()'), isFalse);
    expect(source.contains('_SubscriptionPostMediaStrip'), isTrue);
    expect(source.contains("static const _foldAt = 9"), isTrue);
    final tile = source.split('class SubscriptionMediaTile')[1].split(
      'class SubscriptionGalleryPage',
    )[0];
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
    final sub =
        File('lib/ui/subscriptions/subscription_posts_page.dart').readAsStringSync();
    expect(sub.contains('fit: BoxFit.cover,'), isTrue);
    expect(sub.contains('fit: BoxFit.contain,'), isTrue);
    final meta =
        File('lib/ui/metadata/metadata_sections.dart').readAsStringSync();
    final gallery = meta.split('class _MetadataImagePageState')[1].split(
      'class MetadataMagnets',
    )[0];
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
    expect(source.contains('final aspect = gridAspectFor(c.items, kind);'), isFalse);
    expect(source.contains('c.aspectRatioFor(kind)'), isTrue);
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
    final binder = File('lib/ui/widgets/image_scroll_binder.dart').readAsStringSync();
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
  test('cover prefetch exposes scroll-follow warmFromScroll', () {
    final prefetch = File('lib/images/cover_prefetch.dart').readAsStringSync();
    expect(prefetch.contains('warmFromScroll'), isTrue);
    expect(prefetch.contains('screensAheadIdle = 3'), isTrue);
    expect(prefetch.contains('screensAheadScrolling = 1'), isTrue);
    expect(prefetch.contains('allowWhileScrolling'), isTrue);
    expect(prefetch.contains('maxInflightScrolling'), isTrue);
  });

  test('source page wires scroll-follow cover prefetch', () {
    final source = File('lib/ui/source/source_page.dart').readAsStringSync();
    expect(source.contains('_onFeedScroll'), isTrue);
    expect(source.contains('CoverPrefetch.warmFromScroll'), isTrue);
    expect(source.contains('NotificationListener<ScrollNotification>'), isTrue);
  });

  test('cover hero flight uses single endpoint image', () {
    final hero = File('lib/ui/widgets/cover_hero.dart').readAsStringSync();
    expect(hero.contains('flightShuttleBuilder: _flight'), isTrue);
    expect(hero.contains('Stack('), isFalse);
    expect(hero.contains('FadeTransition('), isFalse);
    expect(hero.contains('from.child'), isTrue);
  });

  test('android page transition is FadeUpwards not Zoom', () {
    final theme = File('lib/ui/theme.dart').readAsStringSync();
    expect(theme.contains('FadeUpwardsPageTransitionsBuilder()'), isTrue);
    expect(theme.contains('ZoomPageTransitionsBuilder()'), isFalse);
    expect(theme.contains('PredictiveBackPageTransitionsBuilder'), isFalse);
  });
}
