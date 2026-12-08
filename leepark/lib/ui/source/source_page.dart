import 'dart:async';
import 'dart:convert';

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';

import '../../core/localization.dart';
import '../../core/models.dart';
import '../../core/settings.dart';
import '../../engine/source_manager.dart';
import '../../images/cover_retention.dart';
import '../../images/cover_prefetch.dart';
import '../../images/image_store.dart';
import '../../images/image_tasks.dart';
import '../album/open_album.dart';
import '../kit/adaptive_sheet.dart';
import '../nav.dart';
import '../search/source_search_page.dart';
import '../short_video/post_video_feed.dart';
import '../short_video/short_video_page.dart';
import '../subscriptions/subscription_source_page.dart';
import '../theme.dart';
import '../voice/voice_work_filters.dart';
import '../widgets/common.dart';
import '../widgets/content_translation.dart';
import '../widgets/filter_controller.dart';
import '../widgets/image_scroll_binder.dart';
import '../widgets/paged_grid.dart';
import '../widgets/result_visibility.dart';
import '../widgets/source_account_strip.dart';

/// A single source's own entry: one tab per feed (latest, ranking, categories…), each with the
/// source's native filters in a shared sheet beside the tabs.
class SourcePage extends StatefulWidget {
  const SourcePage({
    super.key,
    required this.sourceKey,
    this.initialFeed,
    this.sourceManager,
  });
  final SourceManager? sourceManager;
  final String sourceKey;

  /// Feed tab to open; null = the source's default feed (manifest `defaultFeed`).
  final int? initialFeed;

  @override
  State<SourcePage> createState() => _SourcePageState();
}

class _SourcePageState extends State<SourcePage> {
  bool? _listMode;
  bool _useList(SourceManifest manifest) => _listMode ?? manifest.prefersList;
  bool _hidePreviews = false;
  bool _showBlocked = false;

  final _feedKeys = <String, GlobalKey<_FeedTabState>>{};
  TabController? _tabs;
  int _activeFeed = 0;
  bool _tabsSettled = true;
  int _settleGeneration = 0;

  @override
  void initState() {
    super.initState();
    _sources.retainRuntime(widget.sourceKey);
  }

  List<FeedDef> _feeds = const [];

  void _bindTabs(TabController controller, List<FeedDef> feeds) {
    _feeds = feeds;
    if (_tabs == controller) return;
    _tabs?.removeListener(_onTabsChanged);
    _tabs = controller;
    _activeFeed = controller.index;
    _tabsSettled = !controller.indexIsChanging;
    controller.addListener(_onTabsChanged);
    if (_tabsSettled) {
      _scheduleAdjacentPrefetch();
    }
  }

  bool _tabPressure = false;

  void _onTabsChanged() {
    final controller = _tabs;
    if (controller == null || !mounted) return;
    final settled = !controller.indexIsChanging;
    final index = controller.index;
    // 横向切分类期间压低图片调度（根 binder 也可能收到，这里双保险用 refcount）。
    if (!settled && !_tabPressure) {
      _tabPressure = true;
      ImageScrollPressure.enter();
    } else if (settled && _tabPressure) {
      _tabPressure = false;
      ImageScrollPressure.leave();
    }
    final changed = index != _activeFeed || settled != _tabsSettled;
    if (!changed) return;
    // 仅当分类索引或 settled 变化时重建；保留原语义。
    setState(() {
      _activeFeed = index;
      _tabsSettled = settled;
      if (settled) _settleGeneration++;
    });
    if (settled) {
      _scheduleAdjacentPrefetch();
      final feeds = _feeds;
      final index = _activeFeed;
      CoverRecycleScheduler.schedule(
        shouldAbort: () => !mounted,
        recycle: () async {
          if (!mounted || index < 0 || index >= feeds.length) return;
          _feedKeys[feeds[index].key]?.currentState?.scheduleAheadCoverWarm();
        },
      );
    }
  }

  void _scheduleAdjacentPrefetch() {
    final feeds = _feeds;
    final generation = _settleGeneration;
    final index = _activeFeed;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || generation != _settleGeneration || index != _activeFeed) {
        return;
      }
      for (final offset in [-1, 1]) {
        final next = index + offset;
        if (next < 0 || next >= feeds.length) continue;
        _feedKeys[feeds[next].key]?.currentState?.prefetchFirstPage();
      }
    });
  }

  @override
  void didUpdateWidget(covariant SourcePage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.sourceKey != widget.sourceKey) {
      _sources.releaseRuntime(oldWidget.sourceKey);
      _sources.retainRuntime(widget.sourceKey);
    }
  }

  @override
  void dispose() {
    if (_tabPressure) {
      _tabPressure = false;
      ImageScrollPressure.leave();
    }
    _tabs?.removeListener(_onTabsChanged);
    _tabs = null;
    _sources.releaseRuntime(widget.sourceKey);
    super.dispose();
  }

  Widget _displayControls(BuildContext context, SourceManifest manifest) => Row(
    mainAxisSize: MainAxisSize.min,
    children: [
      if (manifest.feeds.isNotEmpty)
        AnimatedBuilder(
          animation: DefaultTabController.of(context),
          builder: (context, _) {
            final index = DefaultTabController.of(context).index;
            if (index >= manifest.feeds.length) return const SizedBox.shrink();
            final feed = manifest.feeds[index];
            final active =
                _feedKeys[feed.key]?.currentState?._activeFilters ?? 0;
            return Badge(
              isLabelVisible: active > 0,
              label: Text('$active'),
              child: IconButton(
                tooltip: tr('筛选'),
                isSelected: active > 0,
                icon: const Icon(Icons.filter_alt_outlined),
                onPressed: () =>
                    _feedKeys[feed.key]?.currentState?._openFilters(),
              ),
            );
          },
        ),
      ResultVisibility(
        showBlocked: _showBlocked,
        onBlocked: (value) => setState(() => _showBlocked = value),
        supportsPreviews: manifest.can('previewContent'),
        hidePreviews: _hidePreviews,
        onPreviews: (value) => setState(() => _hidePreviews = value),
      ),
      if (!manifest.isArticle)
        IconButton(
          tooltip: tr(_useList(manifest) ? '切换为卡片' : '切换为单行列表'),
          icon: Icon(
            _useList(manifest)
                ? Icons.grid_view_rounded
                : Icons.view_list_rounded,
          ),
          onPressed: () => setState(() => _listMode = !_useList(manifest)),
        ),
    ],
  );
  SourceManager get _sources => widget.sourceManager ?? SourceManager.instance;

  @override
  Widget build(BuildContext context) {
    final account = _sources.accountListenable(widget.sourceKey);
    return ListenableBuilder(
      listenable: AppSettings.instance.watch(const {'dataSavingMode'}),
      builder: (context, _) => account == null
          ? _build(context)
          : ValueListenableBuilder(
              valueListenable: account,
              builder: (context, status, _) => _build(context, status),
            ),
    );
  }

  Widget _build(BuildContext context, [AccountStatus? accountStatus]) {
    final m = _sources.manifest(widget.sourceKey);
    if (m == null) {
      return Scaffold(
        appBar: AppBar(),
        body: EmptyState(
          icon: Icons.extension_off_outlined,
          title: tr('站点未加载'),
        ),
      );
    }
    if (AppSettings.instance.searchOnlySources) {
      return m.can('search')
          ? SourceSearchPage(
              sourceKey: widget.sourceKey,
              sourceManager: _sources,
              searchOnlyEntry: true,
            )
          : Scaffold(
              appBar: AppBar(
                title: Text(m.name),
                bottom: m.account == null
                    ? null
                    : PreferredSize(
                        preferredSize: Size.fromHeight(
                          SourceAccountStrip.height(context),
                        ),
                        child: SourceAccountStrip(
                          source: widget.sourceKey,
                          sourceManager: _sources,
                        ),
                      ),
              ),
              body: EmptyState(
                icon: Icons.search_off_rounded,
                title: tr('超级省流'),
                message: tr('此站点不支持搜索'),
              ),
            );
    }
    if (m.feeds.isEmpty && m.can('subscription')) {
      return SubscriptionSourcePage(
        source: widget.sourceKey,
        sourceManager: _sources,
      );
    }
    if (m.category == SourceCategory.shortvideo) {
      return ShortVideoPage(
        source: widget.sourceKey,
        feedIndex: widget.initialFeed,
      );
    }
    final subscription = m.json['subscription'] as Map?;
    final joinedTabs = <({String label, bool communitiesOnly})>[
      if (subscription?['joinedTargets'] == true &&
          subscription?['joinedCreators'] == true)
        (label: '已关注博主', communitiesOnly: false),
      if (subscription?['joinedTargets'] == true &&
          subscription?['communities'] == true)
        (label: '已加入频道', communitiesOnly: true),
      if (subscription?['joinedTargets'] == true &&
          subscription?['joinedCreators'] != true &&
          subscription?['communities'] != true)
        (label: '已加入或已关注', communitiesOnly: false),
    ];
    final feedTabs = m.feeds.isNotEmpty || joinedTabs.isNotEmpty
        ? TabBar(
            isScrollable: true,
            tabs: [
              for (final f in m.feeds)
                Tab(
                  height:
                      (MediaQuery.textScalerOf(context).scale(16) * 1.5 + Gap.l)
                          .clamp(48.0, double.infinity),
                  child: SelectionContainer.disabled(child: Text(f.label)),
                ),
              for (final joined in joinedTabs)
                Tab(
                  height:
                      (MediaQuery.textScalerOf(context).scale(16) * 1.5 + Gap.l)
                          .clamp(48.0, double.infinity),
                  child: SelectionContainer.disabled(
                    child: Text(tr(joined.label)),
                  ),
                ),
            ],
          )
        : null;
    final tabs = feedTabs == null
        ? null
        : PreferredSize(
            preferredSize: feedTabs.preferredSize,
            child: Row(
              children: [
                Expanded(child: feedTabs),
                Builder(builder: (context) => _displayControls(context, m)),
                const SizedBox(width: Gap.s),
              ],
            ),
          );
    return TranslationPage(
      child: DefaultTabController(
        key: ValueKey((widget.sourceKey, accountStatus?.loggedIn == true)),
        length: m.feeds.length + joinedTabs.length,
        initialIndex:
            (widget.initialFeed ?? _sources.entryFeedIndex(widget.sourceKey))
                .clamp(0, m.feeds.isEmpty ? 0 : m.feeds.length - 1),
        child: Builder(
          builder: (context) {
            _bindTabs(DefaultTabController.of(context), m.feeds);
            return Scaffold(
              appBar: AppBar(
                title: Row(
                  children: [
                    SourceAvatar(widget.sourceKey, size: 28),
                    const SizedBox(width: Gap.m),
                    Flexible(
                      child: Text(m.name, overflow: TextOverflow.ellipsis),
                    ),
                  ],
                ),
                actions: [
                  if (tabs == null)
                    Builder(builder: (context) => _displayControls(context, m)),
                  TranslationControls(source: widget.sourceKey),
                  if (m.can('search'))
                    IconButton(
                      tooltip: tr('搜索'),
                      icon: const Icon(Icons.search_rounded),
                      onPressed: () =>
                          Nav.openSourceSearch(context, widget.sourceKey),
                    ),
                  PopupMenuButton<String>(
                    tooltip: tr('更多'),
                    itemBuilder: (context) => [
                      if (m.can('subscription'))
                        PopupMenuItem(
                          value: 'subscription',
                          child: Text(tr('访问频道或作者')),
                        ),
                      if (m.account == null && m.can('subscription'))
                        PopupMenuItem(value: 'login', child: Text(tr('在原站登录'))),
                      if (m.can('random'))
                        PopupMenuItem(
                          value: 'random',
                          child: SelectionContainer.disabled(
                            child: Text(tr('随机一部')),
                          ),
                        ),
                      PopupMenuItem(
                        value: 'settings',
                        child: SelectionContainer.disabled(
                          child: Text(tr('站点设置')),
                        ),
                      ),
                    ],
                    onSelected: (action) async {
                      if (action == 'subscription') {
                        await Nav.push(
                          context,
                          SubscriptionSourcePage(
                            source: widget.sourceKey,
                            sourceManager: _sources,
                          ),
                        );
                      } else if (action == 'login') {
                        await Nav.login(context, widget.sourceKey);
                      } else if (action == 'random') {
                        await Nav.random(context, widget.sourceKey);
                      } else {
                        await Nav.openSourceSettings(context, widget.sourceKey);
                        if (mounted) setState(() {});
                      }
                    },
                  ),
                ],
                // Login is stated in words where browsing happens, not as a dot on a menu.
                bottom: m.account != null
                    ? PreferredSize(
                        preferredSize: Size.fromHeight(
                          SourceAccountStrip.height(context) +
                              (tabs?.preferredSize.height ?? 0),
                        ),
                        child: Column(
                          children: [
                            SourceAccountStrip(
                              source: widget.sourceKey,
                              sourceManager: _sources,
                            ),
                            ?tabs,
                          ],
                        ),
                      )
                    : tabs,
              ),
              body: m.feeds.isEmpty && joinedTabs.isEmpty
                  ? LayoutBuilder(
                      builder: (context, constraints) => SingleChildScrollView(
                        child: ConstrainedBox(
                          constraints: BoxConstraints(
                            minHeight: constraints.maxHeight,
                          ),
                          child: EmptyState(
                            icon: Icons.dashboard_customize_outlined,
                            title: tr('这个站点没有浏览页'),
                            message: tr('请使用搜索'),
                          ),
                        ),
                      ),
                    )
                  : TabBarView(
                      children: [
                        for (var i = 0; i < m.feeds.length; i++)
                          FeedTab(
                            key: _feedKeys.putIfAbsent(
                              m.feeds[i].key,
                              () => GlobalKey<_FeedTabState>(),
                            ),
                            source: m,
                            sourceManager: _sources,
                            feed: m.feeds[i],
                            listMode: _listMode,
                            hidePreviews: _hidePreviews,
                            showBlocked: _showBlocked,
                            isActive: i == _activeFeed,
                            allowCoverReveal: i == _activeFeed && _tabsSettled,
                            retainDecodedCovers: i == _activeFeed ||
                                (i - _activeFeed).abs() == 1,
                            onFiltersChanged: () => setState(() {}),
                          ),
                        for (final joined in joinedTabs)
                          SubscriptionSourcePage(
                            source: widget.sourceKey,
                            sourceManager: _sources,
                            communitiesOnly: joined.communitiesOnly,
                            embedded: true,
                          ),
                      ],
                    ),
            );
          },
        ),
      ),
    );
  }
}

class FeedTab extends StatefulWidget {
  const FeedTab({
    super.key,
    required this.source,
    required this.feed,
    this.listMode,
    this.hidePreviews = false,
    this.showBlocked = false,
    this.isActive = true,
    this.allowCoverReveal = true,
    this.retainDecodedCovers = true,
    this.sourceManager,
    this.onFiltersChanged,
  });
  final VoidCallback? onFiltersChanged;
  final SourceManager? sourceManager;
  final SourceManifest source;
  final FeedDef feed;
  final bool? listMode;
  final bool hidePreviews;
  final bool showBlocked;
  final bool isActive;
  final bool allowCoverReveal;

  /// 当前或邻接分类保留已解码封面；更远的 KeepAlive tab 回收显存/ImageCache。
  final bool retainDecodedCovers;

  @override
  State<FeedTab> createState() => _FeedTabState();
}

class _FeedTabState extends State<FeedTab> with AutomaticKeepAliveClientMixin {
  StreamSubscription<String>? _authentication;
  String _configuration = '';
  BuildContext? _scrollContext;
  bool _started = false;
  bool _coversEverRevealed = false;
  bool _cachePrefetchStarted = false;
  SourceManager get _sources => widget.sourceManager ?? SourceManager.instance;
  void _configurationChanged() {
    final next = jsonEncode(_sources.settingsOf(widget.source.key));
    if (_configuration == next) return;
    _configuration = next;
    unawaited(_refresh());
  }

  @override
  void initState() {
    super.initState();
    _controller = PagedController(
      _load,
      source: widget.source.key,
      initiallyLoading: true,
    );
    _controller.hidePreviews = widget.hidePreviews;
    _controller.showBlocked = widget.showBlocked;
    _coversEverRevealed = widget.allowCoverReveal;
    _started = widget.isActive;
    _options = widget.feed.defaultOptions();
    final sources = widget.sourceManager ?? SourceManager.instance;
    _initialFilters = FilterController(
      source: widget.source.key,
      scope: 'feed',
      feed: widget.feed.key,
      definitions: widget.feed.options,
      loader: (filter, values, token) => sources.filterOptions(
        widget.source.key,
        scope: 'feed',
        feed: widget.feed.key,
        filter: filter,
        values: values,
        cancelToken: token,
      ),
    );
    _configuration = jsonEncode(sources.settingsOf(widget.source.key));
    sources.addListener(_configurationChanged);
    _initialization = _initializeFilters();
    _authentication = (widget.sourceManager ?? SourceManager.instance)
        .authenticationChanges
        .listen((key) {
          if (key == widget.source.key) unawaited(_refresh());
        });
  }

  Future<void> _goToPage() async {
    var input = '${_controller.page > 0 ? _controller.page : 1}';
    final target = await showDialog<int>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text(tr('跳转指定页')),
        content: TextFormField(
          initialValue: input,
          onChanged: (value) => input = value,
          autofocus: true,
          keyboardType: TextInputType.number,
          decoration: InputDecoration(labelText: tr('页码')),
          onFieldSubmitted: (value) {
            final page = int.tryParse(value);
            if (page != null &&
                page > 0 &&
                (_controller.totalPages == null ||
                    page <= _controller.totalPages!)) {
              Navigator.pop(context, page);
            }
          },
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: Text(tr('取消')),
          ),
          TextButton(
            onPressed: () {
              final page = int.tryParse(input);
              if (page != null &&
                  page > 0 &&
                  (_controller.totalPages == null ||
                      page <= _controller.totalPages!)) {
                Navigator.pop(context, page);
              }
            },
            child: Text(tr('跳转')),
          ),
        ],
      ),
    );
    if (target == null || !mounted) return;
    await _controller.jumpToPage(target);
    if (!mounted || _scrollContext == null || _controller.error != null) return;
    final scroll = PrimaryScrollController.maybeOf(_scrollContext!);
    if (scroll != null && scroll.hasClients) scroll.jumpTo(0);
  }

  bool _forceRefresh = false;
  late Map<String, Object?> _options;
  Map<String, Object?> _common = const {};
  late final PagedController _controller;
  late final FilterController _initialFilters;
  late final Future<void> _initialization;

  int get _activeFilters {
    final defaults = widget.feed.defaultOptions();
    return (_controller.dateRange == null ? 0 : 1) +
        _common.length +
        _options.entries.where((entry) {
          final initial = defaults[entry.key];
          return entry.value is List && initial is List
              ? !listEquals(entry.value as List, initial)
              : entry.value != initial;
        }).length;
  }

  Future<void> _openFilters() async {
    await _initialization;
    if (!mounted) return;
    final result = await showAdaptiveSheet<FilterSheetResult>(
      context: context,
      isScrollControlled: true,
      builder: (_) => FilterSheet(
        manifest: widget.source,
        feed: widget.feed,
        values: _options,
        commonValues: _common,
        dateRange: _controller.dateRange,
        sourceManager: widget.sourceManager ?? SourceManager.instance,
        keyword: '',
      ),
    );
    if (!mounted || result == null) return;
    setState(() {
      _controller.dateRange = result.dateRange;
      _options = result.filters;
      _common = result.common;
    });
    widget.onFiltersChanged?.call();
    await _refresh();
  }

  Future<void> _initializeFilters() async {
    final preset = AppSettings.instance.rememberedFilters(
      widget.source.key,
      widget.feed.key,
    );
    _controller.dateRange = FilterSheet.savedRange(preset);
    _common = Map<String, Object?>.from(preset['common'] as Map? ?? {});
    await _initialFilters.initialize(
      initialValues: Map<String, Object?>.from(preset['filters'] as Map? ?? {}),
    );
    await _initialFilters.loadEnabledDynamic();
    if (!mounted) return;
    _options = _initialFilters.values;
    if (preset.isNotEmpty) widget.onFiltersChanged?.call();
    _controller.loading = false;
    if (widget.isActive || _started) {
      _started = true;
      unawaited(_controller.loadMore());
    } else {
      unawaited(prefetchFirstPage());
    }
  }

  Future<WorkPage> _load(int page, String? cursor) =>
      (widget.sourceManager ?? SourceManager.instance).feed(
        widget.source.key,
        widget.feed.key,
        page: page,
        cursor: cursor,
        options: _options,
        common: _common,
        refresh: _forceRefresh,
        onCached: page == 1 ? _controller.cachedReceiver() : null,
      );

  /// 空闲时预取相邻分类首页进 HomeCache，并尽量预热首屏封面解码。
  /// 滑动 / fling 中不触发 JsEngine；停稳后再请求。
  Future<void> prefetchFirstPage() async {
    if (_cachePrefetchStarted || _started || !mounted) return;
    await _initialization;
    if (!mounted || _started || _cachePrefetchStarted) return;
    if (ImageScrollPressure.active) {
      void retry() {
        if (ImageScrollPressure.active) return;
        ImageScrollPressure.listenable.removeListener(retry);
        if (!mounted || _started || _cachePrefetchStarted) return;
        unawaited(prefetchFirstPage());
      }

      ImageScrollPressure.listenable.addListener(retry);
      return;
    }
    _cachePrefetchStarted = true;
    try {
      final page = await _sources.feed(
        widget.source.key,
        widget.feed.key,
        options: _options,
        common: _common,
        background: true,
      );
      if (!mounted || _started || ImageScrollPressure.active) return;
      var warmed = 0;
      for (final item in page.items) {
        if (warmed >= 9) break;
        final url = item.cover;
        if (url.isEmpty) continue;
        warmed++;
        unawaited(
          ImageStore.instance
              .load(
                url: url,
                partition: item.source,
                priority: ImagePriority.preload,
                manifest: _sources.manifest(item.source),
              )
              .then((_) {}, onError: (_) {}),
        );
        // 相邻分类首屏：字节预热后再解码钉扎（有把握的屏幕尺寸估算）。
        if (mounted) {
          final size = MediaQuery.sizeOf(context);
          final cols = 3;
          final tile = Size(size.width / cols, size.width / cols / 0.7);
          unawaited(
            CoverPrefetch.warm(
              context,
              source: item.source,
              url: url,
              logicalSize: tile,
            ),
          );
        }
      }
    } catch (_) {
      // 预取失败时切过去仍走正常 loadMore。
    }
  }

  Future<void> _refresh({bool retainItems = false}) async {
    _forceRefresh = true;
    try {
      await _controller.refresh(retainItems: retainItems);
    } finally {
      _forceRefresh = false;
    }
  }

  @override
  void didUpdateWidget(covariant FeedTab oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.hidePreviews != widget.hidePreviews ||
        oldWidget.showBlocked != widget.showBlocked) {
      _controller.setVisibility(
        previews: widget.hidePreviews,
        blocked: widget.showBlocked,
      );
    }
    if (widget.isActive && !_started) {
      _started = true;
      unawaited(_controller.loadMore());
    } else if (!widget.isActive && !_started) {
      unawaited(prefetchFirstPage());
    }
    if (widget.allowCoverReveal && !_coversEverRevealed) {
      _coversEverRevealed = true;
    }
    if (oldWidget.retainDecodedCovers && !widget.retainDecodedCovers) {
      _scheduleIdleCoverRecycle();
    }
  }

  DateTime? _lastScrollPrefetch;
  double _lastScrollPixels = 0;

  void scheduleAheadCoverWarm() {
    if (!mounted || !widget.allowCoverReveal) return;
    final items = _controller.items;
    if (items.isEmpty) return;
    final size = MediaQuery.sizeOf(context);
    final tile = Size(size.width / 3, size.width / 3 / 0.7);
    final covers = [
      for (final item in items)
        if (item.cover.isNotEmpty) (source: item.source, url: item.cover),
    ];
    final scroll = _scrollContext == null
        ? null
        : PrimaryScrollController.maybeOf(_scrollContext!);
    var first = 0;
    var visible = CoverPrefetch.perScreen;
    if (scroll != null && scroll.hasClients) {
      final metrics = scroll.position;
      final cols = 3;
      final rowExtent = tile.height + 48; // 封面+标题粗估
      if (rowExtent > 0 && metrics.viewportDimension > 0) {
        first = ((metrics.pixels / rowExtent) * cols)
            .floor()
            .clamp(0, covers.length);
        visible = ((metrics.viewportDimension / rowExtent) * cols)
            .ceil()
            .clamp(1, CoverPrefetch.perScreen * 2);
      }
    } else {
      first = (covers.length / 4).floor().clamp(0, covers.length);
    }
    CoverPrefetch.warmFromScroll(
      context,
      covers: covers,
      firstVisible: first,
      visibleCount: visible,
      forward: true,
      logicalSize: tile,
      scrolling: false,
    );
  }

  bool _onFeedScroll(ScrollNotification notification) {
    if (notification.depth != 0) return false;
    if (!widget.allowCoverReveal || !mounted) return false;
    final items = _controller.items;
    if (items.isEmpty) return false;
    if (notification is ScrollUpdateNotification) {
      final metrics = notification.metrics;
      if (metrics.axis != Axis.vertical || metrics.viewportDimension <= 0) {
        return false;
      }
      final now = DateTime.now();
      if (_lastScrollPrefetch != null &&
          now.difference(_lastScrollPrefetch!) <
              const Duration(milliseconds: 48)) {
        return false;
      }
      _lastScrollPrefetch = now;
      final size = MediaQuery.sizeOf(context);
      final tile = Size(size.width / 3, size.width / 3 / 0.7);
      final covers = [
        for (final item in items)
          if (item.cover.isNotEmpty) (source: item.source, url: item.cover),
      ];
      final cols = 3;
      final rowExtent = tile.height + 48;
      final first = ((metrics.pixels / rowExtent) * cols)
          .floor()
          .clamp(0, covers.length);
      final visible = ((metrics.viewportDimension / rowExtent) * cols)
          .ceil()
          .clamp(1, CoverPrefetch.perScreen * 2);
      final forward = metrics.pixels >= _lastScrollPixels;
      _lastScrollPixels = metrics.pixels;
      CoverPrefetch.warmFromScroll(
        context,
        covers: covers,
        firstVisible: first,
        visibleCount: visible,
        forward: forward,
        logicalSize: tile,
        scrolling: true,
      );
    } else if (notification is ScrollEndNotification) {
      scheduleAheadCoverWarm();
    }
    return false;
  }

  void _scheduleIdleCoverRecycle() {
    // CoverRetention(retain:false) 已卸载远 tab 封面 widget。
    // 不再 ImageCache.evict：避免清掉邻接/回流分类仍在用的解码图导致一闪一闪。
    CoverRecycleScheduler.schedule(
      shouldAbort: () => !mounted || widget.retainDecodedCovers,
      recycle: () async {
        if (!mounted || widget.retainDecodedCovers) return;
        // 故意不清缓存；仅保留调度钩子便于测试与日后收窄回收。
      },
    );
  }

  @override
  void dispose() {
    _authentication?.cancel();
    _sources.removeListener(_configurationChanged);
    _initialFilters.dispose();
    _controller.dispose();
    super.dispose();
  }

  @override
  bool get wantKeepAlive => true;

  @override
  Widget build(BuildContext context) {
    super.build(context);
    return CoverRetention(
      retain: widget.retainDecodedCovers,
      child: PostVideoContext(
      scope: PostVideoScope(
        source: widget.source.key,
        title: '${widget.source.name} · ${widget.feed.label}',
        feed: widget.feed.key,
        options: Map.of(_options),
        common: Map.of(_common),
      ),
      child: Scaffold(
        floatingActionButton: ListenableBuilder(
          listenable: _controller,
          builder: (context, _) => Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              FloatingActionButton.small(
                heroTag: null,
                tooltip: tr('跳转指定页'),
                onPressed: _controller.loading ? null : _goToPage,
                child: const Icon(Icons.find_in_page_outlined),
              ),
              const SizedBox(height: Gap.s),
              FloatingActionButton.small(
                heroTag: null,
                tooltip: tr('回到顶部'),
                onPressed: () {
                  final scroll = _scrollContext == null
                      ? null
                      : PrimaryScrollController.maybeOf(_scrollContext!);
                  if (scroll != null && scroll.hasClients) {
                    unawaited(
                      scroll.animateTo(
                        0,
                        duration: const Duration(milliseconds: 250),
                        curve: Curves.easeOut,
                      ),
                    );
                  }
                },
                child: const Icon(Icons.vertical_align_top_rounded),
              ),
            ],
          ),
        ),
        body: Builder(
          builder: (context) {
            _scrollContext = context;
            return ParkRefresh(
              onRefresh: () => _refresh(retainItems: true),
              child: ImageScrollBinder(
                child: NotificationListener<ScrollNotification>(
                  onNotification: _onFeedScroll,
                  child: CustomScrollView(
                  physics: const AlwaysScrollableScrollPhysics(),
                  key: PageStorageKey(
                    'scroll-${widget.source.key}-${widget.feed.key}',
                  ),
                  slivers: [
                    if (widget.source.category == SourceCategory.asmr)
                      SliverToBoxAdapter(
                        child: VoiceWorkFilters(controller: _controller),
                      ),
                    if (widget.source.supportsAlbumMode ||
                        widget.source.supportsShortVideoMode)
                      SliverToBoxAdapter(
                        child: Padding(
                          padding: const EdgeInsets.fromLTRB(
                            Gap.page,
                            Gap.s,
                            Gap.page,
                            0,
                          ),
                          child: Wrap(
                            crossAxisAlignment: WrapCrossAlignment.center,
                            spacing: Gap.s,
                            runSpacing: Gap.xs,
                            children: [
                              if (widget.source.supportsAlbumMode)
                                ToolbarButton.icon(
                                  label: Text(tr('相册')),
                                  icon: const Icon(
                                    Icons.photo_library_outlined,
                                    size: 18,
                                  ),
                                  onPressed: () => openMediaAlbum(
                                    context,
                                    source: widget.source.key,
                                    title:
                                        '${widget.source.name} · ${widget.feed.label}',
                                    scope: {
                                      'feed': widget.feed.key,
                                      'options': Map.of(_options),
                                      'common': Map.of(_common),
                                    },
                                    sources:
                                        widget.sourceManager ??
                                        SourceManager.instance,
                                  ),
                                ),
                              if (widget.source.supportsShortVideoMode)
                                ToolbarButton.icon(
                                  label: Text(tr('短视频模式')),
                                  icon: const Icon(
                                    Icons.smart_display_outlined,
                                    size: 18,
                                  ),
                                  onPressed: () => Nav.push(
                                    context,
                                    ShortVideoPage(
                                      source: widget.source.key,
                                      postScope: PostVideoScope(
                                        source: widget.source.key,
                                        title:
                                            '${widget.source.name} · ${widget.feed.label}',
                                        feed: widget.feed.key,
                                        options: Map.of(_options),
                                        common: Map.of(_common),
                                      ),
                                    ),
                                  ),
                                ),
                            ],
                          ),
                        ),
                      ),
                    ListenableBuilder(
                      listenable: _controller,
                      builder: (context, _) => _controller.staleCache
                          ? SliverToBoxAdapter(
                              child: Padding(
                                padding: const EdgeInsets.fromLTRB(
                                  Gap.page,
                                  Gap.m,
                                  Gap.page,
                                  0,
                                ),
                                child: Text(
                                  tr('网络暂不可用，正在显示之前缓存的主页数据'),
                                  style: context.text.bodySmall?.copyWith(
                                    color: context.colors.onSurfaceVariant,
                                  ),
                                ),
                              ),
                            )
                          : const SliverToBoxAdapter(),
                    ),
                    ListenableBuilder(
                      listenable: _controller,
                      builder: (context, _) =>
                          _controller.total != null &&
                              !_controller.hasVoiceFilters &&
                              _controller.items.isNotEmpty
                          ? SliverToBoxAdapter(
                              child: Padding(
                                padding: const EdgeInsets.fromLTRB(
                                  Gap.page,
                                  Gap.s,
                                  Gap.page,
                                  0,
                                ),
                                child: Text(
                                  tr('约 {value0} 部作品', {
                                    'value0': formatCount(_controller.total),
                                  }),
                                  style: context.text.labelMedium?.copyWith(
                                    color: context.colors.onSurfaceVariant,
                                  ),
                                ),
                              ),
                            )
                          : const SliverToBoxAdapter(),
                    ),
                    if (!_coversEverRevealed && !widget.allowCoverReveal)
                      _CoverRevealSkeleton(
                        kind: widget.source.kind,
                        listMode: widget.listMode,
                        source: widget.source.key,
                      )
                    else
                      PagedSliverGrid(
                        controller: _controller,
                        kind: widget.source.kind,
                        listMode: widget.listMode,
                      ),
                  ],
                ),
                ),
              ),
            );
          },
        ),
      ),
      ),
    );
  }
}

class _CoverRevealSkeleton extends StatelessWidget {
  const _CoverRevealSkeleton({
    required this.kind,
    required this.source,
    this.listMode,
  });
  final MediaKind kind;
  final String source;
  final bool? listMode;

  @override
  Widget build(BuildContext context) {
    final useList =
        listMode ??
        SourceManager.instance.manifest(source)?.prefersList ??
        (kind == MediaKind.novel);
    if (useList || kind == MediaKind.article) {
      return SliverToBoxAdapter(
        child: Column(
          children: [
            const LoadingIndicator(),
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
    return SliverLayoutBuilder(
      builder: (context, constraints) {
        final cols = gridColumnsFor(context, constraints.crossAxisExtent);
        final cardWidth =
            (constraints.crossAxisExtent - Gap.page * 2 - (cols - 1) * Gap.m) /
            cols;
        return SliverMainAxisGroup(
          slivers: [
            const SliverToBoxAdapter(
              child: LoadingIndicator(
                padding: EdgeInsets.fromLTRB(16, 16, 16, 4),
              ),
            ),
            SliverPadding(
              padding: const EdgeInsets.fromLTRB(
                Gap.page,
                Gap.s,
                Gap.page,
                Gap.xl,
              ),
              sliver: SliverGrid(
                gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
                  crossAxisCount: cols,
                  crossAxisSpacing: Gap.m,
                  mainAxisSpacing: Gap.l,
                  mainAxisExtent: cardWidth / aspect + 48,
                ),
                delegate: SliverChildBuilderDelegate(
                  (context, index) => const Skeleton(height: double.infinity),
                  childCount: cols * 3,
                ),
              ),
            ),
          ],
        );
      },
    );
  }
}
