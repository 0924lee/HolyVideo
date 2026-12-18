import 'dart:async';

import 'package:flutter/material.dart';

import '../../core/localization.dart';
import '../../core/models.dart';
import '../../core/settings.dart';
import '../../engine/source_manager.dart';
import '../discovery_navigation.dart';
import '../nav.dart';
import '../settings/source_manage_page.dart';
import '../settings/source_settings_page.dart';
import '../source/source_page.dart';
import '../theme.dart';
import '../widgets/common.dart';
import 'discovery_catalog.dart';
import '../kit/kit.dart';

enum _SitesFilter { all, content, catalog, tools }

/// Every enabled site, grouped by category. Includes content sources as well as
/// metadata/ranking and tool sources so the discovery page can reach all 101 sources.
class SitesPage extends StatefulWidget {
  const SitesPage({super.key, this.sourceManager});
  final SourceManager? sourceManager;

  @override
  State<SitesPage> createState() => _SitesPageState();
}

class _SitesPageState extends State<SitesPage> {
  final _search = TextEditingController();
  Timer? _searchTimer;
  String _query = '';
  _SitesFilter _filter = _SitesFilter.all;

  SourceManager get _sources => widget.sourceManager ?? SourceManager.instance;

  @override
  void dispose() {
    _searchTimer?.cancel();
    _search.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final sm = _sources;
    return Scaffold(
      appBar: AppBar(
        title: Text(tr('全部站点')),
        actions: [
          ToolbarButton(
            onPressed: () => Nav.push(context, const SourceManagePage()),
            child: SelectionContainer.disabled(child: Text(tr('管理'))),
          ),
        ],
      ),
      body: ListenableBuilder(
        listenable: Listenable.merge([
          sm,
          AppSettings.instance.watch(const {'domainOrder'}),
        ]),
        builder: (context, _) {
          if (sm.initializationError != null) {
            return EmptyState(
              icon: Icons.error_outline_rounded,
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
          final all = sm.enabled;
          if (all.isEmpty) {
            return EmptyState(
              icon: Icons.extension_off_outlined,
              title: tr('还没有启用的站点'),
              message: tr('在站点管理中启用或安装站点'),
              actions: [
                FilledButton(
                  onPressed: () => Nav.push(context, const SourceManagePage()),
                  child: SelectionContainer.disabled(child: Text(tr('管理站点'))),
                ),
              ],
            );
          }
          final content = all
              .where(
                (source) =>
                    !isDiscoveryCatalogSource(source.manifest!) &&
                    !isDiscoveryToolSource(source.manifest!),
              )
              .toList(growable: false);
          final catalog = all
              .where((source) => isDiscoveryCatalogSource(source.manifest!))
              .toList(growable: false);
          final tools = all
              .where((source) => isDiscoveryToolSource(source.manifest!))
              .toList(growable: false);
          final needle = _query.trim().toLowerCase();
          bool matches(InstalledSource source) {
            if (_filter == _SitesFilter.content && !content.contains(source)) {
              return false;
            }
            if (_filter == _SitesFilter.catalog && !catalog.contains(source)) {
              return false;
            }
            if (_filter == _SitesFilter.tools && !tools.contains(source)) {
              return false;
            }
            if (needle.isEmpty) return true;
            final manifest = source.manifest!;
            return manifest.name.toLowerCase().contains(needle) ||
                manifest.description.toLowerCase().contains(needle) ||
                source.key.toLowerCase().contains(needle);
          }

          final visible = all.where(matches).toList(growable: false);
          return ReadableWidth(
            child: ListView(
              padding: EdgeInsets.only(
                top: Gap.s,
                bottom: Gap.xl + MediaQuery.paddingOf(context).bottom,
              ),
              children: [
                Padding(
                  padding: const EdgeInsets.symmetric(horizontal: Gap.page),
                  child: ParkSearchField(
                    controller: _search,
                    hint: tr('搜索站点'),
                    onChanged: (value) {
                      _searchTimer?.cancel();
                      if (value.trim().isEmpty) {
                        setState(() => _query = '');
                        return;
                      }
                      _searchTimer = Timer(
                        const Duration(milliseconds: 120),
                        () {
                          if (mounted) setState(() => _query = value);
                        },
                      );
                    },
                    trailing: _query.isEmpty
                        ? const []
                        : [
                            IconButton(
                              tooltip: tr('清空'),
                              onPressed: () {
                                _searchTimer?.cancel();
                                _search.clear();
                                setState(() => _query = '');
                              },
                              icon: const Icon(Icons.close_rounded),
                            ),
                          ],
                  ),
                ),
                Padding(
                  padding: const EdgeInsets.fromLTRB(
                    Gap.page,
                    Gap.m,
                    Gap.page,
                    0,
                  ),
                  child: Wrap(
                    spacing: Gap.s,
                    runSpacing: Gap.s,
                    children: [
                      SelectionChip(
                        label: tr('全部'),
                        selected: _filter == _SitesFilter.all,
                        onSelected: (_) =>
                            setState(() => _filter = _SitesFilter.all),
                      ),
                      if (content.isNotEmpty)
                        SelectionChip(
                          label: tr('内容来源'),
                          selected: _filter == _SitesFilter.content,
                          onSelected: (_) =>
                              setState(() => _filter = _SitesFilter.content),
                        ),
                      if (catalog.isNotEmpty)
                        SelectionChip(
                          label: tr('资料与排行'),
                          selected: _filter == _SitesFilter.catalog,
                          onSelected: (_) =>
                              setState(() => _filter = _SitesFilter.catalog),
                        ),
                      if (tools.isNotEmpty)
                        SelectionChip(
                          label: tr('工具'),
                          selected: _filter == _SitesFilter.tools,
                          onSelected: (_) =>
                              setState(() => _filter = _SitesFilter.tools),
                        ),
                    ],
                  ),
                ),
                if (visible.isEmpty)
                  EmptyState(
                    icon: Icons.search_off_rounded,
                    title: tr('这里什么都没有'),
                    compact: true,
                  )
                else
                  for (final category in AppSettings.instance.domainOrder)
                    if (visible.any(
                      (source) => source.manifest!.category == category,
                    ))
                      Column(
                        children: [
                          SectionHeader(
                            category.label,
                            titleStyle: ParkText.serif(
                              context.text.titleLarge?.copyWith(
                                fontWeight: FontWeight.w600,
                              ),
                            ),
                            emphasizeTrailing: false,
                            trailing: DiscoveryNavigation.of(context) == null
                                ? null
                                : DomainEntryButton(
                                    onPressed: () =>
                                        DiscoveryNavigation.of(
                                          context,
                                        )!.onSelect(
                                          DiscoveryDestination.domain(category),
                                        ),
                                  ),
                          ),
                          RowGroup(
                            children: [
                              for (final source in visible.where(
                                (source) =>
                                    source.manifest!.category == category,
                              ))
                                SiteRow(source: source),
                            ],
                          ),
                        ],
                      ),
              ],
            ),
          );
        },
      ),
    );
  }
}

/// One site: tap to browse it; the visible “更多” menu carries search, ranking, random and
/// settings, so nothing depends on a long press.
class SiteRow extends StatelessWidget {
  const SiteRow({
    super.key,
    required this.source,
    this.homeSourceVisible,
    this.onToggleWorks,
    this.showMore = true,
    this.showDetails = true,
    this.showEnterButton = false,
    this.avatarFontWeight = FontWeight.w600,
  });
  final InstalledSource source;
  final bool? homeSourceVisible;
  final VoidCallback? onToggleWorks;
  final bool showMore;
  final bool showDetails;
  final bool showEnterButton;
  final FontWeight avatarFontWeight;

  int? get _ranking {
    final feeds = source.manifest!.feeds;
    for (final key in ['rank', 'toplist', 'popular']) {
      final index = feeds.indexWhere((f) => f.key.toLowerCase().contains(key));
      if (index >= 0) return index;
    }
    return null;
  }

  @override
  Widget build(BuildContext context) => ValueListenableBuilder(
    valueListenable: source.accountListenable,
    builder: (context, account, _) => _build(context, account),
  );

  Widget _build(BuildContext context, AccountStatus? account) {
    final m = source.manifest!;
    final needsAccount =
        (m.account?.required == true || m.account?.managedAccount == true) &&
        account?.loggedIn != true;
    final status = account?.loggedIn == true
        ? (account!.name.isEmpty
              ? tr('已登录')
              : tr('已登录：{name}', {'name': account.name}))
        : needsAccount
        ? tr('需要登录')
        : null;
    final ranking = _ranking;
    return ListRow(
      leading: SourceAvatar(source.key, fontWeight: avatarFontWeight),
      title: m.name,
      subtitle: showDetails
          ? [?status, if (m.description.isNotEmpty) m.description].join(' · ')
          : null,
      subtitleMaxLines: 1,
      titleStyle: showDetails
          ? null
          : context.text.bodyMedium?.copyWith(fontWeight: FontWeight.w600),
      onTap: () => Nav.openSource(context, source.key),
      onLongPress: () => Nav.openSourceSettings(context, source.key),
      padding: const EdgeInsets.fromLTRB(Gap.page, Gap.s, Gap.page, Gap.s),
      trailing: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (onToggleWorks != null)
            IconButton(
              tooltip: tr(
                homeSourceVisible == true ? '隐藏该站点的作品并停止自动加载' : '显示该站点的作品并自动加载',
              ),
              icon: Icon(
                homeSourceVisible == true
                    ? Icons.visibility_outlined
                    : Icons.visibility_off_outlined,
              ),
              onPressed: () {
                onToggleWorks?.call();
                context.toast(
                  tr(
                    homeSourceVisible == true
                        ? '隐藏该站点的作品并停止自动加载'
                        : '显示该站点的作品并自动加载',
                  ),
                );
              },
            ),
          if (showEnterButton)
            TextButton(
              style: TextButton.styleFrom(
                foregroundColor: context.colors.primary,
                minimumSize: const Size(48, 40),
                padding: const EdgeInsets.symmetric(horizontal: Gap.xs),
              ),
              onPressed: () => Nav.openSource(context, source.key),
              child: SelectionContainer.disabled(
                child: Text(
                  tr('进入'),
                  style: context.text.labelLarge?.copyWith(
                    color: context.colors.primary,
                    fontWeight: FontWeight.w400,
                  ),
                ),
              ),
            ),
          if (showMore)
            GlassMenuButton<String>(
              tooltip: tr('更多'),
              onSelected: (action) {
                switch (action) {
                  case 'search':
                    Nav.openSourceSearch(context, source.key);
                  case 'ranking':
                    Nav.push(
                      context,
                      SourcePage(sourceKey: source.key, initialFeed: ranking),
                    );
                  case 'random':
                    Nav.random(context, source.key);
                  case 'account':
                    Nav.push(
                      context,
                      SourceSettingsPage(
                        sourceKey: source.key,
                        showManagedAccountPrompt:
                            m.account?.managedAccount == true,
                      ),
                    );
                  case 'settings':
                    Nav.openSourceSettings(context, source.key);
                }
              },
              itemBuilder: (_) => [
                if (m.can('search'))
                  PopupMenuItem(
                    value: 'search',
                    child: SelectionContainer.disabled(
                      child: Text(tr('在此站点搜索')),
                    ),
                  ),
                if (ranking != null && !AppSettings.instance.searchOnlySources)
                  PopupMenuItem(
                    value: 'ranking',
                    child: SelectionContainer.disabled(child: Text(tr('排行'))),
                  ),
                if (m.can('random') && !AppSettings.instance.searchOnlySources)
                  PopupMenuItem(
                    value: 'random',
                    child: SelectionContainer.disabled(child: Text(tr('随机一部'))),
                  ),
                if (needsAccount)
                  PopupMenuItem(
                    value: 'account',
                    child: SelectionContainer.disabled(
                      child: Text(tr('登录或配置账号')),
                    ),
                  ),
                PopupMenuItem(
                  value: 'settings',
                  child: SelectionContainer.disabled(child: Text(tr('站点设置'))),
                ),
              ],
            ),
        ],
      ),
    );
  }
}

/// Sources that can appear in a category on the home page.
List<InstalledSource> browsableSources(SourceCategory? category) =>
    SourceManager.instance.displayEnabled
        .where(
          (s) =>
              (s.manifest!.feeds.isNotEmpty ||
                  s.manifest!.can('subscription')) &&
              (category == null || s.manifest!.category == category),
        )
        .toList();
