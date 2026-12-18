import 'package:flutter/cupertino.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../core/localization.dart';
import '../core/platform_capabilities.dart';
import 'kit/catalog_wash.dart';
import 'kit/live_glass_scope.dart';
import 'kit/tokens.dart';
import 'miuix/miuix.dart';

typedef _ThemeKey = (
  Brightness,
  int,
  int,
  int,
  int,
  int,
  int,
  int,
  int,
  int,
  TargetPlatform,
  String,
);

/// 按时间进度把减速曲线套在转场动画上。
///
/// 进入时动画值 0→1，直接套曲线就是先快后慢；返回时控制器从 1 降到 0，
/// 若仍直接套曲线会把减速倒放成先慢后快。这里在 reverse 时按已流逝时间
/// `t = 1 - value` 计算 `1 - curve(t)`，让返回与进入一样按时间先快后慢。
class _TimeBasedDeceleration extends Animation<double>
    with AnimationWithParentMixin<double> {
  const _TimeBasedDeceleration(this.parent, this.curve);

  @override
  final Animation<double> parent;
  final Curve curve;

  @override
  double get value {
    final v = parent.value.clamp(0.0, 1.0).toDouble();
    if (parent.status == AnimationStatus.reverse) {
      return 1.0 - curve.transform(1.0 - v);
    }
    return curve.transform(v);
  }
}

/// Miuix / HolyVideo 页面转场：整页从右侧滑入（RTL 镜像），下层页面轻微左移。
/// 只用合成层位移，不做整页淡入/缩放重绘；宿主放慢后的节奏为进入 528ms、退出 429ms。
class ParkPageTransitionsBuilder extends PageTransitionsBuilder {
  const ParkPageTransitionsBuilder();

  static const enterDuration = Duration(milliseconds: 528);
  static const exitDuration = Duration(milliseconds: 429);
  static const _ease = Cubic(0.22, 1, 0.36, 1);

  @override
  Duration get transitionDuration => enterDuration;

  @override
  Duration get reverseTransitionDuration => exitDuration;

  @override
  Widget buildTransitions<T>(
    PageRoute<T> route,
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
    Widget child,
  ) {
    if (MediaQuery.disableAnimationsOf(context)) return child;
    final direction = Directionality.of(context) == TextDirection.rtl
        ? -1.0
        : 1.0;
    final enter = _TimeBasedDeceleration(animation, _ease);
    final leave = _TimeBasedDeceleration(
      secondaryAnimation,
      Curves.easeOutCubic,
    );
    final page = _RouteLiveGlassGate(
      animation: animation,
      secondaryAnimation: secondaryAnimation,
      child: child,
    );
    Widget content = page;
    if (!route.isFirst) {
      // The page is transparent to the root glass wash; cover the previous
      // route with a cheap opaque replica only while it is sliding.
      content = Stack(
        fit: StackFit.expand,
        children: [
          Positioned.fill(
            child: IgnorePointer(
              child: _RouteTransitionBackdrop(animation: animation),
            ),
          ),
          Positioned.fill(child: page),
        ],
      );
    }
    final primary = SlideTransition(
      position: Tween<Offset>(
        begin: Offset(direction, 0),
        end: Offset.zero,
      ).animate(enter),
      child: content,
    );
    final secondary = SlideTransition(
      position: Tween<Offset>(
        begin: Offset.zero,
        end: Offset(-direction * 0.10, 0),
      ).animate(leave),
      child: primary,
    );
    return ClipRect(child: secondary);
  }
}

/// Mounts the wash replica only while the route is entering or leaving.
class _RouteTransitionBackdrop extends StatefulWidget {
  const _RouteTransitionBackdrop({required this.animation});

  final Animation<double> animation;

  @override
  State<_RouteTransitionBackdrop> createState() =>
      _RouteTransitionBackdropState();
}

class _RouteTransitionBackdropState extends State<_RouteTransitionBackdrop> {
  bool get _visible {
    final status = widget.animation.status;
    return status == AnimationStatus.forward ||
        status == AnimationStatus.reverse;
  }

  @override
  void initState() {
    super.initState();
    widget.animation.addStatusListener(_statusChanged);
  }

  @override
  void didUpdateWidget(covariant _RouteTransitionBackdrop oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.animation != widget.animation) {
      oldWidget.animation.removeStatusListener(_statusChanged);
      widget.animation.addStatusListener(_statusChanged);
    }
  }

  @override
  void dispose() {
    widget.animation.removeStatusListener(_statusChanged);
    super.dispose();
  }

  void _statusChanged(AnimationStatus _) {
    if (mounted) setState(() {});
  }

  @override
  Widget build(BuildContext context) => Visibility(
    visible: _visible,
    maintainState: false,
    child: const CatalogWashReplica(),
  );
}

/// 桌面只对进入的页面做短淡入，避免移动整张工作区。
class DesktopPageTransitionsBuilder extends PageTransitionsBuilder {
  const DesktopPageTransitionsBuilder();

  @override
  Duration get transitionDuration => Motion.short;

  @override
  Duration get reverseTransitionDuration => Motion.short;

  @override
  Widget buildTransitions<T>(
    PageRoute<T> route,
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
    Widget child,
  ) {
    if (MediaQuery.disableAnimationsOf(context)) return child;
    // 桌面只淡入新内容，不让两个大型页面同时平移、缩放与混合。
    return FadeTransition(
      opacity: animation,
      child: _RouteLiveGlassGate(
        animation: animation,
        secondaryAnimation: secondaryAnimation,
        child: child,
      ),
    );
  }
}

/// 路由转场期间暂停页面卡片的实时玻璃采样，结束后恢复。
class _RouteLiveGlassGate extends StatefulWidget {
  const _RouteLiveGlassGate({
    required this.animation,
    required this.secondaryAnimation,
    required this.child,
  });

  final Animation<double> animation;
  final Animation<double> secondaryAnimation;
  final Widget child;

  @override
  State<_RouteLiveGlassGate> createState() => _RouteLiveGlassGateState();
}

class _RouteLiveGlassGateState extends State<_RouteLiveGlassGate> {
  bool _paused = false;

  static bool _isAnimating(Animation<double> animation) {
    final status = animation.status;
    return status == AnimationStatus.forward ||
        status == AnimationStatus.reverse;
  }

  bool get _computePaused =>
      _isAnimating(widget.animation) || _isAnimating(widget.secondaryAnimation);

  @override
  void initState() {
    super.initState();
    _paused = _computePaused;
    widget.animation.addStatusListener(_statusChanged);
    widget.secondaryAnimation.addStatusListener(_statusChanged);
  }

  @override
  void didUpdateWidget(covariant _RouteLiveGlassGate oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.animation != widget.animation) {
      oldWidget.animation.removeStatusListener(_statusChanged);
      widget.animation.addStatusListener(_statusChanged);
    }
    if (oldWidget.secondaryAnimation != widget.secondaryAnimation) {
      oldWidget.secondaryAnimation.removeStatusListener(_statusChanged);
      widget.secondaryAnimation.addStatusListener(_statusChanged);
    }
    _paused = _computePaused;
  }

  void _statusChanged(AnimationStatus _) {
    if (!mounted) return;
    final next = _computePaused;
    if (next != _paused) setState(() => _paused = next);
  }

  @override
  void dispose() {
    widget.animation.removeStatusListener(_statusChanged);
    widget.secondaryAnimation.removeStatusListener(_statusChanged);
    super.dispose();
  }

  @override
  Widget build(BuildContext context) =>
      LiveGlassScope(paused: _paused, child: widget.child);
}

/// The app's visual language (docs/DESIGN.md): warm neutral surfaces so covers carry the color,
/// dark first, one accent reserved for primary actions, progress, unread and selection, hairlines
/// instead of shadows, and weights no heavier than 600.
class ParkTheme {
  /// Default accent matches host HolyVideo Appearance.ACCENT (#3482FF).
  static const defaultAccent = 0xFF3482FF;

  static Map<int, String> get accents => <int, String>{
    defaultAccent: tr('星海蓝'),
    0xFFB8862F: tr('琥珀'),
    0xFF5F8A62: tr('青苔'),
    0xFF4F6FB8: tr('靛蓝'),
    0xFF8A5C9E: tr('梅紫'),
    0xFFC25878: tr('樱粉'),
  };

  static final _cache = <_ThemeKey, ThemeData>{};

  /// Themes are cached; rebuilding the app never recomputes them.
  static ThemeData of(Brightness brightness, Color accent) {
    final colors = HolyMiuix.colorsFor(brightness, accent);
    return fromScheme(brightness, HolyMiuix.materialScheme(colors, brightness));
  }

  /// Builds or reuses a Material theme for an already resolved Miuix color scheme.
  /// Used by the Monet controller so Material widgets stay in sync with Miuix.
  static ThemeData fromScheme(Brightness brightness, ColorScheme scheme) {
    final key = (
      brightness,
      scheme.primary.toARGB32(),
      scheme.onPrimary.toARGB32(),
      scheme.surface.toARGB32(),
      scheme.surfaceContainer.toARGB32(),
      scheme.onSurface.toARGB32(),
      scheme.onSurfaceVariant.toARGB32(),
      scheme.secondaryContainer.toARGB32(),
      scheme.onSecondaryContainer.toARGB32(),
      scheme.error.toARGB32(),
      defaultTargetPlatform,
      AppLocalizations.localeKey(AppLocalizations.instance.locale),
    );
    return _cache.putIfAbsent(key, () => _build(brightness, scheme));
  }

  static SystemUiOverlayStyle overlayStyle(Brightness brightness) {
    final dark = brightness == Brightness.dark;
    final icons = dark ? Brightness.light : Brightness.dark;
    return SystemUiOverlayStyle(
      statusBarColor: Colors.transparent,
      statusBarIconBrightness: icons,
      statusBarBrightness: brightness,
      systemNavigationBarColor: Colors.transparent,
      systemNavigationBarDividerColor: Colors.transparent,
      systemNavigationBarContrastEnforced: false,
      systemNavigationBarIconBrightness: icons,
    );
  }

  /// Background of the navigation bar and of the strip under the system navigation bar.
  static Color navigationColor(ColorScheme scheme) => scheme.surface;

  static ColorScheme scheme(Brightness brightness, Color accent) =>
      HolyMiuix.materialScheme(
        HolyMiuix.colorsFor(brightness, accent),
        brightness,
      );

  static ThemeData _build(Brightness brightness, ColorScheme scheme) {
    final desktop = PlatformCapabilities.desktop;
    final dark = brightness == Brightness.dark;
    final base = ThemeData(
      useMaterial3: true,
      colorScheme: scheme,
      brightness: brightness,
      // Miuix 不使用 Material 水波纹；保留轻量按压高亮。
      splashFactory: NoSplash.splashFactory,
      materialTapTargetSize: desktop
          ? MaterialTapTargetSize.shrinkWrap
          : MaterialTapTargetSize.padded,
      visualDensity: desktop ? VisualDensity.compact : VisualDensity.standard,
      // 全局 UI 跟系统无衬线；不钉死雅黑 / PingFang / serif。
      fontFamily: null,
      fontFamilyFallback: null,
    );
    final text = _text(base.textTheme, scheme);
    final card = scheme.surfaceContainer;
    // Miuix 对话框、弹层与菜单使用与表面容器同一级的背景色。
    final raised = scheme.surfaceContainer;
    final tonal = dark
        ? scheme.surfaceContainerHighest
        : scheme.surfaceContainerHigh;
    final hairline = BorderSide(color: scheme.outlineVariant, width: .6);
    // Miuix 按钮/控件使用 16dp 连续圆角，不再使用桌面直角或胶囊。
    final OutlinedBorder controlShape = Radii.superellipseMedium;
    final selectedTint = scheme.secondaryContainer;
    final focusRing = BorderSide(color: scheme.primary, width: 2);
    final label = text.labelLarge?.copyWith(fontWeight: FontWeight.w600);
    final menuShadow = Colors.black.withValues(alpha: dark ? .46 : .12);
    final barrier = scheme.scrim.withValues(alpha: dark ? .58 : .28);
    return base.copyWith(
      textTheme: text,
      // 页面背景由根部 CatalogWashBackground 提供（与宿主一致），Scaffold 保持透明。
      scaffoldBackgroundColor: Colors.transparent,
      canvasColor: scheme.surface,
      cardColor: card,
      dividerColor: scheme.outlineVariant,
      hoverColor: scheme.onSurface.withValues(alpha: .05),
      focusColor: scheme.onSurface.withValues(alpha: .08),
      highlightColor: scheme.onSurface.withValues(alpha: .08),
      appBarTheme: AppBarTheme(
        toolbarHeight: desktop ? 48 : null,
        // 顶栏与页面共用根部 CatalogWash 背景，不另铺不透明条带。
        backgroundColor: Colors.transparent,
        foregroundColor: scheme.onSurface,
        surfaceTintColor: Colors.transparent,
        elevation: 0,
        scrolledUnderElevation: 0,
        centerTitle: false,
        titleSpacing: Gap.page,
        actionsPadding: const EdgeInsetsDirectional.only(end: Gap.page),
        titleTextStyle: text.headlineSmall?.copyWith(
          color: scheme.onSurface,
          fontWeight: FontWeight.w600,
        ),
        systemOverlayStyle: overlayStyle(brightness),
      ),
      navigationBarTheme: NavigationBarThemeData(
        backgroundColor: Colors.transparent,
        surfaceTintColor: Colors.transparent,
        elevation: 0,
        indicatorColor: selectedTint,
        indicatorShape: Radii.superellipseMedium,
        height: 68,
        iconTheme: WidgetStateProperty.resolveWith(
          (states) => IconThemeData(
            size: 24,
            color: states.contains(WidgetState.selected)
                ? scheme.onSecondaryContainer
                : scheme.onSurfaceVariant,
          ),
        ),
        labelTextStyle: WidgetStateProperty.resolveWith(
          (states) => text.labelMedium?.copyWith(
            color: states.contains(WidgetState.selected)
                ? scheme.onSurface
                : scheme.onSurfaceVariant,
            fontWeight: states.contains(WidgetState.selected)
                ? FontWeight.w600
                : FontWeight.w500,
          ),
        ),
      ),
      navigationRailTheme: NavigationRailThemeData(
        backgroundColor: navigationColor(scheme),
        indicatorColor: selectedTint,
        indicatorShape: Radii.superellipseMedium,
        selectedIconTheme: IconThemeData(color: scheme.onSecondaryContainer),
        unselectedIconTheme: IconThemeData(color: scheme.onSurfaceVariant),
        selectedLabelTextStyle: text.labelMedium?.copyWith(
          color: scheme.onSecondaryContainer,
          fontWeight: FontWeight.w600,
        ),
        unselectedLabelTextStyle: text.labelMedium?.copyWith(
          color: scheme.onSurfaceVariant,
        ),
      ),
      cardTheme: CardThemeData(
        color: card,
        elevation: 0,
        margin: EdgeInsets.zero,
        shape: const MiuixSquircleBorder(cornerRadius: Radii.md),
        clipBehavior: Clip.antiAlias,
      ),
      dividerTheme: DividerThemeData(
        color: scheme.outlineVariant,
        thickness: .75,
        space: .75,
      ),
      // 筛选项是胶囊：未选中为浅色填充，选中换成强调色调与强调色文字；两种状态都不画边框，
      // 切换时尺寸不变。
      chipTheme: base.chipTheme.copyWith(
        backgroundColor: tonal,
        selectedColor: selectedTint,
        disabledColor: tonal.withValues(alpha: .5),
        showCheckmark: false,
        shape: controlShape,
        side: WidgetStateBorderSide.resolveWith(
          (states) => states.contains(WidgetState.focused)
              ? focusRing.copyWith(strokeAlign: BorderSide.strokeAlignInside)
              : BorderSide.none,
        ),
        labelStyle: text.labelLarge?.copyWith(
          color: scheme.onSurface,
          fontWeight: FontWeight.w500,
        ),
        secondaryLabelStyle: text.labelLarge?.copyWith(
          color: scheme.onSecondaryContainer,
          fontWeight: FontWeight.w600,
        ),
        padding: const EdgeInsets.symmetric(
          horizontal: Gap.s,
          vertical: Gap.xs,
        ),
        labelPadding: const EdgeInsets.symmetric(horizontal: Gap.xs),
        iconTheme: IconThemeData(size: 18, color: scheme.onSurfaceVariant),
      ),
      inputDecorationTheme: InputDecorationTheme(
        filled: true,
        // 宿主 HolyTextField / Miuix TextField 的填充色：secondaryContainer；
        // 叠加半透明玻璃底，让输入框与宿主页面玻璃层次一致。
        fillColor: scheme.surfaceContainerHigh.withValues(
          alpha: dark ? .60 : .74,
        ),
        hintStyle: text.bodyLarge?.copyWith(color: scheme.onSurfaceVariant),
        border: const OutlineInputBorder(
          borderRadius: Radii.medium,
          borderSide: BorderSide.none,
        ),
        enabledBorder: const OutlineInputBorder(
          borderRadius: Radii.medium,
          borderSide: BorderSide.none,
        ),
        focusedBorder: OutlineInputBorder(
          borderRadius: Radii.medium,
          borderSide: BorderSide(color: scheme.primary, width: 1.5),
        ),
        errorBorder: OutlineInputBorder(
          borderRadius: Radii.medium,
          borderSide: BorderSide(color: scheme.error),
        ),
        focusedErrorBorder: OutlineInputBorder(
          borderRadius: Radii.medium,
          borderSide: BorderSide(color: scheme.error, width: 1.5),
        ),
        contentPadding: const EdgeInsets.symmetric(
          horizontal: Gap.l,
          vertical: Gap.m + 2,
        ),
      ),
      filledButtonTheme: FilledButtonThemeData(
        style: FilledButton.styleFrom(
          shape: controlShape,
          textStyle: label,
          minimumSize: Size(64, desktop ? 40 : 48),
          padding: const EdgeInsets.symmetric(horizontal: Gap.xl),
        ).copyWith(side: _focusSide(scheme.onSurface)),
      ),
      // 次级按钮使用 Miuix secondaryContainer 玻璃填充与 16dp 圆角；
      // 低对比细边对齐宿主玻璃按钮，键盘焦点依旧换强调色描边。
      outlinedButtonTheme: OutlinedButtonThemeData(
        style:
            OutlinedButton.styleFrom(
              foregroundColor: scheme.onSurface,
              backgroundColor: Color.alphaBlend(
                Colors.white.withValues(alpha: dark ? .05 : .16),
                scheme.surfaceContainerHigh.withValues(alpha: dark ? .42 : .74),
              ),
              disabledBackgroundColor: scheme.surfaceContainerHigh.withValues(
                alpha: dark ? .26 : .40,
              ),
              disabledForegroundColor: scheme.onSurface.withValues(alpha: .38),
              shape: controlShape,
              textStyle: label,
              minimumSize: Size(48, desktop ? 40 : 48),
              padding: const EdgeInsets.symmetric(horizontal: Gap.l),
            ).copyWith(
              side: WidgetStateBorderSide.resolveWith((states) {
                if (states.contains(WidgetState.focused)) return focusRing;
                if (states.contains(WidgetState.disabled)) {
                  return BorderSide.none;
                }
                return BorderSide(
                  color: Colors.white.withValues(alpha: dark ? .10 : .16),
                  width: .7,
                );
              }),
            ),
      ),
      textButtonTheme: TextButtonThemeData(
        style: TextButton.styleFrom(
          minimumSize: Size(48, desktop ? 40 : 48),
          foregroundColor: scheme.primary,
          shape: controlShape,
          padding: const EdgeInsets.symmetric(horizontal: Gap.m),
          textStyle: label,
        ),
      ),
      iconButtonTheme: IconButtonThemeData(
        style: IconButton.styleFrom(
          foregroundColor: scheme.onSurface,
          minimumSize: Size.square(desktop ? 40 : 48),
          shape: const CircleBorder(),
        ),
      ),
      segmentedButtonTheme: SegmentedButtonThemeData(
        style: SegmentedButton.styleFrom(
          foregroundColor: scheme.onSurface,
          selectedBackgroundColor: selectedTint,
          selectedForegroundColor: scheme.onSecondaryContainer,
          backgroundColor: tonal,
          // 分段轨道与选中段均使用 16dp 圆角，不画描边和分隔线。
          side: BorderSide.none,
          shape: controlShape,
          textStyle: text.labelLarge,
        ),
      ),
      floatingActionButtonTheme: FloatingActionButtonThemeData(
        elevation: 2,
        highlightElevation: 3,
        focusElevation: 2,
        hoverElevation: 3,
        backgroundColor: scheme.primary,
        foregroundColor: scheme.onPrimary,
        shape: Radii.superellipseMedium,
        extendedTextStyle: label,
      ),
      bottomSheetTheme: BottomSheetThemeData(
        backgroundColor: raised,
        surfaceTintColor: Colors.transparent,
        modalBackgroundColor: raised,
        modalBarrierColor: barrier,
        elevation: 0,
        modalElevation: 0,
        showDragHandle: true,
        dragHandleColor: scheme.onSurface.withValues(alpha: .18),
        dragHandleSize: const Size(36, 4),
        clipBehavior: Clip.antiAlias,
        shape: const RoundedSuperellipseBorder(
          borderRadius: BorderRadius.vertical(top: Radius.circular(Radii.lg)),
        ),
      ),
      dialogTheme: DialogThemeData(
        backgroundColor: raised,
        surfaceTintColor: Colors.transparent,
        barrierColor: barrier,
        elevation: 0,
        // 与宿主 PromptDialog 的 Miuix Card 对齐：16dp 连续圆角。
        insetPadding: const EdgeInsets.all(Gap.m),
        shape: const MiuixSquircleBorder(cornerRadius: Radii.dialog),
        titleTextStyle: text.titleLarge?.copyWith(color: scheme.onSurface),
        contentTextStyle: text.bodyMedium?.copyWith(
          color: scheme.onSurfaceVariant,
        ),
      ),
      popupMenuTheme: PopupMenuThemeData(
        color: raised,
        surfaceTintColor: Colors.transparent,
        elevation: 0,
        shadowColor: Colors.black.withValues(alpha: dark ? .22 : .10),
        shape: MiuixSquircleBorder(
          cornerRadius: Radii.card,
          side: dark ? hairline : BorderSide.none,
        ),
        textStyle: text.bodyLarge,
      ),
      menuTheme: MenuThemeData(
        style: MenuStyle(
          backgroundColor: WidgetStatePropertyAll(raised),
          surfaceTintColor: const WidgetStatePropertyAll(Colors.transparent),
          elevation: const WidgetStatePropertyAll(3),
          shadowColor: WidgetStatePropertyAll(menuShadow),
          padding: const WidgetStatePropertyAll(
            EdgeInsets.symmetric(vertical: Gap.xs + 2),
          ),
          shape: WidgetStatePropertyAll(
            RoundedSuperellipseBorder(
              borderRadius: Radii.medium,
              side: dark ? hairline : BorderSide.none,
            ),
          ),
        ),
      ),
      snackBarTheme: SnackBarThemeData(
        behavior: SnackBarBehavior.floating,
        backgroundColor: scheme.inverseSurface,
        contentTextStyle: text.bodyMedium?.copyWith(
          color: scheme.onInverseSurface,
        ),
        actionTextColor: scheme.inversePrimary,
        elevation: 0,
        insetPadding: const EdgeInsets.fromLTRB(Gap.l, Gap.s, Gap.l, Gap.m),
        shape: const MiuixSquircleBorder(cornerRadius: Radii.md),
      ),
      listTileTheme: ListTileThemeData(
        contentPadding: const EdgeInsets.symmetric(horizontal: Gap.page),
        iconColor: scheme.onSurface,
        titleTextStyle: text.bodyLarge?.copyWith(color: scheme.onSurface),
        subtitleTextStyle: text.bodyMedium?.copyWith(
          color: scheme.onSurfaceVariant,
        ),
        selectedColor: scheme.onSecondaryContainer,
        selectedTileColor: selectedTint,
      ),
      expansionTileTheme: ExpansionTileThemeData(
        shape: const Border(),
        collapsedShape: const Border(),
        iconColor: scheme.onSurfaceVariant,
        collapsedIconColor: scheme.onSurfaceVariant,
        tilePadding: const EdgeInsets.symmetric(horizontal: Gap.page),
      ),
      tabBarTheme: TabBarThemeData(
        dividerColor: scheme.outlineVariant,
        dividerHeight: .8,
        indicatorSize: TabBarIndicatorSize.label,
        indicator: UnderlineTabIndicator(
          borderRadius: const BorderRadius.vertical(top: Radius.circular(3)),
          borderSide: BorderSide(color: scheme.primary, width: 3),
        ),
        labelColor: scheme.onSurface,
        unselectedLabelColor: scheme.onSurfaceVariant,
        labelStyle: text.titleSmall?.copyWith(fontWeight: FontWeight.w600),
        unselectedLabelStyle: text.titleSmall?.copyWith(
          fontWeight: FontWeight.w500,
        ),
        tabAlignment: TabAlignment.start,
      ),
      badgeTheme: BadgeThemeData(
        backgroundColor: scheme.primary,
        textColor: scheme.onPrimary,
      ),
      progressIndicatorTheme: ProgressIndicatorThemeData(
        color: scheme.primary,
        linearTrackColor: scheme.surfaceContainerHighest,
        circularTrackColor: Colors.transparent,
      ),
      sliderTheme: SliderThemeData(
        activeTrackColor: scheme.primary,
        inactiveTrackColor: scheme.surfaceContainerHigh,
        thumbColor: scheme.primary,
        overlayColor: scheme.primary.withValues(alpha: .12),
        trackHeight: 6,
        valueIndicatorColor: scheme.inverseSurface,
        valueIndicatorTextStyle: text.labelMedium?.copyWith(
          color: scheme.onInverseSurface,
        ),
      ),
      // 宿主 HolySwitch：开启强调色轨道、关闭中性轨道、白色圆点，无描边。
      switchTheme: SwitchThemeData(
        trackColor: WidgetStateProperty.resolveWith(
          (states) => states.contains(WidgetState.selected)
              ? scheme.primary
              : scheme.surfaceContainerHigh,
        ),
        thumbColor: WidgetStateProperty.resolveWith(
          (states) => states.contains(WidgetState.disabled)
              ? Colors.white.withValues(alpha: .6)
              : Colors.white,
        ),
        trackOutlineColor: const WidgetStatePropertyAll(Colors.transparent),
        overlayColor: const WidgetStatePropertyAll(Colors.transparent),
      ),
      checkboxTheme: CheckboxThemeData(
        shape: const RoundedRectangleBorder(borderRadius: Radii.tiny),
        fillColor: WidgetStateProperty.resolveWith(
          (states) => states.contains(WidgetState.selected)
              ? scheme.primary
              : Colors.transparent,
        ),
        checkColor: WidgetStatePropertyAll(scheme.onPrimary),
        side: BorderSide(color: scheme.outline, width: 1.6),
      ),
      radioTheme: RadioThemeData(
        fillColor: WidgetStateProperty.resolveWith(
          (states) => states.contains(WidgetState.selected)
              ? scheme.primary
              : scheme.onSurfaceVariant,
        ),
      ),
      scrollbarTheme: ScrollbarThemeData(
        radius: const Radius.circular(4),
        thickness: const WidgetStatePropertyAll(6),
        thumbColor: WidgetStatePropertyAll(
          scheme.onSurfaceVariant.withValues(alpha: .4),
        ),
      ),
      tooltipTheme: TooltipThemeData(
        decoration: BoxDecoration(
          color: scheme.inverseSurface,
          borderRadius: Radii.small,
        ),
        padding: const EdgeInsets.symmetric(
          horizontal: Gap.s + 2,
          vertical: Gap.xs + 2,
        ),
        textStyle: text.bodySmall?.copyWith(color: scheme.onInverseSurface),
        waitDuration: const Duration(milliseconds: 400),
      ),
      // Miuix / HolyVideo 横向滑入转场；桌面保持短淡入，iOS 保留系统侧滑返回。
      pageTransitionsTheme: const PageTransitionsTheme(
        builders: {
          TargetPlatform.android: ParkPageTransitionsBuilder(),
          TargetPlatform.fuchsia: ParkPageTransitionsBuilder(),
          TargetPlatform.iOS: CupertinoPageTransitionsBuilder(),
          TargetPlatform.linux: DesktopPageTransitionsBuilder(),
          TargetPlatform.macOS: DesktopPageTransitionsBuilder(),
          TargetPlatform.windows: DesktopPageTransitionsBuilder(),
        },
      ),
    );
  }

  /// Keyboard focus draws a ring around filled buttons; other states keep their own fill.
  static WidgetStateBorderSide _focusSide(Color color) =>
      WidgetStateBorderSide.resolveWith(
        (states) => states.contains(WidgetState.focused)
            ? BorderSide(color: color, width: 2)
            : BorderSide.none,
      );

  /// Miuix 类型标尺：24 页面标题、18 弹层/卡片标题、16 正文、14 摘要、13 脚注。
  /// 所有字重上限保持 w600，正文一律系统字。
  static TextTheme _text(TextTheme base, ColorScheme scheme) {
    return base
        .copyWith(
          headlineLarge: base.headlineLarge?.copyWith(
            fontWeight: FontWeight.w600,
          ),
          headlineMedium: base.headlineMedium?.copyWith(
            fontWeight: FontWeight.w600,
          ),
          headlineSmall: base.headlineSmall?.copyWith(
            fontSize: 24,
            fontWeight: FontWeight.w600,
          ),
          titleLarge: base.titleLarge?.copyWith(
            fontSize: 18,
            fontWeight: FontWeight.w600,
          ),
          titleMedium: base.titleMedium?.copyWith(
            fontSize: 16,
            fontWeight: FontWeight.w600,
          ),
          titleSmall: base.titleSmall?.copyWith(
            fontSize: 14,
            fontWeight: FontWeight.w600,
          ),
          bodyLarge: base.bodyLarge?.copyWith(fontSize: 16),
          bodyMedium: base.bodyMedium?.copyWith(fontSize: 14),
          bodySmall: base.bodySmall?.copyWith(fontSize: 13),
          labelLarge: base.labelLarge?.copyWith(
            fontSize: 15,
            fontWeight: FontWeight.w500,
          ),
          labelMedium: base.labelMedium?.copyWith(
            fontSize: 12,
            fontWeight: FontWeight.w500,
          ),
          labelSmall: base.labelSmall?.copyWith(
            fontSize: 11,
            fontWeight: FontWeight.w500,
          ),
        )
        .apply(bodyColor: scheme.onSurface, displayColor: scheme.onSurface);
  }
}

/// 壳层用系统字；[novel] 仍按阅读器私有字体设置排正文。
abstract final class ParkText {
  static String? chineseScript(Locale locale) {
    if (locale.languageCode != 'zh') return null;
    return AppLocalizations.resolveLocale(locale).scriptCode == 'Hant'
        ? 'TC'
        : 'SC';
  }

  static bool get _ios =>
      !kIsWeb && defaultTargetPlatform == TargetPlatform.iOS;

  static String get _script => switch (AppLocalizations.instance.locale) {
    Locale(languageCode: 'ja') => 'JP',
    Locale(languageCode: 'ko') => 'KR',
    Locale(languageCode: 'zh', scriptCode: 'Hant') => 'TC',
    _ => 'SC',
  };

  /// 壳层系统无衬线；手机与桌面都不再强制雅黑 / PingFang 等。
  /// 小说阅读器选 system 时也走这里（null = 平台默认）。
  static String? get sansFamily => null;

  static List<String>? get sansFallback => null;

  static String get serifFamily => !PlatformCapabilities.desktop
      ? 'serif'
      : switch (_script) {
          'JP' => 'Yu Mincho',
          'KR' => 'Batang',
          'TC' => 'PMingLiU',
          _ => 'SimSun',
        };

  static List<String> get serifFallback => [
    'Noto Serif CJK $_script',
    'Noto Serif $_script',
    if (PlatformCapabilities.desktop) 'SimSun',
    switch (_script) {
      'JP' => 'Hiragino Mincho ProN',
      'KR' => 'AppleMyungjo',
      'TC' => 'Songti TC',
      _ => 'Songti SC',
    },
    'Songti SC',
    'Songti TC',
    'STSong',
    'Hiragino Mincho ProN',
    'AppleMyungjo',
    'Noto Serif CJK SC',
    'Noto Serif CJK TC',
    'Noto Serif CJK JP',
    'Noto Serif CJK KR',
    'Source Han Serif',
    'serif',
  ];

  /// 历史 API：壳层标题曾用衬线，现改为直接跟主题/系统字，不再强制 serif。
  /// 小说正文请用 [novel]。
  static TextStyle? serif(TextStyle? style) => style;

  /// Logs, cookies and checksums.
  static TextStyle? mono(TextStyle? style) => style?.copyWith(
    fontFamily: 'monospace',
    fontFamilyFallback: sansFallback,
  );

  /// Novel body text; every value comes from the reader's own settings.
  static TextStyle novel({
    required double size,
    required double height,
    required double letterSpacing,
    required Color color,
    required bool bold,
    required String font,
    String? chineseNovelScript,
    bool songtiAvailable = false,
  }) {
    final script = _ios && font == 'serif' ? chineseNovelScript : null;
    return TextStyle(
      fontSize: size,
      height: height,
      letterSpacing: letterSpacing,
      color: color,
      fontWeight: bold ? FontWeight.w600 : FontWeight.w400,
      fontFamily: switch (font) {
        'system' => sansFamily,
        'serif' when script != null =>
          songtiAvailable ? 'Songti $script' : 'PingFang $script',
        'serif' => serifFamily,
        _ => font,
      },
      fontFamilyFallback: script != null
          ? ['PingFang $script']
          : font == 'serif'
          ? serifFallback
          : sansFallback,
    );
  }
}

extension ContextX on BuildContext {
  ColorScheme get colors => Theme.of(this).colorScheme;
  TextTheme get text => Theme.of(this).textTheme;

  void toast(String message, {SnackBarAction? action}) {
    ScaffoldMessenger.of(this)
      ..removeCurrentSnackBar()
      ..showSnackBar(
        SnackBar(
          content: Text(message),
          action: action,
          duration: const Duration(seconds: 3),
        ),
      );
  }
}

String formatCount(int? n) {
  if (n == null) return '';
  final language = AppLocalizations.instance.locale.languageCode;
  if (const {'zh', 'ja', 'ko'}.contains(language)) {
    if (n >= 100000000) {
      return tr('{value0}亿', {'value0': (n / 100000000).toStringAsFixed(1)});
    }
    if (n >= 10000) {
      return tr('{value0}万', {
        'value0': (n / 10000).toStringAsFixed(n >= 100000 ? 0 : 1),
      });
    }
  }
  if (n >= 1000000) return '${(n / 1000000).toStringAsFixed(1)}M';
  if (n >= 1000) return '${(n / 1000).toStringAsFixed(1)}k';
  return '$n';
}

String formatBytes(int bytes) {
  if (bytes >= 1 << 30) return '${(bytes / (1 << 30)).toStringAsFixed(2)} GB';
  if (bytes >= 1 << 20) return '${(bytes / (1 << 20)).toStringAsFixed(1)} MB';
  if (bytes >= 1 << 10) return '${(bytes / (1 << 10)).toStringAsFixed(0)} KB';
  return '$bytes B';
}

String timeAgo(DateTime t) {
  final d = DateTime.now().difference(t);
  if (d.inMinutes < 1) return tr('刚刚');
  if (d.inHours < 1) return tr('{value0} 分钟前', {'value0': d.inMinutes});
  if (d.inDays < 1) return tr('{value0} 小时前', {'value0': d.inHours});
  if (d.inDays < 30) return tr('{value0} 天前', {'value0': d.inDays});
  return '${t.year}-${t.month.toString().padLeft(2, '0')}-${t.day.toString().padLeft(2, '0')}';
}

/// Day header for date-grouped lists: 今天 / 昨天 / 2026-10-08.
String dayLabel(DateTime t) {
  final now = DateTime.now();
  final today = DateTime(now.year, now.month, now.day);
  final day = DateTime(t.year, t.month, t.day);
  final diff = today.difference(day).inDays;
  if (diff == 0) return tr('今天');
  if (diff == 1) return tr('昨天');
  if (diff < 7 && diff > 1) return tr('{value0} 天前', {'value0': diff});
  return '${t.year}-${t.month.toString().padLeft(2, '0')}-${t.day.toString().padLeft(2, '0')}';
}
