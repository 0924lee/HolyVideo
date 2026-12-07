import 'package:flutter/material.dart';

import '../../images/image_store.dart';
import '../../images/image_tasks.dart';

/// 把滚动通知接到封面调度：滑动中只放行可见优先级。
class ImageScrollBinder extends StatelessWidget {
  const ImageScrollBinder({super.key, required this.child});
  final Widget child;

  @override
  Widget build(BuildContext context) {
    return NotificationListener<ScrollNotification>(
      onNotification: (notification) {
        if (notification.depth != 0) return false;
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
