import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../../core/content_scope.dart';
import '../../core/localization.dart';
import '../../core/models.dart';
import '../../core/settings.dart';
import '../../core/titles.dart';
import '../../engine/source_manager.dart';
import '../../library/downloads.dart';
import '../../library/library.dart';
import '../../library/updater.dart';
import '../migration/migration_page.dart';
import '../nav.dart';
import '../theme.dart';
import '../video/author_playlist_page.dart';
import '../widgets/common.dart';
import '../widgets/content_scope_selector.dart';
import '../widgets/content_translation.dart';
import '../widgets/cover_tile.dart';
import '../widgets/sliver_cross_axis_builder.dart';
import 'category_manage_page.dart';
import 'favorite_actions.dart';
import 'library_options_sheet.dart';
import 'shelf_components.dart';
import '../kit/kit.dart';

/// The library (Mihon style): one tab per category, filter / sort / display options, search,
/// pull-to-refresh library updates and multi-select actions.
class LibraryPage extends StatefulWidget {
  const LibraryPage({super.key});

  @override
  State<LibraryPage> createState() => _LibraryPageState();
}

class _LibraryPageState extends State<LibraryPage> {
  final _query = TextEditingController();
  bool _searching = false;
  final Set<String> _selected = {};
  ContentScope _scope = const ContentScope.all();
  int? _category;

  int? get _activeCategory =>
      _category != null &&
          _category != Library.defaultCategory &&
          Library.instance.category(_category!) == null
      ? null
      : _category;

  @override
  void initState() {
    super.initState();
    Library.instance
        .collection(LibraryCollection.favorites)
        .addListener(_pruneSelection);
  }

  void _pruneSelection() {
    if (!mounted || _selected.isEmpty) return;
    final lib = Library.instance;
    final before = _selected.length;
    _selected.removeWhere((uid) => !lib.isFavorite(uid));
    if (_selected.length != before) setState(() {});
  }

  @override
  void dispose() {
    Library.instance
        .collection(LibraryCollection.favorites)
        .removeListener(_pruneSelection);
    _query.dispose();
    super.dispose();
  }

  Future<void> _update(int? category) async {
    final updater = LibraryUpdater.instance;
    if (updater.running) {
      context.toast(tr('正在检查更新…'));
      return;
    }
    final r = await updater.run(category: category);
    if (!mounted || r == null) return;
    context.toast(
      r.newChapters > 0
          ? tr('{value0} 部作品有新章节，详见「更新」', {'value0': r.updated.length})
          : tr('没有新章节{value0}', {
              'value0': r.errors.isNotEmpty
                  ? tr('（{value0} 部检查失败）', {'value0': r.errors.length})
                  : '',
            }),
    );
  }

  void _toggle(String uid) {
    HapticFeedback.selectionClick();
    setState(
      () =>
          _selected.contains(uid) ? _selected.remove(uid) : _selected.add(uid),
    );
  }

  Future<void> _selectionAction(String action) async {
    final lib = Library.instance;
    final uids = _selected.toList();
    switch (action) {
      case 'categories':
        final first = uids.length == 1 ? lib.categoriesOf(uids.first) : <int>{};
        final picked = await pickCategories(context, selected: first);
        if (picked == null) return;
        for (final uid in uids) {
          lib.setCategories(uid, picked);
        }
      case 'read':
        for (final uid in uids) {
          final chapters =
              lib.chaptersCached(uid) ?? await lib.loadChapters(uid);
          lib.markRead(uid, chapters.map((c) => c.chapterId), true);
        }
      case 'remove':
        final ok = await showDialog<bool>(
          context: context,
          builder: (ctx) => AlertDialog(
            title: Text(tr('取消收藏 {value0} 部作品？', {'value0': uids.length})),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(ctx, false),
                child: SelectionContainer.disabled(child: Text(tr('取消'))),
              ),
              FilledButton(
                onPressed: () => Navigator.pop(ctx, true),
                child: SelectionContainer.disabled(child: Text(tr('取消收藏'))),
              ),
            ],
          ),
        );
        if (ok != true) return;
        for (final uid in uids) {
          lib.removeFavorite(uid);
        }
      case 'migrate':
        final items = [for (final uid in uids) lib.favorite(uid)?.item].nonNulls
            .toList();
        if (items.isNotEmpty) {
          await Nav.push(context, MigrationPage(items: items));
        }
    }
    if (mounted) setState(_selected.clear);
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: AppSettings.instance.watch(const {'libraryDisplay'}),
      builder: (context, _) => ParkPageScaffold(
        appBar: _selected.isNotEmpty ? _selectionBar() : _appBar(context),
        body: _LibraryTab(
          category: _activeCategory,
          query: _query.text,
          scope: _scope,
          selected: _selected,
          onToggle: _toggle,
          onScopeChanged: (scope) => setState(() => _scope = scope),
          onCategoryChanged: (category) => setState(() => _category = category),
          onRefresh: () => _update(_activeCategory),
        ),
      ),
    );
  }

  PreferredSizeWidget _selectionBar() => AppBar(
    leading: IconButton(
      tooltip: tr('取消选择'),
      icon: const Icon(Icons.close_rounded),
      onPressed: () => setState(_selected.clear),
    ),
    title: Text(tr('已选 {value0}', {'value0': _selected.length})),
    actions: [
      ToolbarActions(
        actions: [
          ToolbarAction(
            label: tr('分类'),
            icon: Icons.folder_outlined,
            showLabel: true,
            onPressed: () => _selectionAction('categories'),
          ),
          ToolbarAction(
            label: tr('标为已读'),
            icon: Icons.done_all_rounded,
            showLabel: true,
            onPressed: () => _selectionAction('read'),
          ),
          ToolbarAction(
            label: tr('迁移到其他站点'),
            icon: Icons.drive_file_move_outlined,
            onPressed: () => _selectionAction('migrate'),
          ),
          ToolbarAction(
            label: tr('取消收藏'),
            icon: Icons.bookmark_remove_outlined,
            onPressed: () => _selectionAction('remove'),
          ),
        ],
      ),
    ],
  );

  PreferredSizeWidget _appBar(BuildContext context) {
    // 窄屏/大字体下把次要动作收进更多菜单，保证“收藏 · 更新”页签有足够宽度完整显示。
    final scaledWidth =
        MediaQuery.sizeOf(context).width /
        MediaQuery.textScalerOf(context).scale(1);
    final compact = scaledWidth < 430;
    final dense = scaledWidth < 330;
    final android = Theme.of(context).platform == TargetPlatform.android;
    void openPlaylists() => Nav.push(context, const AuthorPlaylistsPage());
    return PageHeader(
      titleWidget: _searching
          ? TextField(
              controller: _query,
              autofocus: true,
              decoration: InputDecoration(
                hintText: tr('搜索书架'),
                filled: false,
                border: InputBorder.none,
                enabledBorder: InputBorder.none,
                focusedBorder: InputBorder.none,
              ),
              onChanged: (_) => setState(() {}),
            )
          : ShelfTitle(tr('收藏')),
      actions: [
        if (!compact) const TranslationControls(),
        if (!compact && android)
          IconButton(
            tooltip: tr('播放列表'),
            icon: const Icon(Icons.playlist_play),
            onPressed: openPlaylists,
          ),
        IconButton(
          tooltip: _searching ? tr('关闭搜索') : tr('搜索'),
          icon: Icon(_searching ? Icons.close_rounded : Icons.search_rounded),
          onPressed: () => setState(() {
            _searching = !_searching;
            if (!_searching) _query.clear();
          }),
        ),
        if (!dense)
          IconButton(
            tooltip: tr(
              AppSettings.instance.libraryDisplay == 'grid' ? '切换为列表' : '切换为网格',
            ),
            icon: Icon(
              AppSettings.instance.libraryDisplay == 'grid'
                  ? Icons.view_list_rounded
                  : Icons.grid_view_rounded,
            ),
            onPressed: () => AppSettings.instance.libraryDisplay =
                AppSettings.instance.libraryDisplay == 'grid' ? 'list' : 'grid',
          ),
        IconButton(
          tooltip: tr('筛选与排序'),
          icon: const Icon(Icons.filter_list_rounded),
          onPressed: () => showLibraryOptions(context),
        ),
        GlassMenuButton<String>(
          tooltip: tr('更多'),
          onSelected: (v) {
            switch (v) {
              case 'translate':
                TranslationControls.open(context);
              case 'playlist':
                openPlaylists();
              case 'display':
                AppSettings.instance.libraryDisplay =
                    AppSettings.instance.libraryDisplay == 'grid'
                    ? 'list'
                    : 'grid';
              case 'updateAll':
                _update(null);
              case 'update':
                _update(_activeCategory);
              case 'categories':
                Nav.push(context, const CategoryManagePage());
            }
          },
          itemBuilder: (_) => [
            if (compact)
              PopupMenuItem(
                value: 'translate',
                child: SelectionContainer.disabled(
                  child: Row(
                    children: [
                      const Icon(Icons.translate_rounded),
                      const SizedBox(width: Gap.m),
                      Flexible(child: Text(tr('内容翻译'))),
                    ],
                  ),
                ),
              ),
            if (compact && android)
              PopupMenuItem(
                value: 'playlist',
                child: SelectionContainer.disabled(
                  child: Row(
                    children: [
                      const Icon(Icons.playlist_play),
                      const SizedBox(width: Gap.m),
                      Flexible(child: Text(tr('播放列表'))),
                    ],
                  ),
                ),
              ),
            if (dense)
              PopupMenuItem(
                value: 'display',
                child: SelectionContainer.disabled(
                  child: Row(
                    children: [
                      Icon(
                        AppSettings.instance.libraryDisplay == 'grid'
                            ? Icons.view_list_rounded
                            : Icons.grid_view_rounded,
                      ),
                      const SizedBox(width: Gap.m),
                      Flexible(
                        child: Text(
                          tr(
                            AppSettings.instance.libraryDisplay == 'grid'
                                ? '切换为列表'
                                : '切换为网格',
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            if (_activeCategory != null)
              PopupMenuItem(
                value: 'update',
                child: SelectionContainer.disabled(
                  child: Text(tr('检查当前分类的更新')),
                ),
              ),
            PopupMenuItem(
              value: 'updateAll',
              child: SelectionContainer.disabled(child: Text(tr('检查全部更新'))),
            ),
            PopupMenuItem(
              value: 'categories',
              child: SelectionContainer.disabled(child: Text(tr('管理分类'))),
            ),
          ],
        ),
      ],
    );
  }
}

class _LibraryTab extends StatefulWidget {
  const _LibraryTab({
    required this.category,
    required this.query,
    required this.scope,
    required this.selected,
    required this.onToggle,
    required this.onScopeChanged,
    required this.onCategoryChanged,
    required this.onRefresh,
  });
  final int? category;
  final String query;
  final ContentScope scope;
  final Set<String> selected;
  final ValueChanged<String> onToggle;
  final ValueChanged<ContentScope> onScopeChanged;
  final ValueChanged<int?> onCategoryChanged;
  final Future<void> Function() onRefresh;

  @override
  State<_LibraryTab> createState() => _LibraryTabState();
}

class _LibraryTabState extends State<_LibraryTab> with PageActivityAware {
  List<FavoriteEntry>? _cachedEntries;
  Object? _cacheKey;
  Object? _scopeItemsKey;
  List<WorkItem> _scopeItems = const [];
  int _revision = 0;
  late final Listenable _listenable;
  bool _listening = false;
  final _gridExtentCache = CardTextExtentCache();

  @override
  void initState() {
    super.initState();
    _listenable = Listenable.merge([
      AppSettings.instance.domain(SettingsDomain.library),
      AppSettings.instance.watch(const {'gridColumns'}),
      DownloadManager.instance.structure,
      SourceManager.instance,
      Library.instance.collection(LibraryCollection.favorites),
      Library.instance.collection(LibraryCollection.categories),
    ]);
    _listen();
  }

  void _listen() {
    if (_listening) return;
    _listenable.addListener(_changed);
    _listening = true;
  }

  void _unlisten() {
    if (!_listening) return;
    _listenable.removeListener(_changed);
    _listening = false;
  }

  @override
  void onPageActivityChanged(bool active) {
    if (active) {
      _listen();
      if (mounted) setState(() => _revision++);
    } else {
      _unlisten();
    }
  }

  void _changed() {
    if (!mounted) return;
    setState(() => _revision++);
  }

  @override
  void dispose() {
    _unlisten();
    super.dispose();
  }

  List<FavoriteEntry> _entries() {
    final key = (_revision, widget.category, widget.query, widget.scope);
    if (_cachedEntries != null && _cacheKey == key) return _cachedEntries!;
    final lib = Library.instance;
    final s = AppSettings.instance;
    final dm = DownloadManager.instance;
    final category = widget.category;
    final query = widget.query;
    final scope = widget.scope;
    final q = normalizeTitle(query);
    final sources = s.libraryFilterSources;
    bool downloaded(String uid) {
      final t = dm.task(uid);
      return t != null && (t.status == DownloadStatus.done || t.done > 0);
    }

    final list = lib.favorites(category: category).where((f) {
      final uid = f.item.uid;
      if (!scope.contains(f.item.source, lib.domainOf(f.item))) return false;
      if (query.trim().isNotEmpty &&
          !normalizeTitle(f.item.title).contains(q)) {
        return false;
      }
      if (sources.isNotEmpty && !sources.contains(f.item.source)) return false;
      if (s.libraryFilterKind != 'all' &&
          kindOf(f.item).name != s.libraryFilterKind) {
        return false;
      }
      if (s.libraryFilterDownloaded && !downloaded(uid)) return false;
      if (s.libraryFilterUnread && lib.statsOf(uid).unread == 0) return false;
      return true;
    }).toList();
    int byKey(FavoriteEntry a, FavoriteEntry b) {
      switch (s.librarySort) {
        case 'title':
          return a.item.title.toLowerCase().compareTo(
            b.item.title.toLowerCase(),
          );
        case 'read':
          final x = lib.historyOf(a.item.uid)?.time.millisecondsSinceEpoch ?? 0;
          final y = lib.historyOf(b.item.uid)?.time.millisecondsSinceEpoch ?? 0;
          return x.compareTo(y);
        case 'updated':
          final x =
              lib.statsOf(a.item.uid).latestFetch?.millisecondsSinceEpoch ?? 0;
          final y =
              lib.statsOf(b.item.uid).latestFetch?.millisecondsSinceEpoch ?? 0;
          return x.compareTo(y);
        default:
          return a.added.compareTo(b.added);
      }
    }

    list.sort((a, b) => s.librarySortAsc ? byKey(a, b) : byKey(b, a));
    _cacheKey = key;
    _cachedEntries = list;
    return list;
  }

  List<WorkItem> _scopeItemsFor(int? category) {
    final key = (_revision, category);
    if (_scopeItemsKey == key) return _scopeItems;
    _scopeItemsKey = key;
    _scopeItems = [
      for (final f in Library.instance.favorites(category: category)) f.item,
    ];
    return _scopeItems;
  }

  @override
  Widget build(BuildContext context) {
    final entries = _entries();
    final s = AppSettings.instance;
    final category = widget.category;
    final scope = widget.scope;
    // Keep the sibling list of scope items stable until the favorites change so
    // selector rebuilds do not invalidate the grid text extent cache.
    final scopeItems = _scopeItemsFor(category);
    final Widget content;
    if (entries.isEmpty) {
      final filtered = Library.instance
          .favorites(category: category)
          .isNotEmpty;
      content = SliverFillRemaining(
        hasScrollBody: false,
        child: EmptyState(
          icon: Icons.bookmark_border_rounded,
          title: filtered ? tr('没有符合条件的作品') : tr('还没有收藏'),
          message: filtered ? tr('调整搜索或筛选条件试试') : tr('在作品详情页点“收藏”，作品就会出现在这里'),
        ),
      );
    } else if (s.libraryDisplay == 'list' ||
        entries.any(
          (f) =>
              f.item.isNovel ||
              SourceManager.instance.manifest(f.item.source)?.isNovel == true,
        )) {
      content = SliverList.builder(
        itemCount: entries.length,
        itemBuilder: (context, i) => _listTile(context, entries[i]),
      );
    } else {
      content = _grid(context, entries);
    }
    return ParkRefresh(
      onRefresh: widget.onRefresh,
      child: CustomScrollView(
        physics: const AlwaysScrollableScrollPhysics(),
        slivers: [
          SliverToBoxAdapter(
            child: SizedBox(height: PageHeader.bodyTopInset(context)),
          ),
          SliverToBoxAdapter(
            child: ContentScopeSelector(
              scope: scope,
              onChanged: widget.onScopeChanged,
              categoryId: category,
              onCategoryChanged: widget.onCategoryChanged,
              items: scopeItems,
            ),
          ),
          const SliverToBoxAdapter(child: SizedBox(height: Gap.s)),
          content,
          const SliverToBoxAdapter(child: DockAwareBottomSpacer()),
        ],
      ),
    );
  }

  void _tap(BuildContext context, FavoriteEntry f) => widget.selected.isNotEmpty
      ? widget.onToggle(f.item.uid)
      : Nav.openWork(context, f.item);

  List<CoverBadge> _badges(BuildContext context, FavoriteEntry f) {
    final s = AppSettings.instance;
    final lib = Library.instance;
    final stats = lib.statsOf(f.item.uid);
    final t = DownloadManager.instance.task(f.item.uid);
    return [
      if (s.badgeUnread && stats.unread > 0 && !lib.isOneShot(f.item.uid))
        (
          tag: Tag('${stats.unread}', accent: true),
          label: '${tr('未读')} ${stats.unread}',
        ),
      if (s.badgeDownloaded &&
          t != null &&
          (t.status == DownloadStatus.done || t.done > 0))
        (
          tag: const Tag('', icon: Icons.download_done_rounded, onImage: true),
          label: tr('已下载'),
        ),
    ];
  }

  Widget _grid(BuildContext context, List<FavoriteEntry> entries) {
    final selected = widget.selected;
    return SliverCrossAxisBuilder(
      builder: (context, c) {
        final cols = gridColumnsFor(context, c.crossAxisExtent);
        final width =
            (c.crossAxisExtent - Gap.page * 2 - (cols - 1) * Gap.m) / cols;
        final showSource = AppSettings.instance.badgeSource;
        final extraText = _gridExtentCache.resolve(
          context,
          contentKey: entries,
          items: entries.map((f) => f.item),
          width: width,
          showSource: showSource,
        );
        return SliverPadding(
          padding: const EdgeInsets.symmetric(horizontal: Gap.page),
          sliver: SliverGrid(
            gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
              crossAxisCount: cols,
              crossAxisSpacing: Gap.m,
              mainAxisSpacing: Gap.l,
              mainAxisExtent: width / 0.7 + extraText,
            ),
            delegate: SliverChildBuilderDelegate((context, i) {
              final f = entries[i];
              return CoverTile(
                item: f.item,
                aspect: 0.7,
                decodeSize: Size(width, width / 0.7),
                showSource: showSource,
                selected: selected.contains(f.item.uid),
                badges: _badges(context, f),
                onTap: selected.isNotEmpty
                    ? () => widget.onToggle(f.item.uid)
                    : null,
                onLongPress: () => widget.onToggle(f.item.uid),
              );
            }, childCount: entries.length),
          ),
        );
      },
    );
  }

  Widget _listTile(BuildContext context, FavoriteEntry f) {
    final c = context.colors;
    final selected = widget.selected;
    final sel = selected.contains(f.item.uid);
    final h = Library.instance.historyOf(f.item.uid);
    return Material(
      color: sel ? c.secondaryContainer : Colors.transparent,
      child: ActionInkWell(
        onTap: () => _tap(context, f),
        onLongPress: () => widget.onToggle(f.item.uid),
        child: SelectionContainer.disabled(
          child: Padding(
            padding: const EdgeInsets.symmetric(
              horizontal: Gap.page,
              vertical: Gap.s,
            ),
            child: Row(
              children: [
                if (!f.item.isNovel &&
                    SourceManager.instance.manifest(f.item.source)?.isNovel !=
                        true) ...[
                  SizedBox(
                    width: 46,
                    height: 62,
                    child: CoverImage(
                      source: f.item.source,
                      url: f.item.cover,
                      sourceBlurred: f.item.json['coverBlurred'] == true,
                      decodeSize: const Size(46, 62),
                    ),
                  ),
                  const SizedBox(width: Gap.m),
                ],
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      TranslatedText(
                        f.item.title,
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: context.text.bodyMedium?.copyWith(
                          fontWeight: FontWeight.w500,
                        ),
                      ),
                      WorkMetadataSummary(item: f.item),
                      const SizedBox(height: Gap.xs),
                      Row(
                        children: [
                          if (AppSettings.instance.badgeSource) ...[
                            SourceAvatar(f.item.source, size: 16),
                            const SizedBox(width: 6),
                          ],
                          Expanded(
                            child: Text(
                              h == null
                                  ? tr('未读')
                                  : tr('上次阅读 {value0}', {
                                      'value0': timeAgo(h.time),
                                    }),
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: context.text.labelMedium?.copyWith(
                                color: c.onSurfaceVariant,
                              ),
                            ),
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
                for (final b in _badges(context, f))
                  Semantics(
                    label: b.label,
                    child: ExcludeSemantics(child: b.tag),
                  ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
