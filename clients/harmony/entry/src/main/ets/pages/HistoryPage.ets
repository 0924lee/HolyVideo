// 观看历史页：继续播放并写回本机 SQLite。
import { router } from '@kit.ArkUI';
import {
  HistoryRecord,
  PlayRequest,
  formatEpochSeconds,
  formatMilliseconds
} from '../common/HvLogic';
import { getRuntime } from '../services/AppRuntime';
import { describeError } from '../services/HvCoreClient';
import { MessageArea } from '../views/SharedViews';

@Entry
@Component
struct HistoryPage {
  @State history: HistoryRecord[] = [];
  @State statusMessage: string = '';
  @State errorMessage: string = '';
  @State isLoading: boolean = false;

  aboutToAppear(): void {
    this.reload();
  }

  onPageShow(): void {
    this.reload();
  }

  async reload(): Promise<void> {
    const runtime = getRuntime();
    const library = runtime.library;
    if (library === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    this.isLoading = true;
    this.errorMessage = '';
    try {
      const list = await library.listHistory();
      this.history = list;
      this.statusMessage = `共 ${list.length} 条历史。`;
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
    this.isLoading = false;
  }

  progressLine(record: HistoryRecord): string {
    const progress = formatMilliseconds(record.positionMs);
    const total = record.durationMs > 0 ? formatMilliseconds(record.durationMs) : '--:--';
    const tag = record.categoryTag.length === 0 ? '未分类' : record.categoryTag;
    return `${progress} / ${total} · ${tag} · 站点 ${record.siteKey}`;
  }

  play(record: HistoryRecord): void {
    const request: PlayRequest = {
      title: record.title.length === 0 ? record.dramaId : record.title,
      subtitle: record.episodeTitle,
      url: record.stream,
      catalogId: record.siteKey,
      itemKey: record.dramaId,
      startRate: 1.0
    };
    if (record.coverUrl.length > 0) {
      request.previewImageUrl = record.coverUrl;
    }
    if (record.categoryTag.length > 0) {
      request.mediaType = record.categoryTag;
    }
    if (record.positionMs > 0) {
      request.startPositionMs = record.positionMs;
    }
    const runtime = getRuntime();
    runtime.pendingPlayRequest = request;
    router.pushUrl({ url: 'pages/PlayerPage' });
  }

  async remove(record: HistoryRecord): Promise<void> {
    const runtime = getRuntime();
    const library = runtime.library;
    if (library === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    try {
      const removed = await library.removeHistory(record.siteKey, record.dramaId);
      if (removed) {
        this.statusMessage = '已删除历史记录。';
        await this.reload();
      } else {
        this.statusMessage = '历史记录不存在或已删除。';
      }
      this.errorMessage = '';
    } catch (error) {
      this.errorMessage = `删除失败：${describeError(error as Object)}`;
    }
  }

  build() {
    Scroll() {
      Column({ space: 12 }) {
        Column({ space: 8 }) {
          Text('观看历史')
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .width('100%')
          Text('播放器会定期保存本机观看进度（SQLite），历史记录不会回写外部站点。')
            .fontSize(12)
            .fontColor('#6B7280')
            .width('100%')
          Button('刷新')
            .backgroundColor('#E5E7EB')
            .fontColor('#111827')
            .onClick(() => {
              this.reload();
            })
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        if (this.history.length === 0) {
          Column() {
            Text(this.isLoading ? '正在加载…' : '还没有观看历史。播放目录片段后会在这里记录进度。')
              .fontSize(12)
              .fontColor('#6B7280')
              .width('100%')
          }
          .padding(12)
          .backgroundColor('#FFFFFF')
          .borderRadius(12)
          .width('100%')
        } else {
          ForEach(this.history, (record: HistoryRecord) => {
            Column({ space: 6 }) {
              Text(record.title.length === 0 ? record.dramaId : record.title)
                .fontSize(14)
                .fontWeight(FontWeight.Medium)
                .width('100%')
              Text(this.progressLine(record))
                .fontSize(11)
                .fontColor('#6B7280')
                .width('100%')
              Text(`最近观看：${formatEpochSeconds(record.lastWatchedAt)}`)
                .fontSize(11)
                .fontColor('#6B7280')
                .width('100%')
              Row({ space: 8 }) {
                Button('继续播放')
                  .fontSize(12)
                  .onClick(() => {
                    this.play(record);
                  })
                Button('删除')
                  .fontSize(12)
                  .backgroundColor('#FEE2E2')
                  .fontColor('#DC2626')
                  .onClick(() => {
                    this.remove(record);
                  })
              }
              .width('100%')
            }
            .padding(12)
            .backgroundColor('#FFFFFF')
            .borderRadius(12)
            .width('100%')
            .alignItems(HorizontalAlign.Start)
          }, (record: HistoryRecord) => `${record.siteKey}:${record.dramaId}`)
        }

        MessageArea({ status: this.statusMessage, error: this.errorMessage })
      }
      .padding(12)
      .width('100%')
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#F3F4F6')
  }
}
