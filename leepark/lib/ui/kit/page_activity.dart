import 'package:flutter/foundation.dart';
import 'package:flutter/scheduler.dart';
import 'package:flutter/widgets.dart';

/// Publishes whether the current page (route or tab layer) is the active,
/// visible target. Pages use this to detach heavy global listeners while they
/// sit below another route or in an inactive shell tab, then refresh once when
/// they become active again.
class PageActivityScope extends StatefulWidget {
  const PageActivityScope({
    super.key,
    this.enabled = true,
    required this.child,
  });

  final bool enabled;
  final Widget child;

  static ValueListenable<bool>? maybeOf(BuildContext context) =>
      context.getInheritedWidgetOfExactType<_PageActivityInherited>()?.notifier;

  static bool isActiveOf(BuildContext context) =>
      maybeOf(context)?.value ?? true;

  @override
  State<PageActivityScope> createState() => _PageActivityScopeState();
}

class _PageActivityScopeState extends State<PageActivityScope> {
  final ValueNotifier<bool> _active = ValueNotifier<bool>(true);

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _sync();
  }

  @override
  void didUpdateWidget(covariant PageActivityScope oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.enabled != widget.enabled) _sync();
  }

  void _sync() {
    final ticker = TickerMode.of(context);
    final route = ModalRoute.of(context);
    final next = widget.enabled && ticker && (route?.isCurrent ?? true);
    if (_active.value != next) _active.value = next;
  }

  @override
  void dispose() {
    _active.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) =>
      _PageActivityInherited(notifier: _active, child: widget.child);
}

class _PageActivityInherited extends InheritedWidget {
  const _PageActivityInherited({required this.notifier, required super.child});

  final ValueListenable<bool> notifier;

  @override
  bool updateShouldNotify(_PageActivityInherited oldWidget) =>
      !identical(notifier, oldWidget.notifier);
}

/// A listenable that never notifies, used to unsubscribe while a page is offscreen.
class IdleListenable implements Listenable {
  const IdleListenable();

  @override
  void addListener(VoidCallback listener) {}

  @override
  void removeListener(VoidCallback listener) {}
}

/// Mixin for page states that need to pause heavy listeners while inactive.
///
/// Subclasses implement [onPageActivityChanged]; the callback fires only on
/// actual active/inactive edges. To read the initial state they can use
/// [pageActive] in `initState`/`didChangeDependencies` (defaults to true).
mixin PageActivityAware<T extends StatefulWidget> on State<T> {
  ValueListenable<bool>? _pageActivity;
  bool _lastActivity = true;

  bool get pageActive => _pageActivity?.value ?? true;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final next = PageActivityScope.maybeOf(context);
    if (identical(next, _pageActivity)) return;
    _pageActivity?.removeListener(_pageActivityChanged);
    _pageActivity = next;
    _pageActivity?.addListener(_pageActivityChanged);
    final active = pageActive;
    if (active != _lastActivity) {
      _lastActivity = active;
      _dispatchActivity(active);
    }
  }

  void _pageActivityChanged() {
    final active = pageActive;
    if (active == _lastActivity) return;
    _lastActivity = active;
    _dispatchActivity(active);
  }

  void _dispatchActivity(bool active) {
    if (SchedulerBinding.instance.schedulerPhase ==
        SchedulerPhase.persistentCallbacks) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted && pageActive == active) onPageActivityChanged(active);
      });
    } else {
      onPageActivityChanged(active);
    }
  }

  /// Called when this page becomes active or inactive. Implementations should
  /// attach/detach listeners and refresh once on activation.
  void onPageActivityChanged(bool active);

  @override
  void dispose() {
    _pageActivity?.removeListener(_pageActivityChanged);
    super.dispose();
  }
}
