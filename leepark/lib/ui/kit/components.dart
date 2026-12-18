import 'dart:async';
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../../core/localization.dart';
import '../../core/platform_capabilities.dart';
import '../miuix/miuix.dart';
import '../theme.dart';
import 'adaptive_sheet.dart';
import 'glass.dart';
import 'live_glass_scope.dart';
import 'tokens.dart';

/// 页面横向视口的固定留白；内边距放在滚动视口外，滑动时内容也不会侵入。
class PageGutter extends StatelessWidget {
  const PageGutter({super.key, required this.child});

  final Widget child;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.symmetric(horizontal: Gap.page),
    child: ClipRect(child: child),
  );
}

/// Top-level page bar: a serif title (or [HeaderTabs]) and its actions.
class PageHeader extends StatelessWidget implements PreferredSizeWidget {
  const PageHeader({
    super.key,
    this.title,
    this.titleWidget,
    this.leading,
    this.actions = const [],
    this.bottom,
    this.toolbarHeight = 64,
  });
  final String? title;
  final Widget? titleWidget;
  final Widget? leading;
  final List<Widget> actions;
  final PreferredSizeWidget? bottom;
  final double toolbarHeight;

  @override
  Size get preferredSize => Size.fromHeight(
    (PlatformCapabilities.desktop ? 48 : toolbarHeight) +
        (bottom?.preferredSize.height ?? 0),
  );

  /// Top inset so a scroll body can start below this bar when the scaffold
  /// uses [extendBodyBehindAppBar].
  static double bodyTopInset(
    BuildContext context, {
    double toolbarHeight = 64,
  }) {
    final bar = PlatformCapabilities.desktop ? 48.0 : toolbarHeight;
    // Scaffold 会移除 body 的顶部 padding/viewPadding，并把 padding.top 设为
    // 包含 appBar 的总高度；Scaffold 外层则仍保留系统状态栏 viewPadding。
    // 只在 viewPadding.top 为 0 时才订阅 padding，避免软键盘动画触发整页重建。
    final status = MediaQuery.viewPaddingOf(context).top;
    if (status > 0) return status + bar;
    final existing = MediaQuery.paddingOf(context).top;
    if (existing >= bar) return existing;
    return existing + bar;
  }

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final dark = Theme.of(context).brightness == Brightness.dark;
    final glassFill = Color.alphaBlend(
      Colors.white.withValues(alpha: dark ? .04 : .16),
      c.surfaceContainer.withValues(alpha: dark ? .24 : .46),
    );
    final rim = BorderSide(
      color: Colors.white.withValues(alpha: dark ? .10 : .16),
      width: .7,
    );
    final appBar = AppBar(
      centerTitle: false,
      toolbarHeight: PlatformCapabilities.desktop ? 48 : toolbarHeight,
      titleSpacing: Gap.page,
      leading: leading,
      backgroundColor: Colors.transparent,
      surfaceTintColor: Colors.transparent,
      elevation: 0,
      scrolledUnderElevation: 0,
      flexibleSpace: PlatformCapabilities.desktop
          ? null
          : const _GlassHeaderWash(),
      title:
          titleWidget ??
          Text(
            title ?? '',
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: context.text.headlineSmall?.copyWith(
              fontWeight: FontWeight.w600,
            ),
          ),
      actions: actions,
      bottom: bottom,
    );
    // 顶栏图标按钮对齐宿主 GlassIconButton：40/44dp 毛玻璃圆片，保持 48dp 触控区域。
    return IconButtonTheme(
      data: IconButtonThemeData(
        style: ButtonStyle(
          minimumSize: const WidgetStatePropertyAll(Size(44, 44)),
          tapTargetSize: MaterialTapTargetSize.padded,
          backgroundColor: WidgetStateProperty.resolveWith(
            (states) => states.contains(WidgetState.disabled)
                ? Colors.transparent
                : glassFill,
          ),
          foregroundColor: WidgetStatePropertyAll(c.onSurface),
          overlayColor: WidgetStatePropertyAll(
            c.onSurface.withValues(alpha: .08),
          ),
          shape: const WidgetStatePropertyAll(CircleBorder()),
          side: WidgetStateBorderSide.resolveWith((states) {
            if (states.contains(WidgetState.focused)) {
              return BorderSide(color: c.primary, width: 2);
            }
            if (states.contains(WidgetState.disabled)) {
              return BorderSide.none;
            }
            return rim;
          }),
        ),
      ),
      child: appBar,
    );
  }
}

/// 顶栏毛玻璃：sigma 24 实时模糊，向宿主 GlassTopAppBar 32dp 渐进带下探，
/// 叠加入宿主 style 相近的顶部色调渐变；路由转场或减少动画时退化为静态渐变。
class _GlassHeaderWash extends StatefulWidget {
  const _GlassHeaderWash();

  @override
  State<_GlassHeaderWash> createState() => _GlassHeaderWashState();
}

class _GlassHeaderWashState extends State<_GlassHeaderWash> {
  Route<dynamic>? _route;
  Animation<double>? _animation;
  bool _routeAnimating = false;

  static bool _isAnimating(AnimationStatus? status) =>
      status == AnimationStatus.forward || status == AnimationStatus.reverse;

  @override
  void initState() {
    super.initState();
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final route = ModalRoute.of(context);
    if (!identical(route, _route)) {
      _animation?.removeStatusListener(_statusChanged);
      _route = route;
      _animation = route?.animation;
      _animation?.addStatusListener(_statusChanged);
      _routeAnimating = _isAnimating(_animation?.status);
    }
  }

  void _statusChanged(AnimationStatus status) {
    if (!mounted) return;
    final next = _isAnimating(status);
    if (next != _routeAnimating) {
      setState(() => _routeAnimating = next);
    }
  }

  @override
  void dispose() {
    _animation?.removeStatusListener(_statusChanged);
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final base = context.colors.surface;
    final reduced =
        _routeAnimating ||
        MediaQuery.disableAnimationsOf(context) ||
        LiveGlassScope.isPausedOf(context);
    final sigma = reduced ? 0.0 : 24.0;
    // 宿主 GlassTopAppBar bandBrush：与宿主同样的 stops 与透明度。
    final tint = LinearGradient(
      begin: Alignment.topCenter,
      end: Alignment.bottomCenter,
      stops: const [0.0, 0.45, 0.58, 0.72, 0.86, 1.0],
      colors: [
        base.withValues(alpha: .62),
        base.withValues(alpha: .62),
        base.withValues(alpha: .50),
        base.withValues(alpha: .34),
        base.withValues(alpha: .18),
        base.withValues(alpha: 0),
      ],
    );
    final tintLayer = DecoratedBox(
      decoration: BoxDecoration(gradient: tint),
      child: const SizedBox.expand(),
    );
    if (sigma <= 0) return IgnorePointer(child: tintLayer);
    final blurLayer = ClipRect(
      child: BackdropFilter(
        filter: ui.ImageFilter.blur(sigmaX: sigma, sigmaY: sigma),
        child: const ColoredBox(color: Color(0x01000000)),
      ),
    );
    final masked = ShaderMask(
      blendMode: BlendMode.dstIn,
      shaderCallback: (bounds) => const LinearGradient(
        begin: Alignment.topCenter,
        end: Alignment.bottomCenter,
        colors: [Color(0xFFFFFFFF), Color(0xFFFFFFFF), Color(0x00FFFFFF)],
        stops: [0.0, 0.55, 1.0],
      ).createShader(bounds),
      child: blurLayer,
    );
    final band = Stack(fit: StackFit.expand, children: [masked, tintLayer]);
    // 32dp progressive overhang below the app bar; the parent app bar paints
    // above scrolling content so the band fades into it.
    return IgnorePointer(
      child: LayoutBuilder(
        builder: (context, constraints) {
          final height =
              (constraints.hasBoundedHeight ? constraints.maxHeight : 0.0) +
              32.0;
          return Stack(
            clipBehavior: Clip.none,
            fit: StackFit.expand,
            children: [
              Positioned(
                left: 0,
                right: 0,
                top: 0,
                height: height,
                child: band,
              ),
            ],
          );
        },
      ),
    );
  }
}

/// One header tab: a label with an optional unread count.
class HeaderTab {
  const HeaderTab(this.label, {this.count = 0});
  final String label;
  final int count;
}

/// Serif text tabs used as a page title, such as 收藏 · 更新 on the shelf.
class HeaderTabs extends StatelessWidget {
  const HeaderTabs({
    super.key,
    required this.tabs,
    required this.selected,
    required this.onSelected,
  });
  final List<HeaderTab> tabs;
  final int selected;
  final ValueChanged<int> onSelected;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    // 顶栏分段使用较紧凑的 18dp 标题字级，给窄屏右侧动作留出空间，避免第二个页签被裁切。
    final style = context.text.titleLarge?.copyWith(
      fontWeight: FontWeight.w600,
    );
    return SingleChildScrollView(
      scrollDirection: Axis.horizontal,
      child: Row(
        children: [
          for (var i = 0; i < tabs.length; i++)
            Semantics(
              selected: i == selected,
              button: true,
              label: tabs[i].count > 0
                  ? tr('{label}，{count} 项未读', {
                      'label': tabs[i].label,
                      'count': tabs[i].count,
                    })
                  : tabs[i].label,
              onTap: () => onSelected(i),
              excludeSemantics: true,
              child: InkWell(
                borderRadius: Radii.small,
                onTap: () {
                  if (i != selected) HapticFeedback.selectionClick();
                  onSelected(i);
                },
                child: ConstrainedBox(
                  constraints: const BoxConstraints(
                    minWidth: 48,
                    minHeight: 48,
                  ),
                  child: Center(
                    widthFactor: 1,
                    heightFactor: 1,
                    child: SelectionContainer.disabled(
                      child: Padding(
                        padding: EdgeInsetsDirectional.only(
                          start: i == 0 ? 0 : Gap.s,
                          end: Gap.m,
                          top: Gap.xs,
                          bottom: Gap.xs,
                        ),
                        child: Row(
                          mainAxisSize: MainAxisSize.min,
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            AnimatedDefaultTextStyle(
                              duration: Motion.of(context, Motion.short),
                              style: style!.copyWith(
                                color: i == selected
                                    ? c.onSurface
                                    : c.onSurfaceVariant,
                                fontWeight: i == selected
                                    ? FontWeight.w600
                                    : FontWeight.w400,
                              ),
                              child: Text(tabs[i].label),
                            ),
                            if (tabs[i].count > 0)
                              Padding(
                                padding: const EdgeInsetsDirectional.only(
                                  start: 2,
                                ),
                                child: Text(
                                  '${tabs[i].count}',
                                  style: context.text.labelSmall?.copyWith(
                                    color: c.primary,
                                    fontWeight: FontWeight.w600,
                                  ),
                                ),
                              ),
                          ],
                        ),
                      ),
                    ),
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }
}

/// Section title inside a page, with an optional trailing action such as 全部.
class SectionHeader extends StatelessWidget {
  const SectionHeader(
    this.title, {
    super.key,
    this.trailing,
    this.leading,
    this.padding = const EdgeInsets.fromLTRB(Gap.page, Gap.xl, Gap.page, Gap.s),
    this.titleStyle,
    this.emphasizeTrailing = true,
  });
  final String title;
  final Widget? trailing;
  final Widget? leading;
  final EdgeInsets padding;
  final TextStyle? titleStyle;
  final bool emphasizeTrailing;

  @override
  Widget build(BuildContext context) => Padding(
    padding: padding,
    child: LayoutBuilder(
      builder: (context, constraints) => Row(
        children: [
          if (leading != null) ...[leading!, const SizedBox(width: Gap.s)],
          Expanded(
            child: Semantics(
              header: true,
              child: Text(
                title,
                style:
                    titleStyle ??
                    context.text.titleSmall?.copyWith(
                      color: context.colors.onSurfaceVariant,
                      fontWeight: FontWeight.w600,
                    ),
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
              ),
            ),
          ),
          if (trailing != null) const SizedBox(width: Gap.m),
          if (trailing != null)
            ConstrainedBox(
              constraints: BoxConstraints(maxWidth: constraints.maxWidth * .6),
              child: emphasizeTrailing
                  ? SecondaryActionTheme(child: trailing!)
                  : trailing!,
            ),
        ],
      ),
    ),
  );
}

/// 区块入口和恢复操作需要可见的按钮边界，避免与静态文字混淆。
/// 只作用于内容区，保留导航栏、对话框和阅读控制的原生样式。
class SecondaryActionTheme extends StatelessWidget {
  const SecondaryActionTheme({super.key, required this.child});
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final tonal = theme.outlinedButtonTheme.style;
    return TextButtonTheme(
      data: TextButtonThemeData(
        style: theme.textButtonTheme.style?.copyWith(
          side: tonal?.side,
          backgroundColor: tonal?.backgroundColor,
          foregroundColor: tonal?.foregroundColor,
          minimumSize: const WidgetStatePropertyAll(Size(48, 40)),
          padding: const WidgetStatePropertyAll(
            EdgeInsets.symmetric(horizontal: Gap.l),
          ),
        ),
      ),
      child: IconButtonTheme(
        data: IconButtonThemeData(
          style: theme.iconButtonTheme.style?.copyWith(
            side: tonal?.side,
            backgroundColor: tonal?.backgroundColor,
            minimumSize: const WidgetStatePropertyAll(Size(40, 40)),
            tapTargetSize: MaterialTapTargetSize.padded,
          ),
        ),
        child: child,
      ),
    );
  }
}

/// A row in a hairline-separated list: settings, sites, chapters, downloads.
class ListRow extends StatelessWidget {
  const ListRow({
    super.key,
    required this.title,
    this.subtitle,
    this.leading,
    this.trailing,
    this.onTap,
    this.onLongPress,
    this.selected = false,
    this.enabled = true,
    this.titleMaxLines = 1,
    this.subtitleMaxLines = 2,
    this.titleStyle,
    this.padding = const EdgeInsets.symmetric(
      horizontal: Gap.page,
      vertical: Gap.m,
    ),
  });
  final String title;
  final String? subtitle;
  final Widget? leading;
  final Widget? trailing;
  final VoidCallback? onTap;
  final VoidCallback? onLongPress;
  final bool selected;
  final bool enabled;
  final int? titleMaxLines;
  final int subtitleMaxLines;
  final TextStyle? titleStyle;
  final EdgeInsets padding;

  /// 把常见的 Material Switch 替换为 Miuix 开关，保留原回调和状态。
  /// `Switch.adaptive` 在 Android 上同样是 Switch 实例；其他平台仍按原样回退原生控件。
  static Widget _miuixSwitch(Widget child) {
    if (child is! Switch) return child;
    final sw = child;
    if (defaultTargetPlatform != TargetPlatform.android &&
        defaultTargetPlatform != TargetPlatform.fuchsia &&
        !kIsWeb) {
      return sw;
    }
    return MiuixSwitch(
      value: sw.value,
      onChanged: sw.onChanged,
      enabled: sw.onChanged != null,
    );
  }

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final fg = enabled ? c.onSurface : c.onSurface.withValues(alpha: .38);
    return Material(
      color: selected ? c.secondaryContainer : Colors.transparent,
      child: InkWell(
        onTap: enabled ? onTap : null,
        onLongPress: enabled ? onLongPress : null,
        onSecondaryTap: PlatformCapabilities.desktop && enabled
            ? onLongPress
            : null,
        child: SelectionContainer.disabled(
          child: ConstrainedBox(
            constraints: BoxConstraints(
              minHeight: PlatformCapabilities.desktop ? 44 : 56,
            ),
            child: Padding(
              padding: padding,
              child: LayoutBuilder(
                builder: (context, constraints) => Row(
                  children: [
                    if (leading != null) ...[
                      IconTheme.merge(
                        data: IconThemeData(color: c.onSurface, size: 24),
                        child: _miuixSwitch(leading!),
                      ),
                      const SizedBox(width: Gap.m),
                    ],
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          Text(
                            title,
                            maxLines: titleMaxLines,
                            overflow: titleMaxLines == null
                                ? TextOverflow.clip
                                : TextOverflow.ellipsis,
                            style: (titleStyle ?? context.text.bodyLarge)
                                ?.copyWith(
                                  color: selected ? c.onSecondaryContainer : fg,
                                ),
                          ),
                          if (subtitle != null && subtitle!.isNotEmpty) ...[
                            const SizedBox(height: 2),
                            Text(
                              subtitle!,
                              maxLines: subtitleMaxLines,
                              overflow: TextOverflow.ellipsis,
                              style: context.text.bodySmall?.copyWith(
                                color: c.onSurfaceVariant,
                              ),
                            ),
                          ],
                        ],
                      ),
                    ),
                    if (trailing != null) ...[
                      const SizedBox(width: Gap.m),
                      ConstrainedBox(
                        constraints: BoxConstraints(
                          maxWidth: constraints.maxWidth * .5,
                        ),
                        child: IconTheme.merge(
                          data: IconThemeData(
                            color: c.onSurfaceVariant,
                            size: 20,
                          ),
                          child: DefaultTextStyle.merge(
                            style: context.text.bodyMedium?.copyWith(
                              color: c.onSurfaceVariant,
                            ),
                            child: _miuixSwitch(trailing!),
                          ),
                        ),
                      ),
                    ],
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

//// Rows grouped on one rounded surface, with an optional small heading above it. Hairlines
/// separate the rows inside the group; the group itself floats on the page background.
class RowGroup extends StatelessWidget {
  const RowGroup({
    super.key,
    this.title,
    required this.children,
    this.margin = const EdgeInsets.symmetric(horizontal: Gap.page),
    this.footer,
  });
  final String? title;
  final List<Widget> children;

  /// Space around the group; pages that already pad their content pass [EdgeInsets.zero].
  final EdgeInsets margin;

  /// A short explanation under the group.
  final String? footer;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    return Padding(
      padding: margin,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        mainAxisSize: MainAxisSize.min,
        children: [
          if (title != null)
            Padding(
              padding: const EdgeInsetsDirectional.fromSTEB(
                Gap.xs,
                Gap.xl,
                Gap.xs,
                Gap.s,
              ),
              child: Semantics(
                header: true,
                child: Text(
                  title!,
                  style: context.text.titleSmall?.copyWith(
                    color: c.onSurfaceVariant,
                    fontWeight: FontWeight.w600,
                  ),
                ),
              ),
            )
          else
            const SizedBox(height: Gap.m),
          if (children.isNotEmpty)
            HolyGlassSurface(
              variant: HolyGlassVariant.card,
              shape: const MiuixSquircleBorder(cornerRadius: Radii.card),
              fillColor: c.surfaceContainer,
              clip: true,
              child: Material(
                type: MaterialType.transparency,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    for (var i = 0; i < children.length; i++) ...[
                      if (i > 0)
                        Divider(
                          indent: Gap.page,
                          height: .75,
                          thickness: .75,
                          color: c.outlineVariant,
                        ),
                      children[i],
                    ],
                  ],
                ),
              ),
            ),
          if (footer != null)
            Padding(
              padding: const EdgeInsetsDirectional.fromSTEB(
                Gap.xs,
                Gap.s,
                Gap.xs,
                0,
              ),
              child: Text(
                footer!,
                style: context.text.bodySmall?.copyWith(
                  color: c.onSurfaceVariant,
                ),
              ),
            ),
        ],
      ),
    );
  }
}

/// A row in a reorderable list: keyed, with a hairline below instead of a group divider.
class HairlineItem extends StatelessWidget {
  const HairlineItem({required super.key, required this.child});
  final Widget child;

  @override
  Widget build(BuildContext context) => Material(
    color: Colors.transparent,
    shape: Border(
      bottom: BorderSide(color: context.colors.outlineVariant, width: .8),
    ),
    child: child,
  );
}

/// Empty and blocked states: a quiet icon, one sentence, and what to do next. The block settles
/// in with a short fade so a page that turns out empty does not flash.
class EmptyState extends StatelessWidget {
  const EmptyState({
    super.key,
    required this.icon,
    required this.title,
    this.message,
    this.actions = const [],
    this.compact = false,
  });
  final IconData icon;
  final String title;
  final String? message;
  final List<Widget> actions;
  final bool compact;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final badge = compact ? 44.0 : 72.0;
    final content = Padding(
      padding: compact
          ? const EdgeInsets.all(Gap.m)
          : const EdgeInsets.fromLTRB(Gap.xl, Gap.xxl * 2, Gap.xl, Gap.xxl),
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 400),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            ExcludeSemantics(
              child: Container(
                width: badge,
                height: badge,
                decoration: BoxDecoration(
                  color: c.surfaceContainerHigh,
                  shape: BoxShape.circle,
                ),
                child: Icon(
                  icon,
                  size: compact ? 22 : 32,
                  color: c.onSurfaceVariant,
                ),
              ),
            ),
            SizedBox(height: compact ? Gap.s : Gap.l),
            Text(
              title,
              style: compact
                  ? context.text.titleSmall
                  : context.text.titleLarge?.copyWith(
                      fontWeight: FontWeight.w600,
                    ),
              textAlign: TextAlign.center,
            ),
            if (message != null && message!.isNotEmpty) ...[
              SizedBox(height: compact ? Gap.xs : Gap.s),
              Text(
                message!,
                style: context.text.bodyMedium?.copyWith(
                  color: c.onSurfaceVariant,
                ),
                textAlign: TextAlign.center,
                maxLines: compact ? 3 : 6,
                overflow: TextOverflow.ellipsis,
              ),
            ],
            if (actions.isNotEmpty) ...[
              SizedBox(height: compact ? Gap.m : Gap.xl),
              SecondaryActionTheme(
                child: Wrap(
                  spacing: Gap.s,
                  runSpacing: Gap.s,
                  alignment: WrapAlignment.center,
                  children: actions,
                ),
              ),
            ],
          ],
        ),
      ),
    );
    // 同时适用于有界整页与无界列表区块；短窗口仍可滚动到恢复操作。
    return Align(
      alignment: Alignment.topCenter,
      child: FadeIn(
        child: compact ? content : SingleChildScrollView(child: content),
      ),
    );
  }
}

/// Fades and lifts its child in once when it first appears.
class FadeIn extends StatelessWidget {
  const FadeIn({super.key, required this.child, this.offset = 8});
  final Widget child;
  final double offset;

  @override
  Widget build(BuildContext context) {
    final duration = Motion.of(context, Motion.long);
    if (duration == Duration.zero) return child;
    return TweenAnimationBuilder<double>(
      tween: Tween(begin: 0, end: 1),
      duration: duration,
      curve: Motion.emphasized,
      child: child,
      builder: (context, t, child) => Opacity(
        opacity: t,
        child: Transform.translate(
          offset: Offset(0, (1 - t) * offset),
          child: child,
        ),
      ),
    );
  }
}

/// Small metadata label. On covers it sits on a scrim; elsewhere it is a soft tonal chip.
class Tag extends StatelessWidget {
  const Tag(
    this.label, {
    super.key,
    this.icon,
    this.onImage = false,
    this.accent = false,
  });
  final String label;
  final IconData? icon;

  /// Drawn on top of a cover.
  final bool onImage;

  /// Unread counts and similar signals use the accent.
  final bool accent;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final Color fg;
    final Color bg;
    if (accent) {
      fg = c.onPrimary;
      bg = c.primary;
    } else if (onImage) {
      fg = Scrims.onScrim;
      bg = Scrims.strong;
    } else {
      fg = c.onSurfaceVariant;
      bg = c.surfaceContainerHigh;
    }
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
      decoration: BoxDecoration(color: bg, borderRadius: Radii.tiny),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (icon != null) ...[
            Icon(icon, size: 12, color: fg),
            if (label.isNotEmpty) const SizedBox(width: 2),
          ],
          if (label.isNotEmpty)
            Flexible(
              child: Text(
                label,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: context.text.labelSmall?.copyWith(
                  color: fg,
                  fontWeight: FontWeight.w600,
                  height: 1.25,
                ),
              ),
            ),
        ],
      ),
    );
  }
}

// Asks before an action that cannot be undone or that acts on the user's behalf.
Future<bool> confirmAction(
  BuildContext context, {
  required String title,
  String? message,
  Widget? content,
  required String confirmLabel,
  String? cancelLabel,
  bool destructive = false,
}) async {
  final ok = await showDialog<bool>(
    context: context,
    animationStyle: Motion.menu(context),
    builder: (ctx) {
      return AlertDialog(
        // Host PromptDialog: solid Miuix Card with 16dp corners.
        backgroundColor: ctx.colors.surfaceContainer,
        surfaceTintColor: Colors.transparent,
        elevation: 0,
        shape: const MiuixSquircleBorder(cornerRadius: Radii.dialog),
        title: Text(title),
        content:
            content ??
            (message == null
                ? null
                : Text(message, style: ctx.text.bodyMedium)),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: SelectionContainer.disabled(
              child: Text(cancelLabel ?? tr('取消')),
            ),
          ),
          FilledButton(
            style: destructive
                ? FilledButton.styleFrom(
                    backgroundColor: ctx.colors.error,
                    foregroundColor: ctx.colors.onError,
                  )
                : null,
            onPressed: () => Navigator.pop(ctx, true),
            child: SelectionContainer.disabled(child: Text(confirmLabel)),
          ),
        ],
      );
    },
  );
  return ok == true;
}

/// A bottom sheet that picks one of [options]; the current one is checked. Returns null when
/// dismissed.
Future<T?> showChoiceSheet<T>(
  BuildContext context, {
  required String title,
  required List<T> options,
  required T? selected,
  required String Function(T option) label,
}) {
  return showAdaptiveSheet<T>(
    context: context,
    sheetAnimationStyle: Motion.menu(context),
    isScrollControlled: true,
    builder: (ctx) {
      final c = ctx.colors;
      return SafeArea(
        child: ConstrainedBox(
          constraints: BoxConstraints(
            maxHeight: MediaQuery.sizeOf(ctx).height * .7,
          ),
          child: ListView(
            shrinkWrap: true,
            padding: const EdgeInsets.fromLTRB(Gap.s, Gap.s, Gap.s, Gap.m),
            children: [
              Padding(
                padding: const EdgeInsets.fromLTRB(Gap.m, Gap.xs, Gap.m, Gap.s),
                child: Text(
                  title,
                  style: ctx.text.titleLarge?.copyWith(
                    fontWeight: FontWeight.w600,
                  ),
                ),
              ),
              for (final option in options)
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 1),
                  child: Material(
                    color: option == selected
                        ? c.secondaryContainer
                        : Colors.transparent,
                    borderRadius: Radii.medium,
                    child: ListTile(
                      shape: const RoundedRectangleBorder(
                        borderRadius: Radii.medium,
                      ),
                      title: SelectionContainer.disabled(
                        child: Text(
                          label(option),
                          style: ctx.text.bodyLarge?.copyWith(
                            color: option == selected
                                ? c.onSecondaryContainer
                                : c.onSurface,
                            fontWeight: option == selected
                                ? FontWeight.w600
                                : FontWeight.w400,
                          ),
                        ),
                      ),
                      selected: option == selected,
                      trailing: option == selected
                          ? Icon(Icons.check_rounded, color: c.primary)
                          : null,
                      onTap: () => Navigator.pop(ctx, option),
                    ),
                  ),
                ),
            ],
          ),
        ),
      );
    },
  );
}

/// The search field shared by the home page and search pages. Read-only fields act as an entry
/// point that opens the search page.
class ParkSearchField extends StatelessWidget {
  const ParkSearchField({
    super.key,
    this.controller,
    this.focusNode,
    required this.hint,
    this.onTap,
    this.onSubmitted,
    this.onChanged,
    this.trailing = const [],
    this.autofocus = false,
    this.outlined = false,
  });
  final TextEditingController? controller;
  final FocusNode? focusNode;
  final String hint;
  final VoidCallback? onTap;
  final ValueChanged<String>? onSubmitted;
  final ValueChanged<String>? onChanged;
  final List<Widget> trailing;
  final bool autofocus;
  final bool outlined;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final readOnly = onTap != null;
    final radius = PlatformCapabilities.desktop
        ? Radii.xs
        : outlined
        ? Radii.md
        : 28.0;
    final shape = PlatformCapabilities.desktop
        ? const MiuixSquircleBorder(cornerRadius: Radii.xs)
        : outlined
        ? const MiuixSquircleBorder(cornerRadius: Radii.md)
        : const StadiumBorder();
    final field = TextField(
      controller: controller,
      focusNode: focusNode,
      autofocus: autofocus,
      readOnly: readOnly,
      onTap: onTap,
      onSubmitted: onSubmitted,
      onChanged: onChanged,
      contextMenuBuilder: (context, state) {
        if (SystemContextMenu.isSupportedByField(state)) {
          return SystemContextMenu.editableText(editableTextState: state);
        }
        return AdaptiveTextSelectionToolbar.buttonItems(
          anchors: state.contextMenuAnchors,
          buttonItems: [
            for (final item in state.contextMenuButtonItems)
              if (item.type != ContextMenuButtonType.paste) item,
            if (!readOnly)
              ContextMenuButtonItem(
                type: ContextMenuButtonType.paste,
                onPressed: () async {
                  state.hideToolbar();
                  final before = state.textEditingValue;
                  final text = await readSearchClipboard(
                    context,
                    focusNode: state.widget.focusNode,
                  );
                  if (text == null ||
                      !state.mounted ||
                      state.textEditingValue != before) {
                    return;
                  }
                  final selection = before.selection.isValid
                      ? before.selection
                      : TextSelection.collapsed(offset: before.text.length);
                  state.userUpdateTextEditingValue(
                    before.replaced(selection, text),
                    SelectionChangedCause.toolbar,
                  );
                },
              ),
          ],
        );
      },
      textInputAction: TextInputAction.search,
      style: context.text.bodyLarge,
      decoration: InputDecoration(
        hintText: hint,
        isDense: true,
        filled: false,
        border: InputBorder.none,
        enabledBorder: InputBorder.none,
        focusedBorder: OutlineInputBorder(
          borderRadius: BorderRadius.circular(radius),
          borderSide: BorderSide(color: c.primary, width: 1.5),
        ),
        contentPadding: EdgeInsets.symmetric(
          horizontal: outlined ? Gap.s : Gap.l,
          vertical: Gap.m,
        ),
        prefixIcon: Icon(Icons.search_rounded, color: c.onSurfaceVariant),
        prefixIconConstraints: outlined
            ? const BoxConstraints(minWidth: 40, minHeight: 48)
            : null,
        suffixIcon: trailing.isEmpty
            ? null
            : Row(mainAxisSize: MainAxisSize.min, children: trailing),
      ),
    );
    return Semantics(
      button: readOnly,
      textField: !readOnly,
      label: hint,
      child: HolyGlassSurface(
        variant: HolyGlassVariant.control,
        shape: shape,
        fillColor: c.surfaceContainerHigh,
        clip: true,
        child: field,
      ),
    );
  }
}

/// Both the explicit paste button and the system edit menu use a focused, user-initiated read.
Future<String?> readSearchClipboard(
  BuildContext context, {
  FocusNode? focusNode,
}) async {
  focusNode?.requestFocus();
  try {
    final data = await Clipboard.getData(Clipboard.kTextPlain);
    if (!context.mounted) return null;
    if (data?.text?.trim().isNotEmpty != true) {
      context.toast(tr('剪贴板没有可粘贴的文字'));
      return null;
    }
    return data!.text;
  } on PlatformException {
    if (context.mounted) context.toast(tr('无法读取剪贴板，请重试或使用系统粘贴菜单'));
    return null;
  } on MissingPluginException {
    if (context.mounted) context.toast(tr('无法读取剪贴板，请重试或使用系统粘贴菜单'));
    return null;
  }
}

/// Pull to refresh, with a light tap when the refresh starts.
class ParkRefresh extends StatefulWidget {
  const ParkRefresh({
    super.key,
    required this.onRefresh,
    required this.child,
    this.showRefreshButton = true,
  });
  final RefreshCallback onRefresh;
  final Widget child;
  final bool showRefreshButton;

  @override
  State<ParkRefresh> createState() => _ParkRefreshState();
}

class _ParkRefreshState extends State<ParkRefresh> {
  final _indicator = GlobalKey<RefreshIndicatorState>();
  final _focusNode = FocusNode(debugLabel: 'ParkRefresh');
  bool _refreshing = false;
  bool _tickerModeEnabled = true;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final enabled = TickerMode.valuesOf(context).enabled;
    if (PlatformCapabilities.desktop && enabled && !_tickerModeEnabled) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted &&
            TickerMode.valuesOf(context).enabled &&
            (ModalRoute.of(context)?.isCurrent ?? true)) {
          _focusNode.requestFocus();
        }
      });
    }
    _tickerModeEnabled = enabled;
  }

  Future<void> _refresh() async {
    if (_refreshing) return;
    setState(() => _refreshing = true);
    try {
      unawaited(HapticFeedback.mediumImpact());
      await widget.onRefresh();
    } catch (_) {
      if (mounted) {
        ScaffoldMessenger.of(context)
            .showSnackBar(SnackBar(content: Text(tr('刷新失败，请重试'))));
      }
    } finally {
      if (mounted) setState(() => _refreshing = false);
    }
  }

  void _requestRefresh() {
    if (!_refreshing &&
        TickerMode.valuesOf(context).enabled &&
        (ModalRoute.of(context)?.isCurrent ?? true)) {
      unawaited(_indicator.currentState?.show());
    }
  }

  @override
  void dispose() {
    _focusNode.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final indicator = RefreshIndicator(
      key: _indicator,
      onRefresh: _refresh,
      child: widget.child,
    );
    if (!PlatformCapabilities.desktop) return indicator;
    return CallbackShortcuts(
      bindings: {
        const SingleActivator(LogicalKeyboardKey.f5): _requestRefresh,
        const SingleActivator(LogicalKeyboardKey.keyR, control: true):
            _requestRefresh,
      },
      child: Focus(
        focusNode: _focusNode,
        autofocus: true,
        // 桌面没有下拉手势：刷新键浮在右下角，不占用内容上方的一整行。
        child: widget.showRefreshButton
            ? Stack(
                children: [
                  Positioned.fill(child: indicator),
                  PositionedDirectional(
                    end: Gap.l,
                    bottom: Gap.l,
                    child: Material(
                      color: Theme.of(context).cardColor,
                      elevation: 3,
                      shadowColor: Colors.black.withValues(alpha: .3),
                      shape: const CircleBorder(),
                      child: IconButton(
                        tooltip: tr('刷新'),
                        onPressed: _refreshing ? null : _requestRefresh,
                        icon: const Icon(Icons.refresh_rounded),
                      ),
                    ),
                  ),
                ],
              )
            : indicator,
      ),
    );
  }
}

/// 宿主同款 Miuix 开关：弹簧滑动、拉伸回弹、按压缩放。
class ParkSwitch extends StatelessWidget {
  const ParkSwitch({
    super.key,
    required this.value,
    required this.onChanged,
    this.enabled = true,
  });

  final bool value;
  final ValueChanged<bool>? onChanged;
  final bool enabled;

  @override
  Widget build(BuildContext context) => MiuixSwitch(
    value: value,
    onChanged: onChanged,
    enabled: enabled && onChanged != null,
  );
}

/// 触屏长按操作同时提供桌面鼠标右键入口。
class ActionInkWell extends StatelessWidget {
  const ActionInkWell({
    super.key,
    required this.child,
    this.onTap,
    this.onLongPress,
    this.onHover,
    this.borderRadius,
  });
  final Widget child;
  final VoidCallback? onTap, onLongPress;
  final ValueChanged<bool>? onHover;
  final BorderRadius? borderRadius;

  @override
  Widget build(BuildContext context) => InkWell(
    onTap: onTap,
    onLongPress: onLongPress,
    onHover: onHover,
    onSecondaryTap: PlatformCapabilities.desktop ? onLongPress : null,
    borderRadius: borderRadius,
    child: child,
  );
}
