// X 采集面板：Cookie 解析、Asset Store 保存、x.collect 异步任务与结果导入。
import {
  SECRET_DEFAULT_ACCOUNT,
  SECRET_SERVICE_X_COOKIES,
  XCollectRequestModel,
  XCollectResult,
  XCookieParseResult,
  buildXCollectSummary,
  isValidHeaderValue,
  parseNonNegativeInt,
  parseXCookie
} from '../common/HvLogic';
import { getRuntime } from '../services/AppRuntime';
import { HvCoreError, TaskCancellation, describeError } from '../services/HvCoreClient';
import { MessageArea } from './SharedViews';

interface SavedCookieJson {
  authToken?: string;
  auth_token?: string;
  ct0?: string;
}

@Component
export struct CollectXView {
  @State handle: string = '';
  @State pastedCookie: string = '';
  @State authToken: string = '';
  @State ct0: string = '';
  @State includeRetweets: boolean = false;
  @State skipReplies: boolean = false;
  @State keepForeignVideos: boolean = false;
  @State limitText: string = '0';
  @State taskState: string = '';
  @State isBusy: boolean = false;
  @State statusMessage: string = '';
  @State errorMessage: string = '';
  @State result: XCollectResult | undefined = undefined;

  private cancellation: TaskCancellation | undefined = undefined;

  aboutToAppear(): void {
    this.loadSavedCookie();
  }

  parseSavedCookieJson(text: string): XCookieParseResult | undefined {
    try {
      const parsed = JSON.parse(text) as SavedCookieJson;
      const token = (parsed.authToken ?? parsed.auth_token ?? '').trim();
      const csrf = (parsed.ct0 ?? '').trim();
      if (token.length === 0 || csrf.length === 0) {
        return undefined;
      }
      const cookie: XCookieParseResult = { success: true, authToken: token, ct0: csrf };
      return cookie;
    } catch (error) {
      return undefined;
    }
  }

  async loadSavedCookie(): Promise<void> {
    const runtime = getRuntime();
    this.errorMessage = '';
    try {
      const saved = await runtime.secrets.getSecret(SECRET_SERVICE_X_COOKIES, SECRET_DEFAULT_ACCOUNT);
      if (saved === undefined || saved.trim().length === 0) {
        this.statusMessage = '尚未保存 X Cookie。';
        return;
      }
      const jsonParsed = this.parseSavedCookieJson(saved);
      if (jsonParsed !== undefined) {
        this.authToken = jsonParsed.authToken;
        this.ct0 = jsonParsed.ct0;
        this.statusMessage = '已从 Asset Store 读取 X Cookie。';
        return;
      }
      const textParsed = parseXCookie(saved);
      if (textParsed.success) {
        this.authToken = textParsed.authToken;
        this.ct0 = textParsed.ct0;
        this.statusMessage = '已从 Asset Store 读取 X Cookie。';
      } else {
        this.errorMessage = textParsed.error ?? '保存的 Cookie 无法解析。';
      }
    } catch (error) {
      this.errorMessage = `读取凭据失败：${describeError(error as Object)}`;
    }
  }

  applyPastedCookie(): void {
    this.errorMessage = '';
    const parsed = parseXCookie(this.pastedCookie);
    if (parsed.success) {
      this.authToken = parsed.authToken;
      this.ct0 = parsed.ct0;
      this.statusMessage = '已从粘贴内容解析 auth_token 和 ct0。';
    } else {
      this.errorMessage = parsed.error ?? 'Cookie 解析失败。';
    }
  }

  async saveCookie(): Promise<void> {
    this.errorMessage = '';
    if (!isValidHeaderValue(this.authToken) || !isValidHeaderValue(this.ct0)) {
      this.errorMessage = 'auth_token 和 ct0 都必须填写，且不能包含换行或分号。';
      return;
    }
    const runtime = getRuntime();
    try {
      const payload: SavedCookieJson = {
        authToken: this.authToken.trim(),
        ct0: this.ct0.trim()
      };
      await runtime.secrets.setSecret(JSON.stringify(payload), SECRET_SERVICE_X_COOKIES, SECRET_DEFAULT_ACCOUNT);
      this.statusMessage = '已保存到 Asset Store。';
      runtime.logger.info('已更新 X Cookie 凭据');
    } catch (error) {
      this.errorMessage = `保存凭据失败：${describeError(error as Object)}`;
    }
  }

  startCollect(): void {
    this.errorMessage = '';
    this.result = undefined;
    const runtime = getRuntime();
    const service = runtime.xcollect;
    if (service === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    const trimmedHandle = this.handle.trim();
    if (trimmedHandle.length === 0) {
      this.errorMessage = '请填写要采集的 X 博主用户名。';
      return;
    }
    if (!isValidHeaderValue(this.authToken) || !isValidHeaderValue(this.ct0)) {
      this.errorMessage = '请填写有效的 auth_token 和 ct0（不会写入日志或目录）。';
      return;
    }
    const limit = parseNonNegativeInt(this.limitText);
    if (limit < 0) {
      this.errorMessage = '数量上限必须是非负整数（0 表示不限制）。';
      return;
    }
    const request: XCollectRequestModel = {
      handle: trimmedHandle,
      userId: '',
      authToken: this.authToken.trim(),
      ct0: this.ct0.trim(),
      includeRetweets: this.includeRetweets,
      skipReplies: this.skipReplies,
      keepForeignVideos: this.keepForeignVideos,
      limit: limit
    };
    this.isBusy = true;
    this.taskState = 'pending';
    const cancellation = new TaskCancellation();
    this.cancellation = cancellation;
    this.runCollect(request, cancellation);
  }

  private async runCollect(request: XCollectRequestModel, cancellation: TaskCancellation): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.xcollect;
    if (service === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      this.isBusy = false;
      this.taskState = '';
      this.cancellation = undefined;
      return;
    }
    try {
      const collected = await service.collect(request, cancellation, (state: string) => {
        this.taskState = state;
      });
      if (collected === null) {
        this.errorMessage = '采集任务没有返回结果。';
      } else {
        this.result = collected;
        this.statusMessage = `采集完成：保留 ${collected.kept} 条。`;
        this.errorMessage = '';
        runtime.logger.info(`X 采集完成：@${collected.account}，保留 ${collected.kept} 条，完整=${collected.complete ? '是' : '否'}`);
      }
    } catch (error) {
      if (error instanceof HvCoreError && error.code === 'CANCELLED') {
        this.statusMessage = '已取消采集。';
        runtime.logger.info('X 采集已取消');
      } else {
        this.errorMessage = describeError(error as Object);
        runtime.logger.warn(`X 采集失败：${this.errorMessage}`);
      }
    }
    this.isBusy = false;
    this.taskState = '';
    this.cancellation = undefined;
  }

  cancelCollect(): void {
    if (this.cancellation !== undefined) {
      this.cancellation.cancel();
    }
  }

  async importResult(): Promise<void> {
    const runtime = getRuntime();
    const catalogs = runtime.catalogs;
    const result = this.result;
    if (result === undefined || result.json.length === 0) {
      this.errorMessage = '采集结果没有目录 JSON。';
      return;
    }
    if (catalogs === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    this.isBusy = true;
    this.errorMessage = '';
    try {
      const accountPart = result.account.length === 0 ? 'collect' : result.account;
      const imported = await catalogs.importCatalog(result.json, `x-${accountPart}.json`);
      this.statusMessage = `已导入片库：${imported.record.name}（${imported.record.clipCount} 个片段）。`;
    } catch (error) {
      this.errorMessage = `导入失败：${describeError(error as Object)}`;
    }
    this.isBusy = false;
  }

  resultSummary(): string {
    return this.result !== undefined ? buildXCollectSummary(this.result) : '';
  }

  resultJson(): string {
    return this.result !== undefined ? this.result.json : '';
  }

  build() {
    Scroll() {
      Column({ space: 12 }) {
        Column({ space: 6 }) {
          Text('X 采集')
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .width('100%')
          Text('使用 auth_token / ct0 通过 core 的 x.collect 异步任务采集公开博主媒体。Cookie 只保存到 Asset Store，不写入日志或目录。')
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
          Text('账号与 Cookie')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          Text('博主用户名（不带 @ 也可以）')
            .fontSize(11)
            .fontColor('#6B7280')
            .width('100%')
          TextInput({ text: this.handle, placeholder: '例如 DemoUser' })
            .onChange((value: string) => {
              this.handle = value;
            })
            .width('100%')
          Text('粘贴 Cookie（支持 auth_token=...; ct0=... 或 JSON）')
            .fontSize(11)
            .fontColor('#6B7280')
            .width('100%')
          TextArea({ text: this.pastedCookie, placeholder: 'auth_token=...; ct0=...' })
            .onChange((value: string) => {
              this.pastedCookie = value;
            })
            .height(70)
            .width('100%')
          Button('从粘贴解析 Cookie')
            .fontSize(12)
            .backgroundColor('#E5E7EB')
            .fontColor('#111827')
            .onClick(() => {
              this.applyPastedCookie();
            })
          Text('auth_token')
            .fontSize(11)
            .fontColor('#6B7280')
            .width('100%')
          TextInput({ text: this.authToken, placeholder: 'auth_token' })
            .type(InputType.Password)
            .onChange((value: string) => {
              this.authToken = value;
            })
            .width('100%')
          Text('ct0')
            .fontSize(11)
            .fontColor('#6B7280')
            .width('100%')
          TextInput({ text: this.ct0, placeholder: 'ct0' })
            .type(InputType.Password)
            .onChange((value: string) => {
              this.ct0 = value;
            })
            .width('100%')
          Row({ space: 8 }) {
            Button('读取已保存 Cookie')
              .fontSize(12)
              .backgroundColor('#E5E7EB')
              .fontColor('#111827')
              .onClick(() => {
                this.loadSavedCookie();
              })
            Button('保存到 Asset Store')
              .fontSize(12)
              .onClick(() => {
                this.saveCookie();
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
          Text('采集选项')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          Row({ space: 8 }) {
            Toggle({ type: ToggleType.Switch, isOn: this.includeRetweets })
              .onChange((isOn: boolean) => {
                this.includeRetweets = isOn;
              })
            Text('包含转帖').fontSize(13)
          }
          .width('100%')
          Row({ space: 8 }) {
            Toggle({ type: ToggleType.Switch, isOn: this.skipReplies })
              .onChange((isOn: boolean) => {
                this.skipReplies = isOn;
              })
            Text('跳过回复').fontSize(13)
          }
          .width('100%')
          Row({ space: 8 }) {
            Toggle({ type: ToggleType.Switch, isOn: this.keepForeignVideos })
              .onChange((isOn: boolean) => {
                this.keepForeignVideos = isOn;
              })
            Text('保留他人来源视频').fontSize(13)
          }
          .width('100%')
          Row({ space: 8 }) {
            Text('数量上限（0 表示不限制）').fontSize(12)
            TextInput({ text: this.limitText, placeholder: '0' })
              .onChange((value: string) => {
                this.limitText = value;
              })
              .width(90)
          }
          .width('100%')
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        Column({ space: 8 }) {
          Text('执行')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          Row({ space: 8 }) {
            Button('开始采集')
              .fontSize(12)
              .enabled(!this.isBusy)
              .onClick(() => {
                this.startCollect();
              })
            Button('取消采集')
              .fontSize(12)
              .backgroundColor('#E5E7EB')
              .fontColor('#111827')
              .enabled(this.isBusy)
              .onClick(() => {
                this.cancelCollect();
              })
            if (this.isBusy) {
              Text('采集中…').fontSize(11).fontColor('#6B7280')
            }
          }
          .width('100%')
          if (this.taskState.length > 0) {
            Text(`任务状态：${this.taskState}`)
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

        if (this.result !== undefined) {
          Column({ space: 8 }) {
            Text('采集结果')
              .fontSize(15)
              .fontWeight(FontWeight.Medium)
              .width('100%')
            Text(this.resultSummary())
              .fontSize(11)
              .fontColor('#6B7280')
              .width('100%')
            Scroll() {
              Text(this.resultJson())
                .fontSize(10)
                .width('100%')
            }
            .height(160)
            .padding(8)
            .backgroundColor('#F9FAFB')
            .borderRadius(8)
            .width('100%')
            Button('导入结果到片库')
              .fontSize(12)
              .enabled(!this.isBusy && this.resultJson().length > 0)
              .onClick(() => {
                this.importResult();
              })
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
