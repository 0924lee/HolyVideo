// 设置页：主题、数据目录、回环代理状态、诊断与 GPL-3.0-only 关于信息。
import { normalizeTheme } from '../common/HvLogic';
import { getRuntime } from '../services/AppRuntime';
import { describeError } from '../services/HvCoreClient';
import { MessageArea } from './SharedViews';

const THEME_VALUES: string[] = ['default', 'light', 'dark'];

@Component
export struct SettingsTab {
  @Link theme: string;
  @State proxyRunning: boolean = false;
  @State proxyAddress: string = '127.0.0.1';
  @State proxyRoutes: number = 0;
  @State proxyStatusLoaded: boolean = false;
  @State diagnostics: string = '';
  @State statusMessage: string = '';
  @State errorMessage: string = '';
  @State isLoading: boolean = false;

  aboutToAppear(): void {
    this.initialize();
  }

  async initialize(): Promise<void> {
    const runtime = getRuntime();
    await runtime.bootstrap();
    this.theme = runtime.theme;
    await this.refreshProxyStatus();
    await this.refreshDiagnostics();
  }

  selectTheme(value: string): void {
    const normalized = normalizeTheme(value);
    this.theme = normalized;
    const runtime = getRuntime();
    runtime.setTheme(normalized);
    this.statusMessage = `主题已切换为：${normalized}`;
  }

  async refreshProxyStatus(): Promise<void> {
    const runtime = getRuntime();
    const proxy = runtime.proxy;
    if (proxy === undefined) {
      this.proxyStatusLoaded = false;
      return;
    }
    try {
      const status = await proxy.status();
      this.proxyRunning = status.running;
      this.proxyAddress = status.address === undefined || status.address === null ? '127.0.0.1' : status.address;
      this.proxyRoutes = status.routes;
      this.proxyStatusLoaded = true;
    } catch (error) {
      this.proxyStatusLoaded = false;
      this.errorMessage = `读取代理状态失败：${describeError(error as Object)}`;
    }
  }

  async stopProxy(): Promise<void> {
    const runtime = getRuntime();
    const proxy = runtime.proxy;
    if (proxy === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    try {
      const stopped = await proxy.stop();
      this.statusMessage = stopped ? '已停止本地回环代理。' : '本地回环代理未运行。';
      this.errorMessage = '';
      await this.refreshProxyStatus();
    } catch (error) {
      this.errorMessage = `停止代理失败：${describeError(error as Object)}`;
    }
  }

  async refreshDiagnostics(): Promise<void> {
    this.isLoading = true;
    try {
      const runtime = getRuntime();
      this.diagnostics = await runtime.collectDiagnostics();
    } catch (error) {
      this.errorMessage = `读取诊断失败：${describeError(error as Object)}`;
    }
    this.isLoading = false;
  }

  themeButtonLabel(value: string): string {
    if (value === 'light') {
      return '浅色';
    }
    if (value === 'dark') {
      return '深色';
    }
    return '跟随系统';
  }

  coreSummary(): string {
    const info = getRuntime().coreVersion;
    if (info === undefined) {
      return 'core 会话未初始化。';
    }
    return `core ${info.coreVersion} · apiVersion ${info.apiVersion} · ${info.crates.length} 个 crate`;
  }

  build() {
    Scroll() {
      Column({ space: 12 }) {
        Column({ space: 8 }) {
          Text('外观')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          Row({ space: 6 }) {
            ForEach(THEME_VALUES, (value: string) => {
              Button(this.themeButtonLabel(value))
                .fontSize(12)
                .backgroundColor(this.theme === value ? '#2563EB' : '#E5E7EB')
                .fontColor(this.theme === value ? '#FFFFFF' : '#111827')
                .onClick(() => {
                  this.selectTheme(value);
                })
            }, (value: string) => value)
          }
          .width('100%')
          Text('主题保存到 core settings；根页面背景立即更新。')
            .fontSize(11)
            .fontColor('#6B7280')
            .width('100%')
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        Column({ space: 6 }) {
          Text('数据目录（应用沙箱）')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          Text(`数据目录：${getRuntime().dataDirectory}`)
            .fontSize(11)
            .width('100%')
          Text(`SQLite 数据库：${getRuntime().databasePath}`)
            .fontSize(11)
            .width('100%')
          Text(`目录 JSON：${getRuntime().catalogDirectory}`)
            .fontSize(11)
            .width('100%')
          Text(`日志文件：${getRuntime().logger.logFilePath}`)
            .fontSize(11)
            .width('100%')
          Text('HarmonyOS 应用沙箱内固定使用 filesDir/HolyVideo；卸载应用会同时清除本地数据库、目录 JSON 与日志。')
            .fontSize(10)
            .fontColor('#6B7280')
            .width('100%')
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        Column({ space: 8 }) {
          Text('回环代理状态')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          if (this.proxyStatusLoaded) {
            Text(this.proxyRunning ? `运行中：${this.proxyAddress}（路由 ${this.proxyRoutes} 条）` : '未运行')
              .fontSize(13)
              .width('100%')
          } else {
            Text('尚未刷新状态或核心未初始化。')
              .fontSize(13)
              .fontColor('#6B7280')
              .width('100%')
          }
          Text('仅绑定 127.0.0.1，用于转发带自定义 Referer/Cookie/UA 与 Range 的远端流媒体请求；播放时自动启动，路由表随会话释放。')
            .fontSize(10)
            .fontColor('#6B7280')
            .width('100%')
          Row({ space: 8 }) {
            Button('刷新状态')
              .fontSize(12)
              .backgroundColor('#E5E7EB')
              .fontColor('#111827')
              .onClick(() => {
                this.refreshProxyStatus();
              })
            Button('停止代理')
              .fontSize(12)
              .backgroundColor('#E5E7EB')
              .fontColor('#111827')
              .onClick(() => {
                this.stopProxy();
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
          Text('诊断')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          Row({ space: 8 }) {
            Button('刷新诊断')
              .fontSize(12)
              .onClick(() => {
                this.refreshDiagnostics();
              })
            if (this.isLoading) {
              Text('读取中…').fontSize(11).fontColor('#6B7280')
            }
          }
          .width('100%')
          Scroll() {
            Text(this.diagnostics.length === 0 ? '点击“刷新诊断”查看核心版本、代理状态与日志末尾。' : this.diagnostics)
              .fontSize(10)
              .width('100%')
          }
          .height(200)
          .padding(8)
          .backgroundColor('#F9FAFB')
          .borderRadius(8)
          .width('100%')
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        Column({ space: 6 }) {
          Text('关于与许可证（GPL-3.0-only）')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          Text('HolyVideo HarmonyOS 客户端')
            .fontSize(13)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          Text('许可证：GPL-3.0-only（完整协议见仓库根目录 LICENSE）。本客户端独立重写，未复制 HGhubX、Hentai-Park、FlClash/prism_ui、KernelSU 的源码或图标。')
            .fontSize(11)
            .fontColor('#6B7280')
            .width('100%')
          Text('与 X、Telegram、PikPak、TikTok 及其他内容站点无隶属关系；仅供成年人在当地法律允许的范围内使用。')
            .fontSize(11)
            .fontColor('#6B7280')
            .width('100%')
          Text('当前为未签名构建，HAP 侧载需要自行签名（DevEco Studio 自动签名或自有证书签名）；不包含自动更新或 OTA。')
            .fontSize(11)
            .fontColor('#6B7280')
            .width('100%')
          Text(this.coreSummary())
            .fontSize(10)
            .fontColor('#6B7280')
            .width('100%')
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
