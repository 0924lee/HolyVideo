// 插件源页：内置 park_runtime.js / leehaven.js，加载/首页/搜索/详情/分集/播放与 ArkWeb 辅助入口。
import { router } from '@kit.ArkUI';
import {
  PlayRequest,
  PluginChapter,
  PluginDetail,
  PluginItem,
  PluginManifest,
  PluginPageResult,
  PluginVideo,
  SETTING_KEYS_PLUGIN_LAST_KEY,
  parseNonNegativeInt,
  pluginDetailSummary,
  pluginManifestSummary,
  pluginVideoLabel
} from '../common/HvLogic';
import { getRuntime } from '../services/AppRuntime';
import { describeError } from '../services/HvCoreClient';
import { readRawFileText } from '../services/FileService';
import { MessageArea, TagChip } from '../views/SharedViews';

@Component
export struct PluginTab {
  @State pluginKey: string = 'Leehaven';
  @State script: string = '';
  @State loadedKey: string = '';
  @State manifest: PluginManifest | undefined = undefined;
  @State feedKey: string = 'home';
  @State pageText: string = '1';
  @State searchKeyword: string = '';
  @State items: PluginItem[] = [];
  @State detail: PluginDetail | undefined = undefined;
  @State selectedEpisode: string = '_';
  @State videos: PluginVideo[] = [];
  @State resourceSummary: string = '';
  @State statusMessage: string = '';
  @State errorMessage: string = '';
  @State isBusy: boolean = false;

  aboutToAppear(): void {
    const runtime = getRuntime();
    let runtimeText = 'park_runtime.js 缺失';
    let sampleText = 'leehaven.js 缺失';
    try {
      const runtimeBytes = runtime.context.resourceManager.getRawFileContentSync('park_runtime.js');
      runtimeText = `park_runtime.js 已随包（${runtimeBytes.length} 字节）`;
    } catch (error) {
      runtimeText = 'park_runtime.js 缺失';
    }
    try {
      const sampleBytes = runtime.context.resourceManager.getRawFileContentSync('leehaven.js');
      sampleText = `leehaven.js 已随包（${sampleBytes.length} 字节）`;
    } catch (error) {
      sampleText = 'leehaven.js 缺失';
    }
    this.resourceSummary = `内置资源：${runtimeText} · ${sampleText}（运行时由 core 内嵌 rquickjs 执行）`;
    this.loadLastKey();
  }

  async loadLastKey(): Promise<void> {
    const runtime = getRuntime();
    if (runtime.settings === undefined) {
      return;
    }
    try {
      const saved = await runtime.settings.get(SETTING_KEYS_PLUGIN_LAST_KEY);
      if (saved !== undefined && saved.length > 0) {
        this.pluginKey = saved;
      }
    } catch (error) {
      // 忽略读取失败。
    }
  }

  loadSampleScript(): void {
    const runtime = getRuntime();
    try {
      this.script = readRawFileText(runtime.context, 'leehaven.js');
      this.statusMessage = '已载入内置 leehaven.js 脚本。';
      this.errorMessage = '';
    } catch (error) {
      this.errorMessage = `读取内置脚本失败：${describeError(error as Object)}`;
    }
  }

  feedOptions(): string[] {
    if (this.manifest !== undefined && this.manifest.feeds !== undefined && this.manifest.feeds !== null && this.manifest.feeds.length > 0) {
      const keys: string[] = [];
      for (const feed of this.manifest.feeds) {
        if (feed.key.length > 0) {
          keys.push(feed.key);
        }
      }
      if (keys.length > 0) {
        return keys;
      }
    }
    return [this.feedKey.length > 0 ? this.feedKey : 'home'];
  }

  async loadPlugin(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.plugins;
    if (service === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    const trimmedKey = this.pluginKey.trim();
    if (trimmedKey.length === 0) {
      this.errorMessage = '请填写插件 key。';
      return;
    }
    if (this.script.trim().length === 0) {
      this.errorMessage = '请先粘贴或载入 Park 插件脚本。';
      return;
    }
    this.isBusy = true;
    this.errorMessage = '';
    try {
      const loaded = await service.load(trimmedKey, this.script);
      this.manifest = loaded;
      this.loadedKey = trimmedKey;
      this.detail = undefined;
      this.items = [];
      this.videos = [];
      if (loaded.defaultFeed !== undefined && loaded.defaultFeed.length > 0) {
        this.feedKey = loaded.defaultFeed;
      } else if (loaded.feeds !== undefined && loaded.feeds !== null && loaded.feeds.length > 0) {
        this.feedKey = loaded.feeds[0].key;
      } else {
        this.feedKey = 'home';
      }
      this.statusMessage = `已加载插件：${loaded.name}`;
      if (runtime.settings !== undefined) {
        try {
          await runtime.settings.set(SETTING_KEYS_PLUGIN_LAST_KEY, trimmedKey);
        } catch (error) {
          // 保存最近 key 失败不影响加载。
        }
      }
      runtime.logger.info(`已加载插件 ${trimmedKey}`);
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
    this.isBusy = false;
  }

  async unloadPlugin(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.plugins;
    if (service === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    if (this.loadedKey.length === 0) {
      this.statusMessage = '当前没有已加载的插件。';
      return;
    }
    this.errorMessage = '';
    try {
      const unloaded = await service.unload(this.loadedKey);
      this.statusMessage = unloaded ? '已卸载插件。' : '插件不存在或已卸载。';
      this.loadedKey = '';
      this.manifest = undefined;
      this.detail = undefined;
      this.items = [];
      this.videos = [];
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
  }

  async loadFeed(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.plugins;
    if (service === undefined || this.loadedKey.length === 0) {
      this.errorMessage = this.loadedKey.length === 0 ? '请先加载插件。' : runtime.unavailableMessage();
      return;
    }
    const page = parseNonNegativeInt(this.pageText);
    if (page <= 0) {
      this.errorMessage = '页码必须是非负整数（从 1 开始）。';
      return;
    }
    this.isBusy = true;
    this.errorMessage = '';
    try {
      const result: PluginPageResult = await service.feed(this.loadedKey, this.feedKey, page);
      this.items = result.items;
      this.statusMessage = `首页 “${this.feedKey}” 第 ${result.page} 页：${result.items.length} 条（下一页=${result.hasNext ? '是' : '否'}）。`;
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
    this.isBusy = false;
  }

  async searchPlugins(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.plugins;
    if (service === undefined || this.loadedKey.length === 0) {
      this.errorMessage = this.loadedKey.length === 0 ? '请先加载插件。' : runtime.unavailableMessage();
      return;
    }
    const keyword = this.searchKeyword.trim();
    if (keyword.length === 0) {
      this.errorMessage = '请输入搜索关键词。';
      return;
    }
    const page = parseNonNegativeInt(this.pageText);
    if (page <= 0) {
      this.errorMessage = '页码必须是非负整数（从 1 开始）。';
      return;
    }
    this.isBusy = true;
    this.errorMessage = '';
    try {
      const result: PluginPageResult = await service.search(this.loadedKey, keyword, page);
      this.items = result.items;
      this.statusMessage = `搜索 “${keyword}” 第 ${result.page} 页：${result.items.length} 条。`;
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
    this.isBusy = false;
  }

  async loadDetail(item: PluginItem): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.plugins;
    if (service === undefined || this.loadedKey.length === 0) {
      this.errorMessage = this.loadedKey.length === 0 ? '请先加载插件。' : runtime.unavailableMessage();
      return;
    }
    if (item.id.trim().length === 0) {
      this.errorMessage = '该条目没有 id，无法获取详情。';
      return;
    }
    this.isBusy = true;
    this.errorMessage = '';
    try {
      const detail = await service.detail(this.loadedKey, item.id);
      this.detail = detail;
      this.videos = [];
      if (detail.chapters.length > 0) {
        this.selectedEpisode = detail.chapters[0].id;
      } else {
        this.selectedEpisode = '_';
      }
      this.statusMessage = `已获取详情：${detail.title.length === 0 ? detail.id : detail.title}`;
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
    this.isBusy = false;
  }

  async loadVideos(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.plugins;
    if (service === undefined || this.loadedKey.length === 0 || this.detail === undefined) {
      this.errorMessage = '请先加载插件并获取作品详情。';
      return;
    }
    this.isBusy = true;
    this.errorMessage = '';
    try {
      const videos = await service.videos(this.loadedKey, this.detail.id, this.selectedEpisode);
      this.videos = videos;
      this.statusMessage = `已提取 ${videos.length} 个播放地址。`;
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
    this.isBusy = false;
  }

  playVideo(video: PluginVideo): void {
    if (video.url.length === 0) {
      this.errorMessage = '该视频地址为空。';
      return;
    }
    const titlePart = this.detail !== undefined && this.detail.title.length > 0 ? `${this.detail.title} · ` : '';
    const request: PlayRequest = {
      title: `${titlePart}${pluginVideoLabel(video)}`,
      subtitle: '插件源播放地址',
      url: video.url,
      mediaType: 'plugin',
      startRate: 1.0
    };
    if (video.headers !== undefined && video.headers !== null) {
      request.headers = video.headers;
    }
    getRuntime().pendingPlayRequest = request;
    router.pushUrl({ url: 'pages/PlayerPage' });
  }

  build() {
    Scroll() {
      Column({ space: 12 }) {
        Column({ space: 6 }) {
          Text('插件源（Park 脚本）')
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .width('100%')
          Text('由 core 内嵌 rquickjs 执行 park_runtime.js 与 Park 插件脚本，支持加载、首页、搜索、详情、分集与播放地址提取。')
            .fontSize(12)
            .fontColor('#6B7280')
            .width('100%')
          Text(this.resourceSummary)
            .fontSize(11)
            .fontColor('#6B7280')
            .width('100%')
          Button('打开 ArkWeb 网页嗅探')
            .fontSize(12)
            .backgroundColor('#E5E7EB')
            .fontColor('#111827')
            .onClick(() => {
              router.pushUrl({ url: 'pages/WebSniffPage' });
            })
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        Column({ space: 8 }) {
          Text('加载插件脚本')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          TextInput({ text: this.pluginKey, placeholder: '插件 key（例如 Leehaven）' })
            .onChange((value: string) => {
              this.pluginKey = value;
            })
            .width('100%')
          TextArea({ text: this.script, placeholder: '粘贴 Park 插件脚本' })
            .onChange((value: string) => {
              this.script = value;
            })
            .height(140)
            .width('100%')
          Row({ space: 8 }) {
            Button('载入内置 Leehaven')
              .fontSize(12)
              .backgroundColor('#E5E7EB')
              .fontColor('#111827')
              .onClick(() => {
                this.loadSampleScript();
              })
            Button('加载插件')
              .fontSize(12)
              .onClick(() => {
                this.loadPlugin();
              })
            Button('卸载插件')
              .fontSize(12)
              .backgroundColor('#E5E7EB')
              .fontColor('#111827')
              .onClick(() => {
                this.unloadPlugin();
              })
            if (this.isBusy) {
              Text('处理中…').fontSize(11).fontColor('#6B7280')
            }
          }
          .width('100%')
          if (this.manifest !== undefined) {
            Text(pluginManifestSummary(this.manifest))
              .fontSize(12)
              .fontColor('#6B7280')
              .width('100%')
          }
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        if (this.manifest !== undefined) {
          Column({ space: 8 }) {
            Text('首页 / 搜索')
              .fontSize(15)
              .fontWeight(FontWeight.Medium)
              .width('100%')
            Row({ space: 6 }) {
              ForEach(this.feedOptions(), (feed: string) => {
                Button(feed)
                  .fontSize(11)
                  .backgroundColor(this.feedKey === feed ? '#2563EB' : '#E5E7EB')
                  .fontColor(this.feedKey === feed ? '#FFFFFF' : '#111827')
                  .onClick(() => {
                    this.feedKey = feed;
                  })
              }, (feed: string) => feed)
            }
            .width('100%')
            Row({ space: 8 }) {
              Text('页码').fontSize(12)
              TextInput({ text: this.pageText, placeholder: '1' })
                .onChange((value: string) => {
                  this.pageText = value;
                })
                .width(70)
              Button('拉取首页')
                .fontSize(12)
                .onClick(() => {
                  this.loadFeed();
                })
            }
            .width('100%')
            Row({ space: 8 }) {
              TextInput({ text: this.searchKeyword, placeholder: '搜索关键词' })
                .onChange((value: string) => {
                  this.searchKeyword = value;
                })
                .layoutWeight(1)
              Button('搜索')
                .fontSize(12)
                .onClick(() => {
                  this.searchPlugins();
                })
            }
            .width('100%')
            if (this.items.length === 0) {
              Text('没有条目。列表只展示当前页结果。')
                .fontSize(11)
                .fontColor('#6B7280')
                .width('100%')
            } else {
              ForEach(this.items, (item: PluginItem) => {
                Row({ space: 8 }) {
                  Column({ space: 2 }) {
                    Text(item.title.length === 0 ? item.id : item.title)
                      .fontSize(13)
                      .fontWeight(FontWeight.Medium)
                      .width('100%')
                    Text(item.description.length === 0 ? `id：${item.id}` : `id：${item.id} · ${item.description}`)
                      .fontSize(11)
                      .fontColor('#6B7280')
                      .maxLines(2)
                      .width('100%')
                  }
                  .layoutWeight(1)
                  .alignItems(HorizontalAlign.Start)
                  Button('详情')
                    .fontSize(11)
                    .backgroundColor('#E5E7EB')
                    .fontColor('#111827')
                    .onClick(() => {
                      this.loadDetail(item);
                    })
                }
                .width('100%')
                .padding({ top: 4, bottom: 4 })
              }, (item: PluginItem) => `${item.id}:${item.title}`)
            }
          }
          .padding(12)
          .backgroundColor('#FFFFFF')
          .borderRadius(12)
          .width('100%')
          .alignItems(HorizontalAlign.Start)
        }

        if (this.detail !== undefined) {
          Column({ space: 8 }) {
            Text('作品详情与播放地址')
              .fontSize(15)
              .fontWeight(FontWeight.Medium)
              .width('100%')
            Text(pluginDetailSummary(this.detail))
              .fontSize(12)
              .fontColor('#6B7280')
              .width('100%')
            if (this.detail.tags.length > 0) {
              Row({ space: 4 }) {
                ForEach(this.detail.tags, (tag: string) => {
                  TagChip({ text: tag })
                }, (tag: string) => tag)
              }
              .width('100%')
            }
            if (this.detail.chapters.length > 0) {
              Text('分集')
                .fontSize(12)
                .width('100%')
              Row({ space: 6 }) {
                ForEach(this.detail.chapters, (chapter: PluginChapter) => {
                  Button(chapter.title.length === 0 ? chapter.id : chapter.title)
                    .fontSize(11)
                    .backgroundColor(this.selectedEpisode === chapter.id ? '#2563EB' : '#E5E7EB')
                    .fontColor(this.selectedEpisode === chapter.id ? '#FFFFFF' : '#111827')
                    .onClick(() => {
                      this.selectedEpisode = chapter.id;
                    })
                }, (chapter: PluginChapter) => chapter.id)
              }
              .width('100%')
            }
            Button('提取播放地址')
              .fontSize(12)
              .onClick(() => {
                this.loadVideos();
              })
            if (this.videos.length === 0) {
              Text('尚未提取播放地址。点击“提取播放地址”调用 plugin.videos。')
                .fontSize(11)
                .fontColor('#6B7280')
                .width('100%')
            } else {
              ForEach(this.videos, (video: PluginVideo) => {
                Column({ space: 4 }) {
                  Row({ space: 8 }) {
                    Column({ space: 2 }) {
                      Text(pluginVideoLabel(video))
                        .fontSize(13)
                        .fontWeight(FontWeight.Medium)
                        .width('100%')
                      Text(video.url)
                        .fontSize(10)
                        .fontColor('#6B7280')
                        .maxLines(3)
                        .width('100%')
                      if (video.headers !== undefined && video.headers !== null) {
                        Text(`请求头：${JSON.stringify(video.headers)}`)
                          .fontSize(10)
                          .fontColor('#6B7280')
                          .maxLines(2)
                          .width('100%')
                      }
                    }
                    .layoutWeight(1)
                    .alignItems(HorizontalAlign.Start)
                    Button('播放')
                      .fontSize(11)
                      .onClick(() => {
                        this.playVideo(video);
                      })
                  }
                  .width('100%')
                }
                .padding(8)
                .backgroundColor('#F9FAFB')
                .borderRadius(8)
                .width('100%')
              }, (video: PluginVideo) => `${video.url}:${video.label}`)
            }
          }
          .padding(12)
          .backgroundColor('#FFFFFF')
          .borderRadius(12)
          .width('100%')
          .alignItems(HorizontalAlign.Start)
        }

        MessageArea({ status: this.statusMessage, error: this.errorMessage })
      }
      .padding(12)
      .width('100%')
    }
    .width('100%')
    .height('100%')
  }
}
