import 'package:flutter/foundation.dart';

import '../../core/models.dart';
import '../../core/tag_blocklist.dart';
import '../../engine/home_cache.dart';

typedef RankingLoader = Future<RankingPage> Function(
  int page,
  String? cursor,
  int offset,
  void Function(RankingPage)? onCached,
);

/// 每个榜单与选项组合持有一个会话；刷新与销毁后的响应不能覆盖当前结果。
class RankingController extends ChangeNotifier {
  RankingController(this.load) {
    _filters.addListener(_applyFilters);
  }
  final _filters = TagBlocklist.changes;
  final RankingLoader load;
  final List<RankingEntry> items = [];
  bool showBlocked = false;
  void setVisibility(bool value) {
    showBlocked = value;
    _applyFilters();
  }

  final List<RankingEntry> _loaded = [];
  int get hidden => _loaded.length - items.length;
  void _applyFilters() {
    if (_disposed) return;
    final rules = TagBlocklist.current();
    items
      ..clear()
      ..addAll(
        _loaded.where(
          (item) =>
              showBlocked ||
              item.work == null ||
              rules.matchItem(item.work!) == null,
        ),
      );
    notifyListeners();
  }

  final Set<String> _seen = {};
  final Set<String> _cursors = {};
  int _emptyPages = 0;
  bool _restartRequired = false;
  bool get canAutoLoad => hasNext && _emptyPages < 3;
  Object? error;
  bool loading = false;
  bool hasNext = true;
  int _page = 0;
  int _offset = 0;
  int _generation = 0;
  String? _cursor;
  bool _disposed = false;
  bool _hasPreview = false;

  Future<void> refresh({bool retainItems = true}) async {
    if (_disposed) return;
    final retain = retainItems && _loaded.isNotEmpty;
    _generation++;
    if (!retain) {
      items.clear();
      _loaded.clear();
      _seen.clear();
      _hasPreview = false;
    } else {
      _hasPreview = true;
    }
    _cursors.clear();
    _emptyPages = 0;
    _restartRequired = false;
    _page = 0;
    _offset = 0;
    _cursor = null;
    error = null;
    loading = false;
    hasNext = true;
    notifyListeners();
    await loadMore();
  }

  void _showPreview(RankingPage page) {
    if (_disposed || _page != 0 || _loaded.isNotEmpty) return;
    _hasPreview = true;
    _loaded.addAll(page.items);
    _seen.addAll(page.items.map((item) => item.uid));
    _applyFilters();
  }

  Future<void> loadMore() async {
    if (_disposed || loading || !hasNext) return;
    final generation = _generation;
    loading = true;
    error = null;
    notifyListeners();
    try {
      final result = await load(_page + 1, _cursor, _offset, (cached) {
        if (_disposed || generation != _generation) return;
        _showPreview(cached);
      });
      if (_disposed || generation != _generation) return;
      if (_hasPreview) {
        _loaded.clear();
        items.clear();
        _seen.clear();
        _hasPreview = false;
      }
      final previousLength = items.length;
      for (final item in result.items) {
        if (_seen.add(item.uid)) {
          _loaded.add(item);
        }
      }
      _offset += result.items.length;
      _page = result.page > _page ? result.page : _page + 1;
      _cursor = result.cursor;
      hasNext = result.hasNext;
      _applyFilters();
      _emptyPages = items.length == previousLength ? _emptyPages + 1 : 0;
      if (hasNext && _cursor != null && !_cursors.add(_cursor!)) {
        hasNext = false;
        _restartRequired = true;
        throw SourceError('PARSE', '分页链接无效');
      }
    } catch (failure) {
      if (_disposed || generation != _generation) return;
      if (HomeCache.invalidatesContent(failure)) {
        _hasPreview = false;
        _loaded.clear();
        items.clear();
        _seen.clear();
      }
      error = failure;
    } finally {
      if (!_disposed && generation == _generation) {
        loading = false;
        notifyListeners();
      }
    }
  }

  Future<void> retry() => _restartRequired ? refresh() : loadMore();

  @override
  void dispose() {
    _disposed = true;
    _generation++;
    _filters.removeListener(_applyFilters);
    super.dispose();
  }
}
