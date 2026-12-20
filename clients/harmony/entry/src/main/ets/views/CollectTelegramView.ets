// Telegram 面板：tdjson 状态说明、授权阶段机、链接解析与频道媒体目录生成/导入。
import {
  SETTING_KEYS_TDJSON_PATH,
  TdJsonStatus,
  TelegramPhaseStage,
  TelegramTarget,
  TelegramVideoMessage,
  parseSignedInt,
  telegramAuthStages,
  telegramPhaseDescribe,
  telegramTargetSummary
} from '../common/HvLogic';
import { getRuntime } from '../services/AppRuntime';
import { describeError } from '../services/HvCoreClient';
import { MessageArea } from './SharedViews';

const TELEGRAM_STAGES = telegramAuthStages();

const TELEGRAM_SAMPLE_JSON: string =
  '[{"chatId":-100,"messageId":5,"dateUnix":1769918400,"caption":"hi","width":1920,"height":1080,"durationSec":12,"mime":"video/mp4","albumId":0,"protectedContent":false,"username":"demochan"}]';

@Component
export struct CollectTelegramView {
  @State tdJsonPath: string = '';
  @State tdJsonSummary: string = '';
  @State authName: string = 'authorizationStateWaitPhoneNumber';
  @State authPhaseSummary: string = '';
  @State linkInput: string = '';
  @State linkSummary: string = '';

  @State catalogTitle: string = '';
  @State catalogUsername: string = '';
  @State catalogChatIdText: string = '';
  @State videosJson: string = '';
  @State catalogDocument: string = '';

  @State statusMessage: string = '';
  @State errorMessage: string = '';
  @State isBusy: boolean = false;

  aboutToAppear(): void {
    this.loadSettings();
  }

  async loadSettings(): Promise<void> {
    const runtime = getRuntime();
    if (runtime.settings === undefined) {
      return;
    }
    try {
      const stored = await runtime.settings.get(SETTING_KEYS_TDJSON_PATH);
      if (stored !== undefined) {
        this.tdJsonPath = stored;
      }
    } catch (error) {
      // 忽略读取失败。
    }
  }

  async saveTdJsonPath(): Promise<void> {
    const runtime = getRuntime();
    const settings = runtime.settings;
    if (settings === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    this.errorMessage = '';
    try {
      await settings.set(SETTING_KEYS_TDJSON_PATH, this.tdJsonPath.trim());
      this.statusMessage = '已保存 tdjson 路径设置。';
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
  }

  async detectTdJson(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.telegram;
    if (service === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    this.isBusy = true;
    this.errorMessage = '';
    try {
      const status: TdJsonStatus = await service.tdjsonStatus(this.tdJsonPath);
      if (status.loaded) {
        const path = status.path === undefined || status.path === null ? '' : status.path;
        this.tdJsonSummary = `已检测到 tdjson：${path}`;
      } else {
        const detail = status.error === undefined || status.error === null ? '' : status.error.trim();
        const detailLine = detail.length === 0 ? '' : `\n详情：${detail}`;
        this.tdJsonSummary = `未检测到可用的 tdjson 动态库。${detailLine}\n说明：HarmonyOS NEXT 应用沙盒不允许动态加载未签名的 tdjson 动态库；真实 Telegram 登录与拉流需要在宿主 HarmonyOS 工程中静态集成 TDLib 并由平台壳接入，v1 core 仅提供状态检测、授权状态机与目录模型。`;
      }
      this.statusMessage = '已检测 tdjson 状态。';
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
    this.isBusy = false;
  }

  async checkAuthPhase(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.telegram;
    if (service === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    const name = this.authName.trim();
    if (name.length === 0) {
      this.errorMessage = '请输入 TDLib authorizationState 名称。';
      return;
    }
    this.errorMessage = '';
    try {
      const phase = await service.authPhase(name);
      if (phase !== null) {
        this.authPhaseSummary = `${name} → ${phase}：${telegramPhaseDescribe(phase)}`;
      } else {
        this.authPhaseSummary = `未知的 update 名称：${name}（core 返回 null）。`;
      }
      this.statusMessage = '已解析登录授权阶段。';
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
  }

  async parseLink(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.telegram;
    if (service === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    const input = this.linkInput.trim();
    if (input.length === 0) {
      this.errorMessage = '请输入 t.me 链接、@用户名 或 chatId。';
      return;
    }
    this.errorMessage = '';
    try {
      const target: TelegramTarget | null = await service.links(input);
      this.linkSummary = target === null ? '无法识别为 Telegram 链接或 @用户名。' : telegramTargetSummary(target);
      this.statusMessage = '已解析 Telegram 链接。';
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
  }

  fillSample(): void {
    this.videosJson = TELEGRAM_SAMPLE_JSON;
    if (this.catalogTitle.trim().length === 0) {
      this.catalogTitle = '示例频道';
    }
    if (this.catalogUsername.trim().length === 0) {
      this.catalogUsername = 'demochan';
    }
    if (this.catalogChatIdText.trim().length === 0) {
      this.catalogChatIdText = '-100';
    }
  }

  async buildCatalog(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.telegram;
    if (service === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    this.errorMessage = '';
    const chatId = parseSignedInt(this.catalogChatIdText);
    if (Number.isNaN(chatId)) {
      this.errorMessage = 'chatId 必须是整数（例如 -1001234567890）。';
      return;
    }
    let parsedVideos: TelegramVideoMessage[] = [];
    try {
      const parsed: Object = JSON.parse(this.videosJson) as Object;
      if (!Array.isArray(parsed)) {
        this.errorMessage = '视频 JSON 必须是数组。';
        return;
      }
      parsedVideos = parsed as TelegramVideoMessage[];
    } catch (error) {
      this.errorMessage = '视频 JSON 无法解析。';
      return;
    }
    this.isBusy = true;
    try {
      const document = await service.buildCatalogDocument(
        this.catalogTitle,
        this.catalogUsername,
        chatId,
        parsedVideos
      );
      this.catalogDocument = document;
      this.statusMessage = `已生成 Telegram 目录 JSON（${parsedVideos.length} 条媒体）。`;
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
    this.isBusy = false;
  }

  async importCatalog(): Promise<void> {
    const runtime = getRuntime();
    const catalogs = runtime.catalogs;
    if (catalogs === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    if (this.catalogDocument.trim().length === 0) {
      this.errorMessage = '请先生成 Telegram 目录 JSON。';
      return;
    }
    this.isBusy = true;
    this.errorMessage = '';
    try {
      const namePart = this.catalogUsername.trim().length === 0 ? 'catalog' : this.catalogUsername.trim();
      const imported = await catalogs.importCatalog(this.catalogDocument, `telegram-${namePart}.json`);
      this.statusMessage = `已导入片库：${imported.record.name}（${imported.record.clipCount} 个片段）。`;
    } catch (error) {
      this.errorMessage = `导入失败：${describeError(error as Object)}`;
    }
    this.isBusy = false;
  }

  build() {
    Scroll() {
      Column({ space: 12 }) {
        Column({ space: 6 }) {
          Text('Telegram')
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .width('100%')
          Text('配置 tdjson 路径、查看 tdjson 状态与登录授权阶段机、解析 t.me 链接并生成频道媒体目录。v1 core 只提供 TDLib 动态加载抽象与状态机，真实登录/拉流需要平台壳接入 TDLib 会话。')
            .fontSize(12)
            .fontColor('#6B7280')
            .width('100%')
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        Column({ space: 8 }) {
          Text('TDLib / tdjson 状态')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          Text('HarmonyOS NEXT 应用沙盒不允许动态加载未签名的 tdjson 动态库。core 在 OHOS 上会返回明确的状态说明而不是崩溃；真实 Telegram 会话需要在宿主 HarmonyOS 工程中静态集成 TDLib 并由平台壳持有 TdClientSession。')
            .fontSize(11)
            .fontColor('#6B7280')
            .width('100%')
          TextInput({ text: this.tdJsonPath, placeholder: 'tdjson 路径（保存在设置中）' })
            .onChange((value: string) => {
              this.tdJsonPath = value;
            })
            .width('100%')
          Row({ space: 8 }) {
            Button('保存路径')
              .fontSize(12)
              .backgroundColor('#E5E7EB')
              .fontColor('#111827')
              .onClick(() => {
                this.saveTdJsonPath();
              })
            Button('检测 tdjson 状态')
              .fontSize(12)
              .enabled(!this.isBusy)
              .onClick(() => {
                this.detectTdJson();
              })
          }
          .width('100%')
          if (this.tdJsonSummary.length > 0) {
            Text(this.tdJsonSummary)
              .fontSize(11)
              .fontColor('#6B7280')
              .width('100%')
          }
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        Column({ space: 8 }) {
          Text('登录状态机（telegram.auth_phase）')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          Text('输入 TDLib authorizationState update 名称，查看 core 映射的阶段与中文说明。')
            .fontSize(11)
            .fontColor('#6B7280')
            .width('100%')
          TextInput({ text: this.authName, placeholder: 'authorizationStateWaitPhoneNumber' })
            .onChange((value: string) => {
              this.authName = value;
            })
            .width('100%')
          Button('转换阶段')
            .fontSize(12)
            .onClick(() => {
              this.checkAuthPhase();
            })
          if (this.authPhaseSummary.length > 0) {
            Text(this.authPhaseSummary)
              .fontSize(12)
              .width('100%')
          }
          Column({ space: 3 }) {
            ForEach(TELEGRAM_STAGES, (stage: TelegramPhaseStage) => {
              Text(`${stage.updateName} → ${stage.phase}：${stage.description}`)
                .fontSize(10)
                .fontColor('#6B7280')
                .width('100%')
            }, (stage: TelegramPhaseStage) => stage.updateName)
          }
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

        Column({ space: 8 }) {
          Text('链接解析（telegram.links）')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          Row({ space: 8 }) {
            TextInput({ text: this.linkInput, placeholder: 'https://t.me/频道/123、@username 或 chatId' })
              .onChange((value: string) => {
                this.linkInput = value;
              })
              .layoutWeight(1)
            Button('解析链接')
              .fontSize(12)
              .onClick(() => {
                this.parseLink();
              })
          }
          .width('100%')
          if (this.linkSummary.length > 0) {
            Text(this.linkSummary)
              .fontSize(11)
              .fontColor('#6B7280')
              .width('100%')
          }
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        Column({ space: 8 }) {
          Text('频道媒体目录（telegram.catalog_document）')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          Text('粘贴频道视频消息 JSON（数组）生成可导入片库的 Telegram 目录。目录只保存 chat_id / message_id 引用，不含文件与登录信息；播放这些条目需要接入真实 TDLib 会话，当前会给出明确提示。')
            .fontSize(11)
            .fontColor('#6B7280')
            .width('100%')
          TextInput({ text: this.catalogTitle, placeholder: '频道标题' })
            .onChange((value: string) => {
              this.catalogTitle = value;
            })
            .width('100%')
          TextInput({ text: this.catalogUsername, placeholder: 'username' })
            .onChange((value: string) => {
              this.catalogUsername = value;
            })
            .width('100%')
          TextInput({ text: this.catalogChatIdText, placeholder: 'chatId（例如 -1001234567890）' })
            .onChange((value: string) => {
              this.catalogChatIdText = value;
            })
            .width('100%')
          TextArea({ text: this.videosJson, placeholder: '频道视频消息 JSON 数组' })
            .onChange((value: string) => {
              this.videosJson = value;
            })
            .height(140)
            .width('100%')
          Row({ space: 8 }) {
            Button('填充示例 JSON')
              .fontSize(12)
              .backgroundColor('#E5E7EB')
              .fontColor('#111827')
              .onClick(() => {
                this.fillSample();
              })
            Button('生成目录')
              .fontSize(12)
              .enabled(!this.isBusy)
              .onClick(() => {
                this.buildCatalog();
              })
            Button('导入片库')
              .fontSize(12)
              .backgroundColor('#E5E7EB')
              .fontColor('#111827')
              .enabled(!this.isBusy && this.catalogDocument.length > 0)
              .onClick(() => {
                this.importCatalog();
              })
          }
          .width('100%')
          if (this.catalogDocument.length > 0) {
            Scroll() {
              Text(this.catalogDocument)
                .fontSize(10)
                .width('100%')
            }
            .height(120)
            .padding(8)
            .backgroundColor('#F9FAFB')
            .borderRadius(8)
            .width('100%')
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
