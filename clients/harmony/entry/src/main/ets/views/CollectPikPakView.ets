// PikPak 面板：登录、分享链接解析、分享/文件 JSON 解析、目录生成与直链播放。
import { router } from '@kit.ArkUI';
import {
  PlayRequest,
  SECRET_DEFAULT_ACCOUNT,
  SECRET_SERVICE_PIKPAK_CONFIG,
  SECRET_SERVICE_PIKPAK_SESSION,
  PikPakFileDetail,
  PikPakFileList,
  PikPakMediaDetail,
  PikPakNode,
  PikPakSession,
  PikPakShareInfo,
  PikPakShareLinkResult,
  PikPakSignInPayload,
  pikPakMediaDisplayTitle,
  pikPakNodeDisplaySubtitle,
  pikPakNodeDisplayTitle
} from '../common/HvLogic';
import { getRuntime } from '../services/AppRuntime';
import { describeError } from '../services/HvCoreClient';
import { MessageArea } from './SharedViews';

interface PikPakConfigShape {
  clientId?: string;
  clientSecret?: string;
  deviceId?: string;
}

@Component
export struct CollectPikPakView {
  @State clientId: string = '';
  @State clientSecret: string = '';
  @State deviceId: string = '';
  @State username: string = '';
  @State password: string = '';
  @State captchaToken: string = '';
  @State signedInSummary: string = '';

  @State shareInput: string = '';
  @State shareResult: PikPakShareLinkResult | undefined = undefined;

  @State parseKind: number = 0;
  @State jsonInput: string = '';
  @State shareInfo: PikPakShareInfo | undefined = undefined;
  @State fileDetail: PikPakFileDetail | undefined = undefined;
  @State loadedFiles: PikPakNode[] = [];
  @State listSummary: string = '';

  @State catalogTitle: string = '';
  @State catalogAccount: string = '';
  @State catalogFolderId: string = '';
  @State catalogFolderPath: string = '';
  @State generatedDocument: string = '';

  @State statusMessage: string = '';
  @State errorMessage: string = '';
  @State isBusy: boolean = false;

  aboutToAppear(): void {
    this.loadSaved();
  }

  async loadSaved(): Promise<void> {
    const runtime = getRuntime();
    this.errorMessage = '';
    try {
      const configText = await runtime.secrets.getSecret(SECRET_SERVICE_PIKPAK_CONFIG, SECRET_DEFAULT_ACCOUNT);
      if (configText !== undefined && configText.trim().length > 0) {
        try {
          const config = JSON.parse(configText) as PikPakConfigShape;
          if (config.clientId !== undefined) {
            this.clientId = config.clientId;
          }
          if (config.clientSecret !== undefined) {
            this.clientSecret = config.clientSecret;
          }
          if (config.deviceId !== undefined) {
            this.deviceId = config.deviceId;
          }
        } catch (error) {
          // 配置 JSON 损坏时忽略。
        }
      }
      const sessionText = await runtime.secrets.getSecret(SECRET_SERVICE_PIKPAK_SESSION, SECRET_DEFAULT_ACCOUNT);
      if (sessionText !== undefined && sessionText.trim().length > 0) {
        try {
          const session = JSON.parse(sessionText) as PikPakSession;
          const sub = session.sub.length === 0 ? '（未返回账号 id）' : session.sub;
          this.signedInSummary = `已保存登录会话：${sub}（令牌保存在 Asset Store）`;
        } catch (error) {
          // 会话 JSON 损坏时忽略。
        }
      }
      this.statusMessage = '已读取本地保存的 PikPak 配置。';
    } catch (error) {
      this.errorMessage = `读取凭据失败：${describeError(error as Object)}`;
    }
  }

  async signIn(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.pikpak;
    if (service === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    this.errorMessage = '';
    this.statusMessage = '';
    if (this.clientId.trim().length === 0 || this.clientSecret.trim().length === 0
      || this.username.trim().length === 0 || this.password.length === 0) {
      this.errorMessage = '请填写 clientId、clientSecret、账号和密码。';
      return;
    }
    this.isBusy = true;
    try {
      const payload: PikPakSignInPayload = {
        clientId: this.clientId.trim(),
        clientSecret: this.clientSecret.trim(),
        deviceId: this.deviceId.trim(),
        username: this.username.trim(),
        password: this.password,
        captchaToken: this.captchaToken.trim(),
        userBase: '',
        driveBase: ''
      };
      const session = await service.signIn(payload);
      await runtime.secrets.setSecret(
        JSON.stringify(session),
        SECRET_SERVICE_PIKPAK_SESSION,
        SECRET_DEFAULT_ACCOUNT
      );
      const config: PikPakConfigShape = {
        clientId: payload.clientId,
        clientSecret: payload.clientSecret,
        deviceId: payload.deviceId
      };
      await runtime.secrets.setSecret(
        JSON.stringify(config),
        SECRET_SERVICE_PIKPAK_CONFIG,
        SECRET_DEFAULT_ACCOUNT
      );
      this.password = '';
      this.captchaToken = '';
      const sub = session.sub.length === 0 ? '（未返回账号 id）' : session.sub;
      this.signedInSummary = `登录成功：${sub}（令牌已保存到 Asset Store）`;
      this.statusMessage = 'PikPak 登录成功。';
      runtime.logger.info('PikPak 登录成功');
    } catch (error) {
      this.errorMessage = describeError(error as Object);
      runtime.logger.warn(`PikPak 登录失败：${this.errorMessage}`);
    }
    this.isBusy = false;
  }

  async parseShareLink(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.pikpak;
    if (service === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    const text = this.shareInput.trim();
    if (text.length === 0) {
      this.errorMessage = '请粘贴 PikPak 分享链接。';
      return;
    }
    this.isBusy = true;
    this.errorMessage = '';
    try {
      const parsed = await service.parseShareLink(text);
      this.shareResult = parsed;
      this.statusMessage = `分享 id：${parsed.shareId}，提取码：${parsed.passCode.length === 0 ? '（无）' : parsed.passCode}`;
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
    this.isBusy = false;
  }

  async parseJson(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.pikpak;
    if (service === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    if (this.jsonInput.trim().length === 0) {
      this.errorMessage = '请粘贴 PikPak 分享/文件列表/文件详情响应 JSON。';
      return;
    }
    this.isBusy = true;
    this.errorMessage = '';
    try {
      if (this.parseKind === 0) {
        const info = await service.parseShareInfo(this.jsonInput);
        this.shareInfo = info;
        this.fileDetail = undefined;
        this.loadedFiles = info.files;
        this.listSummary = `分享「${info.title}」：${info.files.length} 个条目，状态 ${info.shareStatus}`;
      } else if (this.parseKind === 2) {
        const detail = await service.parseDetail(this.jsonInput);
        this.fileDetail = detail;
        this.shareInfo = undefined;
        this.loadedFiles = [detail.node];
        this.listSummary = `${pikPakNodeDisplayTitle(detail.node)}：${detail.medias.length} 个清晰度`;
      } else {
        const list = await service.parseFiles(this.jsonInput);
        this.shareInfo = undefined;
        this.fileDetail = undefined;
        this.loadedFiles = list.files;
        const nextPage = list.nextPageToken.length === 0 ? '（没有下一页）' : '（有下一页）';
        this.listSummary = `文件列表：${list.files.length} 个条目${nextPage}`;
      }
      this.statusMessage = this.listSummary;
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
    this.isBusy = false;
  }

  downloadUrlText(): string {
    if (this.fileDetail === undefined) {
      return '';
    }
    const url = this.fileDetail.downloadUrl;
    return url === undefined || url === null ? '' : url;
  }

  medias(): PikPakMediaDetail[] {
    if (this.fileDetail === undefined) {
      return [];
    }
    const playable: PikPakMediaDetail[] = [];
    for (const media of this.fileDetail.medias) {
      const url = media.url;
      if (url !== undefined && url !== null && url.length > 0) {
        playable.push(media);
      }
    }
    return playable;
  }

  mediaUrl(media: PikPakMediaDetail): string {
    const url = media.url;
    return url === undefined || url === null ? '' : url;
  }

  playUrl(url: string, title: string): void {
    if (url.length === 0) {
      this.errorMessage = '播放地址为空。';
      return;
    }
    const request: PlayRequest = {
      title: title.length === 0 ? 'PikPak 视频' : title,
      subtitle: 'PikPak 直链',
      url: url,
      mediaType: 'pikpak',
      startRate: 1.0
    };
    getRuntime().pendingPlayRequest = request;
    router.pushUrl({ url: 'pages/PlayerPage' });
  }

  async buildAndImportCatalog(): Promise<void> {
    const runtime = getRuntime();
    const service = runtime.pikpak;
    const catalogs = runtime.catalogs;
    if (service === undefined || catalogs === undefined) {
      this.errorMessage = runtime.unavailableMessage();
      return;
    }
    const videos: PikPakNode[] = [];
    for (const node of this.loadedFiles) {
      if (!node.folder && node.id.length > 0) {
        videos.push(node);
      }
    }
    if (videos.length === 0) {
      this.errorMessage = '当前解析结果里没有视频条目，无法生成目录。';
      return;
    }
    this.isBusy = true;
    this.errorMessage = '';
    try {
      const document = await service.buildCatalogDocument(
        this.catalogTitle,
        this.catalogAccount,
        this.catalogFolderId,
        this.catalogFolderPath,
        videos
      );
      this.generatedDocument = document;
      const filePart = this.catalogFolderId.trim().length === 0 ? 'catalog' : this.catalogFolderId.trim();
      const imported = await catalogs.importCatalog(document, `pikpak-${filePart}.json`);
      this.statusMessage = `已生成并导入片库：${imported.record.name}（${videos.length} 个视频）。`;
    } catch (error) {
      this.errorMessage = describeError(error as Object);
    }
    this.isBusy = false;
  }

  build() {
    Scroll() {
      Column({ space: 12 }) {
        Column({ space: 6 }) {
          Text('PikPak')
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .width('100%')
          Text('登录、分享链接解析、分享/文件 JSON 解析、生成目录与直链播放。登录密码不会保存；会话令牌写入 Asset Store。v1 FFI 未暴露在线分享/文件列表接口，因此目录浏览通过解析分享/文件响应 JSON 完成。')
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
          Text('登录（凭据保存到 Asset Store）')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          TextInput({ text: this.clientId, placeholder: 'clientId' })
            .onChange((value: string) => {
              this.clientId = value;
            })
            .width('100%')
          TextInput({ text: this.clientSecret, placeholder: 'clientSecret' })
            .type(InputType.Password)
            .onChange((value: string) => {
              this.clientSecret = value;
            })
            .width('100%')
          TextInput({ text: this.deviceId, placeholder: 'deviceId（可选）' })
            .onChange((value: string) => {
              this.deviceId = value;
            })
            .width('100%')
          TextInput({ text: this.username, placeholder: '账号（邮箱 / 手机号）' })
            .onChange((value: string) => {
              this.username = value;
            })
            .width('100%')
          TextInput({ text: this.password, placeholder: '密码（不保存）' })
            .type(InputType.Password)
            .onChange((value: string) => {
              this.password = value;
            })
            .width('100%')
          TextInput({ text: this.captchaToken, placeholder: 'captchaToken（需要验证码时填写）' })
            .onChange((value: string) => {
              this.captchaToken = value;
            })
            .width('100%')
          Row({ space: 8 }) {
            Button('读取已保存配置')
              .fontSize(12)
              .backgroundColor('#E5E7EB')
              .fontColor('#111827')
              .onClick(() => {
                this.loadSaved();
              })
            Button('登录')
              .fontSize(12)
              .enabled(!this.isBusy)
              .onClick(() => {
                this.signIn();
              })
          }
          .width('100%')
          if (this.signedInSummary.length > 0) {
            Text(this.signedInSummary)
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
          Text('分享链接解析')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          TextInput({ text: this.shareInput, placeholder: 'https://mypikpak.com/s/...' })
            .onChange((value: string) => {
              this.shareInput = value;
            })
            .width('100%')
          Button('解析分享链接')
            .fontSize(12)
            .onClick(() => {
              this.parseShareLink();
            })
          if (this.shareResult !== undefined) {
            Text(`shareId：${this.shareResult.shareId} · 提取码：${this.shareResult.passCode.length === 0 ? '（无）' : this.shareResult.passCode}`)
              .fontSize(11)
              .width('100%')
            Text(this.shareResult.canonicalUrl)
              .fontSize(10)
              .fontColor('#6B7280')
              .maxLines(2)
              .width('100%')
          }
        }
        .padding(12)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        Column({ space: 8 }) {
          Text('目录浏览（解析分享 / 文件 JSON）')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          Row({ space: 6 }) {
            Button('分享信息')
              .fontSize(11)
              .backgroundColor(this.parseKind === 0 ? '#2563EB' : '#E5E7EB')
              .fontColor(this.parseKind === 0 ? '#FFFFFF' : '#111827')
              .onClick(() => {
                this.parseKind = 0;
              })
            Button('文件列表')
              .fontSize(11)
              .backgroundColor(this.parseKind === 1 ? '#2563EB' : '#E5E7EB')
              .fontColor(this.parseKind === 1 ? '#FFFFFF' : '#111827')
              .onClick(() => {
                this.parseKind = 1;
              })
            Button('文件详情')
              .fontSize(11)
              .backgroundColor(this.parseKind === 2 ? '#2563EB' : '#E5E7EB')
              .fontColor(this.parseKind === 2 ? '#FFFFFF' : '#111827')
              .onClick(() => {
                this.parseKind = 2;
              })
          }
          .width('100%')
          TextArea({ text: this.jsonInput, placeholder: '粘贴分享 / 文件列表 / 文件详情响应 JSON' })
            .onChange((value: string) => {
              this.jsonInput = value;
            })
            .height(110)
            .width('100%')
          Button('解析 JSON')
            .fontSize(12)
            .enabled(!this.isBusy)
            .onClick(() => {
              this.parseJson();
            })
          if (this.listSummary.length > 0) {
            Text(this.listSummary)
              .fontSize(12)
              .fontWeight(FontWeight.Medium)
              .width('100%')
          }
          ForEach(this.loadedFiles, (node: PikPakNode) => {
            Column({ space: 2 }) {
              Text(pikPakNodeDisplayTitle(node))
                .fontSize(13)
                .width('100%')
              if (pikPakNodeDisplaySubtitle(node).length > 0) {
                Text(pikPakNodeDisplaySubtitle(node))
                  .fontSize(11)
                  .fontColor('#6B7280')
                  .width('100%')
              }
            }
            .padding({ top: 4, bottom: 4 })
            .width('100%')
          }, (node: PikPakNode) => `${node.id}:${node.name}`)
          if (this.downloadUrlText().length > 0) {
            Column({ space: 4 }) {
              Text('原始下载直链')
                .fontSize(13)
                .fontWeight(FontWeight.Medium)
                .width('100%')
              Text(this.downloadUrlText())
                .fontSize(10)
                .fontColor('#6B7280')
                .maxLines(2)
                .width('100%')
              Button('播放直链')
                .fontSize(11)
                .onClick(() => {
                  this.playUrl(this.downloadUrlText(), 'PikPak 原始下载');
                })
            }
            .padding(8)
            .backgroundColor('#F9FAFB')
            .borderRadius(8)
            .width('100%')
            .alignItems(HorizontalAlign.Start)
          }
          ForEach(this.medias(), (media: PikPakMediaDetail) => {
            Column({ space: 4 }) {
              Text(pikPakMediaDisplayTitle(media))
                .fontSize(13)
                .fontWeight(FontWeight.Medium)
                .width('100%')
              Text(this.mediaUrl(media))
                .fontSize(10)
                .fontColor('#6B7280')
                .maxLines(2)
                .width('100%')
              Button('播放直链')
                .fontSize(11)
                .onClick(() => {
                  this.playUrl(this.mediaUrl(media), pikPakMediaDisplayTitle(media));
                })
            }
            .padding(8)
            .backgroundColor('#F9FAFB')
            .borderRadius(8)
            .width('100%')
            .alignItems(HorizontalAlign.Start)
          }, (media: PikPakMediaDetail) => `${media.mediaId}:${media.mediaName}`)
          if (this.fileDetail === undefined) {
            Text('分享/文件列表响应不含 CDN 直链；解析“文件详情” JSON 后可在此播放直链。')
              .fontSize(10)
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
          Text('生成 PikPak 目录并导入片库')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .width('100%')
          TextInput({ text: this.catalogTitle, placeholder: '目录标题（例如：片单名称）' })
            .onChange((value: string) => {
              this.catalogTitle = value;
            })
            .width('100%')
          TextInput({ text: this.catalogAccount, placeholder: 'ownerId / 账号' })
            .onChange((value: string) => {
              this.catalogAccount = value;
            })
            .width('100%')
          TextInput({ text: this.catalogFolderId, placeholder: 'folderId' })
            .onChange((value: string) => {
              this.catalogFolderId = value;
            })
            .width('100%')
          TextInput({ text: this.catalogFolderPath, placeholder: 'folderPath' })
            .onChange((value: string) => {
              this.catalogFolderPath = value;
            })
            .width('100%')
          Button('用当前解析结果生成目录并导入片库')
            .fontSize(12)
            .enabled(!this.isBusy)
            .onClick(() => {
              this.buildAndImportCatalog();
            })
          if (this.generatedDocument.length > 0) {
            Scroll() {
              Text(this.generatedDocument)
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
