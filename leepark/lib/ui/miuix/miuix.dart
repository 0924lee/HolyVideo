// HolyVideo / Miuix 主题适配层。
//
// LeePark 的页面与业务代码不直接依赖 flutter_miuix 的内部实现；所有 Miuix 组件、
// 配色与宿主 HolyTheme / Appearance 的映射都集中在这里。布局保持 LeePark 现有结构，
// 视觉令牌（颜色、圆角、字号、按压与玻璃回退）对齐宿主。
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter_miuix/miuix.dart';

export 'package:flutter_miuix/miuix.dart';

/// 把宿主 HolyTheme 的 Miuix 配色映射到 LeePark 的 Material ColorScheme，
/// 同时提供 flutter_miuix 主题接线所需的 [MiuixThemeData]。
abstract final class HolyMiuix {
  /// 与宿主 Appearance.ACCENT 一致。
  static const Color defaultAccent = Color(0xFF3482FF);

  static final MiuixTextStyles textStyles = defaultTextStyles();

  /// 与宿主兼容的静态 Miuix 配色。
  ///
  /// 默认强调色直接使用 flutter_miuix 自带的 Miuix 明暗配色，和宿主一致；
  /// 独立运行选择其他强调色时，基于 Miuix 基础色派生强调色并保证文字对比度。
  static MiuixColors colorsFor(Brightness brightness, Color accent) {
    final dark = brightness == Brightness.dark;
    final base = dark ? darkColorScheme() : lightColorScheme();
    if (accent.toARGB32() == defaultAccent.toARGB32()) return base;

    var primary = dark ? _lighten(accent, .08) : accent;
    final card = base.surfaceContainer;
    for (var i = 0; i < 100 && _contrast(primary, card) < 4.5; i++) {
      primary = _lighten(primary, dark ? .01 : -.01);
    }
    const white = Color(0xFFFFFFFF);
    const deep = Color(0xFF1A1A1A);
    final onPrimary = _contrast(white, primary) >= _contrast(deep, primary)
        ? white
        : deep;
    for (var i = 0; i < 24 && _contrast(onPrimary, primary) < 4.5; i++) {
      primary = onPrimary == white
          ? _lighten(primary, -.02)
          : _lighten(primary, .02);
    }
    final tint = Color.alphaBlend(
      primary.withValues(alpha: dark ? .22 : .12),
      base.surfaceContainer,
    );
    final soft = Color.alphaBlend(
      primary.withValues(alpha: dark ? .32 : .22),
      base.surfaceContainer,
    );
    return base.copy(
      primary: primary,
      onPrimary: onPrimary,
      primaryVariant: dark ? _lighten(primary, .08) : primary,
      onPrimaryVariant: _lighten(primary, dark ? .18 : .26),
      disabledPrimary: Color.alphaBlend(
        primary.withValues(alpha: .38),
        base.surfaceContainer,
      ),
      disabledOnPrimary: base.onPrimary.withValues(alpha: .92),
      disabledPrimaryButton: Color.alphaBlend(
        primary.withValues(alpha: .38),
        base.surfaceContainer,
      ),
      disabledPrimarySlider: Color.alphaBlend(
        primary.withValues(alpha: .48),
        base.surfaceContainer,
      ),
      primaryContainer: primary,
      onPrimaryContainer: onPrimary,
      tertiaryContainer: tint,
      onTertiaryContainer: primary,
      tertiaryContainerVariant: tint,
      sliderKeyPoint: Color.alphaBlend(
        primary.withValues(alpha: .3),
        base.sliderBackground,
      ),
      sliderKeyPointForeground: primary,
      sliderBackground: soft.withValues(alpha: .16),
    );
  }

  /// 把 Miuix 配色转换成 LeePark 已使用的 Material 语义角色。
  ///
  /// 页面背景按宿主 [GroupedSurface.page] 的规则与卡片层拉开一步，
  /// 卡片使用 Miuix `surfaceContainer`；文字、选中态和中性填充分别对应
  /// Miuix 的 onSurface / tertiaryContainer / secondaryContainer 角色。
  static ColorScheme materialScheme(MiuixColors mc, Brightness brightness) {
    final dark = brightness == Brightness.dark;
    final card = mc.surfaceContainer;
    final page = _groupedPage(mc.surface, card);
    return ColorScheme(
      brightness: brightness,
      primary: mc.primary,
      onPrimary: mc.onPrimary,
      primaryContainer: mc.tertiaryContainer,
      onPrimaryContainer: mc.onTertiaryContainer,
      secondary: mc.secondaryVariant,
      onSecondary: mc.onSecondaryVariant,
      // LeePark 现有组件用 secondaryContainer 表达选中/强调色调，
      // 对应 Miuix 的 tertiaryContainer + onTertiaryContainer。
      secondaryContainer: mc.tertiaryContainer,
      onSecondaryContainer: mc.onTertiaryContainer,
      tertiary: mc.onSurface,
      onTertiary: mc.surfaceContainer,
      tertiaryContainer: mc.tertiaryContainer,
      onTertiaryContainer: mc.onTertiaryContainer,
      error: mc.error,
      onError: mc.onError,
      errorContainer: mc.errorContainer,
      onErrorContainer: mc.onErrorContainer,
      surface: page,
      onSurface: mc.onSurface,
      onSurfaceVariant: mc.onSurfaceVariantSummary,
      surfaceDim: dark ? page : mc.surfaceContainerHighest,
      surfaceBright: card,
      surfaceContainerLowest: page,
      surfaceContainerLow: mc.secondaryContainer,
      surfaceContainer: card,
      // 中性填充/输入框/未选芯片对应 Miuix secondaryContainer。
      surfaceContainerHigh: mc.secondaryContainer,
      surfaceContainerHighest: mc.secondaryContainerVariant,
      outline: mc.outline,
      outlineVariant: mc.dividerLine,
      shadow: Colors.black,
      scrim: Colors.black,
      // 对应 Miuix Snackbar 的反色容器与内容色（亮色深底浅字、暗色浅底深字）。
      inverseSurface: mc.onSecondaryVariant,
      onInverseSurface: mc.secondaryVariant,
      inversePrimary: mc.onPrimaryVariant,
      surfaceTint: Colors.transparent,
    );
  }

  /// 宿主 GroupedSurface.page 的 Flutter 等价实现。
  static Color groupedPage(MiuixColors colors) =>
      _groupedPage(colors.surface, colors.surfaceContainer);

  static Color _groupedPage(Color surface, Color card) {
    if (_distance(surface, card) >= .06) return surface;
    final light = card.r + card.g + card.b > 1.5;
    final delta = light ? -.06 : .09;
    return Color.from(
      alpha: card.a,
      red: (card.r + delta).clamp(0.0, 1.0),
      green: (card.g + delta).clamp(0.0, 1.0),
      blue: (card.b + delta).clamp(0.0, 1.0),
    );
  }

  static double _distance(Color a, Color b) =>
      (a.r - b.r).abs() + (a.g - b.g).abs() + (a.b - b.b).abs();

  static Color _lighten(Color color, double amount) {
    final hsl = HSLColor.fromColor(color);
    return hsl
        .withLightness((hsl.lightness + amount).clamp(0.0, 1.0))
        .toColor();
  }

  static double _contrast(Color a, Color b) {
    final la = a.computeLuminance();
    final lb = b.computeLuminance();
    return (math.max(la, lb) + .05) / (math.min(la, lb) + .05);
  }
}

/// 为整个 LeePark 子树同时提供 MiuixTheme 与同步后的 Material Theme。
///
/// [monet] 开启时跟随宿主使用 [MiuixThemeController] 的平台动态取色；
/// 不可用时 flutter_miuix 会自动回退到固定种子，不改写业务设置。
class HolyMiuixTheme extends StatelessWidget {
  const HolyMiuixTheme({
    super.key,
    required this.brightness,
    required this.accent,
    required this.monet,
    required this.materialThemeBuilder,
    required this.child,
  });

  final Brightness brightness;
  final Color accent;
  final bool monet;
  final ThemeData Function(Brightness brightness, ColorScheme scheme)
  materialThemeBuilder;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final adjustment = MediaQuery.boldTextOf(context) ? 100 : 0;
    if (!monet) {
      final data = MiuixThemeData(
        colors: HolyMiuix.colorsFor(brightness, accent),
        textStyles: HolyMiuix.textStyles,
        brightness: brightness,
        fontWeightAdjustment: adjustment,
      );
      return MiuixTheme(
        data: data,
        child: _MaterialSync(
          data: data,
          builder: materialThemeBuilder,
          child: child,
        ),
      );
    }
    return MiuixThemeController(
      colorSchemeMode: brightness == Brightness.dark
          ? MiuixColorSchemeMode.monetDark
          : MiuixColorSchemeMode.monetLight,
      textStyles: HolyMiuix.textStyles,
      child: Builder(
        builder: (context) {
          final data = MiuixTheme.of(context);
          return _MaterialSync(
            data: data,
            builder: materialThemeBuilder,
            child: child,
          );
        },
      ),
    );
  }
}

class _MaterialSync extends StatelessWidget {
  const _MaterialSync({
    required this.data,
    required this.builder,
    required this.child,
  });

  final MiuixThemeData data;
  final ThemeData Function(Brightness brightness, ColorScheme scheme) builder;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final scheme = HolyMiuix.materialScheme(data.colors, data.brightness);
    return Theme(data: builder(data.brightness, scheme), child: child);
  }
}
