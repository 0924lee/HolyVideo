import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart';

import '../../core/comments.dart';
import '../../core/models.dart';
import '../../engine/home_cache.dart';

typedef CommentsLoader = Future<CommentPage> Function(
  int page,
  String? cursor,
  String sort,
  CancelToken token,
  void Function(CommentPage)? onCached,
);

class CommentsController extends ChangeNotifier {
  CommentsController(this.loader, {List<SourceComment> initial = const []}) {
    items.addAll(initial);
  }
  final CommentsLoader loader;
  final List<SourceComment> items = [];
  List<SourceComment>? _threadsCache;

  /// 有些站点将回复混在时间流里；父楼后到达时也能恢复关系。
  /// 列表变化时缓存一次性构建，避免任何父级重建都重新排整棵回复树。
  List<SourceComment> get threads => _threadsCache ??= _buildThreads();

  List<SourceComment> _buildThreads() {
    final byId = {for (final item in items) item.id: item};
    final children = <String, List<SourceComment>>{};
    final roots = <SourceComment>[];
    for (final item in items) {
      var parent = item.parentId;
      final chain = <String>{item.id};
      var ancestor = parent;
      while (ancestor != null && byId.containsKey(ancestor)) {
        if (!chain.add(ancestor) || chain.length > 5) {
          parent = null;
          break;
        }
        ancestor = byId[ancestor]!.parentId;
      }
      if (parent == null || !byId.containsKey(parent)) {
        roots.add(item);
      } else {
        (children[parent] ??= []).add(item);
      }
    }
    SourceComment nest(SourceComment item, Set<String> path) {
      final seen = <String>{};
      final replies = <SourceComment>[];
      for (final reply in [...item.replies, ...?children[item.id]]) {
        if (path.contains(reply.id) || !seen.add(reply.id)) continue;
        replies.add(nest(reply, {...path, reply.id}));
      }
      return item.withReplies(replies);
    }

    return [
      for (final item in roots) nest(item, {item.id}),
    ];
  }

  List<({String value, String label})> sorts = [];
  String sort = 'default';
  bool loading = false, hasNext = true;
  int? total;
  Object? error;
  int _page = 0, _generation = 0;
  String? _cursor;
  final _cursors = <String>{};
  CancelToken? _token;
  bool _disposed = false;
  bool _hasPreview = false;

  Future<void> refresh({String? order, bool retainItems = true}) async {
    _generation++;
    _token?.cancel();
    sort = order ?? sort;
    final retain = retainItems && items.isNotEmpty;
    _page = 0;
    _cursor = null;
    _cursors.clear();
    if (!retain) {
      items.clear();
      _threadsCache = null;
      total = null;
      _hasPreview = false;
    } else {
      _hasPreview = true;
    }
    hasNext = true;
    loading = false;
    error = null;
    notifyListeners();
    await load();
  }

  Future<void> load() async {
    if (_disposed || loading || !hasNext) return;
    final generation = _generation, token = CancelToken();
    _token = token;
    loading = true;
    error = null;
    notifyListeners();
    try {
      final result = await loader(_page + 1, _cursor, sort, token, (cached) {
        if (_disposed || generation != _generation || token.isCancelled) {
          return;
        }
        if (_page != 0 || _hasPreview && items.isNotEmpty) return;
        _hasPreview = true;
        _threadsCache = null;
        items
          ..clear()
          ..addAll(cached.items);
        if (cached.sorts.isNotEmpty) sorts = cached.sorts;
        total = cached.total ?? total;
        notifyListeners();
      });
      if (_disposed || generation != _generation || token.isCancelled) return;
      if (result.reset) {
        items.clear();
        _threadsCache = null;
        _cursors.clear();
        _cursor = null;
      }
      if (_hasPreview) {
        items.clear();
        _threadsCache = null;
        _hasPreview = false;
      }
      final seen = items.map((e) => e.id).toSet();
      final fresh = result.items.where((e) => seen.add(e.id)).toList();
      if (fresh.isNotEmpty) {
        items.addAll(fresh);
        _threadsCache = null;
      }
      _page = result.page ?? (result.reset ? 1 : _page + 1);
      total = result.total ?? total;
      if (result.sorts.isNotEmpty) sorts = result.sorts;
      final repeated = result.cursor != null && !_cursors.add(result.cursor!);
      _cursor = result.cursor;
      hasNext = result.hasNext && !repeated;
      if (result.hasNext && repeated) {
        error = SourceError('PARSE', '分页链接无效');
      }
    } catch (e) {
      if (_disposed || generation != _generation || token.isCancelled) return;
      if (HomeCache.invalidatesContent(e)) {
        _hasPreview = false;
        items.clear();
        _threadsCache = null;
      }
      error = e;
    } finally {
      if (!_disposed && generation == _generation) {
        loading = false;
        notifyListeners();
      }
    }
  }

  @override
  void dispose() {
    _disposed = true;
    _generation++;
    _token?.cancel();
    super.dispose();
  }
}
