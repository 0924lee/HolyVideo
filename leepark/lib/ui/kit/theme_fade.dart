import 'package:flutter/material.dart';

import 'tokens.dart';

/// 主题明暗切换时用上一帧表面色做短时遮罩淡出，减轻整树闪白 / 闪黑。
class ThemeSwitchFade extends StatefulWidget {
  const ThemeSwitchFade({
    super.key,
    required this.brightness,
    required this.surface,
    required this.child,
  });

  final Brightness brightness;
  final Color surface;
  final Widget child;

  @override
  State<ThemeSwitchFade> createState() => _ThemeSwitchFadeState();
}

class _ThemeSwitchFadeState extends State<ThemeSwitchFade>
    with SingleTickerProviderStateMixin {
  late final AnimationController _fade = AnimationController(
    vsync: this,
    duration: Motion.medium,
  );
  Color? _veil;

  @override
  void didUpdateWidget(covariant ThemeSwitchFade oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.brightness != widget.brightness) {
      _veil = oldWidget.surface;
      final mq = MediaQuery.maybeOf(context);
      if (mq?.disableAnimations == true) {
        _veil = null;
        return;
      }
      _fade
        ..removeStatusListener(_onStatus)
        ..addStatusListener(_onStatus)
        ..forward(from: 0);
    }
  }

  void _onStatus(AnimationStatus status) {
    if (status == AnimationStatus.completed && mounted) {
      setState(() => _veil = null);
    }
  }

  @override
  void dispose() {
    _fade.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final veil = _veil;
    return Stack(
      fit: StackFit.expand,
      children: [
        widget.child,
        if (veil != null)
          IgnorePointer(
            child: FadeTransition(
              opacity: Tween<double>(begin: 1, end: 0).animate(
                CurvedAnimation(parent: _fade, curve: Motion.emphasized),
              ),
              child: ColoredBox(color: veil),
            ),
          ),
      ],
    );
  }
}
