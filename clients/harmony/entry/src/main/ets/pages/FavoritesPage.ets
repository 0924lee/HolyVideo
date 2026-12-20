// 本地收藏页（只存本机 SQLite，不回写外部站点）。
import { router } from '@kit.ArkUI';
import { FavoriteRecord, PlayRequest, formatEpochSeconds } from '../common/HvLogic';
import { getRuntime } from '../services/AppRuntime';
import { describeError } from '../services/HvCoreClient';
import { MessageArea } from '../views/SharedViews';

@Entry
@Component
struct FavoritesPage {
  @State favorites: FavoriteRecord[] = [];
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
      const list = await library.listFavorites();
      this.favorites = list;
      this.statusMessage = `共 ${list.length} 条收藏。`;
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
    this.isLoading = false;
  }

  play(favorite: FavoriteRecord): void {
    const request: PlayRequest = {
      title: favorite.title.length === 0 ? favorite.dramaId : favorite.title,
      subtitle: favorite.categoryTag,
      url: favorite.stream,
      catalogId: favorite.siteKey,
      itemKey: favorite.dramaId,
      startRate: 1.0
    };
    if (favorite.categoryTag.length > 0) {
      request.mediaType = favorite.categoryTag;
    }
    const runtime = getRuntime();
    runtime.pendingPlayRequest = request;
    router.pushUrl({ url: 'pages/PlayerPage' });
  }

  async remove(favorite: FavoriteRecord): Promise<void> {
    const runtime = getRuntime();
    const library = runtime.library;
    if (library === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    try {
      const removed = await library.removeFavorite(favorite.siteKey, favorite.dramaId);
      if (removed) {
        this.statusMessage = '已删除收藏。';
        await this.reload();
      } else {
        this.statusMessage = '收藏不存在或已删除。';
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
          Text('收藏')
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .width('100%')
          Text('收藏只保存在本机 SQLite，不会回写到任何外部站点。')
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

        if (this.favorites.length === 0) {
          Column() {
            Text(this.isLoading ? '正在加载…' : '还没有收藏。在目录片段行点击“收藏”即可添加。')
              .fontSize(12)
              .fontColor('#6B7280')
              .width('100%')
          }
          .padding(12)
          .backgroundColor('#FFFFFF')
          .borderRadius(12)
          .width('100%')
        } else {
          ForEach(this.favorites, (favorite: FavoriteRecord) => {
            Column({ space: 6 }) {
              Text(favorite.title.length === 0 ? favorite.dramaId : favorite.title)
                .fontSize(14)
                .fontWeight(FontWeight.Medium)
                .width('100%')
              Text(`${favorite.siteKey} · ${favorite.categoryTag.length === 0 ? '未分类' : favorite.categoryTag} · ${formatEpochSeconds(favorite.createdAt)}`)
                .fontSize(11)
                .fontColor('#6B7280')
                .width('100%')
              if (favorite.stream.length > 0) {
                Text(favorite.stream)
                  .fontSize(10)
                  .fontColor('#6B7280')
                  .maxLines(2)
                  .width('100%')
              }
              Row({ space: 8 }) {
                Button('播放')
                  .fontSize(12)
                  .onClick(() => {
                    this.play(favorite);
                  })
                Button('删除')
                  .fontSize(12)
                  .backgroundColor('#FEE2E2')
                  .fontColor('#DC2626')
                  .onClick(() => {
                    this.remove(favorite);
                  })
              }
              .width('100%')
            }
            .padding(12)
            .backgroundColor('#FFFFFF')
            .borderRadius(12)
            .width('100%')
            .alignItems(HorizontalAlign.Start)
          }, (favorite: FavoriteRecord) => `${favorite.siteKey}:${favorite.dramaId}`)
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
