import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../theme.dart';
import 'tokens.dart';

/// 轨道内滑动粘滞的分段选择；选中指示器滑动，而不是硬切背景。
class StickySegmented<T> extends StatefulWidget {
  const StickySegmented({
    super.key,
    required this.values,
    required this.value,
    required this.labelOf,
    required this.onChanged,
    this.expanded = false,
  });

  final List<T> values;
  final T value;
  final String Function(T value) labelOf;
  final ValueChanged<T> onChanged;

  /// true 时均分整行宽度（外观主题）；false 时按内容宽度（发现分类）。
  final bool expanded;

  @override
  State<StickySegmented<T>> createState() => _StickySegmentedState<T>();
}

class _StickySegmentedState<T> extends State<StickySegmented<T>> {
  final _keys = <GlobalKey>[];
  double _left = 0;
  double _width = 0;
  bool _ready = false;

  @override
  void initState() {
    super.initState();
    _syncKeys();
    WidgetsBinding.instance.addPostFrameCallback((_) => _measure());
  }

  @override
  void didUpdateWidget(covariant StickySegmented<T> oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.values.length != widget.values.length) _syncKeys();
    if (oldWidget.value != widget.value ||
        oldWidget.values.length != widget.values.length) {
      WidgetsBinding.instance.addPostFrameCallback((_) => _measure());
    }
  }

  void _syncKeys() {
    _keys
      ..clear()
      ..addAll(List.generate(widget.values.length, (_) => GlobalKey()));
  }

  void _measure() {
    if (!mounted || widget.values.isEmpty || _keys.isEmpty) return;
    final index = widget.values
        .indexOf(widget.value)
        .clamp(0, _keys.length - 1);
    final box = _keys[index].currentContext?.findRenderObject() as RenderBox?;
    final parent = context.findRenderObject() as RenderBox?;
    if (box == null || parent == null || !box.hasSize || !parent.hasSize) {
      return;
    }
    final offset = box.localToGlobal(Offset.zero, ancestor: parent);
    setState(() {
      _left = offset.dx;
      _width = box.size.width;
      _ready = true;
    });
  }

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final track = c.surfaceContainerLow;
    final thumb = c.secondaryContainer;
    final reduce = MediaQuery.disableAnimationsOf(context);
    final duration = reduce ? Duration.zero : Motion.medium;

    final row = Row(
      mainAxisSize: widget.expanded ? MainAxisSize.max : MainAxisSize.min,
      children: [
        for (var i = 0; i < widget.values.length; i++)
          KeyedSubtree(
            key: _keys[i],
            child: _SegmentLabel(
              expanded: widget.expanded,
              selected: widget.values[i] == widget.value,
              label: widget.labelOf(widget.values[i]),
              onTap: () {
                if (widget.values[i] == widget.value) return;
                HapticFeedback.selectionClick();
                widget.onChanged(widget.values[i]);
              },
            ),
          ),
      ],
    );

    return Material(
      color: track,
      shape: Radii.superellipseSmall,
      clipBehavior: Clip.antiAlias,
      child: Stack(
        children: [
          if (_ready && _width > 0)
            AnimatedPositioned(
              duration: duration,
              curve: Motion.springIn,
              left: _left,
              top: 2,
              bottom: 2,
              width: _width,
              child: Material(
                color: thumb,
                shape: Radii.superellipse(
                  const BorderRadius.all(Radius.circular(Radii.sm - 2)),
                ),
              ),
            ),
          row,
        ],
      ),
    );
  }
}

class _SegmentLabel extends StatelessWidget {
  const _SegmentLabel({
    required this.label,
    required this.selected,
    required this.onTap,
    required this.expanded,
  });

  final String label;
  final bool selected;
  final VoidCallback onTap;
  final bool expanded;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final child = ConstrainedBox(
      constraints: const BoxConstraints(minHeight: 40, minWidth: 48),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: Gap.l),
        child: Center(
          child: Text(
            label,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: context.text.labelLarge?.copyWith(
              color: selected ? c.onSecondaryContainer : c.onSurfaceVariant,
              fontWeight: selected ? FontWeight.w600 : FontWeight.w500,
            ),
          ),
        ),
      ),
    );
    final ink = Material(
      type: MaterialType.transparency,
      child: InkWell(
        onTap: onTap,
        borderRadius: Radii.small,
        child: child,
      ),
    );
    return expanded ? Expanded(child: ink) : ink;
  }
}
