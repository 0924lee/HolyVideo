import 'package:flutter/material.dart';

import '../../core/localization.dart';
import '../../core/models.dart';
import '../../engine/source_manager.dart';

/// 资料/排行站：不参与内容流，只在全部来源与站点目录中提供资料入口。
bool isDiscoveryCatalogSource(SourceManifest manifest) =>
    manifest.metadataOnly || manifest.rankingOnly;

/// 反搜等工具站：不提供内容流，从来源列表直接打开对应工具页。
bool isDiscoveryToolSource(SourceManifest manifest) =>
    manifest.reverseSearchOnly;

bool isDiscoveryContentSource(InstalledSource source) {
  final manifest = source.manifest;
  if (manifest == null) return false;
  return !isDiscoveryCatalogSource(manifest) &&
      !isDiscoveryToolSource(manifest) &&
      (manifest.feeds.isNotEmpty || manifest.can('subscription'));
}

/// 分类页来源条与单源内容流使用的常规内容源。
List<InstalledSource> discoveryCategoryContentSources(
  SourceCategory category, {
  SourceManager? manager,
}) {
  final sources = manager ?? SourceManager.instance;
  return sources.displayEnabled
      .where(
        (source) =>
            source.manifest!.category == category &&
            isDiscoveryContentSource(source),
      )
      .toList(growable: false);
}

List<InstalledSource> discoveryCategoryCatalogSources(
  SourceCategory category, {
  SourceManager? manager,
}) {
  final sources = manager ?? SourceManager.instance;
  return sources.enabled
      .where(
        (source) =>
            source.manifest!.category == category &&
            isDiscoveryCatalogSource(source.manifest!),
      )
      .toList(growable: false);
}

List<InstalledSource> discoveryCategoryToolSources(
  SourceCategory category, {
  SourceManager? manager,
}) {
  final sources = manager ?? SourceManager.instance;
  return sources.enabled
      .where(
        (source) =>
            source.manifest!.category == category &&
            isDiscoveryToolSource(source.manifest!),
      )
      .toList(growable: false);
}

List<InstalledSource> discoveryCategoryAuxSources(
  SourceCategory category, {
  SourceManager? manager,
}) => [
  ...discoveryCategoryCatalogSources(category, manager: manager),
  ...discoveryCategoryToolSources(category, manager: manager),
];

/// 分类入口上的站点数量（含资料与工具站，和「全部站点」总数一致）。
int discoveryCategorySourceCount(
  SourceCategory category, {
  SourceManager? manager,
}) {
  final sources = manager ?? SourceManager.instance;
  return sources.enabled
      .where((source) => source.manifest!.category == category)
      .length;
}

/// 全局计数按「内容/工具源 + 资料/排行站」拆分，总数与已启用站点一致。
({int content, int catalog}) discoveryGlobalSourceCounts({
  SourceManager? manager,
}) {
  final sources = manager ?? SourceManager.instance;
  final enabled = sources.enabled;
  final catalog = enabled
      .where((source) => isDiscoveryCatalogSource(source.manifest!))
      .length;
  return (content: enabled.length - catalog, catalog: catalog);
}

String discoveryCategorySummary({
  required int content,
  required int catalog,
  required int tools,
}) {
  if (content == 0) {
    return tr('{value0} 个源', {'value0': catalog + tools});
  }
  if (catalog > 0 && tools > 0) {
    return tr('{value0} 个内容源 · {value1} 个资料/工具站', {
      'value0': content,
      'value1': catalog + tools,
    });
  }
  if (catalog > 0) {
    return tr('{value0} 个内容源 · {value1} 个资料站', {
      'value0': content,
      'value1': catalog,
    });
  }
  if (tools > 0) {
    return tr('{value0} 个内容源 · {value1} 个工具站', {
      'value0': content,
      'value1': tools,
    });
  }
  return tr('{value0} 个内容源', {'value0': content});
}

/// 发现页分类宫格顺序：用户在设置/引导里选中的分类排在前面，其余分类仍全部展示。
List<SourceCategory> orderDiscoveryCategories(
  Iterable<SourceCategory> order,
  Iterable<SourceCategory> preferred,
) {
  final list = order.toList(growable: false);
  final chosen = preferred.toSet();
  if (chosen.isEmpty) return list;
  return [
    ...list.where(chosen.contains),
    ...list.where((category) => !chosen.contains(category)),
  ];
}

IconData discoveryCategoryIcon(SourceCategory category) => switch (category) {
  SourceCategory.feed => Icons.local_fire_department_outlined,
  SourceCategory.doujin => Icons.menu_book_outlined,
  SourceCategory.anime => Icons.play_circle_outline_rounded,
  SourceCategory.aiDrama => Icons.auto_awesome_outlined,
  SourceCategory.jav => Icons.shield_outlined,
  SourceCategory.adult => Icons.movie_outlined,
  SourceCategory.shortvideo => Icons.smart_display_outlined,
  SourceCategory.recording => Icons.video_library_outlined,
  SourceCategory.gallery => Icons.photo_library_outlined,
  SourceCategory.illustration => Icons.palette_outlined,
  SourceCategory.game => Icons.sports_esports_outlined,
  SourceCategory.onlineGame => Icons.public_outlined,
  SourceCategory.other => Icons.groups_outlined,
  SourceCategory.live => Icons.live_tv_outlined,
  SourceCategory.novel => Icons.auto_stories_outlined,
  SourceCategory.tavern => Icons.forum_outlined,
  SourceCategory.asmr => Icons.headphones_outlined,
};
