import 'dart:math' as math;

import 'package:flutter/material.dart';

import '../../core/content_scope.dart';
import '../../core/localization.dart';
import '../../core/models.dart';
import '../../core/settings.dart';
import '../../engine/source_manager.dart';
import '../discovery_navigation.dart';
import '../history/history_page.dart';
import '../history/recent_history.dart';
import '../kit/kit.dart';
import '../metadata/metadata_sites_page.dart';
import '../nav.dart';
import '../rankings/rankings_page.dart';
import '../search/reverse_search_page.dart';
import '../settings/source_manage_page.dart';
import '../subscriptions/subscriptions_page.dart';
import '../theme.dart';
import '../widgets/content_translation.dart';
import '../widgets/sliver_cross_axis_builder.dart';
import 'category_browse.dart';
import 'discovery_catalog.dart';
import 'home_scroll.dart';
import 'sites_page.dart';

/// 发现：本地分类导航（零内容请求）；分类页一次只加载一个来源的内容。
class HomePage extends StatefulWidget {
  const HomePage({super.key, this.destination, this.onOpenHistory});
  final ValueNotifier<DiscoveryDestination>? destination;
  final ValueChanged<ContentScope>? onOpenHistory;
  @override
  State<HomePage> createState() => _HomePageState();
}

class _HomePageState extends State<HomePage> with PageActivityAware {
  static const double _toolbarHeight = 56;

  bool _showBlocked = false;
  bool _listening = false;
  final _localDestination = ValueNotifier(const DiscoveryDestination.all());
  final _categorySources = <SourceCategory, String>{};
  late final Listenable _settings = AppSettings.instance.watch(const {
    'domainOrder',
    'homeCategories',
    'dataSavingMode',
  });
  late final Listenable _changes = Listenable.merge([
    SourceManager.instance,
    _settings,
  ]);

  ValueNotifier<DiscoveryDestination> get _destination =>
      widget.destination ?? _localDestination;

  @override
  void initState() {
    super.initState();
    _destination.addListener(_changed);
    _listen();
  }

  void _listen() {
    if (_listening) return;
    _changes.addListener(_changed);
    _listening = true;
  }

  void _unlisten() {
    if (!_listening) return;
    _changes.removeListener(_changed);
    _listening = false;
  }

  @override
  void onPageActivityChanged(bool active) {
    if (active) {
      _listen();
      if (mounted) setState(() {});
    } else {
      _unlisten();
    }
  }

  @override
  void didUpdateWidget(HomePage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.destination != widget.destination) {
      (oldWidget.destination ?? _localDestination).removeListener(_changed);
      _destination.addListener(_changed);
    }
  }

  void _changed() {
    if (mounted) setState(() {});
  }

  void _select(DiscoveryDestination destination) {
    _destination.value = destination;
  }

  void _history(ContentScope scope) {
    if (widget.onOpenHistory != null) {
      widget.onOpenHistory!(scope);
    } else {
      Nav.push(context, HistoryPage(scope: scope));
    }
  }

  @override
  void dispose() {
    _unlisten();
    _destination.removeListener(_changed);
    _localDestination.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final selected = _destination.value;
    return Scaffold(
      // 透明：让发现页封面能画进悬浮底栏采样区，不再被 Scaffold 实心 surface 盖死。
      backgroundColor: Colors.transparent,
      extendBodyBehindAppBar: true,
      appBar: _header(context, selected),
      body: ParkReveal(identity: selected.key, child: _body(context, selected)),
    );
  }

  Widget _body(BuildContext context, DiscoveryDestination selected) {
    final category = selected.category;
    if (category != null) {
      return Column(
        children: [
          SizedBox(
            height: PageHeader.bodyTopInset(
              context,
              toolbarHeight: _categoryHeaderHeight(context),
            ),
          ),
          Expanded(
            child: CategoryBrowseBody(
              key: ValueKey('discovery-category-${category.name}'),
              category: category,
              initialSourceKey: _categorySources[category],
              showBlocked: _showBlocked,
              onSourceChanged: (key) => _categorySources[category] = key,
            ),
          ),
        ],
      );
    }
    if (selected.subscription) {
      return Column(
        children: [
          SizedBox(
            height: PageHeader.bodyTopInset(
              context,
              toolbarHeight: _toolbarHeight,
            ),
          ),
          const Expanded(child: SubscriptionsPage(embedded: true)),
        ],
      );
    }
    return _discoveryLanding(context);
  }

  PreferredSizeWidget _header(
    BuildContext context,
    DiscoveryDestination selected,
  ) {
    final category = selected.category;
    if (category != null) return _categoryHeader(context, category);
    if (selected.subscription) {
      return PageHeader(
        toolbarHeight: _toolbarHeight,
        leading: IconButton(
          tooltip: tr('返回'),
          onPressed: () => _select(const DiscoveryDestination.all()),
          icon: const Icon(Icons.arrow_back_rounded),
        ),
        title: tr('订阅'),
      );
    }
    return PageHeader(
      toolbarHeight: _toolbarHeight,
      title: tr('发现'),
      actions: _discoveryTools(context),
    );
  }

  double _categoryHeaderHeight(BuildContext context) {
    final extra = math.max(
      0.0,
      MediaQuery.textScalerOf(context).scale(11) - 11,
    );
    return _toolbarHeight + extra;
  }

  PreferredSizeWidget _categoryHeader(
    BuildContext context,
    SourceCategory category,
  ) {
    final sm = SourceManager.instance;
    final content = discoveryCategoryContentSources(category, manager: sm);
    final catalog = discoveryCategoryCatalogSources(category, manager: sm);
    final tools = discoveryCategoryToolSources(category, manager: sm);
    final summary = sm.loaded
        ? discoveryCategorySummary(
            content: content.length,
            catalog: catalog.length,
            tools: tools.length,
          )
        : '';
    final colors = context.colors;
    return PageHeader(
      toolbarHeight: _categoryHeaderHeight(context),
      leading: IconButton(
        tooltip: tr('返回'),
        onPressed: () => _select(const DiscoveryDestination.all()),
        icon: const Icon(Icons.arrow_back_rounded),
      ),
      titleWidget: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisSize: MainAxisSize.min,
        children: [
          Text(
            category.label,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: ParkText.serif(
              context.text.titleLarge?.copyWith(fontWeight: FontWeight.w600),
            ),
          ),
          const SizedBox(height: 1),
          Text(
            summary,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: context.text.labelSmall?.copyWith(
              color: colors.onSurfaceVariant,
              fontWeight: FontWeight.w400,
            ),
          ),
        ],
      ),
      actions: [
        IconButton(
          tooltip: tr('搜索'),
          onPressed: () => Nav.openAggregateSearch(
            context,
            scope: ContentScope.domain(category),
          ),
          icon: const Icon(Icons.search_rounded),
        ),
        GlassMenuButton<int>(
          tooltip: tr('更多'),
          icon: const Icon(Icons.more_horiz_rounded),
          padding: EdgeInsets.zero,
          style: IconButton.styleFrom(
            fixedSize: const Size(48, 48),
            padding: EdgeInsets.zero,
          ),
          popUpAnimationStyle: Motion.menu(context),
          onSelected: (value) {
            if (value == 0) {
              Nav.push(context, MetadataSitesPage(category: category));
            } else if (value == 1) {
              Nav.push(context, const SourceManagePage());
            }
          },
          itemBuilder: (context) => [
            if (catalog.any(
              (source) =>
                  source.manifest!.metadataOnly || source.manifest!.rankingOnly,
            ))
              PopupMenuItem(
                value: 0,
                child: Row(
                  children: [
                    const Icon(Icons.manage_search_rounded),
                    const SizedBox(width: Gap.m),
                    Flexible(child: Text(tr('搜索作品资料'))),
                  ],
                ),
              ),
            PopupMenuItem(
              value: 1,
              child: Row(
                children: [
                  const Icon(Icons.tune_rounded),
                  const SizedBox(width: Gap.m),
                  Flexible(child: Text(tr('站点管理'))),
                ],
              ),
            ),
          ],
        ),
      ],
    );
  }

  List<Widget> _discoveryTools(BuildContext context) {
    Widget tool(IconData icon, String tooltip, VoidCallback onPressed) =>
        IconButton(tooltip: tooltip, onPressed: onPressed, icon: Icon(icon));
    return [
      tool(
        Icons.leaderboard_outlined,
        tr('排行'),
        () => Nav.push(context, const RankingsPage()),
      ),
      tool(
        Icons.image_search_outlined,
        tr('搜图'),
        () => Nav.push(context, const ReverseSearchPage()),
      ),
      GlassMenuButton<int>(
        tooltip: tr('更多'),
        icon: const Icon(Icons.more_horiz_rounded),
        padding: EdgeInsets.zero,
        style: IconButton.styleFrom(
          fixedSize: const Size(48, 48),
          padding: EdgeInsets.zero,
        ),
        popUpAnimationStyle: Motion.menu(context),
        onSelected: (value) {
          if (value == 0) {
            TranslationControls.open(context);
          } else {
            final next = !_showBlocked;
            setState(() => _showBlocked = next);
            context.toast(tr(next ? '已显示屏蔽内容' : '已隐藏屏蔽内容'));
          }
        },
        itemBuilder: (context) => [
          PopupMenuItem(
            value: 0,
            child: Row(
              children: [
                const Icon(Icons.translate_rounded),
                const SizedBox(width: Gap.m),
                Flexible(child: Text(tr('内容翻译'))),
              ],
            ),
          ),
          PopupMenuItem(
            value: 1,
            child: Row(
              children: [
                Icon(
                  _showBlocked
                      ? Icons.visibility_off_outlined
                      : Icons.visibility_outlined,
                ),
                const SizedBox(width: Gap.m),
                Flexible(child: Text(tr(_showBlocked ? '隐藏已屏蔽内容' : '显示已屏蔽内容'))),
              ],
            ),
          ),
        ],
      ),
    ];
  }

  Widget _discoveryLanding(BuildContext context) {
    final sm = SourceManager.instance;
    final settings = AppSettings.instance;
    final dataSaver = settings.dataSaver;
    final categories = orderDiscoveryCategories(
      settings.domainOrder,
      settings.homeCategories,
    );
    final counts = <SourceCategory, int>{};
    if (sm.loaded) {
      for (final source in sm.enabled) {
        final category = source.manifest!.category;
        counts[category] = (counts[category] ?? 0) + 1;
      }
    }
    final total = sm.loaded ? sm.enabled.length : null;
    final global = sm.loaded ? discoveryGlobalSourceCounts(manager: sm) : null;
    return CustomScrollView(
      key: const PageStorageKey('discovery-landing'),
      physics: const AlwaysScrollableScrollPhysics(),
      slivers: [
        SliverToBoxAdapter(
          child: SizedBox(
            height: PageHeader.bodyTopInset(
              context,
              toolbarHeight: _toolbarHeight,
            ),
          ),
        ),
        SliverToBoxAdapter(
          child: Padding(
            padding: const EdgeInsets.fromLTRB(Gap.page, Gap.xs, Gap.page, 0),
            child: ParkSearchField(
              hint: tr('搜索作品、标签，或粘贴链接 / 车号'),
              onTap: () => Nav.openAggregateSearch(
                context,
                scope: const ContentScope.all(),
              ),
              outlined: true,
            ),
          ),
        ),
        if (dataSaver)
          SliverToBoxAdapter(child: _dataSaverNote(context))
        else
          HomeHistorySliver(
            child: RecentHistory(
              showBlocked: _showBlocked,
              scope: const ContentScope.all(),
              limit: 20,
              onOpenHistory: () => _history(const ContentScope.all()),
            ),
          ),
        SliverToBoxAdapter(
          child: _categoriesHeader(
            context,
            categoryCount: categories.length,
            sourceCount: total,
          ),
        ),
        _categoryGrid(context, categories, counts, loaded: sm.loaded),
        SliverToBoxAdapter(child: _allSitesCard(context, global)),
        const SliverToBoxAdapter(child: DockAwareBottomSpacer()),
      ],
    );
  }

  Widget _dataSaverNote(BuildContext context) => Padding(
    padding: const EdgeInsets.fromLTRB(Gap.page, Gap.m, Gap.page, 0),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          tr('省流量模式'),
          style: context.text.labelLarge?.copyWith(fontWeight: FontWeight.w400),
        ),
        const SizedBox(height: 2),
        Text(
          tr(
            AppSettings.instance.searchOnlySources
                ? '主页和域页仅显示站点入口；站点页不自动加载作品，只响应搜索'
                : '主页和域页仅显示站点入口，进入站点后再加载作品',
          ),
          style: context.text.bodySmall?.copyWith(
            color: context.colors.onSurfaceVariant,
          ),
        ),
      ],
    ),
  );

  Widget _categoriesHeader(
    BuildContext context, {
    required int categoryCount,
    required int? sourceCount,
  }) {
    final colors = context.colors;
    final summary = sourceCount == null
        ? tr('{value0} 个分类', {'value0': categoryCount})
        : tr('{value0} 个分类 · {value1} 个源', {
            'value0': categoryCount,
            'value1': sourceCount,
          });
    return Padding(
      padding: const EdgeInsets.fromLTRB(Gap.page, Gap.xl, Gap.page, Gap.s),
      child: Row(
        children: [
          Text(
            tr('分类'),
            style: ParkText.serif(
              context.text.titleLarge?.copyWith(fontWeight: FontWeight.w600),
            ),
          ),
          const SizedBox(width: Gap.s),
          Expanded(
            child: Text(
              summary,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: context.text.labelSmall?.copyWith(
                color: colors.onSurfaceVariant,
                fontWeight: FontWeight.w400,
              ),
            ),
          ),
          TextButton.icon(
            onPressed: () =>
                _select(const DiscoveryDestination.subscriptions()),
            style: TextButton.styleFrom(
              foregroundColor: colors.primary,
              minimumSize: const Size(48, 40),
              padding: const EdgeInsets.symmetric(horizontal: Gap.s),
              textStyle: context.text.labelMedium?.copyWith(
                fontWeight: FontWeight.w600,
              ),
              tapTargetSize: MaterialTapTargetSize.padded,
            ),
            icon: const Icon(Icons.notifications_outlined, size: 18),
            label: SelectionContainer.disabled(child: Text(tr('订阅'))),
          ),
        ],
      ),
    );
  }

  Widget _categoryGrid(
    BuildContext context,
    List<SourceCategory> categories,
    Map<SourceCategory, int> counts, {
    required bool loaded,
  }) {
    return SliverCrossAxisBuilder(
      builder: (context, constraints) {
        final width = constraints.crossAxisExtent;
        final columns = width >= 900
            ? 8
            : width >= 600
            ? 6
            : 4;
        final scaler = MediaQuery.textScalerOf(context);
        final extent =
            74 +
            math.max(0, scaler.scale(12) - 12) * 2.2 +
            math.max(0, scaler.scale(10) - 10) * 1.8;
        return SliverPadding(
          padding: const EdgeInsets.symmetric(horizontal: Gap.page),
          sliver: SliverGrid(
            gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
              crossAxisCount: columns,
              mainAxisSpacing: Gap.s,
              crossAxisSpacing: Gap.s,
              mainAxisExtent: extent,
            ),
            delegate: SliverChildBuilderDelegate((context, index) {
              final category = categories[index];
              return _CategoryTile(
                category: category,
                count: loaded ? counts[category] ?? 0 : null,
                onTap: () => _select(DiscoveryDestination.domain(category)),
              );
            }, childCount: categories.length),
          ),
        );
      },
    );
  }

  Widget _allSitesCard(
    BuildContext context,
    ({int content, int catalog})? counts,
  ) {
    final colors = context.colors;
    final subtitle = counts == null
        ? null
        : tr('{value0} 个内容源 · {value1} 个资料站', {
            'value0': counts.content,
            'value1': counts.catalog,
          });
    return Padding(
      padding: const EdgeInsets.fromLTRB(Gap.page, Gap.m, Gap.page, 0),
      child: HolyGlassSurface(
        variant: HolyGlassVariant.card,
        shape: const RoundedSuperellipseBorder(borderRadius: Radii.cardRadius),
        fillColor: Theme.of(context).cardColor,
        clip: true,
        child: Material(
          type: MaterialType.transparency,
          child: InkWell(
            onTap: () => Nav.push(context, const SitesPage()),
            child: ConstrainedBox(
              constraints: const BoxConstraints(minHeight: 60),
              child: Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: Gap.m,
                  vertical: Gap.s,
                ),
                child: Row(
                  children: [
                    Container(
                      width: 36,
                      height: 36,
                      decoration: ShapeDecoration(
                        color: colors.surfaceContainerLow,
                        shape: const RoundedSuperellipseBorder(
                          borderRadius: Radii.small,
                        ),
                      ),
                      child: Icon(
                        Icons.grid_view_rounded,
                        size: 20,
                        color: colors.onSurfaceVariant,
                      ),
                    ),
                    const SizedBox(width: Gap.m),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          Text(
                            tr('全部站点'),
                            style: context.text.labelLarge?.copyWith(
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                          if (subtitle != null) ...[
                            const SizedBox(height: 2),
                            Text(
                              subtitle,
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
                    const SizedBox(width: Gap.s),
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
        ),
      ),
    );
  }
}

class _CategoryTile extends StatelessWidget {
  const _CategoryTile({
    required this.category,
    required this.count,
    required this.onTap,
  });

  final SourceCategory category;
  final int? count;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = context.colors;
    final countText = count == null
        ? ' '
        : tr('{value0} 个源', {'value0': count});
    return Semantics(
      button: true,
      label: count == null ? category.label : '${category.label}，$countText',
      excludeSemantics: true,
      child: HolyGlassSurface(
        variant: HolyGlassVariant.card,
        shape: const RoundedSuperellipseBorder(borderRadius: Radii.cardRadius),
        fillColor: Theme.of(context).cardColor,
        clip: true,
        child: Material(
          type: MaterialType.transparency,
          child: InkWell(
            onTap: onTap,
            child: Padding(
              padding: const EdgeInsets.symmetric(
                horizontal: Gap.xs,
                vertical: Gap.s,
              ),
              child: Column(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  Container(
                    width: 30,
                    height: 30,
                    decoration: ShapeDecoration(
                      color: colors.surfaceContainerLow,
                      shape: const RoundedSuperellipseBorder(
                        borderRadius: Radii.small,
                      ),
                    ),
                    child: Icon(
                      discoveryCategoryIcon(category),
                      size: 18,
                      color: colors.onSurfaceVariant,
                    ),
                  ),
                  const SizedBox(height: Gap.xs),
                  Text(
                    category.label,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    textAlign: TextAlign.center,
                    style: context.text.labelMedium?.copyWith(
                      fontWeight: FontWeight.w600,
                      height: 1.1,
                    ),
                  ),
                  const SizedBox(height: 2),
                  Text(
                    countText,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    textAlign: TextAlign.center,
                    style: context.text.labelSmall?.copyWith(
                      color: colors.onSurfaceVariant,
                      fontWeight: FontWeight.w400,
                      height: 1.1,
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}
