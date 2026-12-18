import 'package:flutter/material.dart';

import '../miuix/miuix.dart';
import '../theme.dart';
import 'glass.dart';
import 'tokens.dart';

/// Miuix 风格筛选/选择项：16dp 连续圆角，玻璃底与细边。
/// 选中为宿主强调色容器（secondaryContainer/onSecondaryContainer），
/// 未选中为中性容器玻璃填充，48dp 触控区域、36dp 视觉高度。
class SelectionChip extends StatelessWidget {
  const SelectionChip({
    super.key,
    required this.label,
    required this.selected,
    required this.onSelected,
  });

  final String label;
  final bool selected;
  final ValueChanged<bool> onSelected;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final base = selected
        ? c.secondaryContainer
        : HolyGlass.fill(
            context,
            base: c.surfaceContainerHigh,
            variant: HolyGlassVariant.control,
          );
    final fg = selected ? c.onSecondaryContainer : c.onSurface;
    final shape = MiuixSquircleBorder(
      cornerRadius: Radii.md,
      side: BorderSide(
        color: HolyGlass.rimColor(context, strong: selected),
        width: .7,
      ),
    );
    return Semantics(
      button: true,
      selected: selected,
      child: MiuixPressable(
        onPressed: () => onSelected(!selected),
        borderRadius: Radii.medium,
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: 48, minWidth: 48),
          child: Center(
            widthFactor: 1,
            heightFactor: 1,
            child: AnimatedContainer(
              duration: Motion.of(context, Motion.short),
              curve: Motion.emphasized,
              constraints: const BoxConstraints(minHeight: 36),
              padding: const EdgeInsets.symmetric(horizontal: Gap.m + 2),
              decoration: ShapeDecoration(
                gradient: HolyGlass.sheenGradient(
                  context,
                  base: base,
                  selected: selected,
                ),
                shape: shape,
              ),
              child: Center(
                widthFactor: 1,
                heightFactor: 1,
                child: SelectionContainer.disabled(
                  child: Text(
                    label,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: context.text.labelLarge?.copyWith(
                      color: fg,
                      fontWeight: selected ? FontWeight.w600 : FontWeight.w500,
                    ),
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}
