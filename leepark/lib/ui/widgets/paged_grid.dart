import 'dart:math' as math;

import 'package:flutter/material.dart';

import '../../core/localization.dart';
import '../../core/models.dart';
import '../../core/platform_capabilities.dart';
import '../../core/tag_blocklist.dart';
import '../../core/voice.dart';
import '../../engine/home_cache.dart';
import '../../engine/source_manager.dart';
import '../../subscriptions/models.dart';
import '../feed/feed_article.dart';
import '../short_video/short_video_sequence.dart';
import '../subscriptions/subscription_posts_page.dart';
import '../theme.dart';
import 'common.dart';
import 'cover_tile.dart';
import 'error_view.dart';
import 'on_visible.dart';
import 'sliver_cross_axis_builder.dart';
import 'source_network_hint.dart';
import 'work_list_row.dart';
import 'work_text_row.dart';

/// 收集当前上下文相关的滚动位置。
///
/// 源首页已改为固定 AppBar + 单层 CustomScrollView；其它仍用 NestedScrollView
/// 的页面继续一并收集 inner/outer，避免停稳判断漏读外层。
List<ScrollPosition> collectScrollPositions(BuildContext context) {
  final positions = <ScrollPosition>[];
  final seen = <ScrollPosition>{};
  void add(ScrollPosition? position) {
    if (position == null || !seen.add(position)) return;
    positions.add(position);
  }

  context.visitAncestorElements((element) {
    if (element is! StatefulElement) return true;
    final state = element.state;
    if (state is ScrollableState) {
      add(state.position);
    } else if (state is NestedScrollViewState) {
      if (state.innerController.hasClients) {
        for (final position in state.innerController.positions) {
          add(position);
        }
      }
      if (state.outerController.hasClients) {
        for (final position in state.outerController.positions) {
          add(position);
        }
      }
    }
    return true;
  });
  return positions;
}

bool scrollPositionsBusy(Iterable<ScrollPosition> positions) =>
    positions.any((position) => position.isScrollingNotifier.value);

/// 当前上下文相关的 ScrollPosition 未停稳时视为忙碌。
/// 不读取全局图片压力，避免其他页面残留的滚动状态阻塞当前列表自动翻页。
bool scrollContentBusy(BuildContext context) =>
    scrollPositionsBusy(collectScrollPositions(context));

/// 等滚动停稳后执行；已停稳则同步执行。
void whenScrollIdle(
  BuildContext context,
  VoidCallback action, {
  bool Function()? isBusy,
}) {
  bool busy() => isBusy?.call() ?? scrollContentBusy(context);
  if (!busy()) {
    action();
    return;
  }
  final positions = collectScrollPositions(context);
  if (positions.isEmpty) {
    action();
    return;
  }
  var pending = true;
  void check() {
    if (!pending) return;
    if (busy()) return;
    pending = false;
    for (final position in positions) {
      position.isScrollingNotifier.removeListener(check);
    }
    action();
  }

  for (final position in positions) {
    position.isScrollingNotifier.addListener(check);
  }
}

/// 手指还在拖或惯性滑时不立刻翻页；停稳后先合并缓冲结果再 loadMore。
void requestLoadMoreWhenIdle(PagedController controller, BuildContext context) {
  if (controller.error != null) return;
  controller.attachScrollGate(
    isBusy: () => scrollContentBusy(context),
    scheduleIdle: (action) => whenScrollIdle(context, action),
  );
  whenScrollIdle(context, () {
    controller.tryApplyDeferred();
    if (!controller.loading &&
        !controller.hasDeferredContent &&
        controller.hasNext &&
        controller.error == null) {
      controller.loadMore();
    }
  });
}

typedef PageLoader = Future<WorkPage> Function(int page, String? cursor);

/// Infinite-scroll state for a cursor- or page-based listing.
class PagedController extends ChangeNotifier {
  PagedController(
    this.loader, {
    required this.source,
    bool initiallyLoading = false,
  }) : loading = initiallyLoading {
    _filters.addListener(_rulesChanged);
  }

  /// 只驱动加载脚注/骨架，不重建条目网格。
  final loadingListenable = ChangeNotifier();

  final _filters = TagBlocklist.changes;

  PageLoader loader;
  final String source;
  final List<WorkItem> items = [];
  final Set<String> _seen = {};
  final Set<String> _cursors = {};
  final _loaded = <WorkItem>[];

  /// 可见列表是否含 presentation=post；由提交/筛选增量维护，避免 build 全表 any。
  bool hasPostPresentation = false;

  /// 首屏锁定的网格宽高比；清空列表前保持不变，避免翻页全量 sort。
  double? _lockedGridAspect;
  bool showBlocked = false;
  bool hidePreviews = false;
  DateTimeRange? dateRange;

  bool _matchesDate(WorkItem item) {
    final range = dateRange;
    if (range == null) return true;
    final date = item.workDate;
    if (date == null) return false;
    final day = DateUtils.dateOnly(date);
    return !day.isBefore(range.start) && !day.isAfter(range.end);
  }

  VoiceLanguageStatus? voiceLanguage;
  VoiceMediaForm? voiceForm;

  bool get hasVoiceFilters => voiceLanguage != null || voiceForm != null;

  void setVoiceFilters({VoiceLanguageStatus? language, VoiceMediaForm? form}) {
    if (voiceLanguage == language && voiceForm == form) return;
    voiceLanguage = language;
    voiceForm = form;
    _emptyPages = 0;
    _rulesChanged();
  }

  void setVisibility({bool? blocked, bool? previews}) {
    showBlocked = blocked ?? showBlocked;
    hidePreviews = previews ?? hidePreviews;
    _rulesChanged();
  }

  bool _visible(WorkItem item, TagBlocklist blocklist) =>
      _matchesDate(item) &&
      (showBlocked || blocklist.matchItem(item) == null) &&
      (!hidePreviews || !item.previewOnly) &&
      (voiceLanguage == null || item.voiceLanguageStatus == voiceLanguage) &&
      (voiceForm == null || item.voiceMediaForm == voiceForm);

  static bool _isPostPresentation(WorkItem item) =>
      item.json['presentation'] == 'post';

  void _recomputeHasPostPresentation() {
    hasPostPresentation = items.any(_isPostPresentation);
  }

  void _clearLayoutCaches() {
    hasPostPresentation = false;
    _lockedGridAspect = null;
  }

  /// 首屏算好后锁定；列表清空后才会重算。
  double aspectRatioFor(MediaKind kind) {
    final locked = _lockedGridAspect;
    if (locked != null) return locked;
    final value = gridAspectFor(items, kind);
    if (items.isNotEmpty) _lockedGridAspect = value;
    return value;
  }

  List<WorkSection>? _rawSections;
  void _rulesChanged() {
    if (_disposed) return;
    final blocklist = TagBlocklist.current();
    items
      ..clear()
      ..addAll(_loaded.where((i) => _visible(i, blocklist)));
    hidden = _loaded.length - items.length;
    _recomputeHasPostPresentation();
    if (_rawSections != null) {
      sections = [
        for (final s in _rawSections!)
          WorkSection(
            s.title,
            s.items.where((i) => _visible(i, blocklist)).toList(),
          ),
      ];
    }
    _notify();
  }

  /// Works hidden by content rules, preview visibility, or voice filters.
  int hidden = 0;
  int _emptyPages = 0;
  List<WorkSection>? sections;
  Object? error;
  bool loading;
  bool hasNext = true;
  int page = 0;
  int? totalPages;
  int? total;

  /// 当前列表作为短视频播放顺序，继续使用同一个分页加载器。
  ShortVideoSequence sequence() => ShortVideoSequence(
    items: List.of(items),
    load: loader,
    page: page,
    cursor: _cursor,
    hasNext: hasNext,
  );
  bool staleCache = false;
  bool _preview = false;
  void Function(WorkPage) cachedReceiver() {
    final generation = _generation;
    return (cached) {
      if (generation == _generation) showCached(cached);
    };
  }

  /// 先显示可打开的缓存作品，不推进实时请求的页号或游标。
  void showCached(WorkPage cached) {
    if (_disposed || page != 0 || !loading || _preview) return;
    _preview = true;
    _loaded
      ..clear()
      ..addAll(cached.items);
    _rawSections = cached.sections;
    _rulesChanged();
  }

  String? _cursor;
  int _generation = 0;
  int contentRevision = 0;
  bool _disposed = false;

  /// 为 true 时网络结果先缓冲，停稳后再写入 items / 行高。
  bool Function()? deferContentApply;
  void Function()? onContentDeferred;
  void Function(VoidCallback action)? _scheduleIdle;
  _PendingPage? _deferred;

  bool get hasDeferredContent => _deferred != null;

  void attachScrollGate({
    required bool Function() isBusy,
    required void Function(VoidCallback action) scheduleIdle,
  }) {
    deferContentApply = isBusy;
    _scheduleIdle = scheduleIdle;
    onContentDeferred = () => scheduleIdle(tryApplyDeferred);
  }

  Future<void> refresh({bool retainItems = true}) async {
    if (_disposed) return;
    final retain = retainItems && (_loaded.isNotEmpty || _rawSections != null);
    _generation++;
    _deferred = null;
    _seen.clear();
    _cursors.clear();
    if (!retain) {
      items.clear();
      _loaded.clear();
      _rawSections = null;
      hidden = 0;
      sections = null;
      _clearLayoutCaches();
    }
    _emptyPages = 0;
    error = null;
    hasNext = true;
    page = 0;
    _cursor = null;
    totalPages = null;
    total = null;
    staleCache = false;
    // 同一查询的刷新保留当前内容；成功后整体替换，失败时仍可阅读和重试。
    _preview = retain;
    loading = false;
    _notify();
    await loadMore(forceApply: true);
  }

  Future<void> jumpToPage(int target) async {
    if (target < 1 || loading || _disposed) return;
    final generation = ++_generation;
    _deferred = null;
    // 页码是原站分页，不按屏蔽后条目数量推算。游标源保留顺序请求契约。
    page = 0;
    _cursor = null;
    hasNext = true;
    error = null;
    _seen.clear();
    _cursors.clear();
    _loaded.clear();
    items.clear();
    _rawSections = null;
    sections = null;
    hidden = 0;
    _clearLayoutCaches();
    _preview = false;
    _emptyPages = 0;
    _notify();
    while (!_disposed &&
        generation == _generation &&
        error == null &&
        hasNext &&
        page < target) {
      final previous = page;
      await loadMore(forceApply: true);
      if (_disposed || generation != _generation) return;
      if (page <= previous) break;
      if (page < target && hasNext) {
        _loaded.clear();
        items.clear();
        hidden = 0;
        _clearLayoutCaches();
      }
    }
    _notify();
  }

  Future<void> loadMore({bool forceApply = false}) async {
    if (_disposed || loading || !hasNext || _deferred != null) return;
    // 快速滑动中连站点 JS / 网络请求都不发；refresh / jumpToPage 走 forceApply。
    if (!forceApply && (deferContentApply?.call() ?? false)) {
      final schedule = _scheduleIdle;
      if (schedule != null) {
        schedule(() {
          if (_disposed || loading || !hasNext || _deferred != null) return;
          if (deferContentApply?.call() ?? false) {
            schedule(() => loadMore());
            return;
          }
          loadMore();
        });
        return;
      }
    }
    final gen = _generation;
    loading = true;
    error = null;
    _notifyLoading();
    try {
      final result = await loader(page + 1, _cursor);
      if (_disposed || gen != _generation) return;
      final defer = !forceApply && (deferContentApply?.call() ?? false);
      if (defer) {
        _deferred = _PendingPage(
          generation: gen,
          result: result,
          hadPreview: _preview,
        );
        loading = false;
        _notifyLoading();
        onContentDeferred?.call();
        _scheduleIdle?.call(tryApplyDeferred);
        return;
      }
      _commitPage(result, clearPreview: _preview);
    } catch (e) {
      if (gen != _generation) return;
      if (_preview && HomeCache.invalidatesContent(e)) {
        _preview = false;
        _loaded.clear();
        items.clear();
        sections = null;
        _rawSections = null;
        _clearLayoutCaches();
      }
      error = e;
    } finally {
      if (gen == _generation && _deferred == null) {
        loading = false;
        _notify();
      }
    }
  }

  /// 滚动停稳后合并缓冲的翻页结果；仍在滑则继续等。
  void tryApplyDeferred() {
    final pending = _deferred;
    if (pending == null || _disposed) return;
    if (deferContentApply?.call() ?? false) {
      _scheduleIdle?.call(tryApplyDeferred);
      return;
    }
    if (pending.generation != _generation) {
      _deferred = null;
      return;
    }
    _deferred = null;
    try {
      _commitPage(pending.result, clearPreview: pending.hadPreview);
    } catch (e) {
      error = e;
    } finally {
      loading = false;
      _notify();
    }
  }

  void _commitPage(WorkPage result, {required bool clearPreview}) {
    if (clearPreview) {
      _preview = false;
      _loaded.clear();
      items.clear();
      _seen.clear();
      hidden = 0;
      sections = null;
      _rawSections = null;
      _clearLayoutCaches();
    }
    page = result.page > page ? result.page : page + 1;
    _cursor = result.cursor;
    totalPages = result.totalPages ?? totalPages;
    total = result.total ?? total;
    staleCache = staleCache || result.staleCache;
    var shown = 0;
    final blocklist = TagBlocklist.current();
    if (result.sections != null) {
      _rawSections = result.sections;
      sections = [
        for (final s in result.sections!)
          WorkSection(
            s.title,
            s.items.where((e) => _visible(e, blocklist)).toList(),
          ),
      ];
    }
    for (final item in result.items) {
      if (_seen.add(item.id)) {
        _loaded.add(item);
        if (!_visible(item, blocklist)) {
          hidden++;
          continue;
        }
        items.add(item);
        if (_isPostPresentation(item)) hasPostPresentation = true;
        shown++;
      }
    }
    // 重叠页、筛选后的空页不代表源站已经结束。可见视图已有连续空页
    // 的自动加载上限；保留下一页，避免收藏置顶或源站分页漂移截断内容。
    hasNext = result.hasNext;
    if (result.staleCache) {
      // 过期游标可能属于已回收的源运行时；重试必须从首页重新建立会话。
      hasNext = false;
      throw SourceError('NETWORK', '刷新失败，请重试');
    }
    if (hasNext && _cursor != null && !_cursors.add(_cursor!)) {
      hasNext = false;
      throw SourceError('PARSE', '分页链接无效');
    }
    // 可见视图最多自动跳过三页；控制器不在隐藏期间自行发起后续请求。
    _emptyPages = shown == 0 ? _emptyPages + 1 : 0;
  }

  void _notify() => _notifyContent();

  void _notifyContent() {
    if (_disposed) return;
    contentRevision++;
    notifyListeners();
  }

  void _notifyLoading() {
    if (_disposed) return;
    loadingListenable.notifyListeners();
  }

  @override
  void dispose() {
    _disposed = true;
    _deferred = null;
    deferContentApply = null;
    onContentDeferred = null;
    _scheduleIdle = null;
    _filters.removeListener(_rulesChanged);
    loadingListenable.dispose();
    super.dispose();
  }
}

class _PendingPage {
  const _PendingPage({
    required this.generation,
    required this.result,
    required this.hadPreview,
  });
  final int generation;
  final WorkPage result;
  final bool hadPreview;
}

final _gridTextExtents = Expando<GridTextExtentCache>();

class GridTextExtentCache {
  const GridTextExtentCache({
    required this.layoutKey,
    required this.height,
    required this.itemCount,
    required this.prefixHash,
    this.revision,
  });
  final Object layoutKey;
  final double height;
  final int itemCount;
  final int prefixHash;
  final int? revision;
}

int gridItemsPrefixHash(List<WorkItem> items, int count) {
  var hash = 0;
  final n = math.min(count, items.length);
  for (var i = 0; i < n; i++) {
    hash = Object.hash(hash, items[i].id);
  }
  return hash;
}

/// 翻页追加时只量新行；前缀不变则保留已有行高缓存。
double resolveAppendedGridTextExtent({
  required GridTextExtentCache? cached,
  required Object layoutKey,
  required List<WorkItem> items,
  required double Function(Iterable<WorkItem> items) measure,
}) {
  if (cached != null &&
      cached.layoutKey == layoutKey &&
      cached.itemCount <= items.length &&
      gridItemsPrefixHash(items, cached.itemCount) == cached.prefixHash) {
    if (cached.itemCount == items.length) return cached.height;
    final appended = measure(items.sublist(cached.itemCount));
    return math.max(cached.height, appended);
  }
  return measure(items);
}

/// 按控制器内容版本缓存网格文字高度；列表未变化时不做前缀哈希遍历。
({double height, GridTextExtentCache cache}) resolveRevisionedGridTextExtent({
  required GridTextExtentCache? cached,
  required Object layoutKey,
  required List<WorkItem> items,
  required int revision,
  required double Function(Iterable<WorkItem> items) measure,
}) {
  final sameList =
      cached != null &&
      cached.itemCount == items.length &&
      cached.revision == revision;
  if (cached != null && cached.layoutKey == layoutKey && sameList) {
    return (height: cached.height, cache: cached);
  }
  if (cached != null &&
      cached.layoutKey == layoutKey &&
      !sameList &&
      cached.revision != null &&
      cached.revision != revision &&
      cached.itemCount <= items.length &&
      gridItemsPrefixHash(items, cached.itemCount) == cached.prefixHash) {
    // 翻页追加：前缀未变只量新增条目；列表变化时才重算哈希。
    final height = cached.itemCount == items.length
        ? cached.height
        : math.max(cached.height, measure(items.sublist(cached.itemCount)));
    return (
      height: height,
      cache: GridTextExtentCache(
        layoutKey: layoutKey,
        height: height,
        itemCount: items.length,
        prefixHash: gridItemsPrefixHash(items, items.length),
        revision: revision,
      ),
    );
  }
  final height = measure(items);
  final prefixHash = sameList && cached?.revision != null
      ? cached!.prefixHash
      : gridItemsPrefixHash(items, items.length);
  return (
    height: height,
    cache: GridTextExtentCache(
      layoutKey: layoutKey,
      height: height,
      itemCount: items.length,
      prefixHash: prefixHash,
      revision: revision,
    ),
  );
}

/// Grid of works with skeletons, end-of-list states and auto-loading near the bottom.
/// Renders as slivers so it can live inside larger scroll views.
class PagedSliverGrid extends StatelessWidget {
  const PagedSliverGrid({
    super.key,
    required this.controller,
    required this.kind,
    this.showSource = false,
    this.listMode,
    this.padding = const EdgeInsets.fromLTRB(Gap.page, Gap.s, Gap.page, Gap.xl),
  });
  final PagedController controller;
  final MediaKind kind;
  final bool showSource;
  final EdgeInsets padding;
  final bool? listMode;

  Widget _loadingFooter(BuildContext context) {
    return ListenableBuilder(
      listenable: controller.loadingListenable,
      builder: (context, _) => _footer(context),
    );
  }

  @override
  Widget build(BuildContext context) {
    controller.attachScrollGate(
      isBusy: () => scrollContentBusy(context),
      scheduleIdle: (action) => whenScrollIdle(context, action),
    );
    return ListenableBuilder(
      listenable: controller,
      builder: (context, _) {
        final c = controller;
        final useList =
            listMode ??
            SourceManager.instance.manifest(c.source)?.prefersList ??
            (kind == MediaKind.novel);
        if (c.sections == null && c.items.isEmpty) {
          return ListenableBuilder(
            listenable: c.loadingListenable,
            builder: (context, _) {
              final c = controller;
              if (c.error != null) {
                return SliverFillRemaining(
                  // 错误页自带滚动；不向 LayoutBuilder 请求固有高度。
                  child: SourceErrorView(
                    error: c.error!,
                    source: c.source,
                    onRetry: c.refresh,
                  ),
                );
              }
              if (!c.loading && !c.hasNext) {
                return SliverFillRemaining(
                  hasScrollBody: false,
                  child: EmptyState(
                    icon: Icons.search_off_rounded,
                    title: tr('这里什么都没有'),
                    message: tr('换个关键词或筛选条件试试'),
                  ),
                );
              }
              if (!c.loading && c.hasNext) {
                return SliverFillRemaining(
                  hasScrollBody: false,
                  child: OnVisible(
                    key: ValueKey(c.page),
                    onVisible: (visible) {
                      if (visible &&
                          !c.loading &&
                          c.hasNext &&
                          c.error == null &&
                          c._emptyPages <= 3) {
                        requestLoadMoreWhenIdle(c, context);
                      }
                    },
                    child: EmptyState(
                      icon: Icons.filter_alt_outlined,
                      title: tr('这里什么都没有'),
                      message: c.hidden > 0
                          ? tr('（已隐藏 {value0} 部）', {'value0': c.hidden})
                          : null,
                      actions: [
                        FilledButton.tonalIcon(
                          onPressed: () {
                            c._emptyPages = 0;
                            c.loadMore();
                          },
                          icon: const Icon(Icons.expand_more_rounded),
                          label: SelectionContainer.disabled(
                            child: Text(tr('继续加载')),
                          ),
                        ),
                      ],
                    ),
                  ),
                );
              }
              return _skeletonGrid(context, useList);
            },
          );
        }
        if (c.sections != null) {
          return SliverMainAxisGroup(
            slivers: [
              _SectionsSliver(controller: c, listMode: useList),
              SliverToBoxAdapter(child: _loadingFooter(context)),
            ],
          );
        }
        if (useList || kind == MediaKind.article || c.hasPostPresentation) {
          return SliverMainAxisGroup(
            slivers: [
              SliverList.builder(
                itemCount: c.items.length,
                itemBuilder: (context, i) {
                  final item = c.items[i];
                  return kind == MediaKind.article
                      ? FeedArticleTile(item: item, showSource: showSource)
                      : item.json['presentation'] == 'post'
                      ? SubscriptionPostCard(
                          source: item.source,
                          post: SubscriptionPost(item.json),
                        )
                      : useList &&
                            !item.isNovel &&
                            kind != MediaKind.novel &&
                            item.cover.isNotEmpty
                      ? WorkListRow(item: item, sequence: c.sequence)
                      : WorkTextRow(item: item, showSource: showSource);
                },
              ),
              SliverToBoxAdapter(child: _loadingFooter(context)),
            ],
          );
        }
        final aspect = c.aspectRatioFor(kind);
        return SliverCrossAxisBuilder(
          builder: (context, constraints) {
            final cols = gridColumnsFor(context, constraints.crossAxisExtent);
            final cardWidth =
                (constraints.crossAxisExtent -
                    padding.horizontal -
                    (cols - 1) * Gap.m) /
                cols;
            final imageOnly =
                SourceManager.instance.manifest(c.source)?.category ==
                SourceCategory.live;
            final layoutKey = (
              cardWidth,
              showSource,
              Theme.of(context).textTheme,
              MediaQuery.textScalerOf(context),
              Directionality.of(context),
              AppLocalizations.localeKey(AppLocalizations.instance.locale),
            );
            final cachedExtent = _gridTextExtents[c];
            var extraText = 0.0;
            if (!imageOnly) {
              final resolved = resolveRevisionedGridTextExtent(
                cached: cachedExtent,
                layoutKey: layoutKey,
                items: c.items,
                revision: c.contentRevision,
                measure: (items) => cardTextExtent(
                  context,
                  items: items,
                  width: cardWidth,
                  showSource: showSource,
                ),
              );
              extraText = resolved.height;
              if (!identical(resolved.cache, cachedExtent)) {
                _gridTextExtents[c] = resolved.cache;
              }
            }
            return SliverMainAxisGroup(
              slivers: [
                SliverPadding(
                  padding: padding.copyWith(bottom: 0),
                  sliver: SliverGrid(
                    gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
                      crossAxisCount: cols,
                      crossAxisSpacing: Gap.m,
                      mainAxisSpacing: Gap.l,
                      mainAxisExtent: cardWidth / aspect + extraText,
                    ),
                    delegate: SliverChildBuilderDelegate((context, i) {
                      final item = c.items[i];
                      return CoverTile(
                        key: ValueKey(item.id),
                        item: item,
                        aspect: aspect,
                        decodeSize: Size(cardWidth, cardWidth / aspect),
                        imageOnly: imageOnly,
                        showSource: showSource,
                        sequence: c.sequence,
                      );
                    }, childCount: c.items.length),
                  ),
                ),
                SliverToBoxAdapter(
                  child: Padding(
                    padding: EdgeInsets.only(
                      bottom:
                          padding.bottom + MediaQuery.paddingOf(context).bottom,
                    ),
                    child: _loadingFooter(context),
                  ),
                ),
              ],
            );
          },
        );
      },
    );
  }

  Widget _footer(BuildContext context) {
    final c = controller;
    if (c.error != null) {
      return SourceErrorView(
        error: c.error!,
        source: c.source,
        onRetry: c.hasNext ? c.loadMore : c.refresh,
        compact: true,
      );
    }
    if (c.loading) {
      // 已有内容时刷新/翻页保持静默，避免底部转圈随机打断阅读。
      if (c.items.isNotEmpty || c.sections != null) {
        return const SizedBox(height: 24);
      }
      return Padding(
        padding: const EdgeInsets.all(20),
        child: Column(
          children: [
            const SizedBox(
              width: 22,
              height: 22,
              child: CircularProgressIndicator(strokeWidth: 2.4),
            ),
            SourceNetworkHint(source: c.source),
          ],
        ),
      );
    }
    if (!c.hasNext) {
      return Padding(
        padding: const EdgeInsets.all(20),
        child: Center(
          child: Text(
            tr('· 已经到底了 · 共 {value0} 部{value1} ·', {
              'value0': c.items.length,
              'value1': c.hidden > 0
                  ? tr('（已隐藏 {value0} 部）', {'value0': c.hidden})
                  : '',
            }),
            style: context.text.labelMedium?.copyWith(
              color: context.colors.onSurfaceVariant,
            ),
          ),
        ),
      );
    }
    if (c._emptyPages > 3) {
      return Center(
        child: OutlinedButton(
          onPressed: () {
            c._emptyPages = 0;
            c.loadMore();
          },
          child: Text(tr('继续加载')),
        ),
      );
    }
    // 构建和预缓存不代表可见；仅在当前路由实际接近列表末端时翻页。
    // 提前约大半屏开始加载，用户滑到底部时下一页已接上，避免每页停顿。
    final preload = (MediaQuery.sizeOf(context).height * 0.75).clamp(
      280.0,
      900.0,
    );
    return OnVisible(
      key: ValueKey(c.page),
      preload: preload,
      onVisible: (visible) {
        if (visible && !c.loading && c.hasNext && c.error == null) {
          requestLoadMoreWhenIdle(c, context);
        }
      },
      child: const SizedBox(height: 40),
    );
  }

  Widget _skeletonGrid(BuildContext context, bool useList) {
    if (useList || kind == MediaKind.article) {
      return SliverToBoxAdapter(
        child: Column(
          children: [
            const LoadingIndicator(),
            SourceNetworkHint(source: controller.source),
            for (var i = 0; i < 6; i++)
              const Padding(
                padding: EdgeInsets.all(16),
                child: Column(
                  children: [
                    Skeleton(height: 18),
                    SizedBox(height: 10),
                    Skeleton(height: 12),
                  ],
                ),
              ),
          ],
        ),
      );
    }
    final aspect = kind.isPlayable ? 16 / 9 : 0.7;
    final imageOnly =
        SourceManager.instance.manifest(controller.source)?.isLive == true;
    return SliverCrossAxisBuilder(
      builder: (context, constraints) {
        final cols = gridColumnsFor(context, constraints.crossAxisExtent);
        final cardWidth =
            (constraints.crossAxisExtent -
                padding.horizontal -
                (cols - 1) * Gap.m) /
            cols;
        return SliverMainAxisGroup(
          slivers: [
            SliverToBoxAdapter(
              child: Column(
                children: [
                  const LoadingIndicator(
                    padding: EdgeInsets.fromLTRB(16, 16, 16, 4),
                  ),
                  SourceNetworkHint(source: controller.source),
                ],
              ),
            ),
            SliverPadding(
              padding: padding,
              sliver: SliverGrid(
                gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
                  crossAxisCount: cols,
                  crossAxisSpacing: Gap.m,
                  mainAxisSpacing: Gap.l,
                  mainAxisExtent:
                      cardWidth / aspect +
                      (imageOnly ? 0 : cardTextExtent(context)),
                ),
                delegate: SliverChildBuilderDelegate(
                  (_, _) =>
                      CoverTileSkeleton(aspect: aspect, imageOnly: imageOnly),
                  childCount: cols * 4,
                ),
              ),
            ),
          ],
        );
      },
    );
  }
}

class _SectionsSliver extends StatelessWidget {
  const _SectionsSliver({required this.controller, required this.listMode});
  final PagedController controller;
  final bool listMode;

  @override
  Widget build(BuildContext context) {
    final sections = controller.sections!;
    if (listMode) {
      return SliverMainAxisGroup(
        slivers: [
          for (final section in sections) ...[
            SliverToBoxAdapter(child: SectionHeader(section.title)),
            SliverList.builder(
              itemCount: section.items.length,
              itemBuilder: (context, index) {
                final item = section.items[index];
                return item.isNovel || item.cover.isEmpty
                    ? WorkTextRow(item: item)
                    : WorkListRow(item: item);
              },
            ),
          ],
        ],
      );
    }
    return SliverList.builder(
      itemCount: sections.length,
      itemBuilder: (context, i) =>
          WorkCarousel(title: sections[i].title, items: sections[i].items),
    );
  }
}

/// 桌面推荐随窗口排列成多行网格；手机保留横向预览，平板宽屏展开。
class WorkRecommendations extends StatelessWidget {
  const WorkRecommendations({
    super.key,
    required this.title,
    required this.items,
    this.trailing,
    this.onEndReached,
  });

  final String title;
  final List<WorkItem> items;
  final Widget? trailing;
  final VoidCallback? onEndReached;

  @override
  Widget build(BuildContext context) {
    if (items.isEmpty) return const SizedBox.shrink();
    return LayoutBuilder(
      builder: (context, constraints) {
        final tablet = MediaQuery.sizeOf(context).shortestSide >= 600;
        if ((!PlatformCapabilities.desktop &&
                (!tablet || constraints.maxWidth < 720)) ||
            kindOf(items.first) == MediaKind.novel ||
            items.first.isNovel) {
          return WorkCarousel(
            title: title,
            items: items,
            trailing: trailing,
            onEndReached: onEndReached,
          );
        }
        final aspect = gridAspectFor(items, kindOf(items.first));
        final width = constraints.maxWidth - Gap.page * 2;
        final scale = MediaQuery.textScalerOf(context).scale(14) / 14;
        final target = (aspect > 1 ? 240.0 : 160.0) * scale.clamp(1, 1.5);
        final columns = ((width + Gap.m) / (target + Gap.m)).floor().clamp(
          1,
          10,
        );
        final cardWidth = (width - Gap.m * (columns - 1)) / columns;
        return Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            SectionHeader(title, trailing: trailing),
            GridView.builder(
              shrinkWrap: true,
              primary: false,
              physics: const NeverScrollableScrollPhysics(),
              padding: const EdgeInsets.symmetric(horizontal: Gap.page),
              gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
                crossAxisCount: columns,
                crossAxisSpacing: Gap.m,
                mainAxisSpacing: Gap.l,
                mainAxisExtent:
                    cardWidth / aspect +
                    cardTextExtent(context, items: items, width: cardWidth),
              ),
              itemCount: items.length,
              itemBuilder: (context, index) {
                final card = CoverTile(
                  item: items[index],
                  aspect: aspect,
                  decodeSize: Size(cardWidth, cardWidth / aspect),
                );
                return onEndReached != null && index == items.length - 1
                    ? OnVisible(
                        onVisible: (visible) {
                          if (visible) onEndReached?.call();
                        },
                        child: card,
                      )
                    : card;
              },
            ),
          ],
        );
      },
    );
  }
}

/// Horizontal strip of cards with a header.
class WorkCarousel extends StatelessWidget {
  const WorkCarousel({
    super.key,
    required this.title,
    required this.items,
    this.leading,
    this.trailing,
    this.showSource = false,
    this.height,
    this.onEndReached,
  });
  final String title;
  final List<WorkItem> items;
  final Widget? leading;
  final Widget? trailing;
  final bool showSource;
  final double? height;
  final VoidCallback? onEndReached;

  @override
  Widget build(BuildContext context) {
    if (items.isEmpty) return const SizedBox.shrink();
    final aspect = gridAspectFor(items, kindOf(items.first));
    final cardWidth = aspect > 1 ? 200.0 : 118.0;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        SectionHeader(title, leading: leading, trailing: trailing),
        SizedBox(
          height:
              height ??
              cardWidth / aspect +
                  cardTextExtent(
                    context,
                    items: items,
                    width: cardWidth,
                    showSource: showSource,
                  ),
          child: PageGutter(
            child: ListView.separated(
              scrollDirection: Axis.horizontal,
              padding: EdgeInsets.zero,
              itemCount: items.length,
              separatorBuilder: (_, _) => const SizedBox(width: Gap.m),
              itemBuilder: (context, i) {
                final card = SizedBox(
                  width: cardWidth,
                  child: CoverTile(
                    item: items[i],
                    aspect: aspect,
                    decodeSize: Size(cardWidth, cardWidth / aspect),
                    showSource: showSource,
                  ),
                );
                return onEndReached != null && i == items.length - 1
                    ? OnVisible(
                        onVisible: (visible) {
                          if (visible) onEndReached?.call();
                        },
                        child: card,
                      )
                    : card;
              },
            ),
          ),
        ),
      ],
    );
  }
}
