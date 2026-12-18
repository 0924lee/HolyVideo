import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../core/app_log.dart';
import '../core/content_scope.dart';
import '../core/localization.dart';
import '../core/settings.dart';
import '../core/work_scheduler.dart';
import '../engine/platform_bridge.dart';
import '../library/backup.dart';
import '../library/updater.dart';
import '../subscriptions/updater.dart';
import 'discovery_navigation.dart';
import 'history/history_page.dart';
import 'home/home_page.dart';
import 'kit/kit.dart';
import 'library/downloads_page.dart';
import 'library/shelf_components.dart';
import 'library/shelf_page.dart';
import 'nav.dart';
import 'onboarding/onboarding_page.dart';
import 'settings/settings_page.dart';
import 'subscriptions/subscription_updates_page.dart';
import 'theme.dart';
import 'updates/startup_update_check.dart';
import 'widgets/content_translation.dart';

/// Root navigation: 发现 / 收藏 / 下载 / 我的.
class Shell extends StatefulWidget {
  const Shell({super.key});

  @override
  State<Shell> createState() => _ShellState();
}

class _ShellState extends State<Shell> {
  static const _shelfTab = 1;
  static const _downloadsTab = 2;
  static const _tabCount = 4;
  static const _progressNotification = 1001;
  static const _resultNotification = 1002;

  final _downloads = GlobalKey<DownloadsPageState>();
  int _index = 0;
  final _visited = <int>{0};
  final _discovery = ValueNotifier(const DiscoveryDestination.all());
  final _shelf = ValueNotifier(ShelfSegment.favorites);
  DateTime? _lastBack;
  late final AppLifecycleListener _lifecycle;
  StreamSubscription<String>? _taps;
  StreamSubscription<void>? _subscriptionWakes;

  // Keep one widget instance per tab so switching tabs updates the active
  // markers without rebuilding every visited page.
  late final HomePage _homePage = HomePage(
    destination: _discovery,
    onOpenHistory: _openHistory,
  );
  late final ShelfPage _shelfPage = ShelfPage(
    segment: _shelf,
    unseenUpdates: _unseenUpdates,
  );
  late final DownloadsPage _downloadsPage = DownloadsPage(key: _downloads);
  static const SettingsPage _settingsPage = SettingsPage();

  void _openHistory(ContentScope scope) {
    if (mounted) Nav.push(context, HistoryPage(scope: scope));
  }

  /// New chapters found since the updates segment was last opened (badge).
  final _unseenUpdates = ValueNotifier(0);

  @override
  void initState() {
    super.initState();
    unawaited(PlatformBridge.watchBarRegion());
    if (AppLog.startupDebugNotice) {
      AppLog.startupDebugNotice = false;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) {
          showDialog<void>(
            context: context,
            builder: (context) => AlertDialog(
              title: Text(tr('已开启 debug 模式')),
              content: Text(tr('本次运行将记录详细诊断信息，退出后自动关闭。')),
              actions: [
                TextButton(
                  onPressed: () => Navigator.pop(context),
                  child: Text(tr('确定')),
                ),
              ],
            ),
          );
        }
      });
    }
    _lifecycle = AppLifecycleListener(onResume: _onResume);
    final updater = LibraryUpdater.instance;
    updater.onProgress = _notifyProgress;
    updater.onFinished.add(_onUpdateFinished);
    _shelf.addListener(_shelfChanged);
    _taps = PlatformBridge.notificationTaps.listen(_onNotificationTap);
    PlatformBridge.takeLaunchPayload().then((p) {
      if (p != null) _onNotificationTap(p);
    });
    WorkScheduler.instance.scheduleBackground(
      'library-auto-update',
      updater.autoUpdateIfDue,
      delay: const Duration(seconds: 4),
    );
    _subscriptionWakes = PlatformBridge.subscriptionWakes.listen(
      (_) => WorkScheduler.instance.scheduleBackground(
        'subscription-wake',
        () => SubscriptionUpdater.instance.run(),
        delay: const Duration(seconds: 1),
      ),
    );
    WorkScheduler.instance.scheduleBackground('subscription-start', () async {
      if (mounted) SubscriptionUpdater.instance.start();
    }, delay: const Duration(seconds: 6));
  }

  @override
  void dispose() {
    _discovery.dispose();
    _shelf.dispose();
    _unseenUpdates.dispose();
    _lifecycle.dispose();
    _taps?.cancel();
    _subscriptionWakes?.cancel();
    LibraryUpdater.instance.onFinished.remove(_onUpdateFinished);
    LibraryUpdater.instance.onProgress = null;
    SubscriptionUpdater.instance.stop();
    super.dispose();
  }

  void _onResume() {
    WorkScheduler.instance.scheduleBackground(
      'library-auto-update',
      LibraryUpdater.instance.autoUpdateIfDue,
      delay: const Duration(seconds: 2),
    );
    WorkScheduler.instance.scheduleBackground('auto-backup', () async {
      await BackupService.instance.autoBackupIfDue();
    }, delay: const Duration(seconds: 3));
    WorkScheduler.instance.scheduleBackground(
      'subscription-resume',
      () => SubscriptionUpdater.instance.run(),
      delay: const Duration(seconds: 4),
    );
  }

  bool get _updatesVisible =>
      _index == _shelfTab && _shelf.value == ShelfSegment.updates;

  void _shelfChanged() {
    if (_updatesVisible) _unseenUpdates.value = 0;
  }

  void _popToShellRoot() {
    final navigator = Navigator.maybeOf(context);
    navigator?.popUntil((route) => route.isFirst);
  }

  void _openUpdates() {
    _shelf.value = ShelfSegment.updates;
    _select(_shelfTab);
    _popToShellRoot();
  }

  Future<void> _openDiscovery(DiscoveryDestination destination) async {
    if (!mounted) return;
    _discovery.value = destination;
    _select(0);
    _popToShellRoot();
  }

  void _onNotificationTap(String payload) {
    if (!mounted) return;
    if (payload == 'updates') {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) _openUpdates();
      });
      WidgetsBinding.instance.ensureVisualUpdate();
    }
    if (payload == 'subscriptions' && mounted) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) Nav.push(context, const SubscriptionUpdatesPage());
      });
      WidgetsBinding.instance.ensureVisualUpdate();
    }
  }

  void _notifyProgress(LibraryUpdater u) {
    PlatformBridge.notify(
      id: _progressNotification,
      title: tr('正在检查书库更新'),
      text: '${u.done}/${u.total}${u.current != null ? ' · ${u.current}' : ''}',
      ongoing: true,
      progress: u.done,
      max: u.total,
      channel: 'library_progress',
      channelName: '书库更新进度',
    );
  }

  void _onUpdateFinished(UpdateResult r) {
    PlatformBridge.cancelNotification(_progressNotification);
    if (r.updated.isEmpty) return;
    if (mounted && !_updatesVisible) _unseenUpdates.value += r.newChapters;
    final lines = [
      for (final u in r.updated.take(5))
        '${u.item.title}：${u.chapterTitles.join('、')}',
    ];
    if (r.updated.length > 5) {
      lines.add(tr('等 {value0} 部作品', {'value0': r.updated.length}));
    }
    PlatformBridge.notify(
      id: _resultNotification,
      title: tr('{value0} 部作品有 {value1} 个新章节', {
        'value0': r.updated.length,
        'value1': r.newChapters,
      }),
      text: lines.join('\n'),
      payload: 'updates',
    );
  }

  /// Back on another tab returns to 发现; on 发现 it needs a second press within 2 s to leave,
  /// so a stray back gesture never closes the app mid-browse.
  void _onBack() {
    if (_index == _downloadsTab &&
        _downloads.currentState?.clearSelection() == true) {
      return;
    }
    if (_index != 0) {
      _select(0);
      return;
    }
    if (_discovery.value != const DiscoveryDestination.all()) {
      _discovery.value = const DiscoveryDestination.all();
      _lastBack = null;
      return;
    }
    final now = DateTime.now();
    if (_lastBack != null &&
        now.difference(_lastBack!) < const Duration(seconds: 2)) {
      SystemNavigator.pop();
      return;
    }
    _lastBack = now;
    context.toast(tr('再按一次返回键退出'));
  }

  void _select(int i) {
    _lastBack = null;
    if (i != _index) {
      if (_index == _downloadsTab) _downloads.currentState?.clearSelection();
      HapticFeedback.selectionClick();
    }
    setState(() {
      _index = i;
      _visited.add(i);
    });
    _shelfChanged();
  }

  List<NavigationDestination> _destinations(int unseen) {
    Widget shelfIcon(IconData icon) => Badge(
      isLabelVisible: unseen > 0,
      label: Text('$unseen'),
      child: Icon(icon),
    );
    return [
      NavigationDestination(
        icon: const Icon(Icons.explore_outlined),
        selectedIcon: const Icon(Icons.explore_rounded),
        label: tr('发现'),
      ),
      NavigationDestination(
        icon: shelfIcon(Icons.collections_bookmark_outlined),
        selectedIcon: shelfIcon(Icons.collections_bookmark_rounded),
        label: tr('收藏'),
        tooltip: unseen > 0 ? tr('收藏，{value0} 个新章节', {'value0': unseen}) : null,
      ),
      NavigationDestination(
        icon: const Icon(Icons.download_outlined),
        selectedIcon: const Icon(Icons.download_rounded),
        label: tr('下载'),
      ),
      NavigationDestination(
        icon: const Icon(Icons.person_outline_rounded),
        selectedIcon: const Icon(Icons.person_rounded),
        label: tr('我的'),
      ),
    ];
  }

  Widget _page(int i) => switch (i) {
    0 => _homePage,
    _shelfTab => _shelfPage,
    _downloadsTab => _downloadsPage,
    _ => _settingsPage,
  };

  late final Listenable _adult = AppSettings.instance.watch(const {
    'adultConfirmed',
    'onboarded',
  });

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: _adult,
    builder: (context, _) =>
        AppSettings.instance.adultConfirmed && AppSettings.instance.onboarded
        ? _shell(context)
        : const OnboardingPage(),
  );

  Widget _shell(BuildContext context) {
    // Tabs are built lazily on first visit and then kept alive in stable keyed slots,
    // so toggling incognito or switching tabs keeps every tab's scroll position and state.
    // 壳层 surface 铺满整屏、保持透明：根页面背景由 MaterialApp.builder 中的
    // CatalogWashHost 提供，页面/列表画进悬浮底栏后面供毛玻璃采样。
    const surface = Colors.transparent;
    final pages = Column(
      children: [
        const _IncognitoBanner(),
        Expanded(
          child: _IncognitoInset(
            child: ParkPageSwitcher(
              index: _index,
              children: [
                for (var i = 0; i < _tabCount; i++)
                  _visited.contains(i)
                      ? TranslationPage(
                          active: i == _index,
                          child: ExcludeFocus(
                            excluding: i != _index,
                            child: _page(i),
                          ),
                        )
                      : const SizedBox.shrink(),
              ],
            ),
          ),
        ),
      ],
    );
    // Runtime marker (must not be comment-only — dart2js/AOT drops comments).
    final Widget body = Semantics(
      label: 'leepark-dock-surface-202',
      child: ColoredBox(color: surface, child: pages),
    );
    final scaffold = ValueListenableBuilder<int>(
      valueListenable: _unseenUpdates,
      child: body,
      builder: (context, unseen, pages) => AdaptiveNavigationScaffold(
        destinations: _destinations(unseen),
        selectedIndex: _index,
        onSelected: (index) {
          if (index == 0) {
            _openDiscovery(_discovery.value);
          } else {
            _select(index);
          }
        },
        body: pages!,
      ),
    );
    return DiscoveryNavigation(
      onSelect: _openDiscovery,
      child: StartupUpdateCheck(
        child: PopScope(
          canPop: Theme.of(context).platform != TargetPlatform.android,
          onPopInvokedWithResult: (didPop, _) {
            if (!didPop &&
                Theme.of(context).platform == TargetPlatform.android) {
              _onBack();
            }
          },
          child: SystemNavBoundary(
            sideSafeArea: false,
            extendBodyBehindSystemNav: true,
            child: scaffold,
          ),
        ),
      ),
    );
  }
}

Listenable get _incognito => AppSettings.instance.watch(const {'incognito'});

/// A readable strip at the top while incognito mode is on. It takes the status-bar inset itself;
/// when hidden it has no height.
class _IncognitoBanner extends StatelessWidget {
  const _IncognitoBanner();

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: _incognito,
    builder: (context, _) {
      final s = AppSettings.instance;
      if (!s.incognito) return const SizedBox.shrink();
      final c = context.colors;
      return Material(
        color: c.inverseSurface,
        child: SafeArea(
          bottom: false,
          child: Semantics(
            button: true,
            label: tr('无痕模式已开启，不记录历史与进度。点击关闭'),
            onTap: () => s.incognito = false,
            excludeSemantics: true,
            child: InkWell(
              onTap: () => s.incognito = false,
              child: SelectionContainer.disabled(
                child: Padding(
                  padding: const EdgeInsets.symmetric(
                    horizontal: Gap.page,
                    vertical: Gap.s,
                  ),
                  child: Row(
                    children: [
                      Icon(
                        Icons.visibility_off_outlined,
                        size: 18,
                        color: c.onInverseSurface,
                      ),
                      const SizedBox(width: Gap.s),
                      Expanded(
                        child: Text(
                          tr('无痕模式：不记录历史与进度'),
                          style: context.text.bodyMedium?.copyWith(
                            color: c.onInverseSurface,
                          ),
                        ),
                      ),
                      Text(
                        tr('关闭'),
                        style: context.text.labelLarge?.copyWith(
                          color: c.onInverseSurface,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            ),
          ),
        ),
      );
    },
  );
}

/// Pages below the banner must not add the status-bar inset again.
class _IncognitoInset extends StatelessWidget {
  const _IncognitoInset({required this.child});
  final Widget child;

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: _incognito,
    child: child,
    builder: (context, child) => MediaQuery.removePadding(
      context: context,
      removeTop: AppSettings.instance.incognito,
      child: child!,
    ),
  );
}
