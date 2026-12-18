import 'dart:async';
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:dio/dio.dart';
import 'package:flutter/material.dart';

import '../../core/localization.dart';
import '../../images/image_tasks.dart';
import '../../images/park_image.dart';
import '../kit/tokens.dart';

/// 横向翻页底部的「胶卷图库」缩略条。
///
/// 只加载当前页附近的缩略图，统一限制解码尺寸与并发；图片未就绪时显示带
/// 页码的占位。日漫从右到左时列表方向和该模式的页序一致。
class ReaderFilmstrip extends StatefulWidget {
  const ReaderFilmstrip({
    super.key,
    required this.count,
    required this.focusPage,
    required this.selectedPages,
    required this.rtl,
    required this.providerOf,
    required this.onJump,
    this.enabled = true,
  });

  final int count;

  /// 缩略条跟随的当前页（双页跨页取第一页）。
  final int focusPage;

  /// 当前跨页实际展示的页，双页时两页都高亮。
  final Set<int> selectedPages;
  final bool rtl;
  final ParkImage Function(int index) providerOf;
  final ValueChanged<int> onJump;

  /// 控制层隐藏时停止发起新的缩略图加载。
  final bool enabled;

  static const double tileWidth = 54;
  static const double tileHeight = 72;
  static const double spacing = 8;
  static const double edgePadding = 8;
  static const double radius = 10;
  static const int loadWindow = 3;

  /// 单张缩略图最大解码尺寸，避免对整本图集做全分辨率解码。
  static const int maxDecodeWidth = 160;
  static const int maxDecodeHeight = 214;
  static const int maxConcurrentLoads = 2;

  static Key tileKey(int index) => ValueKey('reader-filmstrip-$index');

  @override
  State<ReaderFilmstrip> createState() => _ReaderFilmstripState();
}

class _ReaderFilmstripState extends State<ReaderFilmstrip> {
  final _scroll = ScrollController();
  final _budget = _ThumbnailBudget(
    maxConcurrent: ReaderFilmstrip.maxConcurrentLoads,
  );

  @override
  void initState() {
    super.initState();
    if (widget.enabled) _follow(immediate: true);
  }

  @override
  void didUpdateWidget(covariant ReaderFilmstrip oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (!widget.enabled) return;
    if (!oldWidget.enabled && widget.enabled) {
      _follow(immediate: true);
      return;
    }
    if (oldWidget.focusPage != widget.focusPage ||
        oldWidget.rtl != widget.rtl ||
        oldWidget.count != widget.count) {
      _follow(
        immediate:
            oldWidget.rtl != widget.rtl || oldWidget.count != widget.count,
      );
    }
  }

  @override
  void dispose() {
    _scroll.dispose();
    _budget.dispose();
    super.dispose();
  }

  double _targetOffset(double viewport, int page) {
    final n = widget.count;
    final content =
        ReaderFilmstrip.edgePadding * 2 +
        n * ReaderFilmstrip.tileWidth +
        (n - 1) * ReaderFilmstrip.spacing;
    final maxOffset = (content - viewport).clamp(0.0, double.infinity);
    final center =
        ReaderFilmstrip.edgePadding +
        page * (ReaderFilmstrip.tileWidth + ReaderFilmstrip.spacing) +
        ReaderFilmstrip.tileWidth / 2;
    return (center - viewport / 2).clamp(0.0, maxOffset);
  }

  void _follow({bool immediate = false}) {
    if (!widget.enabled) return;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || !widget.enabled || !_scroll.hasClients) return;
      final position = _scroll.position;
      final page = widget.count <= 0
          ? 0
          : widget.focusPage.clamp(0, widget.count - 1);
      final target = _targetOffset(position.viewportDimension, page);
      if ((position.pixels - target).abs() < 1) return;
      if (immediate || MediaQuery.disableAnimationsOf(context)) {
        _scroll.jumpTo(target);
      } else {
        _scroll
            .animateTo(
              target,
              duration: const Duration(milliseconds: 220),
              curve: Curves.easeOutCubic,
            )
            .ignore();
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    if (widget.count <= 0) return const SizedBox.shrink();
    final fg = DefaultTextStyle.of(context).style.color ?? Scrims.onScrim;
    final text = Theme.of(context).textTheme;
    final page = widget.focusPage.clamp(0, widget.count - 1);
    return Listener(
      behavior: HitTestBehavior.opaque,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(
              ReaderFilmstrip.edgePadding,
              2,
              ReaderFilmstrip.edgePadding,
              6,
            ),
            child: Row(
              children: [
                Expanded(
                  child: Text(
                    tr('图集缩略图'),
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: text.labelMedium?.copyWith(
                      color: fg.withValues(alpha: .88),
                    ),
                  ),
                ),
                const SizedBox(width: Gap.s),
                Text(
                  tr('共 {value0} 张', {'value0': widget.count}),
                  maxLines: 1,
                  style: text.labelSmall?.copyWith(
                    color: fg.withValues(alpha: .58),
                  ),
                ),
              ],
            ),
          ),
          SizedBox(
            height: ReaderFilmstrip.tileHeight,
            child: Directionality(
              // 阅读方向只由左右翻页模式决定，不被界面语言反向。
              textDirection: TextDirection.ltr,
              child: ListView.separated(
                key: const ValueKey('reader-filmstrip-list'),
                controller: _scroll,
                scrollDirection: Axis.horizontal,
                reverse: widget.rtl,
                padding: const EdgeInsets.symmetric(
                  horizontal: ReaderFilmstrip.edgePadding,
                ),
                itemCount: widget.count,
                separatorBuilder: (_, _) =>
                    const SizedBox(width: ReaderFilmstrip.spacing),
                itemBuilder: (context, index) => _FilmstripTile(
                  key: ReaderFilmstrip.tileKey(index),
                  index: index,
                  provider: widget.providerOf(index),
                  active:
                      widget.enabled &&
                      (index - page).abs() <= ReaderFilmstrip.loadWindow,
                  selected: widget.selectedPages.contains(index),
                  budget: _budget,
                  onTap: () => widget.onJump(index),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _FilmstripTile extends StatefulWidget {
  const _FilmstripTile({
    super.key,
    required this.index,
    required this.provider,
    required this.active,
    required this.selected,
    required this.budget,
    required this.onTap,
  });

  final int index;
  final ParkImage provider;
  final bool active;
  final bool selected;
  final _ThumbnailBudget budget;
  final VoidCallback onTap;

  @override
  State<_FilmstripTile> createState() => _FilmstripTileState();
}

class _FilmstripTileState extends State<_FilmstripTile> {
  ui.Image? _image;
  _ThumbnailTicket? _ticket;
  int _generation = 0;

  @override
  void initState() {
    super.initState();
    if (widget.active) _start();
  }

  @override
  void didUpdateWidget(covariant _FilmstripTile oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.provider != widget.provider) {
      _cancel();
      _image?.dispose();
      _image = null;
      if (widget.active) _start();
      return;
    }
    if (oldWidget.active != widget.active) {
      if (widget.active) {
        _start();
      } else {
        _cancel();
      }
    }
  }

  @override
  void dispose() {
    _generation++;
    _ticket?.cancel();
    _ticket = null;
    _image?.dispose();
    _image = null;
    super.dispose();
  }

  void _cancel() {
    _generation++;
    _ticket?.cancel();
    _ticket = null;
  }

  void _start() {
    if (_image != null || _ticket != null) return;
    final generation = ++_generation;
    final ticket = widget.budget.request();
    _ticket = ticket;
    unawaited(_load(ticket, generation));
  }

  Future<void> _load(_ThumbnailTicket ticket, int generation) async {
    var granted = false;
    try {
      granted = await ticket.ready;
      if (!mounted || generation != _generation || !granted) return;
      final bytes = await widget.provider.loadBytes(
        cancelToken: ticket.cancelToken,
        priority: ImagePriority.background,
      );
      if (!mounted || generation != _generation) return;
      final image = await decodeReaderThumbnail(
        bytes,
        transform: widget.provider.transform,
      );
      if (!mounted || generation != _generation) {
        image.dispose();
        return;
      }
      setState(() {
        _image?.dispose();
        _image = image;
      });
    } catch (_) {
      // 加载失败保持页码占位；主图的重试入口不受影响。
    } finally {
      if (granted) ticket.release();
      if (identical(_ticket, ticket)) _ticket = null;
    }
  }

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final fg = DefaultTextStyle.of(context).style.color ?? Scrims.onScrim;
    final text = Theme.of(context).textTheme;
    final pageNumber = widget.index + 1;
    final image = _image;
    final selected = widget.selected;
    return Semantics(
      button: true,
      selected: selected,
      label: tr('第 {value0} 页', {'value0': pageNumber}),
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: widget.onTap,
        child: SizedBox(
          width: ReaderFilmstrip.tileWidth,
          height: ReaderFilmstrip.tileHeight,
          child: Stack(
            children: [
              Positioned.fill(
                child: Container(
                  key: selected
                      ? ValueKey('reader-filmstrip-current-${widget.index}')
                      : null,
                  clipBehavior: Clip.antiAlias,
                  decoration: BoxDecoration(
                    borderRadius: BorderRadius.circular(ReaderFilmstrip.radius),
                    color: Colors.white.withValues(alpha: .08),
                    border: Border.all(
                      color: selected
                          ? scheme.primary
                          : Colors.white.withValues(alpha: .16),
                      width: selected ? 2 : .7,
                    ),
                    boxShadow: selected
                        ? [
                            BoxShadow(
                              color: Colors.white.withValues(alpha: .92),
                              spreadRadius: 1.2,
                            ),
                          ]
                        : null,
                  ),
                  child: image != null
                      ? RawImage(
                          image: image,
                          fit: BoxFit.cover,
                          width: double.infinity,
                          height: double.infinity,
                        )
                      : _FilmstripPlaceholder(
                          index: widget.index,
                          foreground: fg,
                        ),
                ),
              ),
              Positioned(
                right: 3,
                bottom: 3,
                child: DecoratedBox(
                  decoration: BoxDecoration(
                    color: selected
                        ? scheme.primary
                        : Colors.black.withValues(alpha: .55),
                    borderRadius: BorderRadius.circular(999),
                  ),
                  child: Padding(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 5,
                      vertical: 1,
                    ),
                    child: Text(
                      '$pageNumber',
                      style: text.labelSmall?.copyWith(
                        color: Colors.white,
                        fontSize: 10,
                        height: 1.1,
                        fontWeight: FontWeight.w600,
                        fontFeatures: const [FontFeature.tabularFigures()],
                      ),
                    ),
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _FilmstripPlaceholder extends StatelessWidget {
  const _FilmstripPlaceholder({required this.index, required this.foreground});

  final int index;
  final Color foreground;

  @override
  Widget build(BuildContext context) {
    final tint = Colors.primaries[index % Colors.primaries.length];
    return DecoratedBox(
      decoration: BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          colors: [
            Color.alphaBlend(
              tint.withValues(alpha: .36),
              const Color(0xFF242A38),
            ),
            Color.alphaBlend(
              tint.withValues(alpha: .14),
              const Color(0xFF12151E),
            ),
          ],
        ),
      ),
      child: Center(
        child: Icon(
          Icons.photo_outlined,
          size: 20,
          color: foreground.withValues(alpha: .42),
        ),
      ),
    );
  }
}

/// 低清解码一张缩略图；只限制一边以保持原图宽高比，超长条漫也落在尺寸上限内。
Future<ui.Image> decodeReaderThumbnail(
  Uint8List bytes, {
  Map<String, dynamic>? transform,
}) async {
  final codec = await ui.instantiateImageCodecWithSize(
    await ui.ImmutableBuffer.fromUint8List(bytes),
    getTargetSize: (width, height) {
      if (width <= 0 || height <= 0) return const ui.TargetImageSize();
      if (width <= ReaderFilmstrip.maxDecodeWidth &&
          height <= ReaderFilmstrip.maxDecodeHeight) {
        return const ui.TargetImageSize();
      }
      if (ReaderFilmstrip.maxDecodeWidth / width <=
          ReaderFilmstrip.maxDecodeHeight / height) {
        return const ui.TargetImageSize(width: ReaderFilmstrip.maxDecodeWidth);
      }
      return const ui.TargetImageSize(height: ReaderFilmstrip.maxDecodeHeight);
    },
  );
  try {
    final frame = await codec.getNextFrame();
    var image = frame.image;
    final segments = transform?['type'] == 'unscramble-strips'
        ? ((transform?['segments'] as num?)?.toInt() ?? 0)
        : 0;
    if (segments > 1) image = await unscrambleStrips(image, segments);
    return image;
  } finally {
    codec.dispose();
  }
}

class _ThumbnailBudget {
  _ThumbnailBudget({required this.maxConcurrent});

  final int maxConcurrent;
  int _running = 0;
  final List<_ThumbnailTicket> _waiting = [];

  _ThumbnailTicket request() {
    final ticket = _ThumbnailTicket(this);
    _waiting.add(ticket);
    _pump();
    return ticket;
  }

  void _pump() {
    while (_running < maxConcurrent && _waiting.isNotEmpty) {
      final ticket = _waiting.removeAt(0);
      if (ticket._cancelled) continue;
      _running++;
      ticket._granted = true;
      ticket._completer.complete(true);
    }
  }

  void _cancel(_ThumbnailTicket ticket) {
    if (ticket._granted) return;
    _waiting.remove(ticket);
    if (!ticket._completer.isCompleted) ticket._completer.complete(false);
  }

  void _release(_ThumbnailTicket ticket) {
    if (!ticket._granted || ticket._released) return;
    ticket._released = true;
    _running--;
    _pump();
  }

  void dispose() {
    for (final ticket in _waiting.toList()) {
      if (!ticket._cancelled) ticket.cancel();
    }
    _waiting.clear();
  }
}

class _ThumbnailTicket {
  _ThumbnailTicket(this._budget);

  final _ThumbnailBudget _budget;
  final _completer = Completer<bool>();
  final cancelToken = CancelToken();
  bool _cancelled = false;
  bool _granted = false;
  bool _released = false;

  Future<bool> get ready => _completer.future;

  void cancel() {
    if (_cancelled) return;
    _cancelled = true;
    cancelToken.cancel();
    if (!_granted) _budget._cancel(this);
  }

  void release() => _budget._release(this);
}
