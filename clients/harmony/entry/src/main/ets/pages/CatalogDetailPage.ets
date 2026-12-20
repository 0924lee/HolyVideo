// 目录详情：搜索、筛选、分组、片段播放、收藏、导出 JSON 与删除目录。
import { router } from '@kit.ArkUI';
import {
  CatalogRecord,
  CatalogRouteParams,
  ClipGroup,
  ClipRecord,
  FILTER_ALL,
  FILTER_PIKPAK,
  FILTER_PLAYABLE,
  FILTER_TELEGRAM,
  FILTER_VIDEO,
  GROUP_ACCOUNT,
  GROUP_DATE,
  GROUP_MEDIA_TYPE,
  GROUP_NONE,
  HistoryRecord,
  PlayRequest,
  buildPlayRequest,
  catalogDisplayTitle,
  catalogSummary,
  clipDisplayTitle,
  clipResolutionLabel,
  filterAndGroupClips,
  formatMilliseconds,
  toFavorite
} from '../common/HvLogic';
import { getRuntime } from '../services/AppRuntime';
import { describeError } from '../services/HvCoreClient';
import { saveTextFile } from '../services/FileService';
import { MessageArea, TagChip } from '../views/SharedViews';

const FILTER_MODES: string[] = [FILTER_ALL, FILTER_PLAYABLE, FILTER_VIDEO, FILTER_PIKPAK, FILTER_TELEGRAM];
const GROUP_MODES: string[] = [GROUP_NONE, GROUP_ACCOUNT, GROUP_MEDIA_TYPE, GROUP_DATE];

@Entry
@Component
struct CatalogDetailPage {
  @State catalogId: string = '';
  @State catalog: CatalogRecord | undefined = undefined;
  @State clips: ClipRecord[] = [];
  @State favoriteKeys: string[] = [];
  @State history: HistoryRecord[] = [];
  @State searchText: string = '';
  @State filterMode: string = FILTER_ALL;
  @State groupBy: string = GROUP_NONE;
  @State statusMessage: string = '';
  @State errorMessage: string = '';
  @State isLoading: boolean = false;

  aboutToAppear(): void {
    const params = router.getParams() as CatalogRouteParams;
    if (params === undefined || params === null || params.catalogId === undefined) {
      this.errorMessage = '缺少目录参数。';
      return;
    }
    this.catalogId = params.catalogId;
    this.reloadAll();
  }

  onPageShow(): void {
    if (this.catalogId.length > 0) {
      this.loadLibraryState();
    }
  }

  async reloadAll(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.catalogs;
    if (service === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    this.isLoading = true;
    this.errorMessage = '';
    try {
      const record = await service.getCatalog(this.catalogId);
      if (record !== null) {
        this.catalog = record;
      }
      const clips = await service.loadClips(this.catalogId);
      this.clips = clips;
      this.statusMessage = `${this.catalog !== undefined ? catalogDisplayTitle(this.catalog) : this.catalogId}：${clips.length} 个片段。`;
      await this.loadLibraryState();
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
    this.isLoading = false;
  }

  async loadLibraryState(): Promise<void> {
    const runtime = getRuntime();
    const library = runtime.library;
    if (library === undefined) {
      return;
    }
    try {
      const favorites = await library.listFavorites();
      const keys: string[] = [];
      for (const favorite of favorites) {
        if (favorite.siteKey === this.catalogId) {
          keys.push(favorite.dramaId);
        }
      }
      this.favoriteKeys = keys;
    } catch (error) {
      // 收藏读取失败不影响片段浏览。
    }
    try {
      this.history = await library.listHistory();
    } catch (error) {
      // 历史读取失败不影响片段浏览。
    }
  }

  groups(): ClipGroup[] {
    return filterAndGroupClips(this.clips, this.searchText, this.filterMode, this.groupBy);
  }

  titleText(): string {
    if (this.catalog === undefined) {
      return this.catalogId;
    }
    return catalogDisplayTitle(this.catalog);
  }

  summaryText(): string {
    if (this.catalog === undefined) {
      return '';
    }
    return catalogSummary(this.catalog);
  }

  accountsText(): string {
    if (this.catalog === undefined || this.catalog.sourceAccounts.length === 0) {
      return '';
    }
    return `账号：@${this.catalog.sourceAccounts}`;
  }

  historyPosition(itemKey: string): number {
    for (const record of this.history) {
      if (record.siteKey === this.catalogId && record.dramaId === itemKey) {
        return record.positionMs;
      }
    }
    return 0;
  }

  metaLine(clip: ClipRecord): string {
    const parts: string[] = [];
    if (clip.account.length > 0) {
      parts.push(`@${clip.account}`);
    }
    if (clip.postId.length > 0) {
      parts.push(`帖子 ${clip.postId}`);
    }
    if (clip.createdAtShanghai.length > 0) {
      parts.push(clip.createdAtShanghai);
    }
    return parts.join(' · ');
  }

  async toggleFavorite(clip: ClipRecord): Promise<void> {
    const runtime = getRuntime();
    const library = runtime.library;
    if (library === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    try {
      if (this.favoriteKeys.includes(clip.itemKey)) {
        const removed = await library.removeFavorite(this.catalogId, clip.itemKey);
        if (removed) {
          const next: string[] = [];
          for (const key of this.favoriteKeys) {
            if (key !== clip.itemKey) {
              next.push(key);
            }
          }
          this.favoriteKeys = next;
          this.statusMessage = '已取消收藏。';
        }
      } else {
        await library.addFavorite(toFavorite(clip));
        const next = this.favoriteKeys.slice();
        next.push(clip.itemKey);
        this.favoriteKeys = next;
        this.statusMessage = `已收藏：${clipDisplayTitle(clip)}`;
      }
      this.errorMessage = '';
    } catch (error) {
      this.errorMessage = `收藏操作失败：${describeError(error as Object)}`;
    }
  }

  playClip(clip: ClipRecord): void {
    const runtime = getRuntime();
    const position = this.historyPosition(clip.itemKey);
    const request: PlayRequest = buildPlayRequest(clip, this.catalog, position > 0 ? position : undefined);
    runtime.pendingPlayRequest = request;
    router.pushUrl({ url: 'pages/PlayerPage' });
  }

  async exportCatalog(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.catalogs;
    if (service === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    this.errorMessage = '';
    try {
      const json = await service.exportCatalogJson(this.catalogId);
      const uri = await saveTextFile(runtime.context, `${this.catalogId}.json`, json);
      this.statusMessage = uri === undefined ? '已取消导出。' : '已导出目录 JSON。';
    } catch (error) {
      this.errorMessage = `导出失败：${describeError(error as Object)}`;
    }
  }

  async deleteCatalog(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.catalogs;
    if (service === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    this.errorMessage = '';
    try {
      const deleted = await service.deleteCatalog(this.catalogId);
      if (deleted) {
        this.statusMessage = '已删除目录记录。';
        router.back();
      } else {
        this.statusMessage = '目录不存在或已被删除。';
      }
    } catch (error) {
      this.errorMessage = `删除失败：${describeError(error as Object)}`;
    }
  }

  filterLabel(mode: string): string {
    if (mode === FILTER_PLAYABLE) {
      return '可播放';
    }
    if (mode === FILTER_VIDEO) {
      return '视频';
    }
    if (mode === FILTER_PIKPAK) {
      return 'PikPak';
    }
    if (mode === FILTER_TELEGRAM) {
      return 'Telegram';
    }
    return '全部';
  }

  groupLabel(mode: string): string {
    if (mode === GROUP_ACCOUNT) {
      return '按账号';
    }
    if (mode === GROUP_MEDIA_TYPE) {
      return '按类型';
    }
    if (mode === GROUP_DATE) {
      return '按日期';
    }
    return '不分组';
  }

  filterButton(mode: string): void {
    this.filterMode = mode;
  }

  groupButton(mode: string): void {
    this.groupBy = mode;
  }

  build() {
    Scroll() {
      Column({ space: 12 }) {
        Column({ space: 6 }) {
          Text(this.titleText())
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .width('100%')
          if (this.summaryText().length > 0) {
            Text(this.summaryText())
              .fontSize(12)
              .fontColor('#6B7280')
              .width('100%')
          }
          if (this.accountsText().length > 0) {
            Text(this.accountsText())
              .fontSize(11)
              .fontColor('#6B7280')
              .width('100%')
          }
          Row({ space: 8 }) {
            Button('导出 JSON')
              .backgroundColor('#E5E7EB')
              .fontColor('#111827')
              .onClick(() => {
                this.exportCatalog();
              })
            Button('删除目录')
              .backgroundColor('#FEE2E2')
              .fontColor('#DC2626')
              .onClick(() => {
                this.deleteCatalog();
              })
          }
          .width('100%')
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        Column({ space: 8 }) {
          Text('搜索、筛选与分组')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          TextInput({ text: this.searchText, placeholder: '搜索标题 / 账号 / 帖子 id' })
            .onChange((value: string) => {
              this.searchText = value;
            })
            .width('100%')
          Row({ space: 6 }) {
            ForEach(FILTER_MODES,
              (mode: string) => {
                Button(this.filterLabel(mode))
                  .fontSize(12)
                  .backgroundColor(this.filterMode === mode ? '#2563EB' : '#E5E7EB')
                  .fontColor(this.filterMode === mode ? '#FFFFFF' : '#111827')
                  .onClick(() => {
                    this.filterButton(mode);
                  })
              }, (mode: string) => mode)
          }
          .width('100%')
          Row({ space: 6 }) {
            ForEach(GROUP_MODES,
              (mode: string) => {
                Button(this.groupLabel(mode))
                  .fontSize(12)
                  .backgroundColor(this.groupBy === mode ? '#2563EB' : '#E5E7EB')
                  .fontColor(this.groupBy === mode ? '#FFFFFF' : '#111827')
                  .onClick(() => {
                    this.groupButton(mode);
                  })
              }, (mode: string) => mode)
          }
          .width('100%')
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        if (this.groups().length === 0) {
          Column() {
            Text(this.isLoading ? '正在加载片段…' : '没有匹配的片段。')
              .fontSize(12)
              .fontColor('#6B7280')
              .width('100%')
          }
          .padding(12)
          .backgroundColor('#FFFFFF')
          .borderRadius(12)
          .width('100%')
        } else {
          ForEach(this.groups(), (group: ClipGroup) => {
            Column({ space: 8 }) {
              Text(this.groupBy === GROUP_NONE ? `片段（${group.items.length}）` : `${group.title}（${group.items.length}）`)
                .fontSize(15)
                .fontWeight(FontWeight.Medium)
                .width('100%')
              ForEach(group.items, (clip: ClipRecord) => {
                Column({ space: 6 }) {
                  Text(clipDisplayTitle(clip))
                    .fontSize(14)
                    .fontWeight(FontWeight.Medium)
                    .maxLines(2)
                    .width('100%')
                  if (this.metaLine(clip).length > 0) {
                    Text(this.metaLine(clip))
                      .fontSize(11)
                      .fontColor('#6B7280')
                      .maxLines(2)
                      .width('100%')
                  }
                  Row({ space: 4 }) {
                    if (clip.mediaType.length > 0) {
                      TagChip({ text: clip.mediaType })
                    }
                    if (clip.possiblySensitive) {
                      TagChip({ text: '敏感' })
                    }
                    if (clip.durationLabel.length > 0) {
                      TagChip({ text: clip.durationLabel })
                    }
                    if (clipResolutionLabel(clip).length > 0) {
                      TagChip({ text: clipResolutionLabel(clip) })
                    }
                  }
                  .width('100%')
                  Row({ space: 8 }) {
                    Button('播放')
                      .fontSize(12)
                      .onClick(() => {
                        this.playClip(clip);
                      })
                    Button(this.favoriteKeys.includes(clip.itemKey) ? '取消收藏' : '收藏')
                      .fontSize(12)
                      .backgroundColor('#E5E7EB')
                      .fontColor('#111827')
                      .onClick(() => {
                        this.toggleFavorite(clip);
                      })
                    if (this.historyPosition(clip.itemKey) > 0) {
                      Text(`上次进度 ${formatMilliseconds(this.historyPosition(clip.itemKey))}`)
                        .fontSize(11)
                        .fontColor('#6B7280')
                    }
                  }
                  .width('100%')
                }
                .padding(10)
                .backgroundColor('#F9FAFB')
                .borderRadius(10)
                .width('100%')
              }, (clip: ClipRecord) => clip.itemKey)
            }
            .padding(12)
            .backgroundColor('#FFFFFF')
            .borderRadius(12)
            .width('100%')
            .alignItems(HorizontalAlign.Start)
          }, (group: ClipGroup) => group.key)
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
