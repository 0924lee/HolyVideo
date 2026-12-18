import 'package:flutter/material.dart';

import '../theme.dart';
import 'glass.dart';
import 'tokens.dart';

/// 页面工具区的轻量操作；与提交按钮、筛选选择项保持层级区别。
/// 底色沿用 Miuix secondaryContainer，并叠加宿主玻璃高光与细亮边。
class ToolbarButton extends StatelessWidget {
  const ToolbarButton({
    super.key,
    required this.onPressed,
    required Widget child,
  }) : label = child,
       icon = null;

  const ToolbarButton.icon({
    super.key,
    required this.onPressed,
    required this.icon,
    required this.label,
  });

  final VoidCallback? onPressed;
  final Widget? icon;
  final Widget label;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final style = TextButton.styleFrom(
      foregroundColor: c.primary,
      backgroundColor: HolyGlass.fill(
        context,
        base: c.surfaceContainerHigh,
        variant: HolyGlassVariant.control,
      ),
      disabledBackgroundColor: c.surfaceContainerHigh.withValues(alpha: .35),
      textStyle: context.text.labelMedium,
      minimumSize: const Size(48, 48),
      padding: const EdgeInsets.symmetric(horizontal: Gap.s),
      iconSize: 18,
      shape: Radii.superellipseMedium,
      side: BorderSide(color: HolyGlass.rimColor(context), width: .7),
    );
    final content = SelectionContainer.disabled(child: label);
    return icon == null
        ? TextButton(onPressed: onPressed, style: style, child: content)
        : TextButton.icon(
            onPressed: onPressed,
            style: style,
            icon: icon,
            label: content,
          );
  }
}
