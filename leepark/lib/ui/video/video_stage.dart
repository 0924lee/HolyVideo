import 'package:flutter/material.dart';
import 'package:url_launcher/url_launcher.dart';
import 'package:video_player/video_player.dart';

import '../../core/localization.dart';
import '../../core/settings.dart';
import '../kit/tokens.dart';
import '../theme.dart';
import '../widgets/common.dart';
import '../widgets/error_view.dart';
import 'adaptive_video_progress.dart';
import 'video_controls.dart';
import 'video_episode_pager.dart';
import 'video_gesture_surface.dart';
import 'video_session.dart';

/// 播放控制层：只在可见时随 playerUpdates 重建；隐藏后复用最后一次构建的子树，
/// 避免播放过程中每 tick 重建完整的 VideoControls/LayoutBuilder/按钮树。
class _VideoControlsOverlay extends StatefulWidget {
  const _VideoControlsOverlay({
    required this.session,
    required this.controlsVisible,
    required this.controls,
    required this.onShowControls,
    required this.onInteract,
    required this.onIdle,
    required this.onGestureCancel,
  });

  final VideoSession session;
  final bool controlsVisible;
  final Widget Function(VideoPlayerValue value, Widget progress) controls;
  final VoidCallback onShowControls;
  final VoidCallback onInteract;
  final VoidCallback onIdle;
  final VoidCallback onGestureCancel;

  @override
  State<_VideoControlsOverlay> createState() => _VideoControlsOverlayState();
}

class _VideoControlsOverlayState extends State<_VideoControlsOverlay> {
  Widget? _lastControls;
  bool _wasShown = false;

  @override
  Widget build(BuildContext context) {
    final session = widget.session;
    final c = session.controller;
    if (c == null) return const SizedBox.shrink();
    final value = c.value;
    final show =
        widget.controlsVisible || (!session.isLive && value.isCompleted);
    if (show) {
      _lastControls = widget.controls(value, _progress(session));
    } else if (!_wasShown && _lastControls == null) {
      return const SizedBox.shrink();
    }
    _wasShown = show;
    final last = _lastControls;
    if (last == null) return const SizedBox.shrink();
    return RepaintBoundary(
      child: AnimatedOpacity(
        opacity: show ? 1 : 0,
        duration: Motion.of(context, Motion.short),
        child: ExcludeSemantics(
          excluding: !show,
          child: ExcludeFocus(
            excluding: !show,
            child: IgnorePointer(ignoring: !show, child: last),
          ),
        ),
      ),
    );
  }

  /// Only the progress slider listens to the 10Hz player tick.
  Widget _progress(VideoSession session) => AnimatedBuilder(
    animation: session.playerUpdates,
    builder: (context, _) {
      final c = session.controller;
      if (c == null) return const SizedBox.shrink();
      final value = c.value;
      return Listener(
        onPointerDown: (_) => widget.onShowControls(),
        child: AdaptiveVideoProgress(
          position: value.position,
          duration: value.duration,
          buffered: value.buffered.isEmpty
              ? Duration.zero
              : value.buffered.last.end,
          onScrubbingChanged: (scrubbing) {
            if (scrubbing) {
              widget.onGestureCancel();
              widget.onInteract();
            } else {
              widget.onIdle();
            }
          },
          onSeek: (position) => c.seekTo(position),
        ),
      );
    },
  );
}

/// The black player area: video, loading and error states, gestures, the controls
/// layer and progress bar, and vertical episode paging for AI dramas. It rebuilds on
/// every player tick, so everything that does not change with playback stays outside.
class VideoStage extends StatelessWidget {
  const VideoStage({
    super.key,
    required this.session,
    required this.fullscreen,
    required this.controlsVisible,
    required this.controls,
    required this.surfaceKey,
    required this.previewPosition,
    required this.hint,
    required this.dim,
    this.brightness = 1,
    this.volume = 1,
    required this.onTap,
    required this.onMouseTap,
    required this.onDoubleTap,
    this.onDoubleTapSeek,
    required this.onLongPressStart,
    required this.onLongPressEnd,
    required this.onLongPressCancel,
    required this.onGestureStart,
    required this.onGestureUpdate,
    required this.onGestureEnd,
    required this.onGestureCancel,
    required this.onShowControls,
    required this.onInteract,
    required this.onIdle,
    required this.onEpisodePage,
    this.liveChat,
    this.subtitles,
    this.pageHorizontally = false,
    this.onSkip,
    this.showVideo = true,
  });

  final VideoSession session;
  final bool fullscreen;
  final bool pageHorizontally;
  final bool controlsVisible;
  final VoidCallback? onSkip;
  final Widget? subtitles;

  /// Route slide still running: keep the poster until the transition settles
  /// so the first texture upload does not overlap the 528ms enter animation.
  final bool showVideo;

  /// The controls layer for the current player value.
  final Widget Function(VideoPlayerValue value, Widget progress) controls;
  final GlobalKey surfaceKey;
  final Duration? previewPosition;
  final String? hint;

  /// Darkening applied when the platform brightness cannot be changed (0 = none).
  final double dim;
  final double brightness;
  final double volume;
  final VoidCallback onTap;
  final VoidCallback onMouseTap;
  final VoidCallback onDoubleTap;
  final ValueChanged<int>? onDoubleTapSeek;
  final VoidCallback onLongPressStart;
  final VoidCallback onLongPressEnd;
  final VoidCallback onLongPressCancel;
  final void Function(Offset point, Size viewport) onGestureStart;
  final ValueChanged<Offset> onGestureUpdate;
  final VoidCallback onGestureEnd;
  final VoidCallback onGestureCancel;

  /// The progress bar was touched; controls show and stay.
  final VoidCallback onShowControls;

  /// Scrubbing or episode paging started; controls must not hide meanwhile.
  final VoidCallback onInteract;

  /// The interaction ended; controls may hide again.
  final VoidCallback onIdle;
  final ValueChanged<int> onEpisodePage;
  final Widget? liveChat;

  @override
  Widget build(BuildContext context) {
    // session 通知（初始化/错误/换集）重建外壳；playerUpdates 只驱动进度/控件。
    final box = ColoredBox(
      key: surfaceKey,
      color: Colors.black,
      child: ListenableBuilder(
        listenable: session,
        builder: (context, _) => _inner(context),
      ),
    );
    final paged = fullscreen && session.scrollEpisodes
        ? _episodePager(box)
        : box;
    if (fullscreen || pageHorizontally) return paged;
    return LayoutBuilder(
      builder: (context, constraints) {
        final height = (constraints.maxWidth * 9 / 16).clamp(
          0.0,
          MediaQuery.sizeOf(context).height * 0.6,
        );
        return SizedBox(width: double.infinity, height: height, child: paged);
      },
    );
  }

  Widget _inner(BuildContext context) {
    final c = session.controller;
    final current = session.current;
    if (session.error case final error?) {
      return Theme(
        data: ParkTheme.of(
          Brightness.dark,
          Color(AppSettings.instance.seedColor),
        ),
        child: Stack(
          fit: StackFit.expand,
          children: [
            SourceErrorView(
              error: error,
              source: session.work.source,
              onRetry: session.init,
              compact: true,
            ),
            if (onSkip != null)
              Align(
                alignment: AlignmentDirectional.topEnd,
                child: TextButton(onPressed: onSkip, child: Text(tr('跳过'))),
              ),
          ],
        ),
      );
    }
    if (!VideoSession.supported && current != null) {
      return Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(
              tr('当前平台不支持内置播放'),
              style: const TextStyle(color: Colors.white70),
            ),
            const SizedBox(height: 10),
            FilledButton.icon(
              onPressed: () => launchUrl(
                Uri.parse(current.url),
                mode: LaunchMode.externalApplication,
              ),
              icon: const Icon(Icons.open_in_new_rounded),
              label: SelectionContainer.disabled(
                child: Text(
                  tr('用外部播放器打开（{quality}）', {'quality': current.label}),
                ),
              ),
            ),
          ],
        ),
      );
    }
    if (!showVideo || c == null || !c.value.isInitialized) {
      return _VideoLoadingPoster(session: session);
    }
    final showControls =
        controlsVisible || (!session.isLive && c.value.isCompleted);
    return VideoGestureSurface(
      pageHorizontally: pageHorizontally,
      pageVertically: fullscreen && session.scrollEpisodes,
      showLevelControls: showControls,
      brightness: brightness,
      volume: volume,
      onTap: onTap,
      onMouseTap: onMouseTap,
      onDoubleTap: onDoubleTap,
      onDoubleTapSeek: session.isLive ? null : onDoubleTapSeek,
      onLongPressStart: onLongPressStart,
      onLongPressEnd: onLongPressEnd,
      onLongPressCancel: onLongPressCancel,
      onStart: onGestureStart,
      onUpdate: onGestureUpdate,
      onEnd: onGestureEnd,
      onCancel: onGestureCancel,
      overlay: Stack(
        fit: StackFit.expand,
        children: [
          ?subtitles,
          ?liveChat,
          _VideoControlsOverlay(
            session: session,
            controlsVisible: controlsVisible,
            controls: controls,
            onShowControls: onShowControls,
            onInteract: onInteract,
            onIdle: onIdle,
            onGestureCancel: onGestureCancel,
          ),
          if (hint case final hint?) VideoHint(hint),
        ],
      ),
      child: Stack(
        fit: StackFit.expand,
        children: [
          if (session.isAudio)
            const Center(
              child: Icon(
                Icons.headphones_rounded,
                color: Colors.white70,
                size: 64,
              ),
            )
          else
            Center(
              child: AspectRatio(
                aspectRatio: c.value.aspectRatio,
                child: VideoPlayer(c, key: ObjectKey(c)),
              ),
            ),
          if (dim > 0)
            IgnorePointer(
              child: ColoredBox(color: Colors.black.withValues(alpha: dim)),
            ),
          RepaintBoundary(
            child: AnimatedBuilder(
              animation: session.playerUpdates,
              builder: (context, _) => c.value.isBuffering
                  ? const Align(
                      alignment: Alignment.topCenter,
                      child: SizedBox(
                        width: 120,
                        child: LinearProgressIndicator(minHeight: 2),
                      ),
                    )
                  : const SizedBox.shrink(),
            ),
          ),
        ],
      ),
    );
  }

  Widget _episodePager(Widget active) {
    final episodes = session.episodes;
    return VideoEpisodePager(
      index: session.episodeIndex,
      count: episodes.length,
      onSettled: onEpisodePage,
      onInteractionChanged: (active) {
        if (active) {
          onInteract();
        } else {
          onIdle();
        }
      },
      itemBuilder: (_, index) {
        if (index == session.episodeIndex) return active;
        final preview = session.nextPreview;
        return ColoredBox(
          color: Colors.black,
          child: Center(
            child:
                session.preloadedEpisode == episodes[index] && preview != null
                ? AspectRatio(
                    aspectRatio: preview.controller.value.aspectRatio,
                    child: VideoPlayer(preview.controller),
                  )
                : _VideoLoadingPoster(session: session),
          ),
        );
      },
    );
  }
}

/// 首帧到达前使用作品封面/深色渐变占位，不再显示黑底转圈。
class _VideoLoadingPoster extends StatelessWidget {
  const _VideoLoadingPoster({required this.session});

  final VideoSession session;

  @override
  Widget build(BuildContext context) {
    final work = session.work;
    final cover = work.cover;
    if (cover.isEmpty) {
      return const ColoredBox(color: Colors.black);
    }
    return Stack(
      fit: StackFit.expand,
      children: [
        Opacity(
          opacity: 0.82,
          child: CoverImage(
            source: work.source,
            url: cover,
            fit: BoxFit.cover,
            radius: 0,
            mediaKind: work.mediaKind,
            title: work.title,
          ),
        ),
        const DecoratedBox(
          decoration: BoxDecoration(
            gradient: LinearGradient(
              begin: Alignment.topCenter,
              end: Alignment.bottomCenter,
              colors: [Scrims.faint, Scrims.strong],
            ),
          ),
        ),
      ],
    );
  }
}
