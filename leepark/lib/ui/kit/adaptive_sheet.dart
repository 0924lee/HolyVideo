import 'package:flutter/material.dart';

import '../../core/platform_capabilities.dart';
import '../miuix/miuix.dart';
import '../theme.dart';
import 'glass.dart';
import 'tokens.dart';

/// 桌面始终使用居中面板，触屏设备的紧凑窗口使用底部弹层。
/// 外观统一为 Miuix 玻璃材质：16/28/32dp 连续圆角、surfaceContainer 半透明底、
/// 实时背景模糊与细高光边。
Future<T?> showAdaptiveSheet<T>({
  required BuildContext context,
  required WidgetBuilder builder,
  bool isScrollControlled = false,
  bool? showDragHandle,
  AnimationStyle? sheetAnimationStyle,
}) {
  final scheme = Theme.of(context).colorScheme;
  final dark = Theme.of(context).brightness == Brightness.dark;
  final barrier = scheme.scrim.withValues(alpha: dark ? .58 : .28);
  if (!PlatformCapabilities.desktop && MediaQuery.sizeOf(context).width < 720) {
    final handle = showDragHandle ?? true;
    return showModalBottomSheet<T>(
      context: context,
      builder: (context) {
        final content = isScrollControlled
            ? builder(context)
            : SingleChildScrollView(child: builder(context));
        return HolyGlassSurface(
          variant: HolyGlassVariant.overlay,
          shape: const RoundedSuperellipseBorder(
            borderRadius: BorderRadius.vertical(top: Radius.circular(Radii.lg)),
          ),
          fillColor: scheme.surfaceContainer,
          liveBlur: true,
          blurSigma: 28,
          shadows: true,
          clip: true,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              if (handle) const _SheetDragHandle(),
              Flexible(child: content),
            ],
          ),
        );
      },
      isScrollControlled: isScrollControlled,
      // Draw our own handle inside the glass sheet; the default handle sits
      // outside the custom translucent surface.
      showDragHandle: false,
      backgroundColor: Colors.transparent,
      barrierColor: barrier,
      elevation: 0,
      clipBehavior: Clip.none,
      shape: const RoundedRectangleBorder(),
      sheetAnimationStyle: sheetAnimationStyle ?? Motion.menu(context),
      useSafeArea: true,
    );
  }
  return showDialog<T>(
    context: context,
    animationStyle: sheetAnimationStyle ?? Motion.menu(context),
    useRootNavigator: false,
    barrierColor: barrier,
    builder: (context) => Dialog(
      backgroundColor: Colors.transparent,
      surfaceTintColor: Colors.transparent,
      elevation: 0,
      shadowColor: Colors.transparent,
      shape: const RoundedRectangleBorder(),
      clipBehavior: Clip.none,
      insetPadding: const EdgeInsets.symmetric(
        horizontal: Gap.xl,
        vertical: Gap.xl,
      ),
      child: HolyGlassSurface(
        variant: HolyGlassVariant.overlay,
        shape: const MiuixSquircleBorder(cornerRadius: Radii.dialog),
        fillColor: scheme.surfaceContainer,
        liveBlur: true,
        blurSigma: 28,
        shadows: true,
        clip: true,
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 600),
          child: LayoutBuilder(
            builder: (context, constraints) => MediaQuery(
              data: MediaQuery.of(context).copyWith(
                size: Size(constraints.maxWidth, constraints.maxHeight),
              ),
              child: isScrollControlled
                  ? Builder(builder: builder)
                  : SingleChildScrollView(child: Builder(builder: builder)),
            ),
          ),
        ),
      ),
    ),
  );
}

class _SheetDragHandle extends StatelessWidget {
  const _SheetDragHandle();

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(top: Gap.s, bottom: Gap.xs),
    child: ExcludeSemantics(
      child: Container(
        width: 36,
        height: 4,
        decoration: BoxDecoration(
          color: context.colors.onSurface.withValues(alpha: .18),
          borderRadius: Radii.small,
        ),
      ),
    ),
  );
}
