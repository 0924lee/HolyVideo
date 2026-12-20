// 播放器页：AVPlayer + XComponent Surface 播放本地回环代理地址，支持倍速与续播写回历史。
import { router } from '@kit.ArkUI';
import media from '@ohos.multimedia.media';
import { BusinessError } from '@kit.BasicServicesKit';
import {
  HistoryRecord,
  PlayRequest,
  formatMilliseconds,
  playRequestHasHistoryIdentity,
  toHistoryFromRequest
} from '../common/HvLogic';
import { getRuntime } from '../services/AppRuntime';
import { describeError } from '../services/HvCoreClient';
import { MessageArea } from '../views/SharedViews';

const PLAYER_RATES: number[] = [0.5, 0.75, 1.0, 1.25, 1.5, 2.0];

@Entry
@Component
struct PlayerPage {
  @State title: string = '播放器';
  @State subtitle: string = '';
  @State statusMessage: string = '正在准备播放地址…';
  @State errorMessage: string = '';
  @State isPreparing: boolean = true;
  @State isReady: boolean = false;
  @State currentMs: number = 0;
  @State durationMs: number = 0;
  @State rate: number = 1.0;
  @State isPlaying: boolean = false;
  @State isScrubbing: boolean = false;
  @State scrubMs: number = 0;

  private request: PlayRequest | undefined = undefined;
  private sourceUrl: string = '';
  private surfaceId: string = '';
  private avPlayer: media.AVPlayer | undefined = undefined;
  private xController: XComponentController = new XComponentController();
  private lastHistorySaveMs: number = 0;
  private creatingPlayer: boolean = false;
  private disposed: boolean = false;

  aboutToAppear(): void {
    const runtime = getRuntime();
    const pending = runtime.pendingPlayRequest;
    if (pending === undefined) {
      this.isPreparing = false;
      this.errorMessage = '没有播放请求。';
      this.statusMessage = this.errorMessage;
      return;
    }
    this.request = pending;
    this.title = pending.title.length === 0 ? '播放器' : pending.title;
    this.subtitle = pending.subtitle;
    this.rate = pending.startRate > 0 ? pending.startRate : 1.0;
    this.prepare(pending);
  }

  aboutToDisappear(): void {
    this.disposed = true;
    this.persistHistory(false);
    this.releasePlayer();
  }

  async prepare(request: PlayRequest): Promise<void> {
    const runtime = getRuntime();
    const playback = runtime.playback;
    if (playback === undefined) {
      this.isPreparing = false;
      this.errorMessage = runtime.unavailableMessage();
      this.statusMessage = this.errorMessage;
      return;
    }
    this.errorMessage = '';
    this.statusMessage = '正在准备播放地址…';
    const preparation = await playback.prepare(request);
    if (this.disposed) {
      return;
    }
    this.statusMessage = preparation.message;
    if (!preparation.ready || preparation.sourceUrl.length === 0) {
      this.isPreparing = false;
      this.errorMessage = preparation.message;
      return;
    }
    this.sourceUrl = preparation.sourceUrl;
    this.startPlayerIfReady();
  }

  private startPlayerIfReady(): void {
    if (this.disposed || this.creatingPlayer || this.avPlayer !== undefined) {
      return;
    }
    if (this.sourceUrl.length === 0 || this.surfaceId.length === 0) {
      return;
    }
    this.creatingPlayer = true;
    this.createPlayer();
  }

  private async createPlayer(): Promise<void> {
    try {
      const player = await media.createAVPlayer();
      if (this.disposed) {
        await player.release();
        return;
      }
      this.avPlayer = player;
      player.on('stateChange', (state: media.AVPlayerState) => {
        this.handleState(state);
      });
      player.on('timeUpdate', (time: number) => {
        this.handleTimeUpdate(time);
      });
      player.on('endOfStream', () => {
        this.handleCompleted();
      });
      player.on('error', (err: BusinessError) => {
        this.handlePlayerError(err.message);
      });
      player.url = this.sourceUrl;
    } catch (error) {
      this.handlePlayerError(describeError(error as Object));
    } finally {
      this.creatingPlayer = false;
    }
  }

  private handleState(state: media.AVPlayerState): void {
    if (this.disposed || this.avPlayer === undefined) {
      return;
    }
    const player = this.avPlayer;
    if (state === 'initialized') {
      player.surfaceId = this.surfaceId;
      this.preparePlayer();
    } else if (state === 'prepared') {
      this.isPreparing = false;
      this.isReady = true;
      this.applySpeed();
      const startMs = this.request !== undefined && this.request.startPositionMs !== undefined
        ? this.request.startPositionMs
        : 0;
      if (startMs > 0) {
        player.seek(Math.floor(startMs));
        this.currentMs = startMs;
      }
      this.playInternal();
    } else if (state === 'playing') {
      this.isPlaying = true;
      this.isPreparing = false;
      this.isReady = true;
      this.statusMessage = '正在播放';
    } else if (state === 'paused') {
      this.isPlaying = false;
    } else if (state === 'completed') {
      this.handleCompleted();
    } else if (state === 'stopped') {
      this.isPlaying = false;
    } else if (state === 'error') {
      this.isPlaying = false;
      if (this.errorMessage.length === 0) {
        this.errorMessage = '播放器进入错误状态。';
      }
    }
  }

  private async preparePlayer(): Promise<void> {
    if (this.avPlayer === undefined) {
      return;
    }
    try {
      await this.avPlayer.prepare();
    } catch (error) {
      this.handlePlayerError(describeError(error as Object));
    }
  }

  private async playInternal(): Promise<void> {
    if (this.avPlayer === undefined) {
      return;
    }
    try {
      await this.avPlayer.play();
      this.isPlaying = true;
    } catch (error) {
      this.handlePlayerError(describeError(error as Object));
    }
  }

  private async releasePlayer(): Promise<void> {
    const player = this.avPlayer;
    this.avPlayer = undefined;
    this.isPlaying = false;
    if (player === undefined) {
      return;
    }
    try {
      await player.release();
    } catch (error) {
      // 释放失败不覆盖页面状态。
    }
  }

  private handleTimeUpdate(time: number): void {
    if (this.disposed) {
      return;
    }
    if (!this.isScrubbing) {
      this.currentMs = Math.max(0, time);
    }
    if (this.avPlayer !== undefined && this.avPlayer.duration > 0) {
      this.durationMs = this.avPlayer.duration;
    }
    if (this.isPlaying) {
      const now = Date.now();
      if (now - this.lastHistorySaveMs >= 5000) {
        this.lastHistorySaveMs = now;
        this.persistHistory(false);
      }
    }
  }

  private handleCompleted(): void {
    this.isPlaying = false;
    if (this.durationMs > 0) {
      this.currentMs = this.durationMs;
    }
    this.statusMessage = '播放结束。';
    this.persistHistory(true);
  }

  private handlePlayerError(message: string): void {
    this.isPlaying = false;
    this.isPreparing = false;
    const detail = message.length === 0 ? '未知错误' : message;
    this.errorMessage = `播放失败：${detail}`;
    this.statusMessage = this.errorMessage;
    getRuntime().logger.warn(`播放失败：${detail}`);
  }

  private applySpeed(): void {
    if (this.avPlayer === undefined || !this.isReady) {
      return;
    }
    let speed: media.PlaybackSpeed = media.PlaybackSpeed.SPEED_FORWARD_1_00_X;
    if (this.rate === 0.5) {
      speed = media.PlaybackSpeed.SPEED_FORWARD_0_50_X;
    } else if (this.rate === 0.75) {
      speed = media.PlaybackSpeed.SPEED_FORWARD_0_75_X;
    } else if (this.rate === 1.25) {
      speed = media.PlaybackSpeed.SPEED_FORWARD_1_25_X;
    } else if (this.rate === 1.5) {
      speed = media.PlaybackSpeed.SPEED_FORWARD_1_50_X;
    } else if (this.rate === 2.0) {
      speed = media.PlaybackSpeed.SPEED_FORWARD_2_00_X;
    }
    try {
      this.avPlayer.setSpeed(speed);
    } catch (error) {
      this.errorMessage = `设置倍速失败：${describeError(error as Object)}`;
    }
  }

  private togglePlay(): void {
    if (this.avPlayer === undefined || !this.isReady) {
      return;
    }
    if (this.isPlaying) {
      this.pauseInternal();
      return;
    }
    if (this.durationMs > 0 && this.currentMs >= this.durationMs - 250) {
      this.avPlayer.seek(0);
      this.currentMs = 0;
    }
    this.playInternal();
  }

  private async pauseInternal(): Promise<void> {
    if (this.avPlayer === undefined) {
      return;
    }
    try {
      await this.avPlayer.pause();
      this.isPlaying = false;
    } catch (error) {
      this.errorMessage = `暂停失败：${describeError(error as Object)}`;
    }
  }

  private seekTo(ms: number): void {
    const upper = this.durationMs > 0 ? this.durationMs : ms;
    const target = Math.max(0, Math.min(ms, upper));
    this.currentMs = target;
    if (this.avPlayer !== undefined && this.isReady) {
      try {
        this.avPlayer.seek(Math.floor(target));
      } catch (error) {
        this.errorMessage = `跳转失败：${describeError(error as Object)}`;
      }
    }
  }

  private handleSliderChange(value: number, mode: SliderChangeMode): void {
    if (mode === SliderChangeMode.Begin) {
      this.isScrubbing = true;
      this.scrubMs = value;
    } else if (mode === SliderChangeMode.End) {
      this.isScrubbing = false;
      this.seekTo(value);
    } else {
      this.isScrubbing = true;
      this.scrubMs = value;
    }
  }

  private selectRate(value: number): void {
    this.rate = value;
    this.applySpeed();
  }

  private rateTitle(value: number): string {
    if (value === 0.5) {
      return '0.5×';
    }
    if (value === 0.75) {
      return '0.75×';
    }
    if (value === 1.0) {
      return '1.0×';
    }
    if (value === 1.25) {
      return '1.25×';
    }
    if (value === 1.5) {
      return '1.5×';
    }
    if (value === 2.0) {
      return '2.0×';
    }
    return `${value}×`;
  }

  private persistHistory(finished: boolean): void {
    const request = this.request;
    if (request === undefined || !playRequestHasHistoryIdentity(request)) {
      return;
    }
    const runtime = getRuntime();
    if (runtime.library === undefined) {
      return;
    }
    const posMs = Math.floor(Math.max(0, this.currentMs));
    const durMs = Math.floor(Math.max(0, this.durationMs));
    if (durMs <= 0 && !finished) {
      return;
    }
    const record: HistoryRecord = toHistoryFromRequest(
      request,
      posMs,
      durMs,
      finished || (durMs > 0 && posMs >= durMs - 1000)
    );
    this.saveHistoryRecord(record);
  }

  private async saveHistoryRecord(record: HistoryRecord): Promise<void> {
    const library = getRuntime().library;
    if (library === undefined) {
      return;
    }
    try {
      await library.saveHistory(record);
    } catch (error) {
      // 观看历史保存失败不影响播放。
    }
  }

  private displayMs(): number {
    return this.isScrubbing ? this.scrubMs : this.currentMs;
  }

  private goBack(): void {
    this.persistHistory(false);
    router.back();
  }

  build() {
    Column({ space: 12 }) {
      Row({ space: 8 }) {
        Button('返回')
          .fontSize(12)
          .backgroundColor('#E5E7EB')
          .fontColor('#111827')
          .onClick(() => {
            this.goBack();
          })
        Text(this.title)
          .fontSize(16)
          .fontWeight(FontWeight.Medium)
          .maxLines(1)
          .layoutWeight(1)
      }
      .width('100%')

      Stack() {
        XComponent({
          id: 'hvVideoSurface',
          type: XComponentType.SURFACE,
          controller: this.xController
        })
          .onLoad(() => {
            this.surfaceId = this.xController.getXComponentSurfaceId();
            this.startPlayerIfReady();
          })
          .width('100%')
          .height('100%')
        if (this.isPreparing) {
          Text('正在准备…')
            .fontSize(14)
            .fontColor('#FFFFFF')
        } else if (!this.isReady && this.errorMessage.length > 0) {
          Text(this.errorMessage)
            .fontSize(12)
            .fontColor('#FFFFFF')
            .padding(12)
        }
      }
      .width('100%')
      .height(220)
      .backgroundColor('#000000')
      .borderRadius(10)

      Row({ space: 8 }) {
        Text(formatMilliseconds(this.displayMs()))
          .fontSize(12)
          .width(56)
        Slider({
          value: this.displayMs(),
          min: 0,
          max: this.durationMs > 0 ? this.durationMs : 1,
          step: 1000
        })
          .onChange((value: number, mode: SliderChangeMode) => {
            this.handleSliderChange(value, mode);
          })
          .layoutWeight(1)
        Text(formatMilliseconds(this.durationMs))
          .fontSize(12)
          .width(56)
      }
      .width('100%')

      Row({ space: 8 }) {
        Button(this.isPlaying ? '暂停' : '播放')
          .fontSize(13)
          .enabled(this.isReady)
          .onClick(() => {
            this.togglePlay();
          })
        Text(this.isReady ? `AVPlayer · ${this.rateTitle(this.rate)}` : '准备中')
          .fontSize(12)
          .fontColor('#6B7280')
      }
      .width('100%')

      Scroll() {
        Row({ space: 6 }) {
          ForEach(PLAYER_RATES, (value: number) => {
            Button(this.rateTitle(value))
              .fontSize(11)
              .height(32)
              .backgroundColor(Math.abs(this.rate - value) < 0.001 ? '#2563EB' : '#E5E7EB')
              .fontColor(Math.abs(this.rate - value) < 0.001 ? '#FFFFFF' : '#111827')
              .onClick(() => {
                this.selectRate(value);
              })
          }, (value: number) => `${value}`)
        }
      }
      .scrollable(ScrollDirection.Horizontal)
      .scrollBar(BarState.Off)
      .width('100%')

      if (this.subtitle.length > 0) {
        Text(this.subtitle)
          .fontSize(12)
          .fontColor('#6B7280')
          .width('100%')
      }
      MessageArea({ status: this.statusMessage, error: this.errorMessage })
      Blank()
    }
    .padding(12)
    .width('100%')
    .height('100%')
    .backgroundColor('#F3F4F6')
    .alignItems(HorizontalAlign.Start)
  }
}
