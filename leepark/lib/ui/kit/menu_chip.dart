import 'package:flutter/material.dart';

import '../miuix/miuix.dart';
import '../theme.dart';
import 'glass.dart';
import 'tokens.dart';

/// A compact Miuix capsule that opens a lightweight anchored option menu.
///
/// Unlike a Material popup route, the menu is rendered through [OverlayPortal]
/// with a short fade/scale animation and a transparent tap barrier, avoiding
/// full-screen route transitions and frame drops on long library lists.
class MenuChip<T> extends StatefulWidget {
  const MenuChip({
    super.key,
    required this.label,
    required this.options,
    required this.onSelected,
    this.active = false,
    this.selected,
    this.maxWidth = 240,
    this.footerLabel,
    this.onFooterSelected,
  });

  final String label;
  final Map<T, String> options;
  final ValueChanged<T> onSelected;
  final bool active;

  /// The option selected in the menu, when one is.
  final T? selected;
  final double maxWidth;
  final String? footerLabel;
  final VoidCallback? onFooterSelected;

  @override
  State<MenuChip<T>> createState() => _MenuChipState<T>();
}

class _MenuChipState<T> extends State<MenuChip<T>>
    with SingleTickerProviderStateMixin {
  final OverlayPortalController _portal = OverlayPortalController();
  final GlobalKey _anchorKey = GlobalKey();
  late final AnimationController _anim;
  bool _open = false;
  double _menuLeft = 0;
  double _menuTop = 0;
  bool _fromRight = false;

  @override
  void initState() {
    super.initState();
    _anim = AnimationController(
      vsync: this,
      duration: Motion.short,
      reverseDuration: const Duration(milliseconds: 100),
    );
  }

  @override
  void dispose() {
    _anim.dispose();
    super.dispose();
  }

  void _show() {
    if (_open) return;
    final box = _anchorKey.currentContext?.findRenderObject() as RenderBox?;
    final screen = MediaQuery.sizeOf(context);
    final menuWidth = (screen.width - Gap.xxl).clamp(180.0, 240.0);
    if (box != null && box.hasSize) {
      final origin = box.localToGlobal(Offset.zero);
      final rect = origin & box.size;
      var left = rect.left;
      _fromRight = left + menuWidth > screen.width - 8;
      if (_fromRight) left = rect.right - menuWidth;
      _menuLeft = left.clamp(
        8.0,
        (screen.width - menuWidth - 8).clamp(8.0, double.infinity),
      );
      final below = rect.bottom + 4;
      final maxHeight = (screen.height * 0.6).clamp(160.0, 380.0);
      _menuTop = below + maxHeight > screen.height - 8
          ? (rect.top - 4 - maxHeight).clamp(
              8.0,
              (screen.height - 88).clamp(8.0, double.infinity),
            )
          : below;
    }
    setState(() => _open = true);
    _portal.show();
    _anim.forward(from: 0);
  }

  void _hide() {
    if (!_open) return;
    setState(() => _open = false);
    _anim.reverse().whenComplete(() {
      if (!_open && mounted) _portal.hide();
    });
  }

  void _select(T value) {
    _hide();
    widget.onSelected(value);
  }

  void _footer() {
    _hide();
    widget.onFooterSelected?.call();
  }

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final fg = widget.active ? c.onSecondaryContainer : c.onSurface;
    final base = widget.active
        ? c.secondaryContainer
        : HolyGlass.fill(
            context,
            base: c.surfaceContainerHigh,
            variant: HolyGlassVariant.control,
          );
    final chipShape = MiuixSquircleBorder(
      cornerRadius: Radii.md,
      side: BorderSide(
        color: HolyGlass.rimColor(context, strong: widget.active),
        width: .9,
      ),
    );
    final entries = widget.options.entries.toList(growable: false);
    final chip = Semantics(
      button: true,
      expanded: _open,
      label: widget.label,
      onTap: _show,
      excludeSemantics: true,
      child: ConstrainedBox(
        constraints: BoxConstraints(minHeight: 48, maxWidth: widget.maxWidth),
        child: Center(
          widthFactor: 1,
          child: MiuixPressable(
            onPressed: _show,
            borderRadius: Radii.medium,
            child: AnimatedContainer(
              duration: Motion.of(context, Motion.short),
              curve: Motion.emphasized,
              constraints: const BoxConstraints(minHeight: 36),
              padding: const EdgeInsetsDirectional.only(
                start: Gap.m + 2,
                end: Gap.s,
              ),
              decoration: ShapeDecoration(
                gradient: HolyGlass.sheenGradient(
                  context,
                  base: base,
                  selected: widget.active,
                ),
                shape: chipShape,
              ),
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Flexible(
                    child: SelectionContainer.disabled(
                      child: Text(
                        widget.label,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: context.text.labelLarge?.copyWith(
                          color: fg,
                          fontWeight: widget.active
                              ? FontWeight.w600
                              : FontWeight.w500,
                        ),
                      ),
                    ),
                  ),
                  Icon(Icons.arrow_drop_down_rounded, size: 22, color: fg),
                ],
              ),
            ),
          ),
        ),
      ),
    );

    return PopScope(
      canPop: !_open,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop && _open) _hide();
      },
      child: OverlayPortal.targetsRootOverlay(
        controller: _portal,
        overlayChildBuilder: (overlayContext) =>
            _buildOverlay(overlayContext, entries),
        child: KeyedSubtree(key: _anchorKey, child: chip),
      ),
    );
  }

  Widget _buildOverlay(
    BuildContext overlayContext,
    List<MapEntry<T, String>> entries,
  ) {
    return Stack(
      children: [
        // 透明点击屏障：拦截外部点击并关闭菜单，不做全屏遮罩动画。
        Positioned.fill(
          child: GestureDetector(
            behavior: HitTestBehavior.opaque,
            onTap: _hide,
          ),
        ),
        Positioned(
          left: _menuLeft,
          top: _menuTop,
          child: AnimatedBuilder(
            animation: _anim,
            child: _menu(overlayContext, entries),
            builder: (context, child) {
              final t = Motion.emphasized.transform(
                _anim.value.clamp(0.0, 1.0),
              );
              // Scale/slide only: an Opacity above BackdropFilter forced a
              // full-layer saveLayer every animation frame.
              return Transform.translate(
                offset: Offset(0, 4 * (1 - t)),
                child: Transform.scale(
                  scale: 0.97 + 0.03 * t,
                  alignment: _fromRight
                      ? Alignment.topRight
                      : Alignment.topLeft,
                  child: child,
                ),
              );
            },
          ),
        ),
      ],
    );
  }

  Widget _menu(BuildContext context, List<MapEntry<T, String>> entries) {
    final c = context.colors;
    final width = (MediaQuery.sizeOf(context).width - Gap.xxl).clamp(
      180.0,
      240.0,
    );
    final maxHeight = (MediaQuery.sizeOf(context).height * 0.6).clamp(
      160.0,
      380.0,
    );
    return SizedBox(
      width: width,
      child: ConstrainedBox(
        constraints: BoxConstraints(maxHeight: maxHeight),
        child: HolyGlassSurface(
          variant: HolyGlassVariant.overlay,
          shape: const MiuixSquircleBorder(cornerRadius: 20),
          fillColor: c.surfaceContainer,
          liveBlur: true,
          blurSigma: 27,
          shadows: true,
          clip: true,
          child: Material(
            type: MaterialType.transparency,
            child: SingleChildScrollView(
              padding: const EdgeInsets.all(Gap.xs),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  for (final entry in entries)
                    _option(context, entry.key, entry.value),
                  if (widget.footerLabel != null) ...[
                    Padding(
                      padding: const EdgeInsets.symmetric(
                        horizontal: Gap.s,
                        vertical: Gap.xs,
                      ),
                      child: Divider(
                        height: 1,
                        thickness: .75,
                        color: c.outlineVariant,
                      ),
                    ),
                    _footerOption(context),
                  ],
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _option(BuildContext context, T value, String label) {
    final c = context.colors;
    final selected = widget.selected == value;
    return Padding(
      padding: const EdgeInsets.only(bottom: 1),
      child: MiuixPressable(
        onPressed: () => _select(value),
        borderRadius: Radii.small,
        child: Semantics(
          selected: selected,
          button: true,
          label: label,
          onTap: () => _select(value),
          excludeSemantics: true,
          child: AnimatedContainer(
            duration: Motion.of(context, Motion.short),
            constraints: const BoxConstraints(minHeight: 44),
            padding: const EdgeInsets.symmetric(
              horizontal: Gap.m,
              vertical: Gap.s,
            ),
            decoration: ShapeDecoration(
              color: selected ? c.secondaryContainer : Colors.transparent,
              shape: const MiuixSquircleBorder(cornerRadius: Radii.sm),
            ),
            child: Row(
              children: [
                Expanded(
                  child: Text(
                    label,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: context.text.bodyLarge?.copyWith(
                      color: selected ? c.onSecondaryContainer : c.onSurface,
                      fontWeight: selected ? FontWeight.w600 : FontWeight.w400,
                    ),
                  ),
                ),
                if (selected) ...[
                  const SizedBox(width: Gap.s),
                  Icon(Icons.check_rounded, size: 18, color: c.primary),
                ],
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _footerOption(BuildContext context) {
    final c = context.colors;
    return MiuixPressable(
      onPressed: _footer,
      borderRadius: Radii.small,
      child: ConstrainedBox(
        constraints: const BoxConstraints(minHeight: 44),
        child: Padding(
          padding: const EdgeInsets.symmetric(
            horizontal: Gap.m,
            vertical: Gap.s,
          ),
          child: Row(
            children: [
              Icon(Icons.add_rounded, size: 20, color: c.primary),
              const SizedBox(width: Gap.s),
              Expanded(
                child: Text(
                  widget.footerLabel!,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: context.text.bodyLarge?.copyWith(
                    color: c.primary,
                    fontWeight: FontWeight.w500,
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
