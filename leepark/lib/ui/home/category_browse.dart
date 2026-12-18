import 'dart:async';
import 'dart:convert';

import 'package:dio/dio.dart';
import 'package:flutter/material.dart';

import '../../core/localization.dart';
import '../../core/models.dart';
import '../../core/settings.dart';
import '../../core/work_scheduler.dart';
import '../../engine/source_manager.dart';
import '../../images/cover_prefetch.dart';
import '../../images/image_store.dart';
import '../../images/image_tasks.dart';
import '../kit/adaptive_sheet.dart';
import '../nav.dart';
import '../settings/source_manage_page.dart';
import '../short_video/post_video_feed.dart';
import '../subscriptions/subscription_source_page.dart';
import '../tavern/tavern_domain_notice.dart';
import '../theme.dart';
import '../widgets/common.dart';
import '../widgets/image_scroll_binder.dart';
import '../widgets/paged_grid.dart';
import 'discovery_catalog.dart';
import 'sites_page.dart' show SiteRow;

typedef DiscoverySourceChoice = ({bool select, String source});

/// 分类页主体：一次只展示一个来源的内容；切源时释放旧控制器与请求。
class CategoryBrowseBody extends StatefulWidget {
  const CategoryBrowseBody({
    super.key,
    required this.category,
    this.initialSourceKey,
    this.onSourceChanged,
    this.showBlocked = false,
    this.sourceManager,
  });

  final SourceCategory category;
  final String? initialSourceKey;
  final ValueChanged<String>? onSourceChanged;
  final bool showBlocked;
  final SourceManager? sourceManager;

  @override
  State<CategoryBrowseBody> createState() => _CategoryBrowseBodyState();
}

class _CategoryBrowseBodyState extends State<CategoryBrowseBody> {
  late final Listenable _dataSaver = AppSettings.instance.watch(const {
    'dataSavingMode',
  });
  late Listenable _changes;
  String? _selectedKey;
  String? _shownKey;
  String? _prefetchScheduledKey;
  String? _activePrefetchKey;

  SourceManager get _sources => widget.sourceManager ?? SourceManager.instance;

  @override
  void initState() {
    super.initState();
    _selectedKey = widget.initialSourceKey;
    _bind();
  }

  @override
  void didUpdateWidget(covariant CategoryBrowseBody oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.category != widget.category) {
      _selectedKey = widget.initialSourceKey;
    }
    if (oldWidget.sourceManager != widget.sourceManager) _bind();
  }

  void _bind() {
    _changes = Listenable.merge([_sources, _dataSaver]);
  }

  void _selectSource(String key) {
    if (key == _selectedKey) return;
    // Start the runtime on press instead of waiting for the new feed's
    // initState, so bootstrap overlaps the chip switch animation.
    unawaited(_sources.prewarmSource(key));
    setState(() {
      _selectedKey = key;
      _prefetchScheduledKey = null;
    });
    widget.onSourceChanged?.call(key);
  }

  String _prefetchKey(String key) => 'category-neighbor-prefetch:$key';

  void _cancelNeighborPrefetch() {
    final active = _activePrefetchKey;
    if (active != null) {
      WorkScheduler.instance.cancelBackground(active);
      _activePrefetchKey = null;
    }
  }

  void _maybePrefetchNeighbors(
    String selectedKey,
    List<InstalledSource> content,
  ) {
    if (_prefetchScheduledKey == selectedKey) return;
    _prefetchScheduledKey = selectedKey;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      _scheduleNeighborPrefetch(selectedKey, content);
    });
  }

  void _scheduleNeighborPrefetch(
    String selectedKey,
    List<InstalledSource> content,
  ) {
    if (AppSettings.instance.dataSaver || content.length < 2) return;
    final index = content.indexWhere((source) => source.key == selectedKey);
    if (index < 0) return;
    _cancelNeighborPrefetch();
    final taskKey = _prefetchKey(selectedKey);
    _activePrefetchKey = taskKey;
    WorkScheduler.instance.cancelBackground(taskKey);
    WorkScheduler.instance.scheduleBackground(taskKey, () async {
      if (!mounted || _selectedKey != selectedKey) return;
      for (final offset in const [-1, 1]) {
        final next = index + offset;
        if (next < 0 || next >= content.length) continue;
        if (!mounted || _selectedKey != selectedKey) return;
        final source = content[next];
        final manifest = _sources.manifest(source.key);
        if (manifest == null || manifest.feeds.isEmpty) continue;
        final feed =
            manifest.feeds[_sources
                .entryFeedIndex(source.key)
                .clamp(0, manifest.feeds.length - 1)];
        await _sources.prewarmSource(source.key);
        if (!mounted || _selectedKey != selectedKey) return;
        try {
          final page = await _sources.feed(
            source.key,
            feed.key,
            options: feed.defaultOptions(),
            background: true,
          );
          if (!mounted || _selectedKey != selectedKey) return;
          var warmed = 0;
          for (final item in page.items) {
            if (warmed >= 4) break;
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
            if (warmed <= 2 && mounted) {
              final size = MediaQuery.sizeOf(context);
              final tile = Size(size.width / 3, size.width / 3 / 0.7);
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
          // 预取失败时切过去仍走正常加载。
        }
      }
      if (identical(_activePrefetchKey, taskKey)) _activePrefetchKey = null;
    }, delay: const Duration(milliseconds: 900));
  }

  Future<void> _openAllSources(BuildContext context) async {
    final result = await showDiscoverySourceSheet(
      context,
      category: widget.category,
      selectedKey: _selectedKey,
      sourceManager: _sources,
    );
    if (!mounted || result == null) return;
    if (result.select) {
      _selectSource(result.source);
    } else {
      await Nav.openSource(this.context, result.source);
    }
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: _changes,
      builder: (context, _) {
        final sm = _sources;
        final content = discoveryCategoryContentSources(
          widget.category,
          manager: sm,
        );
        final catalog = discoveryCategoryCatalogSources(
          widget.category,
          manager: sm,
        );
        final tools = discoveryCategoryToolSources(
          widget.category,
          manager: sm,
        );
        final total = content.length + catalog.length + tools.length;
        final dataSaver = AppSettings.instance.dataSaver;

        if (content.isEmpty) {
          return _emptyCategory(
            context,
            sm,
            total: total,
            dataSaver: dataSaver,
          );
        }
        if (dataSaver) {
          return _CategoryDataSaverList(
            category: widget.category,
            content: content,
            catalog: catalog,
            tools: tools,
          );
        }

        var selectedKey = _selectedKey;
        if (selectedKey == null ||
            !content.any((source) => source.key == selectedKey)) {
          selectedKey = content.first.key;
          _selectedKey = selectedKey;
          _shownKey = selectedKey;
        }
        var shownKey = _shownKey;
        if (shownKey == null ||
            !content.any((source) => source.key == shownKey)) {
          shownKey = selectedKey;
          _shownKey = selectedKey;
        }
        final selected = content.firstWhere(
          (source) => source.key == selectedKey,
        );
        final shown = content.firstWhere((source) => source.key == shownKey);
        _maybePrefetchNeighbors(selectedKey, content);
        return Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            _CategorySourceHeader(
              category: widget.category,
              content: content,
              totalCount: total,
              selectedKey: selectedKey,
              sourceManager: sm,
              onSelect: _selectSource,
              onOpenAll: () => _openAllSources(context),
            ),
            Expanded(
              child: _selectedContent(
                context,
                selected,
                shown,
                selectedKey,
                shownKey,
              ),
            ),
          ],
        );
      },
    );
  }

  @override
  void dispose() {
    _cancelNeighborPrefetch();
    super.dispose();
  }

  Widget _selectedContent(
    BuildContext context,
    InstalledSource source,
    InstalledSource shown,
    String selectedKey,
    String shownKey,
  ) {
    final manifest = source.manifest!;
    if (manifest.feeds.isNotEmpty) {
      Widget feed(InstalledSource s) {
        final m = s.manifest!;
        final index = _sources
            .entryFeedIndex(s.key)
            .clamp(0, m.feeds.length - 1);
        return CategorySourceFeed(
          sourceKey: s.key,
          feed: m.feeds[index],
          category: widget.category,
          showBlocked: widget.showBlocked,
          sourceManager: _sources,
          onFirstContent: () {
            if (!mounted || _selectedKey != s.key) return;
            if (_shownKey != s.key) {
              setState(() => _shownKey = s.key);
            }
          },
        );
      }

      final pending = shownKey != selectedKey;
      Widget slot(InstalledSource s, {required bool visible}) =>
          Positioned.fill(
            key: ValueKey('category-source-${s.key}'),
            child: Offstage(
              offstage: !visible,
              child: IgnorePointer(ignoring: !visible, child: feed(s)),
            ),
          );
      // Keep the previous source mounted and visible until the new source's
      // first page settles; the pending feed loads offstage and is promoted
      // in place by its stable key/structure without rebuilding.
      return Stack(
        fit: StackFit.expand,
        children: [
          if (pending) slot(shown, visible: true),
          slot(source, visible: !pending),
        ],
      );
    }
    if (manifest.can('subscription')) {
      return SingleChildScrollView(
        key: PageStorageKey('discovery-sub:${source.key}'),
        padding: EdgeInsets.fromLTRB(
          0,
          Gap.s,
          0,
          Gap.xl + MediaQuery.paddingOf(context).bottom,
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (widget.category == SourceCategory.tavern)
              const TavernDomainNotice(),
            Padding(
              padding: const EdgeInsets.fromLTRB(Gap.page, 0, Gap.page, Gap.m),
              child: SubscriptionSourceEntry(
                source: source.key,
                sourceManager: _sources,
              ),
            ),
          ],
        ),
      );
    }
    return const SizedBox.shrink();
  }

  Widget _emptyCategory(
    BuildContext context,
    SourceManager sm, {
    required int total,
    required bool dataSaver,
  }) {
    if (sm.initializationError != null) {
      return EmptyState(
        icon: Icons.error_outline,
        title: tr('站点加载失败'),
        actions: [
          FilledButton(
            onPressed: () async {
              try {
                await sm.init();
              } catch (_) {}
            },
            child: SelectionContainer.disabled(child: Text(tr('重试'))),
          ),
        ],
      );
    }
    if (!sm.loaded) {
      return const Center(child: CircularProgressIndicator());
    }
    if (total == 0) {
      return EmptyState(
        icon: Icons.extension_off_outlined,
        title: tr('这个分类还没有启用的站点'),
        message: tr('在站点管理中启用或安装站点'),
        actions: [
          FilledButton(
            onPressed: () => Nav.push(context, const SourceManagePage()),
            child: SelectionContainer.disabled(child: Text(tr('站点管理'))),
          ),
        ],
      );
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Align(
          alignment: AlignmentDirectional.centerEnd,
          child: Padding(
            padding: const EdgeInsets.fromLTRB(
              Gap.page,
              Gap.xs,
              Gap.page,
              Gap.xs,
            ),
            child: TextButton(
              onPressed: () => _openAllSources(context),
              style: TextButton.styleFrom(
                foregroundColor: context.colors.primary,
                minimumSize: const Size(48, 40),
                padding: const EdgeInsets.symmetric(horizontal: Gap.xs),
                textStyle: context.text.labelMedium?.copyWith(
                  fontWeight: FontWeight.w600,
                ),
              ),
              child: SelectionContainer.disabled(
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Text(tr('全部 {value0} 个源', {'value0': total})),
                    const SizedBox(width: 2),
                    const Icon(Icons.chevron_right_rounded, size: 16),
                  ],
                ),
              ),
            ),
          ),
        ),
        Expanded(
          child: EmptyState(
            icon: Icons.explore_outlined,
            title: tr('暂时没有内容'),
            message: dataSaver
                ? tr('主页和域页仅显示站点入口，进入站点后再加载作品')
                : tr('可切换分类，或通过站点入口浏览和搜索'),
            actions: [
              OutlinedButton(
                onPressed: () => _openAllSources(context),
                child: SelectionContainer.disabled(child: Text(tr('全部来源'))),
              ),
              FilledButton(
                onPressed: () => Nav.push(context, const SourceManagePage()),
                child: SelectionContainer.disabled(child: Text(tr('站点管理'))),
              ),
            ],
          ),
        ),
      ],
    );
  }
}

/// 省流量模式下分类页只列站点入口，不自动加载作品流。
class _CategoryDataSaverList extends StatelessWidget {
  const _CategoryDataSaverList({
    required this.category,
    required this.content,
    required this.catalog,
    required this.tools,
  });

  final SourceCategory category;
  final List<InstalledSource> content;
  final List<InstalledSource> catalog;
  final List<InstalledSource> tools;

  @override
  Widget build(BuildContext context) => ListView(
    key: PageStorageKey('discovery-saver:${category.name}'),
    padding: EdgeInsets.only(
      top: Gap.s,
      bottom: Gap.xl + MediaQuery.paddingOf(context).bottom,
    ),
    children: [
      if (category == SourceCategory.tavern) const TavernDomainNotice(),
      if (content.isNotEmpty)
        RowGroup(
          title: tr('内容来源'),
          children: [
            for (final source in content)
              SiteRow(
                source: source,
                showMore: false,
                showDetails: false,
                showEnterButton: true,
              ),
          ],
        ),
      if (catalog.isNotEmpty)
        RowGroup(
          title: tr('资料与排行'),
          children: [
            for (final source in catalog)
              SiteRow(
                source: source,
                showMore: false,
                showDetails: false,
                showEnterButton: true,
              ),
          ],
        ),
      if (tools.isNotEmpty)
        RowGroup(
          title: tr('工具'),
          children: [
            for (final source in tools)
              SiteRow(
                source: source,
                showMore: false,
                showDetails: false,
                showEnterButton: true,
              ),
          ],
        ),
      const SizedBox(height: Gap.s),
    ],
  );
}

class _CategorySourceHeader extends StatelessWidget {
  const _CategorySourceHeader({
    required this.category,
    required this.content,
    required this.totalCount,
    required this.selectedKey,
    required this.sourceManager,
    required this.onSelect,
    required this.onOpenAll,
  });

  final SourceCategory category;
  final List<InstalledSource> content;
  final int totalCount;
  final String selectedKey;
  final SourceManager sourceManager;
  final ValueChanged<String> onSelect;
  final VoidCallback onOpenAll;

  @override
  Widget build(BuildContext context) {
    final colors = context.colors;
    final manifest = sourceManager.manifest(selectedKey);
    final feeds = manifest?.feeds ?? const <FeedDef>[];
    final meta = manifest == null
        ? ''
        : feeds.isEmpty
        ? manifest.name
        : () {
            final index = sourceManager
                .entryFeedIndex(selectedKey)
                .clamp(0, feeds.length - 1);
            return '${manifest.name} · ${feeds[index].label}';
          }();
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(Gap.page, 2, Gap.page, 0),
          child: Row(
            children: [
              Text(
                tr('来源'),
                style: context.text.labelSmall?.copyWith(
                  color: colors.onSurfaceVariant,
                  fontWeight: FontWeight.w600,
                ),
              ),
              const Spacer(),
              TextButton(
                onPressed: onOpenAll,
                style: TextButton.styleFrom(
                  foregroundColor: colors.primary,
                  minimumSize: const Size(48, 40),
                  padding: const EdgeInsets.symmetric(horizontal: Gap.xs),
                  textStyle: context.text.labelMedium?.copyWith(
                    fontWeight: FontWeight.w600,
                  ),
                ),
                child: SelectionContainer.disabled(
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Text(tr('全部 {value0} 个源', {'value0': totalCount})),
                      const SizedBox(width: 2),
                      const Icon(Icons.chevron_right_rounded, size: 16),
                    ],
                  ),
                ),
              ),
            ],
          ),
        ),
        SizedBox(
          height: 48,
          child: ListView.separated(
            scrollDirection: Axis.horizontal,
            padding: const EdgeInsets.symmetric(horizontal: Gap.page),
            itemCount: content.length,
            separatorBuilder: (_, _) => const SizedBox(width: Gap.s),
            itemBuilder: (context, index) {
              final source = content[index];
              final selected = source.key == selectedKey;
              return Center(
                child: _SourceChip(
                  source: source,
                  selected: selected,
                  onTap: () => onSelect(source.key),
                ),
              );
            },
          ),
        ),
        Padding(
          padding: const EdgeInsets.fromLTRB(Gap.page, 4, Gap.page, 6),
          child: Row(
            children: [
              Expanded(
                child: Text(
                  meta,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: context.text.labelSmall?.copyWith(
                    color: colors.onSurfaceVariant,
                  ),
                ),
              ),
              TextButton(
                onPressed: () => Nav.openSource(context, selectedKey),
                style: TextButton.styleFrom(
                  foregroundColor: colors.primary,
                  minimumSize: const Size(48, 40),
                  padding: const EdgeInsets.symmetric(horizontal: Gap.xs),
                  textStyle: context.text.labelMedium?.copyWith(
                    fontWeight: FontWeight.w600,
                  ),
                ),
                child: SelectionContainer.disabled(
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Text(tr('进入站点')),
                      const SizedBox(width: 1),
                      const Icon(Icons.chevron_right_rounded, size: 16),
                    ],
                  ),
                ),
              ),
            ],
          ),
        ),
      ],
    );
  }
}

class _SourceChip extends StatelessWidget {
  const _SourceChip({
    required this.source,
    required this.selected,
    required this.onTap,
  });

  final InstalledSource source;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = context.colors;
    final background = selected
        ? colors.secondaryContainer
        : colors.surfaceContainerHigh;
    final foreground = selected
        ? colors.onSecondaryContainer
        : colors.onSurfaceVariant;
    return Semantics(
      button: true,
      selected: selected,
      label: source.name,
      excludeSemantics: true,
      child: SizedBox(
        height: 48,
        child: Material(
          color: Colors.transparent,
          child: InkWell(
            onTap: onTap,
            customBorder: const RoundedSuperellipseBorder(
              borderRadius: Radii.medium,
            ),
            child: Center(
              child: Container(
                height: 40,
                padding: const EdgeInsetsDirectional.fromSTEB(4, 4, 12, 4),
                decoration: ShapeDecoration(
                  color: background,
                  shape: const RoundedSuperellipseBorder(
                    borderRadius: Radii.medium,
                  ),
                ),
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    SourceAvatar(source.key, size: 26),
                    const SizedBox(width: 6),
                    Text(
                      source.name,
                      style: context.text.labelMedium?.copyWith(
                        color: foreground,
                        fontWeight: selected
                            ? FontWeight.w600
                            : FontWeight.w500,
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// 单个来源的默认栏目内容页；只持有一个 PagedController，切源/dispose 时取消请求。
class CategorySourceFeed extends StatefulWidget {
  const CategorySourceFeed({
    super.key,
    required this.sourceKey,
    required this.feed,
    required this.category,
    this.showBlocked = false,
    this.sourceManager,
    this.onFirstContent,
  });

  final String sourceKey;
  final FeedDef feed;
  final SourceCategory category;
  final bool showBlocked;
  final SourceManager? sourceManager;
  final VoidCallback? onFirstContent;

  @override
  State<CategorySourceFeed> createState() => _CategorySourceFeedState();
}

class _CategorySourceFeedState extends State<CategorySourceFeed> {
  SourceManager get _sources => widget.sourceManager ?? SourceManager.instance;

  late final PagedController _controller;
  late Map<String, Object?> _options;
  late String _configuration;
  CancelToken? _requestCancel;
  StreamSubscription<String>? _authentication;
  bool _forceRefresh = false;

  @override
  void initState() {
    super.initState();
    final sources = _sources;
    sources.retainRuntime(widget.sourceKey);
    _options = widget.feed.defaultOptions();
    _configuration = jsonEncode(sources.settingsOf(widget.sourceKey));
    _controller = PagedController(
      _load,
      source: widget.sourceKey,
      initiallyLoading: true,
    );
    _controller.showBlocked = widget.showBlocked;
    sources.addListener(_configurationChanged);
    _authentication = sources.authenticationChanges.listen((key) {
      if (key == widget.sourceKey && mounted) unawaited(_refresh());
    });
    _controller.loading = false;
    unawaited(
      _controller.loadMore().whenComplete(() {
        if (mounted) widget.onFirstContent?.call();
      }),
    );
  }

  Future<WorkPage> _load(int page, String? cursor) {
    final previous = _requestCancel;
    if (previous != null && !previous.isCancelled) {
      previous.cancel('新的分页请求已开始');
    }
    final token = _requestCancel = CancelToken();
    return _sources.feed(
      widget.sourceKey,
      widget.feed.key,
      page: page,
      cursor: cursor,
      options: _options,
      common: const {},
      refresh: _forceRefresh,
      cancelToken: token,
      onCached: page == 1 ? _controller.cachedReceiver() : null,
    );
  }

  void _configurationChanged() {
    if (!mounted) return;
    final next = jsonEncode(_sources.settingsOf(widget.sourceKey));
    if (next == _configuration) return;
    _configuration = next;
    _options = widget.feed.defaultOptions();
    unawaited(_refresh());
  }

  Future<void> _refresh({bool retainItems = false}) async {
    final previous = _requestCancel;
    if (previous != null && !previous.isCancelled) {
      previous.cancel('刷新当前来源');
    }
    _forceRefresh = true;
    try {
      await _controller.refresh(retainItems: retainItems);
    } finally {
      _forceRefresh = false;
    }
  }

  @override
  void didUpdateWidget(covariant CategorySourceFeed oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.showBlocked != widget.showBlocked) {
      _controller.setVisibility(blocked: widget.showBlocked);
    }
  }

  @override
  void dispose() {
    _authentication?.cancel();
    _sources.removeListener(_configurationChanged);
    _requestCancel?.cancel('离开分类来源');
    _controller.dispose();
    _sources.releaseRuntime(widget.sourceKey);
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final manifest = _sources.manifest(widget.sourceKey);
    if (manifest == null) return const SizedBox.shrink();
    return PostVideoContext(
      scope: PostVideoScope(
        source: widget.sourceKey,
        title: '${manifest.name} · ${widget.feed.label}',
        feed: widget.feed.key,
        options: Map.of(_options),
      ),
      child: ParkRefresh(
        onRefresh: () => _refresh(retainItems: true),
        child: ImageScrollBinder(
          child: CustomScrollView(
            key: PageStorageKey(
              'discovery-scroll:${widget.category.name}:${widget.sourceKey}:${widget.feed.key}',
            ),
            physics: const AlwaysScrollableScrollPhysics(),
            slivers: [
              if (widget.category == SourceCategory.tavern)
                const SliverToBoxAdapter(child: TavernDomainNotice()),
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
              PagedSliverGrid(
                controller: _controller,
                kind: manifest.kind,
                listMode: false,
                padding: const EdgeInsets.fromLTRB(
                  Gap.page,
                  Gap.s,
                  Gap.page,
                  Gap.xl,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

Future<DiscoverySourceChoice?> showDiscoverySourceSheet(
  BuildContext context, {
  required SourceCategory category,
  String? selectedKey,
  SourceManager? sourceManager,
}) {
  final sm = sourceManager ?? SourceManager.instance;
  final content = discoveryCategoryContentSources(category, manager: sm);
  final catalog = discoveryCategoryCatalogSources(category, manager: sm);
  final tools = discoveryCategoryToolSources(category, manager: sm);
  return showAdaptiveSheet<DiscoverySourceChoice>(
    context: context,
    isScrollControlled: true,
    builder: (context) => _DiscoverySourceSheet(
      category: category,
      content: content,
      catalog: catalog,
      tools: tools,
      selectedKey: selectedKey,
    ),
  );
}

class _DiscoverySourceSheet extends StatelessWidget {
  const _DiscoverySourceSheet({
    required this.category,
    required this.content,
    required this.catalog,
    required this.tools,
    required this.selectedKey,
  });

  final SourceCategory category;
  final List<InstalledSource> content;
  final List<InstalledSource> catalog;
  final List<InstalledSource> tools;
  final String? selectedKey;

  @override
  Widget build(BuildContext context) {
    final colors = context.colors;
    final summary = discoveryCategorySummary(
      content: content.length,
      catalog: catalog.length,
      tools: tools.length,
    );
    return SafeArea(
      top: false,
      child: ConstrainedBox(
        constraints: BoxConstraints(
          maxHeight: MediaQuery.sizeOf(context).height * .78,
        ),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(
                Gap.page,
                Gap.xs,
                Gap.s,
                Gap.xs,
              ),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          tr('全部来源'),
                          style: ParkText.serif(
                            context.text.titleLarge?.copyWith(
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          '${category.label} · $summary',
                          style: context.text.bodySmall?.copyWith(
                            color: colors.onSurfaceVariant,
                          ),
                        ),
                      ],
                    ),
                  ),
                  IconButton(
                    tooltip: tr('关闭'),
                    onPressed: () => Navigator.of(context).pop(),
                    icon: const Icon(Icons.close_rounded),
                  ),
                ],
              ),
            ),
            Flexible(
              child: ListView(
                shrinkWrap: true,
                padding: const EdgeInsets.only(bottom: Gap.s),
                children: [
                  if (content.isNotEmpty) ...[
                    _SheetSectionTitle(label: tr('内容来源')),
                    for (var i = 0; i < content.length; i++) ...[
                      if (i > 0)
                        const Divider(
                          height: 1,
                          indent: Gap.page + 48,
                          endIndent: Gap.page,
                        ),
                      _DiscoverySourceRow(
                        source: content[i],
                        trailingTag: content[i].key == selectedKey
                            ? tr('当前')
                            : null,
                        tagAccent: content[i].key == selectedKey,
                        onTap: () =>
                            Navigator.of(context)
                                .pop((select: true, source: content[i].key)),
                      ),
                    ],
                  ],
                  if (catalog.isNotEmpty) ...[
                    _SheetSectionTitle(label: tr('资料与排行')),
                    for (var i = 0; i < catalog.length; i++) ...[
                      if (i > 0)
                        const Divider(
                          height: 1,
                          indent: Gap.page + 48,
                          endIndent: Gap.page,
                        ),
                      _DiscoverySourceRow(
                        source: catalog[i],
                        trailingTag: tr('资料'),
                        onTap: () =>
                            Navigator.of(context)
                                .pop((select: false, source: catalog[i].key)),
                      ),
                    ],
                  ],
                  if (tools.isNotEmpty) ...[
                    _SheetSectionTitle(label: tr('工具')),
                    for (var i = 0; i < tools.length; i++) ...[
                      if (i > 0)
                        const Divider(
                          height: 1,
                          indent: Gap.page + 48,
                          endIndent: Gap.page,
                        ),
                      _DiscoverySourceRow(
                        source: tools[i],
                        trailingTag: tr('工具'),
                        onTap: () =>
                            Navigator.of(context)
                                .pop((select: false, source: tools[i].key)),
                      ),
                    ],
                  ],
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _SheetSectionTitle extends StatelessWidget {
  const _SheetSectionTitle({required this.label});
  final String label;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.fromLTRB(Gap.page, Gap.m, Gap.page, Gap.xs),
    child: Text(
      label,
      style: context.text.labelSmall?.copyWith(
        color: context.colors.onSurfaceVariant,
        fontWeight: FontWeight.w600,
      ),
    ),
  );
}

class _DiscoverySourceRow extends StatelessWidget {
  const _DiscoverySourceRow({
    required this.source,
    required this.onTap,
    this.trailingTag,
    this.tagAccent = false,
  });

  final InstalledSource source;
  final VoidCallback onTap;
  final String? trailingTag;
  final bool tagAccent;

  @override
  Widget build(BuildContext context) {
    final colors = context.colors;
    final manifest = source.manifest;
    final description = manifest?.description ?? '';
    return Material(
      color: Colors.transparent,
      child: InkWell(
        onTap: onTap,
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: 56),
          child: Padding(
            padding: const EdgeInsets.symmetric(
              horizontal: Gap.page,
              vertical: Gap.s,
            ),
            child: Row(
              children: [
                SourceAvatar(source.key, size: 36),
                const SizedBox(width: Gap.m),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Text(
                        source.name,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: context.text.bodyMedium?.copyWith(
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                      if (description.isNotEmpty) ...[
                        const SizedBox(height: 2),
                        Text(
                          description,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: context.text.labelSmall?.copyWith(
                            color: colors.onSurfaceVariant,
                            fontWeight: FontWeight.w400,
                          ),
                        ),
                      ],
                    ],
                  ),
                ),
                if (trailingTag != null) ...[
                  const SizedBox(width: Gap.s),
                  Container(
                    padding: const EdgeInsets.symmetric(
                      horizontal: Gap.s - 2,
                      vertical: 3,
                    ),
                    decoration: BoxDecoration(
                      color: tagAccent
                          ? colors.secondaryContainer
                          : colors.surfaceContainerHigh,
                      borderRadius: Radii.tiny,
                    ),
                    child: Text(
                      trailingTag!,
                      style: context.text.labelSmall?.copyWith(
                        color: tagAccent
                            ? colors.onSecondaryContainer
                            : colors.onSurfaceVariant,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                  ),
                ],
                const SizedBox(width: Gap.xs),
                Icon(
                  Icons.chevron_right_rounded,
                  size: 20,
                  color: colors.onSurfaceVariant,
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
