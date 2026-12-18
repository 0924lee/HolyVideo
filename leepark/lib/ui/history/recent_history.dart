import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';

import '../../core/content_scope.dart';
import '../../core/localization.dart';
import '../../core/models.dart';
import '../../core/tag_blocklist.dart';
import '../../engine/source_manager.dart';
import '../../library/library.dart';
import '../../tavern/store.dart';
import '../kit/glass.dart';
import '../kit/page_activity.dart';
import '../nav.dart';
import '../theme.dart';
import '../widgets/common.dart';
import '../widgets/content_translation.dart';
import '../widgets/cover_tile.dart';

/// 继续看: the most recent history in the selected scope as one horizontal row. Hidden when
/// there is nothing to continue.
class RecentHistory extends StatefulWidget {
  const RecentHistory({
    super.key,
    this.onOpenHistory,
    this.limit,
    this.showBlocked = false,
    this.scope = const ContentScope.all(),
  });
  final ContentScope scope;
  final VoidCallback? onOpenHistory;
  final int? limit;
  final bool showBlocked;

  /// 测试用：统计实际 TextPainter 测高次数。
  @visibleForTesting
  static int debugTextMeasurements = 0;

  @override
  State<RecentHistory> createState() => _RecentHistoryState();
}

/// Memoizes measured horizontal-card heights keyed by entry content, width,
/// text scaler, styles, direction and locale.
class RecentHistoryExtentCache {
  final _values = <Object, double>{};

  double resolve(Object key, double Function() measure) {
    final cached = _values[key];
    if (cached != null) return cached;
    final value = measure();
    if (_values.length >= 512) {
      final stale = _values.keys.take(256).toList();
      for (final k in stale) {
        _values.remove(k);
      }
    }
    _values[key] = value;
    return value;
  }

  @visibleForTesting
  void clear() => _values.clear();

  @visibleForTesting
  int get length => _values.length;
}

class _RecentHistoryState extends State<RecentHistory> with PageActivityAware {
  Listenable? _listenable;
  int _revision = 0;
  final _extents = RecentHistoryExtentCache();

  @override
  void initState() {
    super.initState();
    _listen();
  }

  void _listen() {
    if (_listenable != null) return;
    _listenable = Listenable.merge([
      TagBlocklist.changes,
      Library.instance.collection(LibraryCollection.history),
      SourceManager.instance,
    ]);
    _listenable!.addListener(_changed);
  }

  void _unlisten() {
    _listenable?.removeListener(_changed);
    _listenable = null;
  }

  void _changed() {
    if (!mounted) return;
    setState(() => _revision++);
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

  @override
  void dispose() {
    _unlisten();
    super.dispose();
  }

  double _heightFor(
    BuildContext context,
    _ContinueCard card,
    double width,
    TextStyle? titleStyle,
    TextStyle? metaStyle,
  ) {
    final contentKey = (
      card.entry.uid,
      card.entry.item.title,
      card.entry.item.source,
      card.sourceName,
      card.resumeActionLabel,
      card.entry.progress > 0,
      width,
      MediaQuery.textScalerOf(context),
      titleStyle,
      metaStyle,
      Directionality.of(context),
      Localizations.maybeLocaleOf(context),
    );
    return _extents.resolve(contentKey, () {
      final value = card.heightFor(
        context,
        width,
        titleStyle: titleStyle,
        metaStyle: metaStyle,
      );
      RecentHistory.debugTextMeasurements++;
      return value;
    });
  }

  @override
  Widget build(BuildContext context) {
    final rules = TagBlocklist.current();
    final entries = Library.instance
        .history(scope: widget.scope)
        .where((e) => widget.showBlocked || rules.matchItem(e.item) == null)
        .toList();
    final recent = widget.limit == null
        ? entries
        : entries.take(widget.limit!).toList();
    if (recent.isEmpty) return const SizedBox.shrink();
    final titleStyle = ParkText.serif(
      context.text.titleSmall?.copyWith(fontWeight: FontWeight.w600),
    );
    final metaStyle = context.text.bodySmall?.copyWith(
      color: context.colors.onSurfaceVariant,
    );
    final cards = [
      for (final entry in recent)
        _ContinueCard(
          entry: entry,
          titleStyle: titleStyle,
          metaStyle: metaStyle,
        ),
    ];
    return LayoutBuilder(
      builder: (context, constraints) {
        final width = ((constraints.maxWidth - Gap.page * 2) * 0.5).clamp(
          160.0,
          238.0,
        );
        final height = cards.fold(116.0, (height, card) {
          final extent = _heightFor(
            context,
            card,
            width,
            titleStyle,
            metaStyle,
          );
          return extent > height ? extent : height;
        });
        return Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            SectionHeader(
              tr('继续看'),
              titleStyle: ParkText.serif(
                context.text.headlineSmall?.copyWith(
                  fontWeight: FontWeight.w600,
                ),
              ),
              emphasizeTrailing: false,
              trailing: widget.onOpenHistory == null
                  ? null
                  : TextButton(
                      style: TextButton.styleFrom(
                        minimumSize: const Size(48, 40),
                        padding: EdgeInsets.zero,
                      ),
                      onPressed: widget.onOpenHistory,
                      child: SelectionContainer.disabled(
                        child: Text(
                          tr('全部'),
                          style: context.text.labelLarge?.copyWith(
                            color: context.colors.primary,
                            fontWeight: FontWeight.w400,
                          ),
                        ),
                      ),
                    ),
            ),
            SizedBox(
              height: height,
              child: PageGutter(
                child: ListView.separated(
                  scrollDirection: Axis.horizontal,
                  padding: EdgeInsets.zero,
                  itemCount: cards.length,
                  separatorBuilder: (_, _) => const SizedBox(width: Gap.m),
                  itemBuilder: (context, index) =>
                      SizedBox(width: width, child: cards[index]),
                ),
              ),
            ),
          ],
        );
      },
    );
  }
}

class _ContinueCard extends StatelessWidget {
  const _ContinueCard({
    required this.entry,
    required this.titleStyle,
    required this.metaStyle,
  });
  final HistoryEntry entry;
  final TextStyle? titleStyle;
  final TextStyle? metaStyle;

  static const _coverWidth = 48.0;

  String get resumeActionLabel => entry.item.source == TavernSession.workSource
      ? tr('继续对话')
      : kindOf(entry.item).isPlayable
      ? tr('继续播放')
      : tr('继续阅读');

  String get sourceName {
    final source = entry.item.source;
    if (source == TavernSession.workSource) return tr('酒馆');
    if (source == 'local') return tr('本地导入');
    final name = SourceManager.instance.manifest(source)?.name;
    return name != null && name.trim().isNotEmpty ? name : source;
  }

  // 横向列表需要确定高度；逐种字号测量以兼容系统非线性字体缩放。
  double heightFor(
    BuildContext context,
    double width, {
    TextStyle? titleStyle,
    TextStyle? metaStyle,
  }) {
    final textWidth = width - _coverWidth - Gap.s * 3;
    final resolvedTitle = titleStyle ?? this.titleStyle;
    final resolvedMeta = metaStyle ?? this.metaStyle;
    double textHeight(String text, TextStyle? style, {int? maxLines}) {
      final painter = TextPainter(
        text: TextSpan(text: text, style: style),
        textDirection: Directionality.of(context),
        textScaler: MediaQuery.textScalerOf(context),
        locale: Localizations.maybeLocaleOf(context),
        maxLines: maxLines,
        ellipsis: maxLines == null ? null : '…',
      )..layout(maxWidth: textWidth);
      final height = painter.height.ceilToDouble();
      painter.dispose();
      return height;
    }

    return Gap.s * 2 +
        textHeight(entry.item.title, resolvedTitle, maxLines: 2) +
        Gap.xs +
        textHeight(
          '$sourceName · $resumeActionLabel',
          resolvedMeta,
          maxLines: 1,
        ) +
        Gap.s +
        (entry.progress > 0 ? 3 + Gap.xs : 0) +
        Gap.xs;
  }

  @override
  Widget build(BuildContext context) {
    final item = entry.item;
    return HolyGlassSurface(
      variant: HolyGlassVariant.card,
      shape: const RoundedSuperellipseBorder(borderRadius: Radii.cardRadius),
      fillColor: context.colors.surfaceContainer,
      clip: true,
      child: Material(
        type: MaterialType.transparency,
        child: ActionInkWell(
          onLongPress: () => showWorkActions(context, item),
          onTap: () => entry.position != null || entry.pageCount > 0
              ? Nav.openChapter(
                  context,
                  item,
                  entry.chapterId,
                  page: entry.page,
                )
              : Nav.openWork(context, item),
          child: Padding(
            padding: const EdgeInsets.all(Gap.s),
            child: Row(
              children: [
                SizedBox(
                  width: _coverWidth,
                  child: ClipRRect(
                    borderRadius: Radii.small,
                    child: CoverImage(
                      url: item.cover,
                      sourceBlurred: item.json['coverBlurred'] == true,
                      source: item.source,
                      title: item.title,
                    ),
                  ),
                ),
                const SizedBox(width: Gap.s),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: [
                      TranslatedText(
                        item.title,
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: titleStyle,
                      ),
                      const SizedBox(height: Gap.xs),
                      Text(
                        '$sourceName · $resumeActionLabel',
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: metaStyle,
                      ),
                      const SizedBox(height: Gap.s),
                      if (entry.progress > 0) ...[
                        LinearProgressIndicator(
                          value: entry.progress,
                          minHeight: 3,
                        ),
                        const SizedBox(height: Gap.xs),
                      ],
                    ],
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
