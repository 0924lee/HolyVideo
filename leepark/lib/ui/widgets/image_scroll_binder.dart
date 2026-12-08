import 'package:flutter/material.dart';

import '../../images/image_store.dart';
import '../../images/image_tasks.dart';

/// 把滚动通知接到封面调度：滑动中只放行可见优先级。
///
/// [allDepths] 为 true 时（建议挂在 MaterialApp 根部）收集任意深度的滚动，
/// 覆盖信息流、货架、TabBarView 横向切分类等子 binder 收不到的冒泡场景。
class ImageScrollBinder extends StatelessWidget {
  const ImageScrollBinder({
    super.key,
    required this.child,
    this.allDepths = false,
  });
  final Widget child;

  /// 根级监听时打开：不要求 notification.depth == 0。
  final bool allDepths;

  @override
  Widget build(BuildContext context) {
    return NotificationListener<ScrollNotification>(
      onNotification: (notification) {
        if (!allDepths && notification.depth != 0) return false;
        if (notification is ScrollStartNotification) {
          ImageScrollPressure.enter();
        } else if (notification is ScrollEndNotification) {
          ImageScrollPressure.leave();
          ImageStore.instance.refreshPriorities();
        }
        return false;
      },
      child: child,
    );
  }
}
