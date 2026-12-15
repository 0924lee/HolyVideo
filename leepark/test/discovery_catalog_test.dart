import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:Lee_park/core/models.dart';
import 'package:Lee_park/engine/source_manager.dart';
import 'package:Lee_park/ui/home/discovery_catalog.dart';

InstalledSource _source(
  String key,
  Map<String, dynamic> extra, {
  String category = 'jav',
}) {
  final manifest = SourceManifest({
    'key': key,
    'name': key,
    'version': '1.0.0',
    'type': 'video',
    'category': category,
    ...extra,
  });
  return InstalledSource(key: key, origin: 'builtin', version: '1.0.0')
    ..manifest = manifest;
}

void main() {
  test('classifies content, catalog and tool sources', () {
    final feed = _source('feed', {
      'feeds': [
        {'key': 'hot', 'label': '热门'},
      ],
    });
    final subscription = _source('sub', {
      'capabilities': {'subscription': true},
    });
    final catalog = _source('catalog', {'metadataOnly': true});
    final ranking = _source('ranking', {'rankingOnly': true});
    final tool = _source('tool', {
      'capabilities': {'reverseSearch': true},
    });

    expect(isDiscoveryContentSource(feed), isTrue);
    expect(isDiscoveryContentSource(subscription), isTrue);
    expect(isDiscoveryCatalogSource(catalog.manifest!), isTrue);
    expect(isDiscoveryCatalogSource(ranking.manifest!), isTrue);
    expect(isDiscoveryToolSource(tool.manifest!), isTrue);
    for (final other in [catalog, ranking, tool]) {
      expect(isDiscoveryContentSource(other), isFalse);
    }
  });

  test('orders preferred discovery categories first and keeps the rest', () {
    const order = [
      SourceCategory.feed,
      SourceCategory.doujin,
      SourceCategory.jav,
      SourceCategory.novel,
    ];
    expect(
      orderDiscoveryCategories(order, [
        SourceCategory.novel,
        SourceCategory.jav,
      ]),
      [
        SourceCategory.jav,
        SourceCategory.novel,
        SourceCategory.feed,
        SourceCategory.doujin,
      ],
    );
    expect(orderDiscoveryCategories(order, const []), order);
  });

  test('formats category summaries for all source mixes', () {
    expect(
      discoveryCategorySummary(content: 4, catalog: 7, tools: 0),
      '4 个内容源 · 7 个资料站',
    );
    expect(
      discoveryCategorySummary(content: 6, catalog: 0, tools: 8),
      '6 个内容源 · 8 个工具站',
    );
    expect(
      discoveryCategorySummary(content: 2, catalog: 1, tools: 2),
      '2 个内容源 · 3 个资料/工具站',
    );
    expect(
      discoveryCategorySummary(content: 4, catalog: 0, tools: 0),
      '4 个内容源',
    );
    expect(discoveryCategorySummary(content: 0, catalog: 2, tools: 1), '3 个源');
  });

  test('maps every source category to an icon', () {
    for (final category in SourceCategory.values) {
      expect(discoveryCategoryIcon(category), isA<IconData>());
    }
  });

  test(
    'discovery home uses category navigation without multi-source shelves',
    () {
      final home = File('lib/ui/home/home_page.dart').readAsStringSync();
      expect(home.contains('CategoryBrowseBody'), isTrue);
      expect(home.contains('FeedShelf'), isFalse);
      expect(home.contains('FeedSessions'), isFalse);
      expect(home.contains('DiscoveryDomainCards'), isFalse);
      expect(home.contains('DimensionFilter'), isFalse);
      expect(home.contains('backgroundColor: Colors.transparent'), isTrue);
    },
  );
}
