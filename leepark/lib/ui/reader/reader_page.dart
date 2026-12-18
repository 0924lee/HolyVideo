import 'dart:async';
import 'dart:io';

import 'package:dio/dio.dart';
import 'package:file_picker/file_picker.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:gal/gal.dart';
import 'package:path/path.dart' as p;
import 'package:scrollable_positioned_list/scrollable_positioned_list.dart';

import '../../core/app_lock.dart';
import '../../core/localization.dart';
import '../../core/models.dart';
import '../../core/platform_capabilities.dart';
import '../../core/settings.dart';
import '../../core/storage.dart';
import '../../engine/platform_bridge.dart';
import '../../engine/source_manager.dart';
import '../../images/image_tasks.dart';
import '../../images/park_image.dart';
import '../../library/downloads.dart';
import '../../library/library.dart';
import '../kit/kit.dart';
import '../theme.dart';
import '../widgets/error_view.dart';
import '../widgets/platform_share.dart';
import 'device_session.dart';
import 'page_preloader.dart';
import 'reader_filmstrip.dart';
import 'reader_gallery.dart';
import 'reader_image.dart';
import 'reader_input_policy.dart';
import 'reader_layout.dart';
import 'reader_settings_sheet.dart';
import 'reader_views.dart';
import 'reader_zoom.dart';

part 'reader_input.dart';
part 'reader_navigation.dart';
part 'reader_page_views.dart';

class ReaderPage extends StatefulWidget {
  const ReaderPage({
    super.key,
    required this.work,
    this.chapter,
    this.startPage = 0,
    this.downloadedOnly = false,
  });
  final WorkDetail work;
  final Chapter? chapter;
  final int startPage;
  final bool downloadedOnly;

  @override
  State<ReaderPage> createState() => _ReaderPageState();
}

/// State shared by the page and its navigation, input and view mixins.
abstract class _ReaderBase extends State<ReaderPage> {
  final _settings = AppSettings.instance;
  final _watched = AppSettings.instance.watch(AppSettings.readerKeys);
  late Chapter? _chapter = widget.chapter;
  List<PageImage>? _pages;
  Object? _error;
  bool _offline = false;
  int _loadGeneration = 0;
  String? _loadedChapterId;
  int _page = 0;
  final ValueNotifier<int> _pageNotifier = ValueNotifier<int>(0);
  bool _overlay = false;
  bool _desktopFullscreen = false;
  late ReaderMode _mode = _settings.readerMode;
  bool _modeOverride = false;
  final Map<int, double> _aspects = {};
  bool _routeSettled = true;
  Animation<double>? _routeAnimation;

  final _itemScroll = ItemScrollController();
  var _positions = ItemPositionsListener.create();
  var _positionStorage = PageStorageBucket();
  final _offsets = ScrollOffsetController();
  PageController? _pager;
  List<Spread> _spreads = const [];
  final _zoom = TransformationController();
  bool _zoomed = false;
  final _focus = FocusNode();
  Timer? _saveTimer;
  CancelToken? _request;
  late final _preloader = PagePreloader((index, token) async {
    final provider = _provider(index);
    await provider.loadBytes(
      cancelToken: token,
      priority: ImagePriority.preload,
    );
    if (!mounted || token.isCancelled) return;
    // Transition still running: only bytes for neighbors; decode/upload waits
    // until the slide finishes (current visible page may decode right away).
    if (!_routeSettled && index != _page) return;
    // 预载字节后再 precacheImage 解码，翻页少等一拍。
    try {
      await precacheImage(provider, context);
    } catch (_) {}
  });

  String get _source => widget.work.source;
  String? get _chapterId => _chapter?.id ?? widget.work.singleChapterId;
  List<Chapter> get _chapters => widget.work.chapters ?? const [];
  int get _chapterIndex =>
      _chapter == null ? -1 : _chapters.indexWhere((c) => c.id == _chapter!.id);
  bool get _paged => _mode != ReaderMode.vertical;
  bool get _rtl => _mode == ReaderMode.rightToLeft;
  bool get _dualActive {
    if (!_paged) return false;
    return switch (_settings.readerDual) {
      'always' => true,
      'landscape' =>
        MediaQuery.maybeSizeOf(context)?.let((s) => s.width > s.height) ??
            false,
      _ => false,
    };
  }

  ParkImage _provider(int i) {
    final media = MediaQuery.maybeOf(context);
    int? decodeWidth;
    int? decodeHeight;
    if (media != null) {
      final dpr = media.devicePixelRatio;
      var width = media.size.width;
      if (_paged && _dualActive) width /= 2;
      decodeWidth = (width * dpr).round().clamp(1, 1 << 20);
      if (_paged) {
        decodeHeight = (media.size.height * dpr).round().clamp(1, 1 << 20);
      }
    }
    return ParkImage.page(
      _source,
      widget.work.id,
      _chapterId,
      i,
      _pages![i],
      crop: _settings.readerCrop,
      decodeWidth: decodeWidth,
      decodeHeight: decodeHeight,
    );
  }

  Future<void> _load({int startPage});
}

class _ReaderPageState extends _ReaderBase
    with WidgetsBindingObserver, _ReaderNavigation, _ReaderInput, _ReaderViews {
  late final _device = ReaderDeviceSession(
    onVolume: (d) {
      if (mounted && readerInputAvailable(context)) d > 0 ? _next() : _prev();
    },
  );

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    AppLock.instance.addListener(_configureDevice);
    _load(startPage: widget.startPage);
    _zoom.addListener(() {
      final z = _zoom.value.getMaxScaleOnAxis() > 1.01;
      if (z != _zoomed) setState(() => _zoomed = z);
    });
    unawaited(PlatformBridge.setSystemBarsHidden(true));
    _watched.addListener(_onSettings);
    // Mihon remembers the reading mode per series.
    Library.instance.readerModeOf(widget.work.uid).then((m) {
      if (m == null || !mounted || m < 0 || m >= ReaderMode.values.length) {
        return;
      }
      _modeOverride = true;
      _applyMode(ReaderMode.values[m]);
    });
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final animation = ModalRoute.of(context)?.animation;
    if (!identical(animation, _routeAnimation)) {
      _routeAnimation?.removeStatusListener(_onRouteStatus);
      _routeAnimation = animation;
      _routeAnimation?.addStatusListener(_onRouteStatus);
    }
    final status = animation?.status;
    _routeSettled =
        status != AnimationStatus.forward && status != AnimationStatus.reverse;
    _configureDevice();
  }

  void _onRouteStatus(AnimationStatus status) {
    final settled =
        status != AnimationStatus.forward && status != AnimationStatus.reverse;
    _routeSettled = settled;
    if (settled && mounted) _preload();
  }

  @override
  void dispose() {
    _routeAnimation?.removeStatusListener(_onRouteStatus);
    _loadGeneration++;
    _preloader.clear();
    _request?.cancel();
    WidgetsBinding.instance.removeObserver(this);
    AppLock.instance.removeListener(_configureDevice);
    _saveProgress();
    _saveTimer?.cancel();
    _positions.itemPositions.removeListener(_onScroll);
    _device.dispose();
    _watched.removeListener(_onSettings);
    if (_desktopFullscreen) {
      unawaited(PlatformBridge.applyVideoFullscreen(false));
    }
    unawaited(PlatformBridge.setSystemBarsHidden(false));
    _pager?.dispose();
    _zoom.dispose();
    _pageNotifier.dispose();
    _focus.dispose();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    _configureDevice();
    if (state == AppLifecycleState.resumed) return;
    _saveTimer?.cancel();
    _saveProgress();
  }

  void _onSettings() {
    _configureDevice();
    if (mounted) {
      setState(_relayout);
      _preload();
    }
  }

  @override
  void didChangeMetrics() {
    if (mounted) setState(_relayout);
  }

  void _configureDevice() {
    _device.synchronize(
      active: readerInputAvailable(context),
      keepScreenOn: _settings.keepScreenOn,
      volumeKeys: _settings.volumeKeyPaging && readerInputAvailable(context),
      orientation: _settings.readerOrientation,
    );
  }

  @override
  Future<void> _load({int startPage = 0}) async {
    final generation = ++_loadGeneration;
    _preloader.clear();
    _request?.cancel();
    final request = _request = CancelToken();
    final chapterId = _chapterId;
    _saveTimer?.cancel();
    _positions.itemPositions.removeListener(_onScroll);
    _positions = ItemPositionsListener.create();
    _positionStorage = PageStorageBucket();
    _positions.itemPositions.addListener(_onScroll);
    setState(() {
      // 切章时保留上一章画面直到新章节就绪，避免整屏转圈/黑屏；
      // 缓存命中的情况下通常一帧内就被新章节替换。
      if (_pages == null) {
        _page = startPage;
        _aspects.clear();
      }
      _error = null;
    });
    try {
      var pages = await DownloadManager.instance.localChapter(
        _source,
        widget.work.id,
        chapterId ?? '_',
        allowIncomplete: !widget.downloadedOnly,
      );
      if (!mounted || generation != _loadGeneration) return;
      final offline =
          pages != null && pages.every((p) => p.url.startsWith('file://'));
      if (pages == null && widget.downloadedOnly) {
        throw SourceError('NOT_FOUND', '本地文件已被删除');
      }
      pages ??= (await SourceManager.instance.chapter(
        _source,
        widget.work.id,
        chapterId,
        cancelToken: request,
      )).pages;
      if (!mounted || generation != _loadGeneration) return;
      _offline = offline;
      _loadedChapterId = chapterId;
      _aspects.clear();
      for (var i = 0; i < pages.length; i++) {
        final a = pages[i].aspect;
        if (a != null) _aspects[i] = a;
      }
      final start = startPage.clamp(0, pages.isEmpty ? 0 : pages.length - 1);
      _spreads = _layout(pages.length);
      _pager?.dispose();
      _pager = PageController(
        initialPage: spreadIndexOf(_spreads, start),
        keepPage: false,
      );
      _pageNotifier.value = start;
      setState(() {
        _pages = pages;
        _page = start;
      });
      _preload();
      _saveProgress();
    } catch (e) {
      if (mounted && generation == _loadGeneration) setState(() => _error = e);
    }
  }

  void _applyMode(ReaderMode mode) {
    final page = _page;
    final generation = _loadGeneration;
    _pageNotifier.value = page;
    setState(() {
      _mode = mode;
      _positionStorage = PageStorageBucket();
      if (_pages != null) _spreads = _layout(_pages!.length);
      _pager?.dispose();
      _pager = PageController(
        initialPage: spreadIndexOf(_spreads, page),
        keepPage: false,
      );
    });
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || generation != _loadGeneration) return;
      if (!_paged && _itemScroll.isAttached) _itemScroll.jumpTo(index: page);
    });
  }

  /// A mode picked in the reader applies to this work (Mihon's per-series reading mode).
  void _setMode(ReaderMode mode) {
    _modeOverride = true;
    _applyMode(mode);
    Library.instance.setReaderMode(widget.work.toItem(), mode.index);
  }

  void _useDefaultMode() {
    _modeOverride = false;
    Library.instance.setReaderMode(widget.work.toItem(), null);
    _applyMode(_settings.readerMode);
  }

  @override
  Widget build(BuildContext context) =>
      ImmersiveRegion(child: _buildPage(context));

  Widget _buildPage(BuildContext context) {
    final s = _settings;
    final readingBrightness = _background.computeLuminance() > .5
        ? Brightness.light
        : Brightness.dark;
    return Theme(
      data: ParkTheme.of(Brightness.dark, Color(s.seedColor)),
      child: Focus(
        focusNode: _focus,
        autofocus: true,
        onKeyEvent: _onKey,
        child: Scaffold(
          backgroundColor: _background,
          body: ReaderChrome(
            visible: _overlay,
            title: widget.work.title,
            subtitle: _chapter?.title,
            subtitleNote: _offline ? tr('离线阅读') : null,
            actions: [
              GlassMenuButton<ReaderMode>(
                tooltip: tr('阅读模式（仅本作）'),
                icon: Icon(_mode.icon, color: Scrims.onScrim),
                initialValue: _mode,
                onSelected: _setMode,
                itemBuilder: (_) => [
                  for (final m in ReaderMode.values)
                    SelectionPopupMenuItem(
                      value: m,
                      selected: m == _mode,
                      child: SelectionContainer.disabled(
                        child: Row(
                          children: [
                            Icon(m.icon, size: 20),
                            const SizedBox(width: Gap.m),
                            Text(m.label),
                          ],
                        ),
                      ),
                    ),
                ],
              ),
              IconButton(
                tooltip: tr('阅读设置'),
                icon: const Icon(Icons.tune_rounded),
                onPressed: () => showReaderSettings(
                  context,
                  mode: _mode,
                  modeIsOverride: _modeOverride,
                  onMode: _setMode,
                  onUseDefault: _useDefaultMode,
                ),
              ),
            ],
            bottom: _pages != null && _pages!.isNotEmpty
                ? ValueListenableBuilder<int>(
                    valueListenable: _pageNotifier,
                    builder: (context, _, _) {
                      // Controls hidden: skip building/updating the filmstrip
                      // and progress; the parent rebuilds when controls show.
                      if (!_overlay) return const SizedBox.shrink();
                      final pages = _pages!;
                      final progress = ReaderProgress(
                        value: _page.toDouble(),
                        max: (pages.length - 1).toDouble(),
                        label: (v) => '${v.round() + 1}',
                        trailingLabel: '${pages.length}',
                        onSeek: (v) => _jump(v.round()),
                        onPrevious: _hasPrevChapter ? _prevChapter : null,
                        onNext: _hasNextChapter ? _nextChapter : null,
                      );
                      if (!_paged || _spreads.isEmpty) return progress;
                      final spread =
                          _spreads[spreadIndexOf(
                            _spreads,
                            _page.clamp(0, pages.length - 1),
                          )];
                      return Column(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          ReaderFilmstrip(
                            key: ValueKey(
                              'filmstrip-$_chapterId-$_loadGeneration-${pages.length}',
                            ),
                            count: pages.length,
                            focusPage: spread.first,
                            selectedPages: spread.pages.toSet(),
                            rtl: _rtl,
                            enabled: _overlay,
                            providerOf: _provider,
                            onJump: _jump,
                          ),
                          const SizedBox(height: Gap.xs),
                          progress,
                        ],
                      );
                    },
                  )
                : null,
            child: Stack(
              children: [
                Positioned.fill(
                  child: Theme(
                    data: ParkTheme.of(readingBrightness, Color(s.seedColor)),
                    child: ReaderFilters(
                      grayscale: s.readerGrayscale,
                      invert: s.readerInvert,
                      dim: s.readerDim,
                      warm: s.readerWarm,
                      child: _content(),
                    ),
                  ),
                ),
                if (!_overlay &&
                    s.readerShowPageNumber &&
                    _pages != null &&
                    _pages!.isNotEmpty)
                  Positioned(
                    right: Gap.s + 2,
                    bottom: Gap.s + MediaQuery.paddingOf(context).bottom,
                    child: ValueListenableBuilder<int>(
                      valueListenable: _pageNotifier,
                      builder: (context, _, _) => ReaderBadge(_pageLabel()),
                    ),
                  ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

extension _Let<T> on T {
  R let<R>(R Function(T) f) => f(this);
}
