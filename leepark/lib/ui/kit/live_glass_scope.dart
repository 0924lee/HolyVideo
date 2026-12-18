import 'package:flutter/widgets.dart';

/// 页面/内容转场期间暂停高成本的实时模糊采样。
///
/// 嵌套的 scope 会按“任一父级暂停则暂停”合并，因此主壳层切页与页内
/// [ParkReveal] 同时发生时也能保持暂停。当前滚动卡片和控件已恢复 1.7.256
/// 的轻量绘制、不再使用实时玻璃；该 scope 仍供顶栏 `BackdropFilter` 等
/// 仍需要实时模糊的表面在转场期间降级，结束后恢复。
class LiveGlassScope extends StatelessWidget {
  const LiveGlassScope({super.key, required this.paused, required this.child});

  final bool paused;
  final Widget child;

  static bool isPausedOf(BuildContext context) =>
      _LiveGlassScopeData.maybeOf(context)?.paused ?? false;

  @override
  Widget build(BuildContext context) {
    final parentPaused = _LiveGlassScopeData.maybeOf(context)?.paused ?? false;
    return _LiveGlassScopeData(paused: paused || parentPaused, child: child);
  }
}

class _LiveGlassScopeData extends InheritedWidget {
  const _LiveGlassScopeData({required this.paused, required super.child});

  final bool paused;

  static _LiveGlassScopeData? maybeOf(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<_LiveGlassScopeData>();

  @override
  bool updateShouldNotify(_LiveGlassScopeData oldWidget) =>
      paused != oldWidget.paused;
}
