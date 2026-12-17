import 'package:flutter/material.dart';

/// 竖向「呼吸画廊」的布局参数与流内页码格式。
abstract final class ReaderBreathGallery {
  /// 图片卡片左右留白。
  static const double horizontalInset = 10;

  /// 图片卡片圆角。
  static const double cardRadius = 14;

  /// 竖向间歇默认值（页间距滑杆默认 12dp）。
  static const double defaultGap = 12;

  /// 页码带额外留白，与默认 12dp 呼吸缝合计约 22dp。
  static const double pageBandHeight = 10;

  static double seamHeight(double gap) => gap <= 0 ? 0 : gap + pageBandHeight;

  static String pageLabel(int index, int total) =>
      '${(index + 1).toString().padLeft(2, '0')} / '
      '${total.toString().padLeft(2, '0')}';
}

/// 竖向连续滚动中的一张圆角卡片及其页缝页码。
///
/// [gap] 为 0 时按设计回退为紧贴，页码改到卡片左上角小胶囊，不占图片高度；
/// 图片本身仍由 [child] 按宽度适配、保持原比例。
class ReaderBreathGalleryPage extends StatelessWidget {
  const ReaderBreathGalleryPage({
    super.key,
    required this.index,
    required this.total,
    required this.gap,
    required this.child,
    this.showPageNumber = true,
  });

  final int index;
  final int total;
  final double gap;
  final Widget child;
  final bool showPageNumber;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final foreground = scheme.onSurface;
    final label = ReaderBreathGallery.pageLabel(index, total);
    final radius = BorderRadius.circular(ReaderBreathGallery.cardRadius);
    final card = Padding(
      key: ValueKey('reader-gallery-frame-$index'),
      padding: const EdgeInsets.symmetric(
        horizontal: ReaderBreathGallery.horizontalInset,
      ),
      child: Container(
        key: ValueKey('reader-gallery-card-$index'),
        clipBehavior: Clip.antiAlias,
        decoration: BoxDecoration(
          borderRadius: radius,
          color: Colors.black.withValues(alpha: .18),
        ),
        foregroundDecoration: BoxDecoration(
          borderRadius: radius,
          border: Border.all(
            color: foreground.withValues(alpha: .10),
            width: .7,
          ),
        ),
        child: child,
      ),
    );
    final seam = ReaderBreathGallery.seamHeight(gap);
    if (seam > 0) {
      return Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          card,
          SizedBox(
            key: ValueKey('reader-gallery-seam-$index'),
            height: seam,
            child: showPageNumber
                ? _PageSeamLabel(
                    label: label,
                    foreground: foreground,
                    primary: scheme.primary,
                  )
                : null,
          ),
        ],
      );
    }
    return Stack(
      fit: StackFit.passthrough,
      children: [
        card,
        if (showPageNumber)
          Positioned(
            top: 10,
            left: ReaderBreathGallery.horizontalInset + 8,
            child: IgnorePointer(
              child: _PagePill(label: label, foreground: foreground),
            ),
          ),
      ],
    );
  }
}

/// 竖向呼吸画廊末尾的章节尾卡容器。
class ReaderBreathGalleryTail extends StatelessWidget {
  const ReaderBreathGalleryTail({super.key, required this.child});

  final Widget child;

  @override
  Widget build(BuildContext context) {
    final foreground = Theme.of(context).colorScheme.onSurface;
    return Padding(
      padding: const EdgeInsets.fromLTRB(
        ReaderBreathGallery.horizontalInset,
        0,
        ReaderBreathGallery.horizontalInset,
        20,
      ),
      child: Container(
        clipBehavior: Clip.antiAlias,
        decoration: BoxDecoration(
          borderRadius: BorderRadius.circular(ReaderBreathGallery.cardRadius),
          color: foreground.withValues(alpha: .06),
          border: Border.all(
            color: foreground.withValues(alpha: .10),
            width: .7,
          ),
        ),
        child: child,
      ),
    );
  }
}

class _PageSeamLabel extends StatelessWidget {
  const _PageSeamLabel({
    required this.label,
    required this.foreground,
    required this.primary,
  });

  final String label;
  final Color foreground;
  final Color primary;

  @override
  Widget build(BuildContext context) {
    return Center(
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Container(
            width: 2,
            height: 9,
            decoration: BoxDecoration(
              color: primary,
              borderRadius: BorderRadius.circular(1),
            ),
          ),
          const SizedBox(width: 6),
          Text(
            label,
            style: Theme.of(context).textTheme.labelSmall?.copyWith(
              color: foreground.withValues(alpha: .62),
              fontSize: 10.5,
              height: 1,
              letterSpacing: .3,
              fontFeatures: const [FontFeature.tabularFigures()],
            ),
          ),
        ],
      ),
    );
  }
}

class _PagePill extends StatelessWidget {
  const _PagePill({required this.label, required this.foreground});

  final String label;
  final Color foreground;

  @override
  Widget build(BuildContext context) {
    return DecoratedBox(
      decoration: BoxDecoration(
        color: Colors.black.withValues(alpha: .55),
        borderRadius: BorderRadius.circular(999),
        border: Border.all(
          color: Colors.white.withValues(alpha: .16),
          width: .6,
        ),
      ),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 2),
        child: Text(
          label,
          style: Theme.of(context).textTheme.labelSmall?.copyWith(
            color: foreground.withValues(alpha: .92),
            fontSize: 10,
            height: 1.1,
            fontFeatures: const [FontFeature.tabularFigures()],
          ),
        ),
      ),
    );
  }
}
