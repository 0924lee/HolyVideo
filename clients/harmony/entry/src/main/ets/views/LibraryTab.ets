// 片库首页：目录列表、JSON 导入、收藏/历史入口。
import { router } from '@kit.ArkUI';
import {
  CatalogRecord,
  CatalogRouteParams,
  catalogDisplayTitle,
  catalogSummary
} from '../common/HvLogic';
import { getRuntime } from '../services/AppRuntime';
import { describeError } from '../services/HvCoreClient';
import { pickTextFile } from '../services/FileService';
import { MessageArea } from './SharedViews';

@Component
export struct LibraryTab {
  @State catalogs: CatalogRecord[] = [];
  @State statusMessage: string = '';
  @State errorMessage: string = '';
  @State isLoading: boolean = false;

  aboutToAppear(): void {
    this.reload();
  }

  async reload(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.catalogs;
    if (service === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    this.isLoading = true;
    this.errorMessage = '';
    try {
      const list = await service.listCatalogs();
      this.catalogs = list;
      this.statusMessage = `共 ${list.length} 个目录。`;
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
    this.isLoading = false;
  }

  async importJson(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.catalogs;
    if (service === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    this.isLoading = true;
    this.errorMessage = '';
    try {
      const picked = await pickTextFile(runtime.context, ['.json', '.txt']);
      if (picked === undefined) {
        this.statusMessage = '已取消选择文件。';
        this.isLoading = false;
        return;
      }
      const imported = await service.importCatalog(picked.text, picked.name);
      this.statusMessage = `已导入目录：${catalogDisplayTitle(imported.record)}（${imported.record.clipCount} 个片段）。`;
      const list = await service.listCatalogs();
      this.catalogs = list;
      runtime.logger.info(`已导入目录：${imported.record.id}`);
    } catch (error) {
      this.errorMessage = `导入失败：${describeError(error as Object)}`;
    }
    this.isLoading = false;
  }

  openCatalog(catalogId: string): void {
    const params: CatalogRouteParams = { catalogId: catalogId };
    router.pushUrl({ url: 'pages/CatalogDetailPage', params: params });
  }

  build() {
    Scroll() {
      Column({ space: 12 }) {
        Column({ space: 8 }) {
          Text('本地片库')
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .width('100%')
          Text('导入/导出 HolyVideo JSON，浏览本机目录与片段，搜索、筛选、分组与收藏；收藏和历史只保存在本机 SQLite，不回写外部站点。')
            .fontSize(12)
            .fontColor('#6B7280')
            .width('100%')
          Row({ space: 8 }) {
            Button('导入 JSON')
              .onClick(() => {
                this.importJson();
              })
            Button('刷新')
              .backgroundColor('#E5E7EB')
              .fontColor('#111827')
              .onClick(() => {
                this.reload();
              })
            if (this.isLoading) {
              Text('加载中…').fontSize(12).fontColor('#6B7280')
            }
          }
          .width('100%')
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        Column({ space: 8 }) {
          Text('快捷入口')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          Row({ space: 8 }) {
            Button('收藏')
              .backgroundColor('#E5E7EB')
              .fontColor('#111827')
              .onClick(() => {
                router.pushUrl({ url: 'pages/FavoritesPage' });
              })
            Button('观看历史')
              .backgroundColor('#E5E7EB')
              .fontColor('#111827')
              .onClick(() => {
                router.pushUrl({ url: 'pages/HistoryPage' });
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
          Text(`目录（${this.catalogs.length}）`)
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          if (this.catalogs.length === 0) {
            Text(this.isLoading ? '正在加载…' : '还没有导入目录。点击“导入 JSON”选择 HolyVideo 目录文件，或在“采集”页生成并导入目录。')
              .fontSize(12)
              .fontColor('#6B7280')
              .width('100%')
          } else {
            ForEach(this.catalogs, (catalog: CatalogRecord) => {
              Column({ space: 3 }) {
                Text(catalogDisplayTitle(catalog))
                  .fontSize(15)
                  .fontWeight(FontWeight.Medium)
                  .width('100%')
                Text(catalogSummary(catalog))
                  .fontSize(12)
                  .fontColor('#6B7280')
                  .width('100%')
                if (catalog.sourceAccounts.length > 0) {
                  Text(`@${catalog.sourceAccounts}`)
                    .fontSize(11)
                    .fontColor('#6B7280')
                    .width('100%')
                }
              }
              .padding({ top: 8, bottom: 8 })
              .width('100%')
              .onClick(() => {
                this.openCatalog(catalog.id);
              })
            }, (catalog: CatalogRecord) => catalog.id)
          }
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        MessageArea({ status: this.statusMessage, error: this.errorMessage })
      }
      .padding(12)
      .width('100%')
    }
    .width('100%')
    .height('100%')
  }
}
