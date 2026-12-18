import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';

import 'catalog_wash.dart';
import 'live_glass_scope.dart';
import 'page_activity.dart';
import 'tokens.dart';

/// Horizontal page switcher matching HolyVideo's catalog slide pace.
///
/// All pages stay mounted in stable keyed slots so their state, scroll offsets
/// and controllers survive switches. Only the incoming and outgoing layers are
/// painted during the transition; both receive a cheap opaque wash replica so
/// transparent pages never bleed into each other while sliding.
class ParkPageSwitcher extends StatefulWidget {
  const ParkPageSwitcher({
    super.key,
    required this.index,
    required this.children,
    this.duration = const Duration(milliseconds: 528),
    this.outgoingFactor = 0.28,
  });

  final int index;
  final List<Widget> children;
  final Duration duration;

  /// How far the outgoing page trails behind (fraction of its width).
  final double outgoingFactor;

  @override
  State<ParkPageSwitcher> createState() => _ParkPageSwitcherState();
}

const _parkSwitchCurve = Cubic(0.22, 1, 0.36, 1);

class _ParkPageSwitcherState extends State<ParkPageSwitcher>
    with SingleTickerProviderStateMixin {
  late final AnimationController _controller;
  int? _from;
  int? _to;
  double _direction = 1;

  @override
  void initState() {
    super.initState();
    _controller = AnimationController(vsync: this, duration: widget.duration)
      ..addStatusListener(_onStatus);
  }

  void _onStatus(AnimationStatus status) {
    if (status == AnimationStatus.completed &&
        mounted &&
        (_from != null || _to != null)) {
      setState(() {
        _from = null;
        _to = null;
      });
    }
  }

  @override
  void didUpdateWidget(covariant ParkPageSwitcher oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.duration != widget.duration) {
      _controller.duration = widget.duration;
    }
    if (oldWidget.index == widget.index) return;
    if (widget.children.length < 2 ||
        (MediaQuery.maybeDisableAnimationsOf(context) ?? false)) {
      _controller.stop();
      _controller.value = 0;
      _from = null;
      _to = null;
      return;
    }
    _from = oldWidget.index;
    _to = widget.index;
    _direction = widget.index > oldWidget.index ? 1.0 : -1.0;
    _controller.duration = widget.duration;
    _controller.forward(from: 0);
  }

  @override
  void dispose() {
    _controller.removeStatusListener(_onStatus);
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final from = _from;
    final to = _to;
    final animating = from != null && to != null && from != to;
    final active = widget.index;
    final indices = [for (var i = 0; i < widget.children.length; i++) i];
    if (animating) {
      // Paint the incoming page above the outgoing one while preserving state
      // through stable ValueKeys.
      indices.remove(to);
      indices.add(to);
    }
    return LiveGlassScope(
      // 切页过程中暂停卡片实时玻璃采样，只保留轻量玻璃底，避免两层页面
      // 同时每帧重绘多组 MiuixGlassPanel shader 造成掉帧。
      paused: animating,
      child: Stack(
        fit: StackFit.expand,
        children: [
          for (final i in indices)
            _ParkSwitchLayer(
              key: ValueKey<int>(i),
              visible: animating ? (i == from || i == to) : i == active,
              interactive: i == active,
              // The root CatalogWashHost sits underneath the stack, so the
              // outgoing page already shows the same wash; only the incoming
              // layer needs an opaque replica while sliding over it.
              showReplica: animating && i == to,
              animation: animating && (i == from || i == to)
                  ? _controller
                  : null,
              incoming: i == to,
              direction: _direction,
              outgoingFactor: widget.outgoingFactor,
              child: widget.children[i],
            ),
        ],
      ),
    );
  }
}

class _ParkSwitchLayer extends StatelessWidget {
  const _ParkSwitchLayer({
    super.key,
    required this.visible,
    required this.interactive,
    required this.showReplica,
    required this.animation,
    required this.incoming,
    required this.direction,
    required this.outgoingFactor,
    required this.child,
  });

  final bool visible;
  final bool interactive;
  final bool showReplica;
  final Animation<double>? animation;
  final bool incoming;
  final double direction;
  final double outgoingFactor;
  final Widget child;

  Offset _translation() {
    final target = animation;
    if (target == null) return Offset.zero;
    final t = _parkSwitchCurve.transform(target.value.clamp(0.0, 1.0));
    return incoming
        ? Offset(direction * (1 - t), 0)
        : Offset(-direction * outgoingFactor * t, 0);
  }

  @override
  Widget build(BuildContext context) {
    final content = RepaintBoundary(
      child: Stack(
        fit: StackFit.expand,
        children: [
          Positioned.fill(
            child: IgnorePointer(
              child: Visibility(
                visible: showReplica,
                maintainState: false,
                child: const CatalogWashReplica(),
              ),
            ),
          ),
          child,
        ],
      ),
    );
    final animated = animation;
    final Widget translated = AnimatedBuilder(
      animation: animated ?? const AlwaysStoppedAnimation<double>(0),
      child: content,
      builder: (context, child) =>
          FractionalTranslation(translation: _translation(), child: child),
    );
    return Offstage(
      offstage: !visible,
      child: IgnorePointer(
        ignoring: !interactive,
        child: ExcludeSemantics(
          excluding: !visible,
          child: TickerMode(
            enabled: interactive,
            child: PageActivityScope(
              enabled: interactive,
              child: HeroMode(enabled: interactive, child: translated),
            ),
          ),
        ),
      ),
    );
  }
}

/// Small entry animation for content that swaps in place (for example a
/// discovery category replacing the landing page). It animates only the new
/// content; there is no overlapping outgoing layer.
class ParkReveal extends StatefulWidget {
  const ParkReveal({
    super.key,
    required this.identity,
    required this.child,
    this.offset = const Offset(0, 0.018),
    this.duration = const Duration(milliseconds: 220),
  });

  final Object identity;
  final Widget child;
  final Offset offset;
  final Duration duration;

  @override
  State<ParkReveal> createState() => _ParkRevealState();
}

class _ParkRevealState extends State<ParkReveal>
    with SingleTickerProviderStateMixin {
  late final AnimationController _controller;

  @override
  void initState() {
    super.initState();
    _controller = AnimationController(vsync: this, duration: widget.duration)
      ..value = 1
      ..addStatusListener(_statusChanged);
  }

  void _statusChanged(AnimationStatus status) {
    if (status != AnimationStatus.completed) return;
    if (SchedulerBinding.instance.schedulerPhase ==
        SchedulerPhase.persistentCallbacks) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) setState(() {});
      });
    } else if (mounted) {
      setState(() {});
    }
  }

  @override
  void didUpdateWidget(covariant ParkReveal oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.duration != widget.duration) {
      _controller.duration = widget.duration;
    }
    if (oldWidget.identity == widget.identity) return;
    if (MediaQuery.maybeDisableAnimationsOf(context) ?? false) {
      _controller.value = 1;
      return;
    }
    _controller.forward(from: 0);
  }

  @override
  void dispose() {
    _controller.removeStatusListener(_statusChanged);
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    if (MediaQuery.maybeDisableAnimationsOf(context) ?? false) {
      return widget.child;
    }
    final curved = _controller.drive(CurveTween(curve: Motion.emphasized));
    // Slide only: wrapping the new page in FadeTransition forced a full-page
    // Opacity saveLayer on top of its first-frame mount. The light offset
    // keeps the swap readable without that extra compositing pass.
    return LiveGlassScope(
      paused: _controller.isAnimating,
      child: SlideTransition(
        position: Tween<Offset>(
          begin: widget.offset,
          end: Offset.zero,
        ).animate(curved),
        child: RepaintBoundary(child: widget.child),
      ),
    );
  }
}
