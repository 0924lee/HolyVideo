import 'dart:async';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_inappwebview/flutter_inappwebview.dart';
import 'package:path/path.dart' as p;

import 'core/app_lock.dart';
import 'core/app_log.dart';
import 'core/crash_log.dart';
import 'core/host_theme.dart';
import 'core/localization.dart';
import 'core/models.dart';
import 'core/performance_governor.dart';
import 'core/settings.dart';
import 'core/startup.dart';
import 'core/storage.dart';
import 'core/tag_translations.dart';
import 'core/work_scheduler.dart';
import 'data/database.dart';
import 'engine/cookie_store.dart';
import 'engine/http_service.dart';
import 'engine/native_notifications.dart';
import 'engine/platform_bridge.dart';
import 'engine/request_lifecycle.dart';
import 'engine/source_manager.dart';
import 'game/downloads.dart';
import 'images/cover_decoded_cache.dart';
import 'images/image_store.dart';
import 'library/backup.dart';
import 'library/downloads.dart';
import 'library/library.dart';
import 'library/live_recordings.dart';
import 'library/restore_transaction.dart';
import 'library/updater.dart';
import 'novel/reading_notes.dart';
import 'subscriptions/background.dart';
import 'subscriptions/subscription_store.dart';
import 'subscriptions/updater.dart';
import 'tavern/worldbook_terms.dart';
import 'ui/kit/catalog_wash.dart';
import 'ui/kit/fold_viewport.dart';
import 'ui/lock/lock_screen.dart';
import 'ui/miuix/miuix.dart';
import 'ui/nav.dart';
import 'ui/shell.dart';
import 'ui/widgets/image_scroll_binder.dart';
import 'ui/startup/startup_gate.dart';
import 'ui/theme.dart';
import 'ui/widgets/storage_save_notice.dart';

@pragma('vm:entry-point')
Future<void> subscriptionBackgroundMain() => subscriptionBackground();

void main() {
  CrashLog.install();
  runZonedGuarded(_start, (error, stack) => CrashLog.record(error, stack));
}

Future<void> _start() async {
  WidgetsFlutterBinding.ensureInitialized();
  // 预加载 Miuix OS4 玻璃 shader，避免首屏玻璃与第一次切页动画首帧缺 shader。
  unawaited(MiuixGlassRendering.load());
  CoverDecodedCache.ensureConfigured();
  PerformanceGovernor.instance.start();
  final view = WidgetsBinding.instance.platformDispatcher.views.firstOrNull;
  if (view != null) {
    PerformanceGovernor.instance.updateRefreshRate(view.display.refreshRate);
  }
  late AppDatabase db;
  final deferred = <(String, Future<void> Function())>[];
  final startup = StartupSequence([
    () async {
      await AppLocalizations.instance.load();
      AppLocalizations.instance.setLocale(
        AppLocalizations.resolveLocales(
          WidgetsBinding.instance.platformDispatcher.locales,
        ),
      );
    },
    () async {
      if (Platform.isAndroid || Platform.isIOS) {
        await const MethodChannel('Lee_park/platform')
            .invokeMethod<void>('claimSourceEngine');
      }
    },
    AppPaths.init,
    AppLog.initialize,
    () async {
      CrashLog.initialize();
    },
    () async {
      final candidate = AppDatabase.file(
        File(p.join(AppPaths.data.path, 'park.db')),
      );
      try {
        await candidate.customSelect('SELECT 1').get();
        await RestoreTransaction.recover(candidate);
        db = candidate;
      } catch (_) {
        await candidate.close();
        rethrow;
      }
    },
    AppSettings.instance.load,
    HostTheme.refresh,
    TagTranslations.instance.init,
    CookieStore.instance.init,
    () async {
      AppLocalizations.instance.setLocale(
        AppSettings.instance.locale ??
            AppLocalizations.resolveLocales(
              WidgetsBinding.instance.platformDispatcher.locales,
            ),
      );
      HttpService.instance.init();
    },
    () => Library.instance.open(db),
    () async {
      AppLock.instance.init();
      LibraryUpdater.instance.onFinished.add(_autoDownload);
    },
    () async {
      await PlatformBridge.restoreDefaultOrientations();
      if (Platform.isAndroid) {
        await InAppWebViewController.setWebContentsDebuggingEnabled(false);
        unawaited(SystemChrome.setEnabledSystemUIMode(SystemUiMode.edgeToEdge));
      }
      // Use the system WebView UA everywhere so Cloudflare clearance stays valid for native requests.
      try {
        final ua = await InAppWebViewController.getDefaultUserAgent();
        if (ua.isNotEmpty) {
          HttpService.instance.userAgent = ua.replaceAll('; wv)', ')');
        }
      } catch (_) {}
    },
    PlatformBridge.bindSettings,
    () async {
      PlatformBridge.refreshSubscriptions = () =>
          RequestLifecycle.instance.withBackgroundExecution(() async {
            await SourceManager.instance.init();
            await SubscriptionStore.instance.load();
            final updater = SubscriptionUpdater.instance;
            try {
              await updater.run();
              return !updater.cancelled && updater.failures == 0;
            } finally {
              updater.cancelled = false;
            }
          });
      PlatformBridge.cancelSubscriptionRefresh =
          SubscriptionUpdater.instance.cancel;
    },
  ]);

  // 首屏关键路径之后再补齐低频或次要服务，避免阻塞可交互时间。
  deferred.addAll([
    ('reading-notes', ReadingNotes.instance.load),
    ('worldbook-terms', WorldbookTerms.instance.init),
    ('downloads', () => DownloadManager.instance.load(db)),
    ('live-recordings', LiveRecordings.instance.load),
    ('game-downloads', GameDownloadManager.instance.load),
    ('notifications', NativeNotifications.instance.init),
    ('subscription-ready', PlatformBridge.notifySubscriptionEngineReady),
  ]);

  var scheduledDeferred = false;
  void scheduleDeferred() {
    if (scheduledDeferred) return;
    scheduledDeferred = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      WorkScheduler.instance.scheduleBackground('startup-deferred', () async {
        for (final (name, step) in deferred) {
          try {
            await step();
          } catch (error, stack) {
            AppLog.error(error, event: 'startup_deferred', stack: stack);
            // name 只用于诊断定位，不输出到普通日志正文。
            assert(() {
              debugPrint('deferred startup failed: $name');
              return true;
            }());
          }
        }
      }, delay: const Duration(milliseconds: 250));
      WorkScheduler.instance.scheduleBackground('source-init', () async {
        try {
          await SourceManager.instance.init();
          await BackupService.instance.autoBackupIfDue();
        } catch (error, stack) {
          CrashLog.record(error, stack);
        }
      }, delay: const Duration(milliseconds: 350));
      WorkScheduler.instance.scheduleBackground('image-cache-trim', () async {
        try {
          await ImageStore.instance.trim();
        } catch (error) {
          AppLog.error(error, event: 'image_cache');
        }
      }, delay: const Duration(seconds: 3));
    });
  }

  runApp(
    StartupGate(
      initialize: () async {
        await startup.run();
        scheduleDeferred();
      },
      child: const ParkApp(),
    ),
  );
}

/// "Download new chapters": queue what a library update found.
void _autoDownload(UpdateResult result) {
  if (!AppSettings.instance.autoDownloadNew) return;
  for (final u in result.updated) {
    DownloadManager.instance.enqueueNewChapters(u.item, [
      for (var i = 0; i < u.chapterIds.length; i++)
        Chapter(u.chapterIds[i], u.chapterTitles[i]),
    ]);
  }
}

class ParkApp extends StatefulWidget {
  const ParkApp({super.key});

  @override
  State<ParkApp> createState() => _ParkAppState();
}

class _ParkAppState extends State<ParkApp> with WidgetsBindingObserver {
  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      unawaited(HostTheme.refresh());
    }
  }

  @override
  Widget build(BuildContext context) {
    final settings = AppSettings.instance;
    return ListenableBuilder(
      // Only theme and language rebuild the app; other settings have their own listeners.
      // HostTheme.override lets HolyVideo 主题在不改 settings.json 时驱动 MaterialApp。
      listenable: Listenable.merge([
        settings.watch(AppSettings.appearanceKeys),
        HostTheme.override,
        HostTheme.appearance,
      ]),
      builder: (context, _) {
        final host = HostTheme.current;
        final accent = Color(host?.accent ?? settings.seedColor);
        final monet = host?.monet ?? false;
        final mode =
            HostTheme.override.value ?? host?.mode ?? settings.themeMode;
        return MaterialApp(
          navigatorObservers: [Nav.routeObserver],
          title: 'LeePark',
          locale: settings.locale,
          supportedLocales: AppLocalizations.supportedLocales,
          localizationsDelegates: AppLocalizations.delegates,
          localeListResolutionCallback: (locales, supported) {
            final resolved = AppLocalizations.resolveLocales(locales);
            AppLocalizations.instance.setRootLocale(
              settings.locale ?? resolved,
            );
            return resolved;
          },
          debugShowCheckedModeBanner: false,
          themeMode: mode,
          theme: ParkTheme.of(Brightness.light, accent),
          darkTheme: ParkTheme.of(Brightness.dark, accent),
          home: const Shell(),
          builder: (context, child) {
            final brightness = Theme.of(context).brightness;
            return HolyMiuixTheme(
              brightness: brightness,
              accent: accent,
              monet: monet,
              materialThemeBuilder: ParkTheme.fromScheme,
              // 宿主 CatalogWash + 全屏 Miuix 玻璃：所有透明页面、路由与设置分区
              // 共用同一层毛玻璃背景，并同步宿主自定义背景图。
              child: CatalogWashHost(
                child: ImageScrollBinder(
                  allDepths: true,
                  child: _LanguageRefresh(
                    child: _SystemNavInset(
                      child: FoldViewport(
                        child: LockGate(
                          child: StorageSaveNotice(
                            child: child ?? const SizedBox.shrink(),
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
              ),
            );
          },
        );
      },
    );
  }
}

/// Application copy is looked up through the global [tr], so a language change rebuilds every
/// element once instead of making each widget subscribe to [Localizations] by hand.
class _LanguageRefresh extends StatefulWidget {
  const _LanguageRefresh({required this.child});
  final Widget child;

  @override
  State<_LanguageRefresh> createState() => _LanguageRefreshState();
}

class _LanguageRefreshState extends State<_LanguageRefresh> {
  Locale? _locale;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final locale = Localizations.localeOf(context);
    if (_locale != null && _locale != locale) {
      // 依赖变化发生在构建期间，待本帧的控件树稳定后再刷新现有页面。
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted) return;
        void rebuild(Element element) {
          element.markNeedsBuild();
          element.visitChildElements(rebuild);
        }

        context.visitChildElements(rebuild);
      });
    }
    _locale = locale;
  }

  @override
  Widget build(BuildContext context) => widget.child;
}

/// Applies the system UI overlay style at the app root without clipping the
/// root Navigator, so modal bottom sheets and dialog scrims extend seamlessly
/// to the physical bottom edge while each page route manages its own
/// [SystemNavBoundary].
class _SystemNavInset extends StatelessWidget {
  const _SystemNavInset({required this.child});
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final style = ParkTheme.overlayStyle(Theme.of(context).brightness);
    return AnnotatedRegion<SystemUiOverlayStyle>(value: style, child: child);
  }
}
