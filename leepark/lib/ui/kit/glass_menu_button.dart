import 'dart:math' as math;

import 'package:flutter/material.dart';

import '../miuix/miuix.dart';
import '../theme.dart';
import 'glass.dart';
import 'selection_menu.dart';
import 'tokens.dart';

/// Lightweight anchored glass menu replacing Material's opaque [PopupMenuButton].
///
/// Accepts the same itemBuilder shape (`PopupMenuItem`,
/// `SelectionPopupMenuItem`, `CheckedPopupMenuItem`) so call sites keep their
/// existing items while the menu itself uses the real-time glass overlay.
class GlassMenuButton<T> extends StatefulWidget {
  const GlassMenuButton({
    super.key,
    required this.itemBuilder,
    required this.onSelected,
    this.onCanceled,
    this.onOpened,
    this.tooltip,
    this.icon,
    this.iconColor,
    this.child,
    this.enabled = true,
    this.padding,
    this.style,
    this.popUpAnimationStyle,
    this.position,
    this.initialValue,
  });

  final PopupMenuItemBuilder<T> itemBuilder;
  final PopupMenuItemSelected<T> onSelected;
  final PopupMenuCanceled? onCanceled;
  final VoidCallback? onOpened;
  final String? tooltip;
  final Widget? icon;
  final Color? iconColor;
  final Widget? child;
  final bool enabled;
  final EdgeInsetsGeometry? padding;
  final ButtonStyle? style;
  final AnimationStyle? popUpAnimationStyle;
  final PopupMenuPosition? position;
  final T? initialValue;

  @override
  State<GlassMenuButton<T>> createState() => _GlassMenuButtonState<T>();
}

class _GlassMenuButtonState<T> extends State<GlassMenuButton<T>>
    with SingleTickerProviderStateMixin {
  final OverlayPortalController _portal = OverlayPortalController();
  final GlobalKey _anchorKey = GlobalKey();
  late final AnimationController _anim;
  bool _open = false;
  bool _fromRight = false;
  double _menuLeft = 0;
  double _menuTop = 0;
  bool _openedAbove = false;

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
    if (!widget.enabled || _open) return;
    final box = _anchorKey.currentContext?.findRenderObject() as RenderBox?;
    final screen = MediaQuery.sizeOf(context);
    final menuWidth = math.min(280.0, screen.width - 32);
    if (box != null && box.hasSize) {
      final origin = box.localToGlobal(Offset.zero);
      final rect = origin & box.size;
      final preferRight = widget.position != PopupMenuPosition.under;
      var left = preferRight ? rect.right - menuWidth : rect.left;
      _fromRight =
          left + menuWidth > screen.width - 12 ||
          (preferRight && rect.left + menuWidth > screen.width - 12);
      if (left + menuWidth > screen.width - 12) {
        left = rect.right - menuWidth;
      }
      if (left < 12) left = 12;
      _menuLeft = left;
      const estimatedHeight = 240.0;
      final below = rect.bottom + 6;
      _openedAbove = below + estimatedHeight > screen.height - 12;
      if (_openedAbove) {
        _menuTop = math.max(12, rect.top - 6 - estimatedHeight);
      } else {
        _menuTop = below;
      }
    }
    setState(() => _open = true);
    _portal.show();
    widget.onOpened?.call();
    _anim.forward(from: 0);
  }

  void _hide({bool cancelled = false}) {
    if (!_open) return;
    setState(() => _open = false);
    _anim.reverse().whenComplete(() {
      if (!_open && mounted) _portal.hide();
    });
    if (cancelled) widget.onCanceled?.call();
  }

  void _selectValue(T value) {
    _hide();
    widget.onSelected(value);
  }

  @override
  Widget build(BuildContext context) {
    final Widget trigger;
    if (widget.child != null) {
      trigger = GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: widget.enabled ? _show : null,
        child: widget.child,
      );
    } else {
      trigger = IconButton(
        tooltip: widget.tooltip,
        onPressed: widget.enabled ? _show : null,
        icon: widget.icon ?? const Icon(Icons.more_vert),
        color: widget.iconColor,
        padding: widget.padding,
        style: widget.style,
      );
    }
    return PopScope(
      canPop: !_open,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop && _open) _hide(cancelled: true);
      },
      child: OverlayPortal.targetsRootOverlay(
        controller: _portal,
        overlayChildBuilder: _overlay,
        child: KeyedSubtree(key: _anchorKey, child: trigger),
      ),
    );
  }

  Widget _overlay(BuildContext overlayContext) {
    final entries = widget.itemBuilder(overlayContext);
    return Stack(
      children: [
        Positioned.fill(
          child: GestureDetector(
            behavior: HitTestBehavior.opaque,
            onTap: () => _hide(cancelled: true),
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
              return Transform.translate(
                offset: Offset(0, (_openedAbove ? 4 : -4) * (1 - t)),
                child: Transform.scale(
                  scale: 0.97 + 0.03 * t,
                  alignment: _originAlignment,
                  child: child,
                ),
              );
            },
          ),
        ),
      ],
    );
  }

  Alignment get _originAlignment {
    final x = _fromRight ? 1.0 : -1.0;
    final y = _openedAbove ? 1.0 : -1.0;
    return Alignment(x, y);
  }

  Widget _menu(BuildContext context, List<PopupMenuEntry<T>> entries) {
    final c = context.colors;
    final screen = MediaQuery.sizeOf(context);
    final width = math.min(280.0, screen.width - 32);
    final maxHeight = math.min(416.0, screen.height * 0.6);
    final rows = <Widget>[];
    for (final entry in entries) {
      if (entry is PopupMenuItem<T>) {
        final selected = entry is SelectionPopupMenuItem<T>
            ? entry.selected
            : entry is CheckedPopupMenuItem<T>
            ? entry.checked
            : false;
        final showCheck = entry is CheckedPopupMenuItem<T>;
        final child = entry.child;
        rows.add(
          _menuRow(
            context,
            value: entry.value,
            enabled: entry.enabled,
            selected: selected,
            showCheck: showCheck,
            minHeight: entry.height,
            padding:
                entry.padding ??
                const EdgeInsets.symmetric(horizontal: Gap.m, vertical: Gap.s),
            onTap: entry.onTap,
            child: child ?? const SizedBox.shrink(),
          ),
        );
      } else if (entry is PopupMenuDivider) {
        rows.add(
          Padding(
            padding: const EdgeInsets.symmetric(
              horizontal: Gap.s,
              vertical: Gap.xs,
            ),
            child: Divider(height: 1, thickness: .75, color: c.outlineVariant),
          ),
        );
      }
    }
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
              padding: const EdgeInsets.symmetric(vertical: Gap.xs + 2),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: rows,
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _menuRow(
    BuildContext context, {
    required T? value,
    required bool enabled,
    required bool selected,
    required bool showCheck,
    required double minHeight,
    required EdgeInsetsGeometry padding,
    required VoidCallback? onTap,
    required Widget child,
  }) {
    final c = context.colors;
    final fg = !enabled
        ? c.onSurface.withValues(alpha: .38)
        : (selected && showCheck ? c.onSecondaryContainer : c.onSurface);
    final content = ConstrainedBox(
      constraints: BoxConstraints(minHeight: minHeight),
      child: Padding(
        padding: padding,
        child: Row(
          children: [
            Expanded(
              child: DefaultTextStyle.merge(
                style: context.text.bodyLarge?.copyWith(color: fg),
                child: IconTheme.merge(
                  data: IconThemeData(color: fg, size: 22),
                  child: child,
                ),
              ),
            ),
            if (showCheck && selected) ...[
              const SizedBox(width: Gap.s),
              Icon(Icons.check_rounded, size: 18, color: c.primary),
            ],
          ],
        ),
      ),
    );
    return Semantics(
      button: true,
      enabled: enabled,
      selected: selected,
      child: Material(
        color: selected ? c.secondaryContainer : Colors.transparent,
        shape: const MiuixSquircleBorder(cornerRadius: Radii.sm),
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onTap: enabled
              ? () {
                  onTap?.call();
                  if (value != null) _selectValue(value);
                }
              : null,
          child: content,
        ),
      ),
    );
  }
}
